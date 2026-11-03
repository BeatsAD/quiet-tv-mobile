package home.quiet.mobile

import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.task.AssistantViewModel
import androidx.core.content.FileProvider
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** One new text file only. No existing file is overwritten or removed. */
class SonyLanTransferTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @Test fun inspectMissingSettingsBindingWithoutSendingSettings() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyPreconditionAudit") == "true")
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        try {
            ui.runOnUiThread { model.connect(requireNotNull(args.getString("quiettvHost")), requireNotNull(args.getString("quiettvPort"))) }
            ui.waitUntil(90000) { !model.state.value.busy }
            val before = requireNotNull(model.state.value.device)
            check(before.manufacturer == "Sony" && before.model == args.getString("quiettvExpectedModel"))
            ui.runOnUiThread { model.connectPersonal() }
            ui.waitUntil(30000) { !model.state.value.busy }
            val s = model.state.value
            check(s.error?.contains("尚无手机设置授权") == true)
            check(s.device?.key == before.key && s.connectionStatus == home.quiet.mobile.task.ConnectionStatus.Connected)
            ui.runOnUiThread { model.checkConnection() }
            ui.waitUntil(30000) { !model.state.value.busy }
            check(model.state.value.error == null && model.state.value.device?.key == before.key)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
                putString("precondition", "error=${s.error}; connected=${s.device != null}; status=${s.connectionStatus}; settingsReady=${s.personalSettingsReady}")
            })
        } finally { ui.runOnUiThread { model.disconnect() } }
    }

    @Test fun prepareLocalFixtureInstallationWithoutInstallingIt() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyPreflightOnly") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        fun task(action: () -> Unit) {
            ui.runOnUiThread(action); ui.waitUntil(90000) { !model.state.value.busy }
            check(model.state.value.error == null) { model.state.value.error.orEmpty() }
        }
        try {
            task { model.connect(requireNotNull(args.getString("quiettvHost")), requireNotNull(args.getString("quiettvPort"))) }
            val d = requireNotNull(model.state.value.device)
            check(d.manufacturer == "Sony" && d.model == args.getString("quiettvExpectedModel"))
            val input = File(requireNotNull(context.getExternalFilesDir("sony-lan-audit")), "manager-v1.apk")
            val shared = File(context.filesDir, "mobile_updates").apply { mkdirs() }
            val copy = File(shared, "sony-preflight-${UUID.randomUUID()}.apk")
            input.copyTo(copy)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".apkfiles", copy)
            task { model.chooseApk(uri, input.name) }
            check(model.state.value.artifact?.packageName == "home.quiet.mobile.qafixture")
            task { model.prepareInstall() }
            val plan = requireNotNull(model.state.value.installPlan)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
                putString("preflight", "PASS; package=${plan.artifact.packageName}; code=${plan.artifact.versionCode}; minSdk=${plan.artifact.minimumSdk}; bytes=${plan.artifact.bytes}; TVuser=${d.user}; no installation sent")
            })
        } finally { ui.runOnUiThread { model.disconnect() } }
    }

    @Test fun oneNewTextFileRoundTripsAndOnlyThatFileIsRemoved() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyFileRoundTrip") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        lateinit var model: AssistantViewModel
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        fun task(name: String, action: () -> Unit) {
            ui.waitUntil(90000) { !model.state.value.busy }
            ui.runOnUiThread(action)
            ui.waitUntil(90000) { !model.state.value.busy }
            check(model.state.value.error == null) { "$name: ${model.state.value.error}" }
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("transfer", "$name: PASS") })
        }
        try {
            task("connect") { model.connect(requireNotNull(args.getString("quiettvHost")), requireNotNull(args.getString("quiettvPort"))) }
            val d = requireNotNull(model.state.value.device)
            check(d.manufacturer == "Sony" && d.model == args.getString("quiettvExpectedModel") && d.user == 0 && d.uniqueIdentity)
            task("baseline") { model.readFiles("/sdcard/Download") }
            val before = model.state.value.files.map { it.path }.toSet()
            val directory = File(requireNotNull(context.getExternalFilesDir("sony-lan-audit")), "file-${UUID.randomUUID()}").apply { mkdirs() }
            val source = File(directory, "source.txt")
            val bytes = "QuietTV Sony LAN transfer check\n中文与空格  ${UUID.randomUUID()}".toByteArray()
            source.writeBytes(bytes)
            task("push_verified") { model.pushFile(Uri.fromFile(source), "助手传输检查.txt", d.key) }
            val added = model.state.value.files.filter { it.path !in before }.single()
            check(added.regular && added.bytes == bytes.size.toLong())
            File(directory, "single-target.txt").writeText(added.path)
            val received = File(directory, "received.txt")
            task("pull_verified") { model.pullFile(added, Uri.fromFile(received), d.key) }
            check(received.readBytes().contentEquals(bytes)) { "Received bytes differ" }
            // Exact single path, created above and recorded before deletion. No cleanup loop.
            task("delete_single_new_file") { model.deleteFile(added, d.key) }
            check(model.state.value.files.map { it.path }.toSet() == before) { "Directory does not match baseline; inspect without further deletion" }
            File(directory, "result.txt").writeText("PASS: ${bytes.size} bytes round-tripped; only recorded new file removed; baseline paths unchanged")
        } finally { ui.runOnUiThread { model.disconnect() } }
    }
}
