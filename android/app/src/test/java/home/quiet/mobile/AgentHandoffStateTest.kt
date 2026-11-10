package home.quiet.mobile

import home.quiet.mobile.ai.*
import home.quiet.mobile.data.*
import home.quiet.mobile.task.executionSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AgentHandoffStateTest {
    private fun proposal()=AgentSession(id="session",deviceKey="target",user=10,config="model",skill=BuiltInSkill.Installation,
        question="继续安装",context="当前电视",history="[]",phase="WAITING_ACTION",pending=InstallToolCall("call",InstallTool.Install),waitRevision=7)
    private fun task()=TaskEntry().apply { id=42; kind="INSTALL_APK"; deviceKey="target"; androidUser=10; writeOperation=true; state="PREPARING" }
    private fun result(task:TaskEntry)=JSONObject().put("status",task.state).put("sent",task.sent).put("nextAction",task.executionSnapshot().nextAction)

    @Test fun everyLegacyPhaseAndItsPendingCallSurviveJsonWithoutMigration() {
        for(phase in listOf("PAUSED","RUNNING","WAITING_ACTION","WAITING_NATIVE","FINISHED")) {
            val original=proposal().copy(phase=phase,nativeTaskId=42,rounds=2)
            val restored=AgentSession.parse(original.json())
            assertEquals(phase,restored.phase); assertEquals("call",restored.pending!!.id)
            assertEquals(42L,restored.nativeTaskId); assertEquals(7L,restored.waitRevision)
            assertEquals(original.history,restored.history); assertEquals(original.deviceKey,restored.deviceKey)
        }
    }
    @Test fun unsupportedPhaseIsRetainedButCannotResumeOrClaimAnotherTask() {
        val restored=AgentSession.parse(proposal().copy(phase="FUTURE_PHASE").json())
        assertEquals("FUTURE_PHASE",restored.phase); assertEquals(AgentPhase.UNKNOWN,restored.stage)
        assertFalse(restored.canResume("target",10,"model",null,null))
        assertNull(restored.claimNative(task(),"call",7))
        assertThrows(IllegalArgumentException::class.java){restored.transition(AgentPhase.PAUSED)}
        assertEquals("FUTURE_PHASE",restored.phase)
    }
    @Test fun enteringWaitRequiresAnActualPendingCallAndLinkedTask() {
        assertThrows(IllegalArgumentException::class.java){proposal().copy(pending=null).transition(AgentPhase.WAITING_ACTION)}
        assertThrows(IllegalArgumentException::class.java){proposal().transition(AgentPhase.WAITING_NATIVE)}
        assertThrows(IllegalArgumentException::class.java){proposal().copy(phase="FINISHED").transition(AgentPhase.RUNNING)}
        assertFalse(proposal().copy(phase="FINISHED").canResume("target",10,"model",null,null))
    }
    @Test fun claimingPinsTheOriginalCallRevisionDeviceUserAndNativeKind() {
        val proposal=proposal();val task=task()
        assertNull(proposal.claimNative(task,"old-call",7)); assertNull(proposal.claimNative(task,"call",8))
        task.deviceKey="other";assertNull(proposal.claimNative(task,"call",7));task.deviceKey="target"
        task.androidUser=0;assertNull(proposal.claimNative(task,"call",7));task.androidUser=10
        task.kind="CONFIGURE_HOME";assertNull(proposal.claimNative(task,"call",7));task.kind="INSTALL_APK"
        val waiting=proposal.claimNative(task,"call",7)!!
        assertEquals(AgentPhase.WAITING_NATIVE,waiting.stage);assertEquals(42L,waiting.nativeTaskId)
        assertNull(waiting.claimNative(task,"call",7)); task.id=43;assertNull(waiting.claimNative(task,"call",7))
    }
    @Test fun recheckingAfterPersistenceCannotUndoAPauseDuringTheWrite() {
        val original=proposal();val task=task()
        val storedBeforePause=original.claimNative(task,"call",7)!!
        assertEquals(AgentPhase.WAITING_NATIVE,storedBeforePause.stage)
        val current=original.transition(AgentPhase.PAUSED,"用户暂停")
        val published=current.claimNative(task,"call",7)!!
        assertEquals(AgentPhase.PAUSED,published.stage);assertEquals(42L,published.nativeTaskId)
        assertEquals("READ_BACK_NATIVE",published.nextAction)
    }
    @Test fun onlyTheMatchingFinishedReceiptConsumesThePendingCall() {
        val task=task();val waiting=proposal().claimNative(task,"call",7)!!
        assertNull(waiting.completeNative(task,result(task)))
        task.state="COMPLETED";task.sent=true;task.id=43;assertNull(waiting.completeNative(task,result(task)));task.id=42
        task.androidUser=0;assertNull(waiting.completeNative(task,result(task)));task.androidUser=10
        task.deviceKey="other";assertNull(waiting.completeNative(task,result(task)));task.deviceKey="target"
        val completed=waiting.completeNative(task,result(task))!!
        assertEquals(AgentPhase.PAUSED,completed.stage);assertNull(completed.pending);assertEquals(-1L,completed.nativeTaskId)
        val history=JSONArray(completed.history)
        assertEquals(1,history.length());assertEquals("call",history.getJSONObject(0).getString("tool_call_id"))
        assertEquals("COMPLETED",JSONObject(history.getJSONObject(0).getString("content")).getString("status"))
        assertNull(completed.completeNative(task,result(task)))
    }
    @Test fun unknownSentResultsRemainReadbackInstructionsAndDoNotBecomeSuccess() {
        val task=task();val stopped=proposal().claimNative(task,"call",7)!!.transition(AgentPhase.PAUSED)
        task.sent=true;task.state="UNKNOWN"
        val completed=stopped.completeNative(task,result(task))!!
        assertEquals(AgentPhase.PAUSED,completed.stage)
        val content=JSONObject(JSONArray(completed.history).getJSONObject(0).getString("content"))
        assertEquals("UNKNOWN",content.getString("status"));assertEquals("READ_BACK",content.getString("nextAction"))
    }
    @Test fun aNewTaskOrClearedConfirmationCannotClaimAnOldHandoff() {
        assertNull(proposal().copy(pending=null).claimNative(task(),"call",7))
        val unlinked=task().apply{id=-1;state="COMPLETED"}
        assertNull(proposal().transition(AgentPhase.PAUSED).completeNative(unlinked,result(unlinked)))
        val task=task();val waiting=proposal().claimNative(task,"call",7)!!
        task.kind="RESTORE_HOME";task.state="COMPLETED";assertNull(waiting.completeNative(task,result(task)))
        assertEquals("[]",waiting.history);assertNotNull(waiting.pending)
    }
}
