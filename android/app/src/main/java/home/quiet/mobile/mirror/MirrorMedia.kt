package home.quiet.mobile.mirror

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer

internal class MirrorDecoder(size: FrameSize, surface: Surface, private val resized: (FrameSize) -> Unit) : Closeable {
    private val decoder = MediaCodec.createDecoderByType("video/avc")
    private val info = MediaCodec.BufferInfo()
    @Volatile private var running = true
    private val renderer: Thread
    @Volatile private var renderFailure: Exception? = null
    init {
        try {
            val format = MediaFormat.createVideoFormat("video/avc", size.width, size.height)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 * 1024 * 1024)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            renderer = Thread({
                try {
                    while (running) render()
                } catch (e: Exception) { renderFailure = e }
            }, "QuietTV-picture").also { it.start() }
        } catch (e: Exception) { decoder.release(); throw e }
    }
    fun accept(packet: VideoPacket, active: () -> Unit) {
        while (true) {
            active()
            renderFailure?.let { throw it }
            val index = decoder.dequeueInputBuffer(10000)
            if (index < 0) continue
            val buffer = requireNotNull(decoder.getInputBuffer(index))
            buffer.clear()
            require(packet.data.size <= buffer.remaining()) { "电视编码帧超过手机解码容量" }
            buffer.put(packet.data)
            decoder.queueInputBuffer(index, 0, packet.data.size, packet.pts, if (packet.config) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0)
            return
        }
    }
    private fun render() {
        val index = decoder.dequeueOutputBuffer(info, 10000)
        when {
            index >= 0 -> decoder.releaseOutputBuffer(index, info.size > 0)
            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val f = decoder.outputFormat
                fun dimension(key: String, low: String, high: String) =
                    if (f.containsKey(low) && f.containsKey(high)) f.getInteger(high) - f.getInteger(low) + 1 else f.getInteger(key)
                resized(FrameSize(dimension("width", "crop-left", "crop-right"), dimension("height", "crop-top", "crop-bottom")))
            }
            else -> Unit
        }
    }
    override fun close() {
        running = false
        renderer.join()
        try { decoder.stop() } finally { decoder.release() }
    }
}

internal class MirrorRecording(private val directory: File) {
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var file: File? = null
    private var startedAt = 0L
    private var firstPts = 0L
    private var previousPts = -1L
    private var onlyKeyFrame: ByteArray? = null
    fun append(packet: VideoPacket, config: Pair<ByteArray,ByteArray>, size: FrameSize) {
        if (packet.config || muxer == null && !packet.key) return
        if (muxer == null) {
            require(directory.isDirectory || directory.mkdirs()) { "手机录屏目录无法创建" }
            val part = File.createTempFile("quiet-", ".part", directory)
            file = part
            val out = MediaMuxer(part.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = out
            val format = MediaFormat.createVideoFormat("video/avc", size.width, size.height)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(config.first))
            format.setByteBuffer("csd-1", ByteBuffer.wrap(config.second))
            track = out.addTrack(format)
            out.start()
            firstPts = packet.pts
            startedAt = android.os.SystemClock.elapsedRealtime()
        }
        val pts = (packet.pts - firstPts).coerceAtLeast(previousPts + 1)
        val info = MediaCodec.BufferInfo().apply {
            set(0, packet.data.size, pts, if (packet.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        }
        muxer!!.writeSampleData(track, ByteBuffer.wrap(packet.data), info)
        onlyKeyFrame = if (previousPts < 0) packet.data else null
        previousPts = pts
    }
    fun finish(): File? {
        val out = muxer ?: run { file?.delete(); return null }
        muxer = null
        val part = requireNotNull(file)
        try {
            try {
                if (previousPts >= 0) {
                    val duration = (android.os.SystemClock.elapsedRealtime() - startedAt) * 1000
                    // Older Android muxers derive duration from adjacent samples and ignore an empty EOS.
                    // A lone IDR is independently decodable and may safely be held through the end.
                    onlyKeyFrame?.let { idr ->
                        val lastPts = maxOf(duration, 33333L)
                        val last = MediaCodec.BufferInfo().apply { set(0, idr.size, lastPts, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                        out.writeSampleData(track, ByteBuffer.wrap(idr), last)
                        previousPts = lastPts
                    }
                    val end = MediaCodec.BufferInfo().apply { set(0, 0, maxOf(previousPts + 1, duration), MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                    out.writeSampleData(track, ByteBuffer.allocate(0), end)
                }
                out.stop()
            } finally { out.release() }
            require(previousPts >= 0 && part.length() > 0)
            val result = File(directory, "${part.nameWithoutExtension}.mp4")
            check(part.renameTo(result)) { "手机未能保存录屏" }
            return result
        } finally { if (part.exists()) part.delete() }
    }
}
