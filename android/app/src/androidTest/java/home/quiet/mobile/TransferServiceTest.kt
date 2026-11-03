package home.quiet.mobile

import android.content.Intent
import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import home.quiet.mobile.task.ForegroundTransfer
import home.quiet.mobile.task.TransferService
import home.quiet.mobile.task.NotificationConfirmation
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TransferServiceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun notificationPayloadCanOnlyBeConsumedOnceWithoutChangingItsLaunchAction() {
        val intent = NotificationConfirmation.intent(ui.activity, NotificationConfirmation.STOP_TASK, "old-task")
        assertNotNull(NotificationConfirmation.consume(intent))
        assertNull(NotificationConfirmation.consume(intent))
        assertNull(NotificationConfirmation.from(intent))
        assertEquals(NotificationConfirmation.STOP_TASK, intent.action)
    }
    @Test fun notificationStopOpensConfirmationAndCannotDirectlyStopTheTask() {
        val app = ui.activity.application as QuietApplication
        val stopped = AtomicBoolean(false)
        val transfer = ForegroundTransfer("手机传输生命周期检查") { stopped.set(true) }
        try {
            ui.runOnUiThread {
                app.foregroundTransfer = transfer
                app.startForegroundService(Intent(app, TransferService::class.java).putExtra("task", transfer.id))
            }
            ui.waitUntil(5000) { transfer.ready.isCompleted }
            runBlocking { transfer.ready.await() }
            ui.runOnUiThread { app.startService(Intent(app, TransferService::class.java).setAction("STOP").putExtra("task", "old-task")) }
            assertFalse(stopped.get())
            ui.runOnUiThread { app.startService(Intent(app, TransferService::class.java).setAction("STOP").putExtra("task", transfer.id)) }
            ui.waitForIdle()
            assertFalse(stopped.get())
            val notification = app.getSystemService(NotificationManager::class.java).activeNotifications.single { it.id == 41 }.notification
            assertTrue(notification.actions.single().actionIntent.isActivity)
            ui.runOnUiThread { transfer.stop() }
            assertTrue(stopped.get())
        } finally { ui.runOnUiThread { app.foregroundTransfer = null; app.stopService(Intent(app, TransferService::class.java)) } }
    }
}
