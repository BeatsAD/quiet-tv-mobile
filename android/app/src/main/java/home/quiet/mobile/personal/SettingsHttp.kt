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
class SettingsHttp(private val origin: String, pin: String, private val peer: VerifiedServicePeer,
    private val socketDial: ((String, Int) -> java.net.Socket)? = null) : Closeable {
    @Volatile private var closed = false
    @Volatile private var active: HttpsURLConnection? = null
    @Volatile private var activeSocket: java.net.Socket? = null
    private val factory = SSLContext.getInstance("TLS").apply {
        val manager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) { throw java.security.cert.CertificateException("此连接不接受客户端证书") }
            @SuppressLint("CustomX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("电视未提供服务证书")
                leaf.checkValidity()
                if (ApkInspector.sha256(leaf.publicKey.encoded) != pin) throw java.security.cert.CertificateException("电视服务证书与已确认二维码不同")
                if (socketDial != null) {
                    val expected = java.net.InetAddress.getByName(java.net.URI(origin).host)
                    if (leaf.subjectAlternativeNames.orEmpty().none { it.size >= 2 && it[0] == 7 && runCatching { java.net.InetAddress.getByName(it[1].toString()) == expected }.getOrDefault(false) })
                        throw java.security.cert.CertificateException("电视服务证书地址不匹配")
                }
            }
        }
        init(null, arrayOf(manager), SecureRandom())
    }.socketFactory
    init { ServiceOffer.origin(origin); require(pin.matches(Regex("[0-9a-f]{64}"))) }
    /** Candidate authenticated TV endpoint switches only to its own verified adbd.
     * The returned stream still requires the phone's independent ADB handshake. */
    internal fun openAdbTunnel(binding: ServiceBinding, secret: ByteArray, check: () -> Unit): java.net.Socket {
        check(!closed && socketDial != null && binding.audience == "remote" && "remote.bridge" in binding.scopes)
        val u = java.net.URI(origin); val raw = requireNotNull(socketDial).invoke(u.host, u.port); activeSocket = raw
        try {
            check(); check(!closed)
            val tls = factory.createSocket(raw, u.host, u.port, true) as javax.net.ssl.SSLSocket; activeSocket = tls; tls.soTimeout = 15000; tls.startHandshake()
            val request = UUID.randomUUID().toString()
            val target = JSONObject().put("packageName", peer.packageName).put("uid", peer.uid).put("versionCode", peer.versionCode).put("fingerprintSha256", peer.fingerprintHash).put("signerSha256", org.json.JSONArray(peer.signers))
            tls.outputStream.write(("CONNECT /quiettv-mobile/v1/remote/adb HTTP/1.1\r\nHost: ${u.rawAuthority}\r\nAuthorization: Bearer ${Base64.getEncoder().encodeToString(secret)}\r\nX-QuietTV-Request: $request\r\nX-QuietTV-Context: ${Base64.getEncoder().encodeToString(target.toString().toByteArray())}\r\nConnection: Upgrade\r\nUpgrade: quiettv-adb-v1\r\n\r\n").toByteArray()); tls.outputStream.flush()
            // Do not buffer past the end of HTTP headers: the next byte belongs to ADB.
            fun line(): String { val bytes = ByteArrayOutputStream(); while(true) { check(); val n = tls.inputStream.read(); require(n >= 0 && bytes.size() < 4096); if(n == 10) break; if(n != 13) bytes.write(n) }; return bytes.toString("US-ASCII") }
            require(line().startsWith("HTTP/1.1 101 ")) { "电视未批准此手机的远程 ADB 桥接" }
            val headers = linkedMapOf<String,String>(); var size = 0
            while(true) { val l = line(); if(l.isEmpty()) break; size += l.length; require(size <= 16384 && ':' in l); val key = l.substringBefore(':').lowercase(); require(key !in headers); headers[key] = l.substringAfter(':').trim() }
            require(headers["upgrade"] == "quiettv-adb-v1" && headers["x-quiettv-request"] == request && headers["x-quiettv-binding"] == binding.bindingId && headers["x-quiettv-tv"] == binding.tvId && headers["x-quiettv-context"] == Base64.getEncoder().encodeToString(target.toString().toByteArray())) { "远程桥接回执与绑定目标不同" }
            check(); return tls
        } catch(e: Exception) { activeSocket?.close(); activeSocket = null; raw.close(); throw e }
    }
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
        if (socketDial != null) {
            val u = java.net.URI(origin); val socket = socketDial.invoke(u.host, u.port); activeSocket = socket
            try {
                check(!closed); check()
                val tls = factory.createSocket(socket, u.host, u.port, true) as javax.net.ssl.SSLSocket; activeSocket = tls
                tls.soTimeout = 15000; tls.startHandshake()
                val target = JSONObject().put("packageName", peer.packageName).put("uid", peer.uid).put("versionCode", peer.versionCode).put("fingerprintSha256", peer.fingerprintHash).put("signerSha256", org.json.JSONArray(peer.signers))
                val auth = (if (pairing) "Pairing " else "Bearer ") + Base64.getEncoder().encodeToString(secret)
                val headers = buildString {
                    append("$method $path HTTP/1.1\r\nHost: ${u.rawAuthority}\r\nAccept: application/json\r\nAccept-Encoding: identity\r\nConnection: close\r\nAuthorization: $auth\r\nX-QuietTV-Request: $requestId\r\nX-QuietTV-Context: ${Base64.getEncoder().encodeToString(target.toString().toByteArray())}\r\n")
                    if (length != null) append("Content-Length: $length\r\nContent-Type: ${if(method == "PUT") "application/octet-stream" else "application/json; charset=utf-8"}\r\n")
                    append("\r\n")
                }
                val output = tls.outputStream; output.write(headers.toByteArray(Charsets.UTF_8)); if(length != null) send(output); output.flush(); check()
                val input = java.io.BufferedInputStream(tls.inputStream)
                fun line(): String { val out = ByteArrayOutputStream(); while(true) { val n = input.read(); require(n >= 0 && out.size() < 8192); if(n == 10) break; if(n != 13) out.write(n) }; return out.toString("US-ASCII") }
                val statusLine = line().split(' '); require(statusLine.size >= 2 && statusLine[0] == "HTTP/1.1"); val status = statusLine[1].toInt(); require(status in 200..599 && status !in 300..399)
                val responseHeaders = linkedMapOf<String,String>(); var size = 0
                while(true) { val l = line(); if(l.isEmpty()) break; size += l.length; require(size <= 32768 && ':' in l); val key = l.substringBefore(':').lowercase(); require(key !in responseHeaders); responseHeaders[key] = l.substringAfter(':').trim() }
                require(responseHeaders["transfer-encoding"] == null && responseHeaders["content-encoding"].let { it == null || it == "identity" }) { "远程服务响应必须提供明确长度且不压缩" }
                val count = responseHeaders["content-length"]?.toLongOrNull(); require(count != null && count in 2..262144) { "远程服务响应长度无效" }
                val bytes = ByteArray(count.toInt()); java.io.DataInputStream(input).readFully(bytes); check()
                return bytes.inputStream().use { read(status, it) }
            } finally { activeSocket?.close(); activeSocket = null; socket.close() }
        }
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
    override fun close() { closed = true; active?.disconnect(); active = null; activeSocket?.close(); activeSocket = null }
}
