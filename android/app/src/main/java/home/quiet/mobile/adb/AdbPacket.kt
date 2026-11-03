package home.quiet.mobile.adb

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AdbPacket(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray = byteArrayOf()) {
    fun writeTo(output: OutputStream) {
        require(payload.size <= MAX_PAYLOAD)
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
            .putInt(payload.sumOf { it.toInt() and 255 }).putInt(command.inv()).array()
        output.write(header); output.write(payload); output.flush()
    }
    companion object {
        const val MAX_PAYLOAD = 1024 * 1024
        fun command(value: String) = ByteBuffer.wrap(value.toByteArray(Charsets.US_ASCII)).order(ByteOrder.LITTLE_ENDIAN).int
        val CNXN = command("CNXN"); val AUTH = command("AUTH"); val OPEN = command("OPEN")
        val OKAY = command("OKAY"); val WRTE = command("WRTE"); val CLSE = command("CLSE"); val STLS = command("STLS")
        fun readFrom(input: InputStream): AdbPacket {
            val data = DataInputStream(input)
            val header = ByteArray(24); data.readFully(header)
            val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = b.int; val arg0 = b.int; val arg1 = b.int; val size = b.int; val checksum = b.int; val magic = b.int
            require(magic == command.inv()) { "ADB 帧标识无效" }
            require(size in 0..MAX_PAYLOAD) { "ADB 响应长度超限" }
            val payload = ByteArray(size); data.readFully(payload)
            require(checksum == payload.sumOf { it.toInt() and 255 }) { "ADB 帧校验失败" }
            return AdbPacket(command, arg0, arg1, payload)
        }
    }
}
