package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import home.quiet.mobile.R
import home.quiet.mobile.adb.ScreenPower
import home.quiet.mobile.results.AdKind
import home.quiet.mobile.results.AdResult
import home.quiet.mobile.task.*

@OptIn(ExperimentalFoundationApi::class)
@Composable fun InstallHome(
    state: AssistantState,
    menu: () -> Unit,
    action: () -> Unit,
    guide: () -> Unit,
    stop: () -> Unit,
    control: (String) -> Unit,
    installationResult: () -> Unit,
    configure: () -> Unit,
    openOutcomes: () -> Unit,
    observeAds: () -> Unit,
    upgradeQuietTv: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    val receipt = state.installation?.takeIf { r -> state.device?.let(r::belongsTo) == true }
    val connected = state.device != null
    val installing = state.busy && state.activeTask in installTasks
    val installed = connected && state.installRead && (state.setup?.deviceKey == state.device?.key || receipt != null)
    val step = state.homeStep()
    val complete = !installing && step == HomeStep.Complete
    val pending = step == HomeStep.Reconcile ||
        !connected && state.connectionStatus in setOf(ConnectionStatus.Interrupted, ConnectionStatus.Pending)
    val title = when {
        installing -> state.phase.substringBefore("  ")
        pending -> if (connected) "先核对操作结果" else "连接中断，先核对结果"
        step == HomeStep.Connect -> "开始使用 QuietTV"
        step == HomeStep.Inspect -> "核对安装状态"
        step == HomeStep.Install -> "安装 QuietTV"
        else -> "QuietTV 已安装"
    }
    val button = when {
        installing -> "查看安装进度"
        state.connectionStatus.inProgress -> state.connectionStatus.label
        else -> when (step) {
            HomeStep.Connect -> when {
                pending -> "重新连接并核对"
                state.connectionStatus == ConnectionStatus.Failed -> "重新连接"
                else -> "连接电视"
            }
            HomeStep.Reconcile -> "核对安装与桌面结果"
            HomeStep.Inspect -> "核对安装状态"
            HomeStep.Install -> "安装 QuietTV"
            HomeStep.Result -> "查看安装结果"
            HomeStep.Configure -> "继续配置"
            HomeStep.Verify -> "继续验证"
            HomeStep.Complete -> "查看验证结果"
        }
    }
    val enabled = !state.busy && !state.deviceListBusy

    CurrentTelevision(state, Modifier.fillMaxWidth(), fallbackName = "你的电视", manage = menu)
    QtGap(QtSpacing.Text)

    if (!complete) {
        TvInstallPreviewCard(
            state = state,
            title = title,
            installing = installing,
            installed = installed,
            complete = false,
            onClick = action,
        )
        QtGap(QtSpacing.Content)
        if (!connected || pending) {
            Text(
                if (pending) "先读取实际结果，核对前不会重复安装或变更桌面"
                else "手机与电视接入同一局域网，并在电视上开启 ADB 调试。",
                color = c.muted, style = QtType.Footnote,
            )
            QtGap(QtSpacing.Related)
        }
        QtButton(button, enabled = state.ready && (!state.busy || installing || state.connectionStatus.inProgress), onClick = action)
        if (receipt != null && !installing && (step == HomeStep.Configure || step == HomeStep.Verify)) {
            QtTextButton("查看安装结果", enabled = enabled, onClick = installationResult)
        }
        if (installing) {
            QtGap(QtSpacing.Text)
            QtTextButton("停止后续步骤", onClick = stop)
        }
        if (!connected) {
            QtGap(QtSpacing.Text)
            QtTextButton("如何开启电视 ADB", onClick = guide)
        }
        if (connected && installed && !installing) {
            state.availableQuietTvUpdate?.let { update ->
                QtGap(QtSpacing.Related)
                QtGroup {
                    QtRow("升级 QuietTV", value = update.versionName, icon = Glyph.Update, last = true,
                        enabled = !state.busy && !state.hasPendingDesktopWrite(), onClick = upgradeQuietTv)
                }
            }
        }
        QtGap(QtSpacing.Section)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        QtSection("电视控制")
        state.currentPower?.let { power ->
            Text(power.label, style = QtType.Footnote, color = when (power) {
                ScreenPower.Awake -> c.good
                ScreenPower.Asleep -> c.muted
                ScreenPower.Unknown -> c.warning
            }, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    QtGap(QtSpacing.Text)
    ControlGrid(state, control)

    if (complete) {
        QtGap(QtSpacing.Section)
        QtSection("QuietTV 与守护")
        QtGap(QtSpacing.Text)
        CompletedHomeRows(state, enabled, upgradeQuietTv, configure, observeAds, openOutcomes)
        QtTextButton("查看验证结果", enabled = enabled, onClick = action)
    }
}

@Composable private fun CompletedHomeRows(
    state: AssistantState, enabled: Boolean, upgrade: () -> Unit, configure: () -> Unit,
    observeAds: () -> Unit, openOutcomes: () -> Unit,
) {
    val guard = state.tvGuard?.takeIf { it.packageName == state.setup?.packageName }
    val guardLabel = when {
        guard == null -> "待核对"
        !guard.supported -> "不支持"
        guard.paused -> "已暂停"
        guard.active -> "已启用"
        else -> "未启用"
    }
    val context = state.adContext
    val observations = context?.let { target -> state.adObservations?.takeIf { it.matches(target) } }
    val adLabel = when {
        context == null -> "待核对"
        observations == null -> "待确认"
        observations.bothClear(context) -> "均未出现"
        AdKind.entries.any { observations.item(it).let { item -> item.current(context) && item.result == AdResult.SEEN } } -> "出现过"
        AdKind.entries.any { observations.item(it).let { item -> item.at > 0 && !item.current(context) } } -> "上次观察"
        else -> "待确认"
    }
    val outcomes = state.appOutcomes
    val count = outcomes?.let { it.removedItems.size + it.disabledItems.size } ?: 0
    val outcomeLabel = when {
        count > 0 -> "$count 项"
        outcomes == null || outcomes.incomplete || outcomes.pendingCount > 0 -> "待核对"
        else -> "0 项"
    }
    QtGroup {
        state.availableQuietTvUpdate?.let { update ->
            QtRow("升级 QuietTV", value = "${update.versionName} 可用", icon = Glyph.Download, enabled = enabled,
                leading = { QtIconBox(Glyph.Download, QtTint.Blue) }, onClick = upgrade)
        }
        QtRow("桌面配置与守护", value = guardLabel, icon = Glyph.Shield, enabled = enabled,
            leading = { QtIconBox(Glyph.Shield, QtTint.Green) }, onClick = configure)
        QtRow("广告观察", value = adLabel, icon = Glyph.ActivityLog, enabled = enabled,
            leading = { QtIconBox(Glyph.ActivityLog, QtTint.Orange) }, onClick = observeAds)
        QtRow("已处理应用回溯", value = outcomeLabel, icon = Glyph.Restore, enabled = enabled, last = true,
            leading = { QtIconBox(Glyph.Restore, QtTint.Purple) }, onClick = openOutcomes)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ControlGrid(state: AssistantState, control: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    val powerActive = state.currentPower == ScreenPower.Awake
    val controls = listOf(
        Triple("电源", Glyph.Power, "power"),
        Triple("遥控器", Glyph.Mobile, "remote-control"),
        Triple("截屏", Glyph.Camera, "screenshot"),
        Triple("输入文字", Glyph.Keyboard, "input"),
        Triple("实时画面", Glyph.Cast, "mirror"),
        Triple("录屏", Glyph.VideoCamera, "recordings"),
    )
    for (rowItems in controls.chunked(3)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            rowItems.forEach { (label, icon, destination) ->
                val tint = if (destination == "power") (if (powerActive) c.good else c.muted) else c.accent
                Column(
                    Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(14.dp)).background(c.surface)
                        .combinedClickable(
                            role = Role.Button,
                            enabled = !state.busy,
                            onClick = { control(if (destination == "power") "power-menu" else destination) },
                            onLongClickLabel = if (destination == "power") "电源选项" else null,
                            onLongClick = if (destination == "power") ({ control("power-menu") }) else null,
                        )
                        .padding(horizontal = QtSpacing.Text),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(QtSpacing.Text, Alignment.CenterVertically),
                ) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        QtIcon(icon, color = tint, size = 20.dp)
                    }
                    Text(
                        label,
                        color = c.ink,
                        fontSize = QtType.Footnote.fontSize,
                        lineHeight = QtType.Footnote.lineHeight,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        QtGap(QtSpacing.Text)
    }
}

@Composable internal fun TvInstallPreviewCard(
    state: AssistantState,
    title: String,
    installing: Boolean,
    installed: Boolean,
    complete: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalPrototypeColors.current
    val dark = c.background == Color.Black
    val connected = state.device != null
    val setup = state.setup
    val receipt = state.installation?.takeIf { r -> state.device?.let(r::belongsTo) == true }
    val capture = state.capture?.takeIf { complete && it.deviceKey == state.device?.key }
    val bitmap = remember(capture?.path) { capture?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }

    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val pictureWidth = maxWidth
        val pictureHeight = pictureWidth * (992f / 1586f)
        Box(Modifier.requiredSize(pictureWidth, pictureHeight)) {
            Image(
                painterResource(if (dark || complete) R.drawable.tv_coast_dark else R.drawable.tv_coast_light),
                null,
                Modifier.fillMaxSize(),
            )
            if (bitmap != null) {
                Image(
                    bitmap,
                    "电视画面",
                    Modifier.offset(x = pictureWidth * .0625f, y = pictureHeight * .111f)
                        .width(pictureWidth * .875f).height(pictureHeight * .746f),
                )
            } else {
                Box(
                    Modifier.offset(x = pictureWidth * .061f, y = pictureHeight * .110f)
                        .width(pictureWidth * .878f).height(pictureHeight * .754f)
                        .background(TvPreviewColors.ScreenMask)
                        .padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
                    ) {
                        QtIcon(
                            if (!connected) connectionGlyph(state.connectionStatus) else if (installing) Glyph.Refresh else if (installed) Glyph.Success else Glyph.Tv,
                            color = if (!connected) connectionColor(state.connectionStatus, darkSurface = true) else TvPreviewColors.ScreenAccent,
                            size = 22.dp,
                        )
                        Text(
                            if (!connected) state.connectionStatus.label else title,
                            color = if (!connected) connectionColor(state.connectionStatus, darkSurface = true) else Color.White,
                            fontSize = QtType.Subhead.fontSize,
                            lineHeight = QtType.Subhead.lineHeight,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        val subtitle = when {
                            !connected -> state.connectionStatus.hint
                            installing -> state.phase.substringBefore("  ")
                            receipt != null && receipt.enabled !in 0..1 -> "当前用户已停用 QuietTV"
                            setup?.configured == true && setup.routeMatched -> "验证通过 ${setup.passedChecks}/4 项"
                            receipt != null -> if (receipt.canOpen) "安装已核对  可直接打开" else "安装已核对"
                            installed -> "下一步配置桌面与权限"
                            else -> state.device?.let { "${it.model}  Android ${it.release}" }.orEmpty()
                        }
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                color = TvPreviewColors.ScreenMuted,
                                fontSize = QtType.Caption.fontSize,
                                lineHeight = QtType.Caption.lineHeight,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        state.progress?.takeIf { installing && it.total > 0 }?.let { progress ->
                            Row(
                                Modifier.fillMaxWidth(0.75f).padding(top = QtSpacing.Inline),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                            ) {
                                ByteProgress(progress.fraction, Modifier.weight(1f).height(4.dp))
                                Text(
                                    "${(progress.fraction * 100).toInt()}%",
                                    fontSize = QtType.Caption.fontSize,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                        }
                        if (connected) {
                            val activeStep = when {
                                installing && !installed -> 0
                                !installed -> 0
                                setup?.configured != true || !setup.routeMatched -> 1
                                else -> 2
                            }
                            Row(
                                Modifier.padding(top = QtSpacing.Inline),
                                horizontalArrangement = Arrangement.spacedBy(QtSpacing.Content),
                            ) {
                                listOf("安装", "配置", "验证").forEachIndexed { index, step ->
                                    val done = (index == 0 && installed) || (index == 1 && setup?.configured == true && setup.routeMatched) || (index == 2 && complete)
                                    Text(
                                        step,
                                        fontSize = QtType.Caption.fontSize,
                                        fontWeight = if (index == activeStep) FontWeight.SemiBold else FontWeight.Normal,
                                        color = when {
                                            done -> TvPreviewColors.ScreenAccent
                                            index == activeStep -> Color.White
                                            else -> TvPreviewColors.ScreenMuted.copy(alpha = 0.6f)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ByteProgress(fraction: Float, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(TvPreviewColors.Track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(TvPreviewColors.ScreenAccent))
    }
}

internal val installTasks = setOf("INSTALL_APK", "DOWNLOAD_QUIETTV", "PREPARE_INSTALL", "PREPARE_HOME", "READ_SETUP", "CONFIGURE_HOME")
