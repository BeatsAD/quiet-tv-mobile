package home.quiet.mobile

import home.quiet.mobile.adb.parseBroadcastReply
import home.quiet.mobile.desktop.TvGuardStatus
import home.quiet.mobile.release.ReleaseStatus
import home.quiet.mobile.release.SignedRelease
import home.quiet.mobile.release.select
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TvGuardAndCatalogTest {
    @Test fun bundledCatalogVerifies211AndSelectsByAndroidApi() {
        val rawDir = File("src/main/res/raw")
        val key = SignedRelease.publicKey(File(rawDir, "quiettv_update_public.der").readBytes())
        val catalog = SignedRelease.verify(File(rawDir, "quiettv_install_catalog.json").readBytes(), key, 27)
        assertTrue(catalog.revision >= 27L)

        val api31 = catalog.select(31, listOf("arm64-v8a"))
        assertEquals(ReleaseStatus.AVAILABLE, api31.status)
        assertEquals("2.1.1", api31.artifact!!.versionName)
        assertEquals("standard", api31.artifact!!.compatibility)
        assertEquals(10481L, api31.artifact!!.code)
        assertTrue(api31.artifact!!.features.isNotEmpty())

        val api19 = catalog.select(19, listOf("armeabi-v7a"))
        assertEquals(ReleaseStatus.AVAILABLE, api19.status)
        assertEquals("2.1.1", api19.artifact!!.versionName)
        assertEquals("legacy19", api19.artifact!!.compatibility)
        assertEquals(10483L, api19.artifact!!.code)

        val api17 = catalog.select(17, listOf("armeabi-v7a"))
        assertEquals(ReleaseStatus.AVAILABLE, api17.status)
        assertEquals("2.1.1", api17.artifact!!.versionName)
        assertEquals("legacy14", api17.artifact!!.compatibility)
        assertEquals(10482L, api17.artifact!!.code)
    }

    @Test fun parseBroadcastReplyAndTvGuardStatus() {
        val raw = """
            Broadcasting: Intent { act=home.quiet.tv.CONFIGURE_HOME_GUARD cmp=home.quiet.tv/.HomeGuardSetupReceiver }
            Broadcast completed: result=-1, data="{"schemaVersion":1,"package":"home.quiet.tv","supported":true,"selected":"com.miui.tv/.Home","candidates":["com.miui.tv/.Home"],"resolvedHome":"com.miui.tv/.Home","paused":false,"accessibilityAllowed":true,"accessibilityBound":true,"permissions":{"writeSecureSettings":true},"adbOnlySupported":true,"adb":{"selected":true,"ready":true,"permissionGranted":true},"adbPortSupported":false,"adbPort":0,"configurationProblem":""}"
        """.trimIndent()
        val (code, data) = parseBroadcastReply(raw)
        assertEquals(-1, code)
        val status = TvGuardStatus.parse("home.quiet.tv", JSONObject(data))
        assertTrue(status.supported)
        assertTrue(status.active)
        assertTrue(status.writeSecureGranted)
        assertTrue(status.keepAdb)
        assertTrue(status.adbReady)
        assertEquals("com.miui.tv/.Home", status.selectedOriginal)
    }
}
