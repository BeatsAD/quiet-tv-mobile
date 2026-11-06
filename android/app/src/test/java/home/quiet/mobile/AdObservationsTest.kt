package home.quiet.mobile

import home.quiet.mobile.results.*
import home.quiet.mobile.data.TaskEntry
import org.junit.Assert.*
import org.junit.Test

class AdObservationsTest {
    private val context=AdContext("fixture","a".repeat(64),0,"revision",7)
    private fun entry(result:AdResult)=AdObservation(result,100,"revision",7)
    private fun records(a:AdResult=AdResult.NOT_SEEN,b:AdResult=AdResult.NOT_SEEN)=AdObservations(context.deviceKey,context.fingerprintHash,0,entry(a),entry(b))
    @Test fun allSixteenCombinationsOnlyShowTwoChecksForTwoConfirmedClearResults() {
        AdResult.entries.forEach { a -> AdResult.entries.forEach { b -> assertEquals(a==AdResult.NOT_SEEN && b==AdResult.NOT_SEEN,records(a,b).bothClear(context)) } }
        assertFalse(AdObservations(context.deviceKey,context.fingerprintHash,0).bothClear(context))
    }
    @Test fun oldRevisionOrNewRelevantTaskMakesPriorObservationOld() {
        val a=records();assertFalse(a.bothClear(context.copy(setupRevision="new")));assertFalse(a.bothClear(context.copy(changeTaskId=8)))
        assertFalse(a.copy(menu=a.menu.copy(setupRevision="old")).bothClear(context));assertEquals(AdResult.NOT_SEEN,a.menu.result)
    }
    @Test fun deviceFirmwareAndUserCannotShareResults() {
        val a=records();assertFalse(a.bothClear(context.copy(deviceKey="other")));assertFalse(a.bothClear(context.copy(fingerprintHash="b".repeat(64))));assertFalse(a.bothClear(context.copy(user=10)))
    }
    @Test fun noTimestampOrPendingResetNeverCountsAsConfirmed() {
        val a=records();assertFalse(a.copy(boot=a.boot.copy(at=0)).bothClear(context));assertFalse(a.with(AdKind.MENU,AdObservation()).bothClear(context));assertEquals(a.boot,a.with(AdKind.MENU,AdObservation()).boot)
    }
    @Test fun fullTaskHistoryOnlyRelevantSentTargetChangesInvalidateObservation() {
        val tasks=(1L..160).map { n ->TaskEntry().apply {id=n;deviceKey="fixture";androidUser=0;kind="SCREENSHOT";sent=false} }.toMutableList()
        fun task(idValue:Long,kindValue:String,key:String="fixture",user:Int=0,sentValue:Boolean=true)=TaskEntry().apply {id=idValue;deviceKey=key;androidUser=user;kind=kindValue;sent=sentValue;writeOperation=true}
        tasks+=task(8,"INSTALL_APK");tasks+=task(9,"CONFIGURE_HOME",sentValue=false);tasks+=task(10,"PACKAGE_ACTION",key="other");tasks+=task(11,"RESTORE_HOME",user=10);tasks+=task(12,"LIST_APPS")
        assertEquals(8,latestAdChange(tasks,"fixture",0));assertEquals(11,latestAdChange(tasks,"fixture",10))
        tasks+=task(13,"TAKEOVER_HOME").apply {state="UNKNOWN"};assertEquals(13,latestAdChange(tasks,"fixture",0))
    }
    @Test fun everyConfigurationChangingKindIsIncludedButPerformanceAndReadingAreNot() {
        listOf("INSTALL_APK","CONFIGURE_HOME","RESTORE_HOME","TAKEOVER_HOME","RESTORE_TAKEOVER","PACKAGE_ACTION","APPLY_PERSONAL").forEach { kind ->
            val task=TaskEntry().apply{id=1;deviceKey="fixture";androidUser=0;this.kind=kind;sent=true;writeOperation=true};assertEquals(1,latestAdChange(listOf(task),"fixture",0))
        }
        listOf("MEASURE_PERFORMANCE","READ_SETUP","SCREENSHOT","NEW_COMPARISON").forEach { kind ->val task=TaskEntry().apply{id=1;deviceKey="fixture";this.kind=kind;sent=true;writeOperation=true};assertEquals(0,latestAdChange(listOf(task),"fixture",0))}
    }
}
