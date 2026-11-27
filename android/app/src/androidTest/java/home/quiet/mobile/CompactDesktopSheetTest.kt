package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.ai.*
import home.quiet.mobile.task.*
import home.quiet.mobile.desktop.*
import home.quiet.mobile.data.TaskEntry
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Phone UI only. No television transport, shell write or model request. */
class CompactDesktopSheetTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST") private fun flow():MutableStateFlow<AssistantState> {
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity{model=ViewModelProvider(it)[AssistantViewModel::class.java]}
        ui.waitUntil(10000){model.state.value.ready}
        check(model.state.value.device==null && !model.state.value.busy)
        return AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState>}
    }
    private fun connected(before:AssistantState):AssistantState {
        val d=DeviceSnapshot("compact-ui-only","qa","受控电视",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",5555),1,true)
        return before.copy(device=d,connectionStatus=ConnectionStatus.Connected,installRead=true,homeSupported=true,ai=AiState(),
            setup=DesktopSetup(d.key,"home.quiet.tv",272,"ui-revision","vendor/.Home","home.quiet.tv/.HomeActivity","vendor/.Home",false))
    }
    private fun open() {
        ui.onNodeWithText("我的").performClick()
        ui.onNode(hasText("配置 QuietTV") and hasClickAction()).performScrollTo().performClick()
    }
    private fun capture(name:String) {
        ui.mainClock.advanceTimeBy(700);ui.waitForIdle();Thread.sleep(700)
        val image=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        java.io.File(ui.activity.cacheDir,name).outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun defaultSurfaceIsCompactAndBothThemesKeepActionsVisible() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before);ui.runOnUiThread{flow.value=state.copy(preferences=state.preferences.copy(dark=true))};open()
            ui.onNodeWithText("保存并继续").assertIsDisplayed().assertIsEnabled()
            ui.onNodeWithText("稍后配置").assertIsDisplayed()
            ui.onNodeWithText("保留原桌面和应用数据。").assertIsDisplayed()
            ui.onNodeWithText("核对电视维护接口").assertDoesNotExist()
            listOf("AI 协助","更多配置","收起更多配置","其他接管方式","重新核对安装与桌面","查找解决办法（AI）","检查可用设置方式","重新检查").forEach { ui.onNodeWithText(it).assertDoesNotExist() }
            capture("qa-config-compact-dark.png")
            ui.runOnUiThread{flow.value=flow.value.copy(preferences=flow.value.preferences.copy(dark=false))}
            ui.onNodeWithText("保存并继续").assertIsDisplayed();capture("qa-config-compact-light.png")
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun longAiDetailsScrollWithoutMovingTheFooter() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before);val config=AiConfig("https://example.invalid/v1","ui-only")
            val session=AgentSession(deviceKey=state.device!!.key,user=0,config=config.json(),skill=BuiltInSkill.Desktop,question="界面检查",context="受控状态",history="[]",message="研究已暂停")
            ui.runOnUiThread{flow.value=state.copy(homeSupported=false,ai=AiState(config=config,hasKey=true,session=session,answer=List(100){"这是按需查看的研究详情 $it"}.joinToString("\n")))}
            open();val initial=ui.onNodeWithTag("sheet-footer").fetchSemanticsNode().boundsInRoot
            ui.onNodeWithText("研究已暂停").assertDoesNotExist()
            ui.onNodeWithText("查找解决办法（AI）").performScrollTo().performClick()
            ui.onNodeWithTag("sheet-scroll-body").performTouchInput{swipeUp()}
            ui.onNodeWithText("保存并继续").assertIsDisplayed();ui.onNodeWithText("稍后配置").assertIsDisplayed()
            val expanded=ui.onNodeWithTag("sheet-footer").fetchSemanticsNode().boundsInRoot
            assertEquals(initial.top,expanded.top,1f);assertEquals(initial.bottom,expanded.bottom,1f)
            capture("qa-config-long-ai.png")
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun existingHomeConfirmationAndTargetRevocationArePreserved() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=connected(before)};open()
            ui.onNodeWithText("保存并继续").performClick()
            ui.onNodeWithText("设为默认桌面？").assertExists()
            ui.onNodeWithText("暂不更改").performClick()
            ui.onNodeWithText("保存并继续").assertIsDisplayed()
            ui.onNodeWithText("保存并继续").performClick()
            ui.runOnUiThread{flow.value=flow.value.copy(device=flow.value.device!!.copy(user=10))}
            ui.onNodeWithText("设置桌面").assertDoesNotExist()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun unsupportedHomeOffersOnlyAvailableSolutionAndKeepsItsConfirmation() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before)
            val plans=DesktopPlanner.plans(state.device!!,"vendor/.Home","vendor/.Home",state.setup!!.desiredHome,null,null,emptySet(),false,"settings/.Home",null)
            ui.runOnUiThread{flow.value=state.copy(homeSupported=false,desktopPlans=plans)};open()
            ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            ui.onNodeWithText("在电视上选择桌面").performScrollTo().performClick()
            ui.onNodeWithText("打开电视桌面设置？").assertExists()
            ui.onNodeWithText("取消").performClick()
            ui.onNodeWithText("查找解决办法（AI）").performScrollTo().performClick()
            ui.onNodeWithText("AI 为可选能力，可在“我的”中配置模型。当前安装与管理流程无需 AI。").performScrollTo().assertIsDisplayed()
            capture("qa-config-problem.png")
            ui.onNodeWithContentDescription("设为默认桌面").performScrollTo().performClick()
            ui.onNodeWithText("保存并继续").assertIsEnabled()
            ui.onNodeWithText("在电视上选择桌面").assertDoesNotExist()
            ui.onNodeWithText("查找解决办法（AI）").assertDoesNotExist()
            assertFalse(flow.value.ai.busy)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun unknownWriteAllowsCheckingBeforeAnyAlternativeOrAi() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before);ui.runOnUiThread{flow.value=state};open()
            val task=TaskEntry().apply{deviceKey=state.device!!.key;androidUser=0;kind="CONFIGURE_HOME";writeOperation=true;sent=true;this.state="UNKNOWN"}
            ui.runOnUiThread{flow.value=state.copy(pendingDesktopTasks=listOf(task),error="连接中断，结果待核对")}
            ui.onNodeWithText("重新检查").assertIsDisplayed()
            ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            ui.onNodeWithText("查找解决办法（AI）").assertDoesNotExist()
            ui.onNodeWithText("检查可用设置方式").assertDoesNotExist()
            capture("qa-config-pending.png")
            ui.runOnUiThread{flow.value=state}
            ui.onNodeWithText("重新检查").assertDoesNotExist()
            ui.onNodeWithText("保存并继续").assertIsEnabled()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun failureHelpDisappearsAfterResolutionAndResearchKeepsItsProgress() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before);ui.runOnUiThread{flow.value=state.copy(error="默认桌面设置失败")};open()
            ui.onNodeWithText("重新检查").assertIsDisplayed()
            ui.onNodeWithText("查找解决办法（AI）").performScrollTo().assertIsDisplayed()
            ui.runOnUiThread{flow.value=state}
            ui.onNodeWithText("查找解决办法（AI）").assertDoesNotExist()
            ui.onNodeWithText("重新检查").assertDoesNotExist()
            val config=AiConfig("https://example.invalid/v1","ui-only")
            val session=AgentSession(deviceKey=state.device!!.key,user=0,config=config.json(),skill=BuiltInSkill.Desktop,question="界面检查",context="受控状态",history="[]",message="正在研究")
            ui.runOnUiThread{flow.value=state.copy(ai=AiState(config=config,hasKey=true,session=session,busy=true))}
            ui.onNodeWithText("查看解决进度（AI）").performScrollTo().performClick()
            ui.onNodeWithText("暂停 AI 研究").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("查看解决进度（AI）").performScrollTo().performClick()
            assertTrue(flow.value.ai.busy)
            ui.runOnUiThread{flow.value=flow.value.copy(ai=flow.value.ai.copy(session=session.copy(appPackage="vendor.app")))}
            ui.onNodeWithText("查看解决进度（AI）").assertDoesNotExist()
            ui.runOnUiThread{flow.value=flow.value.copy(ai=flow.value.ai.copy(session=session.copy(user=10)))}
            ui.onNodeWithText("查看解决进度（AI）").assertDoesNotExist()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun verifiedManualSelectionContinuesWithoutUnsupportedControls() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before)
            ui.runOnUiThread{flow.value=state.copy(homeSupported=false,setup=state.setup!!.copy(observedHome="home.quiet.tv/.HomeActivity",desiredHome="home.quiet.tv/home.quiet.tv.HomeActivity"))};open()
            ui.onNodeWithText("保存并继续").assertIsEnabled()
            ui.onNodeWithText("检查可用设置方式").assertDoesNotExist()
            ui.onNodeWithText("查找解决办法（AI）").assertDoesNotExist()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun unresolvedTargetAndUnknownHomeOfferRecheckingWithAccurateReasons() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before)
            ui.runOnUiThread{flow.value=state.copy(homeSupported=false,setup=state.setup!!.copy(desiredHome=null))};open()
            ui.onNodeWithText("未能确定 QuietTV 的可用桌面入口，请重新检查。").assertIsDisplayed()
            ui.onNodeWithText("重新检查").assertIsDisplayed();ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            ui.onNodeWithText("未检测到直接设置默认桌面的接口，请检查其他设置方式。").assertDoesNotExist()
            ui.runOnUiThread{flow.value=state.copy(setup=state.setup!!.copy(observedHome=null))}
            ui.onNodeWithText("尚未读到当前默认桌面，请重新检查。").assertIsDisplayed()
            ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            ui.runOnUiThread{flow.value=state.copy(homeSupported=false)}
            ui.onNodeWithText("未检测到直接设置默认桌面的接口，请检查其他设置方式。").assertIsDisplayed()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun takeoverRecordLinksToExistingRecoveryWithoutWriting() {
        val flow=flow();val before=flow.value
        try {
            val state=connected(before)
            val plan=DesktopPlanner.plans(state.device!!,"vendor/.Home","vendor/.Home",state.setup!!.desiredHome,null,null,emptySet(),false,null,null).first()
            ui.runOnUiThread{flow.value=state.copy(desktopJournal=DesktopJournal(plan,1,status="PARTIAL"))};open()
            ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            ui.onNodeWithText("查找解决办法（AI）").assertDoesNotExist()
            ui.onNodeWithText("查看恢复方案").performScrollTo().performClick()
            ui.onNodeWithText("恢复目标").assertExists()
            assertEquals("PARTIAL",flow.value.desktopJournal?.status)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
}
