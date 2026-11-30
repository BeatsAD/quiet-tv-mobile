package home.quiet.mobile.personal

import home.quiet.mobile.adb.AdbClient
import home.quiet.mobile.adb.AdbServiceUnavailable
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * ADB-authenticated session for QuietTV 2.1.1 PhoneSettingsServer (protocol v2).
 * Zero QR scanning required: session token is issued directly over the phone's authorized ADB channel.
 */
data class TvBridgeSession(
    val deviceKey: String,
    val androidUser: Int,
    val packageName: String,
    val uid: Int,
    val versionCode: Long,
    val host: String,
    val port: Int,
    val token: String,
    val origin: String,
    val useAdbTunnel: Boolean = false,
) {
    val authority: String get() = "$host:$port"
    companion object {
        fun fromProviderReply(deviceKey: String, user: Int, reply: JSONObject, directHost: String, remoteConnected: Boolean): TvBridgeSession {
            val host = reply.getString("host")
            val port = reply.getInt("port")
            val token = reply.getString("token")
            require(host.isNotBlank() && port in 1..65535 && token.matches(Regex("[0-9a-f]{32,128}"))) { "电视设置会话响应无效" }
            val origin = reply.optString("origin", "http://$host:$port").trimEnd('/')
            val useTunnel = remoteConnected || host == "127.0.0.1" || host != directHost
            return TvBridgeSession(
                deviceKey = deviceKey,
                androidUser = user,
                packageName = reply.getString("packageName"),
                uid = reply.getInt("uid"),
                versionCode = reply.getLong("versionCode"),
                host = host,
                port = port,
                token = token,
                origin = origin,
                useAdbTunnel = useTunnel,
            )
        }
    }
}

/** Immutable snapshot of the television's PhoneSettingsState v2 frame. */
data class TvBridgeFrame(
    val raw: String,
    val generation: String,
    val revision: String,
    val lastSequence: Long,
    val domains: JSONObject,
    val revisions: JSONObject,
    val metadata: JSONObject,
) {
    fun domain(name: String): JSONObject = domains.optJSONObject(name) ?: JSONObject()
    fun domainRevision(name: String): String = revisions.optString(name, "")
    fun value(domain: String, key: String): Any? = domain(domain).opt(key)
    fun bool(domain: String, key: String, fallback: Boolean = false): Boolean = domain(domain).optBoolean(key, fallback)
    fun int(domain: String, key: String, fallback: Int = 0): Int = domain(domain).optInt(key, fallback)
    fun str(domain: String, key: String, fallback: String = ""): String = domain(domain).optString(key, fallback)
    fun list(domain: String, key: String): List<String> = domain(domain).optJSONArray(key)?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
    }.orEmpty()
    fun hasDomain(name: String) = domains.optJSONObject(name) != null
    fun fieldMeta(name: String): JSONObject? = metadata.optJSONObject("fields")?.optJSONObject(name)
    fun fieldDisabledReason(name: String): String? = fieldMeta(name)?.optString("disabledReason")?.takeIf(String::isNotBlank)
    fun fieldOptions(name: String): List<Pair<Any, String>> {
        val opts = fieldMeta(name)?.optJSONArray("options") ?: return emptyList()
        return (0 until opts.length()).mapNotNull { i ->
            val o = opts.optJSONObject(i) ?: return@mapNotNull null
            val v = o.opt("value") ?: return@mapNotNull null
            v to o.optString("title", v.toString())
        }
    }
    fun wallpaperIntervalValue(field: String, chosen: Int): Any? {
        val metadata = fieldMeta(field) ?: return null
        if (str("wallpaper", "wallMode") != "rotation" || fieldDisabledReason(field) != null) return null
        return when (field) {
            "rotationSeconds" -> {
                if (chosen !in metadata.optInt("min", 3)..metadata.optInt("max", 86400)) return null
                val current = value("wallpaper", field) as? Int ?: return null
                val video = value("wallpaper", "wallVideo") as? Boolean ?: return null
                JSONObject().put("seconds", chosen).put("expectedSeconds", current).put("video", video)
            }
            "rotation" -> chosen.takeIf { it in 1..1440 }
            else -> null
        }
    }
    fun wallpapers(): List<JSONObject> = arrayObjects(metadata.optJSONArray("wallpapers"))
    fun folderApps(): List<JSONObject> = arrayObjects(metadata.optJSONArray("folderApps"))
    fun homeApps(): List<JSONObject> = arrayObjects(metadata.optJSONArray("homeApps"))
    fun managedApps(): List<JSONObject> = arrayObjects(metadata.optJSONArray("apps"))
    fun iconTargets(): List<JSONObject> = arrayObjects(metadata.optJSONObject("iconLibrary")?.optJSONArray("targets"))
    fun childApps(): List<JSONObject> = arrayObjects(metadata.optJSONArray("childApps"))
    fun quickCatalog(): List<JSONObject> = arrayObjects(metadata.optJSONArray("quickCatalog"))
    fun homeButtonCatalog(): List<JSONObject> = arrayObjects(metadata.optJSONArray("homeButtonCatalog"))
    fun tasks(): List<JSONObject> = arrayObjects(domain("tasks").optJSONArray("tasks"))

    internal fun mergeCommit(domain: String, receipt: JSONObject): TvBridgeFrame? {
        val sequence = receipt.optLong("sequence", -1)
        val committed = receipt.optJSONObject("committedState") ?: return null
        val committedRevision = receipt.optString("committedRevision")
        if (receipt.optString("requestStatus") != "completed" || receipt.optString("generation") != generation ||
            receipt.optString("committedDomain") != domain || committedRevision.isBlank() ||
            sequence <= lastSequence || sequence != receipt.optLong("lastSequence", -1)) return null
        // Preserve the last full-state cursor so polling can still reconcile changes in other domains.
        return copy(
            lastSequence = sequence,
            domains = JSONObject(domains, domains.keys().asSequence().toList().toTypedArray()).put(domain, committed),
            revisions = JSONObject(revisions, revisions.keys().asSequence().toList().toTypedArray()).put(domain, committedRevision),
        )
    }

    fun mergeDelta(delta: JSONObject): TvBridgeFrame {
        val nextDomains = JSONObject(domains.toString())
        delta.optJSONObject("domains")?.let { incoming ->
            incoming.keys().forEach { key -> nextDomains.put(key, incoming.get(key)) }
        }
        val nextRevs = delta.optJSONObject("revisions") ?: revisions
        val nextMeta = delta.optJSONObject("metadata") ?: metadata
        val merged = JSONObject()
            .put("protocolVersion", delta.optInt("protocolVersion", 2))
            .put("generation", delta.optString("generation", generation))
            .put("revision", delta.optString("revision", revision))
            .put("lastSequence", delta.optLong("lastSequence", lastSequence))
            .put("complete", true)
            .put("domains", nextDomains)
            .put("revisions", nextRevs)
            .put("metadata", nextMeta)
        return parse(merged.toString())
    }

    companion object {
        fun parse(raw: String): TvBridgeFrame {
            val j = JSONObject(raw)
            return TvBridgeFrame(
                raw = raw,
                generation = j.optString("generation", ""),
                revision = j.optString("revision", ""),
                lastSequence = j.optLong("lastSequence", 0L),
                domains = j.optJSONObject("domains") ?: JSONObject(),
                revisions = j.optJSONObject("revisions") ?: JSONObject(),
                metadata = j.optJSONObject("metadata") ?: JSONObject(),
            )
        }
        private fun arrayObjects(arr: JSONArray?): List<JSONObject> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }
    }
}

class TvBridgeHttpException(val status: Int, message: String) : IOException(message)

internal fun Exception.isTvBridgeSessionLost(): Boolean =
    this is AdbServiceUnavailable || this is TvBridgeHttpException && (status == 403 || status == 410)

/**
 * HTTP client for QuietTV 2.1.1 PhoneSettingsServer v2.
 * Supports direct LAN HTTP and automatic ADB TCP tunnel fallback (for emulators / NAT / Tailscale).
 */
internal data class TvBridgeExport(val path: String, val bytes: Long, val session: TvBridgeSession) {
    companion object {
        fun fromReceipt(receipt: JSONObject?, domain: String, session: TvBridgeSession): TvBridgeExport? {
            val result = receipt?.optJSONObject("operation")?.optJSONObject("result") ?: return null
            val path = result.optString("download").removePrefix("/")
            val prefix = "api/downloads/$domain/"
            val ticket = path.removePrefix(prefix)
            val bytes = result.optLong("bytes")
            if (domain !in setOf("backup", "diagnostics") || !path.startsWith(prefix) || bytes <= 0 ||
                !runCatching { UUID.fromString(ticket).toString() == ticket }.getOrDefault(false)) return null
            return TvBridgeExport("/$path", bytes, session)
        }
    }
}

class TvBridgeClient(
    val session: TvBridgeSession,
    private val adbProvider: () -> AdbClient? = { null },
) {
    private val sequence = AtomicLong(0L)
    @Volatile var childManagementToken: String = ""
    @Volatile private var forceTunnel: Boolean = session.useAdbTunnel

    data class RawReply(val status: Int, val body: ByteArray, val contentType: String = "") {
        fun text(): String = body.toString(Charsets.UTF_8)
        fun json(): JSONObject = JSONObject(text())
    }

    fun bootstrap(check: () -> Unit = {}): TvBridgeFrame {
        check()
        val reply = request("GET", "/api/bootstrap", check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "读取电视设置失败"))
        val frame = TvBridgeFrame.parse(reply.text())
        sequence.updateAndGet { maxOf(it, frame.lastSequence) }
        return frame
    }

    fun poll(current: TvBridgeFrame, check: () -> Unit = {}): TvBridgeFrame? {
        check()
        val encoded = URLEncoder.encode(current.revision, "UTF-8")
        val reply = request("GET", "/api/state?since=$encoded", check = check)
        if (reply.status == 204) return null
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "刷新电视设置失败"))
        val delta = reply.json()
        if (delta.optString("generation") != current.generation) return bootstrap(check)
        val merged = current.mergeDelta(delta)
        sequence.updateAndGet { maxOf(it, merged.lastSequence) }
        return merged
    }

    fun apply(
        frame: TvBridgeFrame,
        domain: String,
        field: String,
        value: Any,
        requestId: String = UUID.randomUUID().toString(),
        check: () -> Unit = {},
    ): JSONObject {
        check()
        val nextSeq = sequence.updateAndGet { maxOf(it, frame.lastSequence) + 1L }
        val payload = JSONObject()
            .put("requestId", requestId)
            .put("generation", frame.generation)
            .put("sequence", nextSeq)
            .put("domain", domain)
            .put("field", field)
            .put("revision", frame.domainRevision(domain))
            .put("value", value)
        val reply = request(
            method = "POST",
            path = "/api/settings",
            body = payload.toString().toByteArray(Charsets.UTF_8),
            contentType = "application/json; charset=utf-8",
            check = check,
        )
        if (reply.status !in setOf(200, 202)) {
            throw TvBridgeHttpException(reply.status, parseError(reply, "电视拒绝或未能保存此项设置"))
        }
        return reply.json()
    }

    fun parent(action: String, pin: String = "", newPin: String = "", check: () -> Unit = {}): JSONObject {
        check()
        val body = JSONObject().put("action", action).put("pin", pin).put("newPin", newPin)
        val reply = request("POST", "/api/parent", body.toString().toByteArray(Charsets.UTF_8), "application/json; charset=utf-8", check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "家长验证未通过"))
        val json = reply.json()
        json.optString("managementToken").takeIf(String::isNotBlank)?.let { childManagementToken = it }
        return json
    }

    fun connectMovieWall(
        provider: String, address: String, username: String, password: String, revision: String,
        check: () -> Unit = {},
    ): JSONObject {
        check()
        val body = JSONObject()
            .put("provider", provider)
            .put("address", address)
            .put("username", username)
            .put("password", password)
            .put("revision", revision)
        val reply = request("POST", "/api/movie-wall/connect", body.toString().toByteArray(Charsets.UTF_8), "application/json; charset=utf-8", check = check)
        if (reply.status !in setOf(200, 202)) throw TvBridgeHttpException(reply.status, parseError(reply, "影视墙连接失败"))
        return reply.json()
    }

    fun places(query: String, check: () -> Unit = {}): List<JSONObject> {
        check()
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val reply = request("GET", "/api/places?q=$q", check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "城市查询失败"))
        val arr = reply.json().optJSONArray("places") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    fun about(runtime: Boolean, check: () -> Unit = {}): JSONObject {
        check()
        val reply = request("GET", if (runtime) "/api/about/runtime" else "/api/about/device", check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "设备信息读取失败"))
        return reply.json()
    }

    fun task(taskId: String, check: () -> Unit = {}): JSONObject {
        check()
        val reply = request("GET", "/api/tasks/$taskId", check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, parseError(reply, "任务状态读取失败"))
        return reply.json()
    }

    fun upload(
        frame: TvBridgeFrame,
        file: File,
        kind: String,
        displayName: String,
        mime: String,
        target: String = "",
        apply: Boolean = true,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        check: () -> Unit = {},
    ): JSONObject {
        check()
        val scene = if (target == "screensaver") "screensaver:${frame.domainRevision("screensaver")}" else target
        val beginPayload = JSONObject()
            .put("kind", kind)
            .put("name", displayName)
            .put("mime", mime)
            .put("target", scene)
            .put("bytes", file.length())
            .put("apply", apply)
            .put("manualVersion", frame.int("wallpaper", "manualVersion", 0))
        val started = apply(frame, "uploads", "begin", beginPayload, check = check)
        val uploadId = started.optJSONObject("operation")?.optString("uploadId").orEmpty()
        require(uploadId.isNotBlank()) { "电视未返回上传凭据" }
        val reply = try {
            uploadStream("/api/uploads/$uploadId", file, onProgress, check)
        } catch (failure: IOException) {
            if (kind != "backup") throw failure
            // QuietTV 2.1.4 can close the request stream before sending the ZIP import receipt.
            // Read the already-issued task; sending the file again would create another draft.
            return readBackupUploadTask(uploadId, check)
        }
        if (reply.status !in setOf(200, 202) && !(kind == "backup" && reply.status == 500)) {
            throw TvBridgeHttpException(reply.status, parseError(reply, "上传未完成"))
        }
        return if (kind == "backup") readBackupUploadTask(uploadId, check) else task(uploadId, check)
    }

    private fun readBackupUploadTask(uploadId: String, check: () -> Unit): JSONObject {
        try {
            return task(uploadId, check)
        } catch (failure: IOException) {
            if (failure.isTvBridgeSessionLost()) throw failure
            throw IOException("备份上传结果待核对，请重新读取电视备份", failure)
        }
    }

    fun fetchBytes(relativePath: String, check: () -> Unit = {}): ByteArray {
        check()
        val path = if (relativePath.startsWith("/")) relativePath else "/$relativePath"
        val reply = request("GET", path, check = check)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, "资源不可用 (${reply.status})")
        return reply.body
    }

    internal fun download(export: TvBridgeExport, target: File, check: () -> Unit) {
        require(export.session == session) { "电视设置会话已变化，请重新导出" }
        val reply = request("GET", export.path, check = check, download = target to export.bytes)
        if (reply.status != 200) throw TvBridgeHttpException(reply.status, "导出文件不可用 (${reply.status})")
    }

    private fun parseError(reply: RawReply, fallback: String): String =
        runCatching { reply.json().optString("message").takeIf(String::isNotBlank) }.getOrNull() ?: fallback

    private fun request(
        method: String,
        path: String,
        body: ByteArray? = null,
        contentType: String? = null,
        check: () -> Unit = {},
        download: Pair<File, Long>? = null,
    ): RawReply {
        check()
        if (!forceTunnel) {
            try {
                return directHttp(method, path, body, contentType, check, download)
            } catch (e: IOException) {
                if (adbProvider() == null) throw e
                forceTunnel = true
                // A missing reply can follow a committed write. Only repeat a read.
                if (method != "GET") throw IOException("电视写入结果待核对，请刷新状态", e)
            }
        }
        return adbTunnelHttp(method, path, body, contentType, check, download)
    }

    private fun directHttp(
        method: String,
        path: String,
        body: ByteArray?,
        contentType: String?,
        check: () -> Unit,
        download: Pair<File, Long>?,
    ): RawReply {
        val url = URL("${session.origin}$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 20000
            instanceFollowRedirects = false
            setRequestProperty("Host", session.authority)
            setRequestProperty("Origin", session.origin)
            setRequestProperty("Cookie", "quiet_phone=${session.token}")
            setRequestProperty("Accept-Encoding", "identity")
            if (childManagementToken.isNotBlank()) setRequestProperty("X-Quiet-Child-Management", childManagementToken)
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
                if (contentType != null) setRequestProperty("Content-Type", contentType)
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body) }
            check()
            val status = conn.responseCode
            val stream = if (status in 200..399) conn.inputStream else (conn.errorStream ?: byteArrayOf().inputStream())
            val bytes = stream.use {
                if (download != null && status == 200) {
                    saveDownload(it, conn.contentLengthLong, download, check)
                    ByteArray(0)
                } else readLimited(it, 16 * 1024 * 1024, check)
            }
            return RawReply(status, bytes, conn.contentType.orEmpty())
        } finally {
            conn.disconnect()
        }
    }

    private fun uploadStream(
        path: String,
        file: File,
        onProgress: (Long, Long) -> Unit,
        check: () -> Unit,
    ): RawReply {
        val total = file.length()
        if (!forceTunnel) {
            try {
                val url = URL("${session.origin}$path")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 120000
                    doOutput = true
                    setFixedLengthStreamingMode(total)
                    setRequestProperty("Host", session.authority)
                    setRequestProperty("Origin", session.origin)
                    setRequestProperty("Cookie", "quiet_phone=${session.token}")
                    setRequestProperty("Content-Type", "application/octet-stream")
                    if (childManagementToken.isNotBlank()) setRequestProperty("X-Quiet-Child-Management", childManagementToken)
                }
                try {
                    conn.outputStream.use { out ->
                        file.inputStream().use { input ->
                            val buf = ByteArray(65536)
                            var sent = 0L
                            while (true) {
                                check()
                                val n = input.read(buf)
                                if (n == -1) break
                                out.write(buf, 0, n)
                                sent += n
                                onProgress(sent, total)
                            }
                        }
                    }
                    val status = conn.responseCode
                    val stream = if (status in 200..399) conn.inputStream else (conn.errorStream ?: byteArrayOf().inputStream())
                    return RawReply(status, stream.use { readLimited(it, 2 * 1024 * 1024, check) }, conn.contentType.orEmpty())
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                if (adbProvider() != null) forceTunnel = true
                throw IOException("文件发送结果待核对，请刷新电视文件列表", e)
            }
        }
        val adb = adbProvider() ?: throw IOException("ADB 会话不可用，无法上传素材")
        val header = buildString {
            append("POST ").append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(session.authority).append("\r\n")
            append("Origin: ").append(session.origin).append("\r\n")
            append("Cookie: quiet_phone=").append(session.token).append("\r\n")
            if (childManagementToken.isNotBlank()) append("X-Quiet-Child-Management: ").append(childManagementToken).append("\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Content-Length: ").append(total).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        return synchronized(adb) {
            adb.openTcp(session.port, session.host).use { stream ->
                stream.output.write(header)
                file.inputStream().use { input ->
                    val buf = ByteArray(32768)
                    var sent = 0L
                    while (true) {
                        check()
                        val n = input.read(buf)
                        if (n == -1) break
                        stream.output.write(buf, 0, n)
                        sent += n
                        onProgress(sent, total)
                    }
                }
                stream.output.flush()
                parseHttpResponse(stream.input, 2 * 1024 * 1024, check)
            }
        }
    }

    private fun adbTunnelHttp(
        method: String,
        path: String,
        body: ByteArray?,
        contentType: String?,
        check: () -> Unit,
        download: Pair<File, Long>?,
    ): RawReply {
        val adb = adbProvider() ?: throw IOException("电视连接不可用，请重新连接")
        val header = buildString {
            append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(session.authority).append("\r\n")
            append("Origin: ").append(session.origin).append("\r\n")
            append("Cookie: quiet_phone=").append(session.token).append("\r\n")
            if (childManagementToken.isNotBlank()) append("X-Quiet-Child-Management: ").append(childManagementToken).append("\r\n")
            append("Accept-Encoding: identity\r\n")
            if (body != null) {
                if (contentType != null) append("Content-Type: ").append(contentType).append("\r\n")
                append("Content-Length: ").append(body.size).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val payload = if (body != null) header + body else header
        return synchronized(adb) {
            adb.openTcp(session.port, session.host).use { stream ->
                stream.output.write(payload)
                stream.output.flush()
                if (download == null) parseHttpResponse(stream.input, 16 * 1024 * 1024, check)
                else receiveTunnelDownload(BufferedInputStream(stream.input), download, check)
            }
        }
    }

    private fun receiveTunnelDownload(input: InputStream, download: Pair<File, Long>, check: () -> Unit): RawReply {
        val header = ByteArrayOutputStream()
        var ending = 0
        while (ending != 0x0d0a0d0a && header.size() < 32768) {
            check()
            val byte = input.read()
            if (byte < 0) throw IOException("电视下载响应已中断")
            header.write(byte)
            ending = (ending shl 8) or byte
        }
        if (ending != 0x0d0a0d0a) throw IOException("电视下载响应格式无效")
        val lines = header.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val status = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull()
            ?: throw IOException("电视下载状态无效")
        if (status == 200) {
            val length = lines.firstNotNullOfOrNull { line ->
                if (line.substringBefore(':').equals("Content-Length", ignoreCase = true)) {
                    line.substringAfter(':').trim().toLongOrNull()
                } else null
            } ?: -1L
            saveDownload(input, length, download, check)
        }
        return RawReply(status, ByteArray(0), "")
    }

    private fun saveDownload(input: InputStream, length: Long, download: Pair<File, Long>, check: () -> Unit) {
        val (target, expected) = download
        if (length != expected) throw IOException("电视下载长度与导出结果不符")
        target.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var remaining = expected
            while (remaining > 0) {
                check()
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count < 0) throw IOException("电视下载未传完，请重新保存")
                remaining -= count
                output.write(buffer, 0, count)
            }
        }
        check()
    }

    private fun parseHttpResponse(input: InputStream, maxBody: Int, check: () -> Unit): RawReply {
        val raw = readLimited(input, maxBody + 32768, check)
        val sep = findHeaderEnd(raw)
        if (sep < 0) throw IOException("电视设置服务返回格式无效")
        val headerText = String(raw, 0, sep, Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        val status = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw IOException("电视响应状态无效")
        val headers = lines.drop(1).associate { line ->
            val i = line.indexOf(':')
            if (i > 0) line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim() else "" to ""
        }
        val bodyBytes = raw.copyOfRange(sep + 4, raw.size)
        val decoded = if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) decodeChunked(bodyBytes) else bodyBytes
        return RawReply(status, decoded, headers["content-type"].orEmpty())
    }

    private fun findHeaderEnd(bytes: ByteArray): Int {
        for (i in 0..bytes.size - 4) {
            if (bytes[i] == 13.toByte() && bytes[i + 1] == 10.toByte() && bytes[i + 2] == 13.toByte() && bytes[i + 3] == 10.toByte()) return i
        }
        return -1
    }

    private fun decodeChunked(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < data.size) {
            var lineEnd = pos
            while (lineEnd + 1 < data.size && !(data[lineEnd] == 13.toByte() && data[lineEnd + 1] == 10.toByte())) lineEnd++
            val sizeHex = String(data, pos, lineEnd - pos, Charsets.US_ASCII).substringBefore(';').trim()
            val chunkSize = sizeHex.toIntOrNull(16) ?: break
            pos = lineEnd + 2
            if (chunkSize == 0) break
            val available = minOf(chunkSize, data.size - pos)
            out.write(data, pos, available)
            pos += available + 2
        }
        return out.toByteArray()
    }

    private fun readLimited(input: InputStream, limit: Int, check: () -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            check()
            val n = input.read(buf)
            if (n == -1) break
            if (out.size() + n > limit) throw IOException("电视响应大小超限")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
