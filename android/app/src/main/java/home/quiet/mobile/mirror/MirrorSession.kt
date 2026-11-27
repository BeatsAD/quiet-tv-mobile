package home.quiet.mobile.mirror

import android.content.Context
import android.os.SystemClock
import android.view.Surface
import home.quiet.mobile.adb.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

internal data class MirrorStatus(val active: Boolean = true, val size: FrameSize? = null,
    val recordingSince: Long? = null, val encoderRetry: Boolean = false, val message: String = "正在核对电视与画面通道")

/** One explicitly opened foreground session, with three logical streams on one verified ADB transport. */
internal class MirrorSession(
    private val app: Context, private val target: DeviceSnapshot, private val tls: Boolean,
    makeClient: () -> AdbClient, private val current: () -> Boolean,
    private val checkUser: () -> Unit, private val directory: File, private val closeRoute: () -> Unit,
    private val softwareEncoder: Boolean = false,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopped = AtomicBoolean()
    private val startingEncoder = AtomicBoolean()
    private val client = makeClient()
    private val mutable = MutableStateFlow(MirrorStatus())
    val state = mutable.asStateFlow()
    private val touches = Channel<ByteArray>(48)
    private var recording: MirrorRecording? = null
    private var limit: Job? = null
    private var config: Pair<ByteArray, ByteArray>? = null

    private fun checkCurrent() {
        if (stopped.get() || !current()) throw IOException("电视或当前用户已变化")
    }
    private fun verifyChannel() {
        checkCurrent()
        try {
            checkCurrent()
            client.connect(target.endpoint, IdentityStore(app).load(), tls) { throw IOException("请先重新核对电视的 ADB 授权") }
            val actual = client.inspect(target.endpoint)
            require(actual.uniqueIdentity && actual.key == target.key && actual.user == target.user &&
                actual.fingerprintHash == target.fingerprintHash) { "画面通道的设备、固件或用户不匹配" }
            checkCurrent()
        } catch (e: Exception) { client.close(); throw e }
    }

    fun start(surface: Surface) {
        val deadline = scope.launch { delay(45000); stop("画面启动超时，请核对电视编码器与连接") }
        scope.launch {
            try {
                val id = "%08x".format(java.util.Locale.ROOT, SecureRandom().nextInt(Int.MAX_VALUE))
                verifyChannel()
                val helper = app.assets.open("mirror/scrcpy-3.3.4.bin").use { it.readBytes() }
                val process = client.startMirrorServer(id, helper, target.user, softwareEncoder)
                startingEncoder.set(true)
                // Drain the process lifetime stream. Server output is never persisted.
                scope.launch {
                    try { val buffer = ByteArray(2048); while (process.input.read(buffer) >= 0) checkCurrent() }
                    catch (_: Exception) { }
                    finally { stop("电视已结束画面服务") }
                }
                val stream = awaitVideo(client, id)
                val controls = client.openMirrorSocket(id)
                val input = DataInputStream(stream.input)
                val initial = MirrorWire.header(input)
                scope.launch {
                    try {
                        for (message in touches) {
                            checkCurrent()
                            if (message[0] == 17.toByte() || message[1] == 0.toByte()) checkUser()
                            checkCurrent()
                            controls.output.write(message)
                        }
                    } catch (_: Exception) { stop("触控通道已中断") }
                }
                scope.launch {
                    try { while (isActive) { delay(2000); checkCurrent(); checkUser() } }
                    catch (_: Exception) { stop("电视连接或当前用户已变化") }
                }
                MirrorDecoder(initial, surface) { size -> mutable.update { it.copy(size = size) } }.use { decoder ->
                    var firstPicture = true
                    while (isActive) {
                        val packet = MirrorWire.packet(input)
                        checkCurrent()
                        decoder.accept(packet, ::checkCurrent)
                        if (packet.config) acceptConfig(packet) else {
                            if (firstPicture) {
                                firstPicture = false
                                startingEncoder.set(false)
                                deadline.cancel()
                                mutable.update { it.copy(size = it.size ?: initial, message = "") }
                            }
                            recordPacket(packet, mutable.value.size ?: initial)
                        }
                    }
                }
            } catch (e: Exception) {
                stop(if (e is java.io.EOFException) "电视已停止传送画面" else e.message ?: "无法打开电视画面")
            } finally { stop("实时画面已结束") }
        }
    }

    private suspend fun awaitVideo(video: AdbClient, id: String): AdbStream {
        val until = SystemClock.elapsedRealtime() + 12000
        while (true) {
            checkCurrent()
            try {
                val stream = video.openMirrorSocket(id)
                if (stream.input.read() == 0) return stream
                stream.close()
            } catch (e: AdbServiceUnavailable) { /* The remote server has not bound its local socket yet. */ }
            if (SystemClock.elapsedRealtime() >= until) throw IOException("电视未建立画面服务")
            delay(100)
        }
    }
    fun touch(action: Int, x: Float, y: Float, size: FrameSize) {
        if (stopped.get() || !current() || mutable.value.size != size) return
        val sent = touches.trySend(MirrorWire.touch(action,x,y,size))
        // Move events are disposable. Never leave a pointer pressed after losing a boundary event.
        if (sent.isFailure && action != 2) stop("触控中断，请重新打开实时画面")
    }
    @Synchronized private fun acceptConfig(packet: VideoPacket) {
        val next = MirrorWire.parameterSets(packet.data)
        config?.let { previous ->
            if (!previous.first.contentEquals(next.first) || !previous.second.contentEquals(next.second)) endRecording()
        }
        config = next
    }
    @Synchronized fun startRecording() {
        if (stopped.get() || !current() || mutable.value.size == null || config == null || recording != null) return
        if (touches.trySend(byteArrayOf(17)).isFailure) {
            mutable.update { it.copy(message = "无法请求录屏首帧，请重试") }
            return
        }
        recording = MirrorRecording(directory)
        mutable.update { it.copy(recordingSince = SystemClock.elapsedRealtime(), message = "") }
        limit = scope.launch { delay(180000); endRecording() }
    }
    @Synchronized private fun recordPacket(packet: VideoPacket, size: FrameSize) {
        val params = config ?: return
        try { recording?.append(packet, params, size) }
        catch (_: Exception) { endRecording("手机存储或编码格式不支持继续录制") }
    }
    @Synchronized fun endRecording(problem: String? = null) {
        val clip = recording ?: return
        recording = null
        limit?.cancel(); limit = null
        val message = try { if (clip.finish() != null) "录屏已保存到手机" else "未收到可保存的关键帧" }
            catch (_: Exception) { "录屏文件未能完成" }
        mutable.update { it.copy(recordingSince = null, message = listOfNotNull(problem, message).joinToString("  ")) }
    }
    private fun stop(reason: String) {
        if (!stopped.compareAndSet(false, true)) return
        touches.close()
        client.close()
        runCatching { closeRoute() }
        scope.cancel()
        val wasRecording = mutable.value.recordingSince != null
        endRecording()
        mutable.update { it.copy(active = false, size = null, encoderRetry = startingEncoder.get() && !softwareEncoder,
            message = if (wasRecording) "$reason  ${it.message}" else reason) }
    }
    override fun close() = stop("实时画面已结束")
}
