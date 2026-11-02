package home.quiet.mobile.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val rootRoutes = setOf("home", "personal", "apps", "files", "tools")
@Composable fun AssistantApp(model: AssistantViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var route by rememberSaveable { mutableStateOf("home") }
    var selected by rememberSaveable { mutableStateOf("home") }
    val bodyScroll = rememberSaveable(route, saver = ScrollState.Saver) { ScrollState(0) }
    val history = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf<String>() }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("5555") }
    var auto by rememberSaveable { mutableStateOf(true) }
    var pairing by rememberSaveable { mutableStateOf(false) }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var pendingPermission by remember { mutableStateOf("search") }
    var appPackage by rememberSaveable { mutableStateOf("") }
    var filePath by rememberSaveable { mutableStateOf("") }
    var fileDeviceKey by rememberSaveable { mutableStateOf("") }
    var report by remember { mutableStateOf("") }
    var selectedRecord by rememberSaveable { mutableStateOf<Long?>(null) }
    fun go(next: String) {
        focus.clearFocus(); model.stopSearch()
        if (next !in setOf("connect", "authorize")) pairCode = ""
        if (next in rootRoutes) { history.clear(); selected = next } else if (next != route) history.add(route)
        route = next
    }
    fun back() { focus.clearFocus(); model.stopSearch(); route = history.removeLastOrNull() ?: selected }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { if (pendingPermission == "search") model.search() else {
            model.connect(host, port, if (pairing) pairPort else null, if (pairing) pairCode else null); pairCode = ""
        } }
        else notice = "局域网访问尚未获准，可在手机设置中允许后重试。"
    }
    fun networkAction(action: String) {
        focus.clearFocus()
        if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED) {
            pendingPermission = action; permission.launch("android.permission.ACCESS_LOCAL_NETWORK")
        } else if (action == "search") model.search() else {
            model.connect(host, port, if (pairing) pairPort else null, if (pairing) pairCode else null); pairCode = ""
        }
    }
    val reportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) } }.isSuccess }
            notice = if (saved) "文件已保存，可在所选位置查看并自行分享" else "保存未完成，请检查文件位置"
        }
    }
    fun saveRecords() {
        report = buildString {
            appendLine("QuietTV 助手 ${BuildConfig.VERSION_NAME}")
            appendLine("本机操作记录  不含设备地址、密钥及配对码")
            state.records.forEach { appendLine("${recordTime(it.updatedAt)}  ${it.title}  ${recordStatus(it.state)}\n${it.detail}") }
        }
        reportPicker.launch("QuietTV助手_操作记录.txt")
    }
    BackHandler(history.isNotEmpty()) { back() }
    LaunchedEffect(route, auto) { if (route == "connect" && auto) networkAction("search") }
    LaunchedEffect(state.busy) { if (state.busy && route == "connect") go("authorize") }
    LaunchedEffect(state.device) { if (state.device != null && route in setOf("connect", "authorize")) go("home") }
    LaunchedEffect(state.preferences.dark) {
        val style = if (state.preferences.dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (context as? ComponentActivity)?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    AssistantTheme(state.preferences.dark, route == "home") {
        val c = LocalPrototypeColors.current
        Scaffold(containerColor = c.background, contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = { QtBottomBar(selected, true) { go(it) } }) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
                Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp)) {
                    if (route == "home") Row(Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                        Text("Quiet", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = c.ink)
                        Text("TV", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = c.accent)
                    } else if (route !in rootRoutes) {
                        Row(Modifier.align(Alignment.CenterStart).height(48.dp).clickable(role = Role.Button) { back() }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            QtIcon(Glyph.Back); Text("返回", color = c.accent, fontSize = 17.sp)
                        }
                        Text(pageTitle(route), color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                    }
                }
                if (route.startsWith("personal")) PersonalScreen(route, state, model, ::go, ::back)
                else Column(Modifier.fillMaxSize().verticalScroll(bodyScroll).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 28.dp)) {
                    when (route) {
                        "home" -> HomeScreen(state, { sheet = "devices" }, { go(if (state.device == null) "connect" else "device") }, { go("adb-guide") })
                        "connect" -> {
                            QtHeading("先连接你的电视", "手机与电视需要在同一可互通的局域网。")
                            QtRow("在电视上开启 ADB 调试", "查看地址、端口和授权方法", icon = Glyph.Info, last = true, onClick = { go("adb-guide") })
                            QtSegments(listOf("自动搜索", "IP 连接"), if (auto) "自动搜索" else "IP 连接") { auto = it == "自动搜索"; pairing = false; if (!auto) model.stopSearch() }
                            if (auto) {
                                QtEmpty(if (state.searching) "正在搜索附近的电视" else if (state.discoveries.isEmpty()) "未发现广播服务" else "发现 ${state.discoveries.size} 台设备",
                                    if (state.searching) "查找同一局域网内的 ADB 服务" else state.searchMessage, Glyph.Tv)
                                if (state.discoveries.isNotEmpty()) QtGroup { state.discoveries.forEachIndexed { i, d ->
                                    QtRow(d.name, "${d.host}:${d.port}", value = if (d.kind == home.quiet.mobile.adb.AdbServiceKind.Pairing) "输入配对码" else "待授权", icon = Glyph.Tv, last = i == state.discoveries.lastIndex, onClick = {
                                        host = d.host; auto = false
                                        if (d.kind == home.quiet.mobile.adb.AdbServiceKind.Pairing) { pairPort = d.port.toString(); pairing = true; pairCode = "" }
                                        else { port = d.port.toString(); pairing = false; model.connect(host, port) }
                                    })
                                } }
                                QtButton(if (state.searching) "正在搜索" else "重新搜索", secondary = true, enabled = !state.searching) { networkAction("search") }
                                QtNotice("未找到电视？请确认已开启 ADB 调试，或使用 IP 连接。")
                            } else {
                                QtField("电视 IP 地址", host, { host = it }, "输入电视显示的 IP")
                                QtField("连接端口", port, { port = it.filter(Char::isDigit).take(5) }, numeric = true)
                                QtTextButton(if (pairing) "收起无线调试配对" else "电视要求输入配对码？") { pairing = !pairing; if (!pairing) pairCode = "" }
                                if (pairing) {
                                    QtField("配对端口", pairPort, { pairPort = it.filter(Char::isDigit).take(5) }, numeric = true)
                                    QtField("六位配对码", pairCode, { pairCode = it.filter(Char::isDigit).take(6) }, "输入电视上显示的配对码", numeric = true)
                                }
                                Text(if (pairing) "配对端口与连接端口分别填写，以电视显示为准。" else "连接端口以电视实际显示为准。", fontSize = 12.sp, color = c.muted)
                                QtButton(if (pairing) "配对并连接" else "连接电视", enabled = state.ready && !state.busy) { networkAction("connect") }
                                QtTextButton("使用上次连接地址", enabled = state.cached != null) { state.cached?.let { host = it.host; port = it.port.toString() } }
                            }
                        }
                        "authorize" -> {
                            QtHeading("请看一下电视", "首次连接时，请在电视上允许此手机的调试请求。")
                            QtGroup { QtRow("连接地址", value = "$host:$port"); QtRow("当前阶段", value = state.phase); QtRow("连接方式", value = if (pairing) "无线配对" else "局域网 ADB", last = true) }
                            QtNotice("请核对授权提示。设备响应通过后，助手会自动继续。")
                            QtButton(if (state.busy) "等待授权与设备核对" else if (pairing) "返回核对配对信息" else "重新连接", enabled = !state.busy) { if (pairing) go("connect") else networkAction("connect") }
                            QtTextButton("取消连接") { model.disconnect(); pairCode = ""; back() }
                        }
                        "apps" -> AppListScreen(state, model::readApps, { appPackage = it; go("app-detail") }, { notice = "请先选择安装包，核对包名、签名、安卓版本和 ABI 后生成安装计划。" })
                        "app-detail" -> AppDetailScreen(state.apps.firstOrNull { it.packageName == appPackage }, { go("ai") })
                        "files" -> FilesScreen(state, model) { file, key -> filePath = file.path; fileDeviceKey = key; go("file-detail") }
                        "file-detail" -> FileDetailScreen(state, model, state.files.firstOrNull { it.path == filePath }, fileDeviceKey) { go("files") }
                        "tools" -> ToolsScreen(state, model, ::go)
                        "device" -> DeviceScreen(state) { go(if (state.device == null) "connect" else "home") }
                        "adb", "adb-close", "adb-guide" -> AdbScreens(route, state, model, ::go)
                        "records" -> {
                            QtHeading("操作记录", "连接、变更与恢复，保留每一步结果。")
                            if (state.records.isEmpty()) QtEmpty("还没有操作记录", "连接与管理后，可在这里查看结果。", Glyph.Record)
                            state.records.forEach { r -> QtGroup { QtRow(r.title, "${recordTime(r.updatedAt)}\n${r.detail}", value = recordStatus(r.state), icon = Glyph.Record, last = true, onClick = { selectedRecord = r.id }) }; Spacer(Modifier.height(8.dp)) }
                            QtButton("保存记录文本", secondary = true, onClick = ::saveRecords)
                        }
                        "recovery", "restore" -> RecoveryScreen(route, state, ::go)
                        "about" -> AboutScreen()
                        "updates" -> {
                            QtHeading("版本更新", "保持手机助手为最新版本。")
                            QtGroup { QtRow("当前版本", value = BuildConfig.VERSION_NAME); QtRow("自动检查更新", last = true, trailing = { QtSwitch(state.preferences.autoUpdate, "自动检查更新", onChange = model::setAutoUpdate) }) }
                            QtNotice("助手的独立签名发布渠道尚未配置，当前不能确认最新版本。")
                            QtButton("检查更新") { notice = "没有可核验的助手发布清单。当前版本是否最新尚未确认。" }
                        }
                        "help" -> HelpScreen(state, { value -> report = value; sheet = "feedback" })
                        "remote", "remote-login" -> RemoteScreens(route, ::go)
                        "ai" -> { QtHeading("AI 助手", "解释安装方案与管理问题"); QtRow("模型设置", "配置自己的模型服务", icon = Glyph.Settings, last = true, onClick = { go("ai-settings") }); QtNotice("基础连接与管理无需模型账号。模型服务正在接入。") }
                        "ai-settings" -> { QtHeading("模型设置", "模型账号与密钥只在这台手机保存。") }
                        "remote-control" -> RemoteControlScreen(state, model)
                        "screenshot" -> ScreenshotScreen(state, model)
                    }
                    state.error?.let { Text(it, color = c.danger, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
                }
            }
        }
        if (sheet == "devices") QtSheet("你的电视", "连接后重新核对设备身份与当前安卓用户。", { sheet = null }) {
            state.device?.let { QtRow(it.model, "Android ${it.release}  当前用户 ${it.user}", value = "已连接", icon = Glyph.Tv, last = true) }
            state.cached?.let { if (state.device == null) QtRow(it.model, "上次读取 ${recordTime(it.readAt)}", value = "未连接", icon = Glyph.Tv, last = true) }
            QtButton("连接电视") { sheet = null; go("connect") }
            if (state.device != null || state.busy) QtTextButton("断开手机连接") { model.disconnect(); sheet = null }
        }
        if (sheet == "feedback") QtSheet("反馈内容预览", "核对内容后，保存到手机并自行分享。", { sheet = null }) {
            Text(report, color = c.ink, fontSize = 13.sp, lineHeight = 21.sp)
            QtButton("保存反馈文件") { sheet = null; reportPicker.launch("QuietTV助手_问题反馈.txt") }
        }
        state.identityConflict?.let { conflict -> QtSheet("设备身份发生变化", "这个地址的设备、固件或安卓用户与上次记录不同。核对后重新建立连接，历史记录会保留。", model::cancelIdentityChange) {
            QtSection("上次记录", true)
            QtGroup {
                QtRow("设备", value = "${conflict.previous.manufacturer}  ${conflict.previous.model}")
                QtRow("系统与用户", value = "Android ${conflict.previous.release}  用户 ${conflict.previous.androidUser}", last = true)
            }
            QtSection("本次读取")
            QtGroup {
                QtRow("设备", value = "${conflict.candidate.manufacturer}  ${conflict.candidate.model}")
                QtRow("系统与用户", value = "Android ${conflict.candidate.release}  用户 ${conflict.candidate.user}", last = true)
            }
            if (!conflict.candidate.uniqueIdentity) QtNotice("缺少稳定设备标识，只能本次只读连接，不保存新的设备绑定。", true)
            QtButton(if (conflict.candidate.uniqueIdentity) "确认此设备并重新绑定" else "只读连接这台设备", onClick = model::confirmIdentityChange)
            QtTextButton("取消", onClick = model::cancelIdentityChange)
        } }
        selectedRecord?.let { id -> state.records.firstOrNull { it.id == id }?.let { record ->
            QtSheet(record.title, "${recordTime(record.updatedAt)}  ${recordStatus(record.state)}", { selectedRecord = null }) {
                QtGroup {
                    QtRow("执行结果", detail = record.detail)
                    QtRow("安卓用户", value = if (record.androidUser >= 0) record.androidUser.toString() else "尚未记录")
                    QtRow("操作目标", detail = record.target.ifBlank { "本次没有写入目标" })
                    QtRow("原状态", detail = record.baseline.ifBlank { "没有系统变更基线" })
                    QtRow("预期结果", detail = record.expected.ifBlank { "只读查询" }, last = true)
                }
                if (record.state == "UNKNOWN") QtNotice("指令可能已经发出，请重新连接并核对现场结果。此记录不会触发自动重发。", true)
                QtButton("关闭") { selectedRecord = null }
            }
        } }
        notice?.let { message -> QtSheet("QuietTV 助手", message, { notice = null }) { QtButton("知道了") { notice = null } } }
    }
}

@Composable private fun HomeScreen(state: AssistantState, menu: () -> Unit, action: () -> Unit, guide: () -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = menu), verticalAlignment = Alignment.CenterVertically) {
        Text(state.device?.model ?: "尚未连接电视", Modifier.weight(1f), color = c.ink, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp)
        QtIcon(Glyph.Chevron, color = c.muted, size = 18.dp)
    }
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        QtIcon(Glyph.Link, color = c.muted, size = 13.dp); Text(if (state.device == null) "局域网连接" else "局域网已连接", color = c.muted, fontSize = 12.sp)
        state.device?.let { Text("Android ${it.release}", color = c.muted, fontSize = 12.sp) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 20.dp).height(232.dp).clickable(role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        val pictureWidth = maxWidth
        val pictureHeight = pictureWidth * (992f / 1586f)
        Box(Modifier.requiredSize(pictureWidth, pictureHeight)) {
            Image(painterResource(if (state.preferences.dark) R.drawable.tv_coast_dark else R.drawable.tv_coast_light), "电视连接预览", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Box(Modifier.offset(x = pictureWidth * .063f, y = pictureHeight * .114f).width(pictureWidth * .874f).height(pictureHeight * .741f)
                .background(Color(0xF2080E18)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    QtIcon(if (state.device == null) Glyph.Link else Glyph.Success, color = Color(0xFF64B4FF), size = 23.dp)
                    Text(if (state.device == null) "等待连接电视" else "设备信息已读取", color = Color(0xFFF5F7FA), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (state.device == null) "连接后即可安装与管理 QuietTV" else "下一步核对安装与配置条件", color = Color(0xFFBDC6D5), fontSize = 11.sp)
                }
            }
        }
    }
    Spacer(Modifier.height(22.dp))
    Text(if (state.device == null) "开始使用" else "下一步", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
    Text(if (state.device == null) "开始使用 QuietTV" else "核对电视信息", color = c.ink, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.SemiBold)
    Text(if (state.device == null) "手机与电视接入同一局域网，并在电视上开启 ADB 调试。" else "已识别电视，核对系统与安装条件后继续。", color = c.muted, fontSize = 14.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 8.dp))
    QtButton(if (state.device == null) "连接电视" else "查看设备信息", enabled = state.ready && !state.busy, home = true, onClick = action)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = guide).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        Text("如何开启电视 ADB", color = c.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        QtIcon(Glyph.Chevron, color = c.accent, size = 18.dp)
    }
}
@Composable private fun ToolsScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    QtHeading("工具", "日常控制与维护，按需使用。")
    QtSection("电视控制", true)
    QtGroup {
        QtRow("ADB 工具", "开启指引、连接检查与有条件关闭", icon = Glyph.Lock, onClick = { go("adb") })
        QtRow("遥控器", "方向、HOME、返回与文字输入", icon = Glyph.Tv, onClick = { go("remote-control") })
        QtRow("屏幕截图", "查看并保存当前画面", icon = Glyph.Image, onClick = { go("screenshot") })
        QtRow("设备信息", "型号、系统与存储空间", icon = Glyph.Settings, last = true, onClick = { go("device") })
    }
    QtSection("维护与恢复")
    QtGroup {
        QtRow("恢复中心", "原桌面、应用状态和恢复条件", icon = Glyph.Restore, onClick = { go("recovery") })
        QtRow("Tailscale 组网", "两端内置加密连接，扫码绑定电视", value = "未开启", icon = Glyph.Link, onClick = { go("remote") })
        QtRow("操作记录", value = "${state.records.size} 条", icon = Glyph.Record, last = true, onClick = { go("records") })
    }
    QtSection("偏好与 AI")
    QtGroup { QtRow("AI 助手", "解释安装方案与管理问题", icon = Glyph.Ai, last = true, onClick = { go("ai") }) }
    Spacer(Modifier.height(10.dp))
    QtGroup { QtRow("深色外观", icon = Glyph.Sun, last = true, trailing = {
        Switch(state.preferences.dark, model::setDark, modifier = Modifier.semantics { contentDescription = "深色外观" })
    }) }
    QtSection("支持与信息")
    QtGroup {
        QtRow("关于", icon = Glyph.Info, onClick = { go("about") })
        QtRow("版本更新", value = BuildConfig.VERSION_NAME, icon = Glyph.Refresh, onClick = { go("updates") })
        QtRow("帮助反馈", icon = Glyph.Record, last = true, onClick = { go("help") })
    }
}
internal fun pageTitle(route: String) = mapOf("connect" to "连接电视", "authorize" to "等待电视授权", "device" to "设备信息", "app-detail" to "应用详情", "file-detail" to "文件详情",
    "personal-wallpaper" to "壁纸", "personal-saver" to "屏保", "personal-display" to "桌面显示", "personal-greeting" to "首页问候语", "adb" to "ADB 工具", "adb-close" to "关闭网络 ADB", "adb-guide" to "电视调试设置",
    "recovery" to "恢复中心", "restore" to "恢复原桌面", "remote" to "Tailscale 组网", "remote-login" to "登录私有网络", "ai" to "AI 助手", "ai-settings" to "模型设置", "remote-control" to "遥控器", "screenshot" to "屏幕截图",
    "records" to "操作记录", "about" to "关于", "updates" to "版本更新", "help" to "帮助反馈")[route] ?: "QuietTV 助手"
internal fun recordTime(value: Long) = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(value))
internal fun recordStatus(value: String) = when (value) { "COMPLETED" -> "已完成"; "FAILED" -> "未完成"; "UNKNOWN" -> "结果待核对"; "INTERRUPTED" -> "已中断"; "AUTHORIZING" -> "等待授权"; "READING" -> "正在读回"; else -> "进行中" }
