package home.quiet.mobile

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.ui.AssistantApp
import home.quiet.mobile.task.NotificationConfirmation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

class MainActivity : ComponentActivity() {
    private lateinit var model: AssistantViewModel
    var volumeControl = false
    private var quickRequest by mutableStateOf<Pair<Int, String>?>(null)
    private fun consumeQuick(intent: Intent?) {
        val action = intent?.action ?: return
        if (action in setOf(QuickControls.REMOTE, QuickControls.POWER)) {
            quickRequest = ((quickRequest?.first ?: 0) + 1) to action
            intent.action = null
        }
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val key = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> home.quiet.mobile.adb.RemoteKey.VolumeUp
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> home.quiet.mobile.adb.RemoteKey.VolumeDown
            else -> return super.dispatchKeyEvent(event)
        }
        if (!volumeControl || !hasWindowFocus() || !::model.isInitialized || model.state.value.device?.uniqueIdentity != true)
            return super.dispatchKeyEvent(event)
        if (event.action == android.view.KeyEvent.ACTION_DOWN && !model.state.value.busy) model.sendKey(key)
        return true
    }
    private var settingsRequest by mutableStateOf(0)
    private fun consumeSettings(intent:Intent?){val u=intent?.data;if(u?.scheme=="quiettv-assistant"&&u.host=="settings"&&u.path=="/general"&&u.getQueryParameter("component")=="tailscale")settingsRequest++}
    private var notificationConfirmation by mutableStateOf<NotificationConfirmation?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model = ViewModelProvider(this)[AssistantViewModel::class.java]
        consumeQuick(intent)
        consumeSettings(intent)
        notificationConfirmation = NotificationConfirmation.consume(intent)
        QuickControls.model = java.lang.ref.WeakReference(model)
        setContent { AssistantApp(model, notificationConfirmation, settingsRequest, quickRequest?.second, { quickRequest = null }) { notificationConfirmation = null } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeQuick(intent)
        consumeSettings(intent)
        val request = NotificationConfirmation.consume(intent)
        if (request == null) setIntent(intent)
        notificationConfirmation = request
    }
    override fun onStart() { super.onStart(); if (::model.isInitialized) model.setUiActive(true) }
    override fun onStop() { if (::model.isInitialized) model.setUiActive(false); super.onStop() }
}
