package home.quiet.mobile

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.adb.parsePackageMetadata
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class SonyFixRegressionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun rejectWrongUserAndDuplicateMetadata() {
        val row = """{"packageName":"home.quiet.tv","label":"Quiet TV","system":false,"versionName":"1.3.4","versionCode":272,"enabled":0}"""
        val valid = "QT_APPS_V1:{\"schema\":1,\"user\":0,\"apps\":[$row]}"
        check(parsePackageMetadata(valid, 0).single().versionCode == 272L)
        for (invalid in listOf(valid.replace("\"user\":0", "\"user\":10"), valid.replace("\"user\":0", "\"user\":0.5"), valid.replace("[$row]", "[$row,$row]"), valid.replace("\"enabled\":0", "\"enabled\":8"))) {
            var rejected = false
            try { parsePackageMetadata(invalid, 0) } catch (_: IllegalArgumentException) { rejected = true }
            check(rejected)
        }
    }
    @Test fun readOnlySonyFixesKeepConnectionAndShowFreshMetadata() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyFixApproved") == "true")
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("process", android.os.Process.myPid().toString()) })
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = requireNotNull(context.getExternalFilesDir("sony-fixes"))
        fun capture(name: String) {
            File(dir, "$name.png").outputStream().use { ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(dir, "$name-full.png").outputStream().use { requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun task(name: String, action: () -> Unit): Long {
            ui.waitUntil(90000) { !model.state.value.busy }
            val start = System.nanoTime(); ui.runOnUiThread(action)
            ui.waitUntil(90000) { !model.state.value.busy }; ui.waitForIdle()
            check(model.state.value.error == null) { "$name: ${model.state.value.error}" }
            val ms = (System.nanoTime() - start) / 1000000
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("fix", "$name PASS ${ms}ms") })
            return ms
        }
        fun click(text: String) { val n = ui.onAllNodes(hasText(text) and hasClickAction()).onLast(); runCatching { n.performScrollTo() }; n.performClick() }
        try {
            task("connect") { model.connect(requireNotNull(args.getString("quiettvHost")), requireNotNull(args.getString("quiettvPort"))) }
            val d = requireNotNull(model.state.value.device)
            check(d.model == "BRAVIA VH1" && d.api == 31 && d.user == 0)
            task("device-info") { model.readDeviceInfo() }
            val info = requireNotNull(model.state.value.deviceInfo)
            val storage = requireNotNull(info.storage)
            check(storage.free > 0 && storage.total > storage.free)
            check(info.quietPackages.single().versionCode == 272L)
            task("app-metadata") { model.readApps() }
            val apps = model.state.value.apps
            check(apps.size >= 220 && apps.all { it.label != null && it.versionCode != null && it.enabled != null })
            check(apps.count { it.icon != null } > 0 && model.state.value.appsMessage == null)
            click("应用"); capture("01-application-list")
            task("first-verified-detail") { model.readApp("home.quiet.tv") }
            val pulls = (context.applicationContext as QuietApplication).installedApks.pullCount
            if (args.getString("quietMobileExpectDiskReuse") == "true") check(pulls == 0) { "Restarted process unexpectedly downloaded the APK" }
            val warm = task("warm-verified-detail") { model.readApp("home.quiet.tv") }
            check((context.applicationContext as QuietApplication).installedApks.pullCount == pulls)
            task("warm-installation-status") { model.readInstallation() }
            check(model.state.value.installRead && model.state.value.setup?.versionCode == 272L)
            click("工具"); click("设备信息")
            ui.waitUntil(30000) { !model.state.value.busy && model.state.value.deviceInfo?.readAt != info.readAt }
            ui.waitForIdle(); capture("02-device-info")
            ui.onNodeWithText("已安装  1.3.4（272）").assertExists()
            val beforeShot = model.state.value.records.maxOfOrNull { it.id } ?: -1
            ui.runOnUiThread { model.screenshot() }
            ui.waitUntil(30000) { !model.state.value.busy && model.state.value.records.any { it.id > beforeShot && it.kind == "SCREENSHOT" } }
            check(model.state.value.device?.key == d.key)
            val screenshot = model.state.value
            check(screenshot.capture != null || screenshot.error?.contains("当前未提供可用截图") == true)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("capture", if (screenshot.error == null) "PNG received" else "UNAVAILABLE; ADB retained") })
            task("connection-after-screenshot") { model.checkConnection() }
            val previousCapture = model.state.value.capture
            ui.runOnUiThread { model.connectPersonal() }; ui.waitUntil(30000) { !model.state.value.busy }
            check(model.state.value.error?.contains("尚无手机设置授权") == true)
            check(model.state.value.device?.key == d.key && model.state.value.capture == previousCapture)
            task("connection-after-unbound-settings") { model.checkConnection() }
            check(model.state.value.device?.key == d.key)
            val result = "PASS apps=${apps.size}; named=${apps.count { it.label != it.packageName }}; icons=${apps.count { it.icon != null }}; warmDetailMs=$warm; detailPulls=$pulls; no repeat APK pull; unbound settings retained ADB"
            File(dir, "result.txt").writeText(result)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("result", result) })
        } finally { ui.runOnUiThread { model.disconnect() } }
    }
}
