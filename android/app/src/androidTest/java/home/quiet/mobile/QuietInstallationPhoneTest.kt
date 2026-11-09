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
    @Test fun installationCompletesWithoutDefaultHomeInBothThemes() {
        val flow=flow();val before=flow.value
        try {
            for(dark in listOf(true,false)) {
                ui.runOnUiThread{flow.value=installed(before).copy(preferences=before.preferences.copy(dark=dark))};open()
                ui.onNodeWithText("打开 QuietTV").assertIsDisplayed().assertIsEnabled()
                ui.onNodeWithText("完成").assertIsDisplayed()
                ui.onNodeWithText("设置默认桌面").performScrollTo().assertIsDisplayed()
                ui.onNodeWithText("设置已完成").assertDoesNotExist()
                ui.onNodeWithText("优化成果").assertDoesNotExist()
                ui.onNodeWithText("完成").performScrollTo().performClick()
            }
            assertFalse(flow.value.setup!!.complete);assertEquals(before.records,flow.value.records)
        } finally { ui.runOnUiThread{flow.value=before} }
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
