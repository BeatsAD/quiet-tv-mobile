package home.quiet.mobile

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import home.quiet.mobile.data.*
import org.junit.Assert.*
import org.junit.Test

class HomeLedgerTest {
    @Test fun unresolvedDesktopWritesStayBoundToIdentityAndUserRegardlessOfHistoryDisplay() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(context,AssistantDatabase::class.java).build()
        try {
            val dao=db.assistantDao()
            val pending=TaskEntry().apply{deviceKey="target";androidUser=10;kind="INSTALL_APK";state="UNKNOWN";writeOperation=true;sent=true}
            val id=dao.insertTask(pending)
            repeat(110){dao.insertTask(TaskEntry().apply{deviceKey="target";androidUser=10;kind="READ_SETUP";state="COMPLETED"})}
            assertFalse(dao.tasks().take(100).any{it.id==id})
            assertEquals(id,dao.pendingDesktopWrites("target",10).single().id)
            assertTrue(dao.pendingDesktopWrites("other",10).isEmpty())
            assertTrue(dao.pendingDesktopWrites("target",0).isEmpty())
            dao.updateTask(id,"COMPLETED","已读回",true,"target",1)
            assertTrue(dao.pendingDesktopWrites("target",10).isEmpty())
            val open=dao.insertTask(TaskEntry().apply{deviceKey="target";androidUser=10;kind="OPEN_QUIETTV";state="UNKNOWN";writeOperation=true;sent=true})
            assertEquals(open,dao.pendingDesktopWrites("target",10).single().id)
            assertTrue(dao.pendingDesktopWrites("target",0).isEmpty())
        } finally {db.close()}
    }
}
