package home.quiet.mobile

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.RemoteKey
import home.quiet.mobile.release.ApkInspector
import home.quiet.mobile.rules.AppAction
import home.quiet.mobile.task.AssistantViewModel
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Explicit opt-in only. Loopback must be forwarded to the named SDK emulator, never a TV. */
class EmulatorWorkflowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private lateinit var model: AssistantViewModel
    private val pkg = "home.quiet.mobile.qafixture"
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory get() = requireNotNull(context.getExternalFilesDir("emulator-qa"))

    @Before fun connectOnlyApprovedSdkEmulator() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("quietMobileEmulatorQa") == "true")
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(10000) { model.state.value.ready }
        ui.onNode(hasText("连接电视") and hasClickAction()).performClick()
        ui.onNodeWithText("IP 连接").performClick()
        ui.onNodeWithContentDescription("电视 IP 地址").performTextReplacement("127.0.0.1")
        ui.onNodeWithContentDescription("连接端口").performTextReplacement("15555")
        ui.onNode(hasText("连接电视") and hasClickAction()).performScrollTo().performClick()
        ui.waitUntil(75000) { model.state.value.device != null || !model.state.value.busy && model.state.value.error != null }
        ui.waitForIdle()
        ui.waitUntil(90000) { !model.state.value.busy }
        assertNull(model.state.value.error)
        val device = requireNotNull(model.state.value.device)
        assertEquals("sdk_google_atv64_arm64", device.model)
        assertEquals(31, device.api)
        assertEquals(0, device.user)
        assertTrue(device.uniqueIdentity)
    }

    @After fun disconnectWithoutReplayingOrCleaningTargets() {
        if (::model.isInitialized) ui.runOnUiThread { model.disconnect() }
    }

    private fun task(action: () -> Unit) {
        ui.waitForIdle()
        ui.waitUntil(90000) { !model.state.value.busy }
        ui.runOnUiThread(action)
        ui.waitUntil(90000) { !model.state.value.busy }
        ui.waitForIdle()
        assertNull(model.state.value.error)
        assertNotNull(model.state.value.device)
    }

    private fun capture(name: String) {
        File(directory, "$name-${UUID.randomUUID()}.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun install(version: Int) {
        val file = File(directory, "manager-v$version.apk")
        assertTrue("Copy independently built QA fixture first", file.isFile)
        val uri = contentInput(file)
        task { model.chooseApk(uri, file.name) }
        assertEquals(pkg, model.state.value.artifact?.packageName)
        task { model.prepareInstall() }
        assertEquals(version.toLong(), model.state.value.installPlan?.artifact?.versionCode)
        task { model.installPrepared() }
        task { model.readApp(pkg) }
        assertEquals(version.toLong(), model.state.value.appDetails?.state?.versionCode)
    }

    private fun contentInput(file: File): Uri {
        val shared = File(context.filesDir, "mobile_updates").apply { mkdirs() }
        val copy = File(shared, "qa-import-${UUID.randomUUID()}.apk")
        file.copyTo(copy)
        return FileProvider.getUriForFile(context, context.packageName + ".apkfiles", copy)
    }

    @Test fun firstInstallAndOpenThroughTheRealAdbDaemon() {
        task { model.readApps() }
        assertFalse("Do not overwrite a previous QA target", model.state.value.apps.any { it.packageName == pkg })
        install(1)
        task { model.changeApp(AppAction.OPEN) }
        task { model.screenshot() }
        File(requireNotNull(model.state.value.capture).path).copyTo(File(directory, "target-before-upgrade-${UUID.randomUUID()}.png"))
        ui.onNode(hasText("应用") and hasClickAction()).performClick()
        task { model.readApps() }
        ui.onNodeWithText(pkg).performScrollTo().performClick()
        ui.waitUntil(30000) { !model.state.value.busy }
        ui.onNodeWithText("完整签名已核验").performScrollTo().assertExists()
        capture("installed-app-details")
    }

    @Test fun upgradeAndRejectDowngradeWithoutUninstalling() {
        task { model.readApp(pkg) }
        assertEquals(1L, model.state.value.appDetails?.state?.versionCode)
        install(2)
        task { model.changeApp(AppAction.OPEN) }
        task { model.screenshot() }
        File(requireNotNull(model.state.value.capture).path).copyTo(File(directory, "target-after-upgrade-${UUID.randomUUID()}.png"))
        val lower = File(directory, "manager-v1.apk")
        val lowerUri = contentInput(lower)
        task { model.chooseApk(lowerUri, lower.name) }
        ui.runOnUiThread { model.prepareInstall() }
        ui.waitUntil(30000) { !model.state.value.busy }
        assertTrue(model.state.value.error.orEmpty().contains("停止降级"))
        assertNull(model.state.value.installPlan)
    }

    @Test fun applicationStateExportAndRecoveryUseRealPackageManager() {
        task { model.readApp(pkg) }
        assertEquals(2L, model.state.value.appDetails?.state?.versionCode)
        val original = requireNotNull(model.state.value.appDetails)
        assertTrue(original.eligibility.toString(), original.eligibility.allowed.containsAll(listOf(AppAction.STOP, AppAction.DISABLE, AppAction.UNINSTALL)))
        task { model.changeApp(AppAction.STOP) }
        assertTrue(model.state.value.appDetails!!.state.stopped)
        task { model.changeApp(AppAction.DISABLE) }
        assertEquals(3, model.state.value.appDetails!!.state.enabled)
        val disabled = model.state.value.appChanges.first { it.pkg == pkg && it.action == "DISABLE" && it.status == "APPLIED" }
        task { model.changeApp(AppAction.RESTORE_ENABLED, disabled.id) }
        assertEquals(original.state.enabled, model.state.value.appDetails!!.state.enabled)
        val exported = File(directory, "exported-${UUID.randomUUID()}.apk")
        task { model.exportApk(Uri.fromFile(exported), pkg, original.deviceKey) }
        assertEquals(original.archive!!.sha256, ApkInspector(context).inspect(exported).sha256)
        task { model.changeApp(AppAction.UNINSTALL) }
        assertFalse(model.state.value.appDetails?.state?.installed == true)
        val removed = model.state.value.appChanges.first { it.pkg == pkg && it.action == "UNINSTALL" && it.status == "APPLIED" }
        assertNotNull(removed.backup)
        task { model.prepareAppRecovery(removed.id) }
        task { model.installPrepared() }
        task { model.readApp(pkg) }
        assertTrue(model.state.value.appDetails!!.state.installed)
        assertEquals("RESTORED", model.state.value.appChanges.first { it.id == removed.id }.status)
        task { model.readApp("com.android.tv.settings") }
        assertFalse(model.state.value.appDetails!!.eligibility.allowed.contains(AppAction.DISABLE))
        assertFalse(model.state.value.appDetails!!.eligibility.allowed.contains(AppAction.UNINSTALL))
    }

    @Test fun singleFileRoundTripRemoteInputAndScreenshot() {
        task { model.readApp(pkg) }
        task { model.changeApp(AppAction.OPEN) }
        val key = model.state.value.device!!.key
        val source = File(directory, "source-${UUID.randomUUID()}.txt")
        val bytes = "QuietTV file round trip\n中文与空格  ${UUID.randomUUID()}".toByteArray()
        source.writeBytes(bytes)
        task { model.pushFile(Uri.fromFile(source), "中文 file.txt", key) }
        val remote = model.state.value.files.single { it.path == model.state.value.records.first { record -> record.kind == "PUSH_FILE" }.target }
        val received = File(directory, "received-${UUID.randomUUID()}.txt")
        task { model.pullFile(remote, Uri.fromFile(received), key) }
        assertArrayEquals(bytes, received.readBytes())
        task { model.deleteFile(remote, key) }
        assertFalse(model.state.value.files.any { it.path == remote.path })
        task { model.sendKey(RemoteKey.Left) }
        task { model.sendText("QA input 20261103") }
        task { model.screenshot() }
        File(requireNotNull(model.state.value.capture).path).copyTo(File(directory, "target-remote-input-${UUID.randomUUID()}.png"))
        assertTrue(File(model.state.value.capture!!.path).length() > 100)
        ui.onNode(hasText("工具") and hasClickAction()).performClick()
        ui.onNodeWithText("屏幕截图").performScrollTo().performClick()
        ui.onNodeWithText("读取时间  ", substring = true).assertExists()
        capture("phone-screenshot-preview")
        val writes = model.state.value.records.filter { it.deviceKey == key && it.writeOperation && it.state == "COMPLETED" }
        assertTrue(writes.any { it.kind == "PUSH_FILE" && it.sent })
        assertTrue(writes.any { it.kind == "DELETE_FILE" && it.sent })
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("result", "SDK emulator only: file bytes, single deletion, input request and PNG readback verified")
        })
    }
}
