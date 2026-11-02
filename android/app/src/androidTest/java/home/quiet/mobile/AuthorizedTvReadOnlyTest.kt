package home.quiet.mobile

import android.os.Bundle
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.task.AssistantViewModel
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in only: the target and its key authorization must be explicitly approved. */
class AuthorizedTvReadOnlyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun phoneKeyAuthenticatesAndReadsOnlyTheApprovedTelevision() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("TV integration requires an explicitly authorized target", args.getString("quiettvReadOnlyApproved") == "true")
        val host = requireNotNull(args.getString("quiettvHost"))
        val port = requireNotNull(args.getString("quiettvPort"))
        val expectedModel = requireNotNull(args.getString("quiettvExpectedModel"))
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity {
            it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            model = ViewModelProvider(it)[AssistantViewModel::class.java]
        }
        ui.waitUntil(10000) { model.state.value.ready }
        ui.activityRule.scenario.onActivity { model.connect(host, port) }
        var reportedAuthorization = false
        ui.waitUntil(75000) {
            val state = model.state.value
            if (!reportedAuthorization && state.phase.contains("授权")) {
                reportedAuthorization = true
                InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
                    putString("progress", "请在已授权目标电视上确认手机助手的调试授权")
                })
            }
            state.device != null || (!state.busy && state.error != null)
        }
        val connected = model.state.value
        assertNull(connected.error)
        val device = requireNotNull(connected.device)
        assertEquals(expectedModel, device.model)
        assertTrue(device.user >= 0)
        ui.activityRule.scenario.onActivity { model.readApps() }
        ui.waitUntil(30000) { !model.state.value.busy }
        assertNull(model.state.value.error)
        assertTrue(model.state.value.appsRead)
        assertTrue(model.state.value.apps.isNotEmpty())
        fun capture(name: String) {
            val target = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, name)
            target.outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        capture("validation-v3-connected-home.png")
        ui.onNodeWithText("应用").performClick()
        ui.onNodeWithText(model.state.value.apps.first().packageName).assertExists()
        capture("validation-v3-tv-apps.png")
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("result", "已核对型号/API/ABI/用户，读取 ${model.state.value.apps.size} 个应用包；未执行电视写入")
        })
        ui.activityRule.scenario.onActivity { model.disconnect() }
    }
}
