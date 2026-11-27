package home.quiet.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.R
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.QuietTvUpdate
import home.quiet.mobile.task.QuietTvUpdatePhase
import home.quiet.mobile.task.TransferProgress
import home.quiet.mobile.task.hasPendingDesktopWrite

@Composable
internal fun QuietTvUpdateSheet(
    state: AssistantState,
    update: QuietTvUpdate,
    close: () -> Unit,
    check: () -> Unit,
    pick: () -> Unit,
    confirm: () -> Unit,
    reconcile: () -> Unit,
    openPerformance: () -> Unit,
) {
    val colors = LocalPrototypeColors.current
    val phase = update.phase
    val plan = state.installPlan?.takeIf { plan ->
        plan.isQuietTvUpdate && state.device?.let { update.matches(it) && plan.deviceKey == it.key && plan.user == it.user } == true
    }
    var details by rememberSaveable(phase, plan?.artifact?.sha256) { mutableStateOf(false) }
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .66f }
    val available = !state.busy && !state.deviceListBusy
    val connected = state.device?.let(update::matches) == true
    QtSheet("软件更新", "", close, height = height, centerTitle = true, cornerRadius = 24.dp,
        footer = {
            when (phase) {
                QuietTvUpdatePhase.Checking, QuietTvUpdatePhase.ReadingApk, QuietTvUpdatePhase.Updating,
                QuietTvUpdatePhase.Reconciling -> QtTextButton("收起", onClick = close)
                QuietTvUpdatePhase.Ready -> if (connected) {
                    QtButton("确认更新", enabled = available && plan != null && !state.hasPendingDesktopWrite(), onClick = confirm)
                } else QtButton("重新连接", enabled = available, onClick = check)
                QuietTvUpdatePhase.Current, QuietTvUpdatePhase.AheadOfRelease -> {
                    QtButton("完成", onClick = close)
                    QtTextButton("选择本地 APK", enabled = available && connected, onClick = pick)
                }
                QuietTvUpdatePhase.Complete -> QtButton("完成", onClick = close)
                QuietTvUpdatePhase.Pending -> {
                    QtButton(if (connected) "核对更新结果" else "重新连接并核对", enabled = available, onClick = reconcile)
                    QtTextButton("稍后核对", onClick = close)
                }
                QuietTvUpdatePhase.CheckFailed, QuietTvUpdatePhase.InstallFailed -> {
                    QtButton(if (connected) "重试" else "重新连接", enabled = available, onClick = check)
                    QtTextButton("选择本地 APK", enabled = available && connected, onClick = pick)
                }
                QuietTvUpdatePhase.InvalidApk -> QtButton("选择本地 APK", enabled = available && connected, onClick = pick)
            }
        }) {
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally) {
            QuietTvUpdateIcon()
            Text("QuietTV", fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, color = colors.ink)
            if (phase in setOf(QuietTvUpdatePhase.Checking, QuietTvUpdatePhase.Current, QuietTvUpdatePhase.AheadOfRelease, QuietTvUpdatePhase.Complete)) {
                update.version?.let {
                    Text("版本 $it", color = colors.muted, style = QtType.Body, modifier = Modifier.padding(top = 4.dp))
                }
            }
            QtGap(QtSpacing.Content)
            when (phase) {
                QuietTvUpdatePhase.Checking -> {
                    val downloading = state.phase.startsWith("正在下载安装包")
                    UpdateProgress(if (downloading) "正在准备安装包" else "正在检查更新",
                        state.progress.takeIf { downloading })
                }
                QuietTvUpdatePhase.ReadingApk -> UpdateProgress("正在校验本地 APK")
                QuietTvUpdatePhase.Ready -> {
                    UpdateStatus("发现新版本")
                    if (plan != null) {
                        QtGap(QtSpacing.Text)
                        Row(Modifier.fillMaxWidth(.88f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            UpdateVersion("当前版本", plan.existing?.versionName.orEmpty())
                            QtIcon(Glyph.Chevron, color = colors.muted, size = 16.dp)
                            UpdateVersion("可用版本", plan.artifact.versionName, accent = true)
                        }
                    }
                    QtGap(QtSpacing.Content)
                    QtDisclosure("更新详情", details, { details = !details }) {
                        if (plan != null) QtGroup {
                            QtRow("来源", value = if (plan.artifact.origin == "SIGNED_RELEASE") "官方发布通道" else "本地 APK")
                            QtRow("签名核验", value = "通过")
                            QtRow("安装包大小", value = formatSize(plan.artifact.bytes), last = true)
                        }
                        state.selectedRelease?.takeIf { it.sha256 == plan?.artifact?.sha256 }?.let { release ->
                            (release.features + release.fixes).take(5).forEach { note ->
                                Text(note, color = colors.muted, style = QtType.Footnote, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        PerformanceBaselinePrompt(state, openPerformance)
                    }
                }
                QuietTvUpdatePhase.Updating -> {
                    UpdateStatus("正在更新")
                    QtGap(QtSpacing.Text)
                    val transferring = state.phase.startsWith("正在传输安装包")
                    val label = when {
                        transferring -> "正在传输安装包"
                        state.phase == "正在等待系统安装结果" -> "正在安装"
                        state.phase.startsWith("正在读回") -> "正在核对安装结果"
                        else -> "正在准备更新"
                    }
                    UpdateProgress(label, state.progress.takeIf { transferring })
                }
                QuietTvUpdatePhase.Reconciling -> UpdateProgress("正在核对更新结果")
                QuietTvUpdatePhase.Current -> UpdateStatus("已是最新版本", Glyph.Success)
                QuietTvUpdatePhase.AheadOfRelease -> UpdateStatus("当前版本高于发布版", Glyph.Success)
                QuietTvUpdatePhase.Complete -> UpdateStatus("更新完成", Glyph.Success)
                QuietTvUpdatePhase.Pending -> {
                    UpdateStatus("更新结果待核对")
                    Text("更新请求已发送", color = colors.muted, style = QtType.Footnote,
                        modifier = Modifier.padding(top = 6.dp))
                }
                QuietTvUpdatePhase.CheckFailed -> UpdateStatus("无法检查更新", Glyph.Warning)
                QuietTvUpdatePhase.InvalidApk -> UpdateStatus("无法使用所选 APK", Glyph.Warning)
                QuietTvUpdatePhase.InstallFailed -> UpdateStatus("更新未完成", Glyph.Warning)
            }
            update.message?.takeIf {
                phase in setOf(QuietTvUpdatePhase.InvalidApk, QuietTvUpdatePhase.InstallFailed) ||
                    phase == QuietTvUpdatePhase.CheckFailed && !it.endsWith("电视连接保留。")
            }?.let {
                Text(it, color = colors.muted, style = QtType.Footnote, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = QtSpacing.Text))
            }
        }
    }
}

@Composable
private fun QuietTvUpdateIcon() {
    val colors = LocalPrototypeColors.current
    Box(Modifier.fillMaxWidth().height(122.dp).background(
        Brush.radialGradient(listOf(colors.accent.copy(alpha = .19f), Color.Transparent)),
    ), contentAlignment = Alignment.Center) {
        Box(Modifier.size(80.dp).clip(RoundedCornerShape(20.dp))) {
            Image(painterResource(R.drawable.quiettv_launcher_background), null,
                Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f })
            Image(painterResource(R.drawable.quiettv_launcher_glass), null,
                Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f })
        }
    }
}

@Composable
private fun UpdateStatus(label: String, icon: Glyph? = null) {
    val colors = LocalPrototypeColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { QtIcon(it, color = if (it == Glyph.Success) colors.good else colors.warning, size = 19.dp) }
        Text(label, color = colors.ink, style = QtType.Subhead, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun UpdateVersion(label: String, value: String, accent: Boolean = false) {
    val colors = LocalPrototypeColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = colors.muted, style = QtType.Caption)
        Text(value, color = if (accent) colors.accent else colors.ink, style = QtType.Headline, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun UpdateProgress(label: String, progress: TransferProgress? = null) {
    val colors = LocalPrototypeColors.current
    val known = progress?.takeIf { it.total > 0 }
    Column(Modifier.fillMaxWidth(.88f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (known == null) Arrangement.Center else Arrangement.SpaceBetween) {
            Text(label, color = colors.muted, style = QtType.Footnote)
            known?.let { Text("${(it.fraction * 100).toInt()}%", color = colors.ink, style = QtType.Footnote) }
        }
        if (known == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.soft)
        else LinearProgressIndicator({ known.fraction }, Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.soft)
    }
}
