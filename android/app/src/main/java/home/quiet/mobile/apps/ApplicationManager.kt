package home.quiet.mobile.apps

import android.content.Context
import home.quiet.mobile.adb.*
import home.quiet.mobile.release.*
import home.quiet.mobile.rules.*
import home.quiet.mobile.task.TaskExecution
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class AppDetails(val deviceKey: String, val user: Int, val state: PackageState, val archive: ApkArtifact?, val eligibility: AppEligibility)
data class AppChange(val id: String, val deviceKey: String, val user: Int, val pkg: String, val version: Long, val signers: List<String>,
    val action: String, val beforeEnabled: Int, val expectedEnabled: Int, val beforeInstalled: Boolean, val expectedInstalled: Boolean,
    val rule: String, val backup: ApkArtifact?, val status: String = "PLANNED", val createdAt: Long = System.currentTimeMillis(), val taskId: Long = -1,
    val source: String = "UNKNOWN", val sourceEvidence: String = "", val label: String? = null) {
    fun json() = JSONObject().apply {
        put("schema", 2); put("id", id); put("deviceKey", deviceKey); put("user", user); put("pkg", pkg); put("version", version)
        put("signers", JSONArray(signers)); put("action", action); put("beforeEnabled", beforeEnabled); put("expectedEnabled", expectedEnabled)
        put("beforeInstalled", beforeInstalled); put("expectedInstalled", expectedInstalled); put("rule", rule); put("status", status); put("createdAt", createdAt)
        put("backup", backup?.json() ?: JSONObject.NULL)
        put("taskId", taskId)
        put("source", source); put("sourceEvidence", sourceEvidence); put("label", label ?: JSONObject.NULL)
    }.toString()
    companion object { fun parse(raw: String): AppChange {
        val j = JSONObject(raw); require(j.getInt("schema") in 1..2)
        val signs = j.getJSONArray("signers")
        return AppChange(j.getString("id"), j.getString("deviceKey"), j.getInt("user"), j.getString("pkg"), j.getLong("version"), (0 until signs.length()).map { signs.getString(it) },
            j.getString("action"), j.getInt("beforeEnabled"), j.getInt("expectedEnabled"), j.getBoolean("beforeInstalled"), j.getBoolean("expectedInstalled"), j.getString("rule"),
            if (j.isNull("backup")) null else ApkArtifact.parse(j.getString("backup")), j.getString("status"), j.getLong("createdAt"), j.optLong("taskId", -1),
            j.optString("source", "UNKNOWN").also { require(it in setOf("SYSTEM", "USER", "UNKNOWN")) }, j.optString("sourceEvidence"),
            if (j.isNull("label")) null else j.optString("label").takeIf { it.isNotBlank() })
    } }
}

class ApplicationManager(private val context: Context, private val policy: PackagePolicy? = null,
    private val archives: InstalledApkReader = InstalledApkReader(context)) {
    fun read(session: AdbClient, device: DeviceSnapshot, pkg: String, active: () -> Unit): AppDetails? {
        active(); val state = session.packageState(pkg, device.user) ?: return null
        val archive = if (state.paths.size == 1) {
            archives.read(session, device, state, active)
        } else null
        val roleCheck = session.roleProtection(pkg, device.user)
        val catalog = DeviceRuleCatalog.parse(context.assets.open("device-rules.json").bufferedReader().use { it.readText() })
        val eligibility = (policy ?: catalog.policy(device)).evaluate(PackageEvidence(device.key, device.user, pkg, state.system, state.installed, state.enabled, archive?.signers.orEmpty(), archive != null && !archive.splitRequired,
            archive?.homeComponents.orEmpty(), archive?.roles.orEmpty() + roleCheck.second, roleCheck.first, session.packageCommands(), device.api, state.versionCode))
        return AppDetails(device.key, device.user, state, archive, eligibility)
    }
    private fun backup(artifact: ApkArtifact, active: () -> Unit): ApkArtifact {
        val dir = File(context.filesDir, "apk_backups")
        check(dir.isDirectory || dir.mkdirs()) { "手机 APK 副本目录无法创建" }
        val file = File(dir, "backup-${UUID.randomUUID()}.apk")
        File(artifact.path).inputStream().use { input -> FileOutputStream(file).use { out ->
            val b = ByteArray(65536); while (true) { active(); val n = input.read(b); if (n == -1) break; out.write(b, 0, n) }; out.fd.sync()
        } }
        require(file.length() == artifact.bytes && ApkInspector.sha256(file) == artifact.sha256) { "手机 APK 副本校验失败，停止卸载" }
        return artifact.copy(path = file.absolutePath, origin = "APK_BACKUP")
    }
    internal fun perform(session: AdbClient, device: DeviceSnapshot, selected: AppDetails, action: AppAction,
        restoration: AppChange?, controls: TaskExecution, save: (AppChange) -> Unit): AppDetails? {
        require(selected.deviceKey == device.key && selected.user == device.user) { "应用操作目标已变化" }
        val current = read(session, device, selected.state.packageName, controls::checkActive) ?: error("应用已不在原状态，请刷新列表")
        require(current.state.json() == selected.state.json() && current.archive?.sha256 == selected.archive?.sha256) { "应用状态已变化，请重新核对后操作" }
        require(action in current.eligibility.allowed) { current.eligibility.reasons.joinToString("  ").ifBlank { "此系统没有本次操作所需能力" } }
        val pkg = current.state.packageName
        if (action == AppAction.OPEN) {
            val launcher = current.archive?.launchers?.firstOrNull() ?: error("此应用没有已核对的可打开入口")
            controls(launcher, current.state.json(), "当前用户前台组件属于 $pkg")
            session.startApplication(launcher, device.user, device.api)
            return read(session, device, pkg, controls::checkActive)
        }
        if (action == AppAction.CLEAR_CACHE) {
            controls(pkg, current.state.json(), "PackageManager 确认仅清理缓存")
            session.clearCache(pkg, device.user)
            return read(session, device, pkg, controls::checkActive)
        }
        if (action == AppAction.STOP) {
            controls(pkg, current.state.json(), "stopped=true")
            session.stopApplication(pkg, device.user, device.api); controls.checkActive()
            val after = read(session, device, pkg, controls::checkActive)
            require(after?.state?.stopped == true) { "停止请求已发出，stopped 状态读回未匹配" }; return after
        }
        val archive = current.archive ?: error("应用签名无法核对")
        if (action == AppAction.RESTORE_ENABLED || action == AppAction.RESTORE_INSTALLED) {
            val change = restoration ?: error("没有匹配的应用变更记录")
            require(change.status == "APPLIED" && change.deviceKey == device.key && change.user == device.user && change.pkg == pkg &&
                change.version == current.state.versionCode && change.signers == archive.signers && change.rule == current.eligibility.ruleRevision &&
                change.expectedInstalled == current.state.installed && (!current.state.installed || change.expectedEnabled == current.state.enabled)) { "恢复记录与现场身份、用户、规则或状态不同，停止恢复" }
            controls(pkg, current.state.json(), "installed=${change.beforeInstalled} enabled=${change.beforeEnabled}")
            if (action == AppAction.RESTORE_INSTALLED) session.restoreCurrentUser(pkg, device.user)
            session.setApplicationEnabled(pkg, change.beforeEnabled, device.user, device.api)
            controls.checkActive()
            val after = read(session, device, pkg, controls::checkActive)
            require(after?.state?.installed == change.beforeInstalled && after.state.enabled == change.beforeEnabled && after.archive?.signers == change.signers) { "恢复后原始安装与启用状态未能读回" }
            save(change.copy(status = "RESTORED")); return after
        }
        require(action in setOf(AppAction.DISABLE, AppAction.ENABLE, AppAction.UNINSTALL))
        val expectedEnabled = if (action == AppAction.DISABLE) 3 else if (action == AppAction.ENABLE) 1 else current.state.enabled
        val copy = if (action == AppAction.UNINSTALL && !current.state.system) backup(archive, controls::checkActive) else null
        val change = AppChange(UUID.randomUUID().toString(), device.key, device.user, pkg, current.state.versionCode, archive.signers, action.name,
            current.state.enabled, expectedEnabled, current.state.installed, action != AppAction.UNINSTALL, current.eligibility.ruleRevision, copy, taskId = controls.taskId,
            source = if (current.state.system) "SYSTEM" else "USER", sourceEvidence = "PACKAGE_STATE_AND_APK", label = archive.label)
        save(change) // durable BEFORE either the task mark or command is sent.
        controls(pkg, current.state.json(), "installed=${change.expectedInstalled} enabled=$expectedEnabled")
        when (action) {
            AppAction.UNINSTALL -> session.uninstallCurrentUser(pkg, device.user, device.api)
            else -> session.setApplicationEnabled(pkg, expectedEnabled, device.user, device.api)
        }
        controls.checkActive()
        val after = read(session, device, pkg, controls::checkActive)
        require(if (action == AppAction.UNINSTALL) after?.state?.installed != true else after?.state?.enabled == expectedEnabled && after.state.installed) { "应用变更发送后读回未匹配，结果待核对" }
        save(change.copy(status = "APPLIED")); return after
    }
}
