package home.quiet.mobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import home.quiet.mobile.results.AppOutcomeFilter

@Composable fun AppListScreen(state: AssistantState, refresh: () -> Unit, open: (String) -> Unit, add: () -> Unit, connect: () -> Unit, recommendations: () -> Unit = {},
    filter: String = "全部", selectFilter: (String) -> Unit = {}, outcomeFilter: AppOutcomeFilter? = null,
    showAllOutcomes: () -> Unit = {}, returnHome: (() -> Unit)? = null, openIcons: () -> Unit = {}, more: (String) -> Unit = {}) {
    val c = LocalPrototypeColors.current
    var sort by rememberSaveable { mutableStateOf("名称") }
    var search by rememberSaveable { mutableStateOf("") }
    returnHome?.let { QtTextButton("返回电视", onClick = it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Column(Modifier.weight(1f)) { CompositionLocalProvider(LocalPrototypeColors provides c) { QtHeading("电视应用", when {
            outcomeFilter != null -> "当前用户 ${state.outcomeUser}  已核实处理名单"
            state.appsRead -> "${state.apps.size} 个应用  当前用户 ${state.device?.user}"
            state.device != null -> "当前用户 ${state.device.user}  尚未读取应用列表"
            else -> "连接后读取当前用户的应用"
        }) } }
        val canRefresh = state.device != null && !state.busy
        Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            Box(Modifier.size(48.dp).alpha(if (canRefresh) 1f else .42f).clip(RoundedCornerShape(12.dp)).background(c.soft)
                .semantics { contentDescription = if (outcomeFilter != null) "核对处理名单" else if (state.busy) "正在读取应用列表" else "读取应用列表" }
                .clickable(enabled = canRefresh, role = Role.Button, onClick = refresh), contentAlignment = Alignment.Center) { QtIcon(Glyph.Refresh) }
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(c.soft).semantics { contentDescription = "安装应用" }
                .clickable(role = Role.Button, onClick = add), contentAlignment = Alignment.Center) { QtIcon(Glyph.Plus) }
        }
    }
    QtGap(QtSpacing.Related)
    if (outcomeFilter == null && state.device != null) {
        QtField("搜索应用", search, { search = it.take(40) }, "输入应用名称或包名", framed = true)
        QtGap(QtSpacing.Related)
    }
    Row(Modifier.fillMaxWidth()) {
        QtMenu("筛选", listOf("全部", "用户应用", "预装应用", "已停用", "已处理"), filter, selectFilter)
        QtMenu("排序", listOf("名称", "大小", "包名"), sort) { sort = it }
    }
    if (outcomeFilter != null) {
        CompositionLocalProvider(LocalPrototypeColors provides c) {
        val summary = state.appOutcomes
        QtGap(QtSpacing.Related)
        Text("${outcomeFilter.title}  ${summary?.items(outcomeFilter)?.size ?: 0} 个${if (state.device == null) "  上次核对" else ""}", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        QtTextButton("查看全部已处理", onClick = showAllOutcomes)
        if (summary?.incomplete == true || (summary?.pendingCount ?: 0) > 0) QtNotice("部分记录待核对，名单仅展示已核实结果。")
        val items = summary?.items(outcomeFilter).orEmpty()
        if (state.device == null) { QtNotice("当前显示缓存名单，连接后核对应用状态。"); QtTextButton("连接电视", enabled = state.ready && !state.busy, onClick = connect) }
        if (items.isEmpty()) { QtGap(); QtEmpty("暂无${outcomeFilter.title}应用", "仅统计本助手处理且仍生效的结果。", illustration = EmptyIllustration.Apps) }
        else QtGroup { items.forEachIndexed { index, item ->
            QtRow(item.label ?: item.pkg, metadata = "${if (item.source == "SYSTEM") "预装应用" else if (item.source == "USER") "用户应用" else "来源待确认"}  构建 ${item.version}",
                value = if (outcomeFilter == AppOutcomeFilter.REMOVED) "已移除" else "已停用", icon = Glyph.Apps,
                minHeight = 68.dp, last = index == items.lastIndex, enabled = !state.busy, onClick = { open(item.pkg) })
        } }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        Box(Modifier.weight(1f)) { QtTextButton("停用建议", enabled = !state.busy, onClick = recommendations) }
        if (state.tvBridge.connected) Box(Modifier.weight(1f)) { QtTextButton("应用图标库", enabled = !state.busy, onClick = openIcons) }
    }
    val changes = state.appChanges.filter { it.deviceKey == state.outcomeDeviceKey && it.user == state.outcomeUser }.distinctBy { it.pkg }
    val bridgeNameMap = remember(state.tvBridge.frame?.raw) {
        state.tvBridge.frame?.managedApps().orEmpty().associate { it.optString("id") to it.optString("name") }
    }
    val queryText = search.trim()
    val rawApps = if (filter == "已处理") changes.map { change -> state.apps.firstOrNull { it.packageName == change.pkg }
        ?: ListedApp(change.pkg, change.source == "SYSTEM", change.label ?: change.backup?.label) }
        else state.apps.filter { when (filter) { "用户应用" -> !it.system; "预装应用" -> it.system; "已停用" -> it.enabled in 2..4; else -> true } }
    val filtered = if (queryText.isBlank()) rawApps else rawApps.filter {
        val display = bridgeNameMap[it.packageName]?.takeIf(String::isNotBlank) ?: it.label.orEmpty()
        display.contains(queryText, ignoreCase = true) || it.packageName.contains(queryText, ignoreCase = true)
    }
    val apps = when (sort) {
        "大小" -> filtered.sortedWith(compareByDescending<ListedApp> { it.bytes ?: -1 }.thenBy { it.packageName })
        "包名" -> filtered.sortedBy { it.packageName }
        else -> filtered.sortedBy { (bridgeNameMap[it.packageName] ?: it.label ?: it.packageName).lowercase() }
    }
    if (state.device == null && filter != "已处理") {
        QtGap(QtSpacing.Section)
        QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
    }
    else {
        QtGap()
        if (state.device == null) { QtNotice("当前显示处理记录，连接后核对应用状态。"); QtTextButton("连接电视", enabled = state.ready && !state.busy, onClick = connect) }
        state.appsMessage?.let { QtNotice(it); QtGap(QtSpacing.Related) }
        if ((state.appsRead || filter == "已处理") && apps.isEmpty()) {
            QtGap(QtSpacing.Related)
            QtEmpty(if (filter == "已处理") "暂无已处理应用" else "此分类暂无应用", "切换分类，查看其他应用。", illustration = EmptyIllustration.Apps)
            if (filter != "全部") { QtGap(QtSpacing.Section); QtTextButton("查看全部应用") { selectFilter("全部") } }
        }
        QtGroup { apps.forEachIndexed { index, app ->
            val change = changes.firstOrNull { it.pkg == app.packageName }
            QtRow(bridgeNameMap[app.packageName]?.takeIf(String::isNotBlank) ?: app.label ?: app.packageName,
                metadata = listOfNotNull(app.versionName?.takeIf { it.isNotBlank() }?.let { "版本  $it" } ?: app.versionCode?.let { "构建  $it" },
                    app.bytes?.let(::formatSize)).joinToString("  "),
                value = if (filter == "已处理") when (change?.status) { "APPLIED" -> if (change.expectedInstalled) "已处理" else "已卸载"; "RESTORED" -> "已恢复"; else -> "待核对" }
                else when (app.enabled) { 0, 1 -> "已启用"; 2, 3, 4 -> "已停用"; else -> "待核对" },
                trailing = { if (state.device != null) androidx.compose.material3.TextButton(onClick = { more(app.packageName) }, enabled = !state.busy,
                    modifier = Modifier.semantics { contentDescription = "${app.label ?: app.packageName}的更多操作" }) { Text("更多", style = QtType.Footnote) } },
                icon = Glyph.Apps, leading = { ListedAppIcon(app.icon) }, minHeight = 68.dp, last = index == apps.lastIndex, enabled = !state.busy, onClick = { open(app.packageName) })
        } }
    }
}
@Composable private fun ListedAppIcon(encoded: String?) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, encoded) {
        value = withContext(Dispatchers.IO) { runCatching {
            encoded?.let { Base64.decode(it, Base64.NO_WRAP) }?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth in 1..36 && bounds.outHeight in 1..36) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
            }
        }.getOrNull() }
    }
    val image = bitmap
    if (image == null) QtIconBox(Glyph.Apps)
    else Image(image.asImageBitmap(), null, Modifier.size(29.dp).clip(RoundedCornerShape(7.dp)))
}
@Composable fun DeviceScreen(state: AssistantState, model: AssistantViewModel? = null, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    val d = state.device
    var details by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.tvBridge.connected) {
        if (state.tvBridge.connected && model != null) {
            model.bridgeLoadAbout(false)
            model.bridgeLoadAbout(true)
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Content), horizontalAlignment = Alignment.CenterHorizontally) {
        QtIconBox(Glyph.Tv, size = 62.dp); QtGap()
        Text(d?.model ?: "尚未连接电视", color = c.ink, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight)
        Text(d?.manufacturer ?: "连接后读取设备信息", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    }
    ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Content))
    QtRow("Android 版本", value = d?.let { "${it.release}  API ${it.api}" } ?: "未读取")
    QtRow("连接地址", value = d?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: "未连接")
    QtRow("当前用户", value = d?.user?.toString() ?: "未读取")
    val info = state.deviceInfo
    QtRow("存储空间", value = info?.storage?.let { "剩余  ${capacity(it.free)} / ${capacity(it.total)}" }
        ?: if (info != null) "系统未提供" else if (state.activeTask == "READ_DEVICE_INFO") "正在读取" else "未读取")
    QtRow("显示分辨率", value = info?.display?.getOrNull(0) ?: "未读取")
    QtRow("显示密度", value = info?.display?.getOrNull(1)?.let { "$it DPI" } ?: "未读取")
    QtRow("网络 MAC", value = info?.mac ?: "未读取")
    if (d != null && model != null) {
        QtGap()
        QtSection("系统设置")
        QtGroup { home.quiet.mobile.adb.TvSettings.entries.forEach { setting ->
            QtRow(setting.label, enabled = !state.busy && d.uniqueIdentity, onClick = { model.openSystemSettings(setting) })
        } }
        QtTextButton("清理后台", enabled = !state.busy && d.uniqueIdentity) { model.cleanBackground() }
    }
    val quiet = info?.quietPackages
    QtRow("QuietTV 状态", value = when {
        quiet != null -> if (quiet.isEmpty()) "未安装" else quiet.joinToString("\n") { "已安装  ${it.versionName}（${it.versionCode}）" }
        state.installRead -> state.setup?.let { "已安装  构建 ${it.versionCode}" } ?: "未安装"
        else -> "未核对"
    }, last = true)
    QtGap()
    val aboutDev = state.tvBridge.aboutDevice
    val aboutRun = state.tvBridge.aboutRuntime
    if (aboutDev != null) {
        val mem = aboutDev.optJSONObject("memory")
        QtSection("硬件与运行状态"); QtGap(QtSpacing.Text)
        QtGroup {
            if (mem != null) QtRow("运行内存", value = "${formatSize(mem.optLong("used"))} / ${formatSize(mem.optLong("total"))}")
            aboutDev.optString("screen").takeIf(String::isNotBlank)?.let { QtRow(aboutDev.optString("screenLabel", "显示分辨率"), value = it) }
            aboutDev.optString("gpu").takeIf(String::isNotBlank)?.let { QtRow("图形处理器", value = it, last = true) }
        }
        val runningApps = aboutRun?.optJSONArray("apps")
        if (runningApps != null && runningApps.length() > 0) {
            QtGap(QtSpacing.Related); QtSection("运行中应用内存"); QtGap(QtSpacing.Text)
            QtGroup {
                val count = minOf(runningApps.length(), 8)
                for (i in 0 until count) {
                    val item = runningApps.getJSONObject(i)
                    QtRow(item.optString("name"), value = formatSize(item.optLong("bytes")), last = i == count - 1)
                }
            }
        }
        QtGap()
    }
    QtDisclosure("更多设备信息", details, { details = !details }) {
        QtRow("系统 ABI", value = d?.abi ?: "未读取")
        QtRow("读取时间", value = d?.let { recordTime(it.readAt) } ?: "未读取")
        QtRow("设备绑定", value = if (d == null) "未核对" else if (d.uniqueIdentity) "已读取稳定标识" else "唯一标识缺失", last = true)
    }
    QtGap()
    QtButton(if (d == null) "连接电视" else "查看安装与配置", onClick = action)
}
private fun capacity(bytes: Long) = if (bytes >= 1073741824L) String.format(java.util.Locale.CHINA, "%.1f GB", bytes / 1073741824.0) else formatSize(bytes)
@Composable fun AdbScreens(route: String, state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val confirmation = LocalConfirmation.current
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var maintenance by rememberSaveable { mutableStateOf(false) }
    when (route) {
        "adb" -> {
            QtHeading(detail = "管理手机连接与电视调试通道。")
            QtGap()
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Content))
            QtRow(if (state.device == null) "上次连接地址" else "连接地址", value = state.device?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: state.cached?.let { "${it.host}:${it.port}" } ?: "无记录")
            QtRow("网络 ADB 状态", value = if (state.device != null) "当前通道可用" else "未核实", last = true)
            Spacer(Modifier.height(24.dp))
            QtGroup {
                QtRow("开启电视 ADB", "首次开启需在电视端操作", icon = Glyph.Play, onClick = { go("adb-guide") })
                QtRow(if (state.device == null) "连接电视" else "重新连接或配对", icon = Glyph.Link, last = true, onClick = { go("connect") })
            }
            QtGap()
            QtDisclosure("连接诊断", diagnostics, { diagnostics = !diagnostics }) {
                QtRow("网络通道", value = if (state.device == null) "未连接" else "可达")
                QtRow("设备身份", detail = state.device?.let { "${it.model}  Android ${it.release}  用户 ${it.user}" }, value = if (state.device == null) "未核对" else "已核对")
                QtRow("ADB 授权", value = if (state.device == null) "待确认" else "可用", last = true)
                QtGap()
                QtButton(if (state.busy) "正在检查" else "检查连接", secondary = true, enabled = !state.busy) { if (state.device == null) go("connect") else model.checkConnection() }
                if (state.device == null) { QtGap(QtSpacing.Related); QtNotice("连接失败不能单独判断电视已关机或 ADB 已关闭。") }
                QtGap(QtSpacing.Related)
                QtRow("让 AI 分析", icon = Glyph.Ai, last = true, onClick = { go("ai") })
            }
            QtGap(QtSpacing.Related)
            QtDisclosure("桌面维护检查",maintenance,{maintenance=!maintenance}) { DesktopMaintenancePanel(state,model) }
            QtGap(QtSpacing.Section); QtSection("通道管理"); QtGap(QtSpacing.Text)
            QtGroup {
                if (state.device != null) QtRow("断开手机连接", "只结束会话，不关闭电视 ADB", icon = Glyph.Stop, onClick = { confirmation.disconnect(state, model) })
                QtRow("关闭电视网络 ADB", "按机型能力选择远程或电视端关闭", icon = Glyph.Lock, last = true, onClick = { go("adb-close") })
            }
        }
        "adb-close" -> {
            QtHeading(detail = "关闭后，手机将失去这条管理通道。")
            QtGap()
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Content))
            QtRow("远程关闭能力", value = "尚未核实", last = true)
            QtGap(QtSpacing.Related)
            QtNotice("当前没有可用的远程关闭适配，请使用电视端的网络调试或无线调试开关。", true)
            QtGap()
            QtButton("请求关闭网络 ADB", danger = true, enabled = false) {}
            QtGap(QtSpacing.Related)
            QtButton("在电视上手动关闭", secondary = true) { go("adb-guide") }
        }
        "adb-guide" -> AdbGuideScreen { go("connect") }
    }
}
@Composable fun RecoveryScreen(route: String, state: AssistantState, go: (String) -> Unit, restore: () -> Unit, openApp: (String) -> Unit) {
    val confirmation = LocalConfirmation.current
    if (route == "recovery") {
        QtHeading("每次改变，都有来路", "只恢复有记录、且与当前设备匹配的状态。")
        QtGap()
        QtRow("恢复原桌面", if (state.setup?.configured == true) "按此设备的原状态记录恢复" else "尚无已应用的桌面配置", icon = Glyph.Home, last = true, onClick = { go("restore") })
        QtGap(QtSpacing.Section); QtSection("应用恢复"); QtGap(QtSpacing.Text)
        val changes = state.appChanges.filter { it.deviceKey == state.device?.key && it.user == state.device?.user && it.status in setOf("APPLIED", "PLANNED") }.distinctBy { it.pkg }
        if (state.device == null) {
            QtEmpty("连接后查看可恢复项", "核对原电视与当前用户后继续。", illustration = EmptyIllustration.Connection)
            QtGap(QtSpacing.Section)
            QtButton("连接电视", enabled = state.ready && !state.busy) { go("connect") }
        } else if (changes.isEmpty()) QtEmpty("暂无可恢复应用", "当前电视没有待恢复的应用。", illustration = EmptyIllustration.Apps)
        else QtGroup { changes.forEachIndexed { i, change ->
            QtRow(change.backup?.label ?: change.pkg, if (change.action == "UNINSTALL") "重新安装与私有数据恢复分别处理" else "按原启用状态与现场匹配恢复", value = if (change.status == "PLANNED") "待核对" else "可核对", icon = Glyph.Restore,
                last = i == changes.lastIndex, enabled = !state.busy, onClick = { openApp(change.pkg) })
        } }
        QtGap(QtSpacing.Section)
        QtRow("查看完整操作记录", value = "${state.records.size} 条", icon = Glyph.Record, last = true, onClick = { go("records") })
        QtGap(QtSpacing.Related)
        QtNotice("APK 副本、配置记录与应用私有数据备份各不相同。")
    } else {
        QtHeading("回到熟悉的桌面", state.device?.let { "${it.model}  当前用户 ${it.user}" } ?: "连接后核对当前设备")
        QtGap()
        QtRow("恢复目标", detail = state.setup?.originalHome ?: "尚无可恢复记录"); QtRow("原状态记录", value = if (state.setup?.originalHome != null) "现场匹配后可恢复" else "尚无记录"); QtRow("QuietTV 安装", value = "保留", last = true)
        QtGap(QtSpacing.Related)
        QtNotice("仅恢复原默认桌面，保留应用和数据。", true)
        QtGap()
        QtButton("恢复原桌面", enabled = state.device?.uniqueIdentity == true && !state.busy && state.setup?.let { it.originalHome != null && it.originalHome != it.desiredHome && it.observedHome == it.desiredHome } == true) {
            confirmation.ask(ConfirmationContent("恢复原默认桌面？", confirmationDevice(state) + ("恢复目标" to state.setup?.originalHome.orEmpty()),
                "QuietTV 与其他应用保留。", "恢复桌面", "暂不更改", icon = Glyph.Home),
                { it.matchesConfirmation(state) && it.setup == state.setup }, restore)
        }
    }
}
@Composable fun AboutScreen() {
    val c = LocalPrototypeColors.current
    Column(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Content), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.quiettv_launcher_glass), null, Modifier.size(80.dp))
        Text("QuietTV 助手", color = c.ink, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = QtSpacing.Content))
        Text("用手机安装、配置和管理 QuietTV。", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    }
    QtGroup { QtRow("版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"); QtRow("更新通道", value = if (BuildConfig.DEBUG) "开发版" else "正式版"); QtRow("支持平台", value = "Android 8 及以上", last = true) }
}
@Composable fun HelpScreen(state: AssistantState, preview: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    var answer by rememberSaveable { mutableStateOf(-1) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var include by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    QtHeading("遇到问题，先看这里")
    val faq = listOf("手机找不到电视？" to "请检查手机与电视在同一可互通网络，电视已经开启实际支持的 ADB 服务。未广播的设备可通过 IP 连接。", "为什么需要电视授权？" to "手机需要自己的 ADB 授权。电脑已授权或组网节点在线，都不能代替此授权。", "能恢复卸载前的数据吗？" to "APK 副本仅保存安装包。卸载后的账号、进度和私有数据无法凭 APK 恢复。", "为什么有些画面无法截图？" to "部分受保护内容不支持截图。其他截图失败请根据当前连接和错误信息排查。")
    QtGap()
    QtGroup { faq.forEachIndexed { i, item -> QtRow(item.first, detail = if (answer == i) item.second else null, last = i == faq.lastIndex, onClick = { answer = if (answer == i) -1 else i }) } }
    QtGap(QtSpacing.Section); QtSection("问题反馈"); QtGap(QtSpacing.Text)
    QtField("描述问题与发生步骤", feedback, { feedback = it.take(1200); error = false }, "例如：在哪一步发生，电视出现什么提示", multiline = true)
    if (error) Text("请至少填写 5 个字，描述问题和发生步骤。", color = c.danger, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    QtGap()
    QtGroup { QtRow("附上设备与系统信息", "不包含地址、密钥、配对码或私有数据", last = true, trailing = { QtSwitch(include, "附上设备与系统信息", onChange = { include = it }) }) }
    QtGap()
    QtButton("预览反馈内容") {
        if (feedback.trim().length < 5) error = true else preview(buildString {
            appendLine("QuietTV 助手  ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine(); appendLine("问题描述"); appendLine(feedback.trim())
            if (include) { appendLine(); appendLine("设备信息")
                state.device?.let { appendLine("${it.manufacturer}  ${it.model}\nAndroid ${it.release}  API ${it.api}\n当前用户 ${it.user}") } ?: appendLine("当前未连接电视  无现场信息") }
        })
    }
    QtGap(QtSpacing.Related)
    QtNotice("反馈文件先保存在手机。核对后，可通过你选择的方式自行分享。")
}
