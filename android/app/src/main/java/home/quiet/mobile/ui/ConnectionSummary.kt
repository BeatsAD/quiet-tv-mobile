package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.ConnectionMethod
import home.quiet.mobile.task.ConnectionStatus
import home.quiet.mobile.task.ConnectionTone
import home.quiet.mobile.task.AssistantState

@Composable fun CurrentTelevision(state: AssistantState, manage: () -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clickable(enabled = !state.busy && !state.deviceListBusy, role = Role.Button, onClick = manage)
        .semantics(mergeDescendants = true) { contentDescription = "当前电视，${state.targetName}，${state.connectionStatus.label}，选择电视" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QtIcon(Glyph.Tv, color = c.muted, size = 18.dp)
        Text(if (state.selectedDevice == null && state.device == null) "选择电视" else state.targetName,
            modifier = Modifier.weight(1f), color = c.ink, fontSize = 14.sp, lineHeight = 22.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(state.connectionStatus.label, color = connectionColor(state.connectionStatus), fontSize = 12.sp, lineHeight = 18.sp)
        QtIcon(Glyph.Chevron, color = c.muted, size = 16.dp)
    }
}

@Composable internal fun connectionColor(status: ConnectionStatus, darkSurface: Boolean = false): Color {
    val light = !darkSurface && LocalPrototypeColors.current.ink == Color.Black
    return when (status.tone) {
        ConnectionTone.Neutral -> if (light) Color(0xFF63636B) else Color(0xFF98989E)
        ConnectionTone.Progress -> if (light) Color(0xFF005AC1) else Color(0xFF0A84FF)
        ConnectionTone.Warning -> if (light) Color(0xFF986224) else Color(0xFFFFD18A)
        ConnectionTone.Success -> if (light) Color(0xFF25845F) else Color(0xFF6ED5B3)
        ConnectionTone.Failure -> if (light) Color(0xFFC3414D) else Color(0xFFFF9A9F)
    }
}
internal fun connectionGlyph(status: ConnectionStatus) = when (status.tone) {
    ConnectionTone.Progress -> Glyph.Refresh
    ConnectionTone.Warning, ConnectionTone.Failure -> Glyph.Warning
    ConnectionTone.Success -> Glyph.Success
    ConnectionTone.Neutral -> Glyph.Link
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ConnectionSummary(status: ConnectionStatus, method: ConnectionMethod, modifier: Modifier = Modifier, details: String? = null, showMethod: Boolean = true) {
    val color = connectionColor(status)
    val muted = connectionColor(ConnectionStatus.Disconnected)
    FlowRow(modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            QtIcon(connectionGlyph(status), color = color, size = 16.dp)
            Text(status.label, color = color, fontSize = 14.sp, lineHeight = 22.sp)
        }
        if (showMethod) Text("方式  ${method.label}", color = muted, fontSize = 14.sp, lineHeight = 22.sp)
        if (details != null) Text(details, color = muted, fontSize = 12.sp, lineHeight = 18.sp)
    }
}
