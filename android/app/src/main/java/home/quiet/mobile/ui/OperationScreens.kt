package home.quiet.mobile.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
@Composable fun FilesScreen(state: AssistantState, model: AssistantViewModel, history: () -> Unit, connect: () -> Unit, open: (RemoteFile, String) -> Unit) {
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pickerKey by rememberSaveable { mutableStateOf("") }
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fileMode by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("adb") }
    var sort by rememberSaveable { mutableStateOf("名称") }
    val showTime = fileMode != "grid" || !state.tvBridge.connected
    val activeSort = if (!showTime && sort == "时间") "名称" else sort
    val send = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            preparing = true
            val name = withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull() }
            if (name == null) error = "无法读取文件名称，请重新选择" else model.pushFile(uri, name, pickerKey)
            preparing = false
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        QtMenu("排序", if (showTime) listOf("名称", "大小", "时间") else listOf("名称", "大小"), activeSort) { sort = it }
        Spacer(Modifier.weight(1f))
        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = history).padding(horizontal = QtSpacing.Text), contentAlignment = Alignment.Center) {
            Text("传输记录", color = c.accent, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        }
    }
    if (state.tvBridge.connected && state.tvBridge.frame != null) {
        QtGap(QtSpacing.Text)
        QtSegments(listOf("ADB 目录", "已接收", "本地 / U 盘"), when (fileMode) { "received" -> "已接收"; "grid" -> "本地 / U 盘"; else -> "ADB 目录" }) { chosen ->
            fileMode = when (chosen) { "已接收" -> "received"; "本地 / U 盘" -> "grid"; else -> "adb" }
            if (fileMode == "grid") model.bridgeApply("files", "browse", org.json.JSONObject().put("source", "usb").put("id", ""), fullRefresh = true)
        }
        QtGap(QtSpacing.Related)
        if (fileMode != "adb") {
            val frame = state.tvBridge.frame
            val filesDomain = frame.domain("files")
            val syncing = state.tvBridge.syncing
            val bridgeSend = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    val name = runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull() ?: "file.bin"
                    model.bridgeUpload(uri, "file", name, "", apply = false)
                }
            }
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
                QtGap()
                QtButton("发送文件到电视（2.1.1 接收箱）", enabled = !syncing) { bridgeSend.launch(arrayOf("*/*")) }
            } else {
                var browseSource by rememberSaveable { mutableStateOf("usb") }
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
            return
        }
    }
    val canBrowse = state.device != null && !state.busy
    val parent = RemotePaths.parent(state.fileDirectory)
    BackHandler(canBrowse && parent != null) { parent?.let { model.readFiles(it) } }
    val parts = state.fileDirectory.split('/').filter { it.isNotEmpty() }
    QtGap(QtSpacing.Text)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
        (listOf("电视根目录" to "/") + parts.mapIndexed { i, part -> part to "/${parts.take(i + 1).joinToString("/")}" }).forEachIndexed { i, (label, path) ->
            if (i > 0) Text("/", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically))
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = canBrowse, role = Role.Button) { model.readFiles(path) }.padding(horizontal = QtSpacing.Text), contentAlignment = Alignment.Center) {
                Text(label, color = if (path == state.fileDirectory) c.muted else c.accent, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
            }
        }
    }
    if (state.device != null) {
        QtGap()
        QtButton(if (state.busy) state.phase else "读取电视目录", secondary = true, enabled = !state.busy, onClick = { model.readFiles() })
        Spacer(Modifier.height(12.dp))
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
    if (state.device == null) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
    else QtButton(if (preparing) "正在读取手机文件" else "发到电视", enabled = state.device.uniqueIdentity && !state.busy && !preparing) { pickerKey = state.device.key; send.launch(arrayOf("*/*")) }
    if (state.fileDirectory != RemotePaths.DOWNLOAD) Text("文件发送至 /sdcard/Download", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    if (state.busy) { QtGap(QtSpacing.Related); QtTextButton("停止任务并断开连接") { confirmation.stopTask(state, model) } }
    FileTransferNotice(state)
    if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
    error?.let { QtGap(QtSpacing.Text); Text(it, color = c.danger, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight) }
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
@Composable fun RemoteControlScreen(state: AssistantState, model: AssistantViewModel, connect: () -> Unit = {}) {
    val c = LocalPrototypeColors.current
    var entry by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf(false) }
    var power by rememberSaveable(state.device?.key) { mutableStateOf(false) }
    if (entry) TextEntrySheet(state, model) { entry = false }
    if (power) PowerMenu(state, model, { power = false }, { power = false; connect() })
    if (state.device == null) QtButton("连接电视", onClick = connect)
    val enabled = state.device?.uniqueIdentity == true && !state.busy
    QtGap()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        RemoteButton("向上", Glyph.Up, enabled) { model.sendKey(RemoteKey.Up) }
        Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            RemoteButton("向左", Glyph.Left, enabled) { model.sendKey(RemoteKey.Left) }
            RemoteButton("确定", Glyph.Check, enabled) { model.sendKey(RemoteKey.Select) }
            RemoteButton("向右", Glyph.Right, enabled) { model.sendKey(RemoteKey.Right) }
        }
        RemoteButton("向下", Glyph.Down, enabled) { model.sendKey(RemoteKey.Down) }
    }
    QtGap(QtSpacing.Section)
    QtGroup {
        QtRow("HOME", icon = Glyph.Home, enabled = enabled, onClick = { model.sendKey(RemoteKey.Home) })
        QtRow("返回", icon = Glyph.Back, enabled = enabled, onClick = { model.sendKey(RemoteKey.Back) })
        QtRow("菜单", icon = Glyph.Menu, enabled = enabled, last = true, onClick = { model.sendKey(RemoteKey.Menu) })
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Column(Modifier.weight(1f)) { QtButton("音量 −", secondary = true, enabled = enabled) { model.sendKey(RemoteKey.VolumeDown) } }
        Column(Modifier.weight(1f)) { QtButton("音量 +", secondary = true, enabled = enabled) { model.sendKey(RemoteKey.VolumeUp) } }
    }
    val audio = state.tvBridge.frame?.domain("audio")
    if (state.tvBridge.connected && audio?.optBoolean("available") == true) {
        QtGap(QtSpacing.Related)
        val maxVol = audio.optInt("maximum", 15).coerceAtLeast(1)
        val curVol = audio.optInt("volume", 0)
        QtGroup {
            Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
                Row { Text("实时音量调节", Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize); Text("$curVol / $maxVol", color = c.muted, fontSize = QtType.Subhead.fontSize) }
                QtGap(QtSpacing.Text)
                QtRangeSlider("电视音量", curVol, 0, maxVol, 1) { model.bridgeApply("audio", "volume", it) }
            }
        }
    }
    QtGap()
    RemoteExtras(state, model)
    QtGap()
    QtGroup {
        QtRow("电源", enabled = enabled, onClick = { power = true })
        QtRow("输入文字", enabled = enabled, last = true, onClick = { entry = true })
    }
    if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
}
@Composable private fun RemoteButton(label: String, icon: Glyph, enabled: Boolean, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val active by rememberUpdatedState(enabled)
    val press by rememberUpdatedState(action)
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(c.surface)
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
        }, contentAlignment = Alignment.Center) { QtIcon(icon, color = if (enabled) c.accent else c.muted) }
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
        Image(bitmap!!.asImageBitmap(), "已读取的电视截图", Modifier.fillMaxWidth().aspectRatio(bitmap!!.width.toFloat() / bitmap!!.height), contentScale = ContentScale.Fit)
        Text("读取时间  ${recordTime(capture!!.createdAt)}", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    } else if (state.device == null) QtEmpty("电视未连接", "连接后获取电视画面。", illustration = EmptyIllustration.Connection)
    else QtEmpty("尚未获取电视画面", "获取一次当前电视画面。", illustration = EmptyIllustration.Media)
    QtGap(if (bitmap == null) QtSpacing.Section else QtSpacing.Content)
    if (state.device == null) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
    else QtButton(if (state.busy) "正在读取画面" else if (bitmap == null) "获取电视画面" else "刷新电视画面", enabled = !state.busy, onClick = model::screenshot)
    QtGap(QtSpacing.Related)
    QtButton("保存到手机", secondary = true, enabled = capture != null && bitmap != null && !state.busy) { pending = capture?.path; save.launch("QuietTV_截图_${capture?.createdAt}.png") }
    result?.let { QtGap(QtSpacing.Related); QtNotice(it) }
}
internal fun formatSize(value: Long) = when { value < 1024 -> "$value 字节"; value < 1024 * 1024 -> String.format(java.util.Locale.CHINA, "%.1f KB", value / 1024.0); else -> String.format(java.util.Locale.CHINA, "%.1f MB", value / 1048576.0) }
