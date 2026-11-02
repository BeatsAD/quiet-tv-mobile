package home.quiet.mobile

import home.quiet.mobile.task.identityMatches
import home.quiet.mobile.task.TaskExecution
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class IdentityPolicyTest {
    @Test fun stableDeviceAndExplicitFirstConnectionCanProceed() {
        assertTrue(identityMatches(null, "first", null, null))
        assertTrue(identityMatches("known", "known", null, null))
    }
    @Test fun cancellationBeforeSendCannotMarkOrSendAWrite() {
        val job = Job(); job.cancel()
        var called = false
        val task = TaskExecution(job) { _, _, _ -> called = true }
        assertThrows(CancellationException::class.java) { task("file", "before", "after") }
        assertFalse(called)
    }
    @Test fun approvalOnlyCoversTheExactOldAndNewIdentityPair() {
        assertFalse(identityMatches("old", "new", null, null))
        assertTrue(identityMatches("old", "new", "old", "new"))
        assertFalse(identityMatches("old", "third-device", "old", "new"))
        assertFalse(identityMatches("different-record", "new", "old", "new"))
    }
}
