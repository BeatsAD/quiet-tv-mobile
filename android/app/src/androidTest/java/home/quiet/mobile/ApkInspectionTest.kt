package home.quiet.mobile

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.os.Build
import home.quiet.mobile.release.ApkInspector
import home.quiet.mobile.release.ApkValidationException
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Reads archives on the phone. Does not install or contact any television. */
@RunWith(AndroidJUnit4::class)
class ApkInspectionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun disabledBootHomeStaysProtectedButOnlyTheNormalHomeIsSelected() {
        val fixture=File(requireNotNull(context.getExternalFilesDir("fixtures")),"default-home-regression.apk")
        org.junit.Assume.assumeTrue("Copy the local two-HOME regression APK before running this check",fixture.isFile)
        val artifact=ApkInspector(context).inspect(fixture,31)
        val mainHome="home.quiet.tv/home.quiet.tv.HomeActivity"
        assertEquals("home.quiet.tv",artifact.packageName)
        assertEquals(setOf(mainHome,"home.quiet.tv/home.quiet.tv.BootHomeActivity"),artifact.homeComponents.toSet())
        assertEquals(listOf(mainHome),artifact.defaultHomeComponents)
        assertEquals(mainHome,artifact.defaultHome("home.quiet.tv/.HomeActivity"))
        assertEquals(mainHome,artifact.defaultHome("vendor/.Home"))
        assertEquals(artifact,home.quiet.mobile.release.ApkArtifact.parse(artifact.json()))
        val old=org.json.JSONObject(artifact.json()).apply{remove("defaultHomeComponents")}
        val legacy=home.quiet.mobile.release.ApkArtifact.parse(old.toString())
        assertEquals(artifact.homeComponents,legacy.defaultHomeComponents)
        assertNull(legacy.defaultHome("vendor/.Home"))
    }
    @Test fun completeSignatureAndIdentityAreVerifiedOnAndroid() {
        val source = File(context.applicationInfo.sourceDir)
        val artifact = ApkInspector(context).inspect(source)
        assertEquals(context.packageName, artifact.packageName)
        assertEquals(BuildConfig.VERSION_CODE.toLong(), artifact.versionCode)
        assertEquals(26, artifact.minimumSdk)
        assertEquals(1, artifact.signers.size)
        assertEquals(64, artifact.signers.single().length)
        assertEquals(source.length(), artifact.bytes)
        assertEquals(ApkInspector.sha256(source), artifact.sha256)
        assertTrue(artifact.abis.contains("arm64-v8a"))
        assertTrue(artifact.homeComponents.isEmpty())
        assertFalse(artifact.splitRequired)
        assertEquals(artifact, home.quiet.mobile.release.ApkArtifact.parse(artifact.json()))
        assertEquals(Build.VERSION.SDK_INT, artifact.verifiedApi)
    }
    @Test fun modifiedSignedBytesAreRejected() {
        val copy = File(context.cacheDir, "tampered-${UUID.randomUUID()}.apk")
        File(context.applicationInfo.sourceDir).copyTo(copy)
        RandomAccessFile(copy, "rw").use { file ->
            file.seek(128); val byte = file.read(); file.seek(128); file.write(byte xor 1)
        }
        try { ApkInspector(context).inspect(copy); fail("Modified bytes must fail full signature verification") }
        catch (_: ApkValidationException) { /* expected */ }
    }
    @Test fun publicTvArchivesAreInspectedWithoutInstallingThem() {
        val directory = requireNotNull(context.getExternalFilesDir("fixtures"))
        val modernFile = File(directory, "QuietTV_1.3.3_Android5.0AndAbove_Test.apk")
        val legacyFile = File(directory, "QuietTV_1.3.3_Android4.0-4.4_Test.apk")
        org.junit.Assume.assumeTrue("Optional public archive fixtures must be copied to the phone", modernFile.isFile && legacyFile.isFile)
        val modern = ApkInspector(context).inspect(modernFile, 21)
        val legacy = ApkInspector(context).inspect(legacyFile, 14)
        for (artifact in listOf(modern, legacy)) {
            assertEquals("home.quiet.tv", artifact.packageName)
            assertEquals(listOf("ff3108659c8cf2188e613de82daf32ba679321d85295295d3c42e041a3978d39"), artifact.signers)
            assertTrue(artifact.homeComponents.any { it.startsWith("home.quiet.tv/") })
            assertFalse(artifact.splitRequired); assertTrue(artifact.abis.isEmpty())
        }
        assertEquals(21, modern.minimumSdk); assertEquals(14, legacy.minimumSdk)
        assertEquals(257L, modern.versionCode); assertEquals(258L, legacy.versionCode)
    }
}
