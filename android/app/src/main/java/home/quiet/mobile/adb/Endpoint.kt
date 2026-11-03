package home.quiet.mobile.adb

import java.net.Inet6Address
import java.net.InetAddress

data class Endpoint(val host: String, val port: Int) {
    companion object {
        fun parse(address: String, port: String): Endpoint {
            val host = address.trim().removeSurrounding("[", "]")
            val number = port.trim().toIntOrNull()
            require(number != null && number in 1..65535) { "端口需为 1～65535" }
            val ipv4 = host.split('.').let { p -> p.size == 4 && p.all { s ->
                s.isNotEmpty() && s.length <= 3 && s.all(Char::isDigit) && (s.toIntOrNull() ?: 256) in 0..255
            } }
            val ipv6 = ':' in host && host.matches(Regex("[0-9a-fA-F:%a-zA-Z0-9._-]+")) &&
                runCatching { InetAddress.getByName(host) is Inet6Address }.getOrDefault(false)
            require(ipv4 || ipv6) { "请输入电视的有效 IP 地址，不包含协议或路径" }
            return Endpoint(host, number)
        }
    }
}
