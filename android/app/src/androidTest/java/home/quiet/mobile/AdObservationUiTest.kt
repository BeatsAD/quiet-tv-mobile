package home.quiet.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.results.*
import home.quiet.mobile.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Standalone UI plus memory Room. Never opens the user's ViewModel or television client. */
class AdObservationUiTest {
    @get:Rule val ui=createComposeRule()
    private val context=AdContext("fixture-ui-ads","a".repeat(64),0,"revision",0)
    private var observations by mutableStateOf<AdObservations?>(null)
    private var current by mutableStateOf<AdContext?>(context)
    private var kind by mutableStateOf<AdKind?>(null)
    private var dark by mutableStateOf(true)
    private fun content(save:(AdKind,AdResult)->Unit={_,_->}) {
        ui.setContent { MaterialTheme { CompositionLocalProvider(LocalPrototypeColors provides prototypeColors(dark)) {
            Column(Modifier.fillMaxSize().background(prototypeColors(dark).background).verticalScroll(rememberScrollState()).padding(16.dp)) { HomeAdObservations(current,observations,false,{kind=it}) }
            kind?.let { k ->AdObservationSheet(k,context,current,"受控电视",observations,false,null,{save(k,it);kind=null},{kind=null}) }
        } } }
    }
    private fun hasCheck(kind:AdKind)=ui.onAllNodesWithContentDescription("${kind.title}  本次观察未出现",useUnmergedTree=true)
    private fun clearRecords()=AdObservations(context.deviceKey,context.fingerprintHash,0,AdObservation(AdResult.NOT_SEEN,100,context.setupRevision,0),AdObservation(AdResult.NOT_SEEN,200,context.setupRevision,0))
    private fun capture(name:String) {ui.waitForIdle();val instrumentation=InstrumentationRegistry.getInstrumentation();val bitmap=instrumentation.uiAutomation.takeScreenshot();java.io.File(instrumentation.targetContext.cacheDir,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()}
    @Test fun defaultAndSingleConfirmationHaveNoGreenChecksThenBothAppearInBothThemes() {
        content();hasCheck(AdKind.BOOT).assertCountEquals(0);hasCheck(AdKind.MENU).assertCountEquals(0)
        ui.runOnUiThread{observations=clearRecords().copy(menu=AdObservation())};hasCheck(AdKind.BOOT).assertCountEquals(0)
        ui.runOnUiThread{observations=clearRecords()};hasCheck(AdKind.BOOT).assertCountEquals(1);hasCheck(AdKind.MENU).assertCountEquals(1);capture("qa-ad-clear-dark.png")
        ui.runOnUiThread{dark=false};hasCheck(AdKind.MENU).assertCountEquals(1);capture("qa-ad-clear-light.png")
    }
    @Test fun staleRevisionOrWrongTargetKeepsOldStatusWithoutChecks() {
        observations=clearRecords();content();ui.runOnUiThread{current=context.copy(setupRevision="new")}
        hasCheck(AdKind.BOOT).assertCountEquals(0);ui.onAllNodesWithText("上次观察",substring=true).assertCountEquals(2)
        ui.runOnUiThread{current=context.copy(user=10)};ui.onAllNodesWithText("待确认").assertCountEquals(2);hasCheck(AdKind.MENU).assertCountEquals(0)
    }
    @Test fun choicesNeedExplicitSaveAndCancelDoesNotChangePersistentValue() {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,AssistantDatabase::class.java).allowMainThreadQueries().build()
        try {val store=AdObservationStore(db.assistantDao());content { k,v ->observations=store.record(context,k,v,100) }
            ui.onNodeWithContentDescription("开机广告  待确认").performClick();ui.onNodeWithText("保存本次观察").assertIsNotEnabled()
            ui.onNodeWithText("未出现").performClick();ui.onNodeWithText("取消").performClick();assertNull(store.load(context.deviceKey,0))
            ui.onNodeWithContentDescription("菜单广告  待确认").performClick();ui.onNodeWithText("出现过").performClick();capture("qa-ad-record-sheet.png");ui.onNodeWithText("保存本次观察").performClick()
            assertEquals(AdResult.SEEN,store.load(context.deviceKey,0)!!.menu.result);assertEquals(AdResult.PENDING,observations!!.boot.result)
        } finally {db.close()}
    }
    @Test fun changingContextWhileSheetOpenRejectsSavingToOldTarget() {
        var saved=false;content {_,_->saved=true};ui.onNodeWithContentDescription("开机广告  待确认").performClick();ui.onNodeWithText("未出现").performClick()
        ui.runOnUiThread{current=context.copy(changeTaskId=1)};ui.onNodeWithText("保存本次观察").assertIsNotEnabled();assertFalse(saved)
        ui.onNodeWithText("取消").performClick();assertNull(observations)
    }
}
