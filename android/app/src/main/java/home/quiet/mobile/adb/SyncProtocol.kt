package home.quiet.mobile.adb

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction

/** Sync v1: bounded streaming, deliberately no recursive directory operations. */
internal class SyncProtocol(input: InputStream, private val output: OutputStream) {
    private val input = DataInputStream(input)
    private fun int() = Integer.reverseBytes(input.readInt())
    private fun header(id: String, size: Int) = output.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(id.toByteArray(Charsets.US_ASCII)).putInt(size).array())
    private fun id(): String { val b = ByteArray(4); input.readFully(b); return b.toString(Charsets.US_ASCII) }
    private fun text(size: Int, max: Int): String {
        require(size in 0..max) { "文件服务响应长度超限" }
        val b = ByteArray(size); input.readFully(b)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    }
    private fun request(id: String, path: String) { val b = path.toByteArray(Charsets.UTF_8); require(b.size <= 1024); header(id, b.size); output.write(b) }
    private fun failure(): Nothing { text(int(), 4096); throw IOException("电视文件服务拒绝请求，请核对目录权限与文件状态") }
    fun list(path: String): List<RemoteFile> {
        request("LIST", path)
        val files = mutableListOf<RemoteFile>()
        while (true) {
            when (id()) {
                "DENT" -> {
                    val mode = int(); val size = int().toLong() and 0xffffffffL; val modified = int().toLong() and 0xffffffffL
                    val name = text(int(), 1024)
                    if (name !in listOf(".", "..")) {
                        RemotePaths.name(name)
                        require(files.size < 2000) { "目录超过 2000 项，请缩小读取范围" }
                        files.add(RemoteFile(name, path.trimEnd('/') + "/" + name, size, modified, mode))
                    }
                }
                "DONE" -> { repeat(4) { int() }; return files.sortedWith(compareBy<RemoteFile> { !it.directory }.thenBy { it.name }) }
                "FAIL" -> { text(int(), 4096); throw DirectoryAccessException("电视拒绝读取此目录，请核对权限或存储设备挂载状态") }
                else -> throw IOException("无法识别目录结果，不能判断目录为空")
            }
        }
    }
    fun receive(path: String, target: OutputStream, limit: Long, progress: (Long) -> Unit): Long {
        request("RECV", path)
        var total = 0L
        while (true) when (id()) {
            "DATA" -> {
                val n = int(); require(n in 1..65536 && total + n <= limit) { "文件大小超出传输限制" }
                val buffer = ByteArray(n); input.readFully(buffer); target.write(buffer); total += n; progress(total)
            }
            "DONE" -> { int(); return total }
            "FAIL" -> failure()
            else -> throw IOException("文件传输结束响应无效")
        }
    }
    fun send(path: String, source: InputStream, length: Long, progress: (Long) -> Unit): Long {
        require(length in 0..512L * 1024 * 1024) { "单文件传输上限为 512 MB" }
        request("SEND", "$path,33188") // regular file, 0644; never a block device or symlink.
        val buffer = ByteArray(65536); var total = 0L
        while (true) {
            val n = source.read(buffer); if (n == -1) break; if (n == 0) continue
            require(total + n <= length) { "源文件长度发生变化，传输结果待核对" }
            header("DATA", n); output.write(buffer, 0, n); total += n; progress(total)
        }
        require(total == length) { "源文件长度不完整，传输结果待核对" }
        header("DONE", (System.currentTimeMillis() / 1000).toInt())
        when (id()) { "OKAY" -> int(); "FAIL" -> failure(); else -> throw IOException("电视没有确认接收结果") }
        return total
    }
}
data class RemoteFile(val name: String, val path: String, val bytes: Long, val modified: Long, val mode: Int) {
    val directory get() = mode and 0xf000 == 0x4000
    val regular get() = mode and 0xf000 == 0x8000
    val symbolicLink get() = mode and 0xf000 == 0xa000
}
class DirectoryAccessException(message: String) : IOException(message)
object RemotePaths {
    const val DOWNLOAD = "/sdcard/Download"
    fun name(value: String): String {
        require(value.isNotEmpty() && value !in listOf(".", "..") && value.toByteArray(Charsets.UTF_8).size <= 255 && value.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }) { "文件名包含不支持的路径或控制字符" }
        return value
    }
    fun download(value: String): String {
        require(value.startsWith("/sdcard/Download/") && value.removePrefix("/sdcard/Download/").isNotEmpty()) { "当前只允许单个 Download 文件" }
        name(value.removePrefix("/sdcard/Download/")); return value
    }
    fun directory(value: String): String {
        require(value.startsWith('/') && value.toByteArray(Charsets.UTF_8).size <= 1024) { "电视目录路径无效或过长" }
        if (value != "/") value.removePrefix("/").split('/').forEach(::name)
        return value
    }
    fun parent(value: String): String? {
        directory(value)
        return if (value == "/") null else value.substringBeforeLast('/').ifEmpty { "/" }
    }
    fun isDownloadFile(value: String) = runCatching { download(value) }.isSuccess
    internal fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
}
enum class RemoteKey(val code: Int) { Up(19), Down(20), Left(21), Right(22), Select(23), Home(3), Back(4), Menu(82), VolumeUp(24), VolumeDown(25), Mute(164), PlayPause(85),
    Settings(176), ChannelUp(166), ChannelDown(167), Digit0(7), Digit1(8), Digit2(9), Digit3(10),
    Digit4(11), Digit5(12), Digit6(13), Digit7(14), Digit8(15), Digit9(16)
}
