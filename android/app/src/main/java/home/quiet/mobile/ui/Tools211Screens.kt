package home.quiet.mobile.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

@Composable
internal fun TvWeatherSettingsScreen(
    state: AssistantState, model: AssistantViewModel, go: (String) -> Unit,
    section: String = "tv-weather", back: () -> Unit = {},
) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后配置天气位置与来源。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("通过 ADB 读取电视设置") { model.connectTvBridge(false) }
        QtGap(QtSpacing.Related)
        QtButton("管理动态天气资源（下载/卸载）", secondary = true) { go("general-components") }
        return
    }
    val w = frame.domain("weather")
    val info = frame.domain("weatherInfo")
    val syncing = bridge.syncing
    val cityLabel = w.optString("city").ifBlank { info.optString("locatedCity") }.ifBlank { "自动定位" }
    val weatherLabel = info.optString("weatherText").ifBlank { info.optString("weatherSceneLabel") }.ifBlank { "未读取" }
    val sourceDetail = info.optString("weatherSource").takeIf(String::isNotBlank)?.let { "来源  $it" }
    if (section == "tv-weather-sources") {
        WallpaperWeatherSources(frame, model, syncing)
        return
    }
    if (section == "tv-weather-location") {
        val title = frame.fieldTitle("autoLocation", "自动定位")
        QtGroup {
            QtRow(title, enabled = !syncing, trailing = {
                QtSwitch(w.optBoolean("autoLocation", true), title, !syncing) {
                    model.bridgeApply("weather", "autoLocation", it)
                }
            })
            QtRow("手动选择位置", value = w.optString("city").ifBlank { "尚未选择" },
                last = true, onClick = { go("tv-weather-city") })
        }
        return
    }
    val cityOnly = section == "tv-weather-city"
    if (!cityOnly) {
        QtGroup {
            QtRow("当前位置", value = cityLabel)
            QtRow("当前天气", detail = sourceDetail, value = weatherLabel)
            QtRow("自动定位", last = true, trailing = {
                QtSwitch(w.optBoolean("autoLocation", true), "自动定位", !syncing) { model.bridgeApply("weather", "autoLocation", it) }
            })
        }
        QtGap(QtSpacing.Related)
        QtButton("立即刷新电视天气", secondary = true, enabled = !syncing) { model.bridgeApply("weather", "refresh", true, fullRefresh = true) }
    }

    if (!cityOnly) {
        QtGap(QtSpacing.Section); QtSection("手动查找城市"); QtGap(QtSpacing.Text)
    }
    QtField("城市或地区", query, { query = it.take(40) }, "例如：北京、杭州、成都", framed = true)
    QtGap(QtSpacing.Related)
    QtButton("查找城市", secondary = true, enabled = !syncing && query.isNotBlank()) { model.bridgeSearchPlaces(query) }
    if (bridge.weatherPlaces.isNotEmpty()) {
        QtGap(QtSpacing.Related)
        QtGroup {
            bridge.weatherPlaces.take(12).forEachIndexed { idx, place ->
                QtRow(place.optString("name"), detail = place.optString("area"), last = idx == minOf(bridge.weatherPlaces.size, 12) - 1, enabled = !syncing, onClick = {
                    model.bridgeApply("weather", "cityCode", place.optString("code"), fullRefresh = true) { if (cityOnly) back() }
                })
            }
        }
    }
    if (cityOnly) return

    val providerOpts = frame.fieldOptions("provider")
    if (providerOpts.isNotEmpty()) {
        val current = w.optString("provider", "auto")
        QtGap(QtSpacing.Section)
        QtSection("天气来源"); QtGap(QtSpacing.Text)
        QtChoices(providerOpts.map { it.second }, providerOpts.firstOrNull { it.first.toString() == current }?.second ?: current) { chosen ->
            providerOpts.firstOrNull { it.second == chosen }?.let { model.bridgeApply("weather", "provider", it.first, fullRefresh = true) }
        }
    }
    QtGap(QtSpacing.Section)
    QtGroup {
        QtRow("动态天气壁纸组件", icon = Glyph.Sun, last = true, onClick = { go("general-components") })
    }
}

@Composable
private fun WallpaperWeatherSources(frame: home.quiet.mobile.personal.TvBridgeFrame, model: AssistantViewModel, syncing: Boolean) {
    val handler = LocalUriHandler.current
    val info = frame.domain("weatherInfo")
    val weather = frame.domain("weather")
    val observed = info.optLong("weatherObservedAt")
    val observedLabel = if (observed > 0) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone(frame.metadata.optString("timeZone", "UTC"))
        }.format(Date(observed))
    } else "尚未更新"
    val candidates = listOf("auto" to "自动切换", "qweather" to "和风天气", "uapi" to "UAPI",
        "openweather" to "OpenWeather", "openmeteo" to "Open-Meteo")
    val available = frame.fieldOptions("provider").map { it.first }.toSet()
    var services by rememberSaveable { mutableStateOf(false) }
    QtGroup {
        QtRow("当前来源", value = info.optString("weatherSource").ifBlank { "尚未读取" })
        QtRow("数据时间", value = observedLabel, last = true)
    }
    QtGap(QtSpacing.Section); QtSection("天气来源"); QtGap(QtSpacing.Text)
    QtGroup {
        candidates.forEachIndexed { index, (id, title) ->
            val selected = weather.optString("provider") == id
            val enabled = !syncing && id in available
            val status = when {
                selected -> "已选"
                id !in available && id != "auto" -> "未配置"
                else -> null
            }
            QtRow(title, value = status, enabled = enabled, last = index == candidates.lastIndex, onClick = {
                if (!selected) model.bridgeApply("weather", "provider", id, fullRefresh = true)
            })
        }
    }
    QtGap()
    QtGroup { QtRow("服务说明", last = true, onClick = { services = true }) }
    if (services) QtSheet("服务说明", "天气请求会向所选来源发送地点或坐标。", { services = false }) {
        QtGroup {
            listOf("weatherWebsite" to "天气服务官网", "weatherTerms" to "隐私与条款").forEach { (field, title) ->
                val address = info.optString(field)
                if (address.startsWith("https://")) QtRow(title, onClick = { handler.openUri(address) })
            }
        }
    }
}

@Composable
internal fun TvBackupScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val context = LocalContext.current
    val bridge = state.tvBridge
    val frame = bridge.frame
    var pendingDownloadPath by rememberSaveable { mutableStateOf("") }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null && pendingDownloadPath.isNotBlank()) model.bridgeDownload(pendingDownloadPath, uri)
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "desktop-backup.zip"
            model.bridgeUpload(uri, "backup", name, "", apply = false)
        }
    }
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }

    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后管理桌面备份。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("通过 ADB 读取备份列表") { model.connectTvBridge(false) }
        return
    }
    val backup = frame.domain("backup")
    val syncing = bridge.syncing
    val list = backup.optJSONArray("backups")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
    QtGroup {
        QtRow("自动备份", last = true, trailing = {
            QtSwitch(backup.optBoolean("autoBackup", false), "自动备份", !syncing) { model.bridgeApply("backup", "autoBackup", it) }
        })
    }
    QtGap()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) {
            QtButton("备份仅配置", enabled = !syncing) {
                model.bridgeApply("backup", "create", JSONObject().put("includeAssets", false), fullRefresh = true)
            }
        }
        Box(Modifier.weight(1f)) {
            QtButton("备份含素材", secondary = true, enabled = !syncing) {
                model.bridgeApply("backup", "create", JSONObject().put("includeAssets", true), fullRefresh = true)
            }
        }
    }
    QtGap(QtSpacing.Related)
    QtButton("从手机导入备份文件", secondary = true, enabled = !syncing) {
        importBackup.launch(arrayOf("application/zip", "application/json", "*/*"))
    }

    QtGap(QtSpacing.Section); QtSection("电视已有备份（${list.size}）"); QtGap(QtSpacing.Text)
    if (list.isEmpty()) {
        QtEmpty("暂无桌面备份", "点击上方立即创建一份电视桌面备份。", illustration = EmptyIllustration.Records)
    } else {
        list.forEach { item ->
            val id = item.optString("id")
            val created = item.optLong("created", 0L)
            val timeText = if (created > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(created)) else ""
            val kindText = when (item.optString("kind")) {
                "auto" -> "自动备份"; "before" -> "恢复前备份"; "upgrade" -> "升级前备份"; "imported" -> "导入备份"; else -> "手动备份"
            }
            val sizeText = item.optLong("bytes", 0L).takeIf { it > 0 }?.let(::formatSize).orEmpty()
            QtGroup {
                QtRow(item.optString("name", kindText), detail = listOf(kindText, timeText, sizeText).filter(String::isNotBlank).joinToString("  "), icon = Glyph.Record)
                Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Text)) {
                    Box(Modifier.weight(1f)) {
                        QtTextButton("恢复此备份", enabled = !syncing) {
                            model.bridgeApply("backup", "restore", id, fullRefresh = true)
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        QtTextButton("保存到手机", enabled = !syncing) {
                            pendingDownloadPath = "/api/downloads/backup/$id"
                            saveBackup.launch("QuietTV_备份_${id.take(8)}.zip")
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        QtTextButton("删除", danger = true, enabled = !syncing) {
                            model.bridgeApply("backup", "remove", id, fullRefresh = true)
                        }
                    }
                }
            }
            QtGap(QtSpacing.Related)
        }
    }
}

@Composable
internal fun TvInputsAndBootScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后配置信号源与开机去向。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("通过 ADB 读取电视设置") { model.connectTvBridge(false) }
        return
    }
    val syncing = bridge.syncing
    val boot = frame.domain("boot")
    val inputs = frame.domain("inputs")
    val bootAds = frame.domain("bootAds")
    val sysSettings = frame.domain("systemSettings")

    if (frame.fieldMeta("secondHideHomeApps") != null) {
        QtSection("桌面与启动"); QtGap(QtSpacing.Text)
        val title = frame.fieldTitle("secondHideHomeApps", "第二屏隐藏首屏应用")
        QtGroup {
            QtRow(title, last = true, enabled = !syncing, trailing = {
                QtSwitch(frame.bool("appearance", "secondHideHomeApps"), title, !syncing) {
                    model.bridgeApply("appearance", "secondHideHomeApps", it)
                }
            })
        }
        QtGap(QtSpacing.Section)
    }

    QtSection("开机去向"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("当前开机进入", value = boot.optString("bootLabel", "QuietTV 首页"), icon = Glyph.Home)
        QtRow("恢复默认进入 QuietTV 首页", last = true, enabled = !syncing, onClick = {
            model.bridgeApply("boot", "target", "", fullRefresh = true)
        })
    }

    QtGap(QtSpacing.Section); QtSection("信号源配置"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("默认信号源", value = inputs.optString("watchLabel", inputs.optString("watchTarget", "尚未配置")))
        if (frame.fieldMeta("showWatchTv") != null) {
            val title = frame.fieldTitle("showWatchTv", "在桌面显示「看电视」")
            QtRow(title, enabled = !syncing, trailing = {
                QtSwitch(frame.bool("appearance", "showWatchTv"), title, !syncing) {
                    model.bridgeApply("appearance", "showWatchTv", it)
                }
            })
        }
        QtRow("开机自动进入信号源", trailing = {
            QtSwitch(inputs.optBoolean("autoBootSource", false), "开机自动进入信号源", !syncing) {
                model.bridgeApply("inputs", "autoBoot", it)
            }
        })
        QtRow("重新检测信号源", icon = Glyph.Refresh, enabled = !syncing, onClick = { model.bridgeApply("inputs", "rescan", true, fullRefresh = true) })
        QtRow("在电视打开当前信号源", icon = Glyph.Tv, last = true, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "source") })
    }

    if (bootAds.length() > 0) {
        QtGap(QtSpacing.Section); QtSection("开机广告管理"); QtGap(QtSpacing.Text)
        val status = bootAds.optString("status", "未检测")
        QtGroup {
            QtRow("开机广告状态", detail = bootAds.optString("summary", ""), value = status, icon = Glyph.Tv)
            QtRow("重新检测开机广告", icon = Glyph.Refresh, enabled = !syncing, onClick = { model.bridgeApply("bootAds", "refresh", true, fullRefresh = true) })
            if (bootAds.optBoolean("canDisable", false)) {
                QtRow("关闭开机广告", enabled = !syncing, onClick = { model.bridgeApply("bootAds", "disable", true, fullRefresh = true) })
            }
            if (bootAds.optBoolean("canRestore", false)) {
                QtRow("恢复原广告设置", last = true, enabled = !syncing, onClick = { model.bridgeApply("bootAds", "restore", true, fullRefresh = true) })
            }
        }
    }

    if (sysSettings.length() > 0) {
        QtGap(QtSpacing.Section); QtSection("电视原设置入口"); QtGap(QtSpacing.Text)
        val confirmation = sysSettings.optString("confirmation", "")
        QtGroup {
            QtRow("打开电视原设置", icon = Glyph.Settings, enabled = !syncing, onClick = { model.bridgeApply("systemSettings", "open", true) })
            QtRow("尝试其他打开方式", last = confirmation.isBlank(), enabled = !syncing, onClick = { model.bridgeApply("systemSettings", "next", true) })
            if (confirmation.isNotBlank()) {
                QtRow("已正常打开，记住此方式", last = true, enabled = !syncing, onClick = { model.bridgeApply("systemSettings", "remember", confirmation) })
            }
        }
    }
}

@Composable
internal fun TvMemosScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    var draft by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("") }
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后管理备忘录。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("通过 ADB 读取备忘录") { model.connectTvBridge(false) }
        return
    }
    val syncing = bridge.syncing
    val notes = frame.domain("memos").optJSONArray("notes")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
    var editing by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf(false) }
    val confirm = LocalConfirmation.current
    QtButton("新建备忘录", enabled = !syncing) { editing = true }
    if (editing) {
        fun cancel() { if (draft.isBlank()) editing = false else confirm.ask(ConfirmationContent("放弃备忘录？",
            emptyList(), "尚未保存的内容将丢失。", "放弃修改", "继续编辑")) { editing = false; draft = "" } }
        QtSheet("新建备忘录", "", ::cancel, protectDraft = draft.isNotEmpty()) {
            QtField("内容", draft, { draft = it.take(200) }, "输入内容", framed = true)
            QtGap()
            QtButton("保存", enabled = !syncing && draft.isNotBlank()) {
                model.bridgeApply("memos", "save", JSONObject().put("id", UUID.randomUUID().toString()).put("text", draft.trim()), fullRefresh = true) {
                    draft = ""; editing = false
                }
            }
            state.error?.let { QtNotice(it, true) }
        }
    }
    QtGap(QtSpacing.Section); QtSection("备忘录列表（${notes.size}）"); QtGap(QtSpacing.Text)
    if (notes.isEmpty()) {
        QtEmpty("暂无备忘录")
    } else {
        QtGroup {
            notes.forEachIndexed { idx, note ->
                val id = note.optString("id")
                val done = note.optBoolean("done")
                QtRow(note.optString("text"), value = if (done) "已完成" else "待办", last = idx == notes.lastIndex, trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        Text(if (done) "还原" else "完成", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.accent, modifier = Modifier.padding(QtSpacing.Inline))
                    }
                }, onClick = { model.bridgeApply("memos", "toggle", id) })
            }
        }
        QtGap(QtSpacing.Related)
        notes.filter { it.optBoolean("done") }.takeIf { it.isNotEmpty() }?.let { doneList ->
            QtTextButton("清理最新一条已完成备忘录", danger = true, enabled = !syncing) {
                model.bridgeApply("memos", "remove", doneList.first().optString("id"))
            }
        }
    }
}

@Composable
internal fun TvUpdateAndDiagnosticsScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    var pendingDiagPath by rememberSaveable { mutableStateOf("") }
    val saveDiag = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null && pendingDiagPath.isNotBlank()) model.bridgeDownload(pendingDiagPath, uri)
    }
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后检查电视更新或导出诊断日志。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("通过 ADB 读取电视状态") { model.connectTvBridge(false) }
        return
    }
    val syncing = bridge.syncing
    val deviceMeta = frame.metadata.optJSONObject("device")
    val update = frame.domain("update")
    val available = update.optJSONObject("updateAvailable")
    val diag = frame.domain("diagnostics")

    QtSection("电视端 QuietTV 软件更新"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("当前电视版本", value = "${deviceMeta?.optString("version", "未知")}  构建 ${deviceMeta?.optInt("build", 0)}")
        QtRow("检查状态", value = when {
            update.optBoolean("updateChecking") -> "正在检查…"
            update.optBoolean("updateDownloading") -> "正在下载"
            update.optBoolean("updateReady") -> "安装包已就绪"
            available != null -> "发现新版 ${available.optString("version")}"
            else -> "已是最新或未检查"
        }, last = true)
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) {
            QtButton("电视端检查更新", secondary = true, enabled = !syncing) { model.bridgeApply("update", "check", true) }
        }
        Box(Modifier.weight(1f)) {
            QtButton("通过手机 ADB 升级", enabled = !state.busy) { go("home") }
        }
    }
    if (available != null) {
        val hash = available.optString("sha256")
        QtGap(QtSpacing.Related)
        if (update.optBoolean("updateReady")) {
            QtButton("在电视触发安装新版 ${available.optString("version")}", enabled = !syncing && hash.isNotBlank()) {
                model.bridgeApply("update", "install", hash)
            }
        } else {
            QtButton("让电视下载新版 ${available.optString("version")}", secondary = true, enabled = !syncing && hash.isNotBlank()) {
                model.bridgeApply("update", "download", hash)
            }
        }
    }

    QtGap(QtSpacing.Section); QtSection("诊断日志"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("记录诊断日志", detail = "复现问题前开启，完成后导出给排查工具", last = true, trailing = {
            QtSwitch(diag.optBoolean("recording", false), "记录诊断日志", !syncing) {
                model.bridgeApply("diagnostics", "recording", it)
            }
        })
    }
    QtGap(QtSpacing.Related)
    QtButton("导出电视诊断日志包到手机", secondary = true, enabled = !syncing) {
        model.bridgeApply("diagnostics", "export", true) { receipt ->
            val download = receipt?.optJSONObject("operation")?.optString("download").orEmpty()
            if (download.isNotBlank()) {
                pendingDiagPath = "/$download"
                saveDiag.launch("QuietTV_诊断日志_${System.currentTimeMillis()}.zip")
            }
        }
    }
}
