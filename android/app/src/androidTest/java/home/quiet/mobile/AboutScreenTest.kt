package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.task.AssistantViewModel
import org.junit.Rule
import org.junit.Test

/** Regression: a bitmap XML wrapper is not a supported Compose painterResource. */
class AboutScreenTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun glassIconLoadsOnAboutPageInBothThemes() {
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(10000) { model.state.value.ready }
        val original = model.state.value.preferences.dark
        try {
            ui.onNode(hasText("工具") and hasClickAction()).performClick()
            ui.onNodeWithText("关于").performScrollTo().performClick()
            for (dark in listOf(true, false)) {
                ui.runOnUiThread { model.setDark(dark) }
                ui.waitUntil(5000) { model.state.value.preferences.dark == dark }
                ui.onNodeWithText("QuietTV 助手").assertIsDisplayed()
                ui.onNodeWithText("支持平台").assertIsDisplayed()
                ui.onNodeWithText("Android 8 及以上").assertIsDisplayed()
            }
        } finally {
            ui.runOnUiThread { model.setDark(original) }
        }
    }
}
