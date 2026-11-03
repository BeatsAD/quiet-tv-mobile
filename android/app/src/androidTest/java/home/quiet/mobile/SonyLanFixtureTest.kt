package home.quiet.mobile

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.apps.AppDetails
import home.quiet.mobile.task.AssistantViewModel
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** One explicitly approved stage per invocation. Failures never trigger retry or cleanup writes. */
class SonyLanFixtureTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val pkg = "home.quiet.mobile.qafixture"
    private lateinit var model: AssistantViewModel
    private lateinit var directory: File
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val hashes = mapOf(
        1 to "841152c08a79d4cd7652a80ec5815da75064dc510affd5c9beb3d6c07f16a27d",
        2 to "1c4c4ce73f9355b81faba5855c1fcd8338d27953f4303af917c0b44cc4eaadb6",
    )
    private fun idle() { ui.waitUntil(90000) { !model.state.value.busy }; ui.waitForIdle() }
    private fun task(name: String, action: () -> Unit) {
        idle(); progress("START $name"); ui.runOnUiThread(action); idle()
        check(model.state.value.error == null) { "$name: ${model.state.value.error}" }
        check(model.state.value.device != null) { "$name: connection lost; inspect before any further write" }
        progress("PASS $name")
    }
    private fun progress(value: String) {
        File(directory, "progress.txt").appendText(value + "\n")
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("fixture", value) })
    }
    private fun click(text: String) {
        val node = ui.onAllNodes(hasText(text) and hasClickAction()).onLast()
        runCatching { node.performScrollTo() }; node.performClick(); ui.waitForIdle()
    }
    private fun capture(name: String) {
        File(directory, "$name.png").outputStream().use {
            ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    private fun detail(version: Int): AppDetails {
        val d = requireNotNull(model.state.value.device)
        val a = requireNotNull(model.state.value.appDetails)
        check(a.deviceKey == d.key && a.user == 0 && a.state.packageName == pkg && a.state.installed)
        check(a.state.versionCode == version.toLong() && a.archive?.sha256 == hashes.getValue(version))
        return a
    }
    private fun openDetails(version: Int) {
        click("应用"); task("read-app-list") { model.readApps() }
        click(pkg); idle()
        check(model.state.value.error == null) { model.state.value.error.orEmpty() }
        detail(version); capture("phone-details")
    }
    private fun action(button: String, confirm: String) {
        click(button); capture("confirmation")
        click(confirm); idle()
        check(model.state.value.error == null) { model.state.value.error.orEmpty() }
        check(model.state.value.device != null)
        progress("PASS UI $button; result read back")
        capture("phone-after")
    }
    private fun install(version: Int) {
        val quietReadBefore = model.state.value.installRead
        val input = File(requireNotNull(context.getExternalFilesDir("sony-fixture-audit")), "manager-v$version.apk")
        val shared = File(context.filesDir, "mobile_updates").apply { mkdirs() }
        val copy = File(shared, "sony-fixture-${UUID.randomUUID()}.apk")
        input.copyTo(copy)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".apkfiles", copy)
        task("inspect-v$version") { model.chooseApk(uri, input.name) }
        val a = requireNotNull(model.state.value.artifact)
        check(a.packageName == pkg && a.versionCode == version.toLong() && a.sha256 == hashes.getValue(version))
        check(a.homeComponents.isEmpty() && a.abis.isEmpty())
        task("prepare-v$version") { model.prepareInstall() }
        val plan = requireNotNull(model.state.value.installPlan)
        check(plan.deviceKey == model.state.value.device?.key && plan.user == 0 && plan.artifact.packageName == pkg)
        check(plan.originalHome == "home.quiet.tv/.HomeActivity")
        if (version == 1) check(plan.existing == null) else check(plan.existing?.versionCode == 1L)
        task("install-v$version") { model.installPrepared() }
        check(model.state.value.installRead == quietReadBefore) { "Installing a different package cannot claim QuietTV was checked" }
        task("read-installed-v$version") { model.readApp(pkg) }; detail(version)
        capture("phone-home-after-install")
    }
    @Test fun runOnlyTheApprovedFixtureStage() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyFixtureApproved") == "true")
        val stage = requireNotNull(args.getString("quietMobileSonyFixtureStage"))
        require(stage in setOf("install", "upgrade", "open-v1", "open-v2", "stop", "disable", "restore-enabled", "uninstall", "recover", "final-uninstall"))
        directory = File(requireNotNull(context.getExternalFilesDir("sony-fixture-audit")), "$stage-${UUID.randomUUID()}").apply { mkdirs() }
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        try {
            task("connect") { model.connect(requireNotNull(args.getString("quiettvHost")), requireNotNull(args.getString("quiettvPort"))) }
            val d = requireNotNull(model.state.value.device)
            check(d.manufacturer == "Sony" && d.model == "BRAVIA VH1" && d.api == 31 && d.user == 0 && d.uniqueIdentity)
            check(d.key == args.getString("quiettvExpectedKey") && d.fingerprintHash == args.getString("quiettvExpectedFingerprint"))
            when (stage) {
                "install" -> { task("confirm-absent") { model.readApps() }; check(model.state.value.apps.none { it.packageName == pkg }); install(1); openDetails(1) }
                "upgrade" -> { task("read-v1") { model.readApp(pkg) }; detail(1); install(2); openDetails(2) }
                "open-v1", "open-v2" -> {
                    val version = if (stage == "open-v1") 1 else 2
                    openDetails(version); action("打开应用", "确认打开应用"); detail(version)
                    ui.runOnUiThread { model.screenshot() }; idle()
                    val shot = model.state.value
                    if (shot.error == null) File(requireNotNull(shot.capture).path).copyTo(File(directory, "tv-open.png"))
                    else {
                        check(shot.device?.key == d.key && shot.error?.contains("当前未提供可用截图") == true)
                        progress("LIMITED screenshot unavailable; application foreground already verified; ADB retained")
                    }
                }
                "stop" -> { openDetails(2); action("结束运行", "确认结束运行"); check(detail(2).state.stopped) }
                "disable" -> { openDetails(2); check(detail(2).state.enabled == 0); action("停用此应用", "确认停用应用"); check(detail(2).state.enabled == 3) }
                "restore-enabled" -> { openDetails(2); check(detail(2).state.enabled == 3); action("恢复原启用状态", "确认按记录恢复"); check(detail(2).state.enabled == 0) }
                "uninstall", "final-uninstall" -> {
                    openDetails(2); action("卸载当前用户应用", "确认卸载应用")
                    check(model.state.value.appDetails?.state?.installed != true)
                    val change = model.state.value.appChanges.first { it.pkg == pkg && it.deviceKey == d.key && it.user == 0 && it.action == "UNINSTALL" && it.status == "APPLIED" }
                    check(change.backup?.sha256 == hashes.getValue(2)); progress("PASS verified APK backup saved before uninstall")
                }
                "recover" -> {
                    task("confirm-absent-before-recovery") { model.readApps() }; check(model.state.value.apps.none { it.packageName == pkg })
                    val change = model.state.value.appChanges.first { it.pkg == pkg && it.deviceKey == d.key && it.user == 0 && it.action == "UNINSTALL" && it.status == "APPLIED" }
                    check(change.backup?.sha256 == hashes.getValue(2))
                    task("prepare-recorded-recovery") { model.prepareAppRecovery(change.id) }
                    val plan = requireNotNull(model.state.value.installPlan)
                    check(plan.artifact.packageName == pkg && plan.artifact.sha256 == hashes.getValue(2) && plan.user == 0 && plan.deviceKey == d.key)
                    task("install-recorded-recovery") { model.installPrepared() }
                    task("read-recovered") { model.readApp(pkg) }; detail(2)
                    check(model.state.value.appChanges.first { it.id == change.id }.status == "RESTORED")
                    openDetails(2)
                }
            }
            progress("PASS STAGE $stage")
        } finally { ui.runOnUiThread { model.disconnect() } }
    }
}
