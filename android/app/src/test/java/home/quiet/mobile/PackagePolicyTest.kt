package home.quiet.mobile

import home.quiet.mobile.rules.*
import org.junit.Assert.*
import org.junit.Test

class PackagePolicyTest {
    private fun evidence(system: Boolean = false) = PackageEvidence("fixture-firmware-user10", 10, "test.user.app", system, true, 0,
        listOf("a".repeat(64)), true, emptyList(), emptyList(), true, setOf("enable", "default-state", "disable-user", "uninstall", "install-existing"), 31)
    @Test fun ordinaryUserAppAllowsSingleActionsAndExactDefaultRestoration() {
        val allowed = PackagePolicy().evaluate(evidence()).allowed
        assertTrue(allowed.containsAll(setOf(AppAction.DISABLE, AppAction.UNINSTALL, AppAction.RESTORE_ENABLED, AppAction.EXPORT)))
        assertFalse(AppAction.ENABLE in allowed)
    }
    @Test fun systemPackagesRequireTheExactFirmwareUserAndSignerRule() {
        val e = evidence(true)
        assertEquals(setOf(AppAction.OPEN, AppAction.EXPORT), PackagePolicy().evaluate(e).allowed)
        val rule = FirmwarePackageRule(e.deviceKey, e.packageName, e.signers, e.user, setOf(AppAction.DISABLE,AppAction.RESTORE_ENABLED), "fixture-only-1", "loopback fixture; no production firmware approval")
        assertEquals(setOf(AppAction.OPEN, AppAction.EXPORT, AppAction.DISABLE,AppAction.RESTORE_ENABLED), PackagePolicy(listOf(rule)).evaluate(e).allowed)
        assertFalse(AppAction.DISABLE in PackagePolicy(listOf(rule)).evaluate(e.copy(user = 0)).allowed)
        assertFalse(AppAction.DISABLE in PackagePolicy(listOf(rule)).evaluate(e.copy(deviceKey = "other-firmware")).allowed)
        assertFalse(AppAction.DISABLE in PackagePolicy(listOf(rule)).evaluate(e.copy(signers = listOf("b".repeat(64)))).allowed)
    }
    @Test fun homeAndCriticalRolesRemainProtectedEvenWithASystemRule() {
        val e = evidence(true); val rule = FirmwarePackageRule(e.deviceKey, e.packageName, e.signers, e.user, AppAction.entries.toSet(), "fixture", "local test")
        for (guarded in listOf(e.copy(homes = listOf("test.user.app/.Home")), e.copy(roles = listOf("正在启用的无障碍或守护服务")), e.copy(roleCheckComplete = false))) {
            assertFalse(AppAction.DISABLE in PackagePolicy(listOf(rule)).evaluate(guarded).allowed)
            assertFalse(AppAction.UNINSTALL in PackagePolicy(listOf(rule)).evaluate(guarded).allowed)
        }
    }
    @Test fun incompleteArchivesAndMissingCommandsNeverGainWriteEligibility() {
        assertFalse(AppAction.DISABLE in PackagePolicy().evaluate(evidence().copy(singleApk = false)).allowed)
        assertFalse(AppAction.UNINSTALL in PackagePolicy().evaluate(evidence().copy(commands = emptySet())).allowed)
        assertFalse(AppAction.RESTORE_ENABLED in PackagePolicy().evaluate(evidence().copy(commands = setOf("enable"))).allowed)
        assertFalse(AppAction.DISABLE in PackagePolicy().evaluate(evidence().copy(commands = setOf("disable-user"))).allowed)
    }
    @Test fun packageVersionOutsideTheReviewedRangeWithdrawsSystemEligibility() {
        val e=evidence(true).copy(versionCode=7)
        val r=FirmwarePackageRule(e.deviceKey,e.packageName,e.signers,e.user,setOf(AppAction.DISABLE,AppAction.RESTORE_ENABLED),"range-1","controlled fixture",7,8)
        assertTrue(AppAction.DISABLE in PackagePolicy(listOf(r)).evaluate(e).allowed)
        assertFalse(AppAction.DISABLE in PackagePolicy(listOf(r)).evaluate(e.copy(versionCode=9)).allowed)
    }
}
