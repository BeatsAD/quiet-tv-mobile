package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.apps.AppChange
import home.quiet.mobile.data.DeviceEntry
import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.results.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue

/** UI state is injected in memory. The fake television has no transport; no TV connection or writes. */
class AppOutcomeUiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST") private fun flow(): MutableStateFlow<AssistantState> {
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        check(model.state.value.device == null && !model.state.value.busy)
        return AssistantViewModel::class.java.getDeclaredField("mutable").let { it.isAccessible = true; it.get(model) as MutableStateFlow<AssistantState> }
    }
    private fun fixture(before: AssistantState, connected: Boolean = true): AssistantState {
        val d = DeviceSnapshot("outcomes-ui-only", "qa", "受控电视", 31, "12", "arm64-v8a", 0, Endpoint("127.0.0.1", 1), 1, true)
        val changes = listOf("UNINSTALL", "DISABLE").mapIndexed { index, action ->
            AppChange("ui-$index", d.key, 0, "fixture.app$index", 7, listOf("a".repeat(64)), action, 0, 3, true, action != "UNINSTALL",
                "fixture", null, "APPLIED", 1, index + 1L, "SYSTEM", "PACKAGE_STATE_AND_APK", if (index == 0) "移除应用" else "停用应用")
        }
        val tasks = changes.map { c -> TaskEntry().apply { id = c.taskId; kind = "PACKAGE_ACTION"; target = c.pkg; deviceKey = d.key; androidUser = 0; sent = true; writeOperation = true } }
        val cache = AppOutcomeEvidence(d.key, 0, changes.map { c -> AppOutcomeObservation(c.pkg, c.id, c.expectedInstalled, c.expectedEnabled, 7, true, System.currentTimeMillis()) })
        val selected = DeviceEntry().apply { identityKey = d.key; model = d.model; androidUser = "0" }
        return before.copy(device = d.takeIf { connected }, selectedDevice = selected, connectionStatus = if (connected) ConnectionStatus.Connected else ConnectionStatus.Disconnected,
            appChanges = changes, records = tasks, appChangesIncomplete = 0, appOutcomeEvidence = cache, apps = emptyList(), appsRead = true,
            installRead = connected, busy = false, error = null, activeTask = null,
            setup = DesktopSetup(d.key, "home.quiet.tv", 272, "fixture", "vendor/.Home", "home.quiet.tv/.HomeActivity", "home.quiet.tv/.HomeActivity", true,
                List(4) { UsageCheck("PASS", 1) }, coldBoot = UsageCheck("PASS", 1)))
    }
    private fun removed() = ui.onNodeWithContentDescription("预装已移除  1 个  查看对应名单")
    private fun disabled() = ui.onNodeWithContentDescription("已停用  1 个  查看对应名单")
    private fun openSummary() = ui.onNodeWithText("已处理应用回溯").performScrollTo().performClick()
    private fun capture(name: String) {
        ui.waitForIdle()
        val image = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        java.io.File(ui.activity.cacheDir, name).outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; image.recycle()
    }
    @Test fun installedTalkBackCanFocusAndActivateTheRemovedCount() {
        val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        assumeTrue("Requires an explicitly enabled phone TalkBack session",androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("talkback")=="true")
        val automation=instrumentation.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val flow=flow();val before=flow.value
        try {
            val manager=ui.activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            ui.waitUntil(10000) { manager.isTouchExplorationEnabled && manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_SPOKEN).any { it.id.contains("com.google.android.marvin.talkback") } }
            automation.waitForIdle(1000,10000)
            val root=automation.rootInActiveWindow
            if(root?.packageName?.toString()?.endsWith("permissioncontroller")==true && root.findAccessibilityNodeInfosByText("Android 无障碍套件").isNotEmpty()) {
                // Dismiss TalkBack's first-run notification request without granting another permission.
                automation.injectInputEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_BACK),true)
                automation.injectInputEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_BACK),true)
                automation.waitForIdle(500,10000)
            }
            ui.runOnUiThread { flow.value=fixture(before) }
            openSummary()
            removed().performScrollTo();ui.waitForIdle()
            val label="预装已移除  1 个  查看对应名单"
            fun node():android.view.accessibility.AccessibilityNodeInfo? {
                val queue=java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
                automation.rootInActiveWindow?.let(queue::add)
                var visited=0
                while(queue.isNotEmpty() && visited++<512) {
                    val n=queue.removeFirst()
                    if(n.contentDescription?.toString()==label) {
                        // Compose exposes the description as a child of the actionable button.
                        var actionNode=n
                        while(!actionNode.isClickable)actionNode=actionNode.parent ?: return null
                        return actionNode
                    }
                    repeat(n.childCount) { index -> n.getChild(index)?.let(queue::add) }
                }
                return null
            }
            ui.waitUntil(10000) { node()!=null }
            assertTrue(node()!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
            ui.waitUntil(5000) { automation.rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)==node() }
            val focused=node()!!
            instrumentation.sendStatus(0,android.os.Bundle().apply {
                putString("accessibility_node", "window=${automation.rootInActiveWindow?.packageName} clickable=${focused.isClickable} enabled=${focused.isEnabled} actions=${focused.actionList} parent=${focused.parent?.actionList} busy=${flow.value.busy}")
            })
            val clicked=focused.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.sendStatus(0,android.os.Bundle().apply { putBoolean("accessibility_click_returned",clicked) })
            assertTrue(clicked)
            val screenshot=automation.takeScreenshot()
            java.io.File(ui.activity.cacheDir,"qa-talkback-after-action.png").outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) };screenshot.recycle()
            ui.onNodeWithText("已移除预装  1 个").performScrollTo().assertIsDisplayed();ui.onNodeWithText("移除应用").assertExists();ui.onNodeWithText("停用应用").assertDoesNotExist()
            capture("qa-talkback-removed.png")
            assertNull(AssistantViewModel::class.java.getDeclaredField("client").apply { isAccessible=true }.let { field ->
                var client:Any?=null;ui.activityRule.scenario.onActivity { client=field.get(ViewModelProvider(it)[AssistantViewModel::class.java]) };client
            })
            ui.onNodeWithText("返回电视").performClick()
        } finally { ui.runOnUiThread { flow.value=before } }
    }

    @Test fun homeShowsOnlyImplementedOutcomesInBothThemes() {
        val flow = flow(); val before = flow.value
        try {
            val update = home.quiet.mobile.release.ReleaseArtifact("fixture", "home.quiet.tv", "2.1.3", 1000, 21,
                emptyList(), emptyList(), 1, "a".repeat(64), "https://example.invalid/quiettv.apk", "standard", "standard", "test", 1)
            ui.runOnUiThread {
                flow.value = fixture(before).copy(preferences = before.preferences.copy(dark = true),
                    screenPower = ScreenPower.Awake, availableQuietTvUpdate = update)
            }
            ui.onNodeWithText("QuietTV 与守护").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("桌面配置与守护").assertExists()
            ui.onNodeWithText("广告观察").assertExists()
            ui.onNodeWithText("2 项").assertExists()
            ui.onNodeWithText("2.1.3 可用").assertExists()
            ui.onNodeWithText("CPU 占用率").assertDoesNotExist()
            capture("qa-outcomes-home-dark.png")
            ui.runOnUiThread { flow.value = flow.value.copy(preferences = flow.value.preferences.copy(dark = false)) }
            capture("qa-outcomes-home-light.png")
            ui.runOnUiThread { flow.value = flow.value.copy(availableQuietTvUpdate = null) }
            ui.onNodeWithText("升级 QuietTV").assertDoesNotExist()
            openSummary()
            removed().performScrollTo().assertIsEnabled(); disabled().assertIsEnabled()
            ui.onNodeWithText("详情").assertDoesNotExist(); ui.onNodeWithText("CPU 占用率").assertExists()
            ui.onNodeWithText("未采集处理前数据，不计算变化").assertExists()
            ui.onNodeWithText("+269").assertDoesNotExist()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun eachCountOpensOnlyItsOwnListAndDetailsReturnPreservesFilter() {
        val flow = flow(); val before = flow.value
        try {
            ui.runOnUiThread { flow.value = fixture(before) }; openSummary(); removed().performScrollTo().performClick()
            ui.onNodeWithText("已移除预装  1 个").assertIsDisplayed(); ui.onNodeWithText("移除应用").assertExists(); ui.onNodeWithText("停用应用").assertDoesNotExist()
            capture("qa-outcomes-removed.png")
            ui.onNodeWithText("移除应用").performClick()
            ui.onNodeWithText("fixture.app0").assertIsDisplayed()
            ui.onNodeWithText("读取应用详情").assertIsEnabled()
            ui.onNodeWithText("返回").performClick(); ui.onNodeWithText("已移除预装  1 个").assertExists()
            ui.onNodeWithText("返回电视").performClick(); openSummary(); disabled().performScrollTo().performClick()
            ui.onNodeWithText("已停用  1 个").assertIsDisplayed(); ui.onNodeWithText("停用应用").assertExists(); ui.onNodeWithText("移除应用").assertDoesNotExist()
            capture("qa-outcomes-disabled.png")
            ui.onNodeWithText("查看全部已处理").performClick(); ui.onNodeWithText("移除应用").assertExists()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun offlineCachedListAndDetailOfferConnectionWithoutEnablingRecovery() {
        val flow = flow(); val before = flow.value
        try {
            ui.runOnUiThread { flow.value = fixture(before) }; openSummary(); disabled().performScrollTo().performClick()
            ui.runOnUiThread { flow.value = flow.value.copy(device = null, connectionStatus = ConnectionStatus.Disconnected) }
            ui.onNodeWithText("已停用  1 个  上次核对").assertExists()
            ui.onNodeWithText("当前显示缓存名单，连接后核对应用状态。").assertExists()
            ui.onNodeWithText("停用应用").performClick(); ui.onNodeWithText("连接电视并核对").assertIsEnabled()
            ui.onNodeWithText("恢复原启用状态").assertDoesNotExist(); assertNull(flow.value.device)
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun outcomesAreHiddenUntilTheFinalCompletedResultEvenWhenHistoryExists() {
        val flow = flow(); val before = flow.value
        try {
            val done = fixture(before)
            val steps = listOf(
                done.copy(device = null, connectionStatus = ConnectionStatus.Disconnected),
                done.copy(installRead = false),
                done.copy(setup = null),
                done.copy(setup = done.setup!!.copy(configured = false)),
                done.copy(setup = done.setup!!.copy(checks = List(4) { UsageCheck() })),
                done.copy(busy = true, activeTask = "INSTALL_APK"),
                done.copy(setup = done.setup!!.copy(deviceKey = "other-device")))
            for (step in steps) {
                ui.runOnUiThread { flow.value = step }
                ui.onNodeWithText("QuietTV 与守护").assertDoesNotExist()
                ui.onNodeWithText("已处理应用回溯").assertDoesNotExist()
                ui.onNodeWithText("广告观察").assertDoesNotExist()
            }
            ui.runOnUiThread { flow.value = done }
            ui.onNodeWithText("已处理应用回溯").performScrollTo().assertIsEnabled()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun manualAdSaveUsesOnlyLocalStoreAndDoesNotChangeUsageCompletion() {
        val flow=flow();val before=flow.value
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity { model=ViewModelProvider(it)[AssistantViewModel::class.java] }
        val field=AssistantViewModel::class.java.getDeclaredField("adStore").apply {isAccessible=true};val previousStore=field.get(model)
        val db=androidx.room.Room.inMemoryDatabaseBuilder(ui.activity,home.quiet.mobile.data.AssistantDatabase::class.java).allowMainThreadQueries().build()
        try {
            val state=fixture(before).let { it.copy(device=it.device!!.copy(fingerprintHash="a".repeat(64)),adObservations=null) }
            state.records.forEach { db.assistantDao().insertTask(it) }
            val store=AdObservationStore(db.assistantDao());field.set(model,store)
            ui.runOnUiThread{flow.value=state}
            ui.onNodeWithText("广告观察").performScrollTo().performClick()
            ui.onNodeWithContentDescription("开机广告  待确认").performScrollTo().performClick();ui.onNode(hasText("未出现") and !hasText("开机广告") and !hasText("菜单广告")).performClick();ui.onNodeWithText("保存本次观察").performClick()
            ui.waitUntil(10000){!flow.value.busy && flow.value.adObservations?.boot?.result==AdResult.NOT_SEEN}
            ui.onNodeWithContentDescription("菜单广告  待确认").performScrollTo().performClick();ui.onNode(hasText("未出现") and !hasText("开机广告") and !hasText("菜单广告")).performClick();ui.onNodeWithText("保存本次观察").performClick()
            ui.waitUntil(10000){!flow.value.busy && flow.value.adObservations?.bothClear(state.adContext!!)==true}
            assertEquals(state.setup,flow.value.setup);assertTrue(flow.value.setup!!.complete)
            assertTrue(store.load(state.device!!.key,0)!!.bothClear(state.adContext!!));assertEquals(2,db.assistantDao().tasks().size)
            val client=AssistantViewModel::class.java.getDeclaredField("client").apply{isAccessible=true};assertNull(client.get(model))
            ui.onNodeWithContentDescription("菜单广告  未出现").performScrollTo();capture("qa-ad-home-full-dark.png")
            ui.runOnUiThread{flow.value=flow.value.copy(preferences=flow.value.preferences.copy(dark=false))};capture("qa-ad-home-full-light.png")
        } finally {field.set(model,previousStore);ui.runOnUiThread{flow.value=before};db.close()}
    }
    @Test fun restoringOrExternalEnableUpdatesCountAndListTogether() {
        val flow = flow(); val before = flow.value
        try {
            ui.runOnUiThread { flow.value = fixture(before) }; openSummary(); removed().performScrollTo().performClick()
            ui.runOnUiThread { flow.value = flow.value.copy(appChanges = flow.value.appChanges.map { if (it.action == "UNINSTALL") it.copy(status = "RESTORED") else it }) }
            ui.onNodeWithText("已移除预装  0 个").assertExists(); ui.onNodeWithText("暂无已移除预装应用").assertExists(); ui.onNodeWithText("移除应用").assertDoesNotExist()
            ui.onNodeWithText("返回电视").performClick()
            ui.runOnUiThread { flow.value = flow.value.copy(appOutcomeEvidence = flow.value.appOutcomeEvidence!!.let { e -> e.copy(observations = e.observations.map { it.copy(enabled = 1) }) }) }
            openSummary()
            ui.onNodeWithContentDescription("已停用  0 个  查看对应名单").performScrollTo().performClick()
            ui.onNodeWithText("暂无已停用应用").assertExists()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
    @Test fun rotationPreservesFilteredListAndDeviceSwitchClearsIt() {
        val flow = flow(); val before = flow.value
        try {
            ui.runOnUiThread { flow.value = fixture(before) }; openSummary(); removed().performScrollTo().performClick()
            ui.activityRule.scenario.recreate(); ui.waitForIdle(); ui.onNodeWithText("已移除预装  1 个").assertExists()
            ui.runOnUiThread { flow.value = flow.value.copy(device = flow.value.device!!.copy(key = "other-ui-device")) }
            ui.onNodeWithText("已移除预装  1 个").assertDoesNotExist(); ui.onNodeWithText("移除应用").assertDoesNotExist()
        } finally { ui.runOnUiThread { flow.value = before } }
    }
}
