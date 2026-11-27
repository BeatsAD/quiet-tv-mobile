package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

private val quickRanges = setOf("brightness", "volume", "homeBlur", "dockScale", "dockMagnification")
private const val builtinWallpaper = "yosemite-valley"
internal val personalCategories = listOf(
    "home" to "首屏",
    "wallpaper" to "壁纸",
    "dock" to "菜单栏",
    "second" to "第二屏",
    "saver" to "屏保",
    "quick" to "快捷控制",
    "feedback" to "操作反馈",
)

private data class PickerRequest(
    val title: String,
    val options: List<Pair<Any, String>>,
    val selectedValue: String,
    val onSelect: (Any) -> Unit,
)

@Composable
internal fun BridgeImage(
    path: String,
    model: AssistantViewModel,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    revision: String = "",
    fallback: @Composable BoxScope.() -> Unit = { QtIcon(Glyph.Image, color = Color.White) },
) {
    val token = model.state.collectAsState().value.tvBridge.session?.token.orEmpty()
    val bitmap by produceState<android.graphics.Bitmap?>(null, path, token, revision) {
        value = null
        if (path.isNotBlank() && token.isNotBlank()) {
            val bytes = model.bridgeFetchImage(path, revision)
            if (bytes != null) value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }
    }
    Box(modifier.background(TvPreviewColors.Surface), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale)
        else fallback()
    }
}

@Composable
internal fun Personal211Hub(
    route: String,
    state: AssistantState,
    model: AssistantViewModel,
    go: (String) -> Unit,
    back: () -> Unit,
    manage: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    val context = LocalContext.current
    val bridge = state.tvBridge
    val frame = bridge.frame
    var activeCategory by rememberSaveable { mutableStateOf("home") }
    val category = if (route.startsWith("personal-section-")) route.removePrefix("personal-section-") else activeCategory
    var uploadKind by rememberSaveable { mutableStateOf("wallpaper") }
    var uploadTarget by rememberSaveable { mutableStateOf("") }
    var subSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf<PickerRequest?>(null) }
    var renameTargetId by rememberSaveable { mutableStateOf("") }
    var renameOriginal by rememberSaveable { mutableStateOf("") }
    var renameDraft by rememberSaveable { mutableStateOf("") }

    var quickActionId by rememberSaveable { mutableStateOf("") }
    var quickPickerMode by rememberSaveable { mutableStateOf("add") }
    var quickPickerAnchor by rememberSaveable { mutableStateOf("") }
    var quickPickerRange by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    LaunchedEffect(state.device?.key, bridge.connected, route) {
        if (bridge.connected && route.startsWith("personal")) {
            while (true) {
                delay(4000)
                if (!model.state.value.tvBridge.syncing) model.refreshTvBridge(full = false, silent = true)
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "upload.bin"
            model.bridgeUpload(uri, uploadKind, name, uploadTarget, apply = true)
        }
    }

    val showPinnedPreview = state.device != null && (
        route == "personal" ||
            route.startsWith("personal-section-") ||
            route in setOf("personal-greeting", "personal-moviewall")
        )

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content).padding(top = QtSpacing.Text)) {
            if (route == "personal") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                ) {
                    CurrentTelevision(state, Modifier.weight(1f), showStatus = !bridge.connected, manage = manage)
                    if (bridge.connected && frame != null) {
                        Row(
                            Modifier.clip(RoundedCornerShape(99.dp)).background(c.soft)
                                .clickable(enabled = !bridge.syncing, role = Role.Button) { model.refreshTvBridge(full = true) }
                                .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Inline),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
                        ) {
                            QtIcon(Glyph.Refresh, color = c.accent, size = 14.dp)
                            Text(if (bridge.syncing) "刷新中" else "刷新", color = c.accent, fontSize = QtType.Caption.fontSize)
                        }
                    }
                }
            }
            val device = state.device
            if (showPinnedPreview) {
                QtGap(QtSpacing.Text)
                LiveTvPreviewCard(device, model)
                if (route == "personal" && bridge.connected && frame != null) {
                    QtGap(QtSpacing.Text)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = QtSpacing.Text),
                        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                    ) {
                        personalCategories.forEach { (id, label) ->
                            val active = activeCategory == id
                            Box(
                                Modifier.clip(RoundedCornerShape(99.dp))
                                    .background(if (active) c.accent else c.surface)
                                    .clickable(role = Role.Button) { activeCategory = id }
                                    .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    color = if (active) Color.White else c.ink,
                                    fontSize = QtType.Footnote.fontSize,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                } else {
                    QtGap(QtSpacing.Text)
                }
            }
        }
        if (showPinnedPreview) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.line))
        }

        CompositionLocalProvider(LocalSettingsRoot provides false) {
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .verticalScroll(LocalPageScroll.current ?: rememberScrollState())
                    .padding(horizontal = QtSpacing.Content)
                    .padding(top = QtSpacing.Related, bottom = QtSpacing.Block),
            ) {
                if (state.device == null) {
                    QtGap(QtSpacing.Section)
                    QtEmpty("连接电视后同步桌面预览与设置", illustration = EmptyIllustration.Settings)
                    QtGap(QtSpacing.Section)
                    QtButton("连接电视", enabled = state.ready && !state.busy) { go("connect") }
                    return@Column
                }

                if (!bridge.connected || frame == null) {
                    QtNotice(bridge.message, warning = bridge.status in setOf("UNSUPPORTED", "ERROR"))
                    QtGap()
                    QtButton(if (bridge.status == "CONNECTING") "正在通过 ADB 读取…" else "重新通过 ADB 读取设置", enabled = bridge.status != "CONNECTING" && !state.busy) {
                        model.connectTvBridge(silent = false)
                    }
                    if (bridge.status == "UNSUPPORTED") {
                        QtGap(QtSpacing.Related)
                        QtButton("前往电视页升级 QuietTV", secondary = true) { go("home") }
                    }
                    return@Column
                }

                fun openFieldPicker(title: String, key: String, domain: String, fullRefresh: Boolean = false) {
                    val opts = frame.fieldOptions(key)
                    if (opts.isEmpty() || frame.fieldDisabledReason(key) != null) return
                    val cur = frame.value(domain, key)?.toString().orEmpty()
                    picker = PickerRequest(title, opts, cur) { chosen ->
                        val current = model.state.value.tvBridge
                        val latest = current.frame
                        if (current.session == bridge.session && latest != null &&
                            latest.fieldDisabledReason(key) == null && latest.fieldOptions(key).any { it.first == chosen } &&
                            (key != "clockStyle" || latest.str("appearance", "layout") == "gallery")) {
                            model.bridgeApply(domain, key, chosen, fullRefresh = fullRefresh)
                        }
                    }
                }

                @Composable
                fun renderCategory(target: String) {
                    when (target) {
                        "home" -> HomeCategorySection(
                            frame = frame,
                            model = model,
                            go = go,
                            onOpenSheet = { subSheet = it },
                            onOpenPicker = ::openFieldPicker,
                        )
                        "wallpaper" -> WallpaperCategorySection(
                            frame = frame,
                            model = model,
                            go = go,
                            onPickWallpaper = { mime, targetKind ->
                                uploadKind = "wallpaper"; uploadTarget = targetKind
                                filePicker.launch(arrayOf(mime))
                            },
                            onRenameMedia = { id, name ->
                                renameTargetId = id; renameOriginal = name; renameDraft = name; subSheet = "rename-media"
                            },
                            onOpenSheet = { subSheet = it },
                            onOpenPicker = ::openFieldPicker,
                            onOpenCustomPicker = { req -> picker = req },
                        )
                        "dock" -> DockCategorySection(
                            frame = frame,
                            model = model,
                            go = go,
                            onOpenSheet = { subSheet = it },
                            onOpenPicker = ::openFieldPicker,
                        )
                        "second" -> SecondScreenCategorySection(frame, model)
                        "saver" -> ScreensaverCategorySection(
                            frame = frame,
                            model = model,
                            onPickMedia = { mime ->
                                uploadKind = "wallpaper"; uploadTarget = "screensaver"
                                filePicker.launch(arrayOf(mime))
                            },
                            onOpenPicker = ::openFieldPicker,
                        )
                        "quick" -> QuickControlCategorySection(
                            frame = frame,
                            model = model,
                            onOpenPicker = { isRange, anchor, mode ->
                                quickPickerRange = isRange
                                quickPickerAnchor = anchor
                                quickPickerMode = mode
                                subSheet = "quick-picker"
                            },
                            onOpenActions = { id ->
                                quickActionId = id
                                subSheet = "quick-actions"
                            },
                            onOpenReset = { subSheet = "quick-reset" },
                        )
                        "feedback", "more", "icons" -> FeedbackCategorySection(frame, model, ::openFieldPicker)
                    }
                }

                when (route) {
                    "personal" -> renderCategory(activeCategory)
                    in personalCategories.map { "personal-section-${it.first}" } -> renderCategory(category)
                    "personal-greeting" -> Greeting211Subpage(frame, model, back) {
                        uploadKind = "avatar"; uploadTarget = ""; filePicker.launch(arrayOf("image/*"))
                    }
                    "personal-moviewall" -> MovieWall211Subpage(frame, model) { req -> picker = req }
                    else -> {
                        QtNotice("已切换到统一桌面设置。")
                        QtButton("返回桌面") { go("personal") }
                    }
                }

                state.error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
            }
        }
    }

    picker?.let { req ->
        QtSheet(req.title, "", { picker = null }) {
            QtGroup {
                req.options.forEachIndexed { idx, (value, label) ->
                    val selected = value.toString() == req.selectedValue
                    QtRow(
                        title = label,
                        value = if (selected) "已选" else null,
                        last = idx == req.options.lastIndex,
                        enabled = !bridge.syncing,
                        onClick = {
                            req.onSelect(value)
                            picker = null
                        },
                    )
                }
            }
        }
    }

    if (frame != null) when (subSheet) {
        "home-buttons" -> HomeButtonsSheet(frame, model) { subSheet = null }
        "dock-apps" -> DockAppsSheet(frame, model) { subSheet = null }
        "quick-picker" -> QuickPickerSheet(frame, model, quickPickerRange, quickPickerAnchor, quickPickerMode) { subSheet = null }
        "quick-actions" -> QuickActionsSheet(
            frame = frame,
            model = model,
            id = quickActionId,
            onOpenPicker = { isRange, anchor, mode ->
                quickPickerRange = isRange
                quickPickerAnchor = anchor
                quickPickerMode = mode
                subSheet = "quick-picker"
            },
            close = { subSheet = null },
        )
        "quick-reset" -> QuickResetSheet(model) { subSheet = null }
        "daily-details" -> DailyWallpaperSheet(frame, model) { subSheet = null }
        "rename-media" -> QtSheet("重命名素材", "", { subSheet = null }) {
            QtField("素材名称", renameDraft, { renameDraft = it.take(60) }, "输入新名称", framed = true)
            QtGap()
            QtButton("保存名称", enabled = renameDraft.isNotBlank() && !bridge.syncing) {
                model.bridgeApply("catalog", "renameMedia", JSONObject().put("id", renameTargetId).put("originalName", renameOriginal).put("name", renameDraft.trim()), fullRefresh = true)
                subSheet = null
            }
        }
    }
}

@Composable
private fun LiveTvPreviewCard(device: DeviceSnapshot, model: AssistantViewModel) {
    val c = LocalPrototypeColors.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var image by remember(device) { mutableStateOf<ImageBitmap?>(null) }
    var unavailable by remember(device) { mutableStateOf(false) }
    LaunchedEffect(device, lifecycle, model) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val state = model.state.value
                if (!state.busy && !state.deviceListBusy && !state.tvBridge.syncing) {
                    val captured = model.captureDesktopPreview(device)
                    if (captured != null) {
                        image = captured.asImageBitmap()
                        unavailable = false
                    } else {
                        unavailable = true
                    }
                }
                delay(if (unavailable) 2500L else 1000L)
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9)
            .clip(RoundedCornerShape(14.dp))
            .border(0.5.dp, c.line, RoundedCornerShape(14.dp))
            .background(TvPreviewColors.Night),
        contentAlignment = Alignment.Center,
    ) {
        val frame = image
        if (frame != null) {
            Image(frame, "电视当前画面", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (frame == null || unavailable) {
            Text(
                if (frame == null) {
                    if (unavailable) "暂时无法读取电视画面，正在重试…" else "正在读取电视画面…"
                } else "画面更新中断，正在重试…",
                color = Color.White,
                fontSize = QtType.Caption.fontSize,
                modifier = Modifier.align(if (frame == null) Alignment.Center else Alignment.BottomCenter)
                    .padding(QtSpacing.Text)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
            )
        }
    }
}

private fun quickGlyphFor(id: String): Glyph = when (id) {
    "desktopSettings", "systemSettings" -> Glyph.Settings
    "network" -> Glyph.Wifi
    "bluetooth" -> Glyph.Bluetooth
    "keySounds" -> Glyph.Bell
    "source" -> Glyph.Plug
    "screensaver" -> Glyph.Moon
    "wallpaper" -> Glyph.Image
    "mute", "saverSound", "volume" -> Glyph.Volume
    "transfer" -> Glyph.Files
    "memoShortcut" -> Glyph.Record
    "child" -> Glyph.Child
    "apps" -> Glyph.Apps
    "original" -> Glyph.Home
    "boot" -> Glyph.Play
    "brightness", "weather" -> Glyph.Sun
    "dockScale" -> Glyph.Apps
    "dockMagnification" -> Glyph.Plus
    else -> Glyph.Tools
}

private fun quickSoundState(frame: TvBridgeFrame, id: String): Boolean? = when (id) {
    "keySounds" -> frame.bool("feedback", "keySounds")
    "mute" -> frame.bool("wallpaper", "wallSound")
    "saverSound" -> frame.bool("screensaver", "saverSound")
    else -> null
}

private data class QuickRangeMeta(val title: String, val domain: String, val field: String, val value: Int, val min: Int, val max: Int, val step: Int, val unit: String, val available: Boolean = true)

private fun quickRangeMeta(frame: TvBridgeFrame, id: String): QuickRangeMeta = when (id) {
    "brightness" -> QuickRangeMeta("背景明暗", "appearance", "homeBrightness", frame.int("appearance", "homeBrightness", 100), 20, 100, 5, "%")
    "volume" -> {
        val audio = frame.domain("audio")
        val max = audio.optInt("maximum", 15).coerceAtLeast(1)
        val vol = audio.optInt("volume", 0)
        QuickRangeMeta("音量", "audio", "volume", vol, 0, max, 1, "", audio.optBoolean("available", false))
    }
    "homeBlur" -> QuickRangeMeta("首页背景模糊度", "appearance", "homeBlur", frame.int("appearance", "homeBlur", 0), 0, 100, 5, "%")
    "dockScale" -> QuickRangeMeta("Dock 栏大小", "dock", "dockScale", frame.int("dock", "dockScale", 100), 70, 130, 5, "%")
    "dockMagnification" -> QuickRangeMeta("Dock 聚焦放大幅度", "dock", "dockMagnification", frame.int("dock", "dockMagnification", 120), 100, 160, 5, "%", frame.bool("dock", "dockMagnify"))
    else -> QuickRangeMeta(id, "appearance", id, 0, 0, 100, 5, "%")
}

@Composable
private fun HomeCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    go: (String) -> Unit,
    onOpenSheet: (String) -> Unit,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val showGreeting = frame.bool("greeting", "showGreeting", true)
    val showTime = frame.bool("appearance", "showTime", true)
    val showDate = frame.bool("appearance", "showDate", true)

    QtSection("布局"); QtGap(QtSpacing.Text)
    QtGroup {
        if (frame.fieldOptions("layout").isNotEmpty()) {
            FieldPickerRow(frame, "layout", "appearance", "布局方式", !syncing) {
                onOpenPicker("布局方式", "layout", "appearance", false)
            }
        }
        if (frame.fieldMeta("topShelf") != null) {
            BridgeToggle("TopShelf 推荐栏", frame.bool("appearance", "topShelf"), !syncing) { model.bridgeApply("appearance", "topShelf", it) }
        }
        if (frame.fieldMeta("globalGlass") != null) {
            BridgeToggle("全局毛玻璃", frame.bool("dock", "globalGlass"), !syncing) { model.bridgeApply("dock", "globalGlass", it) }
        }
        BridgeToggle("“看电视”入口", frame.bool("appearance", "showWatchTv"), !syncing, last = true) { model.bridgeApply("appearance", "showWatchTv", it) }
    }

    QtGap(QtSpacing.Section); QtSection("显示元素"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("问候语", showGreeting, !syncing) { model.bridgeApply("greeting", "showGreeting", it) }
        if (showGreeting) {
            QtRow("问候语与头像", value = frame.str("greeting", "greeting").ifBlank { "自动问候" }, onClick = { go("personal-greeting") })
        }
        BridgeToggle("时间", showTime, !syncing) { model.bridgeApply("appearance", "showTime", it) }
        if (showTime) {
            if (frame.str("appearance", "layout") == "gallery" && frame.fieldOptions("clockStyle").isNotEmpty()) {
                FieldPickerRow(frame, "clockStyle", "appearance", "时钟样式", !syncing) {
                    onOpenPicker("时钟样式", "clockStyle", "appearance", false)
                }
            }
            BridgeToggle("秒", frame.bool("appearance", "showSeconds"), !syncing) { model.bridgeApply("appearance", "showSeconds", it) }
        }
        BridgeToggle("日期", showDate, !syncing) { model.bridgeApply("appearance", "showDate", it) }
        if (showDate) {
            BridgeToggle("农历", frame.bool("appearance", "showLunarDate"), !syncing) { model.bridgeApply("appearance", "showLunarDate", it) }
        }
        BridgeToggle("天气", frame.bool("weather", "weatherEnabled", true), !syncing) { model.bridgeApply("weather", "weatherEnabled", it) }
        BridgeToggle("每日一句", frame.bool("appearance", "showHomeQuote"), !syncing) { model.bridgeApply("appearance", "showHomeQuote", it) }
        BridgeToggle("电影信息", frame.bool("appearance", "showMovieInfo"), !syncing, last = true) { model.bridgeApply("appearance", "showMovieInfo", it) }
    }

    QtGap(QtSpacing.Section); QtSection("快捷入口"); QtGap(QtSpacing.Text)
    val buttons = frame.list("buttons", "homeButtons")
    val hasQuickEntry = frame.fieldOptions("quickControlVisibility").isNotEmpty()
    QtGroup {
        QtRow("首页按钮", value = if (buttons.isEmpty()) "未添加" else "${buttons.size} 个", last = !hasQuickEntry, onClick = { onOpenSheet("home-buttons") })
        if (hasQuickEntry) {
            FieldPickerRow(frame, "quickControlVisibility", "buttons", "快捷控制入口", !syncing, last = true) {
                onOpenPicker("快捷控制入口", "quickControlVisibility", "buttons", false)
            }
        }
    }
}

@Composable
private fun WallpaperCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    go: (String) -> Unit,
    onPickWallpaper: (String, String) -> Unit,
    onRenameMedia: (String, String) -> Unit,
    onOpenSheet: (String) -> Unit,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
    onOpenCustomPicker: (PickerRequest) -> Unit,
) {
    val c = LocalPrototypeColors.current
    val state = model.state.collectAsState().value
    val syncing = state.tvBridge.syncing
    val confirmation = LocalConfirmation.current
    val wallMode = frame.str("wallpaper", "wallMode", "fixed")
    val currentWall = frame.str("wallpaper", "wallpaper")
    val modeOpts = frame.fieldOptions("wallMode").ifEmpty {
        listOf("fixed" to "固定", "rotation" to "轮换", "daily" to "每日", "weather" to "天气")
    }
    val modeLabels = modeOpts.map { (v, label) ->
        v to when (v.toString()) {
            "fixed" -> "固定"
            "rotation" -> "轮换"
            "daily" -> "每日"
            "weather" -> "天气"
            else -> label
        }
    }
    val selectedModeLabel = modeLabels.firstOrNull { it.first.toString() == wallMode }?.second ?: modeLabels.first().second

    QtSegments(modeLabels.map { it.second }, selectedModeLabel) { chosen ->
        if (!syncing) {
            modeLabels.firstOrNull { it.second == chosen }?.let { (target, _) ->
                model.bridgeApply("wallpaper", "wallMode", target, fullRefresh = true)
            }
        }
    }

    when (wallMode) {
        "rotation" -> {
            val field = if (frame.fieldMeta("rotationSeconds") != null) "rotationSeconds" else "rotation"
            val interval = frame.int("wallpaper", field, if (field == "rotationSeconds") 300 else 5)
            val presets = frame.fieldOptions(field).filter { it.first is Int }
            val reason = frame.fieldDisabledReason(field)
            val unit = if (field == "rotationSeconds") "秒" else "分钟"
            val curLabel = presets.firstOrNull { it.first == interval }?.second ?: "$interval $unit"
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("轮换间隔", detail = reason, value = curLabel, last = true,
                    enabled = !syncing && reason == null && presets.isNotEmpty(), onClick = {
                    onOpenCustomPicker(PickerRequest("轮换间隔", presets, interval.toString()) { chosen ->
                        if (model.state.value.tvBridge.session == state.tvBridge.session) {
                            frame.wallpaperIntervalValue(field, chosen as Int)?.let { model.bridgeApply("wallpaper", field, it) }
                        }
                    })
                })
            }
        }
        "daily" -> {
            QtGap(QtSpacing.Related)
            QtGroup {
                if (frame.fieldOptions("dailySource").isNotEmpty()) {
                    FieldPickerRow(frame, "dailySource", "wallpaper", "图片来源", !syncing) {
                        onOpenPicker("图片来源", "dailySource", "wallpaper", true)
                    }
                }
                QtRow(
                    "今日壁纸",
                    value = frame.domain("wallpaper").optJSONObject("dailyWallpaper")?.optString("title").orEmpty().ifBlank { "查看" },
                    onClick = { onOpenSheet("daily-details") },
                )
                QtRow("立即刷新", last = true, enabled = !syncing, onClick = { model.bridgeApply("wallpaper", "dailyRefresh", true, fullRefresh = true) })
            }
        }
        "weather" -> {
            QtGap(QtSpacing.Related)
            QtGroup {
                BridgeToggle("昼夜光影变化", frame.bool("wallpaper", "dayNight", true), !syncing) { model.bridgeApply("wallpaper", "dayNight", it) }
                QtRow("动态天气资源", last = true, onClick = { go("general-components") })
            }
        }
    }

    QtGap(QtSpacing.Section); QtSection("影视墙"); QtGap(QtSpacing.Text)
    val mw = frame.domain("movieWall").optJSONObject("movieWall") ?: JSONObject()
    val mwCount = mw.optInt("posterCount", mw.optInt("count", 0))
    val mwStatus = if (mwCount > 0) "已同步 $mwCount 张" else mw.optString("status", "").ifBlank { "未连接" }
    QtGroup {
        QtRow("影视墙", value = mwStatus, last = true, onClick = { go("personal-moviewall") })
    }

    QtGap(QtSpacing.Section); QtSection("壁纸库"); QtGap(QtSpacing.Text)
    val wallpapers = frame.wallpapers()
    if (wallpapers.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            wallpapers.forEach { w ->
                val id = w.optString("id")
                val name = w.optString("name", id)
                val selected = id == currentWall
                val canRename = w.optBoolean("canRename", false)
                val canDelete = w.optBoolean("canDelete", false)
                val builtIn = id == builtinWallpaper
                Column(
                    Modifier.width(148.dp).clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .border(2.dp, if (selected) c.accent else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable(enabled = !syncing) { model.bridgeApply("wallpaper", "wallpaper", id, fullRefresh = true) }
                        .padding(QtSpacing.Text),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).clip(RoundedCornerShape(8.dp))) {
                        BridgeImage("/wallpaper/${URLEncoder.encode(id, "UTF-8")}", model, Modifier.fillMaxSize(),
                            revision = if (id == "daily") frame.dailyImageRevision() else "")
                        if (selected) QtIcon(Glyph.Success, Modifier.align(Alignment.BottomEnd).padding(QtSpacing.Inline), Color.White, 18.dp)
                    }
                    Text(name, fontSize = QtType.Footnote.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.ink, modifier = Modifier.padding(top = QtSpacing.Inline))
                    Row(Modifier.fillMaxWidth().padding(top = QtSpacing.Inline), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        if (canRename) Text("改名", fontSize = QtType.Caption.fontSize, color = c.accent,
                            modifier = Modifier.clickable(enabled = !syncing) { onRenameMedia(id, name) })
                        if (canDelete) {
                            val action = if (builtIn) "隐藏" else "删除"
                            Text(action, fontSize = QtType.Caption.fontSize, color = if (builtIn) c.accent else c.danger,
                                modifier = Modifier.clickable(enabled = !syncing) {
                                    confirmation.ask(
                                        ConfirmationContent("${action}「$name」？", confirmationDevice(state),
                                            if (builtIn) "壁纸将从电视壁纸库隐藏，可在这里重新显示。"
                                            else "电视上的素材将被删除。正在使用该素材的桌面或屏保会切换背景。",
                                            action, tone = if (builtIn) ConfirmationTone.Normal else ConfirmationTone.Danger, icon = Glyph.Trash),
                                        {
                                            it.matchesConfirmation(state) && !it.tvBridge.syncing && it.tvBridge.session == state.tvBridge.session &&
                                                it.tvBridge.frame?.let { latest ->
                                                    latest.domainRevision("wallpaper") == frame.domainRevision("wallpaper") &&
                                                        latest.wallpapers().any { media -> media.optString("id") == id && media.optBoolean("canDelete") }
                                                } == true
                                        },
                                    ) {
                                        if (builtIn) model.bridgeApply("wallpaper", "builtinMediaVisible", false, fullRefresh = true)
                                        else model.bridgeApply("wallpaper", "removeMedia", id, fullRefresh = true)
                                    }
                                })
                        }
                        if (!canRename && !canDelete) Text(if (w.optBoolean("video")) "视频" else "内置", fontSize = QtType.Caption.fontSize, color = c.muted)
                    }
                }
            }
        }
    }
    if (frame.bool("wallpaper", "wallpaperBuiltinHidden")) {
        QtGap(QtSpacing.Related)
        QtButton("显示内置壁纸", secondary = true, enabled = !syncing) {
            model.bridgeApply("wallpaper", "builtinMediaVisible", true, fullRefresh = true)
        }
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) { QtButton("上传图片", secondary = true, enabled = !syncing) { onPickWallpaper("image/*", "") } }
        Box(Modifier.weight(1f)) { QtButton("上传视频", secondary = true, enabled = !syncing) { onPickWallpaper("video/*", "") } }
    }
    if (frame.bool("wallpaper", "wallVideo")) {
        QtGap(QtSpacing.Related)
        QtGroup {
            BridgeToggle("动态壁纸声音", frame.bool("wallpaper", "wallSound"), !syncing,
                last = true, disabledReason = frame.fieldDisabledReason("wallSound")) { model.bridgeApply("wallpaper", "wallSound", it) }
        }
    }

    QtGap(QtSpacing.Section); QtSection("背景效果"); QtGap(QtSpacing.Text)
    QtGroup {
        if (frame.fieldOptions("homeBlurMode").isNotEmpty()) {
            FieldPickerRow(frame, "homeBlurMode", "appearance", "模糊方式", !syncing) {
                onOpenPicker("模糊方式", "homeBlurMode", "appearance", false)
            }
        }
        BridgeRangeRow("背景模糊", model, "appearance", "homeBlur", frame.int("appearance", "homeBlur", 0), 0, 100, 5, "%")
        BridgeRangeRow("背景明暗", model, "appearance", "homeBrightness", frame.int("appearance", "homeBrightness", 100), 20, 100, 5, "%")
        BridgeRangeRow("淡入时间", model, "appearance", "homeFade", frame.int("appearance", "homeFade", 600), 0, 1200, 100, "ms", last = true)
    }
}

@Composable
private fun DockCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    go: (String) -> Unit,
    onOpenSheet: (String) -> Unit,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val homeApps = frame.bool("appearance", "homeApps", true)
    val dockApps = frame.list("dock", "dockApps")
    val iconTargets = frame.metadata.optJSONObject("iconLibrary")?.optJSONArray("targets")?.length() ?: 0

    QtSection("Dock"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("首屏应用", homeApps, !syncing, last = !homeApps) { model.bridgeApply("appearance", "homeApps", it) }
        if (homeApps) {
            QtRow("应用编排", value = "${dockApps.size} 个", onClick = { onOpenSheet("dock-apps") })
            BridgeToggle("Dock 背景", frame.bool("dock", "dockBackground", true), !syncing) { model.bridgeApply("dock", "dockBackground", it) }
            BridgeToggle("聚焦放大", frame.bool("dock", "dockMagnify"), !syncing, last = true) { model.bridgeApply("dock", "dockMagnify", it) }
        }
    }

    if (homeApps) {
        QtGap(QtSpacing.Section); QtSection("图标"); QtGap(QtSpacing.Text)
        val hasShape = frame.fieldOptions("iconShape").isNotEmpty()
        val hasSize = frame.fieldOptions("iconSize").isNotEmpty()
        val hasNames = frame.fieldOptions("appNames").isNotEmpty()
        QtGroup {
            QtRow("应用图标库", value = if (iconTargets > 0) "$iconTargets 个" else null, last = !hasNames && !hasSize && !hasShape, onClick = { go("personal-icons") })
            if (hasNames) {
                FieldPickerRow(frame, "appNames", "appearance", "名称位置", !syncing, last = !hasSize && !hasShape) {
                    onOpenPicker("名称位置", "appNames", "appearance", false)
                }
            }
            if (hasSize) {
                FieldPickerRow(frame, "iconSize", "appearance", "图标大小", !syncing, last = !hasShape) {
                    onOpenPicker("图标大小", "iconSize", "appearance", false)
                }
            }
            if (hasShape) {
                FieldPickerRow(frame, "iconShape", "appearance", "图标形状", !syncing, last = true) {
                    onOpenPicker("图标形状", "iconShape", "appearance", false)
                }
            }
        }

        QtGap(QtSpacing.Section); QtSection("尺寸"); QtGap(QtSpacing.Text)
        val magnify = frame.bool("dock", "dockMagnify")
        QtGroup {
            BridgeRangeRow("应用上限", model, "dock", "dockLimit", frame.int("dock", "dockLimit", 5), 5, 12, 1, " 个", choices = frame.fieldOptions("dockLimit").mapNotNull { it.first as? Int }.ifEmpty { listOf(5, 7, 10, 12) })
            BridgeRangeRow("Dock 缩放", model, "dock", "dockScale", frame.int("dock", "dockScale", 100), 70, 130, 5, "%", last = !magnify)
            if (magnify) {
                BridgeRangeRow("放大倍率", model, "dock", "dockMagnification", frame.int("dock", "dockMagnification", 120), 100, 160, 5, "%", last = true)
            }
        }
    }
}

@Composable
private fun SecondScreenCategorySection(frame: TvBridgeFrame, model: AssistantViewModel) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtSection("应用列表"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("应用名称", frame.bool("appearance", "secondNames", true), !syncing) { model.bridgeApply("appearance", "secondNames", it) }
        BridgeToggle("隐藏首页应用", frame.bool("appearance", "secondHideHomeApps"), !syncing, last = true) { model.bridgeApply("appearance", "secondHideHomeApps", it) }
    }
    QtGap(QtSpacing.Section); QtSection("背景效果"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeRangeRow("背景模糊", model, "appearance", "secondBlur", frame.int("appearance", "secondBlur", 35), 0, 100, 5, "%")
        BridgeRangeRow("背景明暗", model, "appearance", "secondBrightness", frame.int("appearance", "secondBrightness", 80), 20, 100, 5, "%")
        BridgeRangeRow("淡入时间", model, "appearance", "secondFade", frame.int("appearance", "secondFade", 600), 0, 1200, 100, "ms", last = true)
    }
}

@Composable
private fun ScreensaverCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    onPickMedia: (String) -> Unit,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val saverMode = frame.str("screensaver", "saverContent", "follow")
    val showClock = frame.bool("screensaver", "saverClock", true)
    val showWeather = frame.bool("screensaver", "saverWeather", true)

    QtSection("触发与模式"); QtGap(QtSpacing.Text)
    QtGroup {
        if (frame.fieldOptions("idle").isNotEmpty()) {
            FieldPickerRow(frame, "idle", "screensaver", "闲置进入", !syncing) {
                onOpenPicker("闲置进入", "idle", "screensaver", false)
            }
        }
        if (frame.fieldMeta("saverDoubleOk") != null) {
            BridgeToggle("双击确认键进入", frame.bool("screensaver", "saverDoubleOk"), !syncing) {
                model.bridgeApply("screensaver", "saverDoubleOk", it)
            }
        }
        if (frame.fieldOptions("saverContent").isNotEmpty()) {
            FieldPickerRow(frame, "saverContent", "screensaver", "内容模式", !syncing) {
                onOpenPicker("内容模式", "saverContent", "screensaver", false)
            }
        }
        QtRow("在电视立即预览", last = true, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "screensaver") })
    }

    if (saverMode == "custom") {
        QtGap(QtSpacing.Related)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            Box(Modifier.weight(1f)) { QtButton("上传图片", secondary = true, enabled = !syncing) { onPickMedia("image/*") } }
            Box(Modifier.weight(1f)) { QtButton("上传视频", secondary = true, enabled = !syncing) { onPickMedia("video/*") } }
        }
    }

    QtGap(QtSpacing.Section); QtSection("显示元素"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("时钟", showClock, !syncing) { model.bridgeApply("screensaver", "saverClock", it) }
        BridgeToggle("天气", showWeather, !syncing) { model.bridgeApply("screensaver", "saverWeather", it) }
        BridgeToggle("每日一句", frame.bool("appearance", "showScreensaverQuote"), !syncing) { model.bridgeApply("appearance", "showScreensaverQuote", it) }
        if (saverMode == "clock") {
            val analog = frame.bool("screensaver", "saverAnalogClock")
            BridgeToggle("模拟时钟", analog, !syncing) { model.bridgeApply("screensaver", "saverAnalogClock", it) }
            if (analog && frame.fieldOptions("saverAnalogStyle").isNotEmpty()) {
                FieldPickerRow(frame, "saverAnalogStyle", "screensaver", "表盘样式", !syncing) {
                    onOpenPicker("表盘样式", "saverAnalogStyle", "screensaver", false)
                }
            } else if (!analog && frame.fieldOptions("saverDigitalLayout").isNotEmpty()) {
                FieldPickerRow(frame, "saverDigitalLayout", "screensaver", "数字排版", !syncing) {
                    onOpenPicker("数字排版", "saverDigitalLayout", "screensaver", false)
                }
            }
            BridgeToggle("日历", frame.bool("screensaver", "saverCalendar"), !syncing) { model.bridgeApply("screensaver", "saverCalendar", it) }
            BridgeToggle("农历", frame.bool("screensaver", "saverLunarDate"), !syncing) { model.bridgeApply("screensaver", "saverLunarDate", it) }
            BridgeToggle("秒", frame.bool("screensaver", "saverSeconds"), !syncing, last = true) { model.bridgeApply("screensaver", "saverSeconds", it) }
        } else if (saverMode == "flip-clock") {
            BridgeToggle("翻页显示秒", frame.bool("screensaver", "saverFlipSeconds"), !syncing) { model.bridgeApply("screensaver", "saverFlipSeconds", it) }
            BridgeToggle("翻页声音", frame.bool("screensaver", "saverFlipSound"), !syncing, last = true) { model.bridgeApply("screensaver", "saverFlipSound", it) }
        } else {
            BridgeToggle("视频声音", frame.bool("screensaver", "saverSound"), !syncing,
                last = true, disabledReason = frame.fieldDisabledReason("saverSound")) { model.bridgeApply("screensaver", "saverSound", it) }
        }
    }

    val hasClockPos = showClock && frame.fieldOptions("saverClockPosition").isNotEmpty()
    val hasWeatherPos = showWeather && frame.fieldOptions("saverWeatherPosition").isNotEmpty()
    if (hasClockPos || hasWeatherPos) {
        QtGap(QtSpacing.Section); QtSection("位置"); QtGap(QtSpacing.Text)
        QtGroup {
            if (hasClockPos) {
                FieldPickerRow(frame, "saverClockPosition", "screensaver", "时钟位置", !syncing, last = !hasWeatherPos) {
                    onOpenPicker("时钟位置", "saverClockPosition", "screensaver", false)
                }
            }
            if (hasWeatherPos) {
                FieldPickerRow(frame, "saverWeatherPosition", "screensaver", "天气位置", !syncing, last = true) {
                    onOpenPicker("天气位置", "saverWeatherPosition", "screensaver", false)
                }
            }
        }
    }
}

private val defaultQuickControls = listOf(
    "desktopSettings", "network", "bluetooth", "keySounds", "source",
    "wallpaper", "screensaver", "mute", "transfer", "brightness", "volume",
)

@Composable
private fun QuickControlCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    onOpenPicker: (isRange: Boolean, anchor: String, mode: String) -> Unit,
    onOpenActions: (String) -> Unit,
    onOpenReset: () -> Unit,
) {
    val c = LocalPrototypeColors.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val bridge = model.state.collectAsState().value.tvBridge
    val syncing = bridge.syncing
    val current = frame.list("quick", "quickControls")
    val catalog = frame.quickCatalog().associateBy { it.optString("id") }

    val serverButtons = remember(current) {
        current.filter { it !in quickRanges }.let { list ->
            if ("desktopSettings" in list) list else listOf("desktopSettings") + list
        }
    }
    val serverRanges = remember(current) { current.filter { it in quickRanges } }

    var buttonOrder by remember(serverButtons) { mutableStateOf(serverButtons) }
    var rangeOrder by remember(serverRanges) { mutableStateOf(serverRanges) }

    var draggingBtnId by remember { mutableStateOf<String?>(null) }
    var draggingBtnOffset by remember { mutableFloatStateOf(0f) }
    var draggingRangeId by remember { mutableStateOf<String?>(null) }
    var draggingRangeOffset by remember { mutableFloatStateOf(0f) }

    val normalCount = buttonOrder.count { it != "desktopSettings" }
    val remainingBtns = (8 - normalCount).coerceAtLeast(0)
    val remainingRanges = (2 - rangeOrder.size).coerceAtLeast(0)

    Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Inline), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        QtSection("已添加  $normalCount / 8")
        Text(
            "恢复默认",
            color = c.accent,
            fontSize = QtType.Footnote.fontSize,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !syncing, role = Role.Button, onClick = onOpenReset)
                .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
        )
    }
    QtGap(QtSpacing.Text)
    QtGroup {
        val rowHeightPx = with(density) { 52.dp.toPx() }
        buttonOrder.forEachIndexed { index, id ->
            val title = catalog[id]?.optString("title") ?: if (id == "desktopSettings") "桌面设置" else id
            val sound = quickSoundState(frame, id)
            val soundUnavailable = when (id) {
                "mute" -> frame.fieldDisabledReason("wallSound")
                "saverSound" -> frame.fieldDisabledReason("saverSound")
                else -> null
            }
            val statusLabel = when {
                soundUnavailable != null -> soundUnavailable
                id == "desktopSettings" -> "固定"
                sound == true -> "已开启"
                sound == false -> "已关闭"
                else -> null
            }
            val isDragging = draggingBtnId == id
            val isLast = index == buttonOrder.lastIndex && remainingBtns == 0
            Column(
                Modifier.zIndex(if (isDragging) 2f else 0f)
                    .graphicsLayer { translationY = if (isDragging) draggingBtnOffset else 0f }
                    .background(c.surface)
                    .then(if (isDragging) Modifier.border(1.5.dp, c.accent, RoundedCornerShape(10.dp)) else Modifier),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = QtSpacing.Content, end = QtSpacing.Text),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related),
                ) {
                    QtIcon(quickGlyphFor(id), color = c.accent, size = 19.dp)
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        Text(title, color = c.ink, fontSize = QtType.Callout.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (statusLabel != null) {
                            Text(statusLabel, color = if (sound == true && soundUnavailable == null) c.good else c.muted, fontSize = QtType.Caption.fontSize, fontWeight = FontWeight.Medium)
                        }
                    }
                    Box(
                        Modifier.size(40.dp).pointerInput(id, buttonOrder.size) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    draggingBtnId = id
                                    draggingBtnOffset = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    draggingBtnOffset += dragAmount
                                    val curIdx = buttonOrder.indexOf(id)
                                    if (curIdx >= 0) {
                                        if (draggingBtnOffset > rowHeightPx * 0.55f && curIdx < buttonOrder.lastIndex) {
                                            buttonOrder = buttonOrder.toMutableList().apply { java.util.Collections.swap(this, curIdx, curIdx + 1) }
                                            draggingBtnOffset -= rowHeightPx
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else if (draggingBtnOffset < -rowHeightPx * 0.55f && curIdx > 0) {
                                            buttonOrder = buttonOrder.toMutableList().apply { java.util.Collections.swap(this, curIdx, curIdx - 1) }
                                            draggingBtnOffset += rowHeightPx
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                },
                                onDragEnd = {
                                    draggingBtnId = null
                                    draggingBtnOffset = 0f
                                    if (buttonOrder != serverButtons) {
                                        model.bridgeApply("quick", "quickControls", JSONArray(buttonOrder + rangeOrder))
                                    }
                                },
                                onDragCancel = {
                                    draggingBtnId = null
                                    draggingBtnOffset = 0f
                                    buttonOrder = serverButtons
                                },
                            )
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        QtIcon(Glyph.Menu, color = c.tertiary, size = 17.dp)
                    }
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(c.soft)
                            .clickable(enabled = !syncing, role = Role.Button) { onOpenActions(id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        QtIcon(Glyph.Dots, color = c.muted, size = 16.dp)
                    }
                }
                if (!isLast) Box(Modifier.fillMaxWidth().padding(start = 46.dp).height(0.5.dp).background(c.line))
            }
        }
        if (remainingBtns > 0) {
            Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text), verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                repeat(remainingBtns) {
                    val dashColor = c.line
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                            .drawBehind {
                                drawRoundRect(
                                    color = dashColor,
                                    cornerRadius = CornerRadius(10.dp.toPx()),
                                    style = Stroke(width = 1.25.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                                )
                            }
                            .clickable(enabled = !syncing, role = Role.Button) { onOpenPicker(false, "", "add") },
                        contentAlignment = Alignment.Center,
                    ) {
                        QtIcon(Glyph.Plus, color = c.muted, size = 18.dp)
                    }
                }
            }
        }
    }

    QtGap(QtSpacing.Section)
    QtSection("快捷调节  ${minOf(rangeOrder.size, 2)} / 2")
    QtGap(QtSpacing.Text)
    QtGroup {
        val rangeRowHeightPx = with(density) { 104.dp.toPx() }
        rangeOrder.forEachIndexed { index, id ->
            val meta = quickRangeMeta(frame, id)
            var draft by remember(bridge.session, id) { mutableStateOf<Int?>(null) }
            val localVal = draft ?: bridge.pendingAdjustments[meta.domain to meta.field] ?: meta.value
            val isDragging = draggingRangeId == id
            val isLast = index == rangeOrder.lastIndex && remainingRanges == 0
            val displayLabel = when {
                !meta.available -> if (id == "volume") "系统控制" else "需开启聚焦放大"
                id == "volume" -> "$localVal / ${meta.max}"
                else -> "$localVal${meta.unit}"
            }
            Column(
                Modifier.zIndex(if (isDragging) 2f else 0f)
                    .graphicsLayer { translationY = if (isDragging) draggingRangeOffset else 0f }
                    .background(c.surface)
                    .then(if (isDragging) Modifier.border(1.5.dp, c.accent, RoundedCornerShape(10.dp)) else Modifier),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = QtSpacing.Content, end = QtSpacing.Text, top = QtSpacing.Text, bottom = QtSpacing.Related)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                        QtIcon(quickGlyphFor(id), color = c.accent, size = 19.dp)
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                            Text(meta.title, color = c.ink, fontSize = QtType.Callout.fontSize, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(displayLabel, color = if (meta.available) c.accent else c.muted, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            Modifier.size(40.dp).pointerInput(id, rangeOrder.size) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggingRangeId = id
                                        draggingRangeOffset = 0f
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        draggingRangeOffset += dragAmount
                                        val curIdx = rangeOrder.indexOf(id)
                                        if (curIdx >= 0) {
                                            if (draggingRangeOffset > rangeRowHeightPx * 0.5f && curIdx < rangeOrder.lastIndex) {
                                                rangeOrder = rangeOrder.toMutableList().apply { java.util.Collections.swap(this, curIdx, curIdx + 1) }
                                                draggingRangeOffset -= rangeRowHeightPx
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else if (draggingRangeOffset < -rangeRowHeightPx * 0.5f && curIdx > 0) {
                                                rangeOrder = rangeOrder.toMutableList().apply { java.util.Collections.swap(this, curIdx, curIdx - 1) }
                                                draggingRangeOffset += rangeRowHeightPx
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        draggingRangeId = null
                                        draggingRangeOffset = 0f
                                        if (rangeOrder != serverRanges) {
                                            model.bridgeApply("quick", "quickControls", JSONArray(buttonOrder + rangeOrder))
                                        }
                                    },
                                    onDragCancel = {
                                        draggingRangeId = null
                                        draggingRangeOffset = 0f
                                        rangeOrder = serverRanges
                                    },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            QtIcon(Glyph.Menu, color = c.tertiary, size = 17.dp)
                        }
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(c.soft)
                                .clickable(enabled = !syncing, role = Role.Button) { onOpenActions(id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            QtIcon(Glyph.Dots, color = c.muted, size = 16.dp)
                        }
                    }
                    if (meta.available) {
                        QtGap(QtSpacing.Inline)
                        Row(Modifier.fillMaxWidth().padding(end = QtSpacing.Text), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                            QtIcon(quickGlyphFor(id), color = c.muted, size = 15.dp)
                            Box(Modifier.weight(1f)) {
                                QtRangeSlider(meta.title, localVal, meta.min, meta.max, meta.step, onChangeFinished = {
                                    draft?.let { model.bridgeAdjust(meta.domain, meta.field, it) }
                                    draft = null
                                }) { draft = it }
                            }
                            QtIcon(quickGlyphFor(id), color = c.ink, size = 17.dp)
                        }
                    }
                }
                if (!isLast) Box(Modifier.fillMaxWidth().padding(start = 46.dp).height(0.5.dp).background(c.line))
            }
        }
        if (remainingRanges > 0) {
            QtRow(
                "添加调节项",
                value = "还有 $remainingRanges 个空位",
                icon = Glyph.Plus,
                last = true,
                enabled = !syncing,
                onClick = { onOpenPicker(true, "", "add") },
            )
        }
    }
}

@Composable
private fun FeedbackCategorySection(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val keySounds = frame.bool("feedback", "keySounds")
    val hasTheme = keySounds && frame.fieldOptions("keySoundTheme").isNotEmpty()
    QtSection("操作反馈"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("遥控器按键音", keySounds, !syncing, last = !hasTheme) { model.bridgeApply("feedback", "keySounds", it) }
        if (hasTheme) {
            FieldPickerRow(frame, "keySoundTheme", "feedback", "按键音色", !syncing, last = true) {
                onOpenPicker("按键音色", "keySoundTheme", "feedback", false)
            }
        }
    }
}

@Composable
private fun Greeting211Subpage(frame: TvBridgeFrame, model: AssistantViewModel, back: () -> Unit, onPickAvatar: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    var text by rememberSaveable(frame.str("greeting", "greeting")) { mutableStateOf(frame.str("greeting", "greeting")) }
    QtGroup {
        BridgeToggle("问候语", frame.bool("greeting", "showGreeting", true), !syncing) { model.bridgeApply("greeting", "showGreeting", it) }
        BridgeToggle("头像", frame.bool("greeting", "showAvatar"), !syncing,
            last = true, disabledReason = frame.fieldDisabledReason("showAvatar")) { model.bridgeApply("greeting", "showAvatar", it) }
    }
    QtGap()
    QtField("问候语", text, { text = it.take(80) }, frame.str("greeting", "automaticGreeting", "留空按时段自动问候"), framed = true)
    QtGap()
    QtButton("保存", enabled = !syncing) { model.bridgeApply("greeting", "greeting", text.trim()) { back() } }
    QtGap(QtSpacing.Related)
    QtButton("上传头像", secondary = true, enabled = !syncing, onClick = onPickAvatar)
}

@Composable
private fun MovieWall211Subpage(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    onOpenPicker: (PickerRequest) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val mw = frame.domain("movieWall").optJSONObject("movieWall") ?: JSONObject()
    var provider by rememberSaveable { mutableStateOf(mw.optString("provider", "media").ifBlank { "media" }) }
    var address by rememberSaveable { mutableStateOf(mw.optString("address", "")) }
    var username by rememberSaveable { mutableStateOf(mw.optString("username", "")) }
    var password by rememberSaveable { mutableStateOf("") }

    val statusText = mw.optString("statusMessage", mw.optString("message", ""))
    if (statusText.isNotBlank()) { QtNotice(statusText); QtGap(QtSpacing.Related) }
    val synced = mw.optInt("posterCount", mw.optInt("count", 0))
    val syncErr = mw.optString("error", "")
    QtGroup {
        QtRow("当前状态", value = mw.optString("status", "未连接"))
        QtRow("已同步海报", value = "$synced 张", last = syncErr.isBlank())
        if (syncErr.isNotBlank()) QtRow("最近提示", detail = syncErr, last = true)
    }
    QtGap(QtSpacing.Section); QtSection("海报来源"); QtGap(QtSpacing.Text)
    val providers = listOf<Pair<Any, String>>("media" to "飞牛 / Emby", "plex" to "Plex", "smb" to "SMB 共享")
    val providerLabel = providers.firstOrNull { it.first == provider }?.second ?: "飞牛 / Emby"
    QtGroup {
        QtRow("服务类型", value = providerLabel, last = true, onClick = {
            onOpenPicker(PickerRequest("服务类型", providers, provider) { chosen -> provider = chosen.toString() })
        })
    }
    QtGap(QtSpacing.Related)
    QtField("服务器地址", address, { address = it }, if (provider == "smb") "smb://192.168.0.10/movies" else "http://192.168.0.10:8096", framed = true)
    QtGap(QtSpacing.Related)
    if (provider != "plex") {
        QtField("账号", username, { username = it }, if (provider == "smb") "可留空匿名" else "媒体服务账号", framed = true)
        QtGap(QtSpacing.Related)
    }
    QtField(if (provider == "plex") "Plex 访问令牌" else "密码", password, { password = it }, "输入连接凭据", transformation = PasswordVisualTransformation(), framed = true)
    QtGap()
    QtButton("连接并同步海报", enabled = !syncing && address.isNotBlank()) {
        model.bridgeConnectMovieWall(provider, address.trim(), username.trim(), password)
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) {
            QtButton("刷新片库", secondary = true, enabled = !syncing) {
                if (provider == "smb") model.bridgeApply("movieWall", "syncSmb", "smb", fullRefresh = true)
                else model.bridgeApply("movieWall", "sync", provider, fullRefresh = true)
            }
        }
        Box(Modifier.weight(1f)) {
            QtButton("刷新进度", secondary = true, enabled = !syncing) { model.refreshTvBridge(full = true) }
        }
    }
}

@Composable
private fun HomeButtonsSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val ids = frame.list("buttons", "homeButtons")
    val catalog = frame.homeButtonCatalog()
    QtSheet("首页按钮", "最多 3 个", close) {
        if (ids.isNotEmpty()) {
            QtGroup {
                ids.forEachIndexed { idx, id ->
                    val title = catalog.firstOrNull { it.optString("id") == id }?.optString("title") ?: id
                    QtRow(title, last = idx == ids.lastIndex, trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                            if (idx > 0) Text("上移", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.accent, modifier = Modifier.clickable(enabled = !syncing) {
                                val next = ids.toMutableList().apply { val x = removeAt(idx); add(idx - 1, x) }
                                model.bridgeApply("buttons", "homeButtons", JSONArray(next))
                            })
                            Text("移除", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.danger, modifier = Modifier.clickable(enabled = !syncing) {
                                model.bridgeApply("buttons", "homeButtons", JSONArray(ids.filter { it != id }))
                            })
                        }
                    })
                }
            }
            QtGap()
        }
        val available = catalog.filter { it.optString("id") !in ids }
        if (ids.size < 3 && available.isNotEmpty()) {
            QtSection("可添加"); QtGap(QtSpacing.Text)
            QtGroup {
                available.forEachIndexed { idx, item ->
                    val id = item.optString("id")
                    QtRow(item.optString("title", id), icon = Glyph.Plus, last = idx == available.lastIndex, enabled = !syncing, onClick = {
                        model.bridgeApply("buttons", "homeButtons", JSONArray(ids + id))
                    })
                }
            }
        }
    }
}

@Composable
private fun DockAppsSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val dockIds = frame.list("dock", "dockApps")
    val limit = frame.int("dock", "dockLimit", 5)
    val all = frame.homeApps()
    val byId = all.associateBy { it.optString("id") }
    QtSheet("应用编排", "${dockIds.size} / $limit", close) {
        if (dockIds.isNotEmpty()) {
            QtGroup {
                dockIds.forEachIndexed { idx, id ->
                    val name = byId[id]?.optString("name") ?: id
                    QtRow(name, last = idx == dockIds.lastIndex, trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                            if (idx > 0) Text("上移", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.accent, modifier = Modifier.clickable(enabled = !syncing) {
                                val next = dockIds.toMutableList().apply { val x = removeAt(idx); add(idx - 1, x) }
                                model.bridgeApply("dock", "dockApps", JSONArray(next), fullRefresh = true)
                            })
                            Text("移出", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.danger, modifier = Modifier.clickable(enabled = !syncing) {
                                model.bridgeApply("dock", "dockApps", JSONArray(dockIds.filter { it != id }), fullRefresh = true)
                            })
                        }
                    })
                }
            }
            QtGap()
        }
        val available = all.filter { it.optString("id") !in dockIds }
        if (dockIds.size < limit && available.isNotEmpty()) {
            QtSection("添加到首页"); QtGap(QtSpacing.Text)
            QtGroup {
                available.take(30).forEachIndexed { idx, app ->
                    val id = app.optString("id")
                    QtRow(app.optString("name", id), icon = Glyph.Plus, last = idx == minOf(available.size, 30) - 1, enabled = !syncing, onClick = {
                        model.bridgeApply("dock", "dockApps", JSONArray(dockIds + id), fullRefresh = true)
                    })
                }
            }
        }
    }
}

@Composable
private fun QuickActionsSheet(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    id: String,
    onOpenPicker: (isRange: Boolean, anchor: String, mode: String) -> Unit,
    close: () -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val current = frame.list("quick", "quickControls")
    val isRange = id in quickRanges
    val group = current.filter { (it in quickRanges) == isRange }.let { list ->
        if (!isRange && "desktopSettings" !in list) listOf("desktopSettings") + list else list
    }
    val idx = group.indexOf(id)
    val title = frame.quickCatalog().firstOrNull { it.optString("id") == id }?.optString("title")
        ?: if (id == "desktopSettings") "桌面设置" else id
    val canInsert = if (isRange) group.size < 2 else group.count { it != "desktopSettings" } < 8
    val fixed = id == "desktopSettings"

    QtSheet(title, "", close) {
        QtGroup {
            if (idx > 0) {
                QtRow("上移", icon = Glyph.Up, enabled = !syncing, onClick = {
                    val ordered = group.toMutableList().apply { java.util.Collections.swap(this, idx, idx - 1) }
                    val other = current.filter { (it in quickRanges) != isRange }
                    model.bridgeApply("quick", "quickControls", JSONArray(if (isRange) other + ordered else ordered + other))
                    close()
                })
            }
            if (idx in 0 until group.lastIndex) {
                QtRow("下移", icon = Glyph.Down, enabled = !syncing, onClick = {
                    val ordered = group.toMutableList().apply { java.util.Collections.swap(this, idx, idx + 1) }
                    val other = current.filter { (it in quickRanges) != isRange }
                    model.bridgeApply("quick", "quickControls", JSONArray(if (isRange) other + ordered else ordered + other))
                    close()
                })
            }
            if (canInsert) {
                QtRow(if (isRange) "在此后添加调节项" else "在此后添加按钮", icon = Glyph.Plus, enabled = !syncing, last = fixed, onClick = {
                    onOpenPicker(isRange, id, "insert")
                })
            }
            if (!fixed) {
                QtRow(if (isRange) "替换调节项" else "替换快捷按钮", icon = Glyph.Refresh, enabled = !syncing, onClick = {
                    onOpenPicker(isRange, id, "replace")
                })
                QtRow("移除", icon = Glyph.Trash, danger = true, enabled = !syncing, last = true, onClick = {
                    model.bridgeApply("quick", "quickControls", JSONArray(current - id))
                    close()
                })
            }
        }
    }
}

@Composable
private fun QuickPickerSheet(
    frame: TvBridgeFrame,
    model: AssistantViewModel,
    range: Boolean,
    anchor: String = "",
    mode: String = "add",
    close: () -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val current = frame.list("quick", "quickControls")
    val available = frame.quickCatalog().filter { val id = it.optString("id"); id !in current && id != "desktopSettings" && (id in quickRanges) == range }
    val title = when {
        mode == "replace" && range -> "替换调节项"
        mode == "replace" -> "替换快捷按钮"
        range -> "添加调节项"
        else -> "添加快捷按钮"
    }
    QtSheet(title, "", close) {
        if (available.isEmpty()) QtNotice("已全部添加。")
        else QtGroup {
            available.forEachIndexed { idx, item ->
                val id = item.optString("id")
                QtRow(item.optString("title", id), icon = quickGlyphFor(id), last = idx == available.lastIndex, enabled = !syncing, onClick = {
                    val next = current.toMutableList()
                    val pos = if (anchor.isNotEmpty()) next.indexOf(anchor) else -1
                    when {
                        mode == "replace" && pos >= 0 -> next[pos] = id
                        mode == "insert" && pos >= 0 -> next.add(pos + 1, id)
                        else -> next.add(id)
                    }
                    model.bridgeApply("quick", "quickControls", JSONArray(next))
                    close()
                })
            }
        }
    }
}

@Composable
private fun QuickResetSheet(model: AssistantViewModel, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtSheet("恢复默认快捷控制", "将快捷按钮与快捷调节重置为电视默认顺序与组合。", close) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            Box(Modifier.weight(1f)) { QtButton("取消", secondary = true, onClick = close) }
            Box(Modifier.weight(1f)) {
                QtButton("恢复默认", enabled = !syncing) {
                    model.bridgeApply("quick", "quickControls", JSONArray(defaultQuickControls), fullRefresh = true)
                    close()
                }
            }
        }
    }
}

@Composable
private fun DailyWallpaperSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val info = frame.domain("wallpaper").optJSONObject("dailyWallpaper") ?: frame.metadata.optJSONObject("dailyWallpaper") ?: JSONObject()
    QtSheet(info.optString("title", "今日壁纸"), info.optString("copyright", ""), close) {
        BridgeImage("/wallpaper/daily", model, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(10.dp)),
            revision = frame.dailyImageRevision())
        val desc = info.optString("description", info.optString("summary", ""))
        if (desc.isNotBlank()) { QtGap(QtSpacing.Related); Text(desc, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = LocalPrototypeColors.current.muted) }
        QtGap()
        QtButton("换下一张") { model.bridgeApply("wallpaper", "dailyRefresh", true, fullRefresh = true); close() }
    }
}

private fun TvBridgeFrame.dailyImageRevision(): String =
    str("wallpaper", "manualVersion") + ":" + domain("wallpaper").optJSONObject("dailyWallpaper")?.toString().orEmpty()

@Composable
private fun FieldPickerRow(
    frame: TvBridgeFrame,
    key: String,
    domain: String,
    title: String,
    enabled: Boolean,
    last: Boolean = false,
    onClick: () -> Unit,
) {
    val options = frame.fieldOptions(key)
    val currentVal = frame.value(domain, key)?.toString().orEmpty()
    val currentTitle = options.firstOrNull { it.first.toString() == currentVal }?.second ?: currentVal
    val reason = frame.fieldDisabledReason(key)
    QtRow(title = title, detail = reason, value = currentTitle, last = last, enabled = enabled && reason == null, onClick = onClick)
}

@Composable
private fun BridgeToggle(title: String, checked: Boolean, enabled: Boolean, last: Boolean = false,
    disabledReason: String? = null, onChange: (Boolean) -> Unit) {
    QtRow(title, detail = disabledReason, last = last, enabled = enabled && disabledReason == null,
        trailing = { QtSwitch(checked, title, enabled && disabledReason == null, onChange) })
}

@Composable
private fun BridgeRangeRow(
    title: String,
    model: AssistantViewModel,
    domain: String,
    field: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    last: Boolean = false,
    choices: List<Int> = emptyList(),
) {
    val c = LocalPrototypeColors.current
    val bridge = model.state.collectAsState().value.tvBridge
    var draft by remember(bridge.session, domain, field) { mutableStateOf<Int?>(null) }
    val local = draft ?: bridge.pendingAdjustments[domain to field] ?: value
    val discrete = choices.size > 1
    val position = if (discrete) choices.indices.minBy { kotlin.math.abs(choices[it] - local) } else local
    Column {
        Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
            Row {
                Text(title, Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight)
                Text("$local$unit", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            }
            QtGap(QtSpacing.Text)
            QtRangeSlider(title, position, if (discrete) 0 else min, if (discrete) choices.lastIndex else max,
                if (discrete) 1 else step, onChangeFinished = {
                    draft?.let { model.bridgeAdjust(domain, field, it) }
                    draft = null
                }) { draft = if (discrete) choices[it] else it }
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = QtSpacing.Content).height(0.5.dp).background(c.line))
    }
}
