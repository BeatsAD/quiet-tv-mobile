package home.quiet.mobile

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.data.PersonalSettings
import home.quiet.mobile.task.AssistantViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Explicit phone-only check using existing local profiles; never connects or removes one. */
class MultiTelevisionStateTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun switchingRestoresDraftBaselineAndSavedFlagWithoutConnecting() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("quietMultiTelevisionPhoneQa") == "true")
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        ui.waitForIdle()
        val app = ui.activity.application as QuietApplication
        val originalKey = requireNotNull(model.state.value.selectedDevice).identityKey
        val other = model.state.value.devices.first { it.identityKey != originalKey }
        assertNull(model.state.value.device)
        // Remove only a redundant dirty flag when the saved baseline and draft are identical.
        val baseline = runBlocking { app.preferences.deviceDraftBaseline() }
        if (model.state.value.preferences.personalDirty && PersonalSettings.parse(baseline) == model.state.value.preferences.personal) {
            ui.runOnUiThread { model.discardPersonal() }
            ui.waitUntil(5000) { !model.state.value.preferences.personalDirty }
        }
        val original = model.state.value.preferences
        val originalRecords = model.state.value.records.map { it.id }
        try {
            ui.runOnUiThread { model.selectDevice(other.identityKey) }
            ui.waitUntil(10000) { !model.state.value.deviceListBusy && model.state.value.selectedDevice?.identityKey == other.identityKey }
            assertNull(model.state.value.device)
            ui.runOnUiThread { model.selectDevice(originalKey) }
            ui.waitUntil(10000) { !model.state.value.deviceListBusy && model.state.value.selectedDevice?.identityKey == originalKey }
            assertEquals(original.personal, model.state.value.preferences.personal)
            assertEquals(original.personalDirty, model.state.value.preferences.personalDirty)
            assertEquals(baseline, runBlocking { app.preferences.deviceDraftBaseline() })
            assertEquals(originalRecords, model.state.value.records.map { it.id })
            assertNull(model.state.value.device)
        } finally {
            if (model.state.value.selectedDevice?.identityKey != originalKey) {
                ui.runOnUiThread { model.selectDevice(originalKey) }
                ui.waitUntil(10000) { !model.state.value.deviceListBusy && model.state.value.selectedDevice?.identityKey == originalKey }
            }
        }
    }
}
