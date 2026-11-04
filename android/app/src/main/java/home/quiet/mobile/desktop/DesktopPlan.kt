package home.quiet.mobile.desktop

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.sameHome
import home.quiet.mobile.rules.FirmwareProfile
import java.util.UUID

enum class DesktopRoute(val wire: String, val title: String) {
    STANDARD("standard_home", "标准默认桌面"), ORIGINAL_DISABLE("original_disable", "保留安装并停用原桌面"),
    SYSTEM_SETTINGS("system_settings", "系统桌面选择"), RELAY("vendor_relay", "厂商中转"), GUARD("guard", "兼容守护")
}
data class HomePackage(val packageName: String, val version: Long, val signers: List<String>, val installed: Boolean,
    val enabled: Int, val homes: List<String>, val rolesComplete: Boolean, val protectedRoles: List<String>) {
    fun sameIdentity(other: HomePackage) = packageName == other.packageName && version == other.version && signers.isNotEmpty() && signers.sorted() == other.signers.sorted()
}
data class DesktopPlan(val id: String = UUID.randomUUID().toString(), val deviceKey: String, val user: Int,
    val fingerprintHash: String, val route: DesktopRoute, val baselineHome: String?, val originalHome: String?, val desiredHome: String?,
    val original: HomePackage?, val quiet: HomePackage?, val ruleRevision: String, val available: Boolean,
    val reason: String, val createdAt: Long = System.currentTimeMillis()) {
    val steps get() = when (route) {
        DesktopRoute.ORIGINAL_DISABLE -> listOf("保存原桌面身份与启用状态", "启动 QuietTV 并核对当前用户前台", "仅停用当前用户原桌面", "重新设置 QuietTV 默认桌面", "读回两端应用与默认 HOME")
        DesktopRoute.STANDARD -> listOf("保存原桌面与恢复记录", "设置 QuietTV 默认桌面", "读回默认 HOME")
        DesktopRoute.SYSTEM_SETTINGS -> listOf("打开已核对的系统桌面设置", "在电视上选择 QuietTV", "返回手机重新核对")
        else -> listOf("核对电视维护接口、适配规则与恢复能力")
    }
    val recovery get() = if (route == DesktopRoute.ORIGINAL_DISABLE) "先恢复原启用状态，再恢复原默认 HOME。保留 QuietTV 与应用数据。" else "按本机记录恢复原默认 HOME，保留两个桌面。"
}

object DesktopPlanner {
    fun plans(d: DeviceSnapshot, home: String?, originalHome: String?, desiredHome: String?, original: HomePackage?, quiet: HomePackage?,
        commands: Set<String>, canSetHome: Boolean, settings: String?, profile: FirmwareProfile?): List<DesktopPlan> {
        val quietReady = quiet != null && quiet.installed && quiet.enabled in 0..1 && quiet.homes.any { sameHome(it,desiredHome) } && quiet.signers.isNotEmpty()
        val originalReady = original != null && original.installed && original.enabled in 0..1 && original.homes.any { sameHome(it,originalHome) } && original.signers.isNotEmpty()
        val base = d.uniqueIdentity && quietReady && home != null && canSetHome
        val exact = profile?.takeIf { it.matches(d) && it.allowOriginalDisable && sameHome(it.originalHome,originalHome) && sameHome(it.quietHome,desiredHome) }
        val identities = exact != null && listOfNotNull(original, quiet).size == 2 && listOfNotNull(original, quiet).all { pkg ->
            exact.packages.singleOrNull { it.matches(pkg.packageName, pkg.version, pkg.signers) } != null
        }
        val restoreCommand = if (original?.enabled == 0) "default-state" else "enable"
        val disable = base && originalReady && !sameHome(originalHome,desiredHome) && identities &&
            listOf(originalHome,desiredHome).any { sameHome(it,home) } && original?.rolesComplete == true && original.protectedRoles.isEmpty() &&
            original.packageName !in criticalPackages && quiet?.rolesComplete == true && quiet.protectedRoles.isEmpty() &&
            setOf("disable-user", restoreCommand).all { it in commands }
        fun plan(route: DesktopRoute, available: Boolean, reason: String) = DesktopPlan(deviceKey = d.key, user = d.user, fingerprintHash = d.fingerprintHash,
            route = route, baselineHome = home, originalHome = originalHome, desiredHome = desiredHome, original = original, quiet = quiet,
            ruleRevision = if (route == DesktopRoute.ORIGINAL_DISABLE) exact?.revision.orEmpty() else "standard-home-v1", available = available, reason = reason)
        return listOf(
            plan(DesktopRoute.STANDARD, base && (sameHome(home,desiredHome) || originalReady), "优先使用系统默认桌面，原桌面保持启用。"),
            plan(DesktopRoute.SYSTEM_SETTINGS, settings != null, "在电视上完成选择后重新核对，不自动视为已配置。"),
            plan(DesktopRoute.ORIGINAL_DISABLE, disable, if (disable) "当前固件、组件、签名与版本符合已审核规则。" else "缺少精确适配规则、依赖核对或恢复能力，保留原桌面。"),
            plan(DesktopRoute.RELAY, false, "需要匹配固件的电视端中转接口与验收依据。"),
            plan(DesktopRoute.GUARD, false, "需要电视端守护接口与独立授权；依赖原桌面的守护不能同时停用原桌面。")
        )
    }
    val criticalPackages = setOf("android", "com.android.systemui", "com.android.settings", "com.android.tv.settings", "home.quiet.tv", "com.coocaa.quiettv")
}

/** Small typed port for the two writes in this route; never accepts shell or model text. */
interface DesktopPort {
    fun assertTarget(key: String, user: Int)
    fun home(): String?
    fun readPackage(pkg: String): HomePackage
    fun launchQuiet(component: String)
    fun setEnabled(pkg: String, value: Int)
    fun setHome(component: String)
}
enum class DesktopOutcome { APPLIED, BASELINE, RESTORED, PARTIAL, CONFLICT }
class DesktopTakeover(private val port: DesktopPort) {
    private fun identities(plan: DesktopPlan): Pair<HomePackage, HomePackage> {
        port.assertTarget(plan.deviceKey, plan.user)
        require(plan.available && plan.route == DesktopRoute.ORIGINAL_DISABLE && !sameHome(plan.originalHome,plan.desiredHome) &&
            plan.originalHome != null && plan.desiredHome != null && plan.original != null && plan.original.enabled in 0..1 && plan.quiet != null &&
            plan.quiet.packageName in setOf("home.quiet.tv","com.coocaa.quiettv") && plan.ruleRevision.isNotBlank()) { "接管方案没有执行资格" }
        val original = port.readPackage(plan.original.packageName); val quiet = port.readPackage(plan.quiet.packageName)
        require(plan.original.sameIdentity(original) && plan.quiet.sameIdentity(quiet) && original.installed && quiet.installed &&
            original.homes.any { sameHome(it,plan.originalHome) } && quiet.homes.any { sameHome(it,plan.desiredHome) } && quiet.enabled in 0..1 &&
            original.rolesComplete && quiet.rolesComplete && original.protectedRoles.isEmpty() && quiet.protectedRoles.isEmpty() &&
            original.packageName !in DesktopPlanner.criticalPackages) { "桌面版本、身份、依赖或启用状态发生变化" }
        return original to quiet
    }
    fun inspect(plan: DesktopPlan, sentSteps: List<String>): DesktopOutcome = try {
        val original = identities(plan).first; val home = port.home()
        when {
            original.enabled == plan.original!!.enabled && sameHome(home,plan.originalHome) -> DesktopOutcome.RESTORED
            original.enabled == plan.original.enabled && sameHome(home,plan.baselineHome) -> DesktopOutcome.BASELINE
            original.enabled == 3 && sameHome(home,plan.desiredHome) && "disable_original" in sentSteps -> DesktopOutcome.APPLIED
            original.enabled in setOf(plan.original.enabled, 3) && listOf(plan.originalHome,plan.desiredHome,null).any { sameHome(it,home) } &&
                ("disable_original" in sentSteps || original.enabled==plan.original.enabled && "try_quiet" in sentSteps) -> DesktopOutcome.PARTIAL
            else -> DesktopOutcome.CONFLICT
        }
    } catch (_: IllegalArgumentException) { DesktopOutcome.CONFLICT }

    fun apply(plan: DesktopPlan, beforeWrite: (String) -> Unit, afterRead: (String) -> Unit) {
        val original = identities(plan).first
        require(original.enabled == plan.original!!.enabled && sameHome(port.home(),plan.baselineHome)) { "现场已变化，请重新准备接管方案" }
        beforeWrite("try_quiet");port.launchQuiet(plan.desiredHome!!)
        require(identities(plan).first.enabled==plan.original.enabled && sameHome(port.home(),plan.baselineHome)) { "试用期间桌面状态发生变化，停止接管" };afterRead("try_quiet")
        beforeWrite("disable_original"); port.setEnabled(original.packageName, 3)
        require(identities(plan).first.enabled == 3) { "停用原桌面后读回未匹配" }; afterRead("disable_original")
        require(port.home().let { home -> listOf(plan.baselineHome,plan.desiredHome,null).any { sameHome(it,home) } }) { "默认桌面发生其他变化，停止后续设置" }
        beforeWrite("set_quiet_home"); port.setHome(plan.desiredHome!!)
        require(identities(plan).first.enabled == 3 && sameHome(port.home(),plan.desiredHome)) { "接管后默认 HOME 或原桌面状态未匹配" }; afterRead("set_quiet_home")
    }
    fun restore(plan: DesktopPlan, sentSteps: List<String>, beforeWrite: (String) -> Unit, afterRead: (String) -> Unit) {
        require(inspect(plan, sentSteps) in setOf(DesktopOutcome.APPLIED, DesktopOutcome.PARTIAL, DesktopOutcome.BASELINE, DesktopOutcome.RESTORED)) { "现场不属于此接管记录，停止恢复" }
        val original = identities(plan).first
        if (original.enabled != plan.original!!.enabled) {
            beforeWrite("restore_enabled"); port.setEnabled(original.packageName, plan.original.enabled)
            require(identities(plan).first.enabled == plan.original.enabled) { "原启用状态读回未匹配" }; afterRead("restore_enabled")
        }
        require(port.home().let { home -> listOf(plan.originalHome,plan.desiredHome,null).any { sameHome(it,home) } }) { "默认桌面已被其他操作改变，停止恢复" }
        if (!sameHome(port.home(),plan.originalHome)) {
            beforeWrite("restore_home"); port.setHome(plan.originalHome!!)
            require(identities(plan).first.enabled == plan.original.enabled && sameHome(port.home(),plan.originalHome)) { "恢复原默认桌面后读回未匹配" }; afterRead("restore_home")
        }
    }
}
