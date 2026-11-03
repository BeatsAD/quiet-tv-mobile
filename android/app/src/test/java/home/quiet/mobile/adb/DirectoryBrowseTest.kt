package home.quiet.mobile.adb

import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class DirectoryBrowseTest {
    @Test fun absoluteNavigationKeepsRootAndRejectsTraversalWithoutExpandingWrites() {
        assertNull(RemotePaths.parent("/"))
        assertEquals("/", RemotePaths.parent("/sdcard"))
        assertEquals("/sdcard/Pictures", RemotePaths.parent("/sdcard/Pictures/旅行相册"))
        assertEquals("/storage/9C33-6B12/家庭视频", RemotePaths.directory("/storage/9C33-6B12/家庭视频"))
        listOf("", "sdcard", "/sdcard/../data", "/sdcard/./x", "/sdcard//x", "/sdcard/", "/x\ny", "/x\u0000y", "/" + "a".repeat(256)).forEach {
            assertThrows(IllegalArgumentException::class.java) { RemotePaths.directory(it) }
        }
        assertFalse(RemotePaths.isDownloadFile("/sdcard/Pictures/photo.jpg"))
        assertFalse(RemotePaths.isDownloadFile("/sdcard/Download/album/photo.jpg"))
        assertTrue(RemotePaths.isDownloadFile("/sdcard/Download/photo.jpg"))
    }

    @Test fun browsesNestedAndUsbDirectoriesAndRetainsConnectionAfterPermissionDenial() {
        val nested = "/sdcard/Pictures/旅行's; album"
        withPeer({ peer ->
            peer.probe("/", "QT_DIR_OK")
            peer.list("/", dent("sdcard", 0xa1ff) + dent("storage", 0x41ed))
            peer.probe("/data", "QT_DIR_DENIED")
            peer.probe(nested, "QT_DIR_OK")
            peer.list(nested, dent("海边.jpg", 0x81a4))
            peer.probe("/storage/9C33-6B12", "QT_DIR_OK")
            peer.list("/storage/9C33-6B12", dent("家庭视频", 0x41ed))
        }) { client ->
            val root = client.listDirectory("/")
            assertEquals("/storage", root.first().path)
            assertTrue(root.last().symbolicLink)
            assertThrows(DirectoryAccessException::class.java) { client.listDirectory("/data") }
            assertEquals("$nested/海边.jpg", client.listDirectory(nested).single().path)
            assertTrue(client.listDirectory("/storage/9C33-6B12").single().directory)
        }
    }

    @Test fun unavailableAndSyncRejectedDirectoriesNeverBecomeEmptySuccess() {
        withPeer({ peer ->
            peer.probe("/storage/missing", "QT_DIR_UNAVAILABLE")
            peer.probe("/sdcard/Pictures", "QT_DIR_OK")
            peer.list("/sdcard/Pictures", frame("FAIL", 6) + "denied".toByteArray(), done = false)
            peer.probe("/sdcard/Movies", "QT_DIR_OK")
            peer.list("/sdcard/Movies", byteArrayOf())
            peer.probe("/sdcard/Movies", "QT_DIR_UNAVAILABLE")
            peer.probe("/sdcard/Documents", "QT_DIR_OK")
            peer.list("/sdcard/Documents", byteArrayOf())
            peer.probe("/sdcard/Documents", "QT_DIR_OK")
        }) { client ->
            assertThrows(DirectoryAccessException::class.java) { client.listDirectory("/storage/missing") }
            assertThrows(DirectoryAccessException::class.java) { client.listDirectory("/sdcard/Pictures") }
            assertThrows(DirectoryAccessException::class.java) { client.listDirectory("/sdcard/Movies") }
            assertTrue(client.listDirectory("/sdcard/Documents").isEmpty())
        }
    }

    private class Peer(private val input: InputStream, private val output: OutputStream) {
        private fun open(): AdbPacket = AdbPacket.readFrom(input).also {
            assertEquals(AdbPacket.OPEN, it.command)
            AdbPacket(AdbPacket.OKAY, 99, it.arg0).writeTo(output)
        }
        fun probe(path: String, result: String) {
            val open = open()
            val command = open.payload.toString(Charsets.UTF_8)
            assertTrue(command.startsWith("shell:"))
            assertTrue(command.contains("test ! -d " + RemotePaths.quote(path)))
            assertTrue(command.contains("ls -a . >/dev/null 2>&1"))
            assertFalse(command.contains(" rm "))
            val marker = requireNotNull(Regex("QT[a-f0-9]{32}").find(command)).value
            AdbPacket(AdbPacket.WRTE, 99, open.arg0, "$result\n$marker:0\n".toByteArray()).writeTo(output)
            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
        }
        fun list(path: String, entries: ByteArray, done: Boolean = true) {
            val open = open()
            assertEquals("sync:\u0000", open.payload.toString(Charsets.UTF_8))
            val header = AdbPacket.readFrom(input)
            assertEquals(AdbPacket.WRTE, header.command)
            assertArrayEquals(frame("LIST", path.toByteArray().size), header.payload)
            AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
            val argument = AdbPacket.readFrom(input)
            assertEquals(AdbPacket.WRTE, argument.command)
            assertEquals(path, argument.payload.toString(Charsets.UTF_8))
            AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
            val response = entries + if (done) "DONE".toByteArray() + ints(0, 0, 0, 0) else byteArrayOf()
            AdbPacket(AdbPacket.WRTE, 99, open.arg0, response).writeTo(output)
            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
            assertEquals(AdbPacket.CLSE, AdbPacket.readFrom(input).command)
            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
        }
    }
    private fun withPeer(serve: (Peer) -> Unit, exercise: (AdbClient) -> Unit) {
        ServerSocket(0).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val peer = executor.submit { listener.accept().use { socket ->
                    socket.soTimeout = 5000
                    assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(socket.getInputStream()).command)
                    AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(socket.getOutputStream())
                    serve(Peer(socket.getInputStream(), socket.getOutputStream()))
                } }
                AdbClient().use { client ->
                    client.connect(Endpoint("127.0.0.1", listener.localPort), AdbIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())) {}
                    exercise(client)
                }
                peer.get(10, TimeUnit.SECONDS)
            } finally { executor.shutdownNow() }
        }
    }
    companion object {
        private fun ints(vararg values: Int) = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> values.forEach(b::putInt) }.array()
        private fun frame(id: String, value: Int) = id.toByteArray() + ints(value)
        private fun dent(name: String, mode: Int) = "DENT".toByteArray() + ints(mode, 9, 10, name.toByteArray().size) + name.toByteArray()
    }
}
