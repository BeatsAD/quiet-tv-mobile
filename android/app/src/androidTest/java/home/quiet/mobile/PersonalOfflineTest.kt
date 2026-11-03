package home.quiet.mobile

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.Preferences
import home.quiet.mobile.personal.*
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.ui.PersonalScreen
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Phone UI and controlled state checks only. Never connects to a television. */
class PersonalOfflineTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun model(): AssistantViewModel {
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(10000) { model.state.value.ready }
        assertNull(model.state.value.device)
        return model
    }
    private fun screenshot(name: String) {
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        val dir = requireNotNull(ui.activity.getExternalFilesDir("personal-offline"))
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun firstVisitOffersConnectionBeforeCreatingAPhonePreview() {
        val model = model()
        val page = mutableStateOf(AssistantState(ready = true))
        var destination = ""
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent { AssistantTheme(true) { PersonalScreen("personal", page.value, model, { destination = it }, {}) } }
        }
        ui.onNodeWithText("尚未读取电视设置").assertExists()
        ui.onNodeWithText("首页预览").assertDoesNotExist()
        ui.onNodeWithText("实时调整").assertDoesNotExist()
        screenshot("01-first-visit")
        ui.onNodeWithText("连接电视").performClick()
        assertEquals("connect", destination)
        val personal = model.state.value.preferences.personal
        ui.onNodeWithText("在手机中预览").performClick()
        ui.waitUntil(5000) { model.state.value.preferences.personalPreviewAvailable }
        ui.runOnUiThread { page.value = page.value.copy(preferences = model.state.value.preferences) }
        ui.onNodeWithText("首页预览").assertExists()
        ui.onNodeWithText("云视听小电视").assertDoesNotExist()
        assertEquals(personal, model.state.value.preferences.personal)
    }

    @Test fun disconnectedDraftShowsItsSourceAndCannotEnableSyncOrApply() {
        val model = model()
        val originalLive = model.state.value.preferences.live
        val records = model.state.value.records.map { it.id }
        val page = AssistantState(ready = true, preferences = Preferences(personalPreviewAvailable = true,
            personalDirty = true, personalReadAt = 1793671200000, personalSource = "已保存电视  用户 0"))
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent { AssistantTheme(false) { PersonalScreen("personal", page, model, {}, {}) } }
        }
        ui.onNodeWithText("未连接  草稿未同步").assertExists()
        ui.onNodeWithText("基于 已保存电视  用户 0", substring = true).assertExists()
        ui.onNodeWithContentDescription("实时调整").performScrollTo().assertIsNotEnabled().assertIsOff()
        ui.onNodeWithText("应用到电视").performScrollTo().assertIsNotEnabled()
        screenshot("02-disconnected-draft")
        ui.runOnUiThread { model.setLive(!originalLive); model.applyPersonal() }
        ui.waitForIdle()
        assertEquals(originalLive, model.state.value.preferences.live)
        assertEquals(records, model.state.value.records.map { it.id })
    }

    @Test fun syncControlsRequireLoadedSettingsForTheSameDeviceAndUser() {
        val model = model()
        val target = DeviceSnapshot("a".repeat(64), "qa", "受控设备", 28, "9", "arm64-v8a", 0,
            Endpoint.parse("127.0.0.1", "5555"), 1, true)
        val peer = VerifiedServicePeer(target.key, 0, "127.0.0.1", "home.quiet.tv", 10000, 1, "b".repeat(64))
        val binding = ServiceBinding(peer, "c".repeat(16), "https://127.0.0.1:8443", "d".repeat(64), "e".repeat(16), "personal", setOf("settings.read", "settings.write"))
        val link = PersonalLink("READY", binding, SettingsCapabilities(setOf("homeBlur"), emptySet(), 1024, emptySet()), SettingsSnapshot(1, JSONObject(), true), true)
        val initial = AssistantState(ready = true, device = target, preferences = Preferences(personalPreviewAvailable = true, personalDirty = true), personalLink = link)
        val page = mutableStateOf(initial)
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent { AssistantTheme(true) { PersonalScreen("personal", page.value, model, {}, {}) } }
        }
        ui.onNodeWithContentDescription("实时调整").performScrollTo().assertIsEnabled().assertIsOn()
        ui.onNodeWithText("应用到电视").performScrollTo().assertIsEnabled()
        for (state in listOf(
            initial.copy(personalLink = link.copy(status = "READY_TO_LOAD", loaded = false)),
            initial.copy(personalLink = link.copy(binding = binding.copy(peer = peer.copy(androidUser = 10)))),
            initial.copy(personalLink = link.copy(binding = binding.copy(peer = peer.copy(deviceKey = "f".repeat(64))))),
            initial.copy(personalLink = link.copy(status = "CONFLICT")),
            initial.copy(device = null),
        )) {
            ui.runOnUiThread { page.value = state }
            ui.onNodeWithContentDescription("实时调整").performScrollTo().assertIsNotEnabled().assertIsOff()
            ui.onNodeWithText("应用到电视").performScrollTo().assertIsNotEnabled()
        }
        // Reconnection alone must not restore send permission or replay the phone draft.
        ui.runOnUiThread { page.value = initial.copy(personalLink = link.copy(status = "READY_TO_LOAD", loaded = false)) }
        ui.onNodeWithText("应用到电视").performScrollTo().assertIsNotEnabled()
    }

    @Test fun offlineWallpaperSelectionOnlyChangesThePersistentPhoneDraft() {
        val model = model()
        val original = model.state.value.preferences.personal
        val records = model.state.value.records.map { it.id }
        try {
            ui.runOnUiThread { model.startPersonalPreview() }
            ui.waitUntil(5000) { model.state.value.preferences.personalPreviewAvailable }
            ui.onNode(hasText("个性化") and hasClickAction()).performClick()
            ui.onNodeWithText("壁纸").performClick()
            val candidate = if (original.wallpaper == "mountains") "大苏尔海岸" else "大苏尔群山"
            val id = if (original.wallpaper == "mountains") "coast" else "mountains"
            ui.onNodeWithText(candidate).performScrollTo().performClick()
            ui.onNodeWithText("用于壁纸预览").performScrollTo().performClick()
            ui.waitUntil(5000) { model.state.value.preferences.personal.wallpaper == id }
            ui.onNodeWithText("当前壁纸").assertDoesNotExist()
            ui.onNodeWithText("应用到电视").performScrollTo().assertIsNotEnabled()
            screenshot("03-local-wallpaper")
            ui.activityRule.scenario.recreate()
            val recreated = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
            ui.waitUntil(5000) { recreated.state.value.preferences.personal.wallpaper == id }
            assertTrue(recreated.state.value.preferences.personalPreviewAvailable)
            assertNull(recreated.state.value.device)
            assertEquals(records, recreated.state.value.records.map { it.id })
        } finally { ui.runOnUiThread { ViewModelProvider(ui.activity)[AssistantViewModel::class.java].setPersonal(original) } }
    }
}
