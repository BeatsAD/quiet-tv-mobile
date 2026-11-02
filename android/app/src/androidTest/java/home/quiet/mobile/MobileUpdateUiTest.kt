package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.task.AssistantViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MobileUpdateUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun unconfiguredPublisherDoesNotBecomeLatestOrStartADownload() {
        val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
        ui.waitUntil(10000) { model.state.value.ready }
        val records = model.state.value.records.map { it.id }
        ui.onNode(hasText("工具") and hasClickAction()).performClick()
        ui.onNodeWithText("版本更新").performScrollTo().performClick()
        ui.waitUntil(5000) { model.state.value.mobileUpdate.status == "UNCONFIGURED" }
        ui.onNodeWithText("助手的独立签名发布渠道尚未配置，当前不能确认最新版本。").assertExists()
        ui.onNodeWithText("检查更新").performScrollTo().performClick()
        assertNull(model.state.value.mobileUpdate.release)
        assertNull(model.state.value.mobileUpdate.path)
        assertEquals(records, model.state.value.records.map { it.id })
        assertFalse(model.state.value.busy)
    }
}
