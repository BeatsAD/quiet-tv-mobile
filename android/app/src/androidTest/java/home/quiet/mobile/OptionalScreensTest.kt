package home.quiet.mobile

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.ai.AiConfig
import home.quiet.mobile.ai.AiState
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.ui.AiScreens
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.remote.RemoteNodeService
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class OptionalScreensTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun save(name:String){val image=ui.onRoot().captureToImage().asAndroidBitmap();val dir=requireNotNull(ui.activity.getExternalFilesDir("parity"));File(dir,name+".png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}
    private fun back(){ui.onNodeWithText("返回").performClick()}
    @Test fun changingModelAddressDoesNotShowThePreviousServicesKeyAsSaved() {
        ui.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[AssistantViewModel::class.java]
            val state = AssistantState(ai = AiState(config = AiConfig("https://saved.example.test/v1", "qa-model"), hasKey = true))
            activity.setContent { AssistantTheme(true) { Column(Modifier.verticalScroll(rememberScrollState())) { AiScreens("ai-settings", state, model, {}, {}, {}) } } }
        }
        ui.onNodeWithText("已保存").assertExists()
        ui.onNodeWithContentDescription("服务地址").performTextReplacement("https://another.example.test/v1")
        ui.onNodeWithText("未设置").assertExists()
        ui.onAllNodesWithText("已保存").assertCountEquals(0)
        ui.onNodeWithContentDescription("API Key（模型密钥）").performScrollTo().performTextReplacement("local-test-value")
        ui.onNodeWithText("待保存").assertExists()
    }
    @Test fun installAssistanceRequiresOptInAndPreviewsItsScopeWithoutStartingAConnection() {
        ui.onNode(hasText("工具") and hasClickAction()).performClick()
        ui.onNodeWithText("AI 助手").performScrollTo().performClick()
        ui.onNodeWithText("你的问题").performScrollTo()
        ui.onNodeWithContentDescription("你的问题").performTextReplacement("帮我安装 QuietTV")
        ui.onNodeWithContentDescription("协助安装配置").performScrollTo().assertIsOff().performClick().assertIsOn()
        ui.onNodeWithText("生成并准备方案").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("协助安装配置").performScrollTo().performClick().assertIsOff()
        ui.onNodeWithText("生成建议").performScrollTo().assertIsDisplayed()
        save("ai-install-opt-in")
        ui.activityRule.scenario.onActivity { activity ->
            val model=ViewModelProvider(activity)[AssistantViewModel::class.java]
            assertNull(model.state.value.device)
            assertFalse(model.state.value.ai.busy)
        }
    }
    @Test fun optionalRoutesKeepNativePrototypeControlsAndNeverStartNetworksOnNavigation(){
        ui.onNode(hasText("工具") and hasClickAction()).performClick()
        ui.onNodeWithText("Tailscale 组网").performScrollTo().performClick()
        ui.onNodeWithText("两端内置，无需另装").assertExists();save("remote-intro")
        ui.onNodeWithText("扫码绑定电视").performScrollTo().performClick();ui.onNodeWithText("将电视二维码放入框内").assertExists();save("remote-bind");back()
        ui.onAllNodesWithText("开启远程访问").onFirst().performScrollTo().performClick()
        ui.onNodeWithText("登录对象").assertExists();ui.onNodeWithText("开启内置远程连接").performScrollTo().assertExists();save("remote-login")
        assertEquals("OFF",RemoteNodeService.states.value.state)
        back();back()
        ui.onNodeWithText("AI 助手").performScrollTo().performClick();ui.onNodeWithText("一起把电视设置好").assertExists();save("ai-intro")
        ui.onNodeWithText("模型设置").performScrollTo().performClick()
        ui.onNodeWithContentDescription("服务地址").assertExists();ui.onNodeWithContentDescription("API Key（模型密钥）").performScrollTo().assertExists();save("ai-settings")
        back();ui.onNodeWithText("收为应用内小浮窗").performScrollTo().performClick();ui.onNodeWithContentDescription("展开 AI 小浮窗").assertExists();save("ai-floating")
        ui.onNodeWithContentDescription("展开 AI 小浮窗").performClick();ui.onNodeWithText("一起把电视设置好").assertExists();assertEquals("OFF",RemoteNodeService.states.value.state)
    }
}
