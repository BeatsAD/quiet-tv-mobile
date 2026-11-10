package home.quiet.mobile

import home.quiet.mobile.release.*
import org.junit.Assert.*
import org.junit.Test

class MobileUpdateStateTest {
    private val release=MobileRelease("0.1.0",74,"home.quiet.mobile.debug",26,listOf("arm64-v8a"),listOf("a".repeat(64)),100,"b".repeat(64),"https://example.com/app.apk","",1)
    @Test fun verificationFailureKeepsTheLocalPackageEntryAvailableForRevalidation() {
        val ready=MobileUpdateState("READY",release=release,path="already-checked.apk")
        val failed=ready.copy(status="ERROR",message="检查失败")
        assertEquals(MobileUpdatePhase.ERROR,failed.phase); assertTrue(failed.canInstall)
        assertEquals(ready.path,failed.path); assertSame(release,failed.release)
    }
    @Test fun remoteDownloadAndLocalInstallRemainSeparateDecisions() {
        assertTrue(MobileUpdateState("AVAILABLE",release=release).canDownload)
        assertFalse(MobileUpdateState("AVAILABLE",release=release).canInstall)
        assertTrue(MobileUpdateState("INSTALLER_PENDING",release=release,path="checked.apk").canInstall)
        assertFalse(MobileUpdateState("READY",path="checked.apk").canInstall)
    }
    @Test fun existingWireNamesRoundTripAndUnknownStatusDoesNotOfferAnAction() {
        for(phase in MobileUpdatePhase.entries)assertEquals(phase,MobileUpdatePhase.read(phase.name))
        val unknown=MobileUpdateState("FUTURE",release=release,path="checked.apk")
        assertEquals("FUTURE",unknown.status); assertEquals(MobileUpdatePhase.UNKNOWN,unknown.phase)
        assertFalse(unknown.canInstall); assertFalse(unknown.canDownload)
    }
}
