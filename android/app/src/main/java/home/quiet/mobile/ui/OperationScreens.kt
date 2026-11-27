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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { QtHeading("文件", "电视目录与 2.1.1 共享浏览") }
        Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = history).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("传输记录", color = c.accent, fontSize = 14.sp, lineHeight = 22.sp)
        }
    }
    var fileMode by rememberSaveable { mutableStateOf("adb") }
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
                val received = filesDomain.optJSONArray("receivedFiles")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
                if (received.isEmpty()) QtEmpty("暂无已接收文件", "发送到电视的文件会显示在这里。", illustration = EmptyIllustration.Folder)
                else received.forEach { item ->
                    val id = item.optString("id")
                    val name = item.optString("name")
                    val isApk = name.endsWith(".apk", true)
                    QtGroup {
                        QtRow(name, detail = formatSize(item.optLong("bytes")), icon = if (isApk) Glyph.Package else Glyph.File)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                            if (isApk) Box(Modifier.weight(1f)) {
                                QtTextButton("在电视安装", enabled = !syncing) { model.bridgeApply("files", "install", id) }
                            }
                            Box(Modifier.weight(1f)) {
                                QtTextButton("删除", danger = true, enabled = !syncing) { model.bridgeApply("files", "remove", id, fullRefresh = true) }
                            }
                        }
                    }
                    QtGap(QtSpacing.Related)
                }
                QtGap()
                QtButton("发送文件到电视（2.1.1 接收箱）", enabled = !syncing) { bridgeSend.launch(arrayOf("*/*")) }
            } else {
                var browseSource by rememberSaveable { mutableStateOf("usb") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                val folderName = filesDomain.optString("browseFolder", "")
                val parentId = filesDomain.optString("browseParent", "")
                if (folderName.isNotBlank()) Text("当前位置  $folderName", fontSize = 12.sp, color = c.muted)
                if (parentId.isNotBlank()) {
                    QtGap(QtSpacing.Text)
                    QtRow("返回上一级", icon = Glyph.Up, last = true, enabled = !syncing, onClick = {
                        model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource).put("id", parentId), fullRefresh = true)
                    })
                }
                val entries = filesDomain.optJSONArray("browseEntries")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
                QtGap(QtSpacing.Related)
                if (entries.isEmpty()) {
                    QtEmpty(if (filesDomain.optString("browseStatus") == "permission") "需在电视授予目录权限" else "目录为空或未检测到 U 盘", "可切换本地存储或 ADB 目录浏览。", illustration = EmptyIllustration.Folder)
                } else {
                    entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { entry ->
                                val isDir = entry.optBoolean("directory")
                                val id = entry.optString("id")
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(c.surface)
                                    .clickable(enabled = !syncing) {
                                        if (isDir) model.bridgeApply("files", "browse", org.json.JSONObject().put("source", browseSource).put("id", id), fullRefresh = true)
                                    }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    QtIconBox(if (isDir) Glyph.Files else if (entry.optString("name").endsWith(".apk", true)) Glyph.Package else Glyph.File, size = 34.dp)
                                    Text(entry.optString("name"), fontSize = 14.sp, maxLines = 2, color = c.ink)
                                    Text(if (isDir) "文件夹" else formatSize(entry.optLong("bytes")), fontSize = 11.sp, color = c.muted)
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
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (listOf("电视根目录" to "/") + parts.mapIndexed { i, part -> part to "/${parts.take(i + 1).joinToString("/")}" }).forEachIndexed { i, (label, path) ->
            if (i > 0) Text("/", color = c.muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically))
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = canBrowse, role = Role.Button) { model.readFiles(path) }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (path == state.fileDirectory) c.muted else c.accent, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
    }
    if (state.device == null) { QtGap(QtSpacing.Section); QtEmpty("电视未连接", "连接后查看电视文件。", illustration = EmptyIllustration.Connection) }
    else {
        QtGap()
        QtButton(if (state.busy) state.phase else "读取电视目录", secondary = true, enabled = !state.busy, onClick = { model.readFiles() })
        Spacer(Modifier.height(12.dp))
        parent?.let { QtRow("返回上一级", it, icon = Glyph.Up, last = true, enabled = canBrowse, onClick = { model.readFiles(it) }) }
        if (state.filesRead && state.files.isEmpty()) { QtGap(QtSpacing.Related); QtEmpty("文件夹为空", illustration = EmptyIllustration.Folder) }
        QtGroup { state.files.forEachIndexed { i, file -> QtRow(file.name, if (file.directory || file.symbolicLink) null else formatSize(file.bytes), value = if (file.directory) "文件夹" else if (file.symbolicLink) "链接" else if (!file.regular) "只读" else null,
            icon = if (file.directory || file.symbolicLink) Glyph.Files else if (file.name.endsWith(".apk", true)) Glyph.Package else if (file.name.substringAfterLast('.').lowercase() in listOf("jpg", "jpeg", "png", "webp")) Glyph.Image else Glyph.Record,
            minHeight = 68.dp, last = i == state.files.lastIndex, onClick = if (canBrowse) ({
                if (file.directory || file.symbolicLink) model.readFiles(file.path) else open(file, state.device.key)
            }) else null) } }
    }
    QtGap(if (state.device == null || state.filesRead && state.files.isEmpty()) QtSpacing.Section else QtSpacing.Content)
    if (state.device == null) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
    else QtButton(if (preparing) "正在读取手机文件" else "发到电视", enabled = state.device.uniqueIdentity && !state.busy && !preparing) { pickerKey = state.device.key; send.launch(arrayOf("*/*")) }
    if (state.fileDirectory != RemotePaths.DOWNLOAD) Text("文件发送至 /sdcard/Download", color = c.muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
    if (state.busy) { QtGap(QtSpacing.Related); QtTextButton("停止任务并断开连接") { confirmation.stopTask(state, model) } }
    FileTransferNotice(state)
    if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
    error?.let { QtGap(QtSpacing.Text); Text(it, color = c.danger, fontSize = 14.sp, lineHeight = 22.sp) }
 }
@Composable fun FileTransfersScreen(state: AssistantState) {
    QtHeading("传输记录")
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
    Text(file.name, color = c.ink, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
    Text(formatSize(file.bytes), color = c.muted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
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
@Composable fun RemoteControlScreen(state: AssistantState, model: AssistantViewModel) {
    val c = LocalPrototypeColors.current
    var text by rememberSaveable { mutableStateOf("") }
    QtHeading(detail = "${state.device?.model ?: "尚未连接电视"}  方向、HOME、返回与文字输入")
    QtGap()
    Text(state.feedback ?: if (state.busy) state.phase else "点击按键后，请在电视上观察效果。", color = c.muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.fillMaxWidth())
    val enabled = state.device?.uniqueIdentity == true && !state.busy
    QtGap()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RemoteButton("向上", Glyph.Up, enabled) { model.sendKey(RemoteKey.Up) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { QtButton("音量 −", secondary = true, enabled = enabled) { model.sendKey(RemoteKey.VolumeDown) } }
        Column(Modifier.weight(1f)) { QtButton("音量 +", secondary = true, enabled = enabled) { model.sendKey(RemoteKey.VolumeUp) } }
    }
    val audio = state.tvBridge.frame?.domain("audio")
    if (state.tvBridge.connected && audio?.optBoolean("available") == true) {
        QtGap(QtSpacing.Related)
        val maxVol = audio.optInt("maximum", 15).coerceAtLeast(1)
        val curVol = audio.optInt("volume", 0)
        QtGroup {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row { Text("实时音量调节", Modifier.weight(1f), color = c.ink, fontSize = 15.sp); Text("$curVol / $maxVol", color = c.muted, fontSize = 13.sp) }
                QtGap(QtSpacing.Text)
                QtRangeSlider("电视音量", curVol, 0, maxVol, 1) { model.bridgeApply("audio", "volume", it) }
            }
        }
    }
    QtGap()
    QtField("输入文字", text, { text = it.take(200) }, "在电视已选中的输入框中发送")
    QtGap()
    QtButton("发送文字", enabled = enabled && text.isNotBlank()) { model.sendText(text) }
    QtGap(QtSpacing.Related)
    QtNotice("支持英文、数字与符号，暂不支持中文。")
    if (state.device?.uniqueIdentity == false) { QtGap(QtSpacing.Related); QtNotice("缺少稳定设备标识，当前保持只读。") }
}
@Composable private fun RemoteButton(label: String, icon: Glyph, enabled: Boolean, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(c.surface).border(1.dp, c.line, RoundedCornerShape(16.dp))
        .clickable(enabled, role = Role.Button, onClick = action).semantics { contentDescription = label }, contentAlignment = Alignment.Center) { QtIcon(icon, color = if (enabled) c.accent else c.muted) }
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
        Text("读取时间  ${recordTime(capture!!.createdAt)}", color = c.muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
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
