package home.quiet.mobile.adb

import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue

/** ADB acknowledges each WRTE separately. Only the reader owns the underlying input stream. */
internal class AdbMultiplexer(firstId: Int, private val maxPayload: Int,
    private val write: (AdbPacket) -> Unit, read: () -> AdbPacket) {
    private val writeLock = Any()
    private val streams = mutableMapOf<Int, ArrayBlockingQueue<AdbPacket>>()
    private var nextId = firstId
    @Volatile private var failure: IOException? = null
    private val wake = AdbPacket(0, 0, 0)

    init {
        Thread({
            try {
                while (failure == null) dispatch(read())
            } catch (e: Exception) { finish(IOException("画面 ADB 连接已中断", e)) }
        }, "QuietTV-screen-adb").apply { isDaemon = true; start() }
    }

    @Synchronized private fun dispatch(packet: AdbPacket) {
        require(packet.arg1 in 1 until nextId) { "画面 ADB 通道标识无效" }
        val queue = streams[packet.arg1] ?: return // An already closed service may still send its final CLSE.
        require(queue.offer(packet)) { "画面 ADB 通道缓冲超限" }
    }

    @Synchronized fun finish(reason: IOException = IOException("画面 ADB 连接已关闭")) {
        if (failure != null) return
        failure = reason
        for (queue in streams.values) {
            queue.clear()
            queue.offer(wake)
        }
        streams.clear()
    }

    private fun send(packet: AdbPacket) = synchronized(writeLock) {
        failure?.let { throw it }
        write(packet)
    }

    fun open(service: String): AdbStream {
        val queue = ArrayBlockingQueue<AdbPacket>(8)
        val id = synchronized(this) {
            failure?.let { throw it }
            check(streams.size < 4) { "画面通道过多" }
            nextId++.also { streams[it] = queue }
        }
        fun receive(): AdbPacket {
            failure?.let { throw it }
            val packet = queue.take()
            failure?.let { throw it }
            return packet
        }
        fun retire() { synchronized(this) { streams.remove(id) } }
        try {
            send(AdbPacket(AdbPacket.OPEN, id, 0, "$service\u0000".toByteArray()))
            val first = receive()
            if (first.command == AdbPacket.CLSE) throw AdbServiceUnavailable()
            require(first.command == AdbPacket.OKAY && first.arg0 > 0) { "画面 ADB 通道打开失败" }
            return AdbStream(id, first.arg0, maxPayload, ::send, ::receive, ::retire)
        } catch (e: Exception) { retire(); throw e }
    }
}
