package home.quiet.mobile

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.TvBridgeState
import home.quiet.mobile.ui.*
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

class PowerControlsUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun render(input: Boolean, clipboard: Boolean = true) {
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        val device = DeviceSnapshot("fixture", "UI", "测试电视", 31, "12", "arm64-v8a", 0,
            Endpoint.parse("127.0.0.1", "5555"), 1, true)
        val power = JSONObject().put("timerAvailable", true).put("clipboardAvailable", clipboard)
            .put("dailySleepMinute", 1320)
        val frame = TvBridgeFrame("", "gen", "rev", 0, JSONObject().put("power", power), JSONObject(), JSONObject())
        val fixture = AssistantState(device = device, tvBridge = TvBridgeState(frame = frame))
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                val confirm = remember { ConfirmationController() }
                AssistantTheme(false) {
                    CompositionLocalProvider(LocalConfirmation provides confirm) {
                        if (input) TextEntrySheet(fixture, model) {} else PowerMenu(fixture, model, {}, {})
                        ConfirmationHost(confirm, fixture)
                    }
                }
            }
        }
    }

    @Test fun shutdownNeedsConfirmationAndDailyTimeUsesTheTelevisionClock() {
        render(false)
        ui.onNodeWithText("关机").performScrollTo().performClick()
        ui.onNodeWithText("关机后无法远程开机。").assertExists()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("睡眠定时").performScrollTo().performClick()
        ui.onNodeWithText("22:00").assertExists()
        ui.onNodeWithText("取消每日定时").assertIsEnabled()
    }

    @Test fun textEntryShowsWhereToTypeAndChangesTheGuidanceForClipboard() {
        render(true)
        val focus = "先在电视上选中输入框，看到光标后再发送。"
        ui.onNodeWithText(focus).assertIsDisplayed()
        ui.onNodeWithText("发送文字").assertIsNotEnabled()
        val input = ui.onNodeWithContentDescription("文字")
        input.performTextInput("test123")
        ui.onNodeWithText(focus).assertIsDisplayed()
        ui.onNodeWithText("发送文字").assertIsEnabled()
        input.performTextReplacement("客厅")
        ui.onNodeWithText(focus).assertDoesNotExist()
        ui.onNodeWithText("发送后，在电视输入框里选择「粘贴」。").assertIsDisplayed()
        ui.onNodeWithText("发送到电视剪贴板").assertIsEnabled()
    }

    @Test fun olderTelevisionRetainsChineseDraftAndExplainsClipboardRequirement() {
        render(true, clipboard = false)
        ui.onNodeWithContentDescription("文字").performTextInput("客厅")
        ui.onNodeWithText("发送到电视剪贴板").assertIsNotEnabled()
        ui.onNodeWithText("这类文字需要电视端 QuietTV 支持剪贴板。").assertExists()
        ui.onNodeWithContentDescription("文字").assertTextContains("客厅")
    }
}
