package home.quiet.mobile.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

/** A single, serial, traditional TCP ADB session. No automatic retry or writes. */
class AdbClient : Closeable {
    @Volatile private var socket: Socket? = null
    private var nextId = 1
    fun connect(endpoint: Endpoint, identity: AdbIdentity, awaitingAuthorization: () -> Unit) {
        val connection = Socket()
        socket = connection
        try {
            connection.connect(InetSocketAddress(endpoint.host, endpoint.port), 8000)
            connection.soTimeout = 60000
            connection.tcpNoDelay = true
            send(AdbPacket(AdbPacket.CNXN, 0x01000000, 4096, "host::\u0000".toByteArray()))
            var challenges = 0
            while (true) {
                val packet = receive()
                when (packet.command) {
                    AdbPacket.CNXN -> { connection.soTimeout = 15000; return }
                    AdbPacket.AUTH -> {
                        require(packet.arg0 == 1 && packet.payload.size == 20) { "ADB 认证响应无效" }
                        when (++challenges) {
                            1 -> send(AdbPacket(AdbPacket.AUTH, 2, 0, identity.sign(packet.payload)))
                            2 -> { awaitingAuthorization(); send(AdbPacket(AdbPacket.AUTH, 3, 0, identity.publicKey())) }
                            else -> throw IOException("电视未接受授权，请在电视上核对调试确认框")
                        }
                    }
                    AdbPacket.STLS -> throw IOException("此端口要求 TLS 无线配对，当前开发包尚未开放该连接方式")
                    else -> throw IOException("目标未返回有效 ADB 握手，请核对调试端口")
                }
            }
        } catch (failure: Exception) { close(); throw failure }
    }
    private fun send(packet: AdbPacket) = packet.writeTo(requireNotNull(socket).getOutputStream())
    private fun receive() = AdbPacket.readFrom(requireNotNull(socket).getInputStream())

    private fun readShell(command: String): String {
        val id = nextId++
        send(AdbPacket(AdbPacket.OPEN, id, 0, "shell:$command\u0000".toByteArray()))
        var remoteId: Int? = null
        val output = ByteArrayOutputStream()
        var latePackets = 0
        while (true) {
            val packet = receive()
            if (packet.arg1 in 1 until id && packet.command in setOf(AdbPacket.CLSE, AdbPacket.WRTE, AdbPacket.OKAY)) {
                // Earlier IDs are known closed because queries run serially.
                // In-flight packets for them must not contaminate the next query.
                require(++latePackets <= 16) { "ADB 过期流响应过多" }
                continue
            }
            require(packet.arg1 == id) { "ADB 会话标识不匹配" }
            when (packet.command) {
                AdbPacket.OKAY -> {
                    require(remoteId == null) { "ADB 流重复打开" }; remoteId = packet.arg0
                }
                AdbPacket.WRTE -> {
                    require(remoteId != null && packet.arg0 == remoteId) { "ADB 数据流标识不匹配" }
                    require(output.size() + packet.payload.size <= 1024 * 1024) { "ADB 查询输出超限" }
                    output.write(packet.payload); send(AdbPacket(AdbPacket.OKAY, id, packet.arg0))
                }
                AdbPacket.CLSE -> {
                    require(remoteId == null || packet.arg0 == remoteId) { "ADB 关闭流标识不匹配" }
                    // A received CLSE is terminal, not a request for another CLSE reply.
                    // Replying can leave a stale close packet ahead of the next serial query.
                    if (remoteId == null) throw IOException("电视拒绝打开查询通道")
                    return output.toString(Charsets.UTF_8.name()).trim()
                }
                else -> throw IOException("ADB 查询返回了未预期的数据")
            }
        }
    }
    fun inspect(endpoint: Endpoint): DeviceSnapshot {
        fun property(name: String) = readShell("getprop $name").also {
            require(it.length <= 1024 && !it.contains('\u0000')) { "设备属性响应无效" }
        }
        val manufacturer = property("ro.product.manufacturer")
        val model = property("ro.product.model")
        val api = property("ro.build.version.sdk").toIntOrNull() ?: error("无法读取电视 API，身份尚未核实")
        val release = property("ro.build.version.release")
        val abi = property("ro.product.cpu.abi")
        val fingerprint = property("ro.build.fingerprint")
        val serial = property("ro.serialno")
        val userText = readShell("am get-current-user")
        val user = userText.toIntOrNull()?.takeIf { it >= 0 }
            ?: throw IOException("无法核对当前安卓用户，当前固件需补充用户识别适配")
        require(model.isNotBlank() && fingerprint.isNotBlank() && abi.isNotBlank()) { "设备身份字段不完整，暂不保存连接结论" }
        // Some vendors omit a unique serial. Such a profile cannot be safely identified after reconnect.
        val verifiedIdentity = serial.isNotBlank() && serial != "unknown"
        val key = MessageDigest.getInstance("SHA-256").digest("$serial|$fingerprint|$user".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return DeviceSnapshot(key, manufacturer, model, api, release, abi, user, endpoint, System.currentTimeMillis(), verifiedIdentity)
    }
    fun listPackages(user: Int, system: Boolean): List<String> {
        require(user >= 0)
        val output = readShell("pm list packages ${if (system) "-s" else "-3"} --user $user")
        val lines = output.lineSequence().filter { it.isNotBlank() }.toList()
        require(lines.all { it.startsWith("package:") && it.removePrefix("package:").matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")) }) {
            "电视未提供可识别的应用列表，不能据此判断没有应用"
        }
        return lines.map { it.removePrefix("package:") }.distinct().sorted()
    }
    override fun close() { val previous = socket; socket = null; runCatching { previous?.close() } }
}

data class DeviceSnapshot(
    val key: String, val manufacturer: String, val model: String, val api: Int, val release: String,
    val abi: String, val user: Int, val endpoint: Endpoint, val readAt: Long, val uniqueIdentity: Boolean,
)
