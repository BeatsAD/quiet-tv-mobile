package home.quiet.mobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
                QtRow(actionLabel(action), icon = actionGlyph(action), danger = action == AppAction.UNINSTALL, enabled = !state.busy,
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

@Composable fun ManagedAppScreen(state: AssistantState, model: AssistantViewModel, pkg: String, ask: () -> Unit, install: () -> Unit, connect: () -> Unit = {}, performance: () -> Unit = {}, pickIcon: () -> Unit = {}, moveToFolder: () -> Unit = {}) {
    val c = LocalPrototypeColors.current
    val detail = state.appDetails?.takeIf { it.state.packageName == pkg && it.deviceKey == state.device?.key && it.user == state.device.user }
    val listed = state.visibleApps.firstOrNull { it.packageName == pkg }
    val changes = state.appChanges.filter { it.deviceKey == state.outcomeDeviceKey && it.user == state.outcomeUser && it.pkg == pkg }
    val last = changes.firstOrNull { it.status == "APPLIED" }
    val removedByRecord = detail?.state?.installed == false || detail == null && changes.firstOrNull()?.let { !it.expectedInstalled && it.status == "APPLIED" } == true
    val confirmation = LocalConfirmation.current
    var exportKey by rememberSaveable { mutableStateOf("") }
    var exportPkg by rememberSaveable { mutableStateOf("") }
    var renameSheet by rememberSaveable { mutableStateOf(false) }
    val bridgeFrame = state.tvBridge.frame
    val bridgeApp = remember(bridgeFrame?.raw, pkg) {
        bridgeFrame?.managedApps()?.firstOrNull { it.optString("id") == pkg }
            ?: bridgeFrame?.homeApps()?.firstOrNull { it.optString("id") == pkg }
    }
    val removed = removedByRecord || bridgeApp?.optBoolean("installed", true) == false
    var renameDraft by rememberSaveable(pkg, bridgeApp?.optString("name")) { mutableStateOf(bridgeApp?.optString("customName").orEmpty().ifBlank { bridgeApp?.optString("name").orEmpty() }) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.bridgeUpload(uri, "cover", "cover.jpg", pkg, apply = true)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri -> if (uri != null) model.exportApk(uri, exportPkg, exportKey) }
    val archive = detail?.archive ?: changes.firstOrNull()?.backup
    val coverPath = bridgeFrame?.iconTargets()?.firstOrNull { it.optString("id") == pkg }
        ?.let { it.optString("cover").ifBlank { it.optString("icon") } }.orEmpty()
    val displayTitle = bridgeApp?.optString("name")?.takeIf(String::isNotBlank) ?: archive?.label ?: listed?.label ?: changes.firstOrNull()?.label ?: pkg
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).padding(QtSpacing.Content),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related),
    ) {
        if (coverPath.isNotEmpty()) BridgeImage(coverPath, model, Modifier.size(65.dp, 42.dp).clip(RoundedCornerShape(8.dp))) {
            ArchiveIcon(archive?.path, 40.dp)
        } else if (archive == null && listed?.icon != null) ListedAppIcon(listed.icon)
        else ArchiveIcon(archive?.path, 54.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
            Text(displayTitle, color = c.ink, fontSize = QtType.Title3.fontSize, lineHeight = QtType.Title3.lineHeight, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                (detail?.state?.system ?: listed?.system)?.let { if (it) "预装应用" else "用户应用" },
                (detail?.state?.versionName ?: listed?.versionName)?.takeIf(String::isNotBlank)?.let { "v$it" },
                (archive?.bytes ?: listed?.bytes)?.let(::formatSize),
                "上次读取".takeIf { detail == null && state.showingCachedApps && listed != null },
            ).joinToString("  ")
            if (meta.isNotEmpty()) Text(meta, color = c.muted, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pkg, color = c.tertiary, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    changes.firstOrNull { it.status == "PLANNED" }?.let { pending ->
        QtGap(QtSpacing.Related)
        QtNotice("上次指令可能已经发出，需重新读取现场。核对不会重发停用或卸载。", true)
        QtGap()
        QtButton("核对待确认变更", enabled = !state.busy && state.device != null) { model.reconcileAppChange(pending.id) }
    }
    if (detail == null) {
        QtGap(QtSpacing.Related)
        if (state.activeTask == "READ_APP") QtNotice(state.phase)
        QtGap()
        if (state.device == null) QtButton("连接电视并核对", enabled = state.ready && !state.busy, onClick = connect)
        else QtButton("核对管理权限", enabled = !state.busy) { model.readApp(pkg) }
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
        // 高频 4 枚运行控制快捷栏（统一 Lucide 线性图标，零冗余瀑布）
        val canOpen = AppAction.OPEN in actions && archive?.launchers?.isNotEmpty() == true
        val canClear = AppAction.CLEAR_CACHE in actions
        val canStop = AppAction.STOP in actions
        val canToggleEnable = AppAction.DISABLE in actions || AppAction.ENABLE in actions
        val isDisabling = AppAction.DISABLE in actions
        val quickTiles = listOf(
            Quad("打开", Glyph.Play, c.accent, canOpen to { model.changeApp(AppAction.OPEN) }),
            Quad("清缓存", Glyph.Eraser, c.accent, canClear to { confirm(AppAction.CLEAR_CACHE) }),
            Quad("停止", Glyph.Stop, c.warning, canStop to { confirm(AppAction.STOP) }),
            Quad(if (isDisabling) "停用" else "启用", if (isDisabling) Glyph.Ban else Glyph.Success, if (isDisabling) c.danger else c.good,
                canToggleEnable to { confirm(if (isDisabling) AppAction.DISABLE else AppAction.ENABLE) }),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            quickTiles.forEach { (label, icon, tint, pair) ->
                val (tileEnabled, onClick) = pair
                Column(
                    Modifier.weight(1f).height(76.dp).alpha(if (enabled && tileEnabled) 1f else 0.38f)
                        .clip(RoundedCornerShape(14.dp)).background(c.surface)
                        .clickable(enabled = enabled && tileEnabled, role = Role.Button, onClick = onClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline, Alignment.CenterVertically),
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        QtIcon(icon, color = tint, size = 18.dp)
                    }
                    Text(label, color = c.ink, fontSize = QtType.Caption.fontSize, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
    val actions = bridgeApp?.optJSONArray("actions")
    if (state.tvBridge.connected && bridgeFrame != null) {
        val available = actions?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
        QtGap(QtSpacing.Section); QtSection("外观与桌面"); QtGap(QtSpacing.Text)
        val editable = enabled && !state.tvBridge.syncing
        val folderAvailable = bridgeFrame.bool("appFolders", "enabled") && bridgeFrame.folderApps().any { it.optString("id") == pkg }
        val folder = bridgeFrame.domain("appFolders").objectList("folders").firstOrNull { entry ->
            val members = entry.optJSONArray("apps")
            (0 until (members?.length() ?: 0)).any { members?.optString(it) == pkg }
        }
        QtGroup {
            if (actions == null && !removed) QtRow("读取桌面应用", enabled = editable, last = true, onClick = { model.bridgeApply("apps", "refresh", true, true) })
            val order = listOf("cover", "rename", "dockAdd", "dockRemove", "boot", "hide", "show")
            val catalogTarget = bridgeFrame.iconTargets().firstOrNull { it.optString("id") == pkg }
            val shown = available.filter { it.optString("id") in order }.sortedBy { order.indexOf(it.optString("id")) }
            shown.forEachIndexed { idx, item ->
                val id = item.getString("id")
                val reason = item.optString("reason")
                val title = when (id) {
                    "cover" -> "更换图标"
                    "dockAdd" -> "固定到首页 Dock"
                    "dockRemove" -> "移出首页 Dock"
                    "boot" -> "开机自动进入"
                    "hide" -> "从桌面隐藏"
                    else -> item.getString("title")
                }
                val value = reason.takeIf(String::isNotEmpty)
                    ?: if (id == "cover" && catalogTarget?.optBoolean("customCover") == true) "自定义图标" else null
                QtRow(title, value = value, enabled = editable && reason.isEmpty(), last = idx == shown.lastIndex && !folderAvailable, onClick = {
                    when (id) {
                        "rename" -> { renameDraft = bridgeApp?.optString("customName").orEmpty(); renameSheet = true }
                        "cover" -> if (catalogTarget != null) pickIcon() else coverPicker.launch(arrayOf("image/*"))
                        else -> model.bridgeApply("apps", id, org.json.JSONObject().put("package", pkg), fullRefresh = true)
                    }
                })
            }
            if (folderAvailable) QtRow("移到文件夹", value = folder?.optString("name"), icon = Glyph.Files,
                enabled = editable, last = true, onClick = moveToFolder)
        }
    }
    if (detail != null) {
        val actions = detail.eligibility.allowed
        val recommendation = AppRecommendations.evaluate(RecommendationInput(pkg, detail.state.system, detail.state.versionCode, detail.state.enabled), state.recommendationProfile, state.retainedFunctions, detail)
        var showAdvice by rememberSaveable(pkg) { mutableStateOf(false) }
        QtGap(QtSpacing.Section)
        QtSection("安装与管理"); QtGap(QtSpacing.Text)
        QtGroup {
            if (AppAction.EXPORT in actions) {
                QtRow("导出 APK 副本", value = archive?.bytes?.let(::formatSize), enabled = !state.busy, onClick = {
                    exportKey = detail.deviceKey; exportPkg = pkg; export.launch("${pkg}_${detail.state.versionCode}.apk")
                })
            }
            QtRow("停用建议", value = recommendation.kind.title, onClick = { showAdvice = !showAdvice })
            if (last?.action in listOf("DISABLE", "ENABLE") && AppAction.RESTORE_ENABLED in actions) {
                QtRow("恢复原启用状态", enabled = enabled, onClick = { confirm(AppAction.RESTORE_ENABLED) })
            }
            if (!detail.state.installed && last != null && AppAction.RESTORE_INSTALLED in actions) {
                QtRow("恢复当前用户安装", enabled = enabled, onClick = { confirm(AppAction.RESTORE_INSTALLED) })
            }
            QtRow("重新读取状态", enabled = !state.busy, last = AppAction.UNINSTALL !in actions, onClick = { model.readApp(pkg) })
            if (AppAction.UNINSTALL in actions) {
                QtRow("卸载应用", danger = true, enabled = enabled, last = true, onClick = { confirm(AppAction.UNINSTALL) })
            }
        }
        if (showAdvice) {
            QtGap(QtSpacing.Text)
            QtNotice(listOf(recommendation.purpose, recommendation.impact, recommendation.reason, recommendation.source, recommendation.recovery).joinToString("\n"))
        }
        if (detail.eligibility.reasons.isNotEmpty()) { QtGap(QtSpacing.Related); QtNotice(detail.eligibility.reasons.joinToString("\n"), true) }
        QtGap(QtSpacing.Related)
        PerformanceBaselinePrompt(state, performance)
        changes.firstOrNull()?.let { change ->
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("最近处理记录", metadata = recordTime(change.createdAt), value = when {
                    change.status == "RESTORED" -> "已恢复"
                    change.status != "APPLIED" -> "待核对"
                    change.action == "UNINSTALL" -> "当前用户卸载"
                    change.action == "DISABLE" -> "停用应用"
                    else -> "启用应用"
                }, last = true)
            }
        }
    }
    if (removed && last?.backup != null) {
        QtGap(QtSpacing.Related)
        QtNotice("APK 副本可重装应用，不能恢复账号、设置和进度。", true)
        QtGap()
        QtButton("从 APK 副本重新安装", enabled = enabled) { model.prepareAppRecovery(last.id); install() }
    }
    if (renameSheet) QtSheet("重命名应用", "留空恢复原名。", { renameSheet = false }) {
        QtField("显示名称", renameDraft, { renameDraft = it.take(40) }, "输入名称")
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
private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
private fun actionGlyph(action: AppAction) = when (action) {
    AppAction.OPEN -> Glyph.Play
    AppAction.CLEAR_CACHE -> Glyph.Eraser
    AppAction.STOP -> Glyph.Stop
    AppAction.DISABLE -> Glyph.Ban
    AppAction.ENABLE -> Glyph.Success
    AppAction.UNINSTALL -> Glyph.Trash
    AppAction.EXPORT -> Glyph.Download
    else -> Glyph.Restore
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
