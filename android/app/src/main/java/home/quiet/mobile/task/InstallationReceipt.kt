package home.quiet.mobile.task

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.PackageState
import home.quiet.mobile.release.ApkArtifact
import org.json.JSONArray
import org.json.JSONObject

enum class InstallPurpose { GENERAL, QUIET_TV }
enum class LaunchStatus { NOT_REQUESTED, PENDING, VERIFIED, UNCONFIRMED, REFUSED }

/** File-picker callbacks belong to the operation and target that opened the picker. */
data class ApkSelection(val deviceKey: String?, val user: Int?, val revision: Long, val purpose: InstallPurpose) {
    fun matches(state: AssistantState) = !state.busy && !state.deviceListBusy && state.operationRevision == revision &&
        state.device?.key == deviceKey && state.device?.user == user
    fun json() = JSONObject().put("key",deviceKey ?: JSONObject.NULL).put("user",user ?: JSONObject.NULL)
        .put("revision",revision).put("purpose",purpose.name).toString()
    companion object { fun parse(raw:String): ApkSelection { val j=JSONObject(raw); return ApkSelection(
        if(j.isNull("key"))null else j.getString("key"), if(j.isNull("user"))null else j.getInt("user"),
        j.getLong("revision"),InstallPurpose.valueOf(j.getString("purpose"))) } }
}

/** A verified installation is independent of HOME configuration and physical remote checks. */
data class InstallationReceipt(val deviceKey: String, val user: Int, val fingerprint: String, val packageName: String,
    val versionCode: Long, val versionName: String, val signers: List<String>, val sha256: String,
    val enabled: Int, val component: String?, val taskId: Long, val readAt: Long,
    val launch: LaunchStatus = LaunchStatus.NOT_REQUESTED, val launchTaskId: Long = -1) {
    val canOpen get() = enabled in 0..1 && component != null
    fun belongsTo(device: DeviceSnapshot) = device.uniqueIdentity && deviceKey == device.key && user == device.user && fingerprint == device.fingerprintHash
    fun matches(device: DeviceSnapshot, state: PackageState, apk: ApkArtifact) = belongsTo(device) && state.installed &&
        packageName == state.packageName && packageName == apk.packageName && versionCode == state.versionCode &&
        versionCode == apk.versionCode && signers == apk.signers && sha256 == apk.sha256 && enabled == state.enabled && component == apk.defaultHome(null)
    fun json() = JSONObject().put("schema", 1).put("deviceKey", deviceKey).put("user", user).put("fingerprint", fingerprint)
        .put("packageName", packageName).put("versionCode", versionCode).put("versionName", versionName).put("signers", JSONArray(signers))
        .put("sha256", sha256).put("enabled", enabled).put("component", component ?: JSONObject.NULL).put("taskId", taskId)
        .put("readAt", readAt).put("launch", launch.name).put("launchTaskId", launchTaskId).toString()
    companion object {
        fun observed(d: DeviceSnapshot, state: PackageState, apk: ApkArtifact, taskId: Long = -1) = InstallationReceipt(
            d.key, d.user, d.fingerprintHash, apk.packageName, apk.versionCode, apk.versionName, apk.signers, apk.sha256,
            state.enabled, apk.defaultHome(null), taskId, System.currentTimeMillis())
        fun parse(raw: String): InstallationReceipt {
            require(raw.length <= 16384)
            val j = JSONObject(raw); require(j.getInt("schema") == 1)
            val signs = j.getJSONArray("signers"); require(signs.length() in 1..4)
            return InstallationReceipt(j.getString("deviceKey"), j.getInt("user"), j.getString("fingerprint"),
                PackageState.packageName(j.getString("packageName")), j.getLong("versionCode"), j.getString("versionName"),
                (0 until signs.length()).map { signs.getString(it) }, j.getString("sha256"), j.getInt("enabled"),
                if (j.isNull("component")) null else PackageState.component(j.getString("component")), j.getLong("taskId"),
                j.getLong("readAt"), LaunchStatus.valueOf(j.getString("launch")), j.optLong("launchTaskId", -1)).also {
                require(it.user >= 0 && it.versionCode > 0 && it.enabled in 0..4 && it.sha256.matches(Regex("[a-f0-9]{64}")) &&
                    it.signers.all { s -> s.matches(Regex("[a-f0-9]{64}")) } && it.packageName in setOf("home.quiet.tv", "com.coocaa.quiettv"))
            }
        }
    }
}
