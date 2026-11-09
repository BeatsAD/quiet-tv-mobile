package home.quiet.mobile

import home.quiet.mobile.release.*
import org.junit.Assert.*
import org.junit.Test

class QuietTvSelectionTest {
    private val signer=listOf("a".repeat(64))
    private fun release(code:Long=296,min:Int=21,profile:String="standard",abis:List<String> = emptyList()) = ReleaseArtifact(
        "release-$code","home.quiet.tv","1.3.6",code,min,abis,signer,1024,"b".repeat(64),
        "https://github.com/BeatsAD/quiet-tv/releases/download/v1.3.6/quiet.apk",profile,"standard","test",15)
    private fun installed(code:Long=272,min:Int=21,version:String="1.3.4") = ApkArtifact("installed","file","QuietTV.apk","home.quiet.tv","QuietTV",version,code,min,28,
        emptyList(),signer,1024,"c".repeat(64),31,listOf("home.quiet.tv/home.quiet.tv.HomeActivity"),false)
    @Test fun unpublishedOldBuildUsesVerifiedStandardShape() {
        val result=SignedCatalog(15,listOf(release())).select(31,listOf("armeabi-v7a"),installed())
        assertEquals(ReleaseStatus.AVAILABLE,result.status);assertEquals(296L,result.artifact!!.code)
    }
    @Test fun currentAndNewerLocalAreDifferentFromUnavailable() {
        val catalog=SignedCatalog(15,listOf(release()))
        assertEquals(ReleaseStatus.CURRENT,catalog.select(31,listOf("arm64-v8a"),installed(296,version="1.3.6")).status)
        assertEquals(ReleaseStatus.NEWER_LOCAL,catalog.select(31,listOf("arm64-v8a"),installed(300,version="1.3.7")).status)
        assertEquals(ReleaseStatus.NEWER_LOCAL,catalog.select(31,listOf("arm64-v8a"),installed(55,version="2.0.0")).status)
        assertEquals(ReleaseStatus.NEWER_LOCAL,catalog.select(31,listOf("arm64-v8a"),installed(178,version="1.3.7.1")).status)
    }
    @Test fun firmwareAndAbiSelectTheActualSystem() {
        val catalog=SignedCatalog(15,listOf(release(296,abis=listOf("arm64-v8a")),release(297,14,"legacy14")))
        assertEquals(ReleaseStatus.NO_COMPATIBLE,catalog.select(31,listOf("armeabi-v7a")).status)
        assertEquals(297L,catalog.select(18,listOf("armeabi-v7a")).artifact!!.code)
        assertEquals(296L,catalog.select(31,listOf("arm64-v8a")).artifact!!.code)
    }
    @Test fun noNativeLibrariesDoNotRequirePhoneOrCpuAbi() {
        assertNotNull(SignedCatalog(15,listOf(release())).select(31,listOf("armeabi-v7a")).artifact)
    }
    @Test fun unrecognizedHomesAndRelayNeverGuessAProfile() {
        val catalog=SignedCatalog(15,listOf(release()))
        assertEquals(ReleaseStatus.UNKNOWN_PROFILE,catalog.select(31,listOf("arm64-v8a"),installed().copy(defaultHomeComponents=listOf("home.quiet.tv/.Other"))).status)
        assertEquals(ReleaseStatus.UNKNOWN_PROFILE,catalog.select(31,listOf("arm64-v8a"),installed().copy(defaultHomeComponents=emptyList())).status)
    }
    @Test fun localEntryRequiresIdentityPublisherAndNormalHome() {
        val catalog=SignedCatalog(15,listOf(release()))
        QuietTvIdentity.requireTrusted(installed(),catalog)
        listOf(installed().copy(packageName="other.app"),installed().copy(signers=listOf("d".repeat(64))),
            installed().copy(defaultHomeComponents=emptyList()),installed().copy(splitRequired=true)).forEach {
            assertTrue(runCatching{QuietTvIdentity.requireTrusted(it,catalog)}.isFailure)
        }
    }
    @Test fun signerConflictHasNoCandidate() {
        val result=SignedCatalog(15,listOf(release())).select(31,listOf("arm64-v8a"),installed().copy(signers=listOf("d".repeat(64))))
        assertEquals(ReleaseStatus.IDENTITY_CONFLICT,result.status);assertNull(result.artifact)
    }
    @Test fun legacyUsesItsOwnShapeAndCannotJumpToStandardOnANewerTv() {
        val result=SignedCatalog(15,listOf(release(),release(297,14,"legacy14"))).select(31,listOf("arm64-v8a"),installed(min=14))
        assertEquals("legacy14",result.artifact!!.compatibility)
    }
    @Test fun unknownLocalVersionAndChannelDoNotInventAnUpdate() {
        val catalog=SignedCatalog(15,listOf(release()))
        assertEquals(ReleaseStatus.UNKNOWN_PROFILE,catalog.select(31,listOf("arm64-v8a"),installed(version="developer")).status)
        assertEquals(ReleaseStatus.NO_COMPATIBLE,catalog.select(31,listOf("arm64-v8a"),channel="stable").status)
    }
    @Test fun localSelectionAlsoRejectsSemanticDowngradeDespiteHigherBuildCode() {
        val public=installed(296,version="1.3.6")
        assertThrows(IllegalArgumentException::class.java){requireQuietTvUpgrade(public,installed(178,version="1.3.7.1"))}
        assertThrows(IllegalArgumentException::class.java){requireQuietTvUpgrade(public,installed(55,version="2.0.0"))}
        assertThrows(IllegalArgumentException::class.java){requireQuietTvUpgrade(public,installed(version="unknown"))}
        requireQuietTvUpgrade(public,installed());requireQuietTvUpgrade(public,public)
    }
}
