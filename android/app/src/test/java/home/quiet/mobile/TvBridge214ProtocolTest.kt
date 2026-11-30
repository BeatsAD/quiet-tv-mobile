package home.quiet.mobile

import com.sun.net.httpserver.HttpServer
import home.quiet.mobile.adb.AdbClient
import home.quiet.mobile.adb.AdbIdentity
import home.quiet.mobile.adb.AdbPacket
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.personal.TvBridgeClient
import home.quiet.mobile.personal.TvBridgeExport
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import home.quiet.mobile.ui.inputCandidates
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TvBridge214ProtocolTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun signalSourceChoicesWaitForDetectionAndKeepOnlyEligibleDefaults() {
        val inputs = JSONObject(
            """{"searchState":"SEARCHING","candidates":[
            {"id":"slow","group":"hdmi1","defaultEligible":true},
            {"id":"saved","group":"hdmi1","defaultEligible":true,"isDefault":true},
            {"id":"temporary","group":"hdmi2","directHdmi":true,"defaultEligible":false}]}"""
        )
        assertTrue(inputs.inputCandidates(true).isEmpty())
        inputs.put("searchState", "COMPLETE")
        assertEquals(listOf("saved"), inputs.inputCandidates(true).map { it.getString("id") })
        assertEquals(listOf("saved", "temporary"), inputs.inputCandidates(false).map { it.getString("id") })
    }

    @Test fun completedExportUsesSessionTicketAndSupportsLargeArchives() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val session = session(server.address.port)
        val ticket = "33333333-3333-4333-8333-333333333333"
        val size = 17L * 1024 * 1024
        val path = "/api/downloads/backup/$ticket"
        val receipt = JSONObject().put("operation", JSONObject().put("result",
            JSONObject().put("download", path.removePrefix("/")).put("bytes", size)))
        val export = requireNotNull(TvBridgeExport.fromReceipt(receipt, "backup", session))
        assertNull(TvBridgeExport.fromReceipt(receipt, "diagnostics", session))
        assertNull(TvBridgeExport.fromReceipt(JSONObject("""{"operation":{"taskId":"$ticket"}}"""), "backup", session))

        server.createContext(path) { request ->
            request.use {
                it.sendResponseHeaders(200, size)
                it.responseBody.use { body ->
                    val block = ByteArray(1024 * 1024) { 42 }
                    repeat(17) { body.write(block) }
                }
            }
        }
        server.start()
        try {
            val client = TvBridgeClient(session) { null }
            val file = temporary.newFile()
            client.download(export, file) {}
            assertEquals(size, file.length())
            file.inputStream().use { assertEquals(42, it.read()) }
            assertThrows(IOException::class.java) { client.download(export.copy(bytes = size - 1), file) {} }
            assertThrows(IllegalArgumentException::class.java) {
                client.download(export.copy(session = session.copy(androidUser = 1)), file) {}
            }
        } finally {
            server.stop(0)
        }
    }

    @Test fun exportStreamsAcrossAdbPacketBoundaries() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val session = session(listener.localPort).copy(useAdbTunnel = true)
            val path = "/api/downloads/diagnostics/33333333-3333-4333-8333-333333333333"
            val payload = ByteArray(10_000) { it.toByte() }
            val executor = Executors.newSingleThreadExecutor()
            try {
                val peer = executor.submit {
                    listener.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val input = socket.getInputStream()
                        val output = socket.getOutputStream()
                        assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(output)
                        val open = AdbPacket.readFrom(input)
                        assertEquals(AdbPacket.OPEN, open.command)
                        assertEquals("tcp:${session.port}", open.payload.toString(Charsets.UTF_8).trimEnd('\u0000'))
                        AdbPacket(AdbPacket.OKAY, 9, open.arg0).writeTo(output)
                        val request = AdbPacket.readFrom(input)
                        assertEquals(AdbPacket.WRTE, request.command)
                        assertTrue(request.payload.toString(Charsets.UTF_8).startsWith("GET $path HTTP/1.1"))
                        AdbPacket(AdbPacket.OKAY, 9, open.arg0).writeTo(output)
                        fun send(bytes: ByteArray) {
                            AdbPacket(AdbPacket.WRTE, 9, open.arg0, bytes).writeTo(output)
                            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                        }
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\n"
                        send(header.toByteArray())
                        send("\r\n".toByteArray() + payload.copyOfRange(0, 4_000))
                        send(payload.copyOfRange(4_000, 8_000))
                        send(payload.copyOfRange(8_000, payload.size))
                    }
                }
                AdbClient().use { adb ->
                    val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                    adb.connect(Endpoint(session.host, session.port), AdbIdentity(keys)) {}
                    val target = temporary.newFile()
                    TvBridgeClient(session) { adb }.download(TvBridgeExport(path, payload.size.toLong(), session), target) {}
                    assertArrayEquals(payload, target.readBytes())
                }
                peer.get(10, TimeUnit.SECONDS)
            } finally {
                executor.shutdownNow()
            }
        }
    }

    @Test fun backupUploadReadsTheSameTaskWhenTheServerClosesBeforeSendingTheReceipt() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val uploadId = "33333333-3333-4333-8333-333333333333"
        val payload = byteArrayOf(0x50, 0x4b, 3, 4, 42)
        val beginCalls = AtomicInteger()
        val uploadCalls = AtomicInteger()
        val taskCalls = AtomicInteger()
        var uploadedBytes = byteArrayOf()
        server.createContext("/api/settings") { request ->
            request.use {
                beginCalls.incrementAndGet()
                it.requestBody.readBytes()
                val reply = """{"operation":{"uploadId":"$uploadId"}}""".toByteArray()
                it.sendResponseHeaders(200, reply.size.toLong())
                it.responseBody.write(reply)
            }
        }
        server.createContext("/api/uploads/$uploadId") { request ->
            request.use {
                uploadedBytes = it.requestBody.readBytes()
                uploadCalls.incrementAndGet()
            }
        }
        server.createContext("/api/tasks/$uploadId") { request ->
            request.use {
                taskCalls.incrementAndGet()
                val reply = """{"taskId":"$uploadId","state":"completed","result":{"draftId":"draft"}}""".toByteArray()
                it.sendResponseHeaders(200, reply.size.toLong())
                it.responseBody.write(reply)
            }
        }
        server.start()
        try {
            val file = temporary.newFile().apply { writeBytes(payload) }
            val client = TvBridgeClient(session(server.address.port))
            val frame = TvBridgeFrame("", "generation", "revision", 0, JSONObject(), JSONObject(), JSONObject())
            val task = client.upload(frame, file, "backup", "backup.zip", "application/zip", apply = false)
            assertEquals("completed", task.getString("state"))
            assertEquals("draft", task.getJSONObject("result").getString("draftId"))
            assertEquals(1, beginCalls.get())
            assertEquals(1, uploadCalls.get())
            assertEquals(1, taskCalls.get())
            assertArrayEquals(payload, uploadedBytes)
        } finally {
            server.stop(0)
        }
    }

    private fun session(port: Int) = TvBridgeSession("fixture", 0, "home.quiet.tv", 10001, 10532,
        "127.0.0.1", port, "a".repeat(64), "http://127.0.0.1:$port")
}
