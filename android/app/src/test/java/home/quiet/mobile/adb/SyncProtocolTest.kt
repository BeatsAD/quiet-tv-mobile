package home.quiet.mobile.adb

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class SyncProtocolTest {
    private fun ints(vararg values: Int) = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> values.forEach(b::putInt) }.array()
    private fun frame(id: String, value: Int) = id.toByteArray() + ints(value)
    private fun dent(name: String, mode: Int) = "DENT".toByteArray() + ints(mode, 9, 10, name.toByteArray().size) + name.toByteArray()
    @Test fun directoryListIsBoundedAndDoesNotTreatSymlinksAsFiles() {
        val bytes = dent("海岸's.png", 0x81a4) + dent("directory", 0x41ed) + dent("link", 0xa1ff) + "DONE".toByteArray() + ints(0,0,0,0)
        val request = ByteArrayOutputStream()
        val result = SyncProtocol(bytes.inputStream(), request).list("/sdcard/Download")
        assertEquals("directory", result.first().name)
        assertTrue(result.first().directory)
        assertTrue(result.first { it.name.startsWith("海岸") }.regular)
        assertFalse(result.first { it.name == "link" }.regular)
        assertArrayEquals(frame("LIST", 16) + "/sdcard/Download".toByteArray(), request.toByteArray())
    }
    @Test fun pathsRejectTraversalAndQuoteShellMetacharactersAsOneArgument() {
        listOf("../x", ".", "..", "x/y", "x\\y", "x\nx", "x\u0000x").forEach {
            assertThrows(IllegalArgumentException::class.java) { RemotePaths.name(it) }
        }
        assertEquals("/sdcard/Download/应用.apk", RemotePaths.download("/sdcard/Download/应用.apk"))
        assertThrows(IllegalArgumentException::class.java) { RemotePaths.download("/sdcard/Download/../x") }
        assertThrows(IllegalArgumentException::class.java) { RemotePaths.download("/data/local/tmp/x") }
        assertEquals("'a'\\''; echo pwned'", RemotePaths.quote("a'; echo pwned"))
    }
    @Test fun receiveRequiresDoneAndHonorsByteLimit() {
        val payload = byteArrayOf(0,13,10,-1,0)
        val reply = frame("DATA", payload.size) + payload + frame("DONE", 0)
        val output = ByteArrayOutputStream(); val progress = mutableListOf<Long>()
        assertEquals(5L, SyncProtocol(reply.inputStream(), ByteArrayOutputStream()).receive("/sdcard/Download/x", output, 5) { progress.add(it) })
        assertArrayEquals(payload, output.toByteArray()); assertEquals(listOf(5L), progress)
        assertThrows(IllegalArgumentException::class.java) { SyncProtocol(reply.inputStream(), ByteArrayOutputStream()).receive("/sdcard/Download/x", ByteArrayOutputStream(), 4) {} }
        assertThrows(EOFException::class.java) { SyncProtocol((frame("DATA", 10) + payload).inputStream(), ByteArrayOutputStream()).receive("/sdcard/Download/x", ByteArrayOutputStream(), 10) {} }
    }
    @Test fun sendChecksSourceLengthAndRequiresReceiverAcknowledgement() {
        val source = ByteArray(70000) { (it % 256).toByte() }
        val wire = ByteArrayOutputStream()
        assertEquals(70000L, SyncProtocol(frame("OKAY", 0).inputStream(), wire).send("/sdcard/Download/x", source.inputStream(), 70000) {})
        val input = DataInputStream(wire.toByteArray().inputStream())
        fun readInt() = Integer.reverseBytes(input.readInt())
        fun readId(): String { val bytes = ByteArray(4); input.readFully(bytes); return bytes.toString(Charsets.US_ASCII) }
        assertEquals("SEND", readId()); val path = ByteArray(readInt()); input.readFully(path)
        val target = path.toString(Charsets.UTF_8)
        assertEquals("/sdcard/Download/x", target.substringBeforeLast(','))
        val mode = target.substringAfterLast(',').toInt()
        assertEquals(0x8000, mode and 0xf000); assertEquals(0x1a4, mode and 0x1ff) // regular + 0644
        val reconstructed = ByteArrayOutputStream()
        while (true) { val id = readId(); val n = readInt(); if (id == "DONE") break
            assertEquals("DATA", id); assertTrue(n in 1..65536); val chunk = ByteArray(n); input.readFully(chunk); reconstructed.write(chunk)
        }
        assertArrayEquals(source, reconstructed.toByteArray())
        assertThrows(IllegalArgumentException::class.java) { SyncProtocol(frame("OKAY", 0).inputStream(), ByteArrayOutputStream()).send("/sdcard/Download/x", byteArrayOf(1).inputStream(), 2) {} }
        assertThrows(IOException::class.java) { SyncProtocol((frame("FAIL", 4) + "nope".toByteArray()).inputStream(), ByteArrayOutputStream()).send("/sdcard/Download/x", byteArrayOf(1).inputStream(), 1) {} }
    }
    @Test fun adbStreamAcceptsIncomingDataWhileWaitingForWriteAck() {
        val peer = java.util.ArrayDeque<AdbPacket>()
        peer.add(AdbPacket(AdbPacket.WRTE, 99, 2, byteArrayOf(9,8,7)))
        peer.add(AdbPacket(AdbPacket.OKAY, 99, 2))
        peer.add(AdbPacket(AdbPacket.CLSE, 99, 2))
        val sent = mutableListOf<AdbPacket>()
        AdbStream(2, 99, 4096, { sent.add(it) }, { peer.removeFirst() }).use { stream ->
            stream.output.write(byteArrayOf(1,2,3))
            assertArrayEquals(byteArrayOf(9,8,7), stream.input.readBytes())
        }
        assertEquals(listOf(AdbPacket.WRTE, AdbPacket.OKAY), sent.map { it.command })
        assertEquals(0, peer.size)
    }
    @Test fun adbStreamRejectsWrongRemoteBeforeExposingData() {
        val peer = AdbPacket(AdbPacket.WRTE, 45, 2, byteArrayOf(1))
        val stream = AdbStream(2, 99, 4096, {}, { peer })
        assertThrows(IllegalArgumentException::class.java) { stream.input.read() }
    }
}
