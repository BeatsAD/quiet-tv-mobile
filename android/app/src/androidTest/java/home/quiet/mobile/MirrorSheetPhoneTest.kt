package home.quiet.mobile

import android.os.Build
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.release.ApkInspector
import home.quiet.mobile.task.AssistantViewModel
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class MirrorSheetPhoneTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun liveSheetStopsOnCloseAndRecordingCanBeReopened() {
        val args = InstrumentationRegistry.getArguments()
        val sourcePort = args.getString("controlledSourcePort")
        val selfPort = args.getString("selfPhoneAvdPort")
        assumeTrue(sourcePort != null || selfPort != null && Build.HARDWARE in setOf("ranchu", "goldfish") &&
            !ui.activity.packageManager.hasSystemFeature("android.software.leanback"))
        val fingerprint = if (sourcePort == null) ApkInspector.sha256(Build.FINGERPRINT.toByteArray())
            else requireNotNull(args.getString("controlledSourceFingerprint")).also { check(it.matches(Regex("[a-f0-9]{64}"))) }
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(5000) { model.state.value.ready }
        ui.runOnUiThread {
            if (sourcePort != null) model.connect("127.0.0.1", sourcePort)
            else model.connect("10.0.2.2", requireNotNull(selfPort))
        }
        try {
            ui.waitUntil(25000) { !model.state.value.busy && model.state.value.device != null }
            val device = requireNotNull(model.state.value.device)
            check(device.fingerprintHash == fingerprint)
            val folder = model.recordingDirectory(device.key, device.user)
            val before = folder.listFiles().orEmpty().toSet()
            ui.onNodeWithText("实时画面").performScrollTo().performClick()
            ui.onNodeWithText("开始查看").assertIsEnabled()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.onNodeWithText("录屏").performScrollTo().performClick()
            ui.onNodeWithText("开始查看").assertDoesNotExist()
            ui.onNodeWithText("开始录屏").performScrollTo().performClick()
            ui.waitUntil(50000) { ui.onAllNodes(hasText("停止并保存", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(8000) { folder.listFiles().orEmpty().any { it.extension == "part" && it !in before } }
            ui.onNodeWithText("停止并保存", substring = true).assertIsDisplayed()
            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            java.io.File(ui.activity.cacheDir, "qa-home-direct-recording.png").outputStream().use {
                screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            screenshot.recycle()
            ui.onNodeWithText("停止并保存", substring = true).performScrollTo().performClick()
            ui.waitUntil(5000) { folder.listFiles().orEmpty().any { it.extension == "mp4" && it !in before } }
            val clip = folder.listFiles().orEmpty().single { it.extension == "mp4" && it !in before }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(clip.absolutePath)
                assertEquals(1, extractor.trackCount)
                assertEquals("video/avc", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME))
                extractor.selectTrack(0)
                assertTrue(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
            } finally { extractor.release() }
            ui.onNodeWithText("结束查看").performScrollTo().performClick()
            ui.onNodeWithText("开始录屏").assertIsEnabled()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.onNodeWithText("录屏").performScrollTo().performClick()
            ui.onAllNodesWithText("导出 MP4").onFirst().assertExists()
        } catch (failure: Throwable) {
            throw AssertionError(runCatching { ui.onRoot().printToString() }.getOrDefault("画面窗口已离开") + "\n" + failure.message, failure)
        } finally {
            ui.runOnUiThread { model.disconnect() }
        }
    }
}
