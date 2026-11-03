package home.quiet.mobile.task

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import home.quiet.mobile.MainActivity
import home.quiet.mobile.QuietApplication
import home.quiet.mobile.R
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred

class ForegroundTransfer(val title: String, val stop: () -> Unit) {
    val id: String = UUID.randomUUID().toString()
    val ready = CompletableDeferred<Unit>()
}

/** A user-started transfer only. Never restarts a write after process death. */
class TransferService : Service() {
    private val app get() = application as QuietApplication
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val transfer = app.foregroundTransfer
        if (transfer == null) { stopSelf(startId); return START_NOT_STICKY }
        if (intent?.getStringExtra("task") != transfer.id) return START_NOT_STICKY
        if (intent.action == "STOP") { transfer.stop(); stopSelf(); return START_NOT_STICKY }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("active_transfer", "正在执行的任务", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction("STOP").putExtra("task", transfer.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = Notification.Builder(this, "active_transfer").setSmallIcon(R.drawable.qt_link2).setContentTitle(transfer.title)
                .setContentText("返回助手查看进度。停止后先核对已发出的操作。").setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(null, "停止后续步骤", stop).build()).build()
            if (Build.VERSION.SDK_INT >= 29) startForeground(41, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(41, notification)
            transfer.ready.complete(Unit)
        } catch (e: Exception) { transfer.ready.completeExceptionally(IllegalStateException("系统未允许本次前台传输，请返回助手重试", e)); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        app.foregroundTransfer?.stop?.invoke()
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
}
