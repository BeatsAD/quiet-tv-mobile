package home.quiet.mobile.personal

import home.quiet.mobile.data.SecretStore
import home.quiet.mobile.release.ApkInspector
import java.io.File
import java.io.Closeable
import java.util.UUID
import java.util.Base64
import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import home.quiet.mobile.data.PersonalMedia
import org.json.JSONObject

class SettingsClient(val binding: ServiceBinding, private val secrets: SecretStore,
    origin: String = binding.origin, socketDial: ((String,Int)->java.net.Socket)? = null) : Closeable {
    private val http = SettingsHttp(origin, binding.certificatePin, binding.peer, socketDial)
    var capabilities: SettingsCapabilities? = null
        private set
    internal fun verified(reply: ServiceReply): JSONObject {
        val j = reply.json
        verifyPeer(j, reply.requestId, binding.peer, binding.tvId)
        require(j.getString("bindingId") == binding.bindingId) { "设置回执不属于此手机绑定" }
        return j
    }
    private fun <T> credential(work: (ByteArray) -> T): T {
        val token = secrets.read(binding.credentialName) ?: throw SettingsRejected("设置服务未授权或已在此手机撤销，请重新连接")
        try { return work(token) } finally { token.fill(0) }
    }
    fun handshake(check: () -> Unit = {}): SettingsCapabilities = credential { token ->
        val reply = http.json("GET", "/quiettv-mobile/v1/capabilities", token, activeCheck = check); val j = verified(reply)
        require(reply.status == 200) { "设置服务未接受此绑定，请重新授权" }
        val fields = PersonalWire.strings(j.getJSONArray("fields"), 40)
        require(fields.isNotEmpty() && fields.all { it in PersonalWire.keys }) { "设置服务字段版本不受支持" }
        val kinds = PersonalWire.strings(j.getJSONArray("mediaKinds"), 4)
        require(kinds.all { it in setOf("image", "video", "avatar") })
        val size = j.getLong("maximumMediaBytes"); require(size in 1..512L * 1024 * 1024)
        val ids = PersonalWire.strings(j.getJSONArray("mediaIds")); require(ids.all { it.matches(Regex("[a-zA-Z0-9_:-]{1,100}")) })
        SettingsCapabilities(fields, kinds, size, ids).also { capabilities = it }
    }
    fun read(check: () -> Unit = {}): SettingsSnapshot = credential { token ->
        val reply = http.json("GET", "/quiettv-mobile/v1/settings", token, activeCheck = check)
        val j = verified(reply); require(reply.status == 200) { "电视设置读取未完成" }; snapshot(j)
    }
    fun desktopStatus(check: () -> Unit = {}): home.quiet.mobile.desktop.DesktopServiceStatus? {
        if("desktop.read" !in binding.scopes) throw SettingsRejected("此绑定没有桌面维护读取授权，需电视端单独提供")
        return credential { token ->
            val reply=http.json("GET","/quiettv-mobile/v1/desktop/status",token,activeCheck=check)
            val j=verified(reply)
            if(reply.status==404 && j.optString("result")=="UNSUPPORTED") null else {
                require(reply.status==200) { "桌面维护状态读取未完成" }
                home.quiet.mobile.desktop.DesktopServiceStatus.parse(j,binding.peer.deviceKey,binding.peer.androidUser)
            }
        }
    }
    fun apply(requestId: String, baseRevision: Long, patch: JSONObject, check: () -> Unit = {}): SettingsSnapshot {
        require(binding.audience == "personal" && "settings.write" in binding.scopes) { "此绑定没有设置写入授权" }
        val caps = capabilities ?: error("请先核对设置服务能力")
        require(baseRevision >= 0 && patch.length() in 1..40)
        PersonalWire.validate(patch, caps.fields, caps.mediaIds)
        return credential { token ->
            val body = JSONObject().put("requestId", requestId).put("baseRevision", baseRevision).put("patch", patch)
            val reply = http.json("POST", "/quiettv-mobile/v1/settings", token, body = body, requestId = requestId, activeCheck = check)
            val j = verified(reply)
            if (reply.status == 409 && !j.getBoolean("applied")) throw SettingsConflict(snapshot(j))
            if (reply.status in setOf(400, 401, 403, 422) && !j.getBoolean("applied")) throw SettingsRejected("电视明确拒绝此次设置，调整尚未应用，请重新核对授权与可用字段")
            require(reply.status == 200 && j.getBoolean("applied")) { "设置发送后未取得确定回执，结果待核对" }
            snapshot(j).also { actual ->
                require(actual.saved && actual.revision > baseRevision) { "设置保存状态或修订号未能读回" }
                require(patch.keys().asSequence().all { actual.values.get(it) == patch.get(it) }) { "设置回执与本次计划值不同，结果待核对" }
            }
        }
    }
    fun requestResult(requestId: String, check: () -> Unit = {}): SettingsSnapshot? = credential { token ->
        require(requestId.matches(Regex("[a-f0-9-]{36}")))
        val reply = http.json("GET", "/quiettv-mobile/v1/requests/$requestId", token, activeCheck = check)
        val j = verified(reply)
        if (reply.status == 404 && j.getString("result") == "UNKNOWN") null else {
            require(reply.status == 200 && j.getString("originalRequestId") == requestId && j.getBoolean("applied")) { "原设置请求结果尚不能核对" }
            snapshot(j)
        }
    }
    fun uploadResult(uploadId: String, bytes: Long, sha256: String, check: () -> Unit): Pair<String, String?> = credential { token ->
        ServiceOffer.id(uploadId)
        val reply = http.json("GET", "/quiettv-mobile/v1/media/uploads/$uploadId", token, activeCheck = check)
        val j = verified(reply)
        if (reply.status == 404 && j.getString("state") == "UNKNOWN") "UNKNOWN" to null
        else {
            require(reply.status == 200 && j.getString("uploadId") == uploadId && j.getLong("bytes") == bytes && j.getString("sha256") == sha256) { "上次素材传输身份或内容无法核对" }
            val state = j.getString("state")
            require(state in setOf("ALLOCATED", "RECEIVING", "VERIFIED", "COMMITTED", "FAILED"))
            val asset = if (state == "COMMITTED") j.getString("assetId").also { require(j.getBoolean("usable") && it.matches(Regex("asset:[a-zA-Z0-9_-]{16,80}"))) } else null
            if (asset != null) capabilities = capabilities?.copy(mediaIds = capabilities!!.mediaIds + asset)
            state to asset
        }
    }
    fun upload(file: File, kind: String, mime: String, check: () -> Unit, progress: (Long) -> Unit, allocated: (String) -> Unit = {}): String {
        require(binding.audience == "personal" && "media.write" in binding.scopes) { "此绑定没有素材传输授权" }
        val caps = capabilities ?: error("设置服务能力尚未核对")
        require(kind in caps.mediaKinds && file.isFile && file.length() in 1..caps.maximumMediaBytes) { "素材种类或大小不在电视支持范围" }
        require(mime in setOf("image/jpeg", "image/png", "image/webp", "video/mp4")) { "当前素材格式未适配" }
        val hash = ApkInspector.sha256(file); val length = file.length()
        return credential { token ->
            val begin = http.json("POST", "/quiettv-mobile/v1/media/uploads", token, body = JSONObject().put("kind", kind).put("mime", mime).put("bytes", length).put("sha256", hash), activeCheck = check)
            val start = verified(begin); require(begin.status == 201); val id = ServiceOffer.id(start.getString("uploadId"))
            allocated(id)
            val data = http.upload("/quiettv-mobile/v1/media/uploads/$id", token, file, UUID.randomUUID().toString(), check, progress)
            val received = verified(data); require(data.status == 200 && received.getLong("bytes") == length && received.getString("sha256") == hash) { "素材传输字节或摘要未匹配，未申请应用" }
            val commit = http.json("POST", "/quiettv-mobile/v1/media/uploads/$id/commit", token, body = JSONObject().put("sha256", hash), activeCheck = check)
            val result = verified(commit); require(commit.status == 201 && result.getBoolean("committed") && result.getBoolean("usable") && result.getLong("bytes") == length && result.getString("sha256") == hash) { "素材完成状态或解码能力尚未确认，未申请应用" }
            val asset = result.getString("assetId"); require(asset.matches(Regex("asset:[a-zA-Z0-9_-]{16,80}")))
            capabilities = caps.copy(mediaIds = caps.mediaIds + asset); asset
        }
    }
    fun thumbnail(context: Context, asset: String, check: () -> Unit): PersonalMedia = credential { token ->
        require(asset == "daily" || asset.matches(Regex("asset:[a-zA-Z0-9_-]{16,80}")))
        val safeId = asset.removePrefix("asset:")
        val reply = http.json("GET", "/quiettv-mobile/v1/media/$safeId/thumbnail", token, activeCheck = check)
        val j = verified(reply); require(reply.status == 200 && j.getString("assetId") == asset) { "电视素材缩略图无法核对" }
        val kind = j.getString("kind"); require(kind in setOf("image", "video", "avatar"))
        val bytes = Base64.getDecoder().decode(j.getString("contentBase64"))
        require(bytes.size in 1..131072 && bytes.size.toLong() == j.getLong("thumbnailBytes") && ApkInspector.sha256(bytes) == j.getString("thumbnailSha256")) { "缩略图长度或摘要不匹配" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..1600 && bounds.outHeight in 1..1600 && bounds.outWidth.toLong() * bounds.outHeight <= 1440000) { "素材缩略图尺寸无效" }
        require(j.getLong("bytes") in 1..512L * 1024 * 1024 && j.getString("sha256").matches(Regex("[0-9a-f]{64}")))
        val directory = File(context.filesDir, "personal_media"); check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "thumbnail-${UUID.randomUUID()}.img"); file.outputStream().use { it.write(bytes) }; check()
        PersonalMedia(asset, j.getString("name").replace(Regex("[\\p{Cntrl}]"), " ").take(120), if (kind == "video") "video" else "image",
            FileProvider.getUriForFile(context, context.packageName + ".personalmedia", file).toString(), j.getLong("bytes"), if (asset == "daily") "daily" else "thumbnail")
    }
    fun revoke(check: () -> Unit = {}) = credential { token ->
        val reply = http.json("DELETE", "/quiettv-mobile/v1/bindings/${binding.bindingId}", token, activeCheck = check)
        val j = verified(reply); require(reply.status == 200 && j.getBoolean("revoked")) { "电视端尚未确认撤销，保留待核对状态" }
        secrets.revoke(binding.credentialName)
    }
    private fun snapshot(j: JSONObject): SettingsSnapshot {
        val caps = capabilities ?: error("设置服务能力尚未核对")
        val revision = j.getLong("revision"); require(revision >= 0)
        val values = j.getJSONObject("settings")
        require(values.keys().asSequence().toSet() == caps.fields) { "电视配置快照字段不完整" }
        PersonalWire.validate(values, caps.fields, caps.mediaIds)
        return SettingsSnapshot(revision, values, j.getBoolean("saved"))
    }
    override fun close() = http.close()
    companion object {
        internal fun verifyPeer(j: JSONObject, request: String, peer: VerifiedServicePeer, tvId: String) {
            require(j.getInt("protocol") == 1 && j.getString("requestId") == request && j.getString("tvId") == tvId &&
                j.getString("packageName") == peer.packageName && j.getLong("uid") == peer.uid.toLong() && j.getLong("versionCode") == peer.versionCode && j.getString("fingerprintSha256") == peer.fingerprintHash) { "设置服务身份、用户、版本或请求回执不匹配" }
            require(PersonalWire.strings(j.getJSONArray("signerSha256"), 4) == peer.signers.toSet()) { "设置回执的应用签名不同" }
        }
        fun bind(offer: ServiceOffer, identity: ClientIdentity, secrets: SecretStore, check: () -> Unit, phase: (String) -> Unit): ServiceBinding {
            return bindWithDesktopRead(offer,identity,secrets,false,check,phase)
        }
        fun bindWithDesktopRead(offer: ServiceOffer, identity: ClientIdentity, secrets: SecretStore, desktopRead: Boolean, check: () -> Unit, phase: (String) -> Unit): ServiceBinding {
            require(!desktopRead || offer.audience=="personal")
            val http = SettingsHttp(offer.origin, offer.certificatePin, offer.peer)
            try {
                val request = UUID.randomUUID().toString()
                val scopes = if (offer.audience == "personal") setOf("settings.read", "settings.write", "media.read", "media.write") + if(desktopRead)setOf("desktop.read") else emptySet()
                    else if (offer.audience == "child") setOf("child.read", "child.trigger", "child.write") else setOf("remote.read", "remote.bridge")
                val challenge = ("quiettv-mobile-binding-v1\n${offer.audience}\n${offer.sessionId}\n${offer.tvId}\n${offer.peer.uid}\n${identity.fingerprint}\n${scopes.sorted().joinToString(",")}\n$request").toByteArray()
                val body = JSONObject().put("sessionId", offer.sessionId).put("clientPublicKey", Base64.getEncoder().encodeToString(identity.publicKey))
                    .put("clientProof", Base64.getEncoder().encodeToString(identity.sign(challenge))).put("clientName", "QuietTV 手机助手").put("audience", offer.audience).put("requestedScopes", org.json.JSONArray(scopes.sorted()))
                var reply = http.json("POST", "/quiettv-mobile/v1/bindings", offer.secret, true, body, request, check)
                val deadline = System.nanoTime() + 60_000_000_000L
                while (true) {
                    check(); verifyPeer(reply.json, reply.requestId, offer.peer, offer.tvId)
                    when (reply.json.getString("result")) {
                        "BOUND" -> {
                            require(reply.status == 201)
                            require(reply.json.getString("audience") == offer.audience && PersonalWire.strings(reply.json.getJSONArray("grantedScopes"), 8) == scopes) { "电视授权用途或范围与请求不匹配" }
                            val binding = ServiceBinding(offer.peer, offer.tvId, offer.origin, offer.certificatePin, ServiceOffer.id(reply.json.getString("bindingId")), offer.audience, scopes)
                            val token = Base64.getDecoder().decode(reply.json.getString("credential"))
                            try { require(token.size == 32); secrets.put(binding.credentialName, token) } finally { token.fill(0) }
                            return binding
                        }
                        "PENDING" -> {
                            require(reply.status == 202 && System.nanoTime() < deadline) { "电视授权等待超时，请刷新二维码后重试" }
                            phase("请在电视上确认此手机的设置访问请求")
                            val ticket = ServiceOffer.id(reply.json.getString("ticket"))
                            // A finite user-initiated poll; never retries a settings/media write.
                            repeat(10) { check(); Thread.sleep(100) }
                            reply = http.json("POST", "/quiettv-mobile/v1/bindings/status", offer.secret, true, JSONObject().put("sessionId", offer.sessionId).put("ticket", ticket), activeCheck = check)
                        }
                        else -> throw SettingsRejected("电视没有批准设置访问，请在电视上核对后重试")
                    }
                }
            } finally { http.close(); offer.close() }
        }
    }
}
