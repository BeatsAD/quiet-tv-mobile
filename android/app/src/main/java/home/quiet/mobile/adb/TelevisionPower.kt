package home.quiet.mobile.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

enum class ScreenPower(val label: String) {
    Awake("亮屏"), Asleep("待机"), Unknown("电源状态待核对");
    val actionable get() = this != Unknown
    companion object {
        fun parse(output: String): ScreenPower {
            val wakefulness = Regex("""(?m)^\s*mWakefulness=(\w+)""").find(output)?.groupValues?.get(1)
            return when (wakefulness) {
                "Awake" -> Awake
                "Asleep", "Dozing" -> Asleep
                null -> when (Regex("""(?m)^\s*Display Power: state=(ON|OFF)\b""").find(output)?.groupValues?.get(1)) {
                    "ON" -> Awake
                    "OFF" -> Asleep
                    else -> Unknown
                }
                else -> Unknown
            }
        }
    }
}

enum class PowerCommand(val label: String) { Sleep("待机"), Wake("唤醒"), Restart("重启"), Shutdown("关机") }
enum class TvSettings(val label: String, val action: String) {
    Network("网络", "WIFI_SETTINGS"), Sound("声音", "SOUND_SETTINGS"),
    Display("显示", "DISPLAY_SETTINGS"), Storage("存储", "INTERNAL_STORAGE_SETTINGS")
}

internal object NetworkWake {
    fun validMac(value: String): Boolean = value.matches(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")) &&
        value.take(2).toInt(16) and 1 == 0 && value !in setOf("00:00:00:00:00:00", "02:00:00:00:00:00")

    fun packet(mac: String): ByteArray {
        require(validMac(mac))
        val address = mac.split(':').map { it.toInt(16).toByte() }
        return ByteArray(102) { if (it < 6) 0xff.toByte() else address[(it - 6) % 6] }
    }

    fun send(context: Context, host: String, mac: String) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: error("请连接电视所在的局域网")
        val capabilities = manager.getNetworkCapabilities(network)
        require(capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) { "请连接电视所在的局域网" }
        val target = InetAddress.getByName(host)
        require(target is Inet4Address) { "网络唤醒需要已登记的局域网 IPv4 地址" }
        fun number(ip: InetAddress) = ip.address.fold(0) { n, byte -> (n shl 8) or (byte.toInt() and 255) }
        val link = manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address && it.prefixLength in 1..30 &&
                (number(it.address) xor number(target)) ushr (32 - it.prefixLength) == 0
        } ?: error("当前网络与电视上次连接的网段不同")
        val bits = number(link.address) or (-1 ushr link.prefixLength)
        val broadcast = InetAddress.getByAddress(ByteArray(4) { i -> (bits ushr (24 - 8 * i)).toByte() })
        val bytes = packet(mac)
        DatagramSocket().use { socket ->
            network.bindSocket(socket)
            socket.broadcast = true
            socket.send(DatagramPacket(bytes, bytes.size, broadcast, 9))
        }
    }
}
