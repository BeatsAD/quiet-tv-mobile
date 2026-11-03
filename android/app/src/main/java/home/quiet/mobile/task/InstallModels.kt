package home.quiet.mobile.task

import home.quiet.mobile.adb.PackageState
import home.quiet.mobile.release.ApkArtifact
import org.json.JSONArray
import org.json.JSONObject

data class InstallPlan(val artifact: ApkArtifact, val deviceKey: String, val user: Int, val existing: PackageState?,
    val existingSigners: List<String>, val originalHome: String?, val homeSupported: Boolean, val freeBytes: Long,
    val abis: List<String>, val createdAt: Long) {
    val baseline get() = existing?.json() ?: "当前用户未安装此应用"
}
val checkNames = listOf("实体 HOME 键", "重启后桌面", "待机与唤醒", "网络恢复后重连")
data class UsageCheck(val value: String = "PENDING", val at: Long = 0)
data class DesktopSetup(val deviceKey: String, val packageName: String, val versionCode: Long, val revision: String,
    val originalHome: String?, val desiredHome: String?, val observedHome: String?, val configured: Boolean,
    val checks: List<UsageCheck> = List(4) { UsageCheck() }, val recoveryTaskId: Long = -1,
    val originalHomeState: String? = null, val originalHomeSigners: List<String> = emptyList()) {
    val complete get() = configured && desiredHome != null && observedHome == desiredHome && checks.all { it.value == "PASS" }
    fun json() = JSONObject().apply {
        put("schema", 1); put("deviceKey", deviceKey); put("packageName", packageName); put("versionCode", versionCode); put("revision", revision)
        put("originalHome", originalHome ?: JSONObject.NULL); put("desiredHome", desiredHome ?: JSONObject.NULL); put("observedHome", observedHome ?: JSONObject.NULL)
        put("configured", configured); put("checks", JSONArray(checks.map { JSONObject().put("value", it.value).put("at", it.at).put("source", "USER_OBSERVATION") }))
        put("recoveryTaskId", recoveryTaskId)
        put("originalHomeState", originalHomeState ?: JSONObject.NULL); put("originalHomeSigners", JSONArray(originalHomeSigners))
    }.toString()
    companion object { fun parse(raw: String): DesktopSetup {
        val j = JSONObject(raw); require(j.getInt("schema") == 1)
        fun string(key: String) = if (j.isNull(key)) null else j.getString(key)
        val checks = j.getJSONArray("checks"); require(checks.length() == 4)
        return DesktopSetup(j.getString("deviceKey"), j.getString("packageName"), j.getLong("versionCode"), j.getString("revision"),
            string("originalHome"), string("desiredHome"), string("observedHome"), j.getBoolean("configured"),
            (0..3).map { val c = checks.getJSONObject(it); UsageCheck(c.getString("value").also { v -> require(v in setOf("PENDING", "PASS", "FAIL")) }, c.getLong("at")) }, j.optLong("recoveryTaskId", -1),
            if (j.isNull("originalHomeState")) null else j.optString("originalHomeState").ifBlank { null },
            j.optJSONArray("originalHomeSigners")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty())
    } }
}
