package home.quiet.mobile.results

import home.quiet.mobile.apps.AppChange
import home.quiet.mobile.data.TaskEntry

enum class AppOutcomeFilter(val title: String) { REMOVED("已移除预装"), DISABLED("已停用") }

data class AppOutcomeItem(val pkg: String, val label: String?, val source: String, val changeId: String, val version: Long)
data class AppOutcomeSummary(val removedItems: List<AppOutcomeItem> = emptyList(), val disabledItems: List<AppOutcomeItem> = emptyList(),
    val pendingPackages: Set<String> = emptySet(), val incompleteRecords: Int = 0, val checkedAt: Long = 0) {
    fun items(filter: AppOutcomeFilter) = if (filter == AppOutcomeFilter.REMOVED) removedItems else disabledItems
    val incomplete get() = incompleteRecords > 0
    val pendingCount get() = pendingPackages.size
}

/** Each observation is bound to the exact change it checked; old cache cannot validate a new write. */
enum class AppOutcomeIdentity { UNKNOWN, MATCH, MISMATCH }
data class AppOutcomeObservation(val pkg: String, val changeId: String, val installed: Boolean?, val enabled: Int?, val version: Long?,
    val system: Boolean?, val checkedAt: Long, val verifiedSource: String = "UNKNOWN", val identity: AppOutcomeIdentity = AppOutcomeIdentity.UNKNOWN)
data class AppOutcomeEvidence(val deviceKey: String, val user: Int, val observations: List<AppOutcomeObservation>)

object AppOutcomes {
    fun identity(change: AppChange, signers: List<String>?, version: Long?): AppOutcomeIdentity =
        if (signers.isNullOrEmpty() || version == null) AppOutcomeIdentity.UNKNOWN
        else if (signers == change.signers && version == change.version) AppOutcomeIdentity.MATCH else AppOutcomeIdentity.MISMATCH

    fun latest(changes: List<AppChange>, tasks: List<TaskEntry>, deviceKey: String, user: Int): List<AppChange> {
        val sent = tasks.associateBy { it.id }
        return changes.filter { it.deviceKey == deviceKey && it.user == user && it.status != "NOT_SENT" }
            .filter { c -> sent[c.taskId]?.let { it.sent && it.writeOperation && it.kind == "PACKAGE_ACTION" &&
                it.deviceKey == deviceKey && it.androidUser == user && it.target == c.pkg } == true }
            .sortedWith(compareByDescending<AppChange> { it.taskId }.thenByDescending { it.createdAt }.thenByDescending { it.id })
            .distinctBy { it.pkg }
    }

    fun summarize(changes: List<AppChange>, tasks: List<TaskEntry>, deviceKey: String, user: Int,
        evidence: AppOutcomeEvidence?, incompleteRecords: Int = 0): AppOutcomeSummary {
        val observations = evidence?.takeIf { it.deviceKey == deviceKey && it.user == user }?.observations.orEmpty().associateBy { it.pkg }
        val removed = mutableListOf<AppOutcomeItem>(); val disabled = mutableListOf<AppOutcomeItem>(); val pending = linkedSetOf<String>()
        val times = mutableListOf<Long>()
        for (change in latest(changes, tasks, deviceKey, user)) {
            if (change.status == "RESTORED" || change.action == "ENABLE" && change.status == "APPLIED") continue
            if (change.status != "APPLIED") { pending.add(change.pkg); continue }
            if (change.action !in setOf("UNINSTALL", "DISABLE")) continue
            val observed = observations[change.pkg]?.takeIf { it.changeId == change.id && it.checkedAt >= change.createdAt }
            if (observed?.identity == AppOutcomeIdentity.MISMATCH) { pending.add(change.pkg); continue }
            if (observed?.installed == null) { pending.add(change.pkg); continue }
            // Installing another APK must invalidate older outcome evidence without adding RPCs to the installation transaction.
            if (tasks.any { it.kind == "INSTALL_APK" && it.sent && it.deviceKey == deviceKey && it.androidUser == user &&
                    it.id > change.taskId && it.target.substringBefore(' ') == change.pkg && it.updatedAt > observed.checkedAt }) {
                pending.add(change.pkg); continue
            }
            times.add(observed.checkedAt)
            if (observed.version != null && observed.version != change.version) { pending.add(change.pkg); continue }
            val source = change.source.takeIf { it != "UNKNOWN" && change.sourceEvidence.isNotBlank() }
                ?: observed.verifiedSource
            if (source == "SYSTEM" && observed.system == false || source == "USER" && observed.system == true) { pending.add(change.pkg); continue }
            val item = AppOutcomeItem(change.pkg, change.label ?: change.backup?.label, source, change.id, change.version)
            when (change.action) {
                "UNINSTALL" -> if (!observed.installed) {
                    if (source == "SYSTEM") removed.add(item) else if (source == "UNKNOWN") pending.add(change.pkg)
                }
                "DISABLE" -> if (observed.installed && observed.enabled == change.expectedEnabled && change.beforeEnabled in 0..1) disabled.add(item)
                    else if (observed.installed && observed.enabled == null) pending.add(change.pkg)
            }
        }
        val ordering = compareBy<AppOutcomeItem> { it.label ?: it.pkg }.thenBy { it.pkg }
        return AppOutcomeSummary(removed.sortedWith(ordering), disabled.sortedWith(ordering), pending, incompleteRecords, times.minOrNull() ?: 0)
    }
}
