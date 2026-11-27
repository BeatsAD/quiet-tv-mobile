package home.quiet.mobile.rules

enum class AppAction { OPEN, STOP, CLEAR_CACHE, DISABLE, ENABLE, UNINSTALL, RESTORE_ENABLED, RESTORE_INSTALLED, EXPORT }
data class PackageEvidence(val deviceKey: String, val user: Int, val packageName: String, val system: Boolean,
    val installed: Boolean, val enabled: Int, val signers: List<String>, val singleApk: Boolean,
    val homes: List<String>, val roles: List<String>, val roleCheckComplete: Boolean, val commands: Set<String>, val api: Int, val versionCode: Long = 0)
data class FirmwarePackageRule(val deviceKey: String, val packageName: String, val signers: List<String>, val user: Int,
    val actions: Set<AppAction>, val revision: String, val evidence: String, val minimumVersion: Long = 0, val maximumVersion: Long = 0)
data class AppEligibility(val allowed: Set<AppAction>, val reasons: List<String>, val ruleRevision: String)

/** No universal preinstalled-app allow list. A system write needs an exact evidenced rule. */
class PackagePolicy(private val systemRules: List<FirmwarePackageRule> = emptyList()) {
    fun evaluate(e: PackageEvidence): AppEligibility {
        val allowed = mutableSetOf<AppAction>()
        if (e.singleApk) allowed.add(AppAction.EXPORT)
        val reasons = mutableListOf<String>()
        if (!e.singleApk) reasons.add("完整单 APK 身份尚未核对，分包应用当前只读")
        if (!e.roleCheckComplete) reasons.add("关键系统角色尚未核对")
        if (e.homes.isNotEmpty()) reasons.add("应用提供桌面入口，需保留当前与原桌面恢复能力")
        reasons.addAll(e.roles)
        if (e.packageName in setOf("android", "com.android.systemui", "com.android.settings", "com.android.tv.settings", "home.quiet.tv", "com.coocaa.quiettv")) reasons.add("受保护的系统或桌面应用")
        if (e.signers.isEmpty()) reasons.add("应用签名尚未核对")
        val rule = systemRules.singleOrNull { it.deviceKey == e.deviceKey && it.packageName == e.packageName && it.user == e.user && it.signers.sorted() == e.signers.sorted() && e.versionCode in it.minimumVersion..it.maximumVersion && it.revision.isNotBlank() && it.evidence.isNotBlank() }
        if (e.system && rule == null) reasons.add("此固件与包签名没有已核对的预装处理规则")
        if (e.installed) allowed.add(AppAction.OPEN)
        if (reasons.isNotEmpty()) return AppEligibility(allowed, reasons.distinct(), rule?.revision ?: "user-app-v1")
        if (e.installed) {
            allowed.add(AppAction.STOP)
            if (!e.system && "clear-cache-only" in e.commands) allowed.add(AppAction.CLEAR_CACHE)
            if (e.enabled in 0..1 && setOf("disable-user","enable","default-state").all { it in e.commands } && (!e.system || AppAction.RESTORE_ENABLED in rule?.actions.orEmpty())) allowed.add(AppAction.DISABLE)
            if (e.enabled in 2..4 && "enable" in e.commands) allowed.add(AppAction.ENABLE)
            if ("uninstall" in e.commands && e.api >= 17) allowed.add(AppAction.UNINSTALL)
            if ("default-state" in e.commands && "enable" in e.commands) allowed.add(AppAction.RESTORE_ENABLED)
        } else if (e.system && "install-existing" in e.commands) allowed.add(AppAction.RESTORE_INSTALLED)
        if (e.system) allowed.retainAll((rule?.actions.orEmpty() + AppAction.OPEN + AppAction.EXPORT).toSet())
        return AppEligibility(allowed, emptyList(), rule?.revision ?: "user-app-v1")
    }
}
