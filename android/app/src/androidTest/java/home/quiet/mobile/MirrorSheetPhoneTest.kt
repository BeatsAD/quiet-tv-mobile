package home.quiet.mobile

import android.os.Build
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
        val port = InstrumentationRegistry.getArguments().getString("selfPhoneAvdPort")
        assumeTrue(port != null && Build.HARDWARE in setOf("ranchu", "goldfish") &&
            !ui.activity.packageManager.hasSystemFeature("android.software.leanback"))
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(5000) { model.state.value.ready }
        ui.runOnUiThread { model.connect("10.0.2.2", requireNotNull(port)) }
        try {
            ui.waitUntil(25000) { !model.state.value.busy && model.state.value.device != null }
            val device = requireNotNull(model.state.value.device)
            check(device.fingerprintHash == ApkInspector.sha256(Build.FINGERPRINT.toByteArray()) && device.model == Build.MODEL)
            val folder = model.recordingDirectory(device.key, device.user)
            val before = folder.listFiles().orEmpty().toSet()
            ui.onNodeWithText("实时画面").performScrollTo().performClick()
            ui.onNodeWithText("开始查看").performClick()
            ui.waitUntil(50000) { ui.onAllNodes(hasText("开始录屏") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("开始录屏").performScrollTo().performClick()
            ui.waitUntil(8000) { folder.listFiles().orEmpty().any { it.extension == "part" && it !in before } }
            ui.onNodeWithText("结束查看").performScrollTo().performClick()
            ui.waitUntil(5000) { folder.listFiles().orEmpty().any { it.extension == "mp4" && it !in before } }
            ui.onNodeWithText("开始查看").assertExists()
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
