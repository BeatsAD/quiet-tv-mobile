package home.quiet.mobile.remote

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import home.quiet.mobile.MainActivity
import home.quiet.mobile.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** User-enabled only, no boot receiver or restart after process death. */
class RemoteNodeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "PAUSE") { stopSelf(); return START_NOT_STICKY }
        if (intent?.action != "START") { stopSelf(); return START_NOT_STICKY }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("remote_node", "内置远程连接", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val pause = PendingIntent.getService(this, 5, Intent(this, RemoteNodeService::class.java).setAction("PAUSE"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Notification.Builder(this, "remote_node").setSmallIcon(R.drawable.qt_link2).setContentTitle("QuietTV 远程连接已开启")
                .setContentText("节点状态与电视管理授权分别核对。可随时暂停。").setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"暂停远程访问",pause).build()).build()
            if (Build.VERSION.SDK_INT >= 29) startForeground(42,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(42,n)
            if (worker?.isActive != true) worker = scope.launch {
                lifecycle.withLock {
                    var failed = false
                    try { core(applicationContext).start(); while(isActive) { status.value = core(applicationContext).status(); delay(2000) } }
                    catch (e: Exception) { if (e is CancellationException) throw e; failed = true; stopSelf() }
                    finally { withContext(NonCancellable) { val stopped = runCatching { core(applicationContext).pause() }.isSuccess; status.value = RemoteNodeState(if(failed || !stopped) "ERROR" else "OFF",updatedAt=System.currentTimeMillis()) } }
                }
            }
        } catch (_: Exception) { status.value = RemoteNodeState("ERROR"); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onDestroy() { worker?.cancel(); worker = null; scope.cancel(); super.onDestroy() }
    companion object {
        private val status = MutableStateFlow(RemoteNodeState())
        val states = status.asStateFlow()
        private var instance: RemoteCore? = null
        private var worker: Job? = null
        private val lifecycle = Mutex()
        @Synchronized fun core(c: android.content.Context): RemoteCore = instance ?: RemoteCore(c.applicationContext).also { instance = it }
    }
}
