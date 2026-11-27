package home.quiet.mobile

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.task.*
import home.quiet.mobile.release.*
import home.quiet.mobile.data.TaskEntry
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Controlled phone UI and local trust only. Never creates a television connection. */
class QuietInstallationPhoneTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST") private fun flow():MutableStateFlow<AssistantState> {
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity{model=ViewModelProvider(it)[AssistantViewModel::class.java]}
        ui.waitUntil(10000){model.state.value.ready}
        check(model.state.value.device==null && !model.state.value.busy)
        return AssistantViewModel::class.java.getDeclaredField("mutable").let { it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState> }
    }
    private val device=DeviceSnapshot("installation-ui","qa","受控电视",31,"12","armeabi-v7a",0,Endpoint("127.0.0.1",5555),1,true,"f".repeat(64))
    private val receipt=InstallationReceipt(device.key,0,device.fingerprintHash,"home.quiet.tv",296,"1.3.6",listOf("a".repeat(64)),"b".repeat(64),0,"home.quiet.tv/.HomeActivity",42,1)
    private fun installed(before:AssistantState)=before.copy(device=device,connectionStatus=ConnectionStatus.Connected,installRead=true,
        installation=receipt,setup=DesktopSetup(device.key,receipt.packageName,296,"ui-only",null,receipt.component,null,false))
    private fun open()=ui.onNode(hasText("查看安装结果") and hasClickAction()).performScrollTo().performClick()
    private fun capture(name:String) {
        ui.mainClock.advanceTimeBy(700);ui.waitForIdle();Thread.sleep(400)
        val image=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir=requireNotNull(ui.activity.getExternalFilesDir("installation-qa"))
        java.io.File(dir,name).outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun installationCompletesWithoutDefaultHomeInBothThemes() {
        val flow=flow();val before=flow.value
        try {
            for(dark in listOf(true,false)) {
                ui.runOnUiThread{flow.value=installed(before).copy(preferences=before.preferences.copy(dark=dark))};open()
                ui.onNodeWithText("打开 QuietTV").assertIsDisplayed().assertIsEnabled()
                ui.onNodeWithText("完成").assertIsDisplayed()
                ui.onNode(hasText("继续配置") and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
                ui.onNodeWithText("设置已完成").assertDoesNotExist()
                ui.onNodeWithText("优化成果").assertDoesNotExist()
                capture(if(dark)"result-dark.png" else "result-light.png")
                ui.onNodeWithText("完成").performScrollTo().performClick()
            }
            assertFalse(flow.value.setup!!.complete);assertEquals(before.records,flow.value.records)
        } finally { ui.runOnUiThread{flow.value=before} }
    }
    @Test fun installationResultSurvivesActivityRecreationAndDefaultHomeRemainsOptional() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before)};open()
            ui.activityRule.scenario.recreate();ui.waitForIdle()
            ui.onNodeWithText("打开 QuietTV").assertExists()
            ui.onNode(hasText("继续配置") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
            ui.onNodeWithText("保存并继续").assertExists()
            assertFalse(flow.value.setup!!.configured)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun homeShowsReadPowerAndRoutesToTheNextInstalledStep() {
        val flow = flow()
        val before = flow.value
        val state = installed(before)
        try {
            ui.runOnUiThread { flow.value = state.copy(screenPower = ScreenPower.Awake) }
            ui.onNodeWithText("亮屏").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("继续配置").performScrollTo().assertIsEnabled().performClick()
            ui.onNodeWithText("配置 QuietTV").assertIsDisplayed()
            ui.onNodeWithText("稍后配置").performClick()
            val setup = requireNotNull(state.setup)
            ui.runOnUiThread {
                flow.value = state.copy(screenPower = ScreenPower.Asleep,
                    setup = setup.copy(configured = true, observedHome = setup.desiredHome))
            }
            ui.onNodeWithText("待机").performScrollTo().assertIsDisplayed()
            capture("home-installed-next.png")
            ui.onNodeWithText("继续验证").performScrollTo().assertIsEnabled().performClick()
            ui.onNodeWithText("验证使用效果").assertIsDisplayed()
            assertEquals(before.records, flow.value.records)
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun sameVersionReinstallNeedsQuietPurposeAndShowsDifferentConfirmation() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before).copy(installation=null,setup=null)}
            ui.onNode(hasText("开始安装") and hasClickAction()).performScrollTo().performClick()
            val apk=ApkArtifact("ui","/unused-ui-only.apk","QuietTV.apk","home.quiet.tv","QuietTV","1.3.6",296,21,28,
                emptyList(),receipt.signers,1024,receipt.sha256,31,listOf(receipt.component!!),false)
            val pkg=PackageState(apk.packageName,true,false,296,"1.3.6",0,false,listOf("/data/app/tv.apk"))
            val general=InstallPlan(apk,device.key,0,pkg,receipt.signers,null,false,100000000,emptyList(),System.currentTimeMillis(),InstallPurpose.GENERAL)
            ui.runOnUiThread{flow.value=flow.value.copy(artifact=apk,installPlan=general)}
            ui.onNodeWithText("确认安装").assertIsNotEnabled()
            ui.onNodeWithText("同版重新安装  保留现有数据").assertExists()
            ui.runOnUiThread{flow.value=flow.value.copy(installPlan=general.copy(purpose=InstallPurpose.QUIET_TV))}
            ui.onNodeWithText("确认安装").assertIsEnabled()
            ui.runOnUiThread{flow.value=flow.value.copy(installPlan=general.copy(purpose=InstallPurpose.QUIET_TV,existing=pkg.copy(versionCode=274)))}
            ui.onNodeWithText("覆盖升级  保留现有数据").assertExists()
            assertEquals(before.records,flow.value.records)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun failedSourceKeepsConnectedLocalFallbackAndNeverShowsOptimizationResult() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before).copy(installation=null,setup=null)}
            ui.onNode(hasText("开始安装") and hasClickAction()).performScrollTo().performClick()
            ui.runOnUiThread{flow.value=flow.value.copy(error="安装包来源超时，可重试或选择本地 APK。电视连接保留。")}
            ui.onNodeWithText("选择本地 APK").performScrollTo().assertIsEnabled()
            ui.onNodeWithText("获取官方适配包").performScrollTo().assertIsEnabled()
            ui.onNodeWithText("确认安装").assertDoesNotExist()
            ui.onNodeWithText("优化成果").assertDoesNotExist()
            ui.onNodeWithText("选择本地 APK").performScrollTo().performClick()
            val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            val pkg=ui.activity.packageName
            ui.waitUntil(10000){instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui")==true}
            instrumentation.uiAutomation.waitForIdle(500,5000)
            // DocumentsUI may first close its drawer, keyboard or directory before cancelling.
            repeat(3) {
                if(instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("documentsui")==true) {
                    val down=android.os.SystemClock.uptimeMillis()
                    for(action in listOf(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP)) {
                        val event=android.view.KeyEvent(down,android.os.SystemClock.uptimeMillis(),action,android.view.KeyEvent.KEYCODE_BACK,0,0,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,android.view.InputDevice.SOURCE_KEYBOARD)
                        assertTrue(instrumentation.uiAutomation.injectInputEvent(event,true))
                    }
                    instrumentation.uiAutomation.waitForIdle(500,5000)
                }
            }
            ui.waitUntil(10000){instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()==pkg}
            ui.onNodeWithText("选择本地 APK").performScrollTo().assertIsEnabled()
            assertNull(flow.value.artifact);assertNull(flow.value.installPlan)
            assertNotNull(flow.value.device);assertEquals(before.records,flow.value.records)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun disabledPackageCannotBeOpenedAndInstallationSurvivesLaunchFailure() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before).copy(installation=receipt.copy(enabled=3))};open()
            ui.onNodeWithText("打开 QuietTV").assertIsNotEnabled()
            ui.runOnUiThread{flow.value=flow.value.copy(installation=receipt.copy(launch=LaunchStatus.UNCONFIRMED))}
            ui.onNodeWithText("安装已完成，打开结果尚未确认").assertExists()
            assertEquals(296L,flow.value.installation!!.versionCode)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun failedUpdateKeepsLocalApkFallbackAndExistingInstallation() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before)};open()
            ui.onNodeWithText("检查 QuietTV 更新").performScrollTo().performClick()
            ui.runOnUiThread{flow.value=flow.value.copy(busy=true,activeTask="DOWNLOAD_QUIETTV",artifact=null,installPlan=null,error=null)}
            ui.waitForIdle()
            ui.runOnUiThread{flow.value=flow.value.copy(busy=false,activeTask=null,error="安装包来源超时，可重试或选择本地 APK。电视连接保留。")}
            ui.onNodeWithText("选择本地 APK").performScrollTo().assertIsEnabled()
            ui.onNodeWithText("获取官方适配包").performScrollTo().assertIsEnabled()
            assertEquals(receipt,flow.value.installation);assertEquals(before.records,flow.value.records)
            ui.onNodeWithText("取消").performScrollTo().performClick();open()
            ui.onNodeWithText("打开 QuietTV").assertIsEnabled()
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun pendingWritesDisableOpeningAndSettingsRemainExplicit() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before)};open()
            val pending=TaskEntry().apply { deviceKey=device.key;androidUser=0;kind="INSTALL_APK";state="UNKNOWN";sent=true;writeOperation=true }
            ui.runOnUiThread{flow.value=flow.value.copy(pendingDesktopTasks=listOf(pending))}
            ui.onNodeWithText("打开 QuietTV").assertIsNotEnabled()
            ui.onNodeWithText("设置默认桌面").performScrollTo().assertIsNotEnabled()
            assertFalse(flow.value.setup!!.configured)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun receiptAndPickerRoundTripKeepIdentityAndSource() {
        val parsed=InstallationReceipt.parse(receipt.copy(launch=LaunchStatus.UNCONFIRMED,launchTaskId=99).json())
        assertEquals(receipt.copy(launch=LaunchStatus.UNCONFIRMED,launchTaskId=99),parsed)
        assertTrue(parsed.belongsTo(device));assertFalse(parsed.belongsTo(device.copy(user=10)))
        val selection=ApkSelection(device.key,0,7,InstallPurpose.QUIET_TV)
        assertEquals(selection,ApkSelection.parse(selection.json()))
    }
    @Test fun bundledCatalogIsVerifiedWithoutNetworkAndRollbackFailsClosed() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val fixture=java.io.File(context.cacheDir,"install-trust-${java.util.UUID.randomUUID()}").apply{mkdirs()}
        val isolated=object:android.content.ContextWrapper(context){override fun getFilesDir()=fixture}
        val repo=ReleaseRepository(isolated)
        val catalog=repo.trustedCatalog(15)
        assertEquals(15L,catalog.revision)
        java.io.File(fixture,"quiettv-install-catalog.json").writeText("invalid envelope")
        assertEquals(15L,repo.trustedCatalog(15).revision)
        assertTrue(runCatching{repo.trustedCatalog(16)}.isFailure)
    }
}
