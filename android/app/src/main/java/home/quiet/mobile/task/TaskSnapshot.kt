package home.quiet.mobile.task

import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.data.TaskState

/** A task receipt, not a second persisted state and not whole-workflow acceptance. */
data class TaskSnapshot(val id: Long, val kind: String, val deviceKey: String, val user: Int,
    val rawState: String, val phase: TaskState, val write: Boolean, val sent: Boolean) {
    val needsReadback get() = phase.needsReadback(write, sent)
    val resultAvailable get() = phase.resultAvailable()
    val nextAction get() = when {
        needsReadback -> "READ_BACK"
        phase == TaskState.WAITING_USER -> "CHECK_INSTALLER"
        !resultAvailable -> "WAIT"
        else -> "REVIEW_RESULT"
    }
}
fun TaskEntry.executionSnapshot() = TaskSnapshot(id, kind, deviceKey, androidUser, state, TaskState.read(state), writeOperation, sent)
