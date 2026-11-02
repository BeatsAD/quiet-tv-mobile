package home.quiet.mobile

import android.app.Application
import androidx.room.Room
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.data.PreferenceStore

class QuietApplication : Application() {
    val database by lazy { Room.databaseBuilder(this, AssistantDatabase::class.java, "assistant.db").build() }
    val preferences by lazy { PreferenceStore(this) }
}
