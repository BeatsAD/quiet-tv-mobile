package home.quiet.mobile.mirror

import java.io.DataInputStream
import java.nio.ByteBuffer

internal data class FrameSize(val width: Int, val height: Int) {
    init { require(width in 1..4096 && height in 1..4096 && width.toLong() * height <= 4096L * 2160) { "画面尺寸不受支持" } }
}
internal data class VideoPacket(val pts: Long, val config: Boolean, val key: Boolean, val data: ByteArray)

internal object MirrorWire {
    const val VERSION = "3.3.4"
    const val SHA256 = "8588238c9a5a00aa542906b6ec7e6d5541d9ffb9b5d0f6e1bc0e365e2303079e"
    fun header(input: DataInputStream): FrameSize {
        require(input.readInt() == 0x68323634) { "电视未提供 H.264 编码画面" }
        return FrameSize(input.readInt(), input.readInt())
    }
    fun packet(input: DataInputStream): VideoPacket {
        val flags = input.readLong()
        val length = input.readInt()
        require(length in 1..(4 * 1024 * 1024)) { "画面分帧无效" }
        return VideoPacket(flags and 0x3fffffffffffffffL, flags < 0, flags and (1L shl 62) != 0L,
            ByteArray(length).also(input::readFully))
    }
    fun touch(action: Int, x: Float, y: Float, size: FrameSize): ByteArray {
        require(action in 0..2 && x in 0f..1f && y in 0f..1f)
        return ByteBuffer.allocate(32).apply {
            put(2); put(action.toByte()); putLong(0L)
            putInt((x * size.width).toInt().coerceAtMost(size.width - 1))
            putInt((y * size.height).toInt().coerceAtMost(size.height - 1))
            putShort(size.width.toShort()); putShort(size.height.toShort())
            putShort(if (action == 1) 0 else (-1).toShort()); putInt(0); putInt(0)
        }.array()
    }

    /** MediaMuxer requires the encoder's SPS and PPS, including Annex B start codes. */
    fun parameterSets(data: ByteArray): Pair<ByteArray, ByteArray> {
        var start = -1
        var prefix = 0
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        fun finish(end: Int) {
            if (start < 0 || start + prefix >= end) return
            val kind = data[start + prefix].toInt() and 31
            if (kind == 7 || kind == 8) {
                val unit = byteArrayOf(0, 0, 0, 1) + data.copyOfRange(start + prefix, end)
                if (kind == 7) sps = unit else pps = unit
            }
        }
        var i = 0
        while (i + 2 < data.size) {
            val length = when {
                data[i] != 0.toByte() || data[i+1] != 0.toByte() -> 0
                data[i+2] == 1.toByte() -> 3
                i + 3 < data.size && data[i+2] == 0.toByte() && data[i+3] == 1.toByte() -> 4
                else -> 0
            }
            if (length == 0) i++ else { finish(i); start = i; prefix = length; i += length }
        }
        finish(data.size)
        return requireNotNull(sps) { "编码器缺少 SPS" } to requireNotNull(pps) { "编码器缺少 PPS" }
    }
}
