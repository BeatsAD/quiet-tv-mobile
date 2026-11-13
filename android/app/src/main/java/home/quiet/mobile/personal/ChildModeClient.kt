package home.quiet.mobile.personal

import home.quiet.mobile.data.SecretStore
import home.quiet.mobile.release.ApkInspector
import org.json.JSONObject
import java.io.Closeable
import java.util.Base64
import java.util.UUID

data class ChildLink(val binding: ServiceBinding? = null, val frame: String? = null,
    val message: String = "连接电视后扫描儿童模式连接码", val pending: String? = null,
    val recovery: String? = null, val thumbnails: Map<String, String> = emptyMap()) {
    fun domain(name: String): JSONObject = frame?.let { JSONObject(it).getJSONObject("domains").getJSONObject(name) } ?: JSONObject()
}

/** The native app uses the same child/quiz stores and CAS revisions as the QR page. */
class ChildModeClient internal constructor(val binding: ServiceBinding, private val secrets: SecretStore,
    private val http: SettingsHttp = SettingsHttp(binding.origin, binding.certificatePin, binding.peer)) : Closeable {
    init { require(binding.audience == "child" && binding.scopes == setOf("child.read", "child.trigger", "child.write")) }
    private fun call(method: String, path: String, body: JSONObject? = null, id: String = UUID.randomUUID().toString(), check: () -> Unit): Pair<Int, JSONObject> {
        val token = secrets.read(binding.credentialName) ?: throw SettingsRejected("请重新扫描儿童模式连接码")
        val reply = try { http.json(method, "/quiettv-mobile/v1/$path", token, body = body, requestId = id, activeCheck = check) } finally { token.fill(0) }
        SettingsClient.verifyPeer(reply.json, reply.requestId, binding.peer, binding.tvId)
        // Errors are identity checked too; a forged rejection must not clear a pending request.
        if (reply.status in setOf(400, 403, 409, 410)) throw SettingsRejected(reply.json.optString("message", "请重新读取电视配置"))
        require(reply.json.getString("bindingId") == binding.bindingId) { "儿童模式回执不属于当前绑定" }
        return reply.status to reply.json
    }
    fun read(check: () -> Unit): String {
        val (code, value) = call("GET", "child/state", check = check)
        require(code == 200); validateFrame(value); return value.toString()
    }
    fun handshake(check: () -> Unit) {
        val (code, value) = call("GET", "capabilities", check = check)
        require(code == 200 && "child.v1" in PersonalWire.strings(value.getJSONArray("features"), 10)) { "此电视尚不支持儿童模式同步" }
    }
    fun parent(action: String, pin: String, newPin: String, check: () -> Unit): JSONObject {
        val (code, value) = call("POST", "child/parent", JSONObject().put("action", action).put("pin", pin).put("newPin", newPin), check = check)
        require(code == 200); return value
    }
    fun apply(body: JSONObject, check: () -> Unit) {
        val id = body.getString("requestId")
        val (code, result) = call("POST", "child/actions", body, id, check)
        require(code == 200); requireReceipt(result, id)
    }
    fun receipt(id: String, check: () -> Unit): Boolean {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        val (code, result) = call("GET", "child/requests/$id", check = check)
        if (code == 404 && result.optString("result") == "UNKNOWN") return false
        require(code == 200); requireReceipt(result, id); return true
    }
    fun thumbnail(slug: String, check: () -> Unit): String {
        require(slug in listOf("cloud", "forest", "space"))
        val (code, value) = call("GET", "child/rest/$slug", check = check)
        require(code == 200 && value.getString("id") == slug)
        val text = value.getString("contentBase64"); val bytes = Base64.getDecoder().decode(text)
        require(bytes.size in 1..131072 && ApkInspector.sha256(bytes) == value.getString("sha256"))
        return text
    }
    override fun close() = http.close()
    companion object {
        fun validateFrame(value: JSONObject) {
            require(value.getInt("protocolVersion") == 2 && value.getBoolean("complete"))
            ServiceOffer.id(value.getString("generation")); require(value.getLong("lastSequence") >= 0)
            for (name in listOf("child", "quiz", "childUsage", "parent")) {
                value.getJSONObject("domains").getJSONObject(name)
                require(value.getJSONObject("revisions").getString(name).matches(Regex("[a-f0-9]{64}")))
            }
        }
        fun request(frame: String, domain: String, field: String, value: Any): JSONObject {
            val j = JSONObject(frame); validateFrame(j); require(domain in listOf("child", "quiz"))
            val id = UUID.randomUUID().toString()
            return JSONObject().put("requestId", id).put("generation", j.getString("generation"))
                .put("sequence", j.getLong("lastSequence") + 1).put("domain", domain).put("field", field)
                .put("revision", j.getJSONObject("revisions").getString(domain)).put("value", value)
        }
        internal fun requireReceipt(value: JSONObject, id: String) {
            require(value.getInt("protocolVersion") == 2 && value.getString("operationRequestId") == id)
            if (value.getString("requestStatus") == "rejected") throw SettingsRejected(value.optString("message", "电视未接受此设置"))
            require(value.getString("requestStatus") == "completed" && value.optJSONObject("committedState") != null) { "原请求结果尚不确定，请继续核对" }
        }
    }
}
