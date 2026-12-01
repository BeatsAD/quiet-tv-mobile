package home.quiet.mobile.release

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import home.quiet.mobile.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
import java.util.UUID
import org.json.JSONObject

data class MobileRelease(val name: String, val code: Long, val packageName: String, val minSdk: Int, val abis: List<String>,
    val signers: List<String>, val bytes: Long, val sha256: String, val url: String, val notes: String, val revision: Long)
data class MobileCatalog(val revision: Long, val release: MobileRelease?)
enum class MobileUpdatePhase {
    IDLE, UNCONFIGURED, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, READY,
    INSTALLER_PENDING, INSTALLED, INTERRUPTED, ERROR, UNKNOWN;
    companion object { fun read(value: String) = entries.firstOrNull { it.name == value } ?: UNKNOWN }
}
data class MobileUpdateState(val status: String = "IDLE", val message: String? = null, val release: MobileRelease? = null,
    val path: String? = null, val received: Long = 0) {
    val phase get() = MobileUpdatePhase.read(status)
    val canInstall get() = release != null && path != null && phase != MobileUpdatePhase.UNKNOWN
    val canDownload get() = release != null && path == null && phase != MobileUpdatePhase.UNKNOWN
}
data class MobileTrust(val key: PublicKey, val keyId: String, val manifests: List<String>, val downloadPrefixes: List<String>,
    val redirectHosts: Set<String>, val minimumRevision: Long, val channel: String) {
    init {
        require(keyId.startsWith("quiettv-mobile-update-") && keyId.length < 80)
        require(ApkInspector.sha256(key.encoded) != "6b9eeb2d2a9f4255b6b3e3fc3c6a97de55c6252c7939b38509a8b975bcc04699") { "手机助手不能复用电视发布信任根" }
        require(manifests.size in 1..4 && downloadPrefixes.size in 1..8 && minimumRevision > 0 && channel in setOf("test", "stable"))
        (manifests + downloadPrefixes).forEach(::safeHttps)
        require(downloadPrefixes.all { it.endsWith('/') }) { "助手发布目录范围须以斜线结束" }
        require(redirectHosts.isNotEmpty() && redirectHosts.all { it.matches(Regex("[a-z0-9.-]+")) && !it.startsWith('.') })
    }
    fun validateDownload(value: String) {
        val uri = safeHttps(value)
        require(downloadPrefixes.any { value.startsWith(it) } && uri.path.endsWith(".apk")) { "助手更新地址超出独立发布范围" }
    }
    companion object {
        fun safeHttps(value: String): URI = URI(value).also { u ->
            require(u.scheme == "https" && !u.host.isNullOrBlank() && u.userInfo == null && u.port in setOf(-1, 443) && u.fragment == null && u.query == null &&
                !u.path.contains('\\') && u.path.split('/').none { it == "." || it == ".." } && value.none { it.code < 32 }) { "助手发布地址必须是明确的 HTTPS 路径" }
        }
        fun load(context: Context): MobileTrust? {
            val raw = context.resources.openRawResource(R.raw.mobile_update_trust).use { it.readBytes() }
            require(raw.size <= 32768)
            val j = JSONObject(raw.toString(Charsets.UTF_8))
            if (!j.optBoolean("configured")) return null
            require(j.getInt("schemaVersion") == 1)
            fun strings(key: String) = j.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
            return MobileTrust(SignedRelease.publicKey(Base64.getDecoder().decode(j.getString("publicKeySpkiBase64"))), j.getString("keyId"), strings("manifestUrls"),
                strings("downloadPrefixes"), strings("redirectHosts").toSet(), j.getLong("minimumRevision"), j.getString("channel"))
        }
    }
}

/** Independent from the television publisher. All candidates match this phone's actual app identity. */
class MobileUpdates(private val context: Context) {
    val trust get() = MobileTrust.load(context)
    @Suppress("DEPRECATION") fun installedSigners(): List<String> {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = context.packageManager.getPackageInfo(context.packageName, flags)
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return requireNotNull(signatures).map { ApkInspector.sha256(it.toByteArray()) }.distinct().sorted()
    }
    @Suppress("DEPRECATION") fun installedCode(): Long = context.packageManager.getPackageInfo(context.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() }
    fun verify(bytes: ByteArray, trust: MobileTrust, minimumRevision: Long, currentCode: Long = installedCode(), signers: List<String> = installedSigners()): MobileCatalog {
        require(bytes.size in 1..262144) { "助手发布清单大小无效" }
        val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
        require(envelope.getString("keyId") == trust.keyId) { "助手发布清单签名标识不匹配" }
        val payload = Base64.getDecoder().decode(envelope.getString("payload")); val signature = Base64.getDecoder().decode(envelope.getString("signature"))
        require(payload.size in 1..262144 && signature.size in 256..1024)
        require(Signature.getInstance("SHA256withRSA").run { initVerify(trust.key); update(payload); verify(signature) }) { "助手发布清单验签失败" }
        val j = JSONObject(payload.toString(Charsets.UTF_8)); require(j.getInt("schemaVersion") == 1)
        val revision = j.getLong("revision"); require(revision >= maxOf(minimumRevision, trust.minimumRevision)) { "助手发布清单发生回退" }
        val releases = j.getJSONArray("releases"); require(releases.length() in 1..50)
        val ids = mutableSetOf<Long>(); val candidates = mutableListOf<MobileRelease>()
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            val name = r.getString("versionName"); val code = r.getLong("versionCode"); val pkg = r.getString("packageName"); val min = r.getInt("minSdk")
            fun strings(key: String) = r.getJSONArray(key).let { a -> require(a.length() <= 16); (0 until a.length()).map { a.getString(it) } }
            val abis = strings("abis"); val signatures = strings("signerSha256").sorted(); val length = r.getLong("bytes"); val hash = r.getString("sha256"); val url = r.getString("url")
            require(ids.add(code) && code > 0 && pkg == context.packageName && min >= 26 && name.length in 1..80 && name.none { it.code < 32 }) { "助手包身份或版本无效" }
            require(signatures.isNotEmpty() && signatures.all { it.matches(Regex("[0-9a-f]{64}")) } && signatures.distinct().size == signatures.size)
            require(abis.distinct().size == abis.size && abis.all { it in setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") })
            require(length in 1..MAX_APK_BYTES && hash.matches(Regex("[0-9a-f]{64}"))); trust.validateDownload(url)
            val channel = r.getString("channel"); require(channel in setOf("test", "stable"))
            if (channel == trust.channel && code > currentCode && min <= Build.VERSION.SDK_INT && signatures == signers && (abis.isEmpty() || abis.any(Build.SUPPORTED_ABIS::contains)))
                candidates.add(MobileRelease(name, code, pkg, min, abis, signatures, length, hash, url, r.optString("notes").take(4000), revision))
        }
        return MobileCatalog(revision, candidates.maxByOrNull { it.code })
    }
    fun check(minimumRevision: Long, active: () -> Unit): MobileCatalog {
        val trusted = trust ?: throw IllegalStateException("助手的独立签名发布渠道尚未配置，当前不能确认最新版本")
        val deadline = System.nanoTime() + 40_000_000_000L
        val sources = trusted.manifests.flatMap(GithubReleaseMirrors::candidates).distinct()
        var best: MobileCatalog? = null
        var received = false
        for (url in sources) {
            active()
            if (System.nanoTime() >= deadline) break
            try {
                val out = ByteArrayOutputStream()
                val sourceDeadline = minOf(deadline, System.nanoTime() + 7_000_000_000L)
                request(url, setOf(requireNotNull(URI(url).host)), SignedRelease.MAX_ENVELOPE.toLong(),
                    sourceDeadline, active) { bytes, n -> out.write(bytes, 0, n) }
                received = true
                val catalog = verify(out.toByteArray(), trusted, minimumRevision)
                if ((best?.revision ?: 0) < catalog.revision) best = catalog
            } catch (_: Exception) { active() }
        }
        return best ?: throw ReleaseSourceUnavailable(
            if (received) "助手更新清单未通过验签或版本核对，请稍后重试。"
            else "所有助手更新源均未返回清单，请检查手机网络后重试。"
        )
    }
    fun download(release: MobileRelease, active: () -> Unit, progress: (Long) -> Unit): File {
        val trusted = trust ?: error("助手发布渠道尚未配置")
        trusted.validateDownload(release.url)
        val dir = File(context.filesDir, "mobile_updates"); check(dir.isDirectory || dir.mkdirs())
        require(dir.usableSpace >= release.bytes * 3 + 64L * 1024 * 1024) { "手机可用空间不足" }
        val target = File(dir, "assistant-${UUID.randomUUID()}.apk")
        var received = false
        for (url in GithubReleaseMirrors.candidates(release.url)) {
            active()
            progress(0)
            var count = 0L
            try {
                val hosts = trusted.redirectHosts + requireNotNull(URI(url).host)
                FileOutputStream(target).use { out ->
                    request(url, hosts, release.bytes, System.nanoTime() + 600_000_000_000L, active) { b, n ->
                        out.write(b, 0, n)
                        count += n
                        progress(count)
                    }
                    out.fd.sync()
                }
                active()
                received = true
                validateFile(target, release)
                return target
            } catch (_: Exception) { active() }
        }
        throw ReleaseSourceUnavailable(
            if (received) "助手安装包未通过完整性或身份核对，请稍后重试。"
            else "助手安装包下载失败，请检查手机网络后重试。"
        )
    }
    fun validateFile(file: File, release: MobileRelease, currentCode: Long = installedCode()): ApkArtifact {
        require(file.isFile && file.canonicalFile.parentFile == File(context.filesDir, "mobile_updates").canonicalFile) { "更新包不在助手私有更新目录" }
        require(release.packageName == context.packageName && release.code > currentCode && release.signers == installedSigners()) { "更新包与当前助手身份、签名或递增版本不匹配" }
        require(file.length() == release.bytes && ApkInspector.sha256(file) == release.sha256) { "助手更新包长度或摘要未匹配" }
        val actual = ApkInspector(context).inspect(file)
        require(!actual.splitRequired && actual.packageName == release.packageName && actual.versionCode == release.code && actual.versionName == release.name && actual.signers == release.signers &&
            actual.minimumSdk == release.minSdk && actual.minimumSdk <= Build.VERSION.SDK_INT && actual.abis.sorted() == release.abis.sorted() && (actual.abis.isEmpty() || actual.abis.any(Build.SUPPORTED_ABIS::contains))) { "助手更新包实际身份与受信清单不一致" }
        return actual
    }
    private fun request(start: String, hosts: Set<String>, max: Long, deadline: Long, active: () -> Unit, chunk: (ByteArray, Int) -> Unit) {
        var uri = URI(start)
        repeat(5) {
            active()
            val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtMost(15_000).toInt()
            if (remaining <= 0) throw java.net.SocketTimeoutException("助手下载超时")
            require(GithubReleaseMirrors.redirectAllowed(start, uri, hosts)) { "助手更新跳转地址不受信任" }
            val c = uri.toURL().openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = minOf(remaining, 8000)
                c.readTimeout = remaining
                c.setRequestProperty("Accept-Encoding", "identity")
                if (c.responseCode in setOf(301, 302, 303, 307, 308)) uri = uri.resolve(c.getHeaderField("Location") ?: error("更新跳转地址缺失"))
                else {
                    require(c.responseCode == 200 && c.contentLengthLong <= max) { "更新服务未返回完整内容" }
                    val b = ByteArray(65536); var bytes = 0L
                    c.inputStream.use { input -> while (true) { active(); require(System.nanoTime() < deadline) { "助手下载超时" }; val n = input.read(b); if (n == -1) break
                        bytes += n; require(bytes <= max) { "助手下载内容超限" }; chunk(b, n)
                    } }
                    require(bytes > 0 && (c.contentLengthLong < 0 || bytes == c.contentLengthLong)) { "更新内容不完整" }; return
                }
            } finally { c.disconnect() }
        }
        error("更新跳转次数超限")
    }
}
