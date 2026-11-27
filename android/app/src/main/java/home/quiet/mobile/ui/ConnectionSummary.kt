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

@Composable fun CurrentTelevision(
    state: AssistantState,
    modifier: Modifier = Modifier.fillMaxWidth(),
    fallbackName: String = "选择电视",
    showStatus: Boolean = true,
    manage: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    Row(modifier.heightIn(min = 48.dp)
        .clickable(enabled = !state.busy && !state.deviceListBusy && !state.tvBridge.syncing, role = Role.Button, onClick = manage)
        .semantics(mergeDescendants = true) { contentDescription = "当前电视，${state.targetName}，${state.connectionStatus.label}，选择电视" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        val statusColor = connectionColor(state.connectionStatus)
        QtIcon(Glyph.Tv, color = statusColor, size = 18.dp)
        Text(if (state.selectedDevice == null && state.device == null) fallbackName else state.targetName,
            modifier = Modifier.weight(1f, fill = false), color = c.ink, style = QtType.Subhead,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showStatus) Text(state.connectionStatus.label, color = statusColor, style = QtType.Caption, maxLines = 1)
        QtIcon(Glyph.ChevronDown, color = c.muted, size = 14.dp)
    }
}

@Composable internal fun connectionColor(status: ConnectionStatus, darkSurface: Boolean = false): Color {
    val c = if (darkSurface) prototypeColors(true) else LocalPrototypeColors.current
    return when (status.tone) {
        ConnectionTone.Neutral -> c.muted
        ConnectionTone.Progress -> c.accent
        ConnectionTone.Warning -> c.warning
        ConnectionTone.Success -> c.good
        ConnectionTone.Failure -> c.danger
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
    FlowRow(modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            QtIcon(connectionGlyph(status), color = color, size = 16.dp)
            Text(status.label, color = color, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        }
        if (showMethod) Text("方式  ${method.label}", color = muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        if (details != null) Text(details, color = muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
    }
}
