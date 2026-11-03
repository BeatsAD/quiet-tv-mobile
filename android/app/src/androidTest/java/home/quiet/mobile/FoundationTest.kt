package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.IdentityStore
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.data.TaskEntry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.Before
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.task.AssistantViewModel

class FoundationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Before fun keepScreenOnWhileTesting() {
        ui.activityRule.scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    @Test fun fiveTabsAndOfflinePreviewRemainHonest() {
        ui.onNodeWithText("尚未连接电视").assertIsDisplayed()
        listOf("电视", "个性化", "应用", "文件", "工具").forEach { ui.onNodeWithText(it).assertExists() }
        ui.onNodeWithText("个性化").performClick()
        ui.onNodeWithText("仅预览").assertIsDisplayed()
        ui.onNodeWithText("工具").performClick()
        ui.onNodeWithText("操作记录").performScrollTo().performClick()
        ui.onNodeWithText("保存记录文本").assertExists()
    }
    @Test fun interruptedWritesBecomeUnknownAndCompletedRecordsSurvive() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AssistantDatabase::class.java).build()
        try {
            val dao = database.assistantDao()
            val write = TaskEntry().apply { state = "RUNNING"; writeOperation = true; sent = true }
            val read = TaskEntry().apply { state = "READING" }
            val done = TaskEntry().apply { state = "COMPLETED" }
            dao.insertTask(write); dao.insertTask(read); dao.insertTask(done)
            dao.recoverInterrupted(1000)
            val states = dao.tasks().map { it.state }
            assertEquals(listOf("COMPLETED", "INTERRUPTED", "UNKNOWN"), states)
        } finally { database.close() }
    }
    @Test fun writePlanIsDurableBeforeSendAndCannotBePreparedTwice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AssistantDatabase::class.java).build()
        try {
            val dao = database.assistantDao()
            val id = dao.insertTask(TaskEntry().apply { writeOperation = true; deviceKey = "local-fixture" })
            assertEquals(1, dao.prepareSend(id, "/sdcard/Download/one-file.txt", "bytes=4", "absent", 0, 100))
            assertEquals(0, dao.prepareSend(id, "/sdcard/Download/other.txt", "", "", 10, 101))
            dao.recoverInterrupted(102)
            val task = dao.tasks().single()
            assertEquals("UNKNOWN", task.state)
            assertEquals("/sdcard/Download/one-file.txt", task.target)
            assertEquals("bytes=4", task.baseline); assertEquals("absent", task.expected); assertEquals(0, task.androidUser)
        } finally { database.close() }
    }
    @Test fun adbIdentitySurvivesReloadUsingKeystoreProtection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = IdentityStore(context).load()
        val second = IdentityStore(context).load()
        assertArrayEquals(first.publicKey(), second.publicKey())
        assertEquals(256, second.sign(ByteArray(20) { 5 }).size)
        val stored = context.getSharedPreferences("protected_adb_identity", 0)
        assertTrue(stored.contains("ciphertext")); assertFalse(stored.contains("private"))
    }
    @Test fun refusedConnectionCreatesPersistentFailureWithoutInventingADevice() {
        ui.waitUntil(10000) { ui.onAllNodesWithText("连接电视").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        val application = ui.activity.application as QuietApplication
        val originalDevices = application.database.assistantDao().devices().map { it.identityKey }
        ui.onNodeWithText("连接电视").performClick()
        ui.onNodeWithText("IP 连接").performClick()
        ui.onNodeWithContentDescription("电视 IP 地址").performTextReplacement("127.0.0.1")
        ui.onNodeWithContentDescription("连接端口").performTextReplacement("1")
        ui.onNode(hasText("连接电视") and hasClickAction()).performScrollTo().performClick()
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("连接不可用，请检查网络、端口及电视授权").fetchSemanticsNodes().isNotEmpty()
        }
        val failed = application.database.assistantDao().tasks().first()
        assertEquals("FAILED", failed.state)
        assertFalse(failed.writeOperation)
        assertEquals(originalDevices, application.database.assistantDao().devices().map { it.identityKey })
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("电视").performClick()
        ui.onNodeWithText("尚未连接电视").assertIsDisplayed()
        val reopened = Room.databaseBuilder(application, AssistantDatabase::class.java, "assistant.db").addMigrations(AssistantDatabase.MIGRATION_1_2).build()
        try { assertEquals("FAILED", reopened.assistantDao().tasks().first().state) }
        finally { reopened.close() }
        ui.onNodeWithText("工具").performClick()
        ui.onNodeWithText("操作记录").performScrollTo().performClick()
        ui.onAllNodesWithText(failed.title).onFirst().performScrollTo().performClick()
        ui.onNodeWithText("执行结果").onParent().onChildren().filterToOne(hasText(failed.detail)).assertExists()
        ui.onNodeWithText("操作目标").assertExists()
    }
    @Test fun pairingCodeIsNotRestoredAndInvalidCodeDoesNotCreateANetworkTask() {
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        val application = ui.activity.application as QuietApplication
        val records = application.database.assistantDao().tasks().map { it.id }
        ui.onNode(hasText("连接电视") and hasClickAction()).performClick()
        ui.onNodeWithText("IP 连接").performClick()
        ui.onNodeWithContentDescription("电视 IP 地址").performTextReplacement("127.0.0.1")
        ui.onNodeWithText("电视要求输入配对码？").performScrollTo().performClick()
        ui.onNodeWithContentDescription("配对端口").performScrollTo().performTextReplacement("1")
        ui.onNodeWithContentDescription("六位配对码").performScrollTo().performTextReplacement("123456")
        ui.activityRule.scenario.recreate()
        val code = ui.onNodeWithContentDescription("六位配对码").performScrollTo().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        assertEquals("", code)
        ui.onNodeWithText("配对并连接").performScrollTo().performClick()
        ui.onNodeWithText("请输入电视显示的六位配对码").assertExists()
        assertEquals(records, application.database.assistantDao().tasks().map { it.id })
        assertFalse(model.state.value.busy); assertNull(model.state.value.device)
    }
    @Test fun themeSwitchWorksBothWaysAndSurvivesRecreation() {
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        val original = model.state.value.preferences.dark
        try {
            ui.onNodeWithText("工具").performClick()
            ui.onNodeWithContentDescription("深色外观").performScrollTo().performClick()
            ui.waitUntil(5000) { model.state.value.preferences.dark != original }
            ui.activityRule.scenario.recreate()
            ui.onNodeWithContentDescription("深色外观").performScrollTo()
            if (original) ui.onNodeWithContentDescription("深色外观").assertIsOff()
            else ui.onNodeWithContentDescription("深色外观").assertIsOn()
            ui.onNodeWithContentDescription("深色外观").performClick()
            ui.waitUntil(5000) { model.state.value.preferences.dark == original }
        } finally {
            ui.activityRule.scenario.onActivity { model.setDark(original) }
        }
    }
}
