package home.quiet.mobile.desktop

import org.json.JSONArray
import org.json.JSONObject

data class DesktopJournal(val plan: DesktopPlan, val sourceTaskId: Long, val taskId: Long = sourceTaskId,
    val operation: String = "APPLY", val status: String = "PLANNED", val sentSteps: List<String> = emptyList(), val verifiedSteps: List<String> = emptyList()) {
    fun json() = JSONObject().put("schema", 1).put("plan", plan.json()).put("sourceTaskId", sourceTaskId).put("taskId", taskId)
        .put("operation", operation).put("status", status).put("sentSteps", JSONArray(sentSteps)).put("verifiedSteps", JSONArray(verifiedSteps)).toString()
    companion object {
        fun parse(raw: String): DesktopJournal {
            require(raw.length <= 65536); val j = JSONObject(raw); require(j.getInt("schema") == 1)
            val result = DesktopJournal(parseDesktopPlan(j.getJSONObject("plan")), j.getLong("sourceTaskId"), j.getLong("taskId"),
                j.getString("operation"), j.getString("status"), j.strings("sentSteps"), j.strings("verifiedSteps"))
            require(result.operation in setOf("APPLY", "RESTORE") && result.sourceTaskId > 0 && result.taskId > 0 &&
                result.sentSteps.all { it in setOf("try_quiet", "disable_original", "set_quiet_home", "restore_enabled", "restore_home") } && result.verifiedSteps.all { it in result.sentSteps })
            return result
        }
    }
}
private fun JSONObject.strings(key: String) = getJSONArray(key).let { a -> require(a.length() <= 32); (0 until a.length()).map { a.getString(it) } }
private fun HomePackage.json() = JSONObject().put("packageName", packageName).put("version", version).put("signers", JSONArray(signers))
    .put("installed", installed).put("enabled", enabled).put("homes", JSONArray(homes)).put("rolesComplete", rolesComplete).put("protectedRoles", JSONArray(protectedRoles))
private fun parseHomePackage(j: JSONObject) = HomePackage(j.getString("packageName"), j.getLong("version"), j.strings("signers"),
    j.getBoolean("installed"), j.getInt("enabled"), j.strings("homes"), j.getBoolean("rolesComplete"), j.strings("protectedRoles"))
fun DesktopPlan.json() = JSONObject().put("id", id).put("deviceKey", deviceKey).put("user", user).put("fingerprintHash", fingerprintHash)
    .put("route", route.name).put("baselineHome", baselineHome ?: JSONObject.NULL).put("originalHome", originalHome ?: JSONObject.NULL)
    .put("desiredHome", desiredHome ?: JSONObject.NULL).put("original", original?.json() ?: JSONObject.NULL).put("quiet", quiet?.json() ?: JSONObject.NULL)
    .put("ruleRevision", ruleRevision).put("available", available).put("reason", reason).put("createdAt", createdAt)
private fun parseDesktopPlan(j: JSONObject): DesktopPlan {
    fun text(key: String) = if (j.isNull(key)) null else j.getString(key)
    return DesktopPlan(j.getString("id"), j.getString("deviceKey"), j.getInt("user"), j.getString("fingerprintHash"), DesktopRoute.valueOf(j.getString("route")),
        text("baselineHome"), text("originalHome"), text("desiredHome"), j.optJSONObject("original")?.let(::parseHomePackage), j.optJSONObject("quiet")?.let(::parseHomePackage),
        j.getString("ruleRevision"), j.getBoolean("available"), j.getString("reason"), j.getLong("createdAt"))
}
