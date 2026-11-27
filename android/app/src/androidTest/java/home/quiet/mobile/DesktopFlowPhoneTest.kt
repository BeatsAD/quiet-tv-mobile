package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.ai.AiState
import home.quiet.mobile.desktop.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** UI fixtures only. No real transport and no commands issued. */
class DesktopFlowPhoneTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST") private fun flow():MutableStateFlow<AssistantState> {
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity{model=ViewModelProvider(it)[AssistantViewModel::class.java]}
        ui.waitUntil(10000){model.state.value.ready}
        check(model.state.value.device==null && !model.state.value.busy)
        return AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState>}
    }
    private fun connected(before:AssistantState):AssistantState {
        val d=DeviceSnapshot("desktop-ui-only","qa","受控电视",28,"9","arm64-v8a",0,Endpoint("127.0.0.1",5555),1,true)
        val original=HomePackage("vendor.home",7,listOf("a".repeat(64)),true,0,listOf("vendor.home/.Home"),true,emptyList())
        val quiet=HomePackage("home.quiet.tv",8,listOf("b".repeat(64)),true,0,listOf("home.quiet.tv/.HomeActivity"),true,emptyList())
        val plans=DesktopPlanner.plans(d,original.homes.single(),original.homes.single(),quiet.homes.single(),original,quiet,setOf("enable","default-state","disable-user"),true,null,null)
        return before.copy(device=d,installRead=true,homeSupported=true,ai=AiState(),desktopPlans=plans,
            apps=listOf(ListedApp("unknown.vendor.app",true,"未知预装",0,versionCode=1)),appsRead=true,
            setup=DesktopSetup(d.key,"home.quiet.tv",8,"ui-revision",original.homes.single(),quiet.homes.single(),original.homes.single(),false))
    }
    private fun capture(name:String) {
        ui.waitForIdle();Thread.sleep(300)
        val screenshot=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        java.io.File(ui.activity.cacheDir,name).outputStream().use{screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};screenshot.recycle()
    }
    @Test fun unavailableFirmwareRouteCannotExposeAnApplyAction() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=connected(before).copy(homeSupported=false)}
            ui.onNodeWithText("我的").performClick()
            ui.onNode(hasText("配置 QuietTV") and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithText("暂时没有适用的其他设置方式。").assertIsDisplayed()
            ui.onNodeWithText("其他接管方式").assertDoesNotExist()
            ui.onNodeWithText("查看未开放方式").assertDoesNotExist()
            ui.onNodeWithText("保留安装并停用原桌面").assertDoesNotExist()
            ui.onNodeWithText("停用原桌面并设置").assertDoesNotExist()
            ui.onNodeWithText("保存并继续").assertIsDisplayed()
            capture("qa-desktop-plan.png")
            assertFalse(flow.value.ai.hasKey);assertFalse(flow.value.busy)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun recommendationsRemainAvailableWithoutAiAndUnknownPreinstallsStayProtected() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=connected(before)}
            ui.onNode(hasText("应用") and hasClickAction()).performClick()
            ui.onNodeWithText("停用建议").performScrollTo().performClick()
            ui.onNodeWithText("未知预装").assertExists();ui.onNodeWithText("待调查").assertExists()
            ui.onNodeWithText("选择需要保留的功能").performScrollTo().performClick()
            ui.onNodeWithContentDescription("保留语音").assertExists()
            capture("qa-app-recommendations.png")
            assertFalse(flow.value.ai.hasKey)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun fourPassObservationsStillShowColdBootPending() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before);ui.runOnUiThread{flow.value=state.copy(setup=state.setup!!.copy(configured=true,observedHome=state.setup.desiredHome,checks=List(4){UsageCheck("PASS",1)}))}
            ui.onNodeWithText("我的").performClick()
            ui.onNode(hasText("配置 QuietTV") and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithText("继续验证").performClick()
            ui.onNodeWithText("冷启动待验证").assertExists()
            ui.onNodeWithText("重启与冷启动").performScrollTo().performClick()
            ui.onNodeWithText("断电冷启动").assertExists()
            assertFalse(flow.value.setup!!.complete)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
}
