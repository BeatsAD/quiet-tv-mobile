package home.quiet.mobile

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.DeviceEntry
import home.quiet.mobile.task.AppListSnapshot
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.ListedApp
import org.junit.Assert.*
import org.junit.Test

class AppListSnapshotTest {
    private val app = ListedApp("test.installed", true, "电视应用", 2, 2048, "1.2", 12, "dGVzdA==")
    private val snapshot = AppListSnapshot("sony", 10, 100, listOf(app))
    private val selected = DeviceEntry().apply { identityKey = "sony"; androidUser = "10" }

    @Test fun cachedRowsAreScopedToTheDeviceAndUser() {
        val cached = AppListSnapshot.parse(snapshot.json())
        assertEquals(snapshot, cached)
        assertEquals(listOf(app.copy(icon = null)), AppListSnapshot.parse(snapshot.json(includeIcons = false)).apps)
        assertNotEquals(AppListSnapshot.storageKey("sony", 10), AppListSnapshot.storageKey("sony", 0))

        val state = AssistantState(selectedDevice = selected, appListSnapshot = cached)
        assertTrue(state.showingCachedApps)
        assertEquals(listOf(app), state.visibleApps)
        val otherUser = DeviceSnapshot("sony", "Fixture", "TestTV", 31, "12", "arm64-v8a", 0,
            Endpoint("127.0.0.1", 5555), 1, true)
        assertTrue(state.copy(device = otherUser).visibleApps.isEmpty())
        assertTrue(state.copy(device = otherUser.copy(key = "other", user = 10)).visibleApps.isEmpty())
        assertTrue(state.copy(device = otherUser.copy(user = 10, uniqueIdentity = false)).visibleApps.isEmpty())
    }

    @Test fun freshlyReadEmptyListIsAuthoritative() {
        val state = AssistantState(selectedDevice = selected, appListSnapshot = snapshot)
        assertTrue(state.copy(appsRead = true).visibleApps.isEmpty())
        val partial = ListedApp("test.partial", false)
        assertEquals(listOf(partial), state.copy(apps = listOf(partial)).visibleApps)
    }
}
