package home.quiet.mobile.ui

import android.app.TimePickerDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import home.quiet.mobile.adb.*
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import java.text.DateFormat
import java.util.Date

@Composable internal fun PowerMenu(state: AssistantState, model: AssistantViewModel, close: () -> Unit, connect: () -> Unit) {
    val context = LocalContext.current
    val confirmation = LocalConfirmation.current
    val device = state.device
    var page by rememberSaveable(device?.key, device?.user) { mutableStateOf("") }
    val ready = device?.uniqueIdentity == true && !state.busy && !state.deviceListBusy
    val schedule = state.tvBridge.frame?.domain("power")
    fun action(command: PowerCommand) {
        if (command == PowerCommand.Restart || command == PowerCommand.Shutdown) {
            confirmation.ask(ConfirmationContent("${command.label}电视？", confirmationDevice(state),
                if (command == PowerCommand.Restart) "重启后需要重新连接电视。" else "关机后无法远程开机。",
                command.label, tone = ConfirmationTone.Danger, icon = Glyph.Power), { it.matchesConfirmation(state) }) {
                close()
                model.sendPower(command)
            }
        } else { close(); model.sendPower(command) }
    }
    QtSheet(page.ifEmpty { "电源" }, state.targetName, close) {
        when (page) {
            "红外开机" -> InfraredControls(state, model)
            "屏幕休眠时间" -> QtGroup { listOf(1, 5, 15, 30, 60).forEach { minutes ->
                QtRow("$minutes 分钟", enabled = ready, onClick = { model.setScreenTimeout(minutes); close() })
            } }
            "睡眠定时" -> {
                val canEdit = ready && schedule?.has("timerAvailable") == true && !state.tvBridge.syncing
                val available = canEdit && schedule?.optBoolean("timerAvailable") == true
                val due = schedule?.optLong("sleepAt") ?: 0L
                val daily = schedule?.optInt("dailySleepMinute", -1) ?: -1
                if (!available) QtNotice(if (schedule?.has("timerAvailable") == true) "请在电视上授权 QuietTV 本机 ADB。" else "需要支持睡眠定时的电视端 QuietTV。")
                QtGroup {
                    QtRow("单次待机", value = if (due > 0) DateFormat.getDateTimeInstance().format(Date(due)) else "关闭")
                    for (minutes in listOf(15, 30, 60)) QtRow("$minutes 分钟后", enabled = available,
                        onClick = { model.bridgeApply("power", "sleepMinutes", minutes) })
                    QtRow("取消单次定时", enabled = canEdit && due > 0, onClick = { model.bridgeApply("power", "sleepMinutes", 0) })
                    QtRow("每日待机（电视时间）", value = if (daily >= 0) "%02d:%02d".format(daily / 60, daily % 60) else "关闭",
                        enabled = available, onClick = {
                            TimePickerDialog(context, { _, h, m ->
                                if (model.state.value.device === device) model.bridgeApply("power", "dailySleepMinute", h * 60 + m)
                            }, if (daily < 0) 22 else daily / 60, if (daily < 0) 0 else daily % 60, true).show()
                        })
                    QtRow("取消每日定时", enabled = canEdit && daily >= 0, last = true,
                        onClick = { model.bridgeApply("power", "dailySleepMinute", -1) })
                }
                schedule?.optString("lastSleepResult")?.takeIf(String::isNotBlank)?.let { QtNotice(it) }
            }
            else -> {
                if (device != null) {
                    QtGroup {
                        PowerCommand.entries.forEach { command ->
                            QtRow(command.label, danger = command == PowerCommand.Shutdown, enabled = ready,
                                onClick = { action(command) })
                        }
                        QtRow("睡眠定时", enabled = ready, onClick = { page = "睡眠定时" })
                        QtRow("屏幕休眠时间", enabled = ready && device.api >= 17, onClick = { page = "屏幕休眠时间" })
                        QtRow("刷新电源状态", value = state.currentPower?.label, enabled = !state.busy, last = true, onClick = { model.readPower() })
                    }
                } else QtButton("连接电视", onClick = connect)
                QtGap()
                QtButton("红外开机", secondary = true) { page = "红外开机" }
                if (model.canWakeSelected()) {
                    QtGap()
                    QtButton("网络唤醒", secondary = true, enabled = !state.deviceListBusy && !state.busy) { model.wakeSelected() }
                    QtNotice("电视需已开启网络唤醒，并与手机处于同一局域网。")
                }
            }
        }
        state.error?.let { QtNotice(it, true) }
    }
}

@Composable internal fun TextEntrySheet(state: AssistantState, model: AssistantViewModel, close: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    val confirm = LocalConfirmation.current
    fun dismiss() {
        if (draft.isEmpty()) close() else confirm.ask(ConfirmationContent("放弃输入？", emptyList(),
            "尚未发送的文字将丢失。", "放弃输入", "继续编辑"), action = close)
    }
    val clipboard = draft.any { it.code !in 32..126 } || "%s" in draft
    val supported = !clipboard || state.tvBridge.frame?.bool("power", "clipboardAvailable") == true
    QtSheet("输入文字", "", ::dismiss, protectDraft = draft.isNotEmpty()) {
        QtField("文字", draft, { draft = it.take(200) }, "输入要发送的文字", framed = true)
        if (clipboard) QtNotice(if (supported) "将写入电视剪贴板，可在目标输入框粘贴。" else "中文输入需要支持剪贴板的电视端 QuietTV。")
        state.error?.let { QtNotice(it, true) }
        QtGap()
        QtButton(if (clipboard) "发送到电视剪贴板" else "发送文字",
            enabled = supported && draft.isNotBlank() && state.device?.uniqueIdentity == true && !state.busy && !state.tvBridge.syncing) {
            model.sendText(draft, close)
        }
    }
}
