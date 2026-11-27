package home.quiet.mobile.adb

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test fun packetRoundTripAndCorruption() {
        val output = ByteArrayOutputStream()
        AdbPacket(AdbPacket.WRTE, 12, 24, byteArrayOf(0, 127, -1)).writeTo(output)
        val read = AdbPacket.readFrom(ByteArrayInputStream(output.toByteArray()))
        assertEquals(12, read.arg0); assertArrayEquals(byteArrayOf(0, 127, -1), read.payload)
        val bad = output.toByteArray(); bad[24] = 8
        assertThrows(IllegalArgumentException::class.java) { AdbPacket.readFrom(ByteArrayInputStream(bad)) }
        val badMagic = output.toByteArray(); badMagic[20] = 0
        assertThrows(IllegalArgumentException::class.java) { AdbPacket.readFrom(ByteArrayInputStream(badMagic)) }
    }
    @Test fun rejectsUnboundedFramesBeforeAllocating() {
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(AdbPacket.WRTE)
            .putInt(1).putInt(1).putInt(Int.MAX_VALUE).putInt(0).putInt(AdbPacket.WRTE.inv()).array()
        assertThrows(IllegalArgumentException::class.java) { AdbPacket.readFrom(ByteArrayInputStream(header)) }
    }
    @Test fun addressValidationRejectsCommandAndPathInput() {
        assertEquals(5555, Endpoint.parse("192.168.1.12", "5555").port)
        assertEquals("::1", Endpoint.parse("[::1]", "1234").host)
        listOf("192.168.1.1;reboot", "http://192.168.1.1", "999.1.1.1", "电视地址").forEach {
            assertThrows(IllegalArgumentException::class.java) { Endpoint.parse(it, "5555") }
        }
        assertThrows(IllegalArgumentException::class.java) { Endpoint.parse("127.0.0.1", "65536") }
    }
    @Test fun legacyUserFallbackRequiresOneExplicitResumedUser() {
        assertEquals(10, parseForegroundUser("mResumedActivity: ActivityRecord{abc u10 package.name/.Home t2}"))
        assertEquals(0, parseForegroundUser("mResumedActivity: ActivityRecord{a u0 pkg/.Home}\nmResumedActivity: ActivityRecord{b u0 pkg/.Home}"))
        listOf("mResumedActivity: null", "mResumedActivity: ActivityRecord{abc package.name/.Home}", "mResumedActivity: ActivityRecord{a u0 pkg/.Home}\nmResumedActivity: ActivityRecord{b u10 pkg/.Home}").forEach {
            assertThrows(java.io.IOException::class.java) { parseForegroundUser(it) }
        }
    }
    @Test fun requiredTlsNeverSendsTraditionalAuthorization() {
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val peer = executor.submit<Boolean> { listener.accept().use { socket ->
                    socket.soTimeout = 5000
                    AdbPacket.readFrom(socket.getInputStream())
                    AdbPacket(AdbPacket.AUTH, 1, 0, ByteArray(20)).writeTo(socket.getOutputStream())
                    socket.getInputStream().read() == -1
                } }
                AdbClient().use { client -> assertThrows(IllegalArgumentException::class.java) {
                    client.connect(Endpoint("127.0.0.1", listener.localPort), identity(), requireTls = true) { fail("No traditional prompt") }
                } }
                assertTrue(peer.get(5, TimeUnit.SECONDS))
            } finally { executor.shutdownNow() }
        }
    }
    @Test fun rsaSignatureAndAndroidPublicKeyEncoding() {
        val identity = identity()
        val token = ByteArray(20) { it.toByte() }
        val signature = identity.sign(token)
        val verifier = Signature.getInstance("NONEwithRSA")
        verifier.initVerify(identity.pair.public)
        verifier.update(byteArrayOf(0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0x00,0x04,0x14) + token)
        assertTrue(verifier.verify(signature))
        val wire = identity.publicKey().toString(Charsets.UTF_8)
        assertTrue(wire.endsWith("\u0000"))
        val public = Base64.getDecoder().decode(wire.substringBefore(' '))
        assertEquals(524, public.size)
        val b = ByteBuffer.wrap(public).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, b.int)
        b.position(520); assertEquals(65537, b.int)
        assertThrows(IllegalArgumentException::class.java) { identity.sign(byteArrayOf(1)) }
    }
    @Test fun authenticatesAndReadsIdentityWithoutSendingWrites() {
        val identity = identity()
        ServerSocket(0).use { server ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val remote = executor.submit<List<String>> {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream(); val output = socket.getOutputStream()
                        assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                        val challenge = ByteArray(20) { (it + 3).toByte() }
                        AdbPacket(AdbPacket.AUTH, 1, 0, challenge).writeTo(output)
                        val signed = AdbPacket.readFrom(input)
                        assertEquals(2, signed.arg0); assertArrayEquals(identity.sign(challenge), signed.payload)
                        AdbPacket(AdbPacket.AUTH, 1, 0, challenge).writeTo(output)
                        assertArrayEquals(identity.publicKey(), AdbPacket.readFrom(input).payload)
                        AdbPacket(AdbPacket.CNXN, 0x01000000, 4096, "device::".toByteArray()).writeTo(output)
                        val answers = listOf("Vendor", "TestTV", "31", "12", "armeabi-v7a", "vendor/device/build", "test-serial", "10")
                        answers.map { answer ->
                            val open = AdbPacket.readFrom(input)
                            assertEquals(AdbPacket.OPEN, open.command)
                            val command = open.payload.toString(Charsets.UTF_8).trimEnd('\u0000')
                            assertTrue(command.startsWith("shell:getprop ro.") || command == "shell:am get-current-user")
                            if (open.arg0 > 1) AdbPacket(AdbPacket.CLSE, 0, open.arg0 - 1).writeTo(output)
                            AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                            AdbPacket(AdbPacket.WRTE, 99, open.arg0, "$answer\n".toByteArray()).writeTo(output)
                            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                            command
                        }
                    }
                }
                val endpoint = Endpoint("127.0.0.1", server.localPort)
                var authorizationPrompted = false
                AdbClient().use { client ->
                    client.connect(endpoint, identity) { authorizationPrompted = true }
                    val device = client.inspect(endpoint)
                    assertEquals("TestTV", device.model); assertEquals(10, device.user)
                    assertEquals("armeabi-v7a", device.abi); assertTrue(device.uniqueIdentity)
                }
                assertTrue(authorizationPrompted); assertEquals(8, remote.get(8, TimeUnit.SECONDS).size)
            } finally { executor.shutdownNow() }
        }
    }
    @Test fun typedCommandsRequireTheirOwnExitMarkerAndRejectNonzeroStatus() {
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val server = executor.submit { listener.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = socket.getInputStream(); val output = socket.getOutputStream()
                    assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                    AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(output)
                    listOf(19, 4, 21).forEachIndexed { index, key ->
                        val open = AdbPacket.readFrom(input)
                        assertEquals(AdbPacket.OPEN, open.command)
                        val command = open.payload.toString(Charsets.UTF_8)
                        assertTrue(command.startsWith("shell:( input keyevent $key );"))
                        assertTrue(command.contains("; echo; echo"))
                        val marker = requireNotNull(Regex("QT[a-f0-9]{32}").find(command)).value
                        AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                        val response = when (index) { 0 -> "$marker:0"; 1 -> "QTwrong:0"; else -> "$marker:7" }
                        AdbPacket(AdbPacket.WRTE, 99, open.arg0, "output\r\n$response\r\n".toByteArray()).writeTo(output)
                        assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                    }
                } }
                AdbClient().use { client ->
                    client.connect(Endpoint("127.0.0.1", listener.localPort), identity()) {}
                    client.key(RemoteKey.Up)
                    assertThrows(java.io.IOException::class.java) { client.key(RemoteKey.Back) }
                    val rejected = assertThrows(CommandRejectedException::class.java) { client.key(RemoteKey.Left) }
                    assertEquals(7, rejected.exitCode)
                }
                server.get(10, TimeUnit.SECONDS)
            } finally { executor.shutdownNow() }
        }
    }
    @Test fun tlsRequirementDoesNotFallBackToAnotherProtocol() {
        ServerSocket(0).use { server ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val remote = executor.submit { server.accept().use { socket ->
                    AdbPacket.readFrom(socket.getInputStream())
                    AdbPacket(AdbPacket.STLS, 0x01000000, 0).writeTo(socket.getOutputStream())
                } }
                AdbClient().use { client ->
                    val error = assertThrows(java.io.IOException::class.java) { client.connect(Endpoint("127.0.0.1", server.localPort), identity()) {} }
                    assertTrue(error.message!!.contains("TLS"))
                }
                remote.get(5, TimeUnit.SECONDS)
            } finally { executor.shutdownNow() }
        }
    }
    @Test fun unsupportedHomeLookupRemainsReadOnlyAndKeepsOtherQueriesUsable() {
        ServerSocket(0).use { listener ->
            val executor=Executors.newSingleThreadExecutor()
            try {
                val server=executor.submit { listener.accept().use { socket ->
                    socket.soTimeout=5000
                    val input=socket.getInputStream();val output=socket.getOutputStream()
                    AdbPacket.readFrom(input);AdbPacket(AdbPacket.CNXN,0x01000000,4096).writeTo(output)
                    repeat(4) { index ->
                        val open=AdbPacket.readFrom(input);assertEquals(AdbPacket.OPEN,open.command)
                        val command=open.payload.toString(Charsets.UTF_8)
                        assertFalse(command.contains("set-home-activity --user"))
                        val response=when(index) {
                            0 -> {assertEquals("shell:cmd package help\u0000",command);"unknown command set-home-activity"}
                            1 -> {assertEquals("shell:cmd package help\u0000",command);"  set-home-activity [--user USER_ID] TARGET"}
                            2 -> {assertTrue(command.contains("resolve-activity --brief --user 10"));"rejected\n"+Regex("QT[a-f0-9]{32}").find(command)!!.value+":1"}
                            else -> {assertEquals("shell:getprop ro.product.cpu.abilist\u0000",command);"arm64-v8a,armeabi-v7a"}
                        }
                        AdbPacket(AdbPacket.OKAY,99,open.arg0).writeTo(output)
                        AdbPacket(AdbPacket.WRTE,99,open.arg0,(response+"\n").toByteArray()).writeTo(output)
                        assertEquals(AdbPacket.OKAY,AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CLSE,99,open.arg0).writeTo(output)
                    }
                } }
                AdbClient().use { client ->
                    client.connect(Endpoint("127.0.0.1",listener.localPort),identity()){}
                    assertFalse(client.canSetHome(19))
                    assertFalse(client.canSetHome(28));assertTrue(client.canSetHome(28))
                    assertNull(client.defaultHome(10,28))
                    assertEquals(listOf("arm64-v8a","armeabi-v7a"),client.supportedAbis())
                }
                server.get(10,TimeUnit.SECONDS)
            } finally {executor.shutdownNow()}
        }
    }
    @Test fun connectionProbeIsReadOnlyAndPreservesAResponsiveSession() {
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val peer = executor.submit {
                    listener.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream()
                        val output = socket.getOutputStream()
                        assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(output)
                        repeat(3) { index ->
                            val request = AdbPacket.readFrom(input)
                            assertEquals(AdbPacket.OPEN, request.command)
                            assertEquals("shell:am get-current-user", request.payload.toString(Charsets.UTF_8).trimEnd('\u0000'))
                            if (index < 2) {
                                AdbPacket(AdbPacket.OKAY, 99, request.arg0).writeTo(output)
                                AdbPacket(AdbPacket.WRTE, 99, request.arg0, "10\n".toByteArray()).writeTo(output)
                                assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                                AdbPacket(AdbPacket.CLSE, 99, request.arg0).writeTo(output)
                            } else {
                                // Stop replying and verify the probe closes this stalled connection.
                                assertEquals(-1, input.read())
                            }
                        }
                    }
                }
                AdbClient().use { client ->
                    client.connect(Endpoint("127.0.0.1", listener.localPort), identity()) {}
                    assertFalse(client.probeCurrentUser(0))
                    assertTrue(client.probeCurrentUser(10))
                    assertFalse(client.probeCurrentUser(10, timeoutMs = 500))
                }
                peer.get(5, TimeUnit.SECONDS)
            } finally {
                executor.shutdownNow()
            }
        }
    }

    private fun identity() = AdbIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())
}
