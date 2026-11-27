package home.quiet.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import android.widget.Toast

class ControlWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.tv_control_widget)
        for ((id, action) in listOf(R.id.widget_power to QuickControls.POWER, R.id.widget_remote to QuickControls.REMOTE)) {
            views.setOnClickPendingIntent(id, PendingIntent.getActivity(context, id, QuickControls.intent(context, action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        appWidgetManager.updateAppWidget(appWidgetIds, views)
    }

    companion object {
        fun request(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val requested = manager.isRequestPinAppWidgetSupported && runCatching {
                manager.requestPinAppWidget(ComponentName(context, ControlWidget::class.java), null, null)
            }.getOrDefault(false)
            if (!requested) Toast.makeText(context, "长按手机桌面，打开小组件并选择「QuietTV 电视控制」。", Toast.LENGTH_LONG).show()
        }
    }
}
