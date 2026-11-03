package home.quiet.mobile

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.data.*
import home.quiet.mobile.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Isolated phone data and controlled UI only. No discovery or television connection. */
class MultiTelevisionPhoneTest {
    @get:Rule val ui = createComposeRule()
    private fun device(key: String) = DeviceEntry().apply {
        identityKey = key; model = "Android TV"; release = "12"; androidUser = "0"; host = "127.0.0.1"; port = 5555
    }

    @Test fun persistentProfilesHaveNoTenDeviceLimitAndSingleRemovalKeepsHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "multi-tv-qa-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, AssistantDatabase::class.java, name).allowMainThreadQueries().build()
        var db = open()
        try {
            val dao = db.assistantDao()
            repeat(12) { dao.saveDevice(device("qa-$it")) }
            dao.saveItem(SavedItem().apply { key = "device-name:qa-0"; kind = "DEVICE_NAME"; json = "父母家客厅" })
            dao.saveItem(SavedItem().apply { key = "selected-device"; kind = "DEVICE_SELECTION"; json = "qa-0" })
            dao.insertTask(TaskEntry().apply { deviceKey = "qa-0"; state = "COMPLETED"; title = "原安装记录" })
            db.close(); db = open()
            assertEquals(12, db.assistantDao().devices().size)
            assertEquals("父母家客厅", db.assistantDao().item("device-name:qa-0").json)
            assertEquals("qa-0", db.assistantDao().item("selected-device").json)
            db.assistantDao().forgetDevice("qa-0")
            assertNull(db.assistantDao().device("qa-0"))
            assertNotNull(db.assistantDao().device("qa-1"))
            assertEquals(11, db.assistantDao().devices().size)
            assertEquals("qa-0", db.assistantDao().tasks().single().deviceKey)
        } finally { db.close() }
    }

    @Test fun swipeRevealsDeleteWithoutSelectingAndConfirmationProtectsBothThemes() {
        val dark = mutableStateOf(true)
        val removed = mutableStateOf(false)
        var selected = 0
        val confirmation = ConfirmationController()
        ui.setContent {
            AssistantTheme(dark.value) {
                QtSheet("你的电视", "选择电视进行管理，左滑移除设备。", {}) {
                    if (!removed.value) SavedTelevisionRow(device("qa-a"), "父母家客厅", true, false, true,
                        select = { selected++ }, rename = {}, remove = {
                            confirmation.ask(ConfirmationContent("删除这台电视？", listOf("设备" to "父母家客厅"),
                                "仅移除手机设备档案，历史记录保留。", "删除设备", cancel = "保留设备", tone = ConfirmationTone.Danger)) { removed.value = true }
                        })
                    QtGap()
                    SavedTelevisionRow(device("qa-b"), "朋友家电视", false, false, true, {}, {}, {})
                }
                ConfirmationHost(confirmation, home.quiet.mobile.task.AssistantState())
            }
        }
        val out = requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("multi-tv-qa"))
        for (theme in listOf(true, false)) {
            ui.runOnUiThread { dark.value = theme; removed.value = false }
            ui.waitForIdle()
            ui.onNodeWithText("父母家客厅").performTouchInput { swipeLeft() }
            assertEquals(0, selected)
            ui.onNodeWithText("删除").assertIsDisplayed().performClick()
            ui.onNodeWithText("保留设备").performClick()
            ui.onNodeWithText("父母家客厅").assertIsDisplayed()
            ui.onNodeWithText("删除").performClick()
            ui.onNodeWithText("删除设备").performClick()
            ui.onNodeWithText("父母家客厅").assertDoesNotExist()
            ui.onNodeWithText("朋友家电视").assertIsDisplayed()
            ui.mainClock.advanceTimeBy(400); ui.waitForIdle()
            val image = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            File(out, if (theme) "dark.png" else "light.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
