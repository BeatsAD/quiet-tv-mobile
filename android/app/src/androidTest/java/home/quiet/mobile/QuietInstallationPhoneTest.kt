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
    private fun openUpdateProgress() = ui.onNodeWithText("查看更新进度").performScrollTo().performClick()
    private fun openConfiguration() {
        ui.onNodeWithText("我的").performClick()
        ui.onNode(hasText("配置 QuietTV") and hasClickAction()).performScrollTo().performClick()
    }
    private fun capture(name:String) {
        ui.mainClock.advanceTimeBy(700);ui.waitForIdle();Thread.sleep(400)
        val image=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir=requireNotNull(ui.activity.getExternalFilesDir("installation-qa"))
        java.io.File(dir,name).outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    @Test fun installationResultIsInlineInBothThemes() {
        val flow = flow()
        val before = flow.value
        try {
            for (dark in listOf(true, false)) {
                ui.runOnUiThread { flow.value = installed(before).copy(
                    preferences = before.preferences.copy(dark = dark), screenPower = ScreenPower.Awake) }
                ui.onNodeWithText("QuietTV 已安装").assertIsDisplayed()
                ui.onNodeWithText("版本 1.3.6").assertIsDisplayed()
                ui.onNodeWithText("更新 QuietTV").assertIsDisplayed().assertIsEnabled()
                ui.onNodeWithText("亮屏").assertIsDisplayed()
                ui.onNodeWithText("查看安装结果").assertDoesNotExist()
                ui.onNodeWithText("继续配置").assertDoesNotExist()
                ui.onNodeWithText("打开 QuietTV").assertDoesNotExist()
                ui.onNodeWithText("优化成果").assertDoesNotExist()
                capture(if (dark) "result-dark.png" else "result-light.png")
            }
            assertFalse(flow.value.setup!!.complete)
            assertEquals(before.records, flow.value.records)
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun installationResultSurvivesActivityRecreationAndDefaultHomeRemainsOptional() {
        val flow = flow()
        val before = flow.value
        try {
            ui.runOnUiThread { flow.value = installed(before) }
            ui.activityRule.scenario.recreate()
            ui.onNodeWithText("QuietTV 已安装").assertIsDisplayed()
            ui.onNodeWithText("我的").performClick()
            ui.onNodeWithText("默认桌面与守护").performScrollTo().assertIsDisplayed()
            capture("my-configuration.png")
            ui.onNode(hasText("配置 QuietTV") and hasClickAction()).performClick()
            ui.onNodeWithText("保存并继续").assertIsDisplayed()
            ui.onNodeWithText("稍后配置").performClick()
            ui.onNodeWithText("电视管理").assertExists()
            assertFalse(flow.value.setup!!.configured)
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun configuredUserCanResumeVerificationFromConfiguration() {
        val flow = flow()
        val before = flow.value
        try {
            val state = installed(before)
            val setup = requireNotNull(state.setup)
            ui.runOnUiThread { flow.value = state.copy(screenPower = ScreenPower.Asleep,
                setup = setup.copy(configured = true, observedHome = setup.desiredHome)) }
            ui.onNodeWithText("待机").assertIsDisplayed()
            ui.onNodeWithText("继续验证").assertDoesNotExist()
            openConfiguration()
            ui.onNodeWithText("继续验证").performClick()
            ui.onNodeWithText("验证使用效果").assertIsDisplayed()
            assertEquals(before.records, flow.value.records)
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun sameVersionReinstallNeedsQuietPurposeAndShowsDifferentConfirmation() {
        val flow=flow();val before=flow.value
        try {
            ui.runOnUiThread{flow.value=installed(before).copy(installation=null,setup=null)}
            ui.onNodeWithText("选择本地 APK").assertExists()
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
            ui.onNode(hasText("安装 QuietTV") and hasClickAction()).performScrollTo().performClick()
            ui.runOnUiThread{flow.value=flow.value.copy(error="安装包来源超时，可重试或选择本地 APK。电视连接保留。")}
            ui.onNodeWithText("选择本地 APK").performScrollTo().assertIsEnabled()
            ui.onNodeWithText("获取官方适配包").performScrollTo().assertIsEnabled()
            ui.onNodeWithText("确认安装").assertDoesNotExist()
            ui.onNodeWithText("优化成果").assertDoesNotExist()
            assertNull(flow.value.artifact);assertNull(flow.value.installPlan)
            assertNotNull(flow.value.device);assertEquals(before.records,flow.value.records)
        } finally {ui.runOnUiThread{flow.value=before}}
    }
    @Test fun disabledPackageStillShowsItsInstalledVersion() {
        val flow = flow()
        val before = flow.value
        try {
            ui.runOnUiThread { flow.value = installed(before).copy(installation = receipt.copy(enabled = 3)) }
            ui.onNodeWithText("QuietTV 已安装").assertIsDisplayed()
            ui.onNodeWithText("版本 1.3.6  已停用").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("打开 QuietTV").assertDoesNotExist()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun updateSheetShowsEachResultWithoutRepeatingTheTarget() {
        val flow = flow()
        val before = flow.value
        val baseline = QuietTvUpdate(device, QuietTvUpdatePhase.Checking, receipt.versionName)
        val apk = ApkArtifact("update-ui", "/unused-update.apk", "QuietTV.apk", receipt.packageName, "QuietTV",
            "1.3.7", 297, 21, 28, emptyList(), receipt.signers, 1024, "c".repeat(64), 31, listOf(receipt.component!!), false)
        val existing = PackageState(receipt.packageName, true, false, 296, "1.3.6", 0, false, listOf("/data/app/tv.apk"))
        val plan = InstallPlan(apk, device.key, 0, existing, receipt.signers, null, false, 100000000,
            emptyList(), System.currentTimeMillis(), InstallPurpose.QUIET_TV)
        try {
            ui.runOnUiThread { flow.value = installed(before).copy(quietTvUpdate = baseline) }
            openUpdateProgress()
            ui.onNodeWithText("软件更新").assertIsDisplayed()
            ui.onNodeWithText("正在检查更新").assertIsDisplayed()
            ui.onNodeWithText("目标电视", substring = true).assertDoesNotExist()
            capture("update-checking.png")
            ui.runOnUiThread { flow.value = flow.value.copy(quietTvUpdate = baseline.copy(phase = QuietTvUpdatePhase.Ready), installPlan = plan) }
            ui.onNodeWithText("当前版本").assertIsDisplayed()
            ui.onNodeWithText("1.3.7").assertIsDisplayed()
            ui.onNodeWithText("确认更新").assertIsEnabled()
            ui.onNodeWithText("目标电视", substring = true).assertDoesNotExist()
            capture("update-confirmation.png")
            ui.runOnUiThread { flow.value = flow.value.copy(quietTvUpdate = baseline.copy(phase = QuietTvUpdatePhase.Updating),
                busy = true, activeTask = "INSTALL_APK", phase = "正在传输安装包", progress = TransferProgress(64, 100)) }
            ui.onNodeWithText("64%").assertIsDisplayed()
            ui.onNodeWithText("收起").performClick()
            ui.onNodeWithText("查看更新进度").performClick()
            ui.onNodeWithText("软件更新").assertIsDisplayed()
            ui.onNodeWithText("64%").assertIsDisplayed()
            capture("update-transfer.png")
            ui.runOnUiThread { flow.value = flow.value.copy(quietTvUpdate = baseline.copy(phase = QuietTvUpdatePhase.Pending),
                device = null, selectedDevice = null, busy = false, activeTask = null, connectionStatus = ConnectionStatus.Pending) }
            ui.onNode(hasText("重新连接并核对") and hasAnyAncestor(hasTestTag("sheet-footer"))).assertIsEnabled()
            ui.onNodeWithText("确认更新").assertDoesNotExist()
            ui.onNodeWithText("目标电视", substring = true).assertDoesNotExist()
            capture("update-pending.png")
            ui.runOnUiThread { flow.value = installed(before).copy(quietTvUpdate = baseline.copy(phase = QuietTvUpdatePhase.Complete, version = "1.3.7"),
                installation = receipt.copy(versionCode = 297, versionName = "1.3.7")) }
            ui.onNodeWithText("更新完成").assertIsDisplayed()
            ui.onNode(hasText("版本 1.3.7") and hasAnyAncestor(hasTestTag("sheet-scroll-body")), useUnmergedTree = true).assertIsDisplayed()
            capture("update-completion.png")
            ui.onNodeWithText("完成").performClick()
            ui.onNodeWithText("软件更新").assertDoesNotExist()
            ui.onNodeWithText("版本 1.3.7").assertIsDisplayed()
        } finally { ui.runOnUiThread { flow.value = before } }
    }

    @Test fun failedUpdateKeepsLocalApkFallbackAndExistingInstallation() {
        val flow = flow()
        val before = flow.value
        val update = QuietTvUpdate(device, QuietTvUpdatePhase.Checking, receipt.versionName)
        try {
            ui.runOnUiThread { flow.value = installed(before).copy(quietTvUpdate = update) }
            openUpdateProgress()
            ui.runOnUiThread { flow.value = flow.value.copy(quietTvUpdate = update.copy(phase = QuietTvUpdatePhase.CheckFailed,
                message = "安装包来源超时，可重试或选择本地 APK。电视连接保留。")) }
            ui.onNodeWithText("无法检查更新").assertIsDisplayed()
            ui.onNodeWithText("安装包来源超时，可重试或选择本地 APK。电视连接保留。").assertIsDisplayed()
            ui.onNodeWithText("选择本地 APK").assertIsEnabled()
            ui.onNodeWithText("重试").assertIsEnabled()
            ui.onNodeWithText("目标电视", substring = true).assertDoesNotExist()
            assertEquals(receipt, flow.value.installation)
            assertEquals(before.records, flow.value.records)
            capture("update-check-failed.png")
            ui.runOnUiThread { flow.value = flow.value.copy(quietTvUpdate = update.copy(phase = QuietTvUpdatePhase.AheadOfRelease)) }
            ui.onNodeWithText("当前版本高于发布版").assertIsDisplayed()
            ui.onNodeWithText("选择本地 APK").assertIsEnabled()
            ui.onNodeWithText("确认更新").assertDoesNotExist()
            capture("update-ahead.png")
            ui.onNodeWithText("完成").performClick()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun pendingWritesKeepUpdateAndConfigurationActionsBlocked() {
        val flow = flow()
        val before = flow.value
        try {
            val pending = TaskEntry().apply { deviceKey=device.key; androidUser=0; kind="INSTALL_APK"; state="UNKNOWN"; sent=true; writeOperation=true }
            ui.runOnUiThread { flow.value = installed(before).copy(pendingDesktopTasks = listOf(pending)) }
            ui.onNodeWithText("更新 QuietTV").assertDoesNotExist()
            ui.onNodeWithText("核对安装与桌面结果").assertIsDisplayed()
            openConfiguration()
            ui.onNodeWithText("保存并继续").assertIsNotEnabled()
            assertFalse(flow.value.setup!!.configured)
        } finally { ui.runOnUiThread { flow.value = before } }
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
        assertTrue(catalog.revision >= 15L)
        java.io.File(fixture,"quiettv-install-catalog.json").writeText("invalid envelope")
        assertEquals(catalog.revision,repo.trustedCatalog(catalog.revision).revision)
        assertTrue(runCatching{repo.trustedCatalog(catalog.revision + 1)}.isFailure)
    }
}
