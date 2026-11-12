package home.quiet.mobile.remote

import android.content.Context
import home.quiet.mobile.data.SecretStore
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Base64

internal object RemoteNative {
    // The signed component is loaded by RemoteCore immediately before the first explicit operation.
    @JvmStatic external fun call(input: String): String
}
data class RemoteNodeState(val state: String = "OFF", val nodeId: String = "", val authUrl: String = "", val updatedAt: Long = 0) {
    val running get() = state == "Running"
    val label get() = when(state) { "OFF", "Stopped" -> "已暂停"; "NeedsLogin" -> "待登录"; "NeedsMachineAuth" -> "待网络审批"; "Running" -> "节点在线"; "Starting", "STARTING" -> "正在连接"; else -> "状态待核对" }
}
/** No node is created or started until a user action invokes this adapter. */
class RemoteCore(private val context: Context) {
    @Synchronized private fun request(body: JSONObject): JSONObject {
        home.quiet.components.ComponentRepository.get(context).loadCore()
        val result = JSONObject(RemoteNative.call(body.toString()))
        check(!result.has("error")) { "组网操作未完成，请检查网络或重新开启" }; return result
    }
    @Synchronized fun prepare() {
        val store = SecretStore(context)
        val key = store.read("remote-state-key") ?: ByteArray(32).also { SecureRandom().nextBytes(it); store.put("remote-state-key", it) }
        try { request(JSONObject().put("op", "create").put("dir", File(context.filesDir, "remote_node").absolutePath).put("key", Base64.getEncoder().encodeToString(key))) }
        finally { key.fill(0) }
    }
    fun start() { prepare(); request(JSONObject().put("op", "start")) }
    fun login() { request(JSONObject().put("op", "login")) }
    fun status(): RemoteNodeState {
        val j = request(JSONObject().put("op", "status")); val url = j.optString("authUrl")
        require(url.isEmpty() || validLogin(url)) { "登录地址不属于受信 Tailscale 服务" }
        return RemoteNodeState(j.getString("state"), j.optString("nodeId"), url, System.currentTimeMillis())
    }
    fun pause() { request(JSONObject().put("op", "close")) }
    fun logout() { request(JSONObject().put("op", "logout")); pause() }
    internal fun dial(target: BoundRemoteEndpoint): Socket {
        val j = request(JSONObject().put("op", "relay").put("node", target.nodeId).put("ip", target.ip).put("port", target.port))
        val proof = Base64.getDecoder().decode(j.getString("token")); require(proof.size == 32)
        val socket = Socket()
        try { socket.connect(InetSocketAddress("127.0.0.1", j.getInt("port")), 8000); socket.soTimeout = 15000; socket.tcpNoDelay = true; socket.getOutputStream().write(proof); socket.getOutputStream().flush(); return socket }
        catch (e: Exception) { socket.close(); throw e } finally { proof.fill(0) }
    }
    companion object { fun validLogin(raw: String): Boolean = runCatching { val u = URI(raw); u.scheme == "https" && u.host == "login.tailscale.com" && u.port in setOf(-1,443) && u.userInfo == null && u.fragment == null && u.path.startsWith("/") && raw.length <= 2048 && raw.none { it.code < 32 } }.getOrDefault(false) }
}
/** Constructed only from a verified television service receipt, never from an address field. */
internal data class BoundRemoteEndpoint(val nodeId: String, val ip: String, val port: Int) {
    init { require(nodeId.matches(Regex("[a-zA-Z0-9_-]{8,100}")) && port in 1..65535); require(home.quiet.mobile.adb.Endpoint.parse(ip, port.toString()).host == ip)
        val bytes = java.net.InetAddress.getByName(ip).address
        require(bytes.size == 4 && (bytes[0].toInt() and 255) == 100 && (bytes[1].toInt() and 255) in 64..127 || bytes.size == 16 && bytes.take(6).map { it.toInt() and 255 } == listOf(0xfd,0x7a,0x11,0x5c,0xa1,0xe0)) }
}
