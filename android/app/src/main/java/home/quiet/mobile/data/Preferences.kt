package home.quiet.mobile.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.settings by preferencesDataStore("assistant_settings")
data class Preferences(val dark: Boolean = true, val gallery: Boolean = false, val blur: Int = 0, val brightness: Int = 100)

class PreferenceStore(private val context: Context) {
    private val dark = booleanPreferencesKey("dark")
    private val gallery = booleanPreferencesKey("preview_gallery")
    private val blur = intPreferencesKey("preview_blur")
    private val brightness = intPreferencesKey("preview_brightness")
    val values = context.settings.data.map { p ->
        Preferences(p[dark] ?: true, p[gallery] ?: false, p[blur] ?: 0, p[brightness] ?: 100)
    }
    suspend fun setDark(value: Boolean) { context.settings.edit { it[dark] = value } }
    suspend fun setPreview(value: Preferences) { context.settings.edit {
        it[gallery] = value.gallery; it[blur] = value.blur.coerceIn(0, 100); it[brightness] = value.brightness.coerceIn(20, 100)
    } }
}
