package home.quiet.mobile.adb

import java.io.Closeable
import java.io.IOException
import java.math.BigInteger
import java.net.*
import java.security.*
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.*
import io.github.muntashirakon.adb.MobilePairingContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt

/** ADB's self-signed, mutually authenticated TLS is separate from HTTPS/system trust. */
object AdbTls {
    fun certificate(identity: AdbIdentity): X509Certificate {
        val now = System.currentTimeMillis()
        val name = X500Name("CN=QuietTV Mobile ADB")
        val serial = BigInteger(1, MessageDigest.getInstance("SHA-256").digest(identity.pair.public.encoded).copyOfRange(0, 16)).max(BigInteger.ONE)
        return JcaX509CertificateConverter().getCertificate(JcaX509v3CertificateBuilder(name, serial, Date(now - 300000),
            Date(now + TimeUnit.DAYS.toMillis(3650)), name, identity.pair.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").build(identity.pair.private)))
    }
    fun context(identity: AdbIdentity): SSLContext {
        val cert = certificate(identity)
        val keys = object : X509ExtendedKeyManager() {
            override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = if (type == "RSA") arrayOf("phone") else null
            override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = if (types?.contains("RSA") == true) "phone" else null
            override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = getClientAliases(type, issuers)
            override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) = if (type == "RSA") "phone" else null
            override fun getCertificateChain(alias: String?) = if (alias == "phone") arrayOf(cert) else null
            override fun getPrivateKey(alias: String?) = if (alias == "phone") identity.pair.private else null
        }
        val trust = object : X509TrustManager {
            // adbd uses self-signed certificates; pairing authenticates the exchanged key using
            // SPAKE2 plus TLS exported keying material. Never install this manager globally.
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) { require(!chain.isNullOrEmpty()) }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) { require(!chain.isNullOrEmpty()) }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        return SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider()).apply { init(arrayOf(keys), arrayOf(trust), SecureRandom()) }
    }
    fun upgrade(socket: Socket, identity: AdbIdentity, endpoint: Endpoint): Socket = try {
        (context(identity).socketFactory.createSocket(socket, endpoint.host, endpoint.port, true) as SSLSocket).apply {
            enabledProtocols = arrayOf("TLSv1.3"); soTimeout = 30000; startHandshake()
        }
    } catch (e: GeneralSecurityException) { throw IOException("TLS 身份或加密通道无法建立，请重新配对并核对端口", e) }
      catch (e: LinkageError) { throw IOException("当前手机架构的 TLS 运行库不可用", e) }
}

/** Gives the pairing library a cancellable, bounded connection; only one remote TCP socket. */
private class PairingRelay(endpoint: Endpoint) : Closeable {
    private val upstream = Socket()
    private val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    private val workers = Executors.newFixedThreadPool(2)
    private val timer = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var downstream: Socket? = null
    @Volatile private var closed = false
    val port: Int get() = listener.localPort
    init {
        listener.soTimeout = 30000
        timer.schedule({ close() }, 30, TimeUnit.SECONDS)
        workers.execute {
            try {
                val local = listener.accept(); downstream = local
                if (closed) { local.close(); return@execute }
                upstream.connect(InetSocketAddress(endpoint.host, endpoint.port), 8000)
                upstream.soTimeout = 30000; local.soTimeout = 30000
                workers.execute { copy(upstream, local) }; copy(local, upstream)
            } catch (_: IOException) { close() }
              catch (_: java.util.concurrent.RejectedExecutionException) { close() }
        }
    }
    private fun copy(source: Socket, target: Socket) {
        try {
            val input = source.getInputStream(); val out = target.getOutputStream(); val buffer = ByteArray(8192)
            while (!closed) { val n = input.read(buffer); if (n == -1) break; out.write(buffer, 0, n); out.flush() }
        } catch (_: IOException) { } finally { close() }
    }
    override fun close() {
        closed = true
        runCatching { listener.close() }; runCatching { upstream.close() }; runCatching { downstream?.close() }
        workers.shutdownNow(); timer.shutdownNow()
    }
}
class AdbPairing : Closeable {
    @Volatile private var active: Closeable? = null
    @Volatile private var closed = false
    fun pair(endpoint: Endpoint, code: ByteArray, identity: AdbIdentity) {
        require(code.size == 6 && code.all { it in 48..57 }) { "请输入电视显示的六位配对码" }
        var context: MobilePairingContext? = null
        try {
            check(!closed) { "配对已取消" }
            val relay = PairingRelay(endpoint); active = relay
            if (closed) { relay.close(); throw IOException("配对已取消") }
            context = MobilePairingContext("127.0.0.1", relay.port, code, identity.pair.private, AdbTls.certificate(identity), "QuietTV-Mobile")
            context.start()
            if (closed) throw IOException("配对已取消，授权结果待核对")
        } catch (e: GeneralSecurityException) { throw IOException("配对加密身份无法建立，请重新打开电视配对页面", e) }
          catch (e: LinkageError) { throw IOException("当前手机架构的配对运行库不可用", e) }
          catch (e: IOException) { throw IOException("配对未完成，请核对有效配对码与配对端口；不自动重试", e) }
        finally { code.fill(0); active?.close(); active = null; runCatching { context?.close() } }
    }
    override fun close() { closed = true; active?.close() }
}
