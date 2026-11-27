package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import home.quiet.mobile.results.AppOutcomeFilter
import home.quiet.mobile.results.AdKind

@Composable fun InstallHome(state: AssistantState, menu: () -> Unit, action: () -> Unit, guide: () -> Unit, screenshot: () -> Unit, stop: () -> Unit,
    refreshOutcomes: () -> Unit = {}, openOutcomes: (AppOutcomeFilter) -> Unit = {}, performance: () -> Unit = {}, observeAd:(AdKind)->Unit = {},
    upgradeQuietTv: () -> Unit = {}, openPersonal: () -> Unit = {}) {
    val c = LocalPrototypeColors.current; val setup = state.setup
    val receipt=state.installation?.takeIf { r->state.device?.let(r::belongsTo)==true }
    val connected = state.device != null
    val installing = state.busy && state.activeTask in setOf("INSTALL_APK", "DOWNLOAD_QUIETTV", "PREPARE_INSTALL", "PREPARE_HOME", "READ_SETUP", "CONFIGURE_HOME")
    val complete = connected && !installing && state.installRead && setup?.deviceKey == state.device?.key && setup?.complete == true && !state.hasPendingDesktopWrite()
    val installed = connected && state.installRead && setup != null
    val scene = connected && !complete && (installed || installing)
    val pending = state.hasPendingDesktopWrite() || !connected && state.connectionStatus in setOf(ConnectionStatus.Interrupted, ConnectionStatus.Pending)
    val title = when { installing -> state.phase.substringBefore("  "); pending -> if(connected) "先核对操作结果" else "连接中断，先核对结果"; !connected -> "开始使用 QuietTV"; complete -> "设置已完成";
        !state.installRead -> "核对安装状态"; receipt!=null -> "QuietTV 已安装"; setup == null -> "安装 QuietTV"; !setup.configured -> "继续配置 QuietTV"; setup.desiredHome==null || setup.observedHome != setup.desiredHome -> "设为默认桌面"; else -> "验证使用效果" }
    val button = when { installing -> "正在执行"; state.connectionStatus.inProgress -> state.connectionStatus.label; connected && pending -> "核对安装与桌面结果"; !connected -> if (pending) "重新连接并核对" else if (state.connectionStatus == ConnectionStatus.Failed) "重新连接" else "连接电视"; !state.installRead -> "核对安装状态";
        complete -> "查看验证结果"; receipt!=null -> "查看安装结果"; setup == null -> "开始安装"; !setup.configured -> "继续配置"; setup.desiredHome==null || setup.observedHome != setup.desiredHome -> "设为默认桌面"; else -> "验证使用效果" }
    val detail = when { installing -> "进度显示在电视画面中，请保持连接"; pending -> "先读取实际结果，核对前不会重复安装或变更桌面"; !connected -> "手机与电视接入同一局域网，并在电视上开启 ADB 调试。";
        complete -> "QuietTV 已设为默认桌面"; !state.installRead -> "读取当前用户的安装与默认桌面后继续。"; receipt!=null -> if(receipt.enabled !in 0..1) "当前用户已停用 QuietTV，安装记录保留。" else "安装身份已核对，可直接打开 QuietTV。"; setup == null -> "已识别电视，按适配方案安装与配置";
        !setup.configured -> "QuietTV 已安装，继续完成桌面与权限配置"; setup.desiredHome==null || setup.observedHome != setup.desiredHome -> "QuietTV 已安装，设为默认桌面后继续验证。"; else -> "配置已保存，请分别确认 HOME、启动与待机表现" }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !state.busy, role = Role.Button, onClick = menu), verticalAlignment = Alignment.CenterVertically) {
        Text(state.targetName, Modifier.weight(1f), color = c.ink, fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp)
        QtIcon(Glyph.Chevron, color = c.muted, size = 18.dp)
    }
    ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(top = 8.dp), details = state.device?.let {
        "Android ${it.release}" + if (state.installRead) "  " + if (installed) "QuietTV 已安装" else "QuietTV 未安装" else ""
    })
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 16.dp).height(if (scene) 264.dp else if (complete) 200.dp else 232.dp)
        .clickable(role = Role.Button) { if (complete) screenshot() else action() }, contentAlignment = Alignment.Center) {
        val pictureWidth = if (scene) maxWidth * .88f else if (complete) maxWidth * .9f else maxWidth
        val pictureHeight = pictureWidth * (992f / 1586f)
        Box(Modifier.align(if (scene) Alignment.TopEnd else Alignment.Center).padding(top = if (scene) 6.dp else 0.dp).requiredSize(pictureWidth, pictureHeight).graphicsLayer { if (scene) { rotationY = -5f; cameraDistance = 700f } }) {
            Image(painterResource(if (state.preferences.dark || complete) R.drawable.tv_coast_dark else R.drawable.tv_coast_light), "电视外观", Modifier.fillMaxSize())
            val capture = state.capture?.takeIf { complete && it.deviceKey == state.device?.key }
            val bitmap = remember(capture?.path) { capture?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
            if (bitmap != null) Image(bitmap, "电视画面  ${capture?.createdAt?.let(::recordTime)}", Modifier.offset(x = pictureWidth * .0625f, y = pictureHeight * .111f).width(pictureWidth * .875f).height(pictureHeight * .746f))
            else if (!connected || scene || complete) Box(Modifier.offset(x = pictureWidth * .063f, y = pictureHeight * .114f).width(pictureWidth * .874f).height(pictureHeight * .741f).background(Color(0xF2080E18)).padding(start = if (scene) 32.dp else 0.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (scene) 5.dp else 7.dp)) {
                    QtIcon(if (!connected) connectionGlyph(state.connectionStatus) else if (installing) Glyph.Refresh else Glyph.Success,
                        color = if (!connected) connectionColor(state.connectionStatus, darkSurface = true) else Color(0xFF64B4FF), size = 23.dp)
                    Text(if (!connected) state.connectionStatus.label else if (complete) "设置完成" else title,
                        color = if (!connected) connectionColor(state.connectionStatus, darkSurface = true) else Color(0xFFF5F7FA), fontSize = if (scene) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold)
                    if (!connected) Text(state.connectionStatus.hint, color = Color(0xFFBDC6D5), fontSize = 11.sp, textAlign = TextAlign.Center)
                    if (connected) Text(when { complete -> "尚未读取当前电视画面"; installing -> state.phase.substringBefore("  "); setup?.configured == true -> "验证通过 ${setup.passedChecks}/4 项"; receipt!=null -> if(receipt.canOpen) "安装已核对  可直接打开" else "安装已核对  当前不可打开"; else -> "下一步配置桌面与权限" }, color = Color(0xFFBDC6D5), fontSize = if (scene) 10.sp else 11.sp)
                    state.progress?.takeIf { installing }?.let { progress ->
                        Text("${(progress.fraction * 100).toInt()}%", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        ByteProgress(progress.fraction, Modifier.width(pictureWidth * .62f).height(4.dp))
                    }
                    if (scene) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        listOf("安装", "配置", "验证").forEachIndexed { index, text -> Text(text, color = if (index == (if (!installed) 0 else if (setup?.configured != true) 1 else 2)) Color(0xFF80C1FF) else Color(0xFFA4ADBD), fontSize = 10.sp) }
                    }
                }
            }
        }
        if (scene) {
            val transition = rememberInfiniteTransition(label = "传输数据")
            val offset by transition.animateFloat(0f, -57f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "数据帧")
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / 360; val sy = size.height / 264
                val path = Path().apply { moveTo(108 * sx, 178 * sy); cubicTo(162 * sx, 222 * sy, 218 * sx, 215 * sy, 280 * sx, 174 * sy) }
                drawPath(path, Color(0x4D257FC8), style = Stroke(1.dp.toPx()))
                if (installing) drawPath(path, Color(0xFF61BCFF), style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * sx, 15 * sx), offset * sx)))
            }
            Column(Modifier.align(Alignment.BottomStart).offset(x = 24.dp, y = (-5).dp).size(120.dp, 226.dp).shadow(10.dp, RoundedCornerShape(21.dp)).clip(RoundedCornerShape(21.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6E7580), Color(0xFF151920), Color(0xFF080B10), Color(0xFF4D5562)))).border(1.dp, Color(0xFF5B606C), RoundedCornerShape(21.dp)).padding(horizontal = 5.dp, vertical = 12.dp)) {
                Column(Modifier.fillMaxSize().clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(Color(0xFF102132), Color(0xFF070E18)))).padding(horizontal = 7.dp, vertical = 11.dp)) {
                    Row { Text("Quiet", color = Color(0xFFE6F1FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold); Text("TV", color = Color(0xFF62BAFF), fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text("ADB", color = Color(0xFF91CFB6), fontSize = 7.sp, fontFamily = FontFamily.Monospace) }
                    Text("TASK CONSOLE", color = Color(0xFF7893B0), fontSize = 6.sp, letterSpacing = 1.sp, modifier = Modifier.padding(top = 12.dp))
                    Column(Modifier.height(71.dp).padding(top = 6.dp)) {
                        listOf(if (installed) "> package read back" else "> package preflight", setup?.packageName ?: state.artifact?.packageName.orEmpty(), state.phase.substringBefore("  "), if (setup?.configured == true) "> config read back" else "> awaiting next step").forEachIndexed { i, line -> Text(line, color = if (i % 2 == 0) Color(0xFF8CA8C6) else Color(0xFF81CDB8), fontSize = 7.sp, lineHeight = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
                    }
                    Spacer(Modifier.weight(1f)); Text(if (installing) "正在执行" else "安装已完成", color = Color(0xFFA5BBD1), fontSize = 8.sp)
                    Text(state.progress?.takeIf { installing }?.let { "${(it.fraction * 100).toInt()}%" } ?: if (installing) "核对中" else "已读回", color = Color(0xFFE6F1FF), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    ByteProgress(state.progress?.fraction ?: if (installed) 1f else 0f, Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp))
                    Text(if (installing) "保持手机与电视连接" else "安装状态已读取", color = Color(0xFF7893B0), fontSize = 6.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
    QtGap(QtSpacing.Section)
    if (complete) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.heightIn(min = 48.dp).clickable(enabled = !state.busy, role = Role.Button, onClick = action),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QtIcon(Glyph.Success, color = c.good, size = 22.dp)
            Text(title, color = c.ink, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(detail, color = if (c.ink == Color.Black) Color(0xFF63636B) else c.muted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp))
        QtGap()
        QtButton("去个性化设置桌面", secondary = true, enabled = !state.busy, onClick = openPersonal)
    } else {
        if (connected) Text("下一步", color = c.muted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(bottom = 8.dp))
        Text(title, color = c.ink, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = c.muted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp))
        QtGap()
        QtButton(if (installing) "查看安装进度" else button, enabled = state.ready, home = true, onClick = action)
        if (installing) { QtGap(QtSpacing.Related); QtTextButton("停止后续步骤", onClick = stop) }
        if (!connected) Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = guide).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Text("如何开启电视 ADB", color = c.accent, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium); QtIcon(Glyph.Chevron, color = c.accent, size = 18.dp)
        }
    }
    if (connected && installed && !installing) {
        state.availableQuietTvUpdate?.let { update ->
            QtGap()
            QtGroup {
                QtRow(
                    "升级 QuietTV ${update.versionName}",
                    detail = "${update.compatibilityLabel}  保留现有桌面与数据",
                    value = "构建 ${update.code}",
                    icon = Glyph.Update,
                    last = true,
                    enabled = !state.busy && !state.hasPendingDesktopWrite(),
                    onClick = upgradeQuietTv,
                )
            }
        }
    }
    state.appOutcomes?.takeIf { complete }?.let { summary ->
        QtGap(QtSpacing.Section)
        HomeAppOutcomes(summary, connected, state.busy || state.deviceListBusy, refreshOutcomes, openOutcomes)
        HomePerformance(state,performance)
        HomeAdObservations(state.adContext,state.adObservations,state.busy || state.deviceListBusy,observeAd)
    }
}
@Composable private fun ByteProgress(fraction: Float, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF2C384A))) { Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Color(0xFF64B4FF))) }
}
