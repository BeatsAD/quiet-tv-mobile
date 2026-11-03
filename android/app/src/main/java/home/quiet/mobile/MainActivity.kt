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
    private var notificationConfirmation by mutableStateOf<NotificationConfirmation?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model = ViewModelProvider(this)[AssistantViewModel::class.java]
        notificationConfirmation = NotificationConfirmation.consume(intent)
        setContent { AssistantApp(model, notificationConfirmation) { notificationConfirmation = null } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val request = NotificationConfirmation.consume(intent)
        if (request == null) setIntent(intent)
        notificationConfirmation = request
    }
    override fun onStart() { super.onStart(); if (::model.isInitialized) model.setUiActive(true) }
    override fun onStop() { if (::model.isInitialized) model.setUiActive(false); super.onStop() }
}
