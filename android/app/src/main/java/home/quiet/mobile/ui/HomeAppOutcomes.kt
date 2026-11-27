package home.quiet.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.results.*

@Composable fun HomeAppOutcomes(summary: AppOutcomeSummary, connected: Boolean, busy: Boolean,
    refresh: () -> Unit, open: (AppOutcomeFilter) -> Unit) {
    val base = LocalPrototypeColors.current
    val c = base
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("优化成果", color = c.ink, fontSize = QtType.Title3.fontSize, lineHeight = QtType.Title3.lineHeight, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (connected) Box(Modifier.size(48.dp).semantics { contentDescription = "核对优化成果" }
                .clickable(enabled = !busy, role = Role.Button, onClick = refresh), contentAlignment = Alignment.Center) { QtIcon(Glyph.Refresh, size = 20.dp) }
        }
        QtGap(QtSpacing.Related)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Content)) {
            AppOutcomeFilter.entries.forEach { filter ->
                val count = summary.items(filter).size
                val value = if (summary.incomplete && count == 0) "—" else count.toString()
                Column(Modifier.weight(1f).heightIn(min = 72.dp).semantics {
                    contentDescription = "${if (filter == AppOutcomeFilter.REMOVED) "预装已移除" else "已停用"}  $value 个  查看对应名单"
                }.clickable(enabled = !busy, role = Role.Button) { open(filter) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                        Text(value, color = c.accent, fontSize = QtType.LargeTitle.fontSize, lineHeight = QtType.LargeTitle.lineHeight, fontWeight = FontWeight.SemiBold)
                        Text("个", color = c.accent, fontSize = QtType.Body.fontSize, lineHeight = QtType.Body.lineHeight)
                        QtIcon(Glyph.Chevron, color = c.accent, size = 18.dp)
                    }
                    Text(if (filter == AppOutcomeFilter.REMOVED) "预装已移除" else "已停用", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                }
            }
        }
        if (summary.pendingCount > 0 || summary.incomplete) {
            QtGap(QtSpacing.Text)
            Text(if (summary.incomplete) "部分记录待核对，已核实结果单独显示" else "${summary.pendingCount} 项待核对，未计入数量", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
        }
        if (summary.checkedAt > 0) {
            QtGap(QtSpacing.Text)
            Text("上次核对  ${recordTime(summary.checkedAt)}", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
        } else if (!connected) {
            QtGap(QtSpacing.Text)
            Text("连接后核对处理结果", color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
        }
    }
}
