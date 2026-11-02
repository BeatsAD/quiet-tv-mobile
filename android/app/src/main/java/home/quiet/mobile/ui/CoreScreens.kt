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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.task.*

@Composable fun AppListScreen(state: AssistantState, refresh: () -> Unit, open: (String) -> Unit, add: () -> Unit) {
    val c = LocalPrototypeColors.current
    var filter by rememberSaveable { mutableStateOf("全部") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { QtHeading("电视应用", if (state.appsRead) "${state.apps.size} 个应用  当前用户 ${state.device?.user}" else "连接后读取当前用户的应用") }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(c.soft).clickable(role = Role.Button, onClick = add), contentAlignment = Alignment.Center) { QtIcon(Glyph.Plus) }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("全部", "用户应用", "预装应用", "已处理").forEach { label ->
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(c.surface).selectable(label == filter, role = Role.RadioButton, onClick = { filter = label }).padding(horizontal = 13.dp, vertical = 12.dp)) {
                Text(label, color = if (label == filter) c.accent else c.muted, fontSize = 14.sp, fontWeight = if (filter == label) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
    val changes = state.appChanges.filter { it.deviceKey == state.device?.key && it.user == state.device?.user }.distinctBy { it.pkg }
    val apps = if (filter == "已处理") changes.map { change -> state.apps.firstOrNull { it.packageName == change.pkg }
        ?: ListedApp(change.pkg, false, change.backup?.label) }
        else state.apps.filter { when (filter) { "用户应用" -> !it.system; "预装应用" -> it.system; else -> true } }
    if (state.device == null) QtEmpty("连接电视后查看应用", "应用来源与可处理资格会分别核对。", Glyph.Apps)
    else {
        QtButton(if (state.busy) "正在读取" else "读取应用列表", enabled = !state.busy, secondary = true, onClick = refresh)
        Spacer(Modifier.height(12.dp))
        if (state.appsRead && apps.isEmpty()) QtEmpty("此分类下暂无应用", "切换分类，查看其他应用。")
        QtGroup { apps.forEachIndexed { index, app ->
            val change = changes.firstOrNull { it.pkg == app.packageName }
            QtRow(app.label ?: app.packageName, if (filter == "已处理") "操作记录  ${change?.action.orEmpty()}" else
                (if (app.system) "系统标记应用" else "用户应用") + "  " + (app.bytes?.let(::formatSize) ?: "详情待读取"),
                value = if (filter == "已处理") when (change?.status) { "APPLIED" -> if (change.expectedInstalled) "已处理" else "已卸载"; "RESTORED" -> "已恢复"; else -> "待核对" }
                else when (app.enabled) { 0, 1 -> "已启用"; 2, 3, 4 -> "已停用"; else -> "待核对" },
                icon = Glyph.Apps, minHeight = 68.dp, last = index == apps.lastIndex, enabled = !state.busy, onClick = { open(app.packageName) })
        } }
    }
    QtNotice("预装来源与可处理资格分别判断，未知系统包保持只读。")
}
@Composable fun DeviceScreen(state: AssistantState, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    val d = state.device
    var details by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        QtIconBox(Glyph.Tv, size = 62.dp); Spacer(Modifier.height(15.dp))
        Text(d?.model ?: "尚未连接电视", color = c.ink, fontSize = 25.sp)
        Text(d?.manufacturer ?: "连接后读取设备信息", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
    }
    QtRow("Android 版本", value = d?.let { "${it.release}  API ${it.api}" } ?: "未读取")
    QtRow("连接地址", value = d?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: "未连接")
    QtRow("当前用户", value = d?.user?.toString() ?: "未读取")
    QtRow("存储空间", value = "未读取")
    QtRow("QuietTV 状态", value = "未核对", last = true)
    QtDisclosure("更多设备信息", details, { details = !details }) {
        QtRow("系统 ABI", value = d?.abi ?: "未读取")
        QtRow("读取时间", value = d?.let { recordTime(it.readAt) } ?: "未读取")
        QtRow("设备绑定", value = if (d == null) "未核对" else if (d.uniqueIdentity) "已读取稳定标识" else "唯一标识缺失", last = true)
    }
    QtButton(if (d == null) "连接电视" else "查看安装与配置", onClick = action)
}
@Composable fun AdbScreens(route: String, state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    when (route) {
        "adb" -> {
            QtHeading(detail = "管理手机连接与电视调试通道。")
            QtRow("管理连接", value = if (state.device == null) "未连接" else "已连接")
            QtRow(if (state.device == null) "上次连接地址" else "连接地址", value = state.device?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: state.cached?.let { "${it.host}:${it.port}" } ?: "无记录")
            QtRow("网络 ADB 状态", value = if (state.device != null) "当前通道可用" else "未核实", last = true)
            Spacer(Modifier.height(24.dp))
            QtGroup {
                QtRow("开启电视 ADB", "首次开启需在电视端操作", icon = Glyph.Play, onClick = { go("adb-guide") })
                QtRow(if (state.device == null) "连接电视" else "重新连接或配对", icon = Glyph.Link, last = true, onClick = { go("connect") })
            }
            QtDisclosure("连接诊断", diagnostics, { diagnostics = !diagnostics }) {
                QtRow("网络通道", value = if (state.device == null) "未连接" else "可达")
                QtRow("设备身份", detail = state.device?.let { "${it.model}  Android ${it.release}  用户 ${it.user}" }, value = if (state.device == null) "未核对" else "已核对")
                QtRow("ADB 授权", value = if (state.device == null) "待确认" else "可用", last = true)
                QtButton(if (state.busy) "正在检查" else "检查连接", secondary = true, enabled = !state.busy) { if (state.device == null) go("connect") else model.checkConnection() }
                if (state.device == null) QtNotice("连接失败不能单独判断电视已关机或 ADB 已关闭。")
                QtRow("让 AI 分析", icon = Glyph.Ai, last = true, onClick = { go("ai") })
            }
            QtSection("通道管理")
            QtGroup {
                if (state.device != null) QtRow("断开手机连接", "只结束会话，不关闭电视 ADB", icon = Glyph.Stop, onClick = { model.disconnect() })
                QtRow("关闭电视网络 ADB", "按机型能力选择远程或电视端关闭", icon = Glyph.Lock, last = true, onClick = { go("adb-close") })
            }
        }
        "adb-close" -> {
            QtHeading(detail = "关闭后，手机将失去这条管理通道。")
            QtRow("当前连接", value = if (state.device == null) "未连接" else "已授权")
            QtRow("远程关闭能力", value = "尚未核实", last = true)
            QtNotice("当前没有可用的远程关闭适配，请使用电视端的网络调试或无线调试开关。", true)
            QtButton("请求关闭网络 ADB", danger = true, enabled = false) {}
            QtButton("在电视上手动关闭", secondary = true) { go("adb-guide") }
        }
        "adb-guide" -> {
            QtHeading("在电视上开启 ADB", "使用实体遥控器操作，入口以型号和固件为准。")
            listOf("找到开发者选项" to "在电视设置中查找；部分品牌使用独立调试入口。", "开启对应调试通道" to "网络调试、USB 调试与无线配对不是同一开关。仅开启 USB 调试不保证 IP 可连接。", "记下地址与端口" to "支持无线配对的电视分别提供配对端口和连接端口，不能固定写成 5555。", "返回手机连接并授权" to "连接后在电视上允许本手机，再核对设备身份。").forEachIndexed { i, (title, detail) ->
                Row(Modifier.heightIn(min = 85.dp).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(30.dp).border(1.dp, c.line, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) { Text("${i + 1}", color = c.muted, fontSize = 14.sp) }
                    Column { Text(title, color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium); Text(detail, color = c.muted, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 5.dp)) }
                }
            }
            QtNotice("没有已授权的 ADB、系统权限或厂商管理接口时，手机不能远程开启电视 ADB。")
            QtButton("已在电视开启，去连接") { go("connect") }
        }
    }
}
@Composable fun RecoveryScreen(route: String, state: AssistantState, go: (String) -> Unit, restore: () -> Unit, openApp: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    if (route == "recovery") {
        QtHeading("每次改变，都有来路", "只恢复有记录、且与当前设备匹配的状态。")
        QtRow("恢复原桌面", if (state.setup?.configured == true) "按此设备的原状态记录恢复" else "尚无已应用的桌面配置", icon = Glyph.Home, last = true, onClick = { go("restore") })
        QtSection("应用恢复")
        val changes = state.appChanges.filter { it.deviceKey == state.device?.key && it.user == state.device?.user && it.status in setOf("APPLIED", "PLANNED") }.distinctBy { it.pkg }
        if (changes.isEmpty()) QtEmpty("暂时没有待恢复应用", "停用或移除后的记录会出现在这里。")
        else QtGroup { changes.forEachIndexed { i, change ->
            QtRow(change.backup?.label ?: change.pkg, if (change.action == "UNINSTALL") "重新安装与私有数据恢复分别处理" else "按原启用状态与现场匹配恢复", value = if (change.status == "PLANNED") "待核对" else "可核对", icon = Glyph.Restore,
                last = i == changes.lastIndex, enabled = !state.busy, onClick = { openApp(change.pkg) })
        } }
        QtRow("查看完整操作记录", value = "${state.records.size} 条", icon = Glyph.Record, last = true, onClick = { go("records") })
        QtNotice("APK 副本、配置记录与应用私有数据备份各不相同。")
    } else {
        QtHeading("回到熟悉的桌面", state.device?.let { "${it.model}  当前用户 ${it.user}" } ?: "连接后核对当前设备")
        QtRow("恢复目标", detail = state.setup?.originalHome ?: "尚无可恢复记录"); QtRow("原状态记录", value = if (state.setup?.originalHome != null) "现场匹配后可恢复" else "尚无记录"); QtRow("QuietTV 安装", value = "保留", last = true)
        QtNotice("不会卸载 QuietTV、清空应用数据或恢复出厂。无记录时不猜测原值。", true)
        QtButton("恢复原桌面", enabled = state.device?.uniqueIdentity == true && !state.busy && state.setup?.let { it.originalHome != null && it.originalHome != it.desiredHome && it.observedHome == it.desiredHome } == true) { confirm = true }
    }
    if (confirm) QtSheet("恢复原默认桌面？", "只恢复此设备与当前用户有记录的默认桌面，其他应用与数据保留。", { confirm = false }) {
        QtRow("恢复目标", detail = state.setup?.originalHome.orEmpty(), last = true)
        QtButton("确认恢复") { confirm = false; restore() }
        QtTextButton("取消") { confirm = false }
    }
}
@Composable fun AboutScreen() {
    val c = LocalPrototypeColors.current
    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(80.dp))
        Text("QuietTV 助手", color = c.ink, fontSize = 27.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp))
        Text("用手机安装、配置和管理 QuietTV。", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    }
    QtGroup { QtRow("版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"); QtRow("更新通道", value = if (BuildConfig.DEBUG) "开发版" else "正式版"); QtRow("支持平台", value = "Android 8 及以上", last = true) }
}
@Composable fun HelpScreen(state: AssistantState, preview: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    var answer by rememberSaveable { mutableStateOf(-1) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var include by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    QtHeading("遇到问题，先看这里", "说明发生了什么，我们一起找到原因。")
    val faq = listOf("手机找不到电视？" to "请检查手机与电视在同一可互通网络，电视已经开启实际支持的 ADB 服务。未广播的设备可通过 IP 连接。", "为什么需要电视授权？" to "手机需要自己的 ADB 授权。电脑已授权或组网节点在线，都不能代替此授权。", "能恢复卸载前的数据吗？" to "APK 副本仅保存安装包。卸载后的账号、进度和私有数据无法凭 APK 恢复。")
    QtGroup { faq.forEachIndexed { i, item -> QtRow(item.first, detail = if (answer == i) item.second else null, last = i == faq.lastIndex, onClick = { answer = if (answer == i) -1 else i }) } }
    QtSection("问题反馈")
    QtField("描述问题与发生步骤", feedback, { feedback = it.take(1200); error = false }, "例如：在哪一步发生，电视出现什么提示", multiline = true)
    QtGroup { QtRow("附上设备与系统信息", "不包含地址、密钥、配对码或私有数据", last = true, trailing = { QtSwitch(include, "附上设备与系统信息", onChange = { include = it }) }) }
    if (error) Text("请至少填写 5 个字，描述问题和发生步骤。", color = c.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
    QtButton("预览反馈内容") {
        if (feedback.trim().length < 5) error = true else preview(buildString {
            appendLine("QuietTV 助手  ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine(); appendLine("问题描述"); appendLine(feedback.trim())
            if (include) { appendLine(); appendLine("设备信息")
                state.device?.let { appendLine("${it.manufacturer}  ${it.model}\nAndroid ${it.release}  API ${it.api}\n当前用户 ${it.user}") } ?: appendLine("当前未连接电视  无现场信息") }
        })
    }
    QtNotice("反馈文件先保存在手机。核对后，可通过你选择的方式自行分享。")
}
@Composable fun RemoteScreens(route: String, go: (String) -> Unit) {
    if (route == "remote") {
        QtHeading("Tailscale 组网", "手机与电视内置连接，在外也能管理家里的电视。")
        QtRow("两端内置，无需另装", "在助手与电视 QuietTV 中开启，扫码完成绑定。", icon = Glyph.Share, last = true)
        QtSection("设置远程访问")
        QtGroup {
            QtRow("开启远程访问", "登录你的 Tailscale 私有网络", value = "待开启", icon = Glyph.Lock, onClick = { go("remote-login") })
            QtRow("扫码绑定电视", "在电视 QuietTV 中打开远程访问", value = "待绑定", icon = Glyph.Tv, enabled = false)
            QtRow("完成管理授权", "在电视上允许此手机进行 ADB 调试", value = "待授权", icon = Glyph.Tv, enabled = false)
            QtRow("检查远程连接", "切换移动网络后核对连接", value = "待检查", icon = Glyph.Success, enabled = false, last = true)
        }
        QtButton("开启远程访问") { go("remote-login") }
        QtNotice("首次设置请在电视旁完成。电视需要先安装支持远程访问的 QuietTV。")
    } else {
        QtHeading("登录私有网络", "使用你的 Tailscale 账号，为手机助手开启加密连接。")
        QtGroup { QtRow("登录对象", value = "QuietTV 手机助手"); QtRow("授权方式", value = "浏览器登录"); QtRow("连接范围", value = "本助手的远程管理", last = true) }
        QtNotice("内置节点运行库和电视绑定协议尚未接入，当前无法发起真实登录。")
        QtButton("开启浏览器登录", enabled = false) {}
    }
}
