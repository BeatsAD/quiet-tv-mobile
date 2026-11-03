package home.quiet.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.RemoteKey
import home.quiet.mobile.release.ApkInspector
import home.quiet.mobile.rules.AppAction
import home.quiet.mobile.task.AssistantViewModel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Explicit opt-in. No TV installation, package state changes, HOME changes or power actions. */
class SonyLanAuditTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private lateinit var model: AssistantViewModel
    private lateinit var directory: File
    private val results = JSONArray()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun note(name: String, status: String, detail: String) {
        results.put(JSONObject().put("name", name).put("status", status).put("detail", detail))
        File(directory, "results.json").writeText(results.toString(2))
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("audit", "$name: $status  $detail") })
    }
    private fun idle() { ui.waitUntil(180000) { !model.state.value.busy }; ui.waitForIdle() }
    private fun task(action: () -> Unit) {
        idle(); ui.runOnUiThread(action); idle()
        check(model.state.value.error == null) { model.state.value.error.orEmpty() }
        check(model.state.value.device != null) { "Device disconnected" }
    }
    private fun capture(name: String) {
        File(directory, "$name.png").outputStream().use {
            ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        File(directory, "$name-semantics.txt").writeText(ui.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().indices.joinToString("\n") {
            ui.onAllNodes(isRoot(), useUnmergedTree = true)[it].printToString()
        })
    }
    private fun click(text: String) {
        val node = ui.onAllNodes(hasText(text) and hasClickAction()).onLast()
        runCatching { node.performScrollTo() }
        node.performClick()
    }
    private fun back() {
        val sheets = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        if (sheets.fetchSemanticsNodes().isNotEmpty()) sheets.onLast().performSemanticsAction(SemanticsActions.Dismiss)
        else {
            val buttons = ui.onAllNodes(hasText("返回") and hasClickAction())
            if (buttons.fetchSemanticsNodes().isNotEmpty()) buttons.onFirst().performClick()
        }
        ui.waitForIdle()
    }
    @Test fun auditApprovedSonyFromTheInstalledPhoneApp() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("quietMobileSonyAudit") == "true")
        val host = requireNotNull(args.getString("quiettvHost"))
        val port = requireNotNull(args.getString("quiettvPort"))
        val expectedModel = requireNotNull(args.getString("quiettvExpectedModel"))
        directory = File(requireNotNull(context.getExternalFilesDir("sony-lan-audit")), UUID.randomUUID().toString()).apply { mkdirs() }
        ui.activityRule.scenario.onActivity { model = ViewModelProvider(it)[AssistantViewModel::class.java] }
        ui.waitUntil(15000) { model.state.value.ready }
        fun reconnect() {
            if (model.state.value.device == null) { ui.runOnUiThread { model.connect(host, port) }; idle() }
            check(model.state.value.device?.model == expectedModel) { "Approved TV identity not matched: ${model.state.value.error}" }
        }
        fun probe(name: String, action: () -> String) {
            try { reconnect(); note(name, "PASS", action()) }
            catch (e: Throwable) { note(name, if (e is AssertionError) "HARNESS_ERROR" else "FAIL", "${e.javaClass.simpleName}: ${e.message}") }
        }
        try {
            capture("00-start")
            val connection = ui.onNode((hasText("连接电视") or hasText("重新连接并核对") or hasText("重新连接")) and hasClickAction())
            runCatching { connection.performScrollTo() }; connection.performClick()
            ui.waitForIdle()
            ui.waitUntil(12000) { model.state.value.searching || model.state.value.searchMessage != "搜索真实广播的 ADB 服务" }
            ui.waitUntil(15000) { !model.state.value.searching }
            val found = model.state.value.discoveries.any { it.host == host && it.port.toString() == port }
            note("automatic_discovery", if (found) "PASS" else "LIMITED", "Sony found=$found; total=${model.state.value.discoveries.size}; ${model.state.value.searchMessage}")
            capture("01-discovery")
            click("IP 连接")
            ui.onNodeWithContentDescription("电视 IP 地址").performTextReplacement(host)
            ui.onNodeWithContentDescription("连接端口").performTextReplacement(port)
            click("连接电视")
            ui.waitUntil(90000) { model.state.value.device != null || !model.state.value.busy && model.state.value.error != null }
            idle()
            check(model.state.value.device?.model == expectedModel) { model.state.value.error.orEmpty() }
            val d = requireNotNull(model.state.value.device)
            note("ip_connection_phone_identity", "PASS", "${d.manufacturer} ${d.model}; API=${d.api}; ABI=${d.abi}; user=${d.user}; unique=${d.uniqueIdentity}")
            capture("02-connected-home-flow"); back()
            probe("installation_readback") {
                task { model.readInstallation() }; val s = requireNotNull(model.state.value.setup)
                "package=${s.packageName}; code=${s.versionCode}; HOME=${s.observedHome}; defaultHomeCommand=${model.state.value.homeSupported}; configuredByAssistant=${s.configured}"
            }
            probe("application_list") {
                task { model.readApps() }; val apps = model.state.value.apps; check(apps.isNotEmpty())
                click("应用"); capture("03-app-list")
                "total=${apps.size}; user=${apps.count { !it.system }}; system=${apps.count { it.system }}; labels=${apps.count { it.label != null }}"
            }
            listOf("用户应用", "预装应用", "已处理", "全部").forEach { click(it); capture("apps-$it") }
            probe("quiettv_app_details") {
                click("home.quiet.tv"); idle(); check(model.state.value.error == null) { model.state.value.error.orEmpty() }
                val a = requireNotNull(model.state.value.appDetails); capture("04-quiettv-details")
                check(AppAction.DISABLE !in a.eligibility.allowed && AppAction.UNINSTALL !in a.eligibility.allowed)
                val result = "label=${a.archive?.label}; version=${a.state.versionName}/${a.state.versionCode}; signers=${a.archive?.signers?.size}; allowed=${a.eligibility.allowed}; reasons=${a.eligibility.reasons}"
                back(); result
            }
            probe("user_app_details") {
                val pkg = model.state.value.apps.first { !it.system && it.packageName != "home.quiet.tv" }.packageName
                task { model.readApp(pkg) }; val a = requireNotNull(model.state.value.appDetails)
                "package=$pkg; label=${a.archive?.label}; version=${a.state.versionName}; allowed=${a.eligibility.allowed}; reasons=${a.eligibility.reasons}"
            }
            probe("system_app_protection") {
                task { model.readApp("com.android.tv.settings") }; val a = requireNotNull(model.state.value.appDetails)
                check(AppAction.DISABLE !in a.eligibility.allowed && AppAction.UNINSTALL !in a.eligibility.allowed)
                "allowed=${a.eligibility.allowed}; reasons=${a.eligibility.reasons}"
            }
            probe("apk_export") {
                task { model.readApp("home.quiet.tv") }; val a = requireNotNull(model.state.value.appDetails?.archive)
                val f = File(directory, "quiettv-export.apk"); task { model.exportApk(Uri.fromFile(f), "home.quiet.tv", d.key) }
                check(ApkInspector.sha256(f) == a.sha256); "bytes=${f.length()}; SHA256 matched installed APK"
            }
            probe("download_directory") { click("文件"); task { model.readFiles("/sdcard/Download") }; capture("05-files"); "entries=${model.state.value.files.size}" }
            listOf("/sdcard", "/storage", "/", "/data/system").forEach { path ->
                probe("directory:$path") { task { model.readFiles(path) }; "entries=${model.state.value.files.size}; path=${model.state.value.fileDirectory}" }
            }
            probe("screenshot") {
                task { model.screenshot() }; val f = File(requireNotNull(model.state.value.capture).path)
                val b = requireNotNull(BitmapFactory.decodeFile(f.path)); f.copyTo(File(directory, "tv-through-phone.png"))
                click("工具"); click("屏幕截图"); capture("06-screenshot-preview"); back(); "${b.width}x${b.height}; bytes=${f.length()}"
            }
            probe("device_screen") {
                click("工具"); click("设备信息"); capture("07-device"); back()
                "installationRead=${model.state.value.installRead}; actualSetupCode=${model.state.value.setup?.versionCode}; UI inspected separately"
            }
            probe("personal_service") {
                click("个性化"); capture("08-personal"); ui.runOnUiThread { model.connectPersonal() }; idle()
                check(model.state.value.personalSettingsReady) { model.state.value.error ?: model.state.value.personalLink.message }; "Settings service ready"
            }
            probe("adb_recheck") { click("工具"); click("ADB 工具"); click("连接诊断"); task { model.checkConnection() }; capture("09-adb"); back(); "Phone identity rechecked" }
            probe("close_adb_capability") {
                click("ADB 工具"); click("关闭电视网络 ADB"); capture("10-close-adb")
                ui.onNodeWithText("请求关闭网络 ADB").assertIsNotEnabled(); back(); back(); "No remote-close adapter; button disabled"
            }
            probe("recovery_screen") { click("恢复中心"); capture("11-recovery"); back(); "No new TV changes for recovery" }
            probe("remote_entry") { click("Tailscale 组网"); capture("12-remote"); back(); "binding=${model.state.value.remoteBinding != null}; no login or deployment" }
            probe("ai_entry") { click("AI 助手"); capture("13-ai"); back(); "configured=${model.state.value.ai.config != null}; key=${model.state.value.ai.hasKey}; no model request" }
            probe("mobile_update") { click("版本更新"); task { model.checkMobileUpdate() }; capture("14-update"); back(); "status=${model.state.value.mobileUpdate.status}; ${model.state.value.mobileUpdate.message}" }
            probe("records_and_feedback") { click("操作记录"); capture("15-records"); back(); click("帮助反馈"); capture("16-help"); back(); "records=${model.state.value.records.size}" }
            if (args.getString("quietMobileSonyReversibleInput") == "true") {
                probe("remote_direction_roundtrip") {
                    click("遥控器"); task { model.screenshot() }; File(model.state.value.capture!!.path).copyTo(File(directory, "remote-before.png"))
                    task { model.sendKey(RemoteKey.Right) }; task { model.screenshot() }; File(model.state.value.capture!!.path).copyTo(File(directory, "remote-right.png"))
                    task { model.sendKey(RemoteKey.Left) }; task { model.screenshot() }; File(model.state.value.capture!!.path).copyTo(File(directory, "remote-restored.png"))
                    capture("17-remote-control"); back(); "Phone sent Right then Left; focus screenshots require comparison"
                }
            }
            probe("disconnect_reconnect") { ui.runOnUiThread { model.disconnect() }; idle(); check(model.state.value.device == null); reconnect(); task { model.checkConnection() }; "Same protected phone identity reconnected" }
        } finally {
            ui.runOnUiThread { model.stopSearch(); model.disconnect() }
            note("audit_boundary", "INFO", "No TV install/uninstall/disable/HOME change/power/network deployment. Optional input: Right then Left only.")
        }
    }
}
