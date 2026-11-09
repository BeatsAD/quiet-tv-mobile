package home.quiet.mobile.adb

import org.junit.Assert.*
import org.junit.Test

class PackageStateTest {
    private val dump = """
        Packages:
          Package [home.quiet.tv] (abc):
            versionCode=257 minSdk=21 targetSdk=28
            versionName=1.3.3
            pkgFlags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]
            User 0: installed=true hidden=false stopped=false enabled=0
            User 10: installed=false hidden=false stopped=true enabled=3
        Hidden system packages:
          Package [home.quiet.tv] (old):
            versionCode=1 minSdk=21
            pkgFlags=[ SYSTEM ]
            User 0: installed=true stopped=false enabled=1
    """.trimIndent()
    @Test fun explicitUserAndDefaultEnableStateArePreserved() {
        val owner = PackageState.parseDump("home.quiet.tv", 0, dump, listOf("/data/app/a/base.apk"))
        assertEquals(257L, owner.versionCode); assertTrue(owner.installed); assertFalse(owner.system); assertEquals(0, owner.enabled)
        val other = PackageState.parseDump("home.quiet.tv", 10, dump, emptyList())
        assertFalse(other.installed); assertTrue(other.stopped); assertEquals(3, other.enabled)
    }
    @Test fun missingUserAndAmbiguousStateNeverBecomeNotInstalled() {
        for (text in listOf(dump.replace("User 0:", "User 1:"), dump.replace("enabled=0", "enabled=unknown"), dump.replace("pkgFlags=", "bad="))) {
            try { PackageState.parseDump("home.quiet.tv", 0, text, emptyList()); fail() } catch (_: IllegalStateException) { }
        }
    }
    @Test fun pathsAndComponentsCannotBecomeCommands() {
        listOf("/data/app/a/../base.apk", "/data/app/a/base.apk\nwhoami", "/sdcard/Download/a.apk").forEach {
            try { PackageState.apkPath(it); fail(it) } catch (_: IllegalArgumentException) { }
        }
        assertEquals("com.coocaa.quiettv/home.quiet.tv.HomeActivity", PackageState.component("com.coocaa.quiettv/home.quiet.tv.HomeActivity"))
        try { PackageState.component("home.quiet.tv/.Home; reboot"); fail() } catch (_: IllegalArgumentException) { }
        val client = AdbClient()
        try { client.installStagedApk("/sdcard/Download/a.apk", 31, 0); fail() } catch (_: IllegalArgumentException) { }
    }
    @Test fun api16RequiresExplicitOwnerButDoesNotInventModernInstalledField() {
        val legacy=dump.replace(" installed=true","")
        assertTrue(PackageState.parseDump("home.quiet.tv",0,legacy,listOf("/data/app/tv.apk"),16).installed)
        assertThrows(IllegalStateException::class.java){PackageState.parseDump("home.quiet.tv",0,legacy,listOf("/data/app/tv.apk"),17)}
        assertThrows(IllegalStateException::class.java){PackageState.parseDump("home.quiet.tv",0,legacy.replace("User 0:","User 1:"),listOf("/data/app/tv.apk"),16)}
        assertThrows(IllegalArgumentException::class.java){PackageState.parseDump("home.quiet.tv",10,legacy,listOf("/data/app/tv.apk"),16)}
    }
}
