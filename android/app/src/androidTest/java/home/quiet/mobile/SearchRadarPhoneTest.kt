package home.quiet.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.ui.QtSegments
import home.quiet.mobile.ui.QtSheet
import home.quiet.mobile.ui.SearchRadar
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Phone rendering and motion only; no discovery, ADB endpoint or persisted edits. */
class SearchRadarPhoneTest {
    @get:Rule val ui = createComposeRule()

    @Test fun radarDrawsRotatingSweepInBothThemesAndDisposesCleanly() {
        val dark = mutableStateOf(true)
        val visible = mutableStateOf(true)
        ui.mainClock.autoAdvance = false
        ui.setContent {
            AssistantTheme(dark.value) {
                QtSheet("连接电视", "", {}) {
                    Column(Modifier.testTag("radar")) {
                        QtSegments(listOf("自动搜索", "IP 连接"), "自动搜索") {}
                        if (visible.value) SearchRadar()
                    }
                }
            }
        }
        val directory = requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("radar-qa"))
        for (theme in listOf(true, false)) {
            ui.runOnUiThread { dark.value = theme }
            ui.mainClock.advanceTimeBy(600)
            ui.waitForIdle()
            ui.onNodeWithText("正在搜索附近的电视").assertIsDisplayed()
            val first = ui.onNodeWithTag("radar").captureToImage().asAndroidBitmap()
            ui.mainClock.advanceTimeBy(500)
            ui.waitForIdle()
            val second = ui.onNodeWithTag("radar").captureToImage().asAndroidBitmap()
            assertEquals(first.width, second.width)
            assertEquals(first.height, second.height)
            var changed = 0
            var bluePixels = 0
            for (y in 0 until first.height) for (x in 0 until first.width) {
                val a = first.getPixel(x, y)
                val b = second.getPixel(x, y)
                if (a != b) changed++
                if (android.graphics.Color.blue(b) - android.graphics.Color.red(b) > 35) bluePixels++
            }
            assertTrue("The sweep must visibly move", changed > 100)
            assertTrue("The generated radar must be visible", bluePixels > 100)
            File(directory, if (theme) "dark.png" else "light.png").outputStream().use {
                second.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        ui.runOnUiThread { visible.value = false }
        ui.mainClock.advanceTimeByFrame()
        ui.waitForIdle()
        ui.onNodeWithText("正在搜索附近的电视").assertDoesNotExist()
    }
}
