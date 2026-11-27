package home.quiet.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.data.DeviceEntry
import kotlin.math.roundToInt

@Composable fun SavedTelevisionRow(device: DeviceEntry, name: String, selected: Boolean, connected: Boolean,
    enabled: Boolean, select: () -> Unit, rename: () -> Unit, remove: () -> Unit) {
    val c = LocalPrototypeColors.current
    val distance = with(LocalDensity.current) { 88.dp.toPx() }
    var offset by remember(device.identityKey, enabled) { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { delta -> offset = (offset + delta).coerceIn(-distance, 0f) }
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(c.surface)
        .semantics { customActions = listOf(CustomAccessibilityAction("删除设备") { if (enabled) remove(); enabled }) }) {
        Box(Modifier.align(Alignment.CenterEnd).width(88.dp).fillMaxHeight().background(c.danger)
            .clickable(enabled = enabled && offset < 0, role = Role.Button, onClick = remove), contentAlignment = Alignment.Center) {
            if (offset < 0) Text("删除", color = androidx.compose.ui.graphics.Color.White, fontSize = QtType.Callout.fontSize)
        }
        Row(Modifier.offset { IntOffset(offset.roundToInt(), 0) }.fillMaxWidth().background(c.surface)
            .draggable(drag, Orientation.Horizontal, enabled = enabled,
                onDragStopped = { velocity -> offset = if (velocity < -300 || velocity <= 300 && offset < -distance / 2) -distance else 0f }),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                QtRow(name, "${if (name == device.model) "" else device.model + "  "}Android ${device.release}\n${if (connected) "已连接" else if (selected) "当前电视  未连接" else "已保存"}",
                    icon = Glyph.Tv, last = true, onClick = if (enabled) ({ if (offset < 0) offset = 0f else select() }) else null)
            }
            Box(Modifier.width(56.dp).heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = rename), contentAlignment = Alignment.Center) {
                Text("备注", fontSize = QtType.Footnote.fontSize, color = c.accent)
            }
        }
    }
}
