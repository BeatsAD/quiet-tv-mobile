package home.quiet.mobile

import home.quiet.mobile.apps.AppChange
import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.results.*
import org.junit.Assert.*
import org.junit.Test

class AppOutcomesTest {
    private fun change(id: Long = 1, pkg: String = "fixture.app", action: String = "DISABLE", source: String = "SYSTEM") =
        AppChange("change-$id", "fixture-tv", 0, pkg, 7, listOf("a".repeat(64)), action, 0, 3, true, action != "UNINSTALL",
            "fixture-rule", null, "APPLIED", id * 10, id, source, if (source == "UNKNOWN") "" else "PACKAGE_STATE_AND_APK", "应用 $id")
    private fun task(c: AppChange) = TaskEntry().apply {
        id = c.taskId; kind = "PACKAGE_ACTION"; deviceKey = c.deviceKey; androidUser = c.user; target = c.pkg; sent = true; writeOperation = true
    }
    private fun observation(c: AppChange, installed: Boolean? = c.expectedInstalled, enabled: Int? = c.expectedEnabled) =
        AppOutcomeObservation(c.pkg, c.id, installed, enabled, c.version, c.source == "SYSTEM", 10000)
    private fun summarize(changes: List<AppChange>, observations: List<AppOutcomeObservation> = changes.map(::observation),
        tasks: List<TaskEntry> = changes.map(::task), evidence: AppOutcomeEvidence = AppOutcomeEvidence("fixture-tv", 0, observations)) =
        AppOutcomes.summarize(changes, tasks, "fixture-tv", 0, evidence)

    @Test fun moreThanOneHundredRecordsHaveExactListsAndCounts() {
        val changes = (1L..180L).map { change(it, "fixture.app$it", if (it % 2L == 0L) "DISABLE" else "UNINSTALL") }
        val result = summarize(changes)
        assertEquals(90, result.removedItems.size); assertEquals(90, result.disabledItems.size)
        assertEquals(180, (result.removedItems + result.disabledItems).map { it.pkg }.toSet().size)
    }
    @Test fun latestSentChangeWinsRegardlessOfInputOrUpdateOrder() {
        val a = change(); val b = change(2, action = "UNINSTALL")
        assertEquals(listOf(b.id), summarize(listOf(b, a), listOf(observation(b))).removedItems.map { it.changeId })
        assertTrue(summarize(listOf(b, a), listOf(observation(b))).disabledItems.isEmpty())
    }
    @Test fun restoredLatestRecordCannotFallBackToOlderSuccess() {
        val a = change(); val b = change(2).copy(status = "RESTORED")
        assertTrue(summarize(listOf(a, b)).disabledItems.isEmpty())
    }
    @Test fun laterEnableRemovesDisabledOutcome() {
        val a = change(); val b = change(2, action = "ENABLE")
        assertTrue(summarize(listOf(a, b)).disabledItems.isEmpty())
    }
    @Test fun pendingSentWriteBlocksOldResult() {
        val a = change(); val b = change(2, action = "UNINSTALL").copy(status = "PLANNED")
        val result = summarize(listOf(a, b), listOf(observation(a)))
        assertTrue(result.disabledItems.isEmpty()); assertEquals(setOf(a.pkg), result.pendingPackages)
    }
    @Test fun unsentPlanDoesNotErasePreviousConfirmedResult() {
        val a = change(); val b = change(2, action = "UNINSTALL").copy(status = "PLANNED")
        val result = summarize(listOf(a, b), listOf(observation(a)), listOf(task(a), task(b).apply { sent = false }))
        assertEquals(1, result.disabledItems.size); assertEquals(0, result.pendingCount)
    }
    @Test fun notSentRecordCannotBeCounted() {
        assertTrue(summarize(listOf(change().copy(status = "NOT_SENT"))).disabledItems.isEmpty())
    }
    @Test fun tasksMustMatchTargetUserKindAndActualSend() {
        val c = change()
        listOf(task(c).apply { target = "other.app" }, task(c).apply { sent = false }, task(c).apply { androidUser = 10 },
            task(c).apply { deviceKey = "other-tv" }, task(c).apply { kind = "TAKEOVER_HOME" }, task(c).apply { writeOperation = false }).forEach {
            assertTrue(summarize(listOf(c), tasks = listOf(it)).disabledItems.isEmpty())
        }
    }
    @Test fun differentTelevisionAndUserNeverMix() {
        val a = change(); val b = change(2, "fixture.other").copy(deviceKey = "other-tv"); val c = change(3, "fixture.user").copy(user = 10)
        assertEquals(listOf(a.pkg), summarize(listOf(a, b, c)).disabledItems.map { it.pkg })
    }
    @Test fun wrongTargetCacheCannotValidateARecord() {
        val c = change()
        assertEquals(1, summarize(listOf(c), evidence = AppOutcomeEvidence("other-tv", 0, listOf(observation(c)))).pendingCount)
        assertEquals(1, summarize(listOf(c), evidence = AppOutcomeEvidence(c.deviceKey, 10, listOf(observation(c)))).pendingCount)
    }
    @Test fun oldObservationCannotValidateNewChange() {
        val a = change(); val b = change(2)
        assertEquals(1, summarize(listOf(a, b), listOf(observation(a))).pendingCount)
    }
    @Test fun observationOlderThanChangeIsPending() {
        val c = change()
        assertEquals(1, summarize(listOf(c), listOf(observation(c).copy(checkedAt = 0))).pendingCount)
    }
    @Test fun externallyReinstalledPackageIsNoLongerRemoved() {
        val c = change(action = "UNINSTALL")
        assertTrue(summarize(listOf(c), listOf(observation(c, installed = true))).removedItems.isEmpty())
    }
    @Test fun externalEnableOrRemovalIsNoLongerDisabled() {
        val c = change()
        assertTrue(summarize(listOf(c), listOf(observation(c, enabled = 1))).disabledItems.isEmpty())
        assertTrue(summarize(listOf(c), listOf(observation(c, installed = false))).disabledItems.isEmpty())
    }
    @Test fun alreadyDisabledBeforeAssistantIsNotAnOutcome() {
        assertTrue(summarize(listOf(change().copy(beforeEnabled = 3))).disabledItems.isEmpty())
    }
    @Test fun userAppUninstallDoesNotCountAsPreinstalledRemoval() {
        val c = change(action = "UNINSTALL", source = "USER")
        assertTrue(summarize(listOf(c)).removedItems.isEmpty()); assertEquals(0, summarize(listOf(c)).pendingCount)
    }
    @Test fun unknownLegacyRemovalStaysPendingWithoutGuessingSource() {
        val c = change(action = "UNINSTALL", source = "UNKNOWN")
        val result = summarize(listOf(c))
        assertTrue(result.removedItems.isEmpty()); assertEquals(1, result.pendingCount)
    }
    @Test fun explicitlyVerifiedLegacySystemSourceCanBeUsed() {
        val c = change(action = "UNINSTALL", source = "UNKNOWN")
        assertEquals(1, summarize(listOf(c), listOf(observation(c).copy(system = true, verifiedSource = "SYSTEM"))).removedItems.size)
    }
    @Test fun differentVersionOrSourceRemainsPending() {
        val c = change()
        assertEquals(1, summarize(listOf(c), listOf(observation(c).copy(version = 8))).pendingCount)
        assertEquals(1, summarize(listOf(c), listOf(observation(c).copy(system = false))).pendingCount)
    }
    @Test fun failedObservationIsPendingAndNotZeroEvidence() {
        val c = change(); val result = summarize(listOf(c), listOf(observation(c, installed = null)))
        assertTrue(result.disabledItems.isEmpty()); assertEquals(1, result.pendingCount)
    }
    @Test fun corruptedRecordsAreReportedSeparatelyFromValidCounts() {
        val c = change()
        val result = AppOutcomes.summarize(listOf(c), listOf(task(c)), c.deviceKey, c.user, AppOutcomeEvidence(c.deviceKey, c.user, listOf(observation(c))), 2)
        assertTrue(result.incomplete); assertEquals(2, result.incompleteRecords); assertEquals(1, result.disabledItems.size)
    }
    @Test fun laterApkInstallationInvalidatesEarlierObservationUntilRechecked() {
        val c = change()
        val install = task(c).apply { id = 2; kind = "INSTALL_APK"; target = c.pkg + "  fixture-hash"; updatedAt = 11000 }
        val result = summarize(listOf(c), tasks = listOf(task(c), install))
        assertTrue(result.disabledItems.isEmpty()); assertEquals(1, result.pendingCount)
        val rechecked = summarize(listOf(c), listOf(observation(c).copy(checkedAt = 12000)), listOf(task(c), install))
        assertEquals(1, rechecked.disabledItems.size)
    }
    @Test fun sameVersionDifferentSignerOverridesHistoricalSourceAndEnabledState() {
        val c = change(source = "USER")
        val identity = AppOutcomes.identity(c, listOf("b".repeat(64)), c.version)
        val result = summarize(listOf(c), listOf(observation(c).copy(identity = identity)))
        assertEquals(AppOutcomeIdentity.MISMATCH, identity)
        assertTrue(result.disabledItems.isEmpty()); assertEquals(setOf(c.pkg), result.pendingPackages)
        assertEquals(AppOutcomeIdentity.MATCH, AppOutcomes.identity(c, c.signers, c.version))
        assertEquals(AppOutcomeIdentity.UNKNOWN, AppOutcomes.identity(c, null, c.version))
    }
    @Test fun identityConflictAlsoBlocksPreinstalledRemoval() {
        val c = change(action = "UNINSTALL")
        val result = summarize(listOf(c), listOf(observation(c).copy(identity = AppOutcomeIdentity.MISMATCH)))
        assertTrue(result.removedItems.isEmpty()); assertEquals(1, result.pendingCount)
    }
}
