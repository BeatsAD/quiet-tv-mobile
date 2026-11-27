package home.quiet.mobile.release

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.net.URI
import org.json.JSONObject
import org.json.JSONArray

data class ReleaseArtifact(val id: String, val packageName: String, val versionName: String, val code: Long,
    val minSdk: Int, val abis: List<String>, val signers: List<String>, val bytes: Long, val sha256: String,
    val url: String, val compatibility: String, val homeMode: String, val channel: String, val revision: Long,
    val features: List<String> = emptyList(), val fixes: List<String> = emptyList()) {
    val compatibilityLabel: String get() = when (compatibility) {
        "standard" -> "Android 5.0 及以上"
        "legacy19" -> "Android 4.4 专属"
        "legacy14" -> "Android 4.0–4.4 通用"
        else -> compatibility
    }
}
data class SignedCatalog(val revision: Long, val artifacts: List<ReleaseArtifact>) {
    fun choose(api: Int, abis: List<String>, installedPackage: String? = null, installedCode: Long = 0,
        installedSigners: List<String> = emptyList(), channel: String = "test"): ReleaseArtifact? {
        val profile = if (installedCode > 0) artifacts.filter { it.packageName == (installedPackage ?: "home.quiet.tv") && it.code == installedCode &&
            (installedSigners.isEmpty() || it.signers.sorted() == installedSigners.sorted()) }.map { it.compatibility to it.homeMode }.distinct().singleOrNull() ?: return null
            else (if (api >= 21) "standard" else "legacy14") to "standard"
        return artifacts.filter { it.channel == channel && it.minSdk <= api && (it.abis.isEmpty() || it.abis.any(abis::contains)) &&
            it.packageName == (installedPackage ?: "home.quiet.tv") && it.homeMode == profile.second &&
            (installedSigners.isEmpty() || it.signers.sorted() == installedSigners.sorted()) && it.code > installedCode &&
            (it.compatibility == profile.first || it.compatibility in setOf("legacy14", "legacy19") && profile.first in setOf("legacy14", "legacy19")) }
        .maxWithOrNull(compareBy<ReleaseArtifact>({ versionPart(it.versionName, 0) }, { versionPart(it.versionName, 1) }, { versionPart(it.versionName, 2) }, { it.code }))
    }
    private fun versionPart(value: String, index: Int) = value.split('.')[index].toLong()
}

/** Compatible with QuietTV's public v2 envelope. The raw decoded payload is signed. */
object SignedRelease {
    const val MAX_ENVELOPE = 262144
    const val KEY_ID = "quiettv-update-1"
    fun publicKey(der: ByteArray): PublicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
    fun verify(bytes: ByteArray, key: PublicKey, minimumRevision: Long): SignedCatalog {
        require(bytes.size in 1..MAX_ENVELOPE) { "发布清单大小超限" }
        val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
        require(envelope.getString("keyId") == KEY_ID) { "发布清单签名标识不受信任" }
        val payload = Base64.getDecoder().decode(envelope.getString("payload"))
        val signature = Base64.getDecoder().decode(envelope.getString("signature"))
        require(payload.size in 1..MAX_ENVELOPE && signature.size in 256..1024) { "发布清单签名结构无效" }
        require(Signature.getInstance("SHA256withRSA").run { initVerify(key); update(payload); verify(signature) }) { "发布清单签名校验失败" }
        val root = JSONObject(payload.toString(Charsets.UTF_8))
        require(root.getInt("schemaVersion") == 1) { "发布清单协议暂不支持" }
        val revision = root.getLong("revision")
        require(revision >= maxOf(1, minimumRevision)) { "发布清单版本回退，停止使用" }
        val releases = root.getJSONArray("releases")
        require(releases.length() in 1..100) { "发布数量无效" }
        val found = mutableListOf<ReleaseArtifact>(); val ids = mutableSetOf<String>()
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            val name = release.getString("versionName")
            require(name.matches(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}"))) { "发布版本无效" }
            val channel = release.getString("channel")
            require(channel in setOf("test", "stable", "experimental")) { "发布通道无效" }
            val features = optionalStrings(release.optJSONArray("features"))
            val fixes = optionalStrings(release.optJSONArray("fixes"))
            val artifacts = release.getJSONArray("artifacts")
            require(artifacts.length() in 1..20) { "安装包数量无效" }
            for (j in 0 until artifacts.length()) {
                val a = artifacts.getJSONObject(j)
                val id = a.getString("artifactId"); val pkg = a.getString("packageName"); val code = a.getLong("versionCode")
                val min = a.getInt("minSdk"); val profile = a.getString("compatibility"); val mode = a.getString("homeMode")
                val abis = strings(a.getJSONArray("abis")); val signers = strings(a.getJSONArray("signerSha256"))
                val size = a.getLong("bytes"); val hash = a.getString("sha256"); val url = a.getString("url")
                require(id.length in 1..120 && ids.add(id) && a.getString("batchId").length in 1..120) { "安装包标识重复或无效" }
                require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv") && code > 0) { "安装包身份不受信任" }
                require(profile in setOf("standard", "legacy14", "legacy19") && mode in setOf("standard", "relay")) { "安装包适配信息无效" }
                require((profile == "standard" && min >= 21) || (profile == "legacy14" && min == 14 && mode == "standard" && abis.isEmpty()) ||
                    (profile == "legacy19" && min == 19 && mode == "standard" && abis.isEmpty())) { "安装包系统档位不一致" }
                require(abis.distinct().size == abis.size && abis.all { it in setOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64") }) { "安装包架构无效" }
                require(signers.isNotEmpty() && signers.size <= 4 && signers.distinct().size == signers.size && signers.all { it.matches(Regex("[0-9a-f]{64}")) }) { "安装包签名摘要无效" }
                require(size in 1..MAX_APK_BYTES && hash.matches(Regex("[0-9a-f]{64}"))) { "安装包长度或摘要无效" }
                validateArtifactUrl(url)
                found.add(ReleaseArtifact(id, pkg, name, code, min, abis, signers.sorted(), size, hash, url, profile, mode, channel, revision, features, fixes))
            }
        }
        return SignedCatalog(revision, found)
    }
    fun validateArtifactUrl(value: String) {
        val uri = URI(value)
        require(uri.scheme == "https" && uri.host == "github.com" && uri.port == -1 && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path.startsWith("/BeatsAD/quiet-tv/releases/download/") && uri.path.endsWith(".apk") && uri.path.split('/').none { it == ".." || it == "." } &&
            !uri.path.contains('\\') && uri.path.none { it.code < 32 }) { "安装包地址不属于受信发布路径" }
    }
    private fun strings(array: JSONArray): List<String> { require(array.length() <= 16); return (0 until array.length()).map { array.getString(it) } }
    private fun optionalStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until minOf(array.length(), 16)).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }
}
