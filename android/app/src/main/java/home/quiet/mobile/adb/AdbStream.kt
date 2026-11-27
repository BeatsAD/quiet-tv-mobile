package home.quiet.mobile.adb

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque

/** One serial ADB logical stream. Full duplex is required by Sync's transport acknowledgements. */
internal class AdbStream(private val local: Int, private val remote: Int, private val maxPayload: Int,
    private val send: (AdbPacket) -> Unit, private val receive: () -> AdbPacket, private val retire: () -> Unit = {}) : Closeable {
    private val queued = ArrayDeque<ByteArray>()
    private var current = byteArrayOf()
    private var offset = 0
    private var ended = false
    private var closed = false
    private var pendingBytes = 0
    private var stale = 0
    private var staleCloses = 0
    private fun next(): AdbPacket {
        while (true) {
            val p = receive()
            if (p.arg1 in 1 until local && p.command == AdbPacket.CLSE) {
                require(++staleCloses <= 4096) { "ADB 过期流响应过多" }; continue
            }
            if (p.arg1 in 1 until local && p.command in setOf(AdbPacket.WRTE, AdbPacket.OKAY)) {
                require(++stale <= 16) { "ADB 过期流响应过多" }; continue
            }
            require(p.arg1 == local && (p.arg0 == remote || p.command == AdbPacket.CLSE && p.arg0 == 0)) { "ADB 数据流标识不匹配" }
            return p
        }
    }
    private fun accept(p: AdbPacket) {
        when (p.command) {
            AdbPacket.WRTE -> {
                require(pendingBytes + p.payload.size <= AdbPacket.MAX_PAYLOAD) { "ADB 流缓冲超限" }
                queued.addLast(p.payload); pendingBytes += p.payload.size
                send(AdbPacket(AdbPacket.OKAY, local, remote))
            }
            AdbPacket.CLSE -> ended = true
            else -> throw IOException("ADB 流响应无效")
        }
    }
    val input = object : InputStream() {
        override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 255 }
        override fun read(target: ByteArray, start: Int, count: Int): Int {
            require(start >= 0 && count >= 0 && start <= target.size - count)
            if (count == 0) return 0
            while (offset == current.size) {
                if (queued.isNotEmpty()) { current = queued.removeFirst(); pendingBytes -= current.size; offset = 0 }
                else if (ended) return -1 else accept(next())
            }
            val n = minOf(count, current.size - offset)
            current.copyInto(target, start, offset, offset + n); offset += n
            return n
        }
    }
    val output = object : OutputStream() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()))
        override fun write(source: ByteArray, start: Int, count: Int) {
            require(start >= 0 && count >= 0 && start <= source.size - count)
            check(!closed && !ended) { "ADB 流已经关闭" }
            var at = start
            while (at < start + count) {
                val size = minOf(maxPayload, start + count - at)
                send(AdbPacket(AdbPacket.WRTE, local, remote, source.copyOfRange(at, at + size)))
                while (true) {
                    val p = next()
                    if (p.command == AdbPacket.OKAY) break
                    accept(p)
                    if (ended) throw IOException("ADB 在发送完成前关闭通道，结果待核对")
                }
                at += size
            }
        }
    }
    override fun close() {
        if (closed) return
        closed = true
        try { if (!ended) send(AdbPacket(AdbPacket.CLSE, local, remote)) } finally { retire() }
    }
}
