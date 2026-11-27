package home.quiet.mobile

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.ui.LocalPrototypeColors
import home.quiet.mobile.ui.QtField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class TextFieldUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun fieldsKeepDistinctVisualAndInteractionStatesInBothThemes() {
        var dark by mutableStateOf(false)
        val portError = "请输入 1～65535 的端口"
        var disabledChanges = 0
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                AssistantTheme(dark) {
                    var greeting by remember { mutableStateOf("") }
                    var port by remember { mutableStateOf("65536") }
                    Column(
                        Modifier.fillMaxSize().background(LocalPrototypeColors.current.background).safeDrawingPadding().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        QtField("问候语内容", greeting, { greeting = it }, "输入自定义问候语",
                            supportingText = "留空时按时段自动问候")
                        QtField("连接端口", port, { port = it }, numeric = true,
                            error = portError.takeIf { port == "65536" })
                        QtField("搜索应用", "", { disabledChanges++ }, "连接电视后可搜索", enabled = false)
                        QtField("模型密钥", "abc12345", {}, transformation = PasswordVisualTransformation())
                        QtField("描述问题", "", {}, "输入发生步骤", multiline = true)
                    }
                }
            }
        }
        val greeting = ui.onNodeWithContentDescription("问候语内容")
        val port = ui.onNodeWithContentDescription("连接端口")
        val disabled = ui.onNodeWithContentDescription("搜索应用")
        val feedback = ui.onNodeWithContentDescription("描述问题")

        ui.onNodeWithText("输入自定义问候语").assertIsDisplayed()
        ui.onNodeWithText("留空时按时段自动问候").assertIsDisplayed()
        ui.onNodeWithText(portError).assertIsDisplayed()
        port.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, portError)).assertTextContains("65536")
        disabled.assertIsNotEnabled()
        ui.onNodeWithText("连接电视后可搜索").assertIsDisplayed()
        val secret = ui.onNodeWithContentDescription("模型密钥")
        secret.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)).assertTextEquals("••••••••")
        assertTrue(feedback.fetchSemanticsNode().boundsInRoot.height >= greeting.fetchSemanticsNode().boundsInRoot.height * 2)
        assertFieldColors(greeting, 0xFFFFFFFF, 0xFF7A808C)
        assertFieldColors(port, 0xFFFFFFFF, 0xFFB42318)
        assertFieldColors(disabled, 0xFFEBEDF0, 0xFFCDD0D7)
        capture("light")
        ui.runOnUiThread { dark = true }
        assertFieldColors(greeting, 0xFF27282E, 0xFF858891)
        assertFieldColors(port, 0xFF27282E, 0xFFFF7774)
        assertFieldColors(disabled, 0xFF1C1C1E, 0xFF41454D)
        capture("dark")
        disabled.performTouchInput { click() }
        disabled.assert(!SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
        assertEquals(0, disabledChanges)
        greeting.performClick().assertIsFocused()
        assertFieldColors(greeting, 0xFF27282E, 0xFF0A84FF)
        greeting.performTextInput("欢迎回家")
        greeting.assertTextContains("欢迎回家")
        ui.onNodeWithText("输入自定义问候语").assertDoesNotExist()
        port.performTextReplacement("5555")
        port.assertTextContains("5555")
        ui.onNodeWithText(portError).assertDoesNotExist()
    }

    private fun assertFieldColors(node: SemanticsNodeInteraction, fill: Long, outline: Long) {
        val image = node.captureToImage().asAndroidBitmap()
        assertEquals("fill", fill.toInt(), image.getPixel(image.width / 2, image.height / 4))
        assertEquals("outline", outline.toInt(), image.getPixel(image.width / 2, 0))
    }

    private fun capture(theme: String) {
        val directory = requireNotNull(ui.activity.getExternalFilesDir("global-text-fields-qa"))
        ui.onRoot().captureToImage().asAndroidBitmap().let { image ->
            File(directory, "text-fields-$theme.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
