package home.quiet.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.ui.AssistantApp

class MainActivity : ComponentActivity() {
    private lateinit var model: AssistantViewModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model = ViewModelProvider(this)[AssistantViewModel::class.java]
        setContent { AssistantApp(model) }
    }
    override fun onStart() { super.onStart(); if (::model.isInitialized) model.setUiActive(true) }
    override fun onStop() { if (::model.isInitialized) model.setUiActive(false); super.onStop() }
}
