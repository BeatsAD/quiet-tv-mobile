package home.quiet.mobile.task

import home.quiet.mobile.data.TaskEntry

enum class HomeStep { Connect, Inspect, Reconcile, Install, Configure, Verify, Complete }

/** One decision shared by the home button and model handoffs. No model-supplied routes. */
fun AssistantState.homeStep(): HomeStep = when {
    device == null -> HomeStep.Connect
    hasPendingDesktopWrite() -> HomeStep.Reconcile
    !installRead -> HomeStep.Inspect
    setup == null -> HomeStep.Install
    setup.complete -> HomeStep.Complete
    !setup.configured || setup.desiredHome==null || setup.observedHome != setup.desiredHome -> HomeStep.Configure
    else -> HomeStep.Verify
}

fun pendingDesktopWrite(task: TaskEntry, key: String, user: Int): Boolean =
    task.deviceKey == key && task.androidUser == user && task.sent && task.writeOperation &&
        task.kind in setOf("INSTALL_APK", "CONFIGURE_HOME", "RESTORE_HOME") &&
        task.state in setOf("UNKNOWN", "SENT", "READING", "PREPARING", "RUNNING")

fun AssistantState.hasPendingDesktopWrite() = device?.let { d -> (pendingDesktopTasks+records).any { pendingDesktopWrite(it, d.key, d.user) } } == true

data class AiHomeHandoff(val tool: home.quiet.mobile.ai.InstallTool, val expected: AssistantState) {
    fun matches(current: AssistantState) = !current.busy && current.device === expected.device &&
        current.operationRevision == expected.operationRevision && current.installPlan == expected.installPlan &&
        current.setup == expected.setup && current.homeStep() == expected.homeStep()
}

fun AssistantState.matchesAgentPreview(expected:AssistantState,skill:home.quiet.mobile.ai.BuiltInSkill) =
    !busy && !ai.busy && !ai.saving && ai.hasKey && expected.ai.hasKey && device===expected.device && device!=null && operationRevision==expected.operationRevision && ai.config==expected.ai.config &&
        (skill!=home.quiet.mobile.ai.BuiltInSkill.Application || appDetails==expected.appDetails && appDetails!=null)
