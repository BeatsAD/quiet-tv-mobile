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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import home.quiet.mobile.R
import home.quiet.mobile.results.AdKind
import home.quiet.mobile.results.AppOutcomeFilter
import home.quiet.mobile.task.*

@OptIn(ExperimentalFoundationApi::class)
@Composable fun InstallHome(
    state: AssistantState,
    menu: () -> Unit,
    action: () -> Unit,
    guide: () -> Unit,
    stop: () -> Unit,
    control: (String) -> Unit,
    refreshOutcomes: () -> Unit,
    openOutcomes: (AppOutcomeFilter) -> Unit,
    performance: () -> Unit,
    observeAd: (AdKind) -> Unit,
    upgradeQuietTv: () -> Unit,
    openPersonal: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    val setup = state.setup
    val receipt = state.installation?.takeIf { r -> state.device?.let(r::belongsTo) == true }
    val connected = state.device != null
    val installing = state.busy && state.activeTask in installTasks
    val installed = connected && state.installRead && setup != null
    val complete = connected && !installing && state.installRead && setup?.deviceKey == state.device?.key &&
        setup?.complete == true && !state.hasPendingDesktopWrite()
    val pending = state.hasPendingDesktopWrite() || !connected && state.connectionStatus in setOf(ConnectionStatus.Interrupted, ConnectionStatus.Pending)
    val title = when {
        installing -> state.phase.substringBefore("  ")
        pending -> if (connected) "先核对操作结果" else "连接中断，先核对结果"
        !connected -> "开始使用 QuietTV"
        complete -> "设置已完成"
        !state.installRead -> "核对安装状态"
        receipt != null -> "QuietTV 已安装"
        setup == null -> "安装 QuietTV"
        !setup.configured -> "继续配置 QuietTV"
        setup.desiredHome == null || setup.observedHome != setup.desiredHome -> "设为默认桌面"
        else -> "验证使用效果"
    }
    val button = when {
        installing -> "查看安装进度"
        state.connectionStatus.inProgress -> state.connectionStatus.label
        connected && pending -> "核对安装与桌面结果"
        !connected -> if (pending) "重新连接并核对" else if (state.connectionStatus == ConnectionStatus.Failed) "重新连接" else "连接电视"
        !state.installRead -> "核对安装状态"
        complete -> "查看验证结果"
        receipt != null -> "查看安装结果"
        setup == null -> "安装 QuietTV"
        !setup.configured -> "继续配置"
        setup.desiredHome == null || setup.observedHome != setup.desiredHome -> "设为默认桌面"
        else -> "验证使用效果"
    }
    val detail = when {
        installing -> "请保持手机与电视连接"
        pending -> "先读取实际结果，核对前不会重复安装或变更桌面"
        !connected -> "手机与电视接入同一局域网，并在电视上开启 ADB 调试。"
        complete -> "QuietTV 已设为默认桌面"
        !state.installRead -> "读取当前用户的安装与默认桌面后继续。"
        receipt != null -> if (receipt.enabled !in 0..1) "当前用户已停用 QuietTV，安装记录保留。" else "安装身份已核对，可直接打开 QuietTV。"
        setup == null -> "已识别电视，按适配方案安装与配置 QuietTV。"
        !setup.configured -> "QuietTV 已安装，继续完成桌面与权限配置。"
        setup.desiredHome == null || setup.observedHome != setup.desiredHome -> "QuietTV 已安装，设为默认桌面后继续验证。"
        else -> "配置已保存，请分别确认 HOME、启动与待机表现。"
    }

    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !state.busy && !state.deviceListBusy,
            role = Role.Button, onClick = menu),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (state.selectedDevice == null && !connected) "你的电视" else state.targetName,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = c.ink,
            fontSize = QtType.LargeTitle.fontSize,
            lineHeight = QtType.LargeTitle.lineHeight,
            fontWeight = FontWeight.Bold,
        )
        QtIcon(Glyph.Down, color = c.muted, size = 20.dp)
    }
    val statusDetails = listOfNotNull(
        state.currentPower?.label,
        if (connected && state.installRead) if (installed) "QuietTV 已安装" else "QuietTV 未安装" else null,
    ).joinToString("  ").ifBlank { null }
    ConnectionSummary(state.connectionStatus, state.connectionMethod, details = statusDetails)
    QtGap(QtSpacing.Content)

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
        Text(
            title,
            color = c.ink,
            fontSize = QtType.Title2.fontSize,
            lineHeight = QtType.Title2.lineHeight,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            detail,
            color = c.muted,
            fontSize = QtType.Footnote.fontSize,
            lineHeight = QtType.Footnote.lineHeight,
            modifier = Modifier.padding(top = QtSpacing.Inline),
        )
        QtGap()
        QtButton(button, enabled = state.ready && (!state.busy || installing || state.connectionStatus.inProgress), onClick = action)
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
        QtSection("电视控制")
        QtGap(QtSpacing.Text)
        ControlGrid(state, control)
    } else {
        ControlGrid(state, control)
        state.availableQuietTvUpdate?.let { update ->
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("升级 QuietTV", value = update.versionName, icon = Glyph.Update, last = true,
                    enabled = !state.busy, onClick = upgradeQuietTv)
            }
        }
        QtGap(QtSpacing.Related)
        QtGroup {
            QtRow("QuietTV 桌面配置", value = "已完成", icon = Glyph.Success, onClick = action)
            QtRow("个性化设置桌面", icon = Glyph.Tv, last = true, onClick = openPersonal)
        }
    }

    state.appOutcomes?.takeIf { complete }?.let { summary ->
        QtGap(QtSpacing.Section)
        HomeAppOutcomes(summary, connected, state.busy || state.deviceListBusy, refreshOutcomes, openOutcomes)
        HomePerformance(state, performance)
        HomeAdObservations(state.adContext, state.adObservations, state.busy || state.deviceListBusy, observeAd)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ControlGrid(state: AssistantState, control: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    val controls = listOf(
        Triple("电源", Glyph.Power, "power"),
        Triple("遥控器", Glyph.Mobile, "remote-control"),
        Triple("截图", Glyph.Camera, "screenshot"),
        Triple("输入文字", Glyph.ChatBubble, "input"),
        Triple("实时画面", Glyph.Tv, "mirror"),
        Triple("录屏", Glyph.Video, "recordings"),
    )
    for (pair in controls.chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            pair.forEach { (label, icon, destination) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surface)
                        .combinedClickable(
                            role = Role.Button,
                            enabled = !state.busy,
                            onClick = { control(destination) },
                            onLongClickLabel = if (destination == "power") "电源选项" else null,
                            onLongClick = if (destination == "power") ({ control("power-menu") }) else null,
                        )
                        .padding(QtSpacing.Content),
                    verticalArrangement = Arrangement.spacedBy(QtSpacing.Related),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        QtIcon(icon, size = 24.dp)
                        if (destination == "power") {
                            Spacer(Modifier.weight(1f))
                            Text(
                                "选项",
                                color = c.accent,
                                fontSize = QtType.Caption.fontSize,
                                lineHeight = QtType.Caption.lineHeight,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !state.busy, role = Role.Button) { control("power-menu") }
                                    .semantics { contentDescription = "电源选项" }
                                    .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
                            )
                        }
                    }
                    Text(label, color = c.ink, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        QtGap(QtSpacing.Related)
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
                "电视实时画面",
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
                    Modifier.offset(x = pictureWidth * .063f, y = pictureHeight * .114f)
                        .width(pictureWidth * .874f).height(pictureHeight * .741f)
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
                            setup?.configured == true -> "验证通过 ${setup.passedChecks}/4 项"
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
                                setup?.configured != true || setup.desiredHome == null || setup.observedHome != setup.desiredHome -> 1
                                else -> 2
                            }
                            Row(
                                Modifier.padding(top = QtSpacing.Inline),
                                horizontalArrangement = Arrangement.spacedBy(QtSpacing.Content),
                            ) {
                                listOf("安装", "配置", "验证").forEachIndexed { index, step ->
                                    val done = (index == 0 && installed) || (index == 1 && setup?.configured == true && setup.observedHome == setup.desiredHome && setup.desiredHome != null) || (index == 2 && complete)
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
