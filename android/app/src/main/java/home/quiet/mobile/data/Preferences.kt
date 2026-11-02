package home.quiet.mobile.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.settings by preferencesDataStore("assistant_settings")
data class Preferences(val dark: Boolean = true, val gallery: Boolean = false, val blur: Int = 0, val brightness: Int = 100,
    val personal: PersonalSettings = PersonalSettings(), val media: List<PersonalMedia> = emptyList(), val live: Boolean = true,
    val autoUpdate: Boolean = true, val personalDirty: Boolean = false)

class PreferenceStore(private val context: Context) {
    private val dark = booleanPreferencesKey("dark")
    private val gallery = booleanPreferencesKey("preview_gallery")
    private val blur = intPreferencesKey("preview_blur")
    private val brightness = intPreferencesKey("preview_brightness")
    private val personal = stringPreferencesKey("personal_draft_v1")
    private val media = stringPreferencesKey("personal_media_v1")
    private val live = booleanPreferencesKey("personal_live")
    private val autoUpdate = booleanPreferencesKey("auto_update")
    private val personalDirty = booleanPreferencesKey("personal_dirty")
    private val personalBaseline = stringPreferencesKey("personal_phone_baseline")
    val values = context.settings.data.map { p ->
        val draft = if (p[personal] != null) PersonalSettings.parse(p[personal]) else PersonalSettings(
            layout = if (p[gallery] == true) "gallery" else "classic", homeBlur = p[blur] ?: 0, homeBrightness = p[brightness] ?: 100).normalized()
        Preferences(p[dark] ?: true, draft.layout == "gallery", draft.homeBlur, draft.homeBrightness,
            draft, PersonalMedia.parse(p[media]), p[live] ?: true, p[autoUpdate] ?: true, p[personalDirty] ?: false)
    }
    suspend fun setDark(value: Boolean) { context.settings.edit { it[dark] = value } }
    suspend fun setPreview(value: Preferences) { context.settings.edit {
        it[gallery] = value.gallery; it[blur] = value.blur.coerceIn(0, 100); it[brightness] = value.brightness.coerceIn(20, 100)
    } }
    suspend fun setPersonal(value: PersonalSettings) { context.settings.edit {
        if (it[personalDirty] != true) it[personalBaseline] = it[personal] ?: PersonalSettings(
            layout = if (it[gallery] == true) "gallery" else "classic", homeBlur = it[blur] ?: 0, homeBrightness = it[brightness] ?: 100).normalized().json()
        it[personal] = value.normalized().json()
        it[personalDirty] = it[personal] != it[personalBaseline]
    } }
    suspend fun discardPersonal() { context.settings.edit {
        it[personalBaseline]?.let { saved -> it[personal] = saved }; it[personalDirty] = false
    } }
    suspend fun setMedia(value: List<PersonalMedia>) { context.settings.edit { it[media] = PersonalMedia.encode(value) } }
    suspend fun setLive(value: Boolean) { context.settings.edit { it[live] = value } }
    suspend fun acknowledgePersonal(baseline: PersonalSettings, draft: PersonalSettings = baseline) { context.settings.edit {
        it[personalBaseline] = baseline.normalized().json(); it[personal] = draft.normalized().json(); it[personalDirty] = it[personal] != it[personalBaseline]
    } }
    suspend fun setAutoUpdate(value: Boolean) { context.settings.edit { it[autoUpdate] = value } }
}
