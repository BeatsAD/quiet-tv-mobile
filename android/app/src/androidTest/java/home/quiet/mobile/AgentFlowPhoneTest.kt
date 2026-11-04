package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.ai.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Interface snapshots only; never creates an ADB transport or a model request. */
class AgentFlowPhoneTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST")
    private fun state():MutableStateFlow<AssistantState> {
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity{model=ViewModelProvider(it)[AssistantViewModel::class.java]}
        ui.waitUntil(10000){model.state.value.ready}
        check(model.state.value.device==null && !model.state.value.busy){"UI fixture requires an offline phone assistant"}
        return AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState>}
    }
    private fun connected(s:AssistantState,ai:AiState):AssistantState {
        val d=DeviceSnapshot("agent-ui-only","qa","受控电视",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",5555),1,true)
        return s.copy(device=d,installRead=true,homeSupported=true,ai=ai,setup=DesktopSetup(d.key,"home.quiet.tv",272,"ui-revision","vendor/.Home","home.quiet.tv/.HomeActivity","vendor/.Home",false))
    }
    @Test fun ordinaryConfigurationRemainsAvailableWithoutModelSetup() {
        val flow=state();val original=flow.value
        try {
            ui.runOnUiThread{flow.value=connected(original,AiState())}
            ui.onNode(hasText("继续配置") and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithText("保存并继续").assertExists()
            ui.onNodeWithText("AI 为可选能力，可在工具页配置模型。当前安装与管理流程无需 AI。").assertDoesNotExist()
            ui.onNodeWithText("更多配置").performScrollTo().performClick()
            ui.onNodeWithText("AI 协助").performScrollTo().performClick()
            ui.onNodeWithText("AI 为可选能力，可在工具页配置模型。当前安装与管理流程无需 AI。").performScrollTo().assertIsDisplayed()
            assertNull(flow.value.ai.session);assertFalse(flow.value.ai.busy)
        } finally {ui.runOnUiThread{flow.value=original}}
    }
    @Test fun skillNeedsNoQuestionAndItsPreviewIsRevokedAfterTargetChanges() {
        val flow=state();val original=flow.value
        try {
            ui.runOnUiThread{flow.value=connected(original,AiState(config=AiConfig("https://example.invalid/v1","ui-only"),hasKey=true))}
            ui.onNode(hasText("继续配置") and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithText("更多配置").performScrollTo().performClick()
            ui.onNodeWithText("AI 协助").performScrollTo().performClick()
            ui.onNodeWithText("AI 桌面接管").performScrollTo().performClick()
            ui.onNodeWithText("开始本次研究").assertIsEnabled()
            ui.waitForIdle()
            Thread.sleep(500) // Allow the system window transition to settle before visual evidence.
            val screenshot=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            java.io.File(ui.activity.filesDir,"qa-agent-preview.png").outputStream().use{ screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            screenshot.recycle()
            assertNull(flow.value.ai.session)
            ui.runOnUiThread{flow.value=flow.value.copy(device=flow.value.device!!.copy(user=10))}
            ui.onNodeWithText("开始本次研究").assertDoesNotExist()
            assertFalse(flow.value.ai.busy)
        } finally {ui.runOnUiThread{flow.value=original}}
    }
}
