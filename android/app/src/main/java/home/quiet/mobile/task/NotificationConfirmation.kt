package home.quiet.mobile.task

import android.content.Context
import android.content.Intent
import home.quiet.mobile.MainActivity

data class NotificationConfirmation(val action: String, val token: String) {
    companion object {
        const val STOP_TASK = "home.quiet.mobile.CONFIRM_STOP_TASK"
        const val PAUSE_REMOTE = "home.quiet.mobile.CONFIRM_PAUSE_REMOTE"
        private const val TOKEN = "confirmation_token"
        fun intent(context: Context, action: String, token: String) = Intent(context, MainActivity::class.java)
            .setAction(action).putExtra(TOKEN, token)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        fun from(intent: Intent?): NotificationConfirmation? {
            val action = intent?.action?.takeIf { it == STOP_TASK || it == PAUSE_REMOTE } ?: return null
            val token = intent.getStringExtra(TOKEN)?.takeIf { it.length in 1..64 } ?: return null
            return NotificationConfirmation(action, token)
        }
        fun consume(intent: Intent?): NotificationConfirmation? = from(intent)?.also { intent?.removeExtra(TOKEN) }
    }
}
