package home.quiet.mobile

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.Preferences
import home.quiet.mobile.personal.*
import org.json.JSONObject
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.ui.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Offline UI only. The target below is a value object; no ADB connection is opened. */
class ConfirmationUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun model(): AssistantViewModel {
        val result = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(10000) { result.state.value.ready }
        assertNull(result.state.value.device)
        return result
    }
    private fun tab(label: String) = ui.onNode(hasText(label) and hasClickAction()).performClick()
    private fun capture(name: String) {
        val directory = requireNotNull(ui.activity.getExternalFilesDir("confirmation"))
        ui.waitForIdle()
        android.os.SystemClock.sleep(350)
        File(directory, "$name.png").outputStream().use { InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val device = DeviceSnapshot("a".repeat(64), "qa", "受控设备", 28, "9", "arm64-v8a", 0, Endpoint.parse("127.0.0.1", "5555"), 1, true)

    @Test fun cancelAndConfirmHaveDifferentEffectsInBothThemes() {
        model()
        val controller = ConfirmationController()
        val state = mutableStateOf(AssistantState(device = device))
        val dark = mutableStateOf(true)
        var changes = 0
        ui.activityRule.scenario.onActivity { activity -> activity.setContent {
            AssistantTheme(dark.value) { ConfirmationHost(controller, state.value) { state.value } }
        } }
        for (theme in listOf(true, false)) {
            ui.runOnUiThread {
                dark.value = theme
                controller.ask(ConfirmationContent("删除这个文件？", listOf("目标电视" to "受控设备  用户 0", "文件位置" to "/sdcard/Download/旅行壁纸.jpg"),
                    "删除后无法恢复。", "删除文件", "保留文件", ConfirmationTone.Danger, Glyph.Trash)) { changes++ }
            }
            ui.onNodeWithText("删除后无法恢复。").assertIsDisplayed()
            capture(if (theme) "delete-dark" else "delete-light")
            ui.onNodeWithText("保留文件").performClick()
            assertEquals(if (theme) 0 else 1, changes)
            ui.runOnUiThread { controller.ask(ConfirmationContent("删除这个文件？", emptyList(), "删除后无法恢复。", "删除文件")) { changes++ } }
            ui.onNodeWithText("删除文件").performClick()
        }
        assertEquals(2, changes)
    }

    @Test fun changedTaskDismissesOldConsentWithoutSendingAnAction() {
        model()
        val controller = ConfirmationController()
        val original = AssistantState(device = device, busy = true, operationRevision = 10)
        val state = mutableStateOf(original)
        var sent = false
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { AssistantTheme(true) { ConfirmationHost(controller, state.value) { state.value } } } }
        ui.runOnUiThread { controller.ask(ConfirmationContent("停止任务并断开连接？", confirmationDevice(original), "已发出的操作需核对。", "停止并断开"), { it.matchesConfirmation(original) }) { sent = true } }
        ui.onNodeWithText("停止并断开").assertIsDisplayed()
        ui.runOnUiThread { state.value = original.copy(operationRevision = 11) }
        ui.onNodeWithText("停止并断开").assertDoesNotExist()
        assertFalse(sent)
    }

    @Test fun largeFontAndLongPathKeepActionsVisibleAndBackCancels() {
        model()
        val controller = ConfirmationController()
        ui.activityRule.scenario.onActivity { activity -> activity.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.5f)) {
                AssistantTheme(false) { ConfirmationHost(controller, AssistantState()) }
            }
        } }
        var sent = false
        ui.runOnUiThread { controller.ask(ConfirmationContent("删除这个文件？", listOf("文件位置" to "/sdcard/Download/家庭旅行_2026年秋季_客厅电视高清壁纸_最终保留版本_3840x2160.jpg"),
            "删除后无法恢复。", "删除文件", "保留文件", ConfirmationTone.Danger, Glyph.Trash)) { sent = true } }
        ui.onNodeWithText("保留文件").assertIsDisplayed()
        ui.onNodeWithText("删除文件").assertIsDisplayed()
        capture("large-font-long-path")
        ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("删除文件").assertDoesNotExist()
        assertFalse(sent)
    }

    @Test fun greetingBackAndTabSwitchPreserveTheDraftUntilDiscardIsConfirmed() {
        val model = model()
        val original = model.state.value.preferences.personal
        try {
            ui.runOnUiThread { model.startPersonalPreview() }
            ui.waitUntil(5000) { model.state.value.preferences.personalPreviewAvailable }
            tab("个性化"); ui.onNodeWithText("桌面显示").performClick()
            ui.onNodeWithText("首页问候语").performScrollTo().performClick()
            ui.onNodeWithContentDescription("首页显示的文字").performTextReplacement("尚未保存的修改")
            ui.onNodeWithText("取消编辑").performScrollTo().performClick()
            ui.onNodeWithText("继续编辑").performClick()
            ui.onNodeWithContentDescription("首页显示的文字").assertTextContains("尚未保存的修改")
            tab("工具")
            ui.onNodeWithText("放弃本次编辑？").assertIsDisplayed()
            capture("leave-greeting")
            ui.onNodeWithText("放弃修改").performClick()
            assertEquals(original, model.state.value.preferences.personal)
            ui.onNodeWithText("ADB 工具").assertExists()
        } finally { ui.runOnUiThread { model.setPersonal(original) } }
    }

    @Test fun unsavedModelAddressCanBeKeptOrDiscardedWithoutCallingAProvider() {
        val model = model()
        val original = model.state.value.ai.config
        tab("工具"); ui.onNodeWithText("AI 助手").performScrollTo().performClick()
        ui.onNodeWithText("模型设置").performScrollTo().performClick()
        ui.onNodeWithContentDescription("服务地址").performTextReplacement("https://unsaved.invalid/v1")
        tab("文件")
        ui.onNodeWithText("继续编辑").performClick()
        ui.onNodeWithContentDescription("服务地址").assertTextContains("https://unsaved.invalid/v1")
        ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("放弃修改").performClick()
        assertEquals(original, model.state.value.ai.config)
        assertFalse(model.state.value.ai.busy)
    }

    @Test fun desktopChangeRequiresConfirmationAndCancellationKeepsTheWorkflow() {
        val model = model()
        val controller = ConfirmationController()
        val page = AssistantState(ready = true, device = device, homeSupported = true,
            setup = home.quiet.mobile.task.DesktopSetup(device.key, "home.quiet.tv", 1, "qa", "old.home/.Home", "home.quiet.tv/.Home", "old.home/.Home", false))
        val sheet = mutableStateOf<String?>("home-configure")
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { AssistantTheme(true) {
            CompositionLocalProvider(LocalConfirmation provides controller) {
                InstallSheets(sheet.value, page, model, {}, { sheet.value = null }, { sheet.value = it })
                ConfirmationHost(controller, page)
            }
        } } }
        ui.onNodeWithText("保存并继续").performClick()
        ui.onNodeWithText("设为默认桌面？").assertIsDisplayed()
        ui.onNodeWithText("old.home/.Home").assertIsDisplayed()
        capture("set-home")
        ui.onNodeWithText("暂不更改").performClick()
        assertEquals("home-configure", sheet.value)
        assertNull(model.state.value.device)
    }

    @Test fun settingAuthorizationAndPreviewReplacementWaitForConfirmation() {
        val model = model()
        val controller = ConfirmationController()
        val peer = VerifiedServicePeer(device.key, 0, "127.0.0.1", "home.quiet.tv", 10000, 1, "b".repeat(64))
        val binding = ServiceBinding(peer, "c".repeat(16), "https://127.0.0.1:8443", "d".repeat(64), "e".repeat(16), "personal", setOf("settings.read", "settings.write"))
        val link = PersonalLink("READY", binding, SettingsCapabilities(setOf("homeBlur"), emptySet(), 1024, emptySet()), SettingsSnapshot(1, JSONObject(), true), true)
        val page = mutableStateOf(AssistantState(ready = true, device = device, preferences = Preferences(personalPreviewAvailable = true, personalDirty = true), personalLink = link))
        val records = model.state.value.records.map { it.id }
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { AssistantTheme(true) {
            CompositionLocalProvider(LocalConfirmation provides controller) {
                PersonalScreen("personal", page.value, model, {}, {})
                ConfirmationHost(controller, page.value) { page.value }
            }
        } } }
        ui.onNodeWithText("设置连接与授权").performScrollTo().performClick()
        ui.onNodeWithText("载入电视当前配置").performScrollTo().performClick()
        ui.onNodeWithText("载入电视当前配置？").assertIsDisplayed()
        ui.onNodeWithText("保留预览").performClick()
        ui.onNodeWithText("载入此电视的手机草稿").performScrollTo().performClick()
        ui.onNodeWithText("载入已保存的手机草稿？").assertIsDisplayed()
        ui.onNodeWithText("继续调整").performClick()
        ui.onNodeWithText("解除此手机的设置授权").performScrollTo().performClick()
        ui.onNodeWithText("解除此手机的设置授权？").assertIsDisplayed()
        capture("revoke-settings")
        ui.runOnUiThread { page.value = page.value.copy(personalLink = link.copy(binding = binding.copy(bindingId = "f".repeat(16)))) }
        ui.onNodeWithText("解除此手机的设置授权？").assertDoesNotExist()
        assertEquals(records, model.state.value.records.map { it.id })
        assertNull(model.state.value.device)
    }

    @Test fun disconnectAndFileTaskStopKeepTheSessionUntilConfirmed() {
        val model = model()
        val controller = ConfirmationController()
        val page = mutableStateOf(AssistantState(ready = true, device = device))
        val files = mutableStateOf(false)
        val revision = model.state.value.operationRevision
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { AssistantTheme(true) {
            CompositionLocalProvider(LocalConfirmation provides controller) {
                Column(Modifier.verticalScroll(rememberScrollState())) { if (files.value) FilesScreen(page.value, model, {}, {}, { _, _ -> }) else AdbScreens("adb", page.value, model, {}) }
                ConfirmationHost(controller, page.value) { page.value }
            }
        } } }
        ui.onNodeWithText("断开手机连接").performScrollTo().performClick()
        ui.onNodeWithText("断开当前电视连接？").assertIsDisplayed()
        ui.onNodeWithText("保持连接").performClick()
        assertEquals(revision, model.state.value.operationRevision)
        ui.runOnUiThread { files.value = true; page.value = page.value.copy(busy = true, phase = "正在发送文件", operationRevision = 10) }
        ui.onNodeWithText("停止任务并断开连接").performScrollTo().performClick()
        ui.onNodeWithText("停止任务并断开连接？").assertIsDisplayed()
        ui.onNodeWithText("继续任务").performClick()
        assertEquals(revision, model.state.value.operationRevision)
    }
}
