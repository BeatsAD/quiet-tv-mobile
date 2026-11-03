package home.quiet.mobile

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.data.PersonalSettings
import home.quiet.mobile.task.AssistantViewModel
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Offline phone-only interaction checks. No television endpoint is used. */
class PrototypeParityTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun model(): AssistantViewModel {
        lateinit var result: AssistantViewModel
        ui.activityRule.scenario.onActivity { result = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { result.state.value.ready }
        return result
    }
    private fun tab(label: String) = ui.onNode(hasText(label) and hasClickAction()).performClick()
    private fun screenshot(name: String) {
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        val directory = requireNotNull(ui.activity.getExternalFilesDir("parity"))
        File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun rootScreensUseSharedPrototypeComponentsInBothThemes() {
        val m = model(); val original = m.state.value.preferences.dark
        try {
            for (dark in listOf(true, false)) {
                ui.runOnUiThread { m.setDark(dark) }; ui.waitUntil(5000) { m.state.value.preferences.dark == dark }
                for ((route, name) in listOf("电视" to "home", "个性化" to "personal", "应用" to "apps", "文件" to "files", "工具" to "tools")) {
                    tab(route); ui.waitForIdle(); screenshot("${if (dark) "dark" else "light"}-$name")
                }
            }
            ui.onNodeWithContentDescription("深色外观").performScrollTo().assertExists()
        } finally { ui.runOnUiThread { m.setDark(original) } }
    }
    @Test fun personalEditorsKeepIndependentEffectsAndCancelGreetingDraft() {
        val m = model(); val original = m.state.value.preferences.personal
        try {
            ui.runOnUiThread { m.setPersonal(PersonalSettings()) }
            ui.waitUntil(5000) { m.state.value.preferences.personal == PersonalSettings() && m.state.value.preferences.personalPreviewAvailable }
            tab("个性化")
            ui.onNodeWithText("桌面显示").performClick()
            ui.onNodeWithText("艺术画廊").performClick()
            ui.waitUntil(5000) { m.state.value.preferences.personal.layout == "gallery" }
            ui.onNodeWithText("首页问候语").performScrollTo().performClick()
            ui.onNodeWithContentDescription("首页显示的文字").performTextReplacement("不要保存的问候语")
            ui.onNodeWithText("取消编辑").performScrollTo().performClick()
            ui.onNodeWithText("放弃修改").performClick()
            assertEquals("欢迎回家", m.state.value.preferences.personal.greetingText)
            ui.onNodeWithText("首页问候语").performScrollTo().performClick()
            ui.onNodeWithContentDescription("首页显示的文字").performTextReplacement("欢迎回来")
            ui.onNodeWithText("保存到手机").performScrollTo().performClick()
            ui.waitUntil(5000) { m.state.value.preferences.personal.greetingText == "欢迎回来" }
            ui.onNodeWithContentDescription("首页模糊度").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(15f) }
            ui.waitUntil(5000) { m.state.value.preferences.personal.homeBlur == 15 }
            ui.onNodeWithContentDescription("首页亮度").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(90f) }
            ui.waitUntil(5000) { m.state.value.preferences.personal.homeBrightness == 90 }
            ui.onNodeWithText("第二屏").performScrollTo().performClick()
            ui.onNodeWithContentDescription("第二屏模糊度").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(65f) }
            ui.waitUntil(5000) { m.state.value.preferences.personal.secondBlur == 65 }
            ui.onNodeWithContentDescription("第二屏亮度").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(45f) }
            ui.waitUntil(5000) { m.state.value.preferences.personal.secondBrightness == 45 }
            screenshot("personal-display-ranges")
            ui.activityRule.scenario.recreate()
            ui.waitUntil(10000) { m.state.value.preferences.personal.secondBrightness == 45 }
            val p = m.state.value.preferences.personal
            assertEquals(15, p.homeBlur); assertEquals(65, p.secondBlur)
            assertEquals(90, p.homeBrightness); assertEquals(45, p.secondBrightness)
            assertEquals("欢迎回来", p.greetingText)
            assertNull(m.state.value.device)
        } finally { ui.runOnUiThread { m.setPersonal(original) } }
    }
}
