package home.quiet.mobile

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.results.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run the two methods in separate instrumentation processes, with an app force-stop between them.
 * Uses a dedicated fixture database; never writes to the user's assistant.db or opens an ADB session. */
class PerformanceRecoveryTest {
    private val d=DeviceSnapshot("process-recovery-fixture","qa","fixture",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",1),1,true,"a".repeat(64))
    private fun database():AssistantDatabase {
        val token=InstrumentationRegistry.getArguments().getString("recoveryFixture")
        assumeTrue("Requires an explicit isolated fixture token",token!=null && token.matches(Regex("[a-z0-9-]{1,64}")))
        return Room.databaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,AssistantDatabase::class.java,"performance-recovery-$token.db").build()
    }
    private fun sample(value:Double)=PerformanceSample(1,29001,"00000000-0000-0000-0000-000000000000",PerformanceScene("CLASSIC","STATIC"),"fixture.home",7,
        listOf(DesktopProcess(42,10001,"fixture.home",123)),"fixture",PerformanceMetric(value,""),PerformanceMetric(500_000_000.0,""),PerformanceMetric(25_000_000.0,""),0)
    @Test fun seedInterruptedMeasurement() {
        val db=database()
        try {
            InstrumentationRegistry.getInstrumentation().sendStatus(0,android.os.Bundle().apply { putInt("fixture_process_pid",android.os.Process.myPid()) })
            val store=PerformanceStore(db.assistantDao());assertNull(store.load(d.key,d.user))
            val baseline=store.finish(store.begin(store.create(d),true),sample(40.0))
            val complete=store.finish(store.begin(baseline,false),sample(12.0))
            store.begin(complete,false)
            assertEquals("AFTER",store.load(d.key,d.user)!!.phase)
        } finally { db.close() }
    }
    @Test fun reopenAfterProcessStopPreservesBothSamplesAndMarksInterrupted() {
        val db=database()
        try {
            InstrumentationRegistry.getInstrumentation().sendStatus(0,android.os.Bundle().apply { putInt("fixture_process_pid",android.os.Process.myPid()) })
            val store=PerformanceStore(db.assistantDao());val before=store.load(d.key,d.user)!!
            assertEquals("AFTER",before.phase)
            val recovered=store.recovered(d.key,d.user)!!
            assertEquals("INTERRUPTED",recovered.phase);assertEquals(before.id,recovered.id)
            assertEquals(40.0,recovered.baseline!!.cpu.value!!,0.0);assertEquals(12.0,recovered.after!!.cpu.value!!,0.0)
            assertEquals(123L,recovered.after.processes.single().startTicks)
            assertEquals(recovered,PerformanceStore(db.assistantDao()).load(d.key,d.user))
            assertTrue(db.assistantDao().tasks().isEmpty());assertTrue(db.assistantDao().devices().isEmpty())
        } finally { db.close() }
    }
}
