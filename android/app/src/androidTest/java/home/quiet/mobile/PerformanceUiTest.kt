package home.quiet.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.adb.*
import home.quiet.mobile.data.DeviceEntry
import home.quiet.mobile.results.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Memory-only television state, no client/transport and no modification to user records. */
class PerformanceUiTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Suppress("UNCHECKED_CAST") private fun flow():MutableStateFlow<AssistantState> {
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity { model=ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000){model.state.value.ready};check(model.state.value.device==null && !model.state.value.busy)
        return AssistantViewModel::class.java.getDeclaredField("mutable").let { it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState> }
    }
    private fun sample(cpu:Double,available:Double,pss:Double)=PerformanceSample(1,29001,"00000000-0000-0000-0000-000000000000",PerformanceScene("CLASSIC","STATIC"),"home.quiet.tv",7,emptyList(),"fixture",PerformanceMetric(cpu,""),PerformanceMetric(available,""),PerformanceMetric(pss,""),0)
    private fun fixture(s:AssistantState):AssistantState {
        val d=DeviceSnapshot("performance-ui-only","qa","受控电视",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",1),1,true,"a".repeat(64))
        return s.copy(device=d,selectedDevice=DeviceEntry().apply { identityKey=d.key;model=d.model;androidUser="0" },busy=false,error=null,installRead=true,
            appChanges=emptyList(),appChangesIncomplete=0,appOutcomeEvidence=null,records=emptyList(),activeTask=null,
            setup=DesktopSetup(d.key,"home.quiet.tv",7,"fixture","vendor/.Home","home.quiet.tv/.HomeActivity","home.quiet.tv/.HomeActivity",true,List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1)),
            performanceReport=PerformanceReport("00000000-0000-0000-0000-000000000000",d.key,d.fingerprintHash,0,1,sample(20.0,500_000_000.0,25_000_000.0),sample(30.0,400_000_000.0,23_000_000.0)))
    }
    private fun capture(name:String) { ui.waitForIdle();val image=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot();java.io.File(ui.activity.cacheDir,name).outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) };image.recycle() }
    @Test fun bothThemesShowMeasuredValuesAndTrueWorseDirection() {
        val f=flow();val before=f.value
        try { ui.runOnUiThread{f.value=fixture(before)}
            ui.onNodeWithText("CPU 占用率").performScrollTo().assertIsDisplayed();ui.onNodeWithText("增加 10.0 个百分点").assertExists();ui.onNodeWithText("减少 100.0 MB").assertExists();ui.onNodeWithText("减少 2.0 MB").assertExists()
            ui.onNodeWithText("重新测量").performScrollTo();capture("qa-performance-home-dark.png")
            ui.runOnUiThread{f.value=f.value.copy(preferences=f.value.preferences.copy(dark=false))};capture("qa-performance-home-light.png")
        } finally {ui.runOnUiThread{f.value=before}}
    }
    @Test fun missingBaselineAndSceneMismatchNeverDisplayDelta() {
        val f=flow();val before=f.value
        try {ui.runOnUiThread{val s=fixture(before);f.value=s.copy(performanceReport=s.performanceReport!!.copy(baseline=null))}
            ui.onNodeWithText("未采集处理前数据，不计算变化").assertExists();ui.onNodeWithText("增加 10.0 个百分点").assertDoesNotExist()
            ui.runOnUiThread{val s=fixture(before);f.value=s.copy(performanceReport=s.performanceReport!!.copy(after=s.performanceReport.after!!.copy(scene=PerformanceScene("CLASSIC","DYNAMIC"))))}
            ui.onNodeWithText("条件不同，无法直接比较").assertExists();ui.onNodeWithText("增加 10.0 个百分点").assertDoesNotExist()
        } finally {ui.runOnUiThread{f.value=before}}
    }
    @Test fun sheetRequiresSceneConfirmationAndShowsInterruptedCachedData() {
        val f=flow();val before=f.value
        try {ui.runOnUiThread{val s=fixture(before);f.value=s.copy(performanceReport=s.performanceReport!!.copy(phase="INTERRUPTED",message="测量已中断，原数据保留"))}
            ui.onNodeWithText("重新测量").performScrollTo().performClick()
            ui.onNodeWithText("重新测量处理后数据").performScrollTo().assertIsNotEnabled()
            ui.onNodeWithContentDescription("已确认场景，电视停在桌面且未播放视频").performScrollTo().performClick()
            ui.onNodeWithText("重新测量处理后数据").assertIsEnabled()
            ui.onNodeWithText("测量已中断，原数据保留").assertExists();capture("qa-performance-sheet.png")
            ui.onNodeWithText("返回").performClick()
        } finally {ui.runOnUiThread{f.value=before}}
    }
    @Test fun currentTargetAndFinalCompletionGateHideOtherReports() {
        val f=flow();val before=f.value
        try {ui.runOnUiThread{f.value=fixture(before)};ui.onNodeWithText("30.0%").assertExists()
            ui.runOnUiThread{f.value=f.value.copy(performanceReport=f.value.performanceReport!!.copy(user=10))};ui.onNodeWithText("30.0%").assertDoesNotExist()
            ui.runOnUiThread{val s=fixture(before);f.value=s.copy(setup=s.setup!!.copy(configured=false))};ui.onNodeWithText("CPU 占用率").assertDoesNotExist()
            ui.runOnUiThread{f.value=fixture(before).copy(device=null,installRead=false)};ui.onNodeWithText("CPU 占用率").assertDoesNotExist()
        } finally {ui.runOnUiThread{f.value=before}}
    }
    @Test fun reconnectReturnsToMeasurementAndRetainsSceneWithoutStartingCollection() {
        val f=flow();val before=f.value
        try {ui.runOnUiThread{f.value=fixture(before)}
            val d=f.value.device!!
            ui.onNodeWithText("重新测量").performScrollTo().performClick()
            ui.onNodeWithText("动态壁纸").performScrollTo().performClick()
            ui.runOnUiThread{f.value=f.value.copy(device=null,connectionStatus=ConnectionStatus.Disconnected)}
            ui.onNodeWithText("连接电视后测量").performScrollTo().performClick()
            ui.onNodeWithText("电视 IP 地址").assertExists()
            ui.runOnUiThread{f.value=f.value.copy(device=d,connectionStatus=ConnectionStatus.Connected)}
            ui.onNodeWithText("动态壁纸").assertIsSelected()
            ui.onNodeWithText("重新测量处理后数据").assertIsNotEnabled()
            assertFalse(f.value.busy);assertNull(f.value.activeTask)
            ui.onNodeWithText("返回").performClick()
        } finally {ui.runOnUiThread{f.value=before}}
    }
    @Test fun delayedNewComparisonCannotClearOrOverwriteANewerConnectionTask() {
        val f=flow();val before=f.value
        lateinit var model:AssistantViewModel
        ui.activityRule.scenario.onActivity { model=ViewModelProvider(it)[AssistantViewModel::class.java] }
        val field=AssistantViewModel::class.java.getDeclaredField("performanceStore").apply { isAccessible=true }
        val original=field.get(model)
        val db=Room.inMemoryDatabaseBuilder(ui.activity,AssistantDatabase::class.java).build()
        val pool=Executors.newSingleThreadExecutor();val entered=CountDownLatch(1);val release=CountDownLatch(1)
        var job:Job?=null
        try {
            val lock=pool.submit { db.runInTransaction { entered.countDown();check(release.await(10,TimeUnit.SECONDS)) } }
            assertTrue(entered.await(10,TimeUnit.SECONDS))
            ui.runOnUiThread {
                field.set(model,PerformanceStore(db.assistantDao()));f.value=fixture(before)
                val oldJobs=model.viewModelScope.coroutineContext[Job]!!.children.toSet()
                model.newPerformanceComparison()
                job=model.viewModelScope.coroutineContext[Job]!!.children.single { it !in oldJobs }
                assertEquals("NEW_COMPARISON",f.value.activeTask)
                model.disconnect()
                f.value=f.value.copy(device=fixture(before).device,busy=true,activeTask="CONNECT",error="新任务状态",operationRevision=f.value.operationRevision+1)
            }
            release.countDown();lock.get(10,TimeUnit.SECONDS)
            runBlocking { withTimeout(10000) { job!!.join() } }
            assertTrue(f.value.busy);assertEquals("CONNECT",f.value.activeTask);assertEquals("新任务状态",f.value.error)
            assertEquals(fixture(before).performanceReport,f.value.performanceReport)
            assertNotNull(PerformanceStore(db.assistantDao()).load(fixture(before).device!!.key,0))
        } finally {
            release.countDown();runBlocking { withTimeout(10000) { job?.join() } }
            ui.runOnUiThread { field.set(model,original);f.value=before }
            pool.shutdownNow();db.close()
        }
    }
}
