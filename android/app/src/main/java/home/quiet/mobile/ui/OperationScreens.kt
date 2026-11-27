package home.quiet.mobile.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.adb.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable fun FilesScreen(
    state: AssistantState,
    model: AssistantViewModel,
    history: () -> Unit,
    connect: () -> Unit,
    open: (RemoteFile, String) -> Unit,
    back: (() -> Unit)? = null,
    manage: () -> Unit = connect,
) {
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pickerKey by rememberSaveable { mutableStateOf("") }
    var pickerMode by rememberSaveable { mutableStateOf("") }
    var pickerUser by rememberSaveable { mutableIntStateOf(-1) }
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fileMode by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("adb") }
    var sort by rememberSaveable { mutableStateOf("名称") }
    var sorting by rememberSaveable { mutableStateOf(false) }
    val frame = state.tvBridge.frame?.takeIf { state.tvBridge.connected }
    val mode = if (frame == null) "adb" else fileMode
    val filesDomain = frame?.domain("files")
    val syncing = state.tvBridge.syncing
    var browseSource by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("usb") }
    val showTime = mode != "grid"
    val options = if (showTime) listOf("名称", "大小", "时间") else listOf("名称", "大小")
    val activeSort = sort.takeIf { it in options } ?: options.first()
    if (sorting) QtSheet("排序方式", "", { sorting = false }) {
        QtGroup {
            options.forEachIndexed { index, option ->
                QtRow(option, value = if (option == activeSort) "已选" else null, last = index == options.lastIndex,
                    onClick = { sort = option; sorting = false })
            }
        }
    }
    val send = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (model.state.value.device?.let { it.key == pickerKey && it.user == pickerUser } != true) return@launch
            preparing = true
            val name = withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull() }
            if (name == null) error = "无法读取文件名称，请重新选择"
            else if (pickerMode == "received") {
                if (model.state.value.device?.let { it.key == pickerKey && it.user == pickerUser } == true &&
                    model.state.value.tvBridge.connected) {
                    model.bridgeUpload(uri, "file", name, apply = false)
                }
            } else model.pushFile(uri, name, pickerKey)
            preparing = false
        }
    }
    val canBrowse = state.device != null && !state.busy
    val canRefresh = canBrowse && (mode == "adb" || !syncing)
    val parent = RemotePaths.parent(state.fileDirectory)
    BackHandler(mode == "adb" && canBrowse && parent != null) { parent?.let(model::readFiles) }
    fun refresh() {
        when (mode) {
            "received" -> model.refreshTvBridge(full = true)
            "grid" -> model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource)
                .put("id", filesDomain?.optString("fileFolderId").orEmpty()), fullRefresh = true)
            else -> model.readFiles()
        }
    }
    val scroll = LocalPageScroll.current ?: rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pinFooter = constraints.hasBoundedHeight
        Column(if (pinFooter) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            if (back != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Text),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).semantics { contentDescription = "返回" }
                        .clickable(role = Role.Button, onClick = back), contentAlignment = Alignment.Center) {
                        QtIcon(Glyph.Back, size = 20.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("文件", style = QtType.Headline, color = c.ink,
                            modifier = Modifier.padding(start = QtSpacing.Inline, top = QtSpacing.Text))
                        CurrentTelevision(state, Modifier.fillMaxWidth(), manage = manage)
                    }
                    Box(Modifier.size(48.dp).semantics { contentDescription = "刷新电视目录" }
                        .clickable(enabled = canRefresh, role = Role.Button) { refresh() },
                        contentAlignment = Alignment.Center) {
                        QtIcon(Glyph.Refresh, color = if (canRefresh) c.accent else c.muted, size = 20.dp)
                    }
                    QtTextButton("记录", modifier = Modifier, onClick = history)
                }
            } else {
                QtTextButton("传输记录", onClick = history)
            }
            val body = if (pinFooter) Modifier.weight(1f).verticalScroll(scroll) else Modifier
            Column(body.fillMaxWidth().padding(horizontal = QtSpacing.Content)) fileBody@ {
                if (frame != null) {
                    QtSegments(listOf("ADB 目录", "已接收", "本地 / U 盘"), when (fileMode) { "received" -> "已接收"; "grid" -> "本地 / U 盘"; else -> "ADB 目录" }) { chosen ->
                        fileMode = when (chosen) { "已接收" -> "received"; "本地 / U 盘" -> "grid"; else -> "adb" }
                        if (fileMode == "grid") model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource).put("id", ""), fullRefresh = true)
                    }
                    QtGap(QtSpacing.Related)
                    if (mode != "adb" && filesDomain != null) {
                        QtTextButton(activeSort, icon = Glyph.ChevronDown, modifier = Modifier) { sorting = true }
                        if (fileMode == "received") {
                            val received = sortedBridgeFiles(frame, "receivedFiles", activeSort)
                            if (received.isEmpty()) QtEmpty("暂无已接收文件", "发送到电视的文件会显示在这里。", illustration = EmptyIllustration.Folder)
                            else received.forEach { item ->
                                val id = item.optString("id")
                                val name = item.optString("name")
                                val isApk = name.endsWith(".apk", true)
                                QtGroup {
                                    QtRow(name, detail = formatSize(item.optLong("bytes")), icon = if (isApk) Glyph.Package else Glyph.File)
                                    Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Text)) {
                                        if (isApk) Box(Modifier.weight(1f)) {
                                            QtTextButton("在电视安装", enabled = !syncing) { model.bridgeApply("files", "install", id) }
                                        }
                                        Box(Modifier.weight(1f)) {
                                            QtTextButton("删除", danger = true, enabled = !syncing) {
                                                confirmation.ask(ConfirmationContent("删除接收文件？", confirmationDevice(state) + ("文件" to name),
                                                    "删除后无法从电视接收箱恢复。", "删除", tone = ConfirmationTone.Danger),
                                                    { it.matchesConfirmation(state) && it.tvBridge.frame?.domainRevision("files") == frame.domainRevision("files") }) {
                                                    model.bridgeApply("files", "remove", id, fullRefresh = true)
                                                }
                                            }
                                        }
                                    }
                                }
                                QtGap(QtSpacing.Related)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                                Box(Modifier.weight(1f)) {
                                    QtButton("U 盘", secondary = browseSource != "usb", enabled = !syncing) {
                                        browseSource = "usb"
                                        model.bridgeApply("files", "browse", org.json.JSONObject().put("source", "usb").put("id", ""), fullRefresh = true)
                                    }
                                }
                                Box(Modifier.weight(1f)) {
                                    QtButton("本地存储", secondary = browseSource != "local", enabled = !syncing) {
                                        browseSource = "local"
                                        model.bridgeApply("files", "browse", org.json.JSONObject().put("source", "local").put("id", ""), fullRefresh = true)
                                    }
                                }
                            }
                            QtGap(QtSpacing.Related)
                            val folderName = filesDomain.optString("fileFolder")
                            val parentId = filesDomain.optString("fileParent")
                            if (folderName.isNotBlank()) Text("当前位置  $folderName", fontSize = QtType.Caption.fontSize, color = c.muted)
                            if (filesDomain.optString("fileFolderId").isNotBlank()) {
                                QtGap(QtSpacing.Text)
                                QtRow("返回上一级", icon = Glyph.Up, last = true, enabled = !syncing, onClick = {
                                    model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource).put("id", parentId), fullRefresh = true)
                                })
                            }
                            val entries = sortedBridgeFiles(frame, "sourceFiles", activeSort)
                            QtGap(QtSpacing.Related)
                            if (entries.isEmpty()) {
                                QtEmpty(if (filesDomain.optString("fileBrowseStatus") == "permission") "需在电视授予目录权限" else "目录为空或未检测到 U 盘", "可切换本地存储或 ADB 目录浏览。", illustration = EmptyIllustration.Folder)
                            } else {
                                entries.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                                        pair.forEach { entry ->
                                            val isDir = entry.optBoolean("directory")
                                            val id = entry.optString("id")
                                            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(c.surface)
                                                .clickable(enabled = !syncing) {
                                                    if (isDir) model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource).put("id", id), fullRefresh = true)
                                                }.padding(QtSpacing.Related), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                                                QtIconBox(if (isDir) Glyph.Files else if (entry.optString("name").endsWith(".apk", true)) Glyph.Package else Glyph.File, size = 34.dp)
                                                Text(entry.optString("name"), fontSize = QtType.Footnote.fontSize, maxLines = 2, color = c.ink)
                                                Text(if (isDir) "文件夹" else formatSize(entry.optLong("bytes")), fontSize = QtType.Caption.fontSize, color = c.muted)
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                    QtGap(QtSpacing.Related)
                                }
                            }
                        }
                        return@fileBody
                    }
                }
                val parts = state.fileDirectory.split('/').filter { it.isNotEmpty() }
                QtGap(QtSpacing.Text)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        (listOf("根目录" to "/") + parts.mapIndexed { i, part -> part to "/${parts.take(i + 1).joinToString("/")}" }).forEachIndexed { i, (label, path) ->
                            if (i > 0) Text("›", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically))
                            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = canBrowse, role = Role.Button) { model.readFiles(path) }.padding(horizontal = QtSpacing.Text), contentAlignment = Alignment.Center) {
                                Text(label, color = if (path == state.fileDirectory) c.muted else c.accent, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
                            }
                        }
                    }
                    QtTextButton(activeSort, icon = Glyph.ChevronDown, modifier = Modifier) { sorting = true }
                }
                if (state.device != null) {
                    QtGap(QtSpacing.Text)
                    parent?.let { QtRow("返回上一级", it, icon = Glyph.Up, last = true, enabled = canBrowse, onClick = { model.readFiles(it) }) }
                    if (state.filesRead && state.files.isEmpty()) { QtGap(QtSpacing.Related); QtEmpty("文件夹为空", illustration = EmptyIllustration.Folder) }
                    val ordered = state.files.sortedWith(compareByDescending<RemoteFile> { it.directory }.then(
                        when (sort) {
                            "大小" -> compareByDescending { it.bytes }
                            "时间" -> compareByDescending { it.modified }
                            else -> compareBy { it.name.lowercase() }
                        }))
                    QtGroup { ordered.forEachIndexed { i, file -> QtRow(file.name, if (file.directory || file.symbolicLink) null else formatSize(file.bytes), value = if (file.directory) "文件夹" else if (file.symbolicLink) "链接" else if (!file.regular) "只读" else null,
                        icon = if (file.directory || file.symbolicLink) Glyph.Files else if (file.name.endsWith(".apk", true)) Glyph.Package else if (file.name.substringAfterLast('.').lowercase() in listOf("jpg", "jpeg", "png", "webp")) Glyph.Image else Glyph.Record,
                        minHeight = 68.dp, last = i == state.files.lastIndex, onClick = if (canBrowse) ({
                            if (file.directory || file.symbolicLink) model.readFiles(file.path) else open(file, state.device.key)
                        }) else null) } }
                }
                QtGap(if (state.device == null || state.filesRead && state.files.isEmpty()) QtSpacing.Section else QtSpacing.Content)
                if (state.fileDirectory != RemotePaths.DOWNLOAD) Text("文件发送至 /sdcard/Download", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
                if (state.busy) { QtGap(QtSpacing.Related); QtTextButton("停止任务并断开连接") { confirmation.stopTask(state, model) } }
                FileTransferNotice(state)
                if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
                error?.let { QtGap(QtSpacing.Text); Text(it, color = c.danger, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight) }

            }
            Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
                val device = state.device
                if (device == null) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
                else if (mode != "grid") QtButton(
                    if (preparing) "正在读取手机文件" else "发送文件到电视",
                    enabled = device.uniqueIdentity && !state.busy && !preparing && (mode != "received" || !syncing),
                ) {
                    pickerKey = device.key
                    pickerUser = device.user
                    pickerMode = mode
                    send.launch(arrayOf("*/*"))
                }
            }
        }
    }
}
internal fun sortedBridgeFiles(frame: home.quiet.mobile.personal.TvBridgeFrame, key: String, sort: String): List<org.json.JSONObject> {
    val files = frame.domain("files").optJSONArray(key) ?: return emptyList()
    val byName = compareBy<org.json.JSONObject> { it.optString("name").lowercase() }
    val order = when (sort) {
        "大小" -> compareByDescending<org.json.JSONObject> { it.optLong("bytes") }.then(byName)
        "时间" -> compareByDescending<org.json.JSONObject> { it.optLong("created") }.then(byName)
        else -> byName
    }
    return (0 until files.length()).mapNotNull(files::optJSONObject)
        .sortedWith(compareByDescending<org.json.JSONObject> { it.optBoolean("directory") }.then(order))
}

@Composable fun FileTransfersScreen(state: AssistantState) {

    val records = state.records.filter { it.kind in listOf("PUSH_FILE", "PULL_FILE", "DELETE_FILE") }
    QtGap(if (records.isEmpty()) QtSpacing.Section else QtSpacing.Content)
    if (records.isEmpty()) QtEmpty("暂无传输记录", illustration = EmptyIllustration.Records)
    else records.forEach { QtRow(it.title, listOfNotNull(recordObject(it), recordTime(it.updatedAt)).joinToString("\n"), value = recordStatus(it.state), icon = Glyph.Record, last = true) }
    FileTransferNotice(state)
}
@Composable private fun FileTransferNotice(state: AssistantState) {
    if (state.records.any { it.kind in listOf("PUSH_FILE", "PULL_FILE", "DELETE_FILE") && it.state == "UNKNOWN" && (state.device == null || it.deviceKey == state.device.key) }) {
        QtGap(QtSpacing.Related)
        QtNotice(if (state.device == null) "连接原设备后核对传输结果。" else "请刷新目录，核对上次传输结果。", true)
    }
}
@Composable fun FileDetailScreen(state: AssistantState, model: AssistantViewModel, file: RemoteFile?, deviceKey: String, back: () -> Unit, install: () -> Unit) {
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && file != null) model.pullFile(file, uri, deviceKey)
    }
    if (file == null) { QtGap(QtSpacing.Section); QtEmpty("文件信息不可用", "返回目录，重新读取当前设备。", illustration = EmptyIllustration.Pending); QtGap(QtSpacing.Section); QtButton("返回文件列表", onClick = back); return }
    val supported = RemotePaths.isDownloadFile(file.path) && file.regular
    val enabled = state.device?.key == deviceKey && !state.busy && supported
    val canDelete = enabled && state.device?.uniqueIdentity == true
    Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(c.surface), contentAlignment = Alignment.Center) { QtIcon(Glyph.File, size = 38.dp) }
    QtGap()
    Text(file.name, color = c.ink, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight, fontWeight = FontWeight.SemiBold)
    Text(formatSize(file.bytes), color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text, bottom = QtSpacing.Content))
    QtRow("位置", detail = file.path, last = true)
    if (!supported) { QtGap(QtSpacing.Related); QtNotice("此位置仅支持浏览和查看文件信息。"); return }
    QtGap()
    QtButton(if (state.busy) state.phase else "保存到手机", enabled = enabled) { save.launch(file.name) }
    if (file.name.endsWith(".apk", true)) {
        QtGap(QtSpacing.Related)
        QtButton("安装此 APK", enabled = enabled && file.regular) { model.prepareRemoteApk(file, deviceKey); install() }
        QtGap(QtSpacing.Related)
        QtNotice("APK 传输后仍需单独安装。")
    }
    QtGap(QtSpacing.Related)
    QtButton("删除此文件", secondary = true, danger = true, enabled = canDelete) {
        confirmation.ask(ConfirmationContent("删除这个文件？", confirmationDevice(state) + ("文件位置" to file.path),
            "删除后无法恢复。", "删除文件", "保留文件", ConfirmationTone.Danger, Glyph.Trash),
            { it.matchesConfirmation(state) && it.device?.key == deviceKey && it.files.any { current -> current == file } }) {
            model.deleteFile(file, deviceKey); back()
        }
    }
}
@Composable fun RemoteControlScreen(
    state: AssistantState,
    model: AssistantViewModel,
    connect: () -> Unit,
    screenshot: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    val haptic = LocalHapticFeedback.current
    var entry by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf(false) }
    var power by rememberSaveable(state.device?.key) { mutableStateOf(false) }
    var numbers by rememberSaveable { mutableStateOf(false) }
    var padMode by rememberSaveable { mutableStateOf("方向键") }
    if (entry) TextEntrySheet(state, model) { entry = false }
    if (power) PowerMenu(state, model, { power = false }, { power = false; connect() })
    val enabled = state.device?.uniqueIdentity == true && !state.busy
    fun press(key: RemoteKey) {
        if (!enabled) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        model.sendKey(key)
    }
    if (numbers) QtSheet("数字键盘", "", { numbers = false }) {
        RemoteKey.entries.filter { it.name.startsWith("Digit") }.sortedBy { (it.code - 8 + 10) % 10 }
            .chunked(3).forEach { keys ->
                Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                    keys.forEach { key ->
                        Box(Modifier.weight(1f)) {
                            QtButton((key.code - 7).toString(), enabled = enabled, secondary = true) { press(key) }
                        }
                    }
                }
                QtGap(QtSpacing.Text)
            }
    }
    if (state.device == null) {
        QtButton("连接电视", onClick = connect)
        QtGap(QtSpacing.Related)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
        listOf(
            Triple("电源", Glyph.Power, { power = true }),
            Triple("输入", Glyph.Keyboard, { entry = true }),
            Triple("数字", Glyph.Apps, { numbers = true }),
            Triple("截屏", Glyph.Camera, screenshot),
            Triple("设置", Glyph.Tools, { press(RemoteKey.Settings) }),
        ).forEach { (label, icon, act) ->
            val tint = if (label == "电源") c.danger else c.accent
            Column(
                Modifier.weight(1f).height(68.dp).alpha(if (enabled || label == "电源") 1f else 0.42f)
                    .clip(RoundedCornerShape(14.dp)).background(c.surface)
                    .clickable(enabled = enabled || label == "电源", role = Role.Button, onClick = act),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline, Alignment.CenterVertically),
            ) {
                QtIcon(icon, color = tint, size = 19.dp)
                Text(label, color = if (label == "电源") c.danger else c.ink, fontSize = QtType.Caption.fontSize, fontWeight = FontWeight.Medium)
            }
        }
    }

    QtGap(QtSpacing.Content)

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.width(200.dp)) {
            QtSegments(listOf("方向键", "触控板"), padMode) { padMode = it }
        }
        if (padMode == "方向键") {
            Box(
                Modifier.size(224.dp).clip(CircleShape).background(c.surface).border(0.5.dp, c.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                RemoteButton("向上", Glyph.Up, enabled, Modifier.align(Alignment.TopCenter).padding(top = 10.dp), circle = true) { model.sendKey(RemoteKey.Up) }
                RemoteButton("向下", Glyph.Down, enabled, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), circle = true) { model.sendKey(RemoteKey.Down) }
                RemoteButton("向左", Glyph.Left, enabled, Modifier.align(Alignment.CenterStart).padding(start = 10.dp), circle = true) { model.sendKey(RemoteKey.Left) }
                RemoteButton("向右", Glyph.Right, enabled, Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), circle = true) { model.sendKey(RemoteKey.Right) }
                Box(
                    Modifier.size(82.dp).alpha(if (enabled) 1f else 0.42f).clip(CircleShape).background(c.accent)
                        .clickable(enabled = enabled, role = Role.Button) { press(RemoteKey.Select) }
                        .semantics { contentDescription = "确定" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("OK", color = Color.White, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Box(
                Modifier.fillMaxWidth().height(224.dp).clip(RoundedCornerShape(22.dp)).background(c.surface).border(0.5.dp, c.line, RoundedCornerShape(22.dp))
                    .semantics {
                        contentDescription = "触控板，滑动选择方向，轻点确定"
                        onClick("确定") { if (enabled) press(RemoteKey.Select); enabled }
                    }
                    .pointerInput(state.device?.key, state.device?.user) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val up = waitForUpOrCancellation()
                            if (up != null && model.state.value.device?.uniqueIdentity == true) {
                                val delta = up.position - down.position
                                press(when {
                                    delta.getDistance() < viewConfiguration.touchSlop -> RemoteKey.Select
                                    abs(delta.x) >= abs(delta.y) -> if (delta.x < 0) RemoteKey.Left else RemoteKey.Right
                                    else -> if (delta.y < 0) RemoteKey.Up else RemoteKey.Down
                                })
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("滑动切换方向  轻点确定", color = c.muted, fontSize = QtType.Footnote.fontSize)
            }
        }
    }

    QtGap(QtSpacing.Content)

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        listOf(
            Triple("返回", Glyph.Back, RemoteKey.Back),
            Triple("HOME", Glyph.Home, RemoteKey.Home),
            Triple("菜单", Glyph.Menu, RemoteKey.Menu),
        ).forEach { (label, icon, key) ->
            Column(
                Modifier.weight(1f).height(68.dp).alpha(if (enabled) 1f else 0.42f)
                    .clip(RoundedCornerShape(14.dp)).background(c.surface)
                    .clickable(enabled = enabled, role = Role.Button) { press(key) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline, Alignment.CenterVertically),
            ) {
                QtIcon(icon, color = c.accent, size = 20.dp)
                Text(label, color = c.ink, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.Medium)
            }
        }
    }

    QtGap(QtSpacing.Related)

    val audio = state.tvBridge.frame?.domain("audio")
    val hasVolume = state.tvBridge.connected && audio?.optBoolean("available") == true
    val curVol = audio?.optInt("volume", 0) ?: 0
    val maxVol = audio?.optInt("maximum", 15)?.coerceAtLeast(1) ?: 15
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Row(
            Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(14.dp)).background(c.surface).padding(horizontal = QtSpacing.Text),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(c.soft).clickable(enabled = enabled, role = Role.Button) { press(RemoteKey.VolumeDown) }.semantics { contentDescription = "音量减" }, contentAlignment = Alignment.Center) {
                Text("−", color = c.ink, fontSize = QtType.Title3.fontSize)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("音量", color = c.muted, fontSize = QtType.Caption.fontSize)
                Text(if (hasVolume) "$curVol" else "VOL", color = c.ink, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(c.soft).clickable(enabled = enabled, role = Role.Button) { press(RemoteKey.VolumeUp) }.semantics { contentDescription = "音量加" }, contentAlignment = Alignment.Center) {
                Text("+", color = c.ink, fontSize = QtType.Title3.fontSize)
            }
        }
        Row(
            Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(14.dp)).background(c.surface).padding(horizontal = QtSpacing.Text),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(c.soft).clickable(enabled = enabled, role = Role.Button) { press(RemoteKey.ChannelDown) }.semantics { contentDescription = "下一频道" }, contentAlignment = Alignment.Center) {
                QtIcon(Glyph.Down, color = c.ink, size = 16.dp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("频道", color = c.muted, fontSize = QtType.Caption.fontSize)
                Text("CH", color = c.ink, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(c.soft).clickable(enabled = enabled, role = Role.Button) { press(RemoteKey.ChannelUp) }.semantics { contentDescription = "上一频道" }, contentAlignment = Alignment.Center) {
                QtIcon(Glyph.Up, color = c.ink, size = 16.dp)
            }
        }
    }

    if (hasVolume) {
        QtGap(QtSpacing.Related)
        QtGroup {
            Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
                Row { Text("实时音量", Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize); Text("$curVol / $maxVol", color = c.muted, fontSize = QtType.Footnote.fontSize) }
                QtGap(QtSpacing.Text)
                QtRangeSlider("电视音量", curVol, 0, maxVol, 1) { model.bridgeApply("audio", "volume", it) }
            }
        }
    }
    if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
}
@Composable private fun RemoteButton(label: String, icon: Glyph, enabled: Boolean, modifier: Modifier = Modifier, circle: Boolean = false, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val active by rememberUpdatedState(enabled)
    val press by rememberUpdatedState(action)
    Box(modifier.size(if (circle) 52.dp else 64.dp).clip(if (circle) CircleShape else RoundedCornerShape(14.dp))
        .background(if (circle) Color.Transparent else c.surface)
        .semantics { contentDescription = label; role = Role.Button
            if (!enabled) disabled()
            onClick { if (active) press(); active }
        }.pointerInput(label) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (!active) return@awaitEachGesture
                down.consume()
                var repeated = false
                val repeat = scope.launch {
                    delay(viewConfiguration.longPressTimeoutMillis)
                    while (true) {
                        if (active) { repeated = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress); press() }
                        delay(180)
                    }
                }
                try {
                    val up = waitForUpOrCancellation()
                    if (up != null && !repeated && active) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); press() }
                    up?.consume()
                } finally { repeat.cancel() }
            }
        }, contentAlignment = Alignment.Center) { QtIcon(icon, color = if (enabled) c.muted else c.tertiary, size = 22.dp) }
}
@Composable fun ScreenshotScreen(state: AssistantState, model: AssistantViewModel, connect: () -> Unit) {
    val c = LocalPrototypeColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val capture = state.capture?.takeIf { it.deviceKey == state.device?.key }
    val bitmap by produceState<android.graphics.Bitmap?>(null, capture?.path) { value = withContext(Dispatchers.IO) { capture?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2 }) } } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val path = pending; pending = null
        if (uri != null && path != null) scope.launch {
            val okay = withContext(Dispatchers.IO) { runCatching { File(path).inputStream().use { source -> requireNotNull(context.contentResolver.openOutputStream(uri)).use { source.copyTo(it) } } }.isSuccess }
            result = if (okay) "截图已保存到所选手机位置" else "截图保存未完成，请重新选择位置"
        }
    }
    if (bitmap != null) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TvPreviewColors.Night).padding(6.dp)) {
            Image(bitmap!!.asImageBitmap(), "已读取的电视截图", Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Fit)
        }
        val dimensions = remember(capture?.path) {
            BitmapFactory.Options().also { options ->
                options.inJustDecodeBounds = true
                BitmapFactory.decodeFile(capture?.path, options)
            }.takeIf { it.outWidth > 0 && it.outHeight > 0 }?.let { "${it.outWidth} × ${it.outHeight}" }
        }
        Text(listOfNotNull(dimensions, recordTime(capture!!.createdAt)).joinToString("  "), color = c.muted,
            style = QtType.Caption, modifier = Modifier.padding(top = QtSpacing.Text))
    } else if (state.device == null) QtEmpty("电视未连接", "连接后获取电视画面。", illustration = EmptyIllustration.Connection)
    else QtEmpty("尚未获取电视画面", illustration = EmptyIllustration.Media)
    QtGap(QtSpacing.Content)
    if (state.device == null) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) {
            QtButton(if (state.busy) "读取中…" else if (bitmap == null) "获取截图" else "重新截屏", enabled = !state.busy, onClick = model::screenshot)
        }
        Box(Modifier.weight(1f)) {
            QtButton("保存到手机", secondary = true, enabled = capture != null && bitmap != null && !state.busy) {
                pending = capture?.path; save.launch("QuietTV_截图_${capture?.createdAt}.png")
            }
        }
    }
    result?.let { QtGap(QtSpacing.Related); QtNotice(it) }
}
internal fun formatSize(value: Long) = when { value < 1024 -> "$value 字节"; value < 1024 * 1024 -> String.format(java.util.Locale.CHINA, "%.1f KB", value / 1024.0); else -> String.format(java.util.Locale.CHINA, "%.1f MB", value / 1048576.0) }
