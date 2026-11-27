package home.quiet.mobile.task

import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.adb.sameHome

enum class HomeStep { Connect, Inspect, Reconcile, Install, Result, Configure, Verify, Complete }

/** Keeping an observed selection needs no set-home command; changing it still does. */
fun canConfigureDefaultHome(observed: String?, desired: String?, canSetHome: Boolean) =
    defaultHomeIssue(observed, desired, canSetHome) == null

fun defaultHomeIssue(observed: String?, desired: String?, canSetHome: Boolean): String? = when {
    desired == null -> "未能确定 QuietTV 的可用桌面入口，请重新检查。"
    observed == null -> "尚未读到当前默认桌面，请重新检查。"
    sameHome(observed, desired) || canSetHome -> null
    else -> "未检测到直接设置默认桌面的接口，请检查其他设置方式。"
}

fun matchesHomeReceipt(receipt: String, home: String?) = home != null && receipt.startsWith("HOME=") &&
    sameHome(receipt.removePrefix("HOME="), home)

/** One decision shared by the home button and model handoffs. No model-supplied routes. */
fun AssistantState.homeStep(): HomeStep {
    val target = device ?: return HomeStep.Connect
    if (hasPendingDesktopWrite()) return HomeStep.Reconcile
    if (!installRead) return HomeStep.Inspect
    val currentSetup = setup?.takeIf { it.deviceKey == target.key }
    val receipt = installation?.takeIf { it.belongsTo(target) }
    return when {
        receipt != null && (receipt.enabled !in 0..1 || currentSetup?.desiredHome == null) -> HomeStep.Result
        currentSetup == null -> HomeStep.Install
        currentSetup.complete -> HomeStep.Complete
        !currentSetup.configured || !currentSetup.routeMatched -> HomeStep.Configure
        else -> HomeStep.Verify
    }
}

fun pendingDesktopWrite(task: TaskEntry, key: String, user: Int): Boolean =
    task.deviceKey == key && task.androidUser == user && task.sent && task.writeOperation &&
        task.kind in setOf("INSTALL_APK", "CONFIGURE_HOME", "RESTORE_HOME", "TAKEOVER_HOME", "RESTORE_TAKEOVER", "OPEN_QUIETTV") &&
        task.executionSnapshot().needsReadback

fun AssistantState.hasPendingDesktopWrite() = device?.let { d -> (pendingDesktopTasks+records).any { pendingDesktopWrite(it, d.key, d.user) } } == true

data class AiHomeHandoff(val tool: home.quiet.mobile.ai.InstallTool, val expected: AssistantState) {
    fun matches(current: AssistantState) = !current.busy && current.device === expected.device &&
        current.operationRevision == expected.operationRevision && current.installPlan == expected.installPlan &&
        current.setup == expected.setup && current.homeStep() == expected.homeStep()
}

fun AssistantState.matchesAgentPreview(expected:AssistantState,skill:home.quiet.mobile.ai.BuiltInSkill) =
    !busy && !ai.busy && !ai.saving && ai.hasKey && expected.ai.hasKey && device===expected.device && device!=null && operationRevision==expected.operationRevision && ai.config==expected.ai.config &&
        (skill!=home.quiet.mobile.ai.BuiltInSkill.Application || appDetails==expected.appDetails && appDetails!=null)
