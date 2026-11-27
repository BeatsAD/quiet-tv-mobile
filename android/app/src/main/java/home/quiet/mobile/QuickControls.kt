package home.quiet.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import home.quiet.mobile.adb.PowerCommand
import home.quiet.mobile.task.AssistantViewModel
import java.lang.ref.WeakReference

internal object QuickControls {
    const val REMOTE = "home.quiet.mobile.OPEN_REMOTE"
    const val POWER = "home.quiet.mobile.OPEN_POWER"
    private const val ID = 4802
    var model = WeakReference<AssistantViewModel>(null)

    fun intent(context: Context, action: String) = Intent(context, MainActivity::class.java)
        .setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun standby(key: String?, user: Int?): Boolean {
        val current = model.get() ?: return false
        val state = current.state.value
        val device = state.device ?: return false
        if (!device.uniqueIdentity || state.busy || state.deviceListBusy || key != device.key || user != device.user) return false
        return current.sendPower(PowerCommand.Sleep) != null
    }

    fun notification(context: Context, key: String?, user: Int?, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (key == null || user == null || !manager.areNotificationsEnabled()) { manager.cancel(ID); return }
        manager.createNotificationChannel(NotificationChannel("tv_controls", "电视快捷控制", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val remote = PendingIntent.getActivity(context, ID, intent(context, REMOTE), flags)
        val sleep = PendingIntent.getBroadcast(context, ID, Intent(context, StandbyReceiver::class.java)
            .setData(android.net.Uri.Builder().scheme("quiettv-control").authority("standby").appendPath(key).appendPath(user.toString()).build()), flags)
        manager.notify(ID, Notification.Builder(context, "tv_controls").setSmallIcon(R.drawable.qt_power)
            .setContentTitle(name).setContentText("电视快捷控制").setContentIntent(remote).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "遥控器", remote).build())
            .addAction(Notification.Action.Builder(null, "待机", sleep).build()).build())
    }
}

class StandbyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.data?.pathSegments ?: return
        if (target.size != 2 || !QuickControls.standby(target[0], target[1].toIntOrNull())) {
            android.widget.Toast.makeText(context, "请重新核对电视连接", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

open class RemoteTile : TileService() {
    protected open val power = false
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        val before = QuickControls.model.get()?.state?.value?.device
        unlockAndRun {
            if (power && before != null && QuickControls.standby(before.key, before.user)) return@unlockAndRun
            val open = QuickControls.intent(this, if (power) QuickControls.POWER else QuickControls.REMOTE)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, if (power) 12 else 11,
                open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else startActivityAndCollapse(open)
        }
    }
}
class StandbyTile : RemoteTile() { override val power = true }
