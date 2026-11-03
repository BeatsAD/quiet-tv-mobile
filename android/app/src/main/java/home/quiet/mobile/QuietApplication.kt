package home.quiet.mobile

import android.app.Application
import androidx.room.Room
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.data.PreferenceStore

class QuietApplication : Application() {
    val installedApks by lazy { home.quiet.mobile.release.InstalledApkReader(this) }
    @Volatile var foregroundTransfer: home.quiet.mobile.task.ForegroundTransfer? = null
    val database by lazy { Room.databaseBuilder(this, AssistantDatabase::class.java, "assistant.db").addMigrations(AssistantDatabase.MIGRATION_1_2, AssistantDatabase.MIGRATION_2_3).build() }
    val preferences by lazy { PreferenceStore(this) }
}
