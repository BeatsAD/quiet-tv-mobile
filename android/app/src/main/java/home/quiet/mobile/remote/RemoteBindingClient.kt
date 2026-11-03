package home.quiet.mobile.remote

import home.quiet.mobile.data.SecretStore
import home.quiet.mobile.personal.*
import org.json.JSONObject
import java.net.Socket

data class RemoteBinding(val service: ServiceBinding, val nodeId: String, val ip: String, val port: Int) {
    init { require(service.audience == "remote" && service.scopes == setOf("remote.read", "remote.bridge")); BoundRemoteEndpoint(nodeId, ip, port) }
    val origin get() = "https://${if(':' in ip) "[$ip]" else ip}:$port"
    fun json() = JSONObject().put("schema",1).put("service",JSONObject(service.json())).put("nodeId",nodeId).put("ip",ip).put("port",port).toString()
    companion object { fun parse(raw: String): RemoteBinding { val j = JSONObject(raw); require(j.getInt("schema") == 1); return RemoteBinding(ServiceBinding.parse(j.getJSONObject("service").toString()),j.getString("nodeId"),j.getString("ip"),j.getInt("port")) } }
}
class RemoteBindingClient(val binding: RemoteBinding, private val secrets: SecretStore, core: RemoteCore) : AutoCloseable {
    private val http = SettingsHttp(binding.origin,binding.service.certificatePin,binding.service.peer) { host,port ->
        require(host.removeSurrounding("[","]") == binding.ip && port == binding.port)
        core.dial(BoundRemoteEndpoint(binding.nodeId,binding.ip,binding.port))
    }
    private fun<T> authorized(block:(ByteArray)->T):T { val token = secrets.read(binding.service.credentialName) ?: error("远程绑定凭据不可用，请在电视旁重新绑定"); try{return block(token)}finally{token.fill(0)} }
    private fun verified(reply: ServiceReply):JSONObject { val j = reply.json; SettingsClient.verifyPeer(j,reply.requestId,binding.service.peer,binding.service.tvId); require(j.getString("bindingId") == binding.service.bindingId); return j }
    fun check(active:()->Unit = {}) = authorized { token -> val reply = http.json("GET","/quiettv-mobile/v1/remote/status",token,activeCheck=active); val j = verified(reply); require(reply.status == 200 && j.getBoolean("enabled") && j.getString("nodeId") == binding.nodeId && j.getString("tailscaleIp") == binding.ip && j.getInt("servicePort") == binding.port) { "电视远程状态或节点身份已变化" } }
    fun openAdb(active:()->Unit): Socket { check(active); return authorized { http.openAdbTunnel(binding.service,it,active) } }
    fun revoke(active:()->Unit = {}) = authorized { token -> val reply = http.json("DELETE","/quiettv-mobile/v1/bindings/${binding.service.bindingId}",token,activeCheck=active); val j = verified(reply); require(reply.status == 200 && j.getBoolean("revoked")); secrets.revoke(binding.service.credentialName) }
    override fun close() = http.close()
    companion object {
        fun readLan(service:ServiceBinding,secrets:SecretStore,active:()->Unit):RemoteBinding {
            require(service.audience == "remote")
            val token = secrets.read(service.credentialName) ?: error("远程授权尚未保存")
            try { SettingsHttp(service.origin,service.certificatePin,service.peer).use { http ->
                val reply = http.json("GET","/quiettv-mobile/v1/remote/status",token,activeCheck=active); val j=reply.json
                SettingsClient.verifyPeer(j,reply.requestId,service.peer,service.tvId); require(j.getString("bindingId") == service.bindingId && reply.status == 200 && j.getBoolean("enabled")) { "电视内置节点尚未开启或未批准此手机" }
                return RemoteBinding(service,j.getString("nodeId"),j.getString("tailscaleIp"),j.getInt("servicePort"))
            } } finally { token.fill(0) }
        }
    }
}
