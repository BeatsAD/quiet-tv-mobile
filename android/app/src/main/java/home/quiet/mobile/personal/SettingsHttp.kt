package home.quiet.mobile.personal

import android.annotation.SuppressLint
import home.quiet.mobile.release.ApkInspector
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import org.json.JSONObject

internal data class ServiceReply(val status: Int, val json: JSONObject, val requestId: String)

/** Each instance trusts one QR-pinned service key; global HTTPS trust remains unchanged. */
class SettingsHttp(private val origin: String, pin: String, private val peer: VerifiedServicePeer) : Closeable {
    @Volatile private var closed = false
    @Volatile private var active: HttpsURLConnection? = null
    private val factory = SSLContext.getInstance("TLS").apply {
        val manager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) { throw java.security.cert.CertificateException("此连接不接受客户端证书") }
            @SuppressLint("CustomX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("电视未提供服务证书")
                leaf.checkValidity()
                if (ApkInspector.sha256(leaf.publicKey.encoded) != pin) throw java.security.cert.CertificateException("电视服务证书与已确认二维码不同")
            }
        }
        init(null, arrayOf(manager), SecureRandom())
    }.socketFactory
    init { ServiceOffer.origin(origin); require(pin.matches(Regex("[0-9a-f]{64}"))) }
    @Synchronized internal fun json(method: String, path: String, secret: ByteArray, pairing: Boolean = false,
        body: JSONObject? = null, requestId: String = UUID.randomUUID().toString(), activeCheck: () -> Unit = {}): ServiceReply {
        require(method in setOf("GET", "POST", "DELETE"))
        val bytes = body?.toString()?.toByteArray()
        require(bytes == null || bytes.size <= 65536) { "设置请求大小超限" }
        return request(method, path, secret, pairing, requestId, activeCheck, bytes?.size?.toLong(), { out -> if (bytes != null) out.write(bytes) }) { status, input ->
            val out = ByteArrayOutputStream(); val b = ByteArray(8192)
            while (true) { activeCheck(); val n = input.read(b); if (n == -1) break
                require(out.size() + n <= 262144) { "电视设置响应超限" }; out.write(b, 0, n)
            }
            ServiceReply(status, JSONObject(out.toString("UTF-8")), requestId)
        }
    }
    @Synchronized internal fun upload(path: String, secret: ByteArray, file: File, requestId: String, activeCheck: () -> Unit, progress: (Long) -> Unit): ServiceReply =
        request("PUT", path, secret, false, requestId, activeCheck, file.length(), { out ->
            file.inputStream().use { input -> val b = ByteArray(65536); var count = 0L
                while (true) { activeCheck(); val n = input.read(b); if (n == -1) break; count += n; require(count <= file.length()) { "素材文件长度已变化" }; out.write(b, 0, n); progress(count) }
                require(count == file.length()) { "素材文件读取不完整" }
            }
        }) { status, input ->
            val out = ByteArrayOutputStream(); val b = ByteArray(4096)
            while (true) { activeCheck(); val n = input.read(b); if (n == -1) break; require(out.size() + n <= 65536); out.write(b, 0, n) }
            ServiceReply(status, JSONObject(out.toString("UTF-8")), requestId)
        }
    private fun <T> request(method: String, path: String, secret: ByteArray, pairing: Boolean, requestId: String, check: () -> Unit,
        length: Long?, send: (java.io.OutputStream) -> Unit, read: (Int, java.io.InputStream) -> T): T {
        check(!closed) { "设置连接已关闭" }; check()
        require(path.startsWith("/quiettv-mobile/v1/") && path.matches(Regex("/[a-zA-Z0-9_/-]+")) && !path.contains("..")) { "设置服务路径无效" }
        require(secret.size in 16..64 && requestId.matches(Regex("[a-f0-9-]{36}")))
        val c = URL(origin + path).openConnection() as HttpsURLConnection; active = c
        try {
            c.sslSocketFactory = factory
            // The platform still verifies the hostname/SAN, in addition to the scoped SPKI check.
            c.instanceFollowRedirects = false; c.connectTimeout = 8000; c.readTimeout = 15000; c.requestMethod = method
            c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("Accept-Encoding", "identity")
            c.setRequestProperty("Authorization", (if (pairing) "Pairing " else "Bearer ") + Base64.getEncoder().encodeToString(secret))
            c.setRequestProperty("X-QuietTV-Request", requestId)
            val target = JSONObject().put("packageName", peer.packageName).put("uid", peer.uid).put("versionCode", peer.versionCode)
                .put("fingerprintSha256", peer.fingerprintHash).put("signerSha256", org.json.JSONArray(peer.signers))
            c.setRequestProperty("X-QuietTV-Context", Base64.getEncoder().encodeToString(target.toString().toByteArray()))
            if (length != null) { c.doOutput = true; c.setRequestProperty("Content-Type", if (method == "PUT") "application/octet-stream" else "application/json; charset=utf-8"); c.setFixedLengthStreamingMode(length); c.outputStream.use(send) }
            check(); val status = c.responseCode
            require(status !in 300..399) { "设置服务不允许跳转到其他地址" }
            require(c.getHeaderField("Content-Encoding").let { it == null || it == "identity" }) { "设置服务响应编码不受支持" }
            val input = if (status in 200..299) c.inputStream else c.errorStream
            return (input ?: throw IOException("设置服务没有返回可核对的回执")).use { read(status, it) }
        } finally { c.disconnect(); if (active === c) active = null }
    }
    override fun close() { closed = true; active?.disconnect(); active = null }
}
