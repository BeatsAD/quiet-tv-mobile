package home.quiet.mobile.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

private val Context.settings by preferencesDataStore("assistant_settings")
data class Preferences(val dark: Boolean = true, val gallery: Boolean = false, val blur: Int = 0, val brightness: Int = 100,
    val personal: PersonalSettings = PersonalSettings(), val media: List<PersonalMedia> = emptyList(), val live: Boolean = true,
    val autoUpdate: Boolean = true, val personalDirty: Boolean = false,
    val personalPreviewAvailable: Boolean = false, val personalReadAt: Long = 0, val personalSource: String = "", val followSystem: Boolean = true, val controlNotification: Boolean = false)

class PreferenceStore(private val context: Context) {
    private val controls = booleanPreferencesKey("control_notification")
    private val followSystem = booleanPreferencesKey("theme_follow_system")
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
    private val personalReadAt = longPreferencesKey("personal_read_at")
    private val personalSource = stringPreferencesKey("personal_source")
    val values = context.settings.data.map { p ->
        val draft = if (p[personal] != null) PersonalSettings.parse(p[personal]) else PersonalSettings(
            layout = if (p[gallery] == true) "gallery" else "classic", homeBlur = p[blur] ?: 0, homeBrightness = p[brightness] ?: 100).normalized()
        Preferences(p[dark] ?: true, draft.layout == "gallery", draft.homeBlur, draft.homeBrightness,
            draft, PersonalMedia.parse(p[media]), p[live] ?: true, p[autoUpdate] ?: true, p[personalDirty] ?: false,
            p[personal] != null || p[gallery] != null || p[blur] != null || p[brightness] != null,
            p[personalReadAt] ?: 0, p[personalSource].orEmpty(), p[followSystem] ?: (p[dark] == null), p[controls] ?: false)
    }
    suspend fun setDark(value: Boolean) { context.settings.edit { it[dark] = value; it[followSystem] = false } }
    suspend fun setControlNotification(value: Boolean) { context.settings.edit { it[controls] = value } }
    suspend fun setFollowSystem(value: Boolean) { context.settings.edit { it[followSystem] = value } }
    suspend fun deviceDraftBaseline(): String? = context.settings.data.first()[personalBaseline]
    suspend fun activateDeviceDraft(value: PersonalSettings, available: Boolean, baseline: String? = null, dirty: Boolean = available) { context.settings.edit {
        it[personal] = value.normalized().json(); it[personalBaseline] = baseline ?: value.normalized().json()
        it[personalDirty] = dirty; it.remove(personalReadAt); it.remove(personalSource)
    } }
    suspend fun setPreview(value: Preferences) { context.settings.edit {
        it[gallery] = value.gallery; it[blur] = value.blur.coerceIn(0, 100); it[brightness] = value.brightness.coerceIn(20, 100)
    } }
    suspend fun setPersonal(value: PersonalSettings, fromPhoneDraft: Boolean = false) { context.settings.edit {
        if (it[personalDirty] != true) it[personalBaseline] = it[personal] ?: PersonalSettings(
            layout = if (it[gallery] == true) "gallery" else "classic", homeBlur = it[blur] ?: 0, homeBrightness = it[brightness] ?: 100).normalized().json()
        it[personal] = value.normalized().json()
        it[personalDirty] = it[personal] != it[personalBaseline]
        if (fromPhoneDraft) { it.remove(personalReadAt); it.remove(personalSource) }
    } }
    suspend fun discardPersonal() { context.settings.edit {
        it[personalBaseline]?.let { saved -> it[personal] = saved }; it[personalDirty] = false
    } }
    suspend fun setMedia(value: List<PersonalMedia>) { context.settings.edit { it[media] = PersonalMedia.encode(value) } }
    suspend fun setLive(value: Boolean) { context.settings.edit { it[live] = value } }
    suspend fun acknowledgePersonal(baseline: PersonalSettings, draft: PersonalSettings = baseline, source: String, readAt: Long) { context.settings.edit {
        it[personalBaseline] = baseline.normalized().json(); it[personal] = draft.normalized().json(); it[personalDirty] = it[personal] != it[personalBaseline]
        it[personalSource] = source; it[personalReadAt] = readAt
    } }
    suspend fun setAutoUpdate(value: Boolean) { context.settings.edit { it[autoUpdate] = value } }
}
