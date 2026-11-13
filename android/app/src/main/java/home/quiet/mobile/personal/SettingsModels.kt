package home.quiet.mobile.personal

import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.PersonalSettings
import java.net.URI
import java.net.InetAddress
import java.util.Base64
import org.json.JSONObject
import org.json.JSONArray

data class VerifiedServicePeer(val deviceKey: String, val androidUser: Int, val host: String, val packageName: String,
    val uid: Int, val versionCode: Long, val fingerprintHash: String, val signers: List<String> = emptyList())
class ServiceOffer private constructor(val peer: VerifiedServicePeer, val tvId: String, val origin: String, val certificatePin: String, val audience: String,
    val sessionId: String, internal val secret: ByteArray) : AutoCloseable {
    override fun close() { secret.fill(0) }
    override fun toString() = "ServiceOffer(tvId=$tvId)"
    companion object {
        fun parse(raw: String, peer: VerifiedServicePeer, now: Long = System.currentTimeMillis(), audience: String = "personal"): ServiceOffer {
            require(raw.toByteArray().size in 1..8192) { "连接二维码大小无效" }
            val j = JSONObject(raw)
            require(j.getString("kind") == "quiettv-service-binding" && j.getInt("protocol") == 1) { "这不是支持的 QuietTV 连接二维码" }
            val expires = j.getLong("expiresAt")
            require(expires > now && expires - now <= 300000) { "连接二维码已过期或时间无法核对，请在电视上刷新" }
            require(audience in setOf("personal", "remote", "child") && j.getString("audience") == audience) { "二维码授权用途与当前操作不同" }
            require(j.getString("packageName") == peer.packageName && j.getLong("uid") == peer.uid.toLong() && j.getLong("versionCode") == peer.versionCode &&
                j.getString("fingerprintSha256") == peer.fingerprintHash && peer.fingerprintHash.matches(Regex("[0-9a-f]{64}"))) { "二维码的应用、用户或固件与当前电视不匹配" }
            require(peer.signers.isNotEmpty() && PersonalWire.strings(j.getJSONArray("signerSha256"), 4) == peer.signers.toSet()) { "二维码应用签名与当前安装包不同" }
            require(peer.packageName in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa", "com.ts.launcher") && peer.deviceKey.matches(Regex("[0-9a-f]{64}")) && peer.androidUser >= 0)
            val origin = origin(j.getString("origin")); val uri = URI(origin)
            val host = requireNotNull(uri.host).removeSurrounding("[", "]").replace("%25", "%")
            Endpoint.parse(host, uri.port.toString())
            require(InetAddress.getByName(host) == InetAddress.getByName(peer.host)) { "二维码地址与当前电视不同，请重新连接目标电视" }
            val tvId = id(j.getString("tvId")); val session = id(j.getString("sessionId")); val pin = j.getString("certificateSpkiSha256")
            require(pin.matches(Regex("[0-9a-f]{64}"))) { "电视服务证书指纹无效" }
            val secret = Base64.getDecoder().decode(j.getString("oneTimeSecret"))
            require(secret.size in 16..64) { "二维码的一次性授权信息无效" }
            return ServiceOffer(peer, tvId, origin, pin, audience, session, secret)
        }
        internal fun id(value: String): String { require(value.matches(Regex("[a-zA-Z0-9_-]{16,80}"))) { "服务会话标识无效" }; return value }
        internal fun origin(value: String): String {
            val uri = URI(value)
            require(uri.scheme == "https" && uri.port in 1..65535 && uri.userInfo == null && uri.query == null && uri.fragment == null && uri.path in setOf("", "/") && value.none { it.code < 32 }) { "电视设置地址必须是明确的 HTTPS 服务" }
            return value.trimEnd('/')
        }
    }
}
data class ServiceBinding(val peer: VerifiedServicePeer, val tvId: String, val origin: String, val certificatePin: String, val bindingId: String,
    val audience: String = "personal", val scopes: Set<String> = emptySet()) {
    val storageScope get() = home.quiet.mobile.release.ApkInspector.sha256("${peer.deviceKey}|${peer.packageName}|${peer.uid}|$tvId|$audience".toByteArray())
    val credentialName get() = "tv-service:" + home.quiet.mobile.release.ApkInspector.sha256("$storageScope|$bindingId".toByteArray())
    fun json() = JSONObject().apply { put("schema", 1); put("deviceKey", peer.deviceKey); put("androidUser", peer.androidUser); put("host", peer.host)
        put("packageName", peer.packageName); put("uid", peer.uid); put("versionCode", peer.versionCode); put("fingerprintHash", peer.fingerprintHash); put("signers", JSONArray(peer.signers))
        put("tvId", tvId); put("origin", origin); put("certificatePin", certificatePin); put("bindingId", bindingId); put("audience", audience); put("scopes", JSONArray(scopes.sorted())) }.toString()
    companion object { fun parse(raw: String): ServiceBinding {
        val j = JSONObject(raw); require(j.getInt("schema") == 1)
        return ServiceBinding(VerifiedServicePeer(j.getString("deviceKey"), j.getInt("androidUser"), j.getString("host"), j.getString("packageName"), j.getInt("uid"), j.getLong("versionCode"), j.getString("fingerprintHash"), PersonalWire.strings(j.getJSONArray("signers"), 4).sorted()),
            ServiceOffer.id(j.getString("tvId")), ServiceOffer.origin(j.getString("origin")), j.getString("certificatePin").also { require(it.matches(Regex("[0-9a-f]{64}"))) }, ServiceOffer.id(j.getString("bindingId")), j.getString("audience"), PersonalWire.strings(j.getJSONArray("scopes"), 8))
    } }
}
data class SettingsCapabilities(val fields: Set<String>, val mediaKinds: Set<String>, val maximumMediaBytes: Long, val mediaIds: Set<String>)
data class SettingsSnapshot(val revision: Long, val values: JSONObject, val saved: Boolean)
data class PersonalLink(val status: String = "PREVIEW", val binding: ServiceBinding? = null, val capabilities: SettingsCapabilities? = null,
    val snapshot: SettingsSnapshot? = null, val loaded: Boolean = false, val message: String = "当前仅在手机预览", val appliedAt: Long = 0)
class SettingsConflict(val snapshot: SettingsSnapshot) : java.io.IOException("电视设置已被其他操作修改，本次调整未应用，请先读取并比较")
class SettingsRejected(message: String) : java.io.IOException(message)

object PersonalWire {
    private val defaults get() = JSONObject(PersonalSettings().json())
    val keys: Set<String> get() = defaults.keys().asSequence().toSet()
    private val mediaFields = setOf("wallpaper", "staticWallpaper", "saverMedia", "avatarImage")
    fun validate(values: JSONObject, allowed: Set<String>, mediaIds: Set<String>) {
        require(values.length() <= 40 && values.keys().asSequence().all { it in allowed && it in keys }) { "电视设置字段不受支持" }
        val defaults = defaults
        values.keys().forEach { key ->
            val value = values.get(key); val expected = defaults.get(key)
            require(when (expected) { is Boolean -> value is Boolean; is Int -> value is Int || value is Long && value in Int.MIN_VALUE..Int.MAX_VALUE; is String -> value is String; else -> false }) { "电视设置字段类型不匹配" }
            when (key) {
                "homeBlur", "secondBlur" -> require(values.getInt(key) in 0..100)
                "homeBrightness", "secondBrightness" -> require(values.getInt(key) in 20..100)
                "homeFade", "secondFade" -> require(values.getInt(key) in 0..1200)
                "rotation", "staticRotation" -> require(values.getInt(key) in listOf(0, 1, 5, 15, 30, 60))
                "saverWait" -> require(values.getInt(key) in listOf(0, 1, 5, 10, 15))
                "layout" -> require(value in setOf("classic", "gallery"))
                "greetingText" -> require(value is String && value.length <= 80 && value.none { it.code < 32 || it.code == 127 })
                in mediaFields -> require(value is String && (value.isEmpty() && key == "avatarImage" || value in mediaIds)) { "素材尚未完整传输或未在电视资料库中确认" }
            }
        }
    }
    fun patch(before: PersonalSettings, after: PersonalSettings, supported: Set<String>): JSONObject {
        val a = JSONObject(before.json()); val b = JSONObject(after.json())
        return JSONObject().apply { b.keys().forEach { key -> if (key in supported && a.get(key) != b.get(key)) put(key, b.get(key)) } }
    }
    fun strings(array: JSONArray, max: Int = 1000): Set<String> { require(array.length() <= max); return (0 until array.length()).map { array.getString(it) }.toSet() }
}
