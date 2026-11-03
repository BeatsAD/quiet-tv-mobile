package io.github.muntashirakon.adb

import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.*
import java.io.*
import java.net.*
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.concurrent.*
import javax.net.ssl.*
import org.conscrypt.Conscrypt
import org.junit.Assert.*
import org.junit.Test

/** Real phone crypto + loopback endpoints only. No TV address, authorization or system action. */
class TlsPairingTest {
    private fun phoneIdentity() = IdentityStore(InstrumentationRegistry.getInstrumentation().targetContext).load()
    private fun temporaryIdentity() = AdbIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())
    @Test fun stlsUpgradesTheSameConnectionAndUsesThePhoneIdentity() {
        val phone = phoneIdentity()
        val serverIdentity = temporaryIdentity()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val worker = Executors.newSingleThreadExecutor()
            try {
                val server = worker.submit<Boolean> { listener.accept().use { raw ->
                    raw.soTimeout = 5000
                    assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(raw.getInputStream()).command)
                    AdbPacket(AdbPacket.STLS, 0x01000000, 0).writeTo(raw.getOutputStream())
                    assertEquals(AdbPacket.STLS, AdbPacket.readFrom(raw.getInputStream()).command)
                    (AdbTls.context(serverIdentity).socketFactory.createSocket(raw, "127.0.0.1", listener.localPort, true) as SSLSocket).use { tls ->
                        tls.useClientMode = false; tls.needClientAuth = true; tls.enabledProtocols = arrayOf("TLSv1.3"); tls.soTimeout = 5000
                        tls.startHandshake()
                        assertEquals("TLSv1.3", tls.session.protocol)
                        assertArrayEquals(phone.pair.public.encoded, tls.session.peerCertificates.first().publicKey.encoded)
                        AdbPacket(AdbPacket.CNXN, 0x01000000, 4096, "device::".toByteArray()).writeTo(tls.outputStream)
                    }; true
                } }
                AdbClient(AdbTls::upgrade).use { it.connect(Endpoint("127.0.0.1", listener.localPort), phone, requireTls = true) { fail("TLS should not request traditional authorization") } }
                assertTrue(server.get(10, TimeUnit.SECONDS))
            } finally { worker.shutdownNow() }
        }
    }
    private fun packet(input: DataInputStream, expected: Int): ByteArray {
        assertEquals(1, input.readUnsignedByte()); assertEquals(expected, input.readUnsignedByte())
        val size = input.readInt(); require(size in 1..16384)
        return ByteArray(size).also(input::readFully)
    }
    private fun send(out: DataOutputStream, type: Int, bytes: ByteArray) { out.writeByte(1); out.writeByte(type); out.writeInt(bytes.size); out.write(bytes); out.flush() }
    private fun pairingCase(clientCode: String): Boolean {
        val serverIdentity = temporaryIdentity()
        val phone = phoneIdentity()
        val listener = AdbTls.context(serverIdentity).serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        listener.enabledProtocols = arrayOf("TLSv1.3"); listener.needClientAuth = true; listener.soTimeout = 5000
        val worker = Executors.newSingleThreadExecutor()
        try {
            val server = worker.submit<Boolean> {
                (listener.accept() as SSLSocket).use { socket ->
                    socket.soTimeout = 5000; socket.startHandshake()
                    val exported = Conscrypt.exportKeyingMaterial(socket, "adb-label\u0000", null, 64)
                    val password = "123456".toByteArray() + exported
                    val auth = requireNotNull(PairingAuthCtx.createBob(password)); password.fill(0); exported.fill(0)
                    try {
                        val input = DataInputStream(socket.inputStream); val output = DataOutputStream(socket.outputStream)
                        val hello = packet(input, 0)
                        send(output, 0, auth.msg)
                        check(auth.initCipher(hello))
                        val encrypted = packet(input, 1)
                        val peer = auth.decrypt(encrypted)
                        if (peer == null) return@submit false
                        assertEquals(8192, peer.size); assertEquals(0, peer[0].toInt())
                        val guid = ByteArray(8192); guid[0] = 1
                        "local-test-only".toByteArray().copyInto(guid, 1)
                        send(output, 1, requireNotNull(auth.encrypt(guid)))
                        peer.fill(0); guid.fill(0); true
                    } finally { auth.destroy() }
                }
            }
            var success = false
            val code = clientCode.toByteArray()
            AdbPairing().use { pairing ->
                try { pairing.pair(Endpoint("127.0.0.1", listener.localPort), code, phone); success = true }
                catch (e: IOException) { assertFalse(e.message.orEmpty().contains(clientCode)) }
            }
            assertTrue(code.all { it == 0.toByte() })
            assertEquals(success, server.get(10, TimeUnit.SECONDS))
            return success
        } finally { listener.close(); worker.shutdownNow() }
    }
    @Test fun pairingExchangesAuthenticatedPeerInfo() { assertTrue(pairingCase("123456")) }
    @Test fun wrongPairingCodeNeverCompletesAuthorization() { assertFalse(pairingCase("654321")) }
    @Test fun cancellingPairingClosesThePendingNetworkOperation() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val accepted = CountDownLatch(1); val workers = Executors.newFixedThreadPool(2)
            val pairing = AdbPairing()
            try {
                val server = workers.submit { listener.accept().use { socket -> socket.soTimeout = 5000; accepted.countDown(); while (socket.inputStream.read() != -1) { } } }
                val client = workers.submit<Boolean> { try { pairing.pair(Endpoint("127.0.0.1", listener.localPort), "123456".toByteArray(), phoneIdentity()); true } catch (_: IOException) { false } }
                assertTrue(accepted.await(5, TimeUnit.SECONDS)); pairing.close()
                assertFalse(client.get(5, TimeUnit.SECONDS)); server.get(5, TimeUnit.SECONDS)
            } finally { pairing.close(); workers.shutdownNow() }
        }
    }
}
