package home.quiet.mobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*
import home.quiet.mobile.results.AppOutcomeFilter
import home.quiet.mobile.results.AdKind

@OptIn(ExperimentalFoundationApi::class)
@Composable fun InstallHome(state: AssistantState, menu: () -> Unit, action: () -> Unit,
    control: (String) -> Unit, refreshOutcomes: () -> Unit, openOutcomes: (AppOutcomeFilter) -> Unit,
    performance: () -> Unit, observeAd: (AdKind) -> Unit, upgradeQuietTv: () -> Unit) {
    val c = LocalPrototypeColors.current
    val connected = state.device != null
    val complete = connected && state.installRead && state.setup?.deviceKey == state.device?.key &&
        state.setup?.complete == true && !state.hasPendingDesktopWrite() && state.activeTask !in installTasks
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !state.busy && !state.deviceListBusy,
        role = Role.Button, onClick = menu), verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.selectedDevice == null && !connected) "你的电视" else state.targetName,
            Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = c.ink, fontSize = QtType.LargeTitle.fontSize, lineHeight = QtType.LargeTitle.lineHeight, fontWeight = FontWeight.Bold)
        QtIcon(Glyph.Down, color = c.muted, size = 20.dp)
    }
    ConnectionSummary(state.connectionStatus, state.connectionMethod, details = state.currentPower?.label)
    QtGap(QtSpacing.Section)
    val controls = listOf(Triple("电源", Glyph.Power, "power"), Triple("遥控器", Glyph.Mobile, "remote-control"),
        Triple("截图", Glyph.Camera, "screenshot"), Triple("输入文字", Glyph.ChatBubble, "input"),
        Triple("实时画面", Glyph.Tv, "mirror"), Triple("录屏", Glyph.Video, "recordings"))
    for (pair in controls.chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            pair.forEach { (label, icon, destination) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surface)
                    .combinedClickable(role = Role.Button, enabled = !state.busy,
                        onClick = { control(destination) },
                        onLongClickLabel = if (destination == "power") "电源选项" else null,
                        onLongClick = if (destination == "power") ({ control("power-menu") }) else null)
                    .padding(QtSpacing.Content), verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                    QtIcon(icon, size = 24.dp)
                    Text(label, color = c.ink, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        QtGap(QtSpacing.Related)
    }
    QtTextButton("电源选项") { control("power-menu") }
    QtGap()
    if (!connected) QtButton("连接电视", enabled = state.ready && !state.busy, onClick = action)
    else if (!state.installRead || state.setup == null || state.hasPendingDesktopWrite()) {
        QtGroup { QtRow(if (state.hasPendingDesktopWrite()) "核对操作结果" else if (state.installRead) "安装 QuietTV" else "核对安装状态",
            last = true, onClick = action) }
    } else {
        state.availableQuietTvUpdate?.let { update ->
            QtGroup { QtRow("升级 QuietTV", value = update.versionName, last = true,
                enabled = !state.busy, onClick = upgradeQuietTv) }
        }
        QtTextButton(if (complete) "查看验证结果" else "安装结果与桌面配置", onClick = action)
    }
    state.appOutcomes?.takeIf { complete }?.let { summary ->
        QtGap(QtSpacing.Section)
        HomeAppOutcomes(summary, connected, state.busy || state.deviceListBusy, refreshOutcomes, openOutcomes)
        HomePerformance(state,performance)
        HomeAdObservations(state.adContext,state.adObservations,state.busy || state.deviceListBusy,observeAd)
    }
}

internal val installTasks = setOf("INSTALL_APK", "DOWNLOAD_QUIETTV", "PREPARE_INSTALL", "PREPARE_HOME", "READ_SETUP", "CONFIGURE_HOME")
