package home.quiet.mobile

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.data.*
import home.quiet.mobile.results.*
import home.quiet.mobile.adb.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AdObservationStoreTest {
    private inline fun <T> database(block:(AssistantDao)->T):T {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,AssistantDatabase::class.java).allowMainThreadQueries().build()
        return try { block(db.assistantDao()) } finally { db.close() }
    }
    private val context=AdContext("fixture-ads","a".repeat(64),0,"revision",0)
    @Test fun fourStatesRoundTripAndOnlyExplicitResultsAreSaved()=database { dao ->
        val store=AdObservationStore(dao);assertNull(store.load(context.deviceKey,0));assertTrue(dao.tasks().isEmpty())
        AdResult.entries.forEach { result -> val next=store.record(context,AdKind.BOOT,result,100)
            assertEquals(next,AdObservationStore.parse(AdObservationStore.json(next)));assertEquals(result,store.load(context.deviceKey,0)!!.boot.result)
            assertEquals(AdResult.PENDING,next.menu.result)
        };assertTrue(dao.tasks().isEmpty())
    }
    @Test fun twoIndependentUpdatesSurviveRecreationAndResetOnlyOne()=database { dao ->
        val store=AdObservationStore(dao);store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100);store.record(context,AdKind.MENU,AdResult.NOT_SEEN,200)
        val loaded=AdObservationStore(dao).load(context.deviceKey,0)!!;assertTrue(loaded.bothClear(context));assertEquals(100,loaded.boot.at);assertEquals(200,loaded.menu.at)
        store.record(context,AdKind.MENU,AdResult.PENDING,300);val reset=store.load(context.deviceKey,0)!!;assertFalse(reset.bothClear(context));assertEquals(0,reset.menu.at);assertEquals(loaded.boot,reset.boot)
    }
    @Test fun userDeviceAndFirmwareStayIsolated()=database { dao ->
        val store=AdObservationStore(dao);store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100)
        assertNull(store.load("other",0));assertNull(store.load(context.deviceKey,10))
        store.record(context.copy(user=10),AdKind.MENU,AdResult.SEEN,200);assertEquals(AdResult.PENDING,store.load(context.deviceKey,0)!!.menu.result)
        try {store.record(context.copy(fingerprintHash="b".repeat(64)),AdKind.MENU,AdResult.NOT_SEEN,300);fail()}catch(_:IllegalArgumentException){}
        assertEquals(AdResult.PENDING,store.load(context.deviceKey,0)!!.menu.result)
    }
    @Test fun laterSentInstallationRejectsOldApprovalAndProjectionMatchesDao()=database { dao ->
        val store=AdObservationStore(dao);val old=store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100)
        val id=dao.insertTask(TaskEntry().apply {deviceKey=context.deviceKey;androidUser=0;kind="INSTALL_APK";sent=true;writeOperation=true;state="UNKNOWN"})
        assertEquals(id,dao.latestAdChange(context.deviceKey,0));assertEquals(id,latestAdChange(dao.tasks(),context.deviceKey,0))
        try{store.record(context,AdKind.MENU,AdResult.NOT_SEEN,200);fail()}catch(_:IllegalStateException){}
        assertEquals(old,store.load(context.deviceKey,0));val next=store.record(context.copy(changeTaskId=id),AdKind.MENU,AdResult.NOT_SEEN,300)
        assertFalse(next.bothClear(context.copy(changeTaskId=id)));assertEquals(old.boot,next.boot)
    }
    @Test fun corruptAndUnknownSourcesNeverTurnIntoChecksOrGetOverwritten()=database { dao ->
        val store=AdObservationStore(dao);val good=store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100)
        val j=JSONObject(AdObservationStore.json(good));j.getJSONObject("boot").put("source","AUTOMATIC");val raw=j.toString()
        dao.saveItem(SavedItem().apply {key=AdObservationStore.key(context.deviceKey,0);kind="AD_OBSERVATIONS";json=raw})
        assertNull(store.load(context.deviceKey,0));try{store.record(context,AdKind.MENU,AdResult.NOT_SEEN,200);fail()}catch(_:IllegalStateException){}
        assertEquals(raw,dao.item(AdObservationStore.key(context.deviceKey,0))!!.json)
    }
    @Test fun moreThanHundredItemsAndRemovedProfileKeepObservations()=database { dao ->
        val store=AdObservationStore(dao);val saved=store.record(context,AdKind.MENU,AdResult.UNOBSERVABLE,100)
        repeat(150) { n ->dao.saveItem(SavedItem().apply {key="fixture-$n";kind="OTHER";updatedAt=Long.MAX_VALUE-n}) }
        dao.saveDevice(DeviceEntry().apply {identityKey=context.deviceKey});dao.forgetDevice(context.deviceKey)
        assertEquals(saved,store.load(context.deviceKey,0))
    }
    @Test fun newPerformanceComparisonDoesNotResetObservationsOrRewriteSchemaOneReports()=database { dao ->
        val store=AdObservationStore(dao);val saved=store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100)
        val d=DeviceSnapshot(context.deviceKey,"qa","fixture",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",1),1,true,context.fingerprintHash)
        val performance=PerformanceStore(dao);val first=performance.create(d);val raw=dao.item(PerformanceStore.reportKey(first.id))!!.json
        performance.create(d);assertEquals(saved,store.load(context.deviceKey,0));assertEquals(raw,dao.item(PerformanceStore.reportKey(first.id))!!.json)
    }
    @Test fun configurationRevisionLeavesOldObservationAvailableWithoutClearConclusion()=database { dao ->
        val store=AdObservationStore(dao);store.record(context,AdKind.BOOT,AdResult.NOT_SEEN,100);store.record(context,AdKind.MENU,AdResult.NOT_SEEN,200)
        val old=store.load(context.deviceKey,0)!!;assertTrue(old.bothClear(context));assertFalse(old.bothClear(context.copy(setupRevision="new")))
        assertEquals(old,AdObservationStore(dao).load(context.deviceKey,0))
    }
}
