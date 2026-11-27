package home.quiet.mobile.ui

import android.app.TimePickerDialog
import android.hardware.ConsumerIrManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val canEdit = ready && schedule?.optBoolean("timerAvailable") == true && !state.tvBridge.syncing
    val due = schedule?.optLong("sleepAt") ?: 0L
    val daily = schedule?.optInt("dailySleepMinute", -1) ?: -1
    val timerUnavailable = when {
        device == null -> "未连接"
        schedule?.has("timerAvailable") != true -> "待核对"
        !schedule.optBoolean("timerAvailable") -> "待电视授权"
        else -> null
    }
    val hasInfrared = remember(context) { context.getSystemService(ConsumerIrManager::class.java)?.hasIrEmitter() == true }
    fun setTimer(field: String, value: Int) {
        if (model.state.value.matchesConfirmation(state) && !model.state.value.tvBridge.syncing) {
            model.bridgeApply("power", field, value) { page = "" }
        }
    }
    QtSheet(page.ifEmpty { "电源" }, state.targetName, { if (page.isEmpty()) close() else page = "" }) {
        when (page) {
            "红外开机" -> InfraredControls(state, model)
            "屏幕休眠" -> QtGroup {
                val options = listOf(1, 5, 15, 30, 60)
                options.forEachIndexed { index, minutes ->
                    QtRow("$minutes 分钟", enabled = ready, last = index == options.lastIndex,
                        onClick = { model.setScreenTimeout(minutes); close() })
                }
            }
            "单次待机" -> QtGroup {
                listOf(15, 30, 60).forEach { minutes ->
                    QtRow("$minutes 分钟后", enabled = canEdit, onClick = { setTimer("sleepMinutes", minutes) })
                }
                QtRow("取消单次待机", enabled = canEdit && due > 0, last = true, onClick = { setTimer("sleepMinutes", 0) })
            }
            "每日待机" -> QtGroup {
                QtRow("选择电视时间", enabled = canEdit, onClick = {
                    TimePickerDialog(context, { _, hour, minute -> setTimer("dailySleepMinute", hour * 60 + minute) },
                        if (daily < 0) 22 else daily / 60, if (daily < 0) 0 else daily % 60, true).show()
                })
                QtRow("取消每日待机", enabled = canEdit && daily >= 0, last = true,
                    onClick = { setTimer("dailySleepMinute", -1) })
            }
            else -> {
                val c = LocalPrototypeColors.current
                val cards = listOf(
                    Triple(PowerCommand.Sleep, Glyph.Moon, c.accent),
                    Triple(PowerCommand.Wake, Glyph.Sun, c.good),
                    Triple(PowerCommand.Restart, Glyph.Refresh, c.warning),
                    Triple(PowerCommand.Shutdown, Glyph.Power, c.danger),
                )
                cards.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                        pair.forEach { (cmd, glyph, tint) ->
                            Row(
                                Modifier.weight(1f).height(68.dp).alpha(if (ready) 1f else 0.42f)
                                    .clip(RoundedCornerShape(14.dp)).background(c.surface)
                                    .clickable(enabled = ready, role = Role.Button) { action(cmd) }
                                    .padding(horizontal = QtSpacing.Content),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related),
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    QtIcon(glyph, color = tint, size = 19.dp)
                                }
                                Text(
                                    cmd.label,
                                    color = if (cmd == PowerCommand.Shutdown) c.danger else c.ink,
                                    fontSize = QtType.Callout.fontSize,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    QtGap(QtSpacing.Text)
                }
                QtGap(QtSpacing.Related)
                QtSection("睡眠定时")
                QtGap(QtSpacing.Text)
                QtGroup {
                    QtRow("单次待机", value = timerUnavailable ?: if (due > 0) DateFormat.getDateTimeInstance().format(Date(due)) else "未开启",
                        enabled = canEdit, onClick = { page = "单次待机" })
                    QtRow("每日待机", value = timerUnavailable ?: if (daily >= 0) "%02d:%02d 每日".format(daily / 60, daily % 60) else "未开启",
                        enabled = canEdit, onClick = { page = "每日待机" })
                    QtRow("屏幕休眠", enabled = ready && (device?.api ?: 0) >= 17, last = true, onClick = { page = "屏幕休眠" })
                }
                schedule?.optString("lastSleepResult")?.takeIf(String::isNotBlank)?.let { QtNotice(it) }
                QtGap(QtSpacing.Related)
                QtSection("远程唤醒")
                QtGap(QtSpacing.Text)
                val canWake = model.canWakeSelected()
                QtGroup {
                    QtRow("网络唤醒 (WOL)", value = if (canWake) "局域网" else "未配置",
                        enabled = canWake && !state.deviceListBusy && !state.busy, onClick = { model.wakeSelected() })
                    QtRow("红外开机", value = if (hasInfrared) null else "无红外发射器", last = true,
                        onClick = { page = "红外开机" })
                }
                if (device == null) {
                    QtGap(QtSpacing.Related)
                    QtButton("连接电视", onClick = connect)
                } else QtTextButton("刷新电源状态", icon = Glyph.Refresh, enabled = !state.busy) { model.readPower() }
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
    val guidance = when {
        !clipboard -> "先在电视上选中输入框，看到光标后再发送。"
        supported -> "发送后，在电视输入框里选择「粘贴」。"
        else -> "这类文字需要电视端 QuietTV 支持剪贴板。"
    }
    QtSheet("输入文字", guidance, ::dismiss, protectDraft = draft.isNotEmpty()) {
        QtField("文字", draft, { draft = it.take(200) }, "输入要发送的文字", framed = true)
        state.error?.let { QtNotice(it, true) }
        QtGap()
        QtButton(if (clipboard) "发送到电视剪贴板" else "发送文字",
            enabled = supported && draft.isNotBlank() && state.device?.uniqueIdentity == true && !state.busy && !state.tvBridge.syncing) {
            model.sendText(draft, close)
        }
    }
}
