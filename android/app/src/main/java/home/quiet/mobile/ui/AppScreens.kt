package home.quiet.mobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.apps.*
import home.quiet.mobile.rules.AppAction
import home.quiet.mobile.task.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun AppActionsSheet(state: AssistantState, model: AssistantViewModel, pkg: String, close: () -> Unit) {
    val detail = state.appDetails?.takeIf { it.state.packageName == pkg && it.deviceKey == state.device?.key && it.user == state.device.user }
    val confirmation = LocalConfirmation.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri ->
        if (uri != null && detail != null) model.exportApk(uri, pkg, detail.deviceKey)
        close()
    }
    QtSheet(detail?.archive?.label ?: pkg, "", close) {
        if (detail == null) {
            QtNotice(state.error ?: if (state.busy) "正在核对应用" else "请重新读取应用")
            if (!state.busy && state.device != null) QtTextButton("重新读取") { model.readApp(pkg) }
        } else {
            val actions = listOf(AppAction.OPEN, AppAction.STOP, AppAction.CLEAR_CACHE, AppAction.DISABLE, AppAction.UNINSTALL, AppAction.EXPORT)
                .filter { it in detail.eligibility.allowed && (it != AppAction.OPEN || !detail.archive?.launchers.isNullOrEmpty()) }
            if (actions.isEmpty()) QtNotice(detail.eligibility.reasons.joinToString("  ").ifBlank { "当前应用无可用操作" })
            QtGroup { actions.forEach { action ->
                QtRow(actionLabel(action), danger = action == AppAction.UNINSTALL, enabled = !state.busy,
                    last = action == actions.last(), onClick = {
                        when (action) {
                            AppAction.EXPORT -> export.launch("${pkg}_${detail.state.versionCode}.apk")
                            AppAction.OPEN -> { close(); model.changeApp(action) }
                            else -> {
                                close()
                                confirmation.ask(ConfirmationContent("${actionLabel(action)}？", confirmationDevice(state) + ("目标应用" to pkg),
                                    actionExplanation(action), actionLabel(action), tone = ConfirmationTone.Warning),
                                    { it.matchesConfirmation(state) && it.appDetails == detail }) { model.changeApp(action) }
                            }
                        }
                    })
            } }
        }
    }
}

@Composable fun ManagedAppScreen(state: AssistantState, model: AssistantViewModel, pkg: String, ask: () -> Unit, install: () -> Unit, connect: () -> Unit = {}, performance: () -> Unit = {}) {
    val c = LocalPrototypeColors.current
    val detail = state.appDetails?.takeIf { it.state.packageName == pkg && it.deviceKey == state.device?.key }
    val changes = state.appChanges.filter { it.deviceKey == state.outcomeDeviceKey && it.user == state.outcomeUser && it.pkg == pkg }
    val last = changes.firstOrNull { it.status == "APPLIED" }
    val removed = detail?.state?.installed == false || detail == null && changes.firstOrNull()?.let { !it.expectedInstalled && it.status == "APPLIED" } == true
    val confirmation = LocalConfirmation.current
    var exportKey by rememberSaveable { mutableStateOf("") }
    var exportPkg by rememberSaveable { mutableStateOf("") }
    var renameSheet by rememberSaveable { mutableStateOf(false) }
    val bridgeFrame = state.tvBridge.frame
    val bridgeApp = remember(bridgeFrame?.raw, pkg) {
        bridgeFrame?.managedApps()?.firstOrNull { it.optString("id") == pkg }
            ?: bridgeFrame?.homeApps()?.firstOrNull { it.optString("id") == pkg }
    }
    var renameDraft by rememberSaveable(pkg, bridgeApp?.optString("name")) { mutableStateOf(bridgeApp?.optString("customName").orEmpty().ifBlank { bridgeApp?.optString("name").orEmpty() }) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.bridgeUpload(uri, "cover", "cover.jpg", pkg, apply = true)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri -> if (uri != null) model.exportApk(uri, exportPkg, exportKey) }
    val archive = detail?.archive ?: changes.firstOrNull()?.backup
    Column(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Content), horizontalAlignment = Alignment.CenterHorizontally) {
        ArchiveIcon(archive?.path, 62.dp); QtGap()
        Text(archive?.label ?: changes.firstOrNull()?.label ?: pkg, color = c.ink, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text(pkg, color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    }
    changes.firstOrNull { it.status == "PLANNED" }?.let { pending ->
        QtNotice("上次指令可能已经发出，需重新读取现场。核对不会重发停用或卸载。", true)
        QtGap()
        QtButton("核对待确认变更", enabled = !state.busy && state.device != null) { model.reconcileAppChange(pending.id) }
    }
    if (detail == null) {
        QtGap(QtSpacing.Related)
        QtNotice(if (state.busy) state.phase else "应用身份、签名、当前用户与操作资格尚未核对。")
        QtGap()
        if (state.device == null) QtButton("连接电视并核对", enabled = state.ready && !state.busy, onClick = connect)
        else QtButton("读取应用详情", enabled = !state.busy) { model.readApp(pkg) }
    }
    changes.firstOrNull()?.let { change ->
        QtGap(QtSpacing.Related)
        QtRow("最近处理记录", metadata = recordTime(change.createdAt), value = when {
            change.status == "RESTORED" -> "已恢复"
            change.status != "APPLIED" -> "待核对"
            change.action == "UNINSTALL" -> "当前用户卸载"
            change.action == "DISABLE" -> "停用应用"
            else -> "启用应用"
        }, last = true)
    }
    if (detail != null) QtGroup {
        QtRow("应用来源", value = if (detail.state.system) "系统标记应用" else "用户应用")
        QtRow("应用版本", value = "${detail.state.versionName}  构建 ${detail.state.versionCode}")
        QtRow("当前用户", value = detail.user.toString())
        QtRow("当前状态", value = if (!detail.state.installed) "当前用户已移除" else when (detail.state.enabled) { 0 -> "默认启用状态"; 1 -> "显式启用"; 2, 3, 4 -> "已停用"; else -> "待核对" })
        QtRow("APK 大小", value = archive?.bytes?.let(::formatSize) ?: "分包或未读取")
        QtRow("包签名", value = if (archive != null) "完整签名已核验" else "未核验", last = true)
    }
    val enabled = !state.busy && state.device?.uniqueIdentity == true
    fun confirm(action: AppAction) {
        val source = if (action in setOf(AppAction.RESTORE_ENABLED, AppAction.RESTORE_INSTALLED)) last?.id else null
        confirmation.ask(ConfirmationContent("${actionLabel(action)}？", confirmationDevice(state) + ("目标应用" to pkg),
            actionExplanation(action), actionLabel(action), tone = if (action == AppAction.UNINSTALL) ConfirmationTone.Danger else ConfirmationTone.Normal,
            icon = if (action == AppAction.UNINSTALL) Glyph.Trash else Glyph.Apps),
            { it.matchesConfirmation(state) && it.appDetails == detail && (source == null || it.appChanges.any { change -> change.id == source && change.status == "APPLIED" }) }) { model.changeApp(action, source) }
    }
    if (detail != null) {
        val actions = detail.eligibility.allowed
        QtGap(QtSpacing.Related)
        val recommendation=AppRecommendations.evaluate(RecommendationInput(pkg,detail.state.system,detail.state.versionCode,detail.state.enabled),state.recommendationProfile,state.retainedFunctions,detail)
        QtRow("停用建议",value=recommendation.kind.title,last=true)
        QtNotice(listOf(recommendation.purpose,recommendation.impact,recommendation.reason,recommendation.source,recommendation.recovery).joinToString("\n"))
        if (detail.eligibility.reasons.isNotEmpty()) { QtGap(QtSpacing.Related); QtNotice(detail.eligibility.reasons.joinToString("\n"), true) }
        QtGap()
        PerformanceBaselinePrompt(state,performance)
        Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        if (AppAction.OPEN in actions && archive?.launchers?.isNotEmpty() == true) QtButton("打开应用", enabled = enabled) { model.changeApp(AppAction.OPEN) }
        if (AppAction.CLEAR_CACHE in actions) QtButton("清除缓存", secondary = true, enabled = enabled) { confirm(AppAction.CLEAR_CACHE) }
        if (AppAction.STOP in actions) QtButton("结束运行", secondary = true, enabled = enabled) { confirm(AppAction.STOP) }
        if (AppAction.DISABLE in actions) QtButton("停用此应用", secondary = true, enabled = enabled) { confirm(AppAction.DISABLE) }
        if (AppAction.ENABLE in actions) QtButton("启用此应用", secondary = true, enabled = enabled) { confirm(AppAction.ENABLE) }
        if (last?.action in listOf("DISABLE", "ENABLE") && AppAction.RESTORE_ENABLED in actions) QtButton("恢复原启用状态", secondary = true, enabled = enabled) { confirm(AppAction.RESTORE_ENABLED) }
        if (AppAction.UNINSTALL in actions) QtButton("卸载当前用户应用", secondary = true, danger = true, enabled = enabled) { confirm(AppAction.UNINSTALL) }
        if (!detail.state.installed && last != null && AppAction.RESTORE_INSTALLED in actions) QtButton("恢复当前用户安装", enabled = enabled) { confirm(AppAction.RESTORE_INSTALLED) }
        if (AppAction.EXPORT in actions) QtButton("导出 APK 副本", secondary = true, enabled = !state.busy) {
            exportKey = detail.deviceKey; exportPkg = pkg; export.launch("${pkg}_${detail.state.versionCode}.apk")
        }
        QtTextButton("重新读取状态", enabled = !state.busy) { model.readApp(pkg) }
        }
    }
    if (removed && last?.backup != null) {
        QtGap(QtSpacing.Related)
        QtNotice("APK 副本可重装应用，不能恢复账号、设置和进度。", true)
        QtGap()
        QtButton("从 APK 副本重新安装", enabled = enabled) { model.prepareAppRecovery(last.id); install() }
    }
    val actions = bridgeApp?.optJSONArray("actions")
    if (state.tvBridge.connected && bridgeFrame != null) {
        val available = actions?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
        QtGap(QtSpacing.Section); QtSection("桌面设置"); QtGap(QtSpacing.Text)
        val editable = enabled && !state.tvBridge.syncing
        QtGroup {
            if (actions == null) QtRow("读取桌面应用", enabled = editable, onClick = { model.bridgeApply("apps", "refresh", true, true) })
            available.filter { it.optString("id") in setOf("rename","cover","hide","show","dockAdd","dockRemove","boot","restoreCover") }
                .forEach { item ->
                    val id = item.getString("id")
                    val reason = item.optString("reason")
                    QtRow(item.getString("title"), value = reason.takeIf(String::isNotEmpty), enabled = editable && reason.isEmpty(), onClick = {
                        when (id) {
                            "rename" -> { renameDraft = bridgeApp?.optString("customName").orEmpty(); renameSheet = true }
                            "cover" -> coverPicker.launch(arrayOf("image/*"))
                            else -> model.bridgeApply("apps", id, org.json.JSONObject().put("package", pkg), fullRefresh = true)
                        }
                    })
                }
        }
    }
    if (renameSheet) QtSheet("重命名应用", "留空恢复原名。", { renameSheet = false }) {
        QtField("显示名称", renameDraft, { renameDraft = it.take(40) }, "输入名称", framed = true)
        QtGap()
        QtButton("保存", enabled = !state.tvBridge.syncing && enabled) {
            model.bridgeApply("apps", "renameApp", org.json.JSONObject().put("package", pkg)
                .put("expectedAlias", bridgeApp?.optString("customName").orEmpty()).put("name", renameDraft.trim()), fullRefresh = true) {
                renameSheet = false
            }
        }
    }
    QtGap(QtSpacing.Related)
    AgentTaskPanel(state,model,home.quiet.mobile.ai.BuiltInSkill.Application,{})
    QtRow("询问这个应用", "AI 解释用途、影响与恢复条件", icon = Glyph.Ai, last = true, onClick = ask)
}
@Composable fun ArchiveIcon(path: String?, size: Dp = 29.dp) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching {
            @Suppress("DEPRECATION") val info = path?.let { context.packageManager.getPackageArchiveInfo(it, 0) } ?: return@runCatching null
            val app = info.applicationInfo ?: return@runCatching null
            app.sourceDir = path; app.publicSourceDir = path
            val drawable = app.loadIcon(context.packageManager)
            Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { drawable.setBounds(0, 0, 128, 128); drawable.draw(Canvas(it)) }
        }.getOrNull() }
    }
    if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, Modifier.size(size).clip(RoundedCornerShape(if (size > 40.dp) 17.dp else 6.dp)))
    else QtIconBox(Glyph.Apps, size = size)
}
private fun actionLabel(action: AppAction) = when (action) { AppAction.CLEAR_CACHE -> "清除缓存"; AppAction.OPEN -> "打开应用"; AppAction.STOP -> "结束运行"; AppAction.DISABLE -> "停用应用"; AppAction.ENABLE -> "启用应用"; AppAction.UNINSTALL -> "卸载应用"; AppAction.RESTORE_ENABLED -> "恢复启用状态"; AppAction.RESTORE_INSTALLED -> "恢复当前用户安装"; AppAction.EXPORT -> "导出 APK 副本" }
private fun actionExplanation(action: AppAction) = when (action) {
    AppAction.OPEN -> "在电视当前用户中打开已核对的应用入口。"
    AppAction.CLEAR_CACHE -> "仅清理本应用缓存，保留账号和设置。"
    AppAction.STOP -> "结束此应用运行，保留应用数据。"
    AppAction.DISABLE -> "应用将无法运行，数据保留，可按记录恢复。"
    AppAction.ENABLE -> "将此应用设为启用状态，与恢复原状态分别记录。"
    AppAction.UNINSTALL -> "移除当前用户的应用及数据。APK 副本不能恢复账号与进度。"
    AppAction.RESTORE_ENABLED -> "按记录恢复原启用状态，应用数据保留。"
    AppAction.RESTORE_INSTALLED -> "仅恢复当前用户安装，不恢复已删除的数据。"
    AppAction.EXPORT -> "保存 APK 副本，不包含应用数据。"
}
