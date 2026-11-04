package home.quiet.mobile

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import home.quiet.mobile.ai.*
import home.quiet.mobile.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AgentJournalTest {
    @Test fun startingAnotherTaskRetainsThePreviousResearchEvidence() {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),AssistantDatabase::class.java).build()
        try {
            val dao=db.assistantDao()
            fun save(id:String,body:String) {
                dao.saveAgentCheckpoint(SavedItem().apply{key="agent-session:fixture";kind="AGENT_SESSION";json=body;updatedAt=1},
                    SavedItem().apply{key="agent-history:$id";kind="AGENT_HISTORY";json=body;updatedAt=1})
            }
            save("first","first evidence");save("second","second evidence")
            assertEquals("second evidence",dao.item("agent-session:fixture").json)
            assertEquals("first evidence",dao.item("agent-history:first").json)
            assertEquals(2,dao.items("AGENT_HISTORY").size)
        } finally {db.close()}
    }
    @Test fun processDeathRetainsPendingConfirmationAndNativeUnknownResultWithoutResending() {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),AssistantDatabase::class.java).build()
        try {
            val dao=db.assistantDao()
            val id=dao.insertTask(TaskEntry().apply{kind="CONFIGURE_HOME";deviceKey="fixture";androidUser=10;sent=true;writeOperation=true;state="RUNNING"})
            val pending=InstallTools.parse("confirm1","propose_desktop_route","{\"route\":\"standard_home\",\"reason\":\"现场能力已读取\",\"sources\":[]}")
            val session=AgentSession(deviceKey="fixture",user=10,config="model",skill=BuiltInSkill.Desktop,question="接管",context="现场",history="[]",
                phase="WAITING_NATIVE",pending=pending,nativeTaskId=id,waitRevision=7)
            dao.saveItem(SavedItem().apply{key="agent-session:fixture";kind="AGENT_SESSION";json=session.json();updatedAt=1})
            dao.recoverInterrupted(2)
            val recovered=AgentSession.parse(dao.item("agent-session:fixture").json)
            assertEquals(id,recovered.nativeTaskId);assertEquals("confirm1",recovered.pending!!.id)
            assertEquals("UNKNOWN",dao.task(id).state);assertEquals(1,dao.tasks().size)
            assertTrue(recovered.acceptsNative("CONFIGURE_HOME"));assertFalse(recovered.acceptsNative("INSTALL_APK"))
            assertTrue(recovered.canResume("fixture",10,"model",null,null));assertFalse(recovered.canResume("fixture",0,"model",null,null))
        } finally {db.close()}
    }
    @Test fun toolArgumentsCannotChooseAnotherTelevisionOrInjectCommands() {
        for(args in listOf("{\"device\":\"other\"}","{\"command\":\"pm disable-user anything\"}"))
            assertTrue(runCatching{InstallTools.parse("one","configure_desktop",args)}.isFailure)
        assertTrue(runCatching{InstallTools.parse("one","search_web","{\"query\":7}")}.isFailure)
        assertTrue(runCatching{InstallTools.parse("one","propose_desktop_route","{\"route\":\"arbitrary_shell\",\"reason\":\"test\",\"sources\":[]}")}.isFailure)
        val parsed=InstallTools.parse("one","search_web","{\"query\":\"Android HOME\"}")
        assertEquals("Android HOME",JSONObject(parsed.arguments).getString("query"))
    }
}
