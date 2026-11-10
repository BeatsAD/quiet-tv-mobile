package home.quiet.mobile

import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.data.TaskState
import home.quiet.mobile.task.executionSnapshot
import org.junit.Assert.*
import org.junit.Test

class TaskRecoveryStateTest {
    @Test fun processDeathDoesNotGrantPermissionToRepeatSentWrites() {
        assertEquals(TaskState.UNKNOWN, TaskState.interrupted(true, true))
        assertEquals(TaskState.INTERRUPTED, TaskState.interrupted(true, false))
        assertEquals(TaskState.INTERRUPTED, TaskState.interrupted(false, false))
        val task = TaskEntry().apply { id=42; kind="INSTALL_APK"; deviceKey="same-tv"; androidUser=10; writeOperation=true; sent=true; state="UNKNOWN" }
        val read = task.executionSnapshot()
        assertTrue(read.needsReadback); assertEquals("READ_BACK", read.nextAction)
        assertEquals("same-tv", read.deviceKey); assertEquals(10, read.user)
        assertEquals("UNKNOWN", task.state); assertEquals(42L, task.id)
    }
    @Test fun explicitNoChangeAndCommittedMediaRemainDifferentFromUnknownEffects() {
        assertEquals(TaskState.UNKNOWN, TaskState.failed(true, false, 0))
        assertEquals(TaskState.UNKNOWN, TaskState.failed(true, false, 2))
        assertEquals(TaskState.FAILED, TaskState.failed(true, true, 0))
        assertEquals(TaskState.PARTIAL, TaskState.failed(true, true, 2))
        assertEquals(TaskState.FAILED, TaskState.failed(false, false, 0))
    }
    @Test fun awaitingInstallerIsNeitherCompletionNorRetryPermission() {
        val task=TaskEntry().apply { kind="INSTALL_MOBILE_UPDATE"; writeOperation=true; sent=true; state="WAITING_USER" }
        assertFalse(task.executionSnapshot().resultAvailable)
        assertEquals("CHECK_INSTALLER", task.executionSnapshot().nextAction)
        task.state="RUNNING"
        assertEquals("READ_BACK", task.executionSnapshot().nextAction)
        task.state="COMPLETED"
        assertEquals("REVIEW_RESULT", task.executionSnapshot().nextAction)
    }
    @Test fun sqlAndInMemoryPendingSetsUseTheSameLegacyStateNames() {
        for (state in TaskState.entries) {
            assertEquals(state.name, TaskState.ACTIVE_SQL.contains("'${state.name}'"), state.active())
            assertEquals(state.name, TaskState.READBACK_SQL.contains("'${state.name}'"), state.needsReadback(true,true))
            assertFalse(state.needsReadback(false,true)); assertFalse(state.needsReadback(true,false))
        }
    }
    @Test fun unsupportedRecordsRemainOpaqueAndConservativeWithoutBeingRewritten() {
        val task=TaskEntry().apply { state="FUTURE_STATE"; writeOperation=true; sent=true }
        val read=task.executionSnapshot()
        assertEquals(TaskState.UNKNOWN, read.phase); assertEquals("FUTURE_STATE", read.rawState)
        assertTrue(read.needsReadback); assertEquals("FUTURE_STATE", task.state)
    }
}
