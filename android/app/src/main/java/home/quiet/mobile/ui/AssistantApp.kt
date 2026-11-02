package home.quiet.mobile.ui

import android.content.pm.PackageManager
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.data.Preferences
import home.quiet.mobile.task.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Tab(val route: String, val title: String, val icon: ImageVector)
private val tabs = listOf(Tab("home", "电视", Icons.Outlined.Tv), Tab("personal", "个性化", Icons.Outlined.AutoAwesome),
    Tab("apps", "应用", Icons.Outlined.GridView), Tab("files", "文件", Icons.Outlined.FolderOpen), Tab("tools", "工具", Icons.Outlined.Tune))

@Composable fun AssistantApp(model: AssistantViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var route by rememberSaveable { mutableStateOf("home") }
    var selected by rememberSaveable { mutableStateOf("home") }
    val history = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf<String>() }
    var deviceMenu by remember { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("5555") }
    var auto by rememberSaveable { mutableStateOf(true) }
    var selectedFile by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingPermission by remember { mutableStateOf("search") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { if (pendingPermission == "search") model.search() else model.connect(host, port) }
        else notice = "局域网访问尚未获准，可在手机设置中允许后重试。"
    }
    fun networkAction(action: String) {
        focus.clearFocus()
        if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED) {
            pendingPermission = action; permission.launch("android.permission.ACCESS_LOCAL_NETWORK")
        } else if (action == "search") model.search() else model.connect(host, port)
    }
    fun go(next: String, root: Boolean = false) {
        focus.clearFocus(); model.stopSearch()
        if (root) { history.clear(); selected = next } else if (route != next) history.add(route)
        route = next
    }
    fun back() { focus.clearFocus(); model.stopSearch(); route = history.removeLastOrNull() ?: selected }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            selectedFile = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0) ?: "已选文件"
                        val size = if (cursor.isNull(1)) "大小未读取" else "${cursor.getLong(1)} 字节"
                        "$name  $size"
                    } else null
                } }.getOrNull() ?: "文件信息读取失败，请重新选择"
            }
        }
    }
    val reportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val content = buildString {
                appendLine("QuietTV 助手 ${BuildConfig.VERSION_NAME}")
                appendLine("本机操作记录  不含设备地址、密钥及配对码")
                state.records.forEach { appendLine("${time(it.updatedAt)}  ${it.title}  ${status(it.state)}\n${it.detail}") }
            }
            val saved = withContext(Dispatchers.IO) { runCatching {
                requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(content) }
            }.isSuccess }
            notice = if (saved) "记录已保存到所选位置" else "保存未完成，请检查文件位置"
        }
    }
    BackHandler(enabled = history.isNotEmpty()) { back() }
    LaunchedEffect(route) { if (route == "connect" && auto) networkAction("search") }
    LaunchedEffect(state.device) { if (state.device != null && route == "connect") { history.clear(); route = "home"; selected = "home" } }
    LaunchedEffect(state.preferences.dark) {
        val style = if (state.preferences.dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (context as? ComponentActivity)?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    AssistantTheme(state.preferences.dark) {
        val palette = MaterialTheme.colorScheme
        Scaffold(containerColor = if (route == "home" && !state.preferences.dark) Color.White else palette.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                NavigationBar(containerColor = palette.background, tonalElevation = 0.dp) {
                    tabs.forEach { tab -> NavigationBarItem(selected = selected == tab.route,
                        onClick = { go(tab.route, root = true) },
                        icon = { Icon(tab.icon, contentDescription = null) }, label = { Text(tab.title, fontSize = 12.sp, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent,
                            selectedIconColor = palette.primary, selectedTextColor = palette.primary,
                            unselectedIconColor = palette.onSurfaceVariant, unselectedTextColor = palette.onSurfaceVariant)) }
                }
            }) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (route in tabs.map(Tab::route)) {
                        if (route == "home") Row(Modifier.padding(horizontal = 8.dp)) {
                            Text("Quiet", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            Text("TV", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                        }
                    } else {
                        TextButton(onClick = { back() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null); Text("返回")
                        }
                        Text(pageTitle(route), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (route) {
                        "home" -> {
                            Row(Modifier.fillMaxWidth().clickable { deviceMenu = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(state.device?.model ?: "尚未连接电视", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Icon(Icons.Outlined.KeyboardArrowDown, null)
                            }
                            Text(if (state.device == null) "局域网连接" else "局域网已连接  Android ${state.device!!.release}  当前用户 ${state.device!!.user}", color = palette.onSurfaceVariant, fontSize = 13.sp)
                            Box(Modifier.fillMaxWidth().height(238.dp), contentAlignment = Alignment.Center) {
                                Image(painterResource(if (state.preferences.dark) R.drawable.tv_coast_dark else R.drawable.tv_coast_light), "电视连接预览", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                Surface(color = Color(0xEE080E18), shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth(.76f).heightIn(min = 112.dp)) {
                                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(if (state.device == null) Icons.Outlined.Link else Icons.Outlined.CheckCircle, null, tint = Color(0xFF80C1FF))
                                        Text(if (state.device != null) "设备信息已读取" else if (state.busy) state.phase else "等待连接电视", color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(if (state.device == null) "连接后核对设备与管理能力" else "QuietTV 安装状态尚未检查", color = Color(0xFFBDC6D5), fontSize = 12.sp)
                                    }
                                }
                            }
                            Text("下一步", color = palette.onSurfaceVariant, fontSize = 14.sp)
                            Text(if (state.device == null) "开始使用 QuietTV" else "核对电视信息", fontSize = 29.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (state.device == null) "手机与电视接入同一局域网，并在电视上开启 ADB 调试。" else "已读取当前设备与安卓用户。安装和桌面配置将在后续开发阶段开放。", color = palette.onSurfaceVariant)
                            Action(if (state.busy) "正在核对" else if (state.device == null) "连接电视" else "查看设备信息", enabled = state.ready && !state.busy) {
                                if (state.device == null) go("connect") else go("device")
                            }
                            if (state.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Action("停止连接", secondary = true) { model.disconnect() } }
                            TextButton(onClick = { go("guide") }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("如何开启电视 ADB") }
                            if (state.device == null && state.cached != null) Hint("上次读取：${state.cached!!.model}  ${time(state.cached!!.readAt)}。连接后会重新核对，不自动恢复会话。")
                        }
                        "connect" -> {
                            Heading("连接电视", "自动搜索广播服务，或输入电视 IP 与调试端口。")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = auto, onClick = { auto = true; networkAction("search") }, label = { Text("自动搜索") }, modifier = Modifier.heightIn(min = 48.dp))
                                FilterChip(selected = !auto, onClick = { auto = false; model.stopSearch() }, label = { Text("IP 连接") }, modifier = Modifier.heightIn(min = 48.dp))
                            }
                            if (auto) {
                                if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(state.searchMessage, color = palette.onSurfaceVariant)
                                state.discoveries.forEach { found -> SettingRow(found.name, "${found.host}:${found.port}", Icons.Outlined.Tv) {
                                    host = found.host; port = found.port.toString(); auto = false
                                } }
                                Action("重新搜索", enabled = !state.busy, secondary = true) { networkAction("search") }
                                TextButton(onClick = { auto = false; model.stopSearch() }) { Text("使用 IP 连接") }
                            } else {
                                OutlinedTextField(host, { host = it }, label = { Text("电视 IP 地址") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                                OutlinedTextField(port, { port = it }, label = { Text("ADB 连接端口") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                Action(if (state.busy) "正在连接" else "连接并核对", enabled = state.ready && !state.busy) { networkAction("connect") }
                            }
                            if (state.busy) { Hint(state.phase); Action("停止连接", secondary = true) { model.disconnect() } }
                            Hint("当前开发包支持传统 TCP ADB。TLS 无线配对尚未开放，请使用电视实际支持的连接方式。")
                            SettingRow("电视端调试设置", "首次开启需使用电视遥控器", Icons.AutoMirrored.Outlined.HelpOutline) { go("guide") }
                        }
                        "personal" -> PersonalScreen(state.preferences, model::setPreview)
                        "apps" -> AppsScreen(state, model::readApps)
                        "files" -> {
                            Heading("文件", "选择手机文件，准备发送到电视。")
                            Action("发到电视", secondary = true) { filePicker.launch(arrayOf("*/*")) }
                            selectedFile?.let { SettingRow("已选择文件", it, Icons.AutoMirrored.Outlined.InsertDriveFile) }
                            Hint("当前已接入系统文件选择器，传输与电视目录浏览尚未开放。选择文件不会上传或安装。")
                        }
                        "tools" -> {
                            Heading("工具", "日常控制与维护，按需使用。")
                            GroupTitle("电视控制")
                            Group {
                                SettingRow("ADB 工具", "连接、授权与只读检查", Icons.Outlined.Security) { go("adb") }
                                SettingRow("遥控器", "按键通道尚未开放", Icons.Outlined.SettingsRemote) { notice = "遥控器将在受约束输入通道完成后开放。" }
                                SettingRow("屏幕截图", "截图读取尚未开放", Icons.Outlined.Image) { notice = "截图功能将在真实读取通道完成后开放。" }
                                SettingRow("设备信息", "型号、系统与当前用户", Icons.Outlined.Info) { go("device") }
                            }
                            GroupTitle("维护与恢复")
                            Group {
                                SettingRow("恢复中心", "按具体记录核对恢复条件", Icons.Outlined.Restore) { go("recovery") }
                                SettingRow("Tailscale 组网", "两端内置通道待接入", Icons.Outlined.Link) { go("remote") }
                                SettingRow("操作记录", "${state.records.size} 条本机记录", Icons.Outlined.History) { go("records") }
                            }
                            GroupTitle("偏好与 AI")
                            Group {
                                SettingRow("AI 助手", "模型服务尚未接入", Icons.Outlined.AutoAwesome) { go("ai") }
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("深色外观", Modifier.weight(1f)); Switch(state.preferences.dark, model::setDark, modifier = Modifier.semantics { contentDescription = "深色外观" })
                                }
                            }
                            GroupTitle("支持与信息")
                            Group {
                                SettingRow("关于", BuildConfig.VERSION_NAME, Icons.Outlined.Info) { go("about") }
                                SettingRow("版本更新", "更新渠道尚未配置", Icons.Outlined.SystemUpdate) { notice = "当前未配置助手发布清单，无法检查新版本。" }
                                SettingRow("帮助反馈", "查看说明与导出本机记录", Icons.AutoMirrored.Outlined.HelpOutline) { go("help") }
                            }
                        }
                        "device" -> DeviceScreen(state)
                        "adb" -> {
                            Heading("ADB 工具", "手机会话与电视调试分别管理。")
                            SettingRow("管理连接", if (state.device == null) "未连接" else "已连接")
                            SettingRow("当前阶段", state.phase)
                            Action("连接电视", enabled = !state.busy) { go("connect") }
                            if (state.device != null || state.busy) Action("断开手机连接", secondary = true) { model.disconnect() }
                            SettingRow("电视端开启指引", "首次开启与再次授权", Icons.AutoMirrored.Outlined.HelpOutline) { go("guide") }
                            Hint("断开手机会话不会关闭电视调试服务。当前未开放电视网络 ADB 关闭动作。")
                        }
                        "records" -> {
                            Heading("操作记录", "保存在这台手机，重新打开后可继续查看。")
                            if (state.records.isEmpty()) Hint("还没有操作记录。连接和核对后的结果会出现在这里。")
                            state.records.forEach { record -> Group { SettingRow(record.title, "${status(record.state)}  ${time(record.updatedAt)}\n${record.detail}", Icons.Outlined.History) } }
                            Action("保存记录文本", secondary = true) { reportPicker.launch("QuietTV助手_操作记录.txt") }
                        }
                        "guide" -> {
                            Heading("电视端调试设置", "先在电视上开启实际支持的调试入口。")
                            Hint("1  在电视设置中查找开发者选项或厂商网络调试设置。\n\n2  开启调试，确认电视 IP 与实际连接端口。5555 仅是常见端口。\n\n3  返回助手连接，在电视上允许此手机的调试请求。")
                            Hint("没有已授权通道时，手机无法仅凭 IP 开启电视 ADB。不同固件入口不同，不要按品牌套用未经核对的步骤。")
                            Action("返回连接") { if (history.lastOrNull() == "connect") back() else go("connect") }
                        }
                        "recovery" -> {
                            Heading("恢复中心", "只恢复有记录且与当前设备匹配的变更。")
                            Hint("当前没有本助手产生的电视写入变更，暂无可恢复项目。设备查询记录不会被当作恢复基线。")
                            SettingRow("查看操作记录", icon = Icons.Outlined.History) { go("records") }
                        }
                        "remote" -> { Heading("Tailscale 组网", "开启远程访问后，在外也能管理家里的电视。")
                            Hint("两端内置节点、扫码绑定与电视桥接尚未接入。当前可使用局域网连接；不会打开 VPN 或改动电视网络。") }
                        "ai" -> { Heading("AI 助手", "基础连接与管理无需模型账号。")
                            Hint("模型服务与受约束工具编排尚未接入。当前不收集 API Key，不向外部模型发送设备信息。") }
                        "about" -> { Heading("QuietTV 助手", "用手机连接和管理安卓电视。")
                            Group { SettingRow("版本", BuildConfig.VERSION_NAME); SettingRow("构建号", BuildConfig.VERSION_CODE.toString()); SettingRow("应用身份", BuildConfig.APPLICATION_ID) } }
                        "help" -> { Heading("帮助反馈", "先查看当前阶段与操作记录。")
                            SettingRow("电视端调试指引", icon = Icons.AutoMirrored.Outlined.HelpOutline) { go("guide") }
                            Hint("当前开发阶段开放五入口、主题与本机预览、传统 ADB 身份查询、应用包列表及持久记录。电视写入功能分阶段接入。")
                            Action("保存操作记录", secondary = true) { reportPicker.launch("QuietTV助手_操作记录.txt") } }
                    }
                    state.error?.let { Text(it, color = palette.error, fontSize = 14.sp) }
                }
            }
        }
        if (deviceMenu) AlertDialog(onDismissRequest = { deviceMenu = false }, title = { Text("你的电视") },
            text = { Text(state.device?.model ?: "连接后核对当前设备，历史记录独立保留。") },
            confirmButton = { TextButton(onClick = { deviceMenu = false; go("connect") }) { Text("连接电视") } },
            dismissButton = { TextButton(onClick = { deviceMenu = false; if (state.device != null) model.disconnect() }) { Text(if (state.device != null) "断开连接" else "关闭") } })
        notice?.let { message -> AlertDialog(onDismissRequest = { notice = null }, title = { Text("QuietTV 助手") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("知道了") } }) }
    }
}

@Composable private fun PersonalScreen(preferences: Preferences, change: (Preferences) -> Unit) {
    Heading("个性化", "壁纸、屏保与桌面显示，随调整即时预览。")
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF597C84), Color(0xFF1A304B)))), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = if (preferences.gallery) Alignment.CenterHorizontally else Alignment.Start) {
            Text(if (preferences.gallery) "艺术画廊" else "欢迎回家", color = Color.White, fontSize = 23.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(4) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = .2f)), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.GridView, null, tint = Color.White) }
            } }
        }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = (100 - preferences.brightness) / 100f)))
    }
    Hint("仅预览  尚未连接电视设置接口")
    Group {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("艺术画廊布局", Modifier.weight(1f)); Switch(preferences.gallery, { change(preferences.copy(gallery = it)) }, modifier = Modifier.semantics { contentDescription = "艺术画廊布局" })
        }
        Column(Modifier.padding(16.dp)) {
            Text("亮度  ${preferences.brightness}%")
            Slider(value = preferences.brightness.toFloat(), onValueChange = { change(preferences.copy(brightness = it.toInt())) }, valueRange = 20f..100f, steps = 15, modifier = Modifier.semantics { contentDescription = "预览亮度" })
        }
    }
    Group {
        SettingRow("壁纸", "素材导入与电视应用尚未开放", Icons.Outlined.Wallpaper)
        SettingRow("屏保", "等待电视能力与当前设置读取", Icons.Outlined.Slideshow)
        SettingRow("桌面显示", "当前仅预览布局与亮度", Icons.Outlined.Tv)
    }
}

@Composable private fun AppsScreen(state: AssistantState, refresh: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf("全部") }
    Heading("应用", "当前安卓用户的真实应用包列表。")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("全部", "用户应用", "预装应用", "已处理").forEach { label ->
            FilterChip(selected = label == filter, onClick = { filter = label }, label = { Text(label, fontSize = 12.sp) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
    if (state.device == null) Hint("连接电视后读取列表。没有读取结果不表示电视上没有应用。")
    else {
        Action(if (state.busy) "正在读取" else "读取应用列表", enabled = !state.busy) { refresh() }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val apps = state.apps.filter { when (filter) { "用户应用" -> !it.system; "预装应用" -> it.system; "已处理" -> false; else -> true } }
        if (filter == "已处理") Hint("还没有通过本助手处理的应用。")
        else if (state.appsRead && apps.isEmpty()) Hint("当前分类没有读取到应用。")
        apps.forEach { app -> SettingRow(app.packageName, "${if (app.system) "系统标记应用" else "用户应用"}  只读\n名称、版本及操作资格待进一步核对", Icons.Outlined.Apps) }
        Hint("当前只读取包标识与系统标记。停用、卸载及恢复尚未开放，系统标记不代表可处理资格。")
    }
}

@Composable private fun DeviceScreen(state: AssistantState) {
    Heading("设备信息", if (state.device == null) "尚未连接，当前没有现场读取结果。" else "来自当前 ADB 会话的读取结果。")
    state.device?.let { d -> Group {
        SettingRow("设备", "${d.manufacturer}  ${d.model}"); SettingRow("Android", "${d.release}  API ${d.api}")
        SettingRow("系统 ABI", d.abi); SettingRow("当前用户", d.user.toString()); SettingRow("读取时间", time(d.readAt))
        SettingRow("设备绑定", if (d.uniqueIdentity) "已读取稳定标识" else "唯一标识缺失  未保存绑定")
    } }
    Hint("设备信息读取不代表 QuietTV 已安装、电视已亮屏或桌面配置已通过。")
}

@Composable private fun Heading(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold); Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}
@Composable private fun GroupTitle(value: String) { Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) }
@Composable private fun Group(content: @Composable ColumnScope.() -> Unit) { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface), content = content) }
@Composable private fun Hint(value: String) { Text(value, fontSize = 14.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) }
@Composable private fun SettingRow(title: String, detail: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).let { if (onClick == null) it else it.clickable(onClick = onClick) }
    Row(modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF087DF0)), contentAlignment = Alignment.Center) { Icon(it, null, tint = Color.White, modifier = Modifier.size(21.dp)) } }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(title, fontSize = 17.sp); detail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp) } }
        if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun Action(title: String, enabled: Boolean = true, secondary: Boolean = false, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = if (secondary) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface)
            else ButtonDefaults.buttonColors(containerColor = Color(0xFF0071E3), contentColor = Color.White)) { Text(title, fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp)) }
}
private fun pageTitle(route: String) = mapOf("connect" to "连接电视", "adb" to "ADB 工具", "guide" to "电视端调试设置", "device" to "设备信息", "records" to "操作记录", "recovery" to "恢复中心", "remote" to "Tailscale 组网", "ai" to "AI 助手", "about" to "关于", "help" to "帮助反馈")[route] ?: "QuietTV 助手"
private fun status(state: String) = when (state) { "COMPLETED" -> "已完成"; "FAILED" -> "未完成"; "UNKNOWN" -> "结果待核对"; "INTERRUPTED" -> "已中断"; "AUTHORIZING" -> "等待授权"; "READING" -> "正在读回"; else -> "进行中" }
private fun time(value: Long) = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(value))
