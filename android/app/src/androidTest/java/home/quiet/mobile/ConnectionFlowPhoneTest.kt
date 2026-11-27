package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.DeviceEntry
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Controlled UI state only: no search, ADB client, television, or production database writes. */
class ConnectionFlowPhoneTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Suppress("UNCHECKED_CAST")
    private fun state(): MutableStateFlow<AssistantState> {
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        assumeTrue("Phone must be offline", model.state.value.device == null && !model.state.value.busy)
        // Keep the production API free of a test-only state injection method.
        return AssistantViewModel::class.java.getDeclaredField("mutable").let {
            it.isAccessible = true; it.get(model) as MutableStateFlow<AssistantState>
        }
    }
    private fun target() = DeviceEntry().apply {
        identityKey = "connection-ui-only"; model = "受控界面电视"; androidUser = "0"
        release = "12"; host = "127.0.0.1"; port = 5555
    }
    private fun tab(name: String) = ui.onNode(hasText(name) and hasClickAction()).performClick()
    private fun open() {
        ui.onNode(hasText("连接电视", substring = false) and hasClickAction()).performScrollTo().performClick()
        ui.onNodeWithContentDescription("电视 IP 地址").assertExists()
    }
    private fun dismiss() {
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.Dismiss)).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.Dismiss) { it() }
        ui.waitForIdle()
    }
    private fun screen(name: String) {
        ui.onNodeWithText(when (name) { "应用" -> "电视应用"; "文件" -> "当前电视目录"; else -> "与电视同步" }).assertExists()
    }
    private fun screenshot(name: String) {
        ui.mainClock.advanceTimeBy(700); ui.waitForIdle()
        Thread.sleep(300) // Let the Android dialog window finish its compositor transition.
        val out = requireNotNull(ui.activity.getExternalFilesDir("connection-flow-qa"))
        val image = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        File(out, "$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun contextualEntriesShareSheetAndCancelKeepsSourceInBothThemes() {
        val flow = state(); val original = flow.value; val fixture = target()
        try {
            for (dark in listOf(true, false)) {
                ui.runOnUiThread { flow.value = original.copy(selectedDevice = fixture, preferences = original.preferences.copy(dark = dark, personalPreviewAvailable = true)) }
                for (name in listOf("应用", "文件", "个性化")) {
                    tab(name); screen(name)
                    ui.onNodeWithContentDescription("当前电视，受控界面电视，未连接，选择电视").assertExists()
                    open(); screenshot("${if (dark) "dark" else "light"}-$name-connect")
                    dismiss(); screen(name)
                    ui.onNodeWithContentDescription("电视 IP 地址").assertDoesNotExist()
                }
            }
            assertEquals(original.records, flow.value.records)
            assertNull(flow.value.device)
        } finally { ui.runOnUiThread { flow.value = original } }
    }

    @Test fun verifiedConnectionClosesOverlayAndKeepsPageFilterAndDraft() {
        val flow = state(); val original = flow.value; val fixture = target()
        val snapshot = DeviceSnapshot(fixture.identityKey, "UI", fixture.model, 31, "12", "arm64-v8a", 0,
            Endpoint.parse("127.0.0.1", "5555"), 1, true)
        try {
            for (name in listOf("应用", "文件", "个性化")) {
                ui.runOnUiThread { flow.value = original.copy(selectedDevice = fixture, preferences = original.preferences.copy(personalPreviewAvailable = true)) }
                tab(name)
                if (name == "应用") ui.onNodeWithText("预装应用").performClick()
                open()
                ui.runOnUiThread { flow.value = flow.value.copy(busy = true, connectionStatus = ConnectionStatus.AwaitingAuthorization) }
                ui.onNodeWithText("取消连接").assertExists()
                ui.runOnUiThread { flow.value = flow.value.copy(busy = false, device = snapshot, connectionStatus = ConnectionStatus.Connected) }
                ui.waitUntil(5000) { ui.onAllNodesWithText("取消连接").fetchSemanticsNodes().isEmpty() }
                screen(name)
                if (name == "应用") ui.onNodeWithText("预装应用").assertIsSelected()
                assertEquals(original.preferences.personal, flow.value.preferences.personal)
                assertEquals(original.records, flow.value.records)
                screenshot("verified-$name")
            }
        } finally { ui.runOnUiThread { flow.value = original } }
    }

    @Test fun invalidPortStaysInItsFieldAndClearsAfterCorrection() {
        val flow = state()
        val original = flow.value
        try {
            ui.runOnUiThread { flow.value = original.copy(selectedDevice = target()) }
            tab("应用")
            ui.onNodeWithContentDescription("搜索应用").assertIsNotEnabled()
            ui.onNodeWithText("连接电视后可搜索").assertIsDisplayed()
            open()
            val port = ui.onNodeWithContentDescription("连接端口")
            val message = "请输入 1～65535 的端口"
            port.performTextReplacement("65536")
            port.assertTextContains("65536")
                .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Error, message))
            ui.onNodeWithText(message).assertExists()
            port.performTextReplacement("5555")
            ui.onNodeWithText(message).assertDoesNotExist()
            assertNull(flow.value.device)
        } finally { ui.runOnUiThread { flow.value = original } }
    }

    @Test fun recreationAndFailedAuthorizationRetainOriginAndInputs() {
        val flow = state(); val original = flow.value
        try {
            ui.runOnUiThread { flow.value = original.copy(selectedDevice = target()) }
            tab("文件"); open()
            ui.onNodeWithContentDescription("连接端口").performTextReplacement("5556")
            ui.waitForIdle()
            ui.activityRule.scenario.recreate(); ui.waitForIdle()
            ui.onNodeWithContentDescription("连接端口").assertTextContains("5556")
            ui.runOnUiThread { flow.value = flow.value.copy(busy = true, connectionStatus = ConnectionStatus.AwaitingAuthorization) }
            ui.onNodeWithText("取消连接").assertExists()
            ui.runOnUiThread { flow.value = flow.value.copy(busy = false, connectionStatus = ConnectionStatus.Failed, error = "受控授权失败") }
            ui.onNodeWithText("受控授权失败").assertExists()
            dismiss(); screen("文件")
            assertEquals(original.records, flow.value.records)
            assertNull(flow.value.device)
        } finally { ui.runOnUiThread { flow.value = original } }
    }

    @Test fun existingPhoneProfileUsesSameTargetWithoutConnecting() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("quietConnectionPhoneQa") == "true")
        val flow = state(); val original = flow.value
        assumeTrue(original.selectedDevice != null)
        for (name in listOf("应用", "文件", "个性化")) {
            tab(name)
            ui.onNodeWithContentDescription("当前电视，${original.targetName}，${original.connectionStatus.label}，选择电视").assertExists()
            screenshot("actual-$name")
            open()
            ui.onNode(hasText("连接电视", substring = false) and hasClickAction() and hasAnyAncestor(isDialog()))
                .performScrollTo().assertIsDisplayed()
            screenshot("actual-$name-connect"); dismiss(); screen(name)
        }
        assertEquals(original.selectedDevice?.identityKey, flow.value.selectedDevice?.identityKey)
        assertEquals(original.records, flow.value.records)
        assertNull(flow.value.device)
        tab("电视")
    }

    @Test fun aiConnectionHandoffUsesHomeSourceAndContinuesTheSameInstallFlow() {
        val flow=state();val original=flow.value
        val fixture=target()
        try {
            val offline=original.copy(selectedDevice=fixture)
            ui.runOnUiThread { flow.value=offline.copy(ai=offline.ai.copy(answer="先连接电视",handoff=AiHomeHandoff(home.quiet.mobile.ai.InstallTool.Connect,offline))) }
            tab("工具")
            ui.onNodeWithText("AI 助手").performScrollTo().performClick()
            ui.onNode(hasText("连接电视",substring=false) and hasClickAction()).performScrollTo().performClick()
            ui.onNodeWithContentDescription("电视 IP 地址").assertExists()
            val snapshot=DeviceSnapshot(fixture.identityKey,"UI",fixture.model,31,"12","arm64-v8a",0,Endpoint.parse("127.0.0.1","5555"),1,true)
            ui.runOnUiThread { flow.value=flow.value.copy(device=snapshot,connectionStatus=ConnectionStatus.Connected) }
            ui.onNodeWithText("QuietTV 适配安装包").assertExists()
            ui.onNodeWithContentDescription("电视 IP 地址").assertDoesNotExist()
            assertEquals(original.records,flow.value.records)
            assertNull(flow.value.ai.handoff)
            dismiss()
        } finally {ui.runOnUiThread{flow.value=original}}
    }

    @Test fun homeGuideThenConnectionContinuesInstallationOnHome() {
        val flow = state(); val original = flow.value; val fixture = target()
        try {
            ui.runOnUiThread { flow.value = original.copy(selectedDevice = fixture) }
            tab("电视")
            ui.onNodeWithText("如何开启电视 ADB").performScrollTo().performClick()
            ui.onNodeWithText("已在电视开启，去连接").performScrollTo().performClick()
            ui.onNodeWithContentDescription("电视 IP 地址").assertExists()
            val snapshot = DeviceSnapshot(fixture.identityKey, "UI", fixture.model, 31, "12", "arm64-v8a", 0,
                Endpoint.parse("127.0.0.1", "5555"), 1, true)
            ui.runOnUiThread { flow.value = flow.value.copy(device = snapshot, connectionStatus = ConnectionStatus.Connected) }
            ui.onNodeWithText("QuietTV 适配安装包").assertExists()
            ui.onNodeWithContentDescription("电视 IP 地址").assertDoesNotExist()
            assertEquals(original.records, flow.value.records)
            screenshot("home-guide-to-plan")
            dismiss()
        } finally { ui.runOnUiThread { flow.value = original } }
    }
}
