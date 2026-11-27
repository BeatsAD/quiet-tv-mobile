package home.quiet.mobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import home.quiet.mobile.adb.RemoteKey
import home.quiet.mobile.task.*
import kotlin.math.abs

@Composable internal fun RemoteExtras(state: AssistantState, model: AssistantViewModel) {
    val enabled = state.device?.uniqueIdentity == true && !state.busy
    val colors = LocalPrototypeColors.current
    val haptic = LocalHapticFeedback.current
    var numbers by rememberSaveable { mutableStateOf(false) }
    fun press(key: RemoteKey) {
        if (model.state.value.busy) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        model.sendKey(key)
    }
    Box(Modifier.fillMaxWidth().height(112.dp).background(colors.soft, RoundedCornerShape(14.dp))
        .semantics { contentDescription = "触控板，滑动选择方向，轻点确定"; onClick("确定") { if (enabled) press(RemoteKey.Select); enabled } }
        .pointerInput(state.device?.key, state.device?.user) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val up = waitForUpOrCancellation()
                if (up != null && model.state.value.device?.uniqueIdentity == true) {
                    val delta = up.position - down.position
                    press(when {
                        delta.getDistance() < viewConfiguration.touchSlop -> RemoteKey.Select
                        abs(delta.x) >= abs(delta.y) -> if (delta.x < 0) RemoteKey.Left else RemoteKey.Right
                        else -> if (delta.y < 0) RemoteKey.Up else RemoteKey.Down
                    })
                }
            }
        }, contentAlignment = Alignment.Center) { Text("触控板", color = colors.muted) }
    QtGap()
    QtGroup {
        QtRow("上一频道", enabled = enabled, onClick = { press(RemoteKey.ChannelUp) })
        QtRow("下一频道", enabled = enabled, onClick = { press(RemoteKey.ChannelDown) })
        QtRow("电视设置", enabled = enabled, onClick = { press(RemoteKey.Settings) })
        QtRow("数字键盘", enabled = enabled, last = true, onClick = { numbers = true })
    }
    if (numbers) QtSheet("数字键盘", "", { numbers = false }) {
        RemoteKey.entries.filter { it.name.startsWith("Digit") }.sortedBy { (it.code - 8 + 10) % 10 }
            .chunked(3).forEach { keys ->
                Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) { keys.forEach { key ->
                    Box(Modifier.weight(1f)) { QtButton((key.code - 7).toString(), enabled = enabled, secondary = true) { press(key) } }
                } }
                QtGap(QtSpacing.Text)
            }
    }
}
