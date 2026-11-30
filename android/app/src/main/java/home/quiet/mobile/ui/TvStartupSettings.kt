package home.quiet.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import kotlinx.coroutines.delay
import org.json.JSONObject

internal fun JSONObject.objectList(key: String): List<JSONObject> = optJSONArray(key)?.let { items ->
    (0 until items.length()).mapNotNull(items::optJSONObject)
}.orEmpty()

internal fun JSONObject.inputCandidates(defaultOnly: Boolean): List<JSONObject> {
    if (optString("searchState") == "SEARCHING") return emptyList()
    val choices = objectList("candidates").filter { candidate ->
        candidate.optString("id").isNotBlank() && (!defaultOnly ||
            candidate.optBoolean("defaultEligible", candidate.optBoolean("directHdmi") || candidate.optString("kind") == "panel"))
    }
    return choices.groupBy { it.optString("group").ifBlank { it.optString("id") } }.values.map { group ->
        group.firstOrNull { it.optBoolean("isDefault") } ?: group.first()
    }
}

@Composable
internal fun PollTvTool(state: AssistantState, model: AssistantViewModel, needed: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.tvBridge.session, needed) {
        if (state.tvBridge.session == null || !needed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(1100)
                model.refreshTvBridge(silent = true)
            }
        }
    }
}

@Composable
internal fun TvBootOptions(state: AssistantState, frame: TvBridgeFrame, model: AssistantViewModel) {
    val bridge = state.tvBridge
    val enabled = !bridge.syncing && !state.busy
    val boot = frame.domain("boot")
    val current = boot.optString("boot")
    val appTarget = current.isNotBlank() && current != "quiet:hdmi"
    val destinations = frame.fieldOptions("boot")
    var picker by remember(bridge.session) { mutableStateOf<String?>(null) }
    QtSection("开机去向"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("开机去向", value = boot.optString("bootLabel", "QuietTV 首页"), icon = Glyph.Home,
            enabled = enabled && destinations.isNotEmpty(), last = true, onClick = { picker = "boot" })
    }
    if (appTarget && frame.fieldMeta("bootWaitNetwork") != null) {
        QtGap(QtSpacing.Related)
        QtGroup {
            QtRow("等待联网后启动", detail = "电视最多等待 15 秒，超时后继续启动。", enabled = enabled,
                trailing = {
                    QtSwitch(boot.optBoolean("bootWaitNetwork"), "等待联网后启动", enabled) { value ->
                        model.bridgeApply("boot", "bootWaitNetwork", value)
                    }
                })
            val delayOptions = frame.fieldOptions("bootDelaySeconds")
            if (delayOptions.isNotEmpty()) {
                QtRow("启动延迟", value = delayOptions.firstOrNull { it.first == boot.optInt("bootDelaySeconds") }?.second,
                    enabled = enabled, last = true, onClick = { picker = "bootDelaySeconds" })
            }
        }
    }
    picker?.let { field ->
        val options = if (field == "boot") destinations else frame.fieldOptions(field)
        val selected: Any = if (field == "boot") current else boot.optInt(field)
        QtSheet(if (field == "boot") "开机去向" else "启动延迟", "", { picker = null }) {
            QtGroup {
                options.forEachIndexed { index, (value, label) ->
                    QtRow(label, value = if (value == selected) "当前" else null, last = index == options.lastIndex,
                        enabled = enabled, onClick = {
                            if (value == selected) picker = null
                            else model.bridgeApply("boot", field, value) { picker = null }
                        })
                }
            }
        }
    }
}

@Composable
internal fun TvInputOptions(state: AssistantState, frame: TvBridgeFrame, model: AssistantViewModel) {
    if (!frame.hasDomain("inputs")) return
    val bridge = state.tvBridge
    val inputs = frame.domain("inputs")
    val watch = inputs.optJSONObject("watch") ?: JSONObject()
    val saved = watch.optBoolean("targetPresent")
    val owned = inputs.optBoolean("owned")
    val busy = inputs.optBoolean("busy")
    val searching = inputs.optString("searchState") == "SEARCHING"
    val enabled = !bridge.syncing && !state.busy
    val canSelect = enabled && !busy && !searching && !inputs.optBoolean("saving")
    val configurationRevision = inputs.optString("revision")
    val startup = inputs.optString("startupTarget")
    val confirmed = watch.optBoolean("confirmed")
    val canOpen = frame.metadata.optJSONObject("actions")?.optBoolean("inputs.open") == true
    val current = if (saved) watch.optString("label", "HDMI") else if (
        inputs.optJSONObject("configuration")?.optJSONObject("entry") != null
    ) "原厂信号源菜单" else "尚未配置"
    val test = inputs.optJSONObject("test")
    val selection = inputs.optJSONObject("defaultSelection").takeIf { owned }
    var mode by remember(bridge.session) { mutableStateOf<String?>(null) }
    val confirmation = LocalConfirmation.current

    fun search(next: String) {
        if (model.bridgeApply("inputs", "search", true) != null) mode = next
    }

    fun trial(candidate: String) {
        model.bridgeApply("inputs", "test", JSONObject().put("id", candidate)
            .put("revision", configurationRevision).put("label", ""))
    }

    fun confirmTrial(worked: Boolean) {
        val request = test?.optString("request").orEmpty()
        if (request.isBlank()) return
        val payload = JSONObject().put("request", request).put("worked", worked).put("physical", worked)
        if (!worked) {
            model.bridgeApply("inputs", "confirm", payload)
            return
        }
        confirmation.ask(ConfirmationContent("保存试切结果？", confirmationDevice(state),
            "请按实际端口、画面和声音确认。试切原厂菜单时，保存的是菜单入口。", "确认保存"),
            { latest ->
                val fresh = latest.tvBridge.frame?.domain("inputs")
                val running = fresh?.optJSONObject("test")
                latest.matchesConfirmation(state) && latest.tvBridge.session == bridge.session && !latest.tvBridge.syncing &&
                    fresh?.optBoolean("owned") == true && running?.optString("request") == request &&
                    running?.optString("state") == "DISPATCHED_UNVERIFIED"
            }) { model.bridgeApply("inputs", "confirm", payload) }
    }

    PollTvTool(state, model, mode != null || busy || selection?.optString("state") == "CHECKING")
    QtGap(QtSpacing.Section); QtSection("信号源配置"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("默认信号源", value = current, enabled = canSelect, onClick = { search("default") })
        if (canOpen) QtRow("切换信号源", enabled = canSelect, onClick = { search("switch") })
        val defaultCandidate = inputs.inputCandidates(false).firstOrNull { it.optBoolean("isDefault") }
        if (canOpen && saved) {
            QtRow("打开已保存的信号源", enabled = canSelect, onClick = {
                if (defaultCandidate == null) search("saved")
                else model.bridgeApply("inputs", "open", defaultCandidate.optString("id"))
            })
        }
        if (frame.fieldMeta("showWatchTv") != null) {
            val label = frame.fieldTitle("showWatchTv", "在桌面显示「看电视」")
            QtRow(label, enabled = enabled, trailing = {
                QtSwitch(frame.bool("appearance", "showWatchTv"), label, enabled) {
                    model.bridgeApply("appearance", "showWatchTv", it)
                }
            })
        }
        val autoEnter = watch.optBoolean("boot")
        val canAutoEnter = canSelect && (autoEnter || confirmed) && configurationRevision.isNotBlank()
        QtRow("开机自动进入信号源", detail = if (!confirmed) "请先试切并确认画面和声音。" else null,
            enabled = canAutoEnter, trailing = {
                QtSwitch(autoEnter, "开机自动进入信号源", canAutoEnter) { next ->
                    val value = JSONObject().put("enabled", next).put("revision", configurationRevision).put("startup", startup)
                    if (!next) model.bridgeApply("inputs", "autoEnter", value, awaitTask = true)
                    else confirmation.ask(ConfirmationContent("开机自动进入信号源？", confirmationDevice(state) + ("信号源" to current),
                        "完整开机后进入已保存的信号源。现有的应用自启会被替换。", "开启"),
                        { latest ->
                            val fresh = latest.tvBridge.frame?.domain("inputs")
                            latest.matchesConfirmation(state) && latest.tvBridge.session == bridge.session &&
                                !latest.tvBridge.syncing && fresh?.optString("revision") == configurationRevision &&
                                fresh?.optString("startupTarget") == startup && fresh?.optBoolean("busy") == false
                        }) { model.bridgeApply("inputs", "autoEnter", value, awaitTask = true) }
                }
            })
        QtRow("在电视打开信号源列表", icon = Glyph.Tv, last = true, enabled = canSelect,
            onClick = { model.bridgeApply("quick", "run", "source") })
    }
    if (busy && !owned) QtNotice("电视或其他连接正在配置信号源。")
    if (mode == null && owned && (busy || test?.optString("state") == "DISPATCHED_UNVERIFIED")) {
        QtTextButton("查看当前信号源任务", onClick = { mode = "default" })
    }
    mode?.let { selectedMode ->
        val chooseDefault = selectedMode == "default"
        val choices = inputs.inputCandidates(chooseDefault).filter { selectedMode != "saved" || it.optBoolean("isDefault") }
        val title = when (selectedMode) {
            "default" -> "选择默认信号源"
            "saved" -> "打开已保存的信号源"
            else -> "切换信号源"
        }
        QtSheet(title, "", { mode = null }) {
            val failure = inputs.optString("error")
            if (searching) QtNotice(inputs.optString("stage").ifBlank { "正在检测信号源…" })
            else if (failure.isNotBlank()) QtNotice(failure, true)
            else if (choices.isEmpty() && !bridge.syncing) QtNotice("暂未找到可用信号源。")
            choices.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                    row.forEach { candidate ->
                        val id = candidate.optString("id")
                        val name = candidate.optString("label", id)
                        Box(Modifier.weight(1f)) {
                            QtButton(if (candidate.optBoolean("isDefault")) "$name  当前默认" else name,
                                enabled = canSelect && (!chooseDefault || configurationRevision.isNotBlank()), secondary = true) {
                                when {
                                    !chooseDefault -> model.bridgeApply("inputs", "open", id) { mode = null }
                                    !candidate.has("defaultEligible") -> trial(id)
                                    else -> model.bridgeApply("inputs", "setDefault",
                                        JSONObject().put("id", id).put("revision", configurationRevision))
                                }
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                QtGap(QtSpacing.Text)
            }
            if (owned && chooseDefault) {
                val currentCandidate = choices.firstOrNull { it.optBoolean("isDefault") }
                if (canSelect && currentCandidate != null && selection?.optString("state") != "TRIAL") {
                    QtTextButton("重新试切当前默认信号源", onClick = { trial(currentCandidate.optString("id")) })
                }
                val name = selection?.optString("label").orEmpty()
                when (selection?.optString("state")) {
                    "CHECKING" -> QtNotice("正在核对 $name")
                    "SAVED" -> QtNotice("已设为默认  $current")
                    "RECORDED" -> QtNotice("已记录试切结果")
                    "TRIAL" -> selection.optString("candidate").takeIf(String::isNotBlank)?.let { id ->
                        if (!busy) QtButton("试切 $name", enabled = canSelect) { trial(id) }
                    }
                }
                if (test != null && test.optString("state") !in setOf("SAVED", "CANCELLED", "CANCELLED_UNVERIFIED")) {
                    val phase = when (test.optString("state")) {
                        "DISPATCHED_UNVERIFIED" -> "请核对电视上的端口、画面和声音。"
                        "FAILED" -> "试切未完成"
                        "EXPIRED" -> "试切已过期"
                        "REJECTED" -> "已保留原配置"
                        else -> "正在处理试切"
                    }
                    QtNotice(test.optString("failure").ifBlank { phase })
                    if (test.optString("state") == "DISPATCHED_UNVERIFIED") {
                        QtGroup {
                            QtRow("画面和声音正常", enabled = enabled, onClick = { confirmTrial(true) })
                            QtRow("不正常，保留原配置", enabled = enabled, last = true, onClick = { confirmTrial(false) })
                        }
                    }
                }
            }
            if (owned && (busy || searching)) {
                QtTextButton(if (searching) "停止检测" else "结束当前测试", enabled = enabled,
                    onClick = { model.bridgeApply("inputs", "cancel", true) })
            } else QtTextButton("重新检测信号源", enabled = canSelect, onClick = { search(selectedMode) })
            if (bridge.syncing) QtNotice(bridge.message)
            state.error?.let { QtNotice(it, true) }
        }
    }
}

@Composable
internal fun TvBootAds(state: AssistantState, frame: TvBridgeFrame, model: AssistantViewModel) {
    if (!frame.hasDomain("bootAds")) return
    val bridge = state.tvBridge
    val ads = frame.domain("bootAds")
    val enabled = !bridge.syncing && !state.busy
    val status = ads.optString("status")
    val revision = ads.optString("revision")
    val label = when (status) {
        "applied" -> "已应用  下次开机核对"
        "configured" -> "电视已有适用设置"
        "available" -> "可关闭"
        "unsupported" -> "当前电视暂不支持"
        "review" -> "需要核对"
        else -> "待检测"
    }
    val confirmation = LocalConfirmation.current
    fun change(restore: Boolean) {
        val title = if (restore) "恢复开机广告设置" else "关闭开机广告"
        val detail = if (restore) "将撤销 QuietTV 记录的修改，广告可能再次出现。"
            else ads.optString("impact").ifBlank { "电视将应用匹配当前固件的设置，请在下次开机核对。" }
        confirmation.ask(ConfirmationContent("$title？", confirmationDevice(state), detail, if (restore) "确认恢复" else "确认关闭"),
            { latest ->
                latest.matchesConfirmation(state) && latest.tvBridge.session == bridge.session && !latest.tvBridge.syncing &&
                    latest.tvBridge.frame?.str("bootAds", "revision") == revision
            }) { model.bridgeApply("bootAds", if (restore) "restore" else "apply", revision, fullRefresh = true, awaitTask = true) }
    }
    QtGap(QtSpacing.Section); QtSection("开机广告管理"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("开机广告状态", detail = ads.optString("detail"), value = label, icon = Glyph.Tv)
        if (ads.optBoolean("canCheck")) QtRow("重新检测开机广告", icon = Glyph.Refresh, enabled = enabled,
            onClick = { model.bridgeApply("bootAds", "check", "", fullRefresh = true, awaitTask = true) })
        if (ads.optBoolean("needsAuthorization")) QtRow("在电视允许管理 ADB", enabled = enabled,
            onClick = { model.bridgeApply("management", "connect", true) })
        if (status == "available") QtRow("关闭开机广告", enabled = enabled && revision.isNotBlank(), last = true,
            onClick = { change(false) })
        if (status == "applied") QtRow("恢复原广告设置", enabled = enabled && revision.isNotBlank(), last = true,
            onClick = { change(true) })
    }
}
