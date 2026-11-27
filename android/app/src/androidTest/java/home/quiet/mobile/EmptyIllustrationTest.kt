package home.quiet.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.ui.*
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Packaged resources and controlled phone UI only. No television connection or persisted edits. */
class EmptyIllustrationTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun packagedImagesKeepAlphaAndBoundedDecodedMemory() {
        for (art in EmptyIllustration.entries) {
            val start = SystemClock.elapsedRealtimeNanos()
            val bitmap = requireNotNull(BitmapFactory.decodeResource(context.resources, art.drawable))
            val millis = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
            assertEquals(art.name, 600, bitmap.width)
            assertEquals(art.name, 420, bitmap.height)
            assertTrue(art.name, bitmap.hasAlpha())
            assertTrue(art.name, bitmap.allocationByteCount <= 1_100_000)
            Log.i("EmptyIllustrationQA", art.name + " decodeMs=" + millis + " bytes=" + bitmap.allocationByteCount)
        }
    }

    @Test fun everySceneRendersAtHalfOpacityOnBothBackgrounds() {
        val decoded = EmptyIllustration.entries.associateWith {
            requireNotNull(BitmapFactory.decodeResource(context.resources, it.drawable)).asImageBitmap()
        }
        val sample = mutableStateOf(EmptyIllustration.Connection to true)
        ui.setContent {
            val (art, dark) = sample.value
            val background = if (dark) Color.Black else Color(0xFFF2F2F7)
            Column(Modifier.background(background).padding(8.dp)) {
                EmptyStateArtwork(art, Modifier.testTag("half"))
                Image(decoded.getValue(art), null, Modifier.size(200.dp, 140.dp).testTag("opaque"), contentScale = ContentScale.Fit)
            }
        }
        for (dark in listOf(true, false)) for (art in EmptyIllustration.entries) {
            val background = if (dark) intArrayOf(0, 0, 0) else intArrayOf(242, 242, 247)
            ui.runOnIdle { sample.value = art to dark }
            ui.waitForIdle()
            ui.waitUntil(5000) {
                val half = ui.onNodeWithTag("half").captureToImage().asAndroidBitmap()
                var visible = false
                for (y in half.height / 4 until half.height * 3 / 4 step 8) {
                    for (x in half.width / 4 until half.width * 3 / 4 step 8) {
                        val p = half.getPixel(x, y)
                        if (abs(AndroidColor.red(p) - background[0]) + abs(AndroidColor.green(p) - background[1]) +
                            abs(AndroidColor.blue(p) - background[2]) > 15) visible = true
                    }
                }
                visible
            }
            val half = ui.onNodeWithTag("half").captureToImage().asAndroidBitmap()
            val opaque = ui.onNodeWithTag("opaque").captureToImage().asAndroidBitmap()
            assertEquals(opaque.width, half.width); assertEquals(opaque.height, half.height)
            var maxError = 0
            for (y in 0 until half.height step 4) for (x in 0 until half.width step 4) {
                val a = half.getPixel(x, y); val b = opaque.getPixel(x, y)
                val actual = intArrayOf(AndroidColor.red(a), AndroidColor.green(a), AndroidColor.blue(a))
                val full = intArrayOf(AndroidColor.red(b), AndroidColor.green(b), AndroidColor.blue(b))
                for (channel in 0..2) maxError = maxOf(maxError, abs(actual[channel] - (full[channel] + background[channel] + 1) / 2))
            }
            assertTrue(art.name + " half-opacity pixel error=" + maxError, maxError <= 5)
            val directory = requireNotNull(context.getExternalFilesDir("empty-state-qa"))
            File(directory, (if (dark) "dark-" else "light-") + art.name + ".png").outputStream().use {
                half.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun device() = DeviceSnapshot("a".repeat(64), "qa", "受控设备", 28, "9", "arm64-v8a", 0,
        Endpoint.parse("127.0.0.1", "5555"), 1, true)

    @Test fun recoveryDistinguishesOfflineFromKnownEmpty() {
        val page = mutableStateOf(AssistantState(ready = true))
        var route = ""
        ui.setContent {
            AssistantTheme(true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecoveryScreen("recovery", page.value, { route = it }, {}, {})
                }
            }
        }
        ui.onNodeWithText("连接后查看可恢复项").assertExists()
        ui.onNodeWithText("暂无可恢复应用").assertDoesNotExist()
        ui.onNodeWithText("连接电视").performScrollTo().performClick()
        assertEquals("connect", route)
        ui.runOnIdle { page.value = page.value.copy(device = device()) }
        ui.onNodeWithText("暂无可恢复应用").assertExists()
        ui.onNodeWithText("连接后查看可恢复项").assertDoesNotExist()
    }

    @Test fun emptyApplicationFilterCanReturnToAllWithoutConnecting() {
        val page = mutableStateOf(AssistantState(ready = true, device = device(), appsRead = true))
        var connects = 0
        val filter = mutableStateOf("全部")
        ui.setContent {
            AssistantTheme(true) {
                AppListScreen(page.value, {}, {}, {}, { connects++ }, filter = filter.value, selectFilter = { filter.value = it })
            }
        }
        ui.onNodeWithText("已处理").performClick()
        ui.onNodeWithText("暂无已处理应用").assertExists()
        ui.onNodeWithText("查看全部应用").performScrollTo().performClick()
        ui.onNodeWithText("此分类暂无应用").assertExists()
        assertEquals(0, connects)
        ui.runOnIdle { page.value = page.value.copy(device = null) }
        ui.onNodeWithText("电视未连接").assertExists()
        ui.onNodeWithText("连接电视").performScrollTo().performClick()
        assertEquals(1, connects)
    }
}
