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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val quickRanges = setOf("brightness", "volume", "homeBlur", "dockScale", "dockMagnification")
internal val personalCategories = listOf(
    "home" to "首屏",
    "wallpaper" to "壁纸",
    "dock" to "菜单栏",
    "second" to "第二屏",
    "saver" to "屏保",
    "feedback" to "操作反馈",
)

internal fun desktopCategoriesFor(frame: TvBridgeFrame?) = personalCategories.filter { (id, _) ->
    when (id) {
        "second" -> frame?.fieldMeta("secondBlur") != null
        "saver" -> frame?.fieldMeta("idle") != null
        "feedback" -> frame?.fieldMeta("keySounds") != null || frame?.fieldMeta("keySoundTheme") != null
        else -> true
    }
}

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
    var previewRefresh by remember(bridge.session) { mutableIntStateOf(0) }
    val tabs = desktopCategoriesFor(frame)
    val category = when {
        route.startsWith("personal-section-") -> route.removePrefix("personal-section-")
        route.startsWith("personal-saver") || route.startsWith("personal-moviewall") -> "saver"
        tabs.any { it.first == activeCategory } -> activeCategory
        else -> "home"
    }
    var uploadKind by rememberSaveable { mutableStateOf("wallpaper") }
    var uploadTarget by rememberSaveable { mutableStateOf("") }
    var subSheet by remember(bridge.session) { mutableStateOf<String?>(null) }
    var picker by remember(bridge.session) { mutableStateOf<PickerRequest?>(null) }
    var uploadSession by remember { mutableStateOf<home.quiet.mobile.personal.TvBridgeSession?>(null) }
    var uploadRevision by remember { mutableStateOf("") }
    var uploadUri by remember(bridge.session) { mutableStateOf<android.net.Uri?>(null) }
    var uploadName by remember(bridge.session) { mutableStateOf("") }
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
                delay(if (route.startsWith("personal-moviewall")) 1000 else 4000)
                if (!model.state.value.tvBridge.syncing) model.refreshTvBridge(full = false, silent = true)
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val current = model.state.value.tvBridge
        if (uri != null && uploadSession != null && current.session == uploadSession &&
            (uploadTarget != "screensaver" || current.frame?.domainRevision("screensaver") == uploadRevision)) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "upload.bin"
            if (uploadKind == "avatar") {
                model.bridgeUpload(uri, uploadKind, name)
            } else {
                uploadUri = uri
                uploadName = name
                subSheet = "upload-media"
            }
        }
    }
    fun pickMedia(mime: String, target: String = "", kind: String = "wallpaper") {
        uploadKind = kind
        uploadTarget = target
        uploadSession = bridge.session
        uploadRevision = frame?.domainRevision("screensaver").orEmpty()
        filePicker.launch(arrayOf(mime))
    }

    val showPinnedPreview = state.device != null && (
        route == "personal" ||
            route.startsWith("personal-section-") ||
            route.startsWith("personal-moviewall") ||
            route in setOf("personal-greeting", "personal-wallpaper", "personal-home-background", "personal-second-background")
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
                                .clickable(enabled = !bridge.syncing, role = Role.Button) {
                                    previewRefresh++
                                    model.refreshTvBridge(full = true)
                                }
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
            if (showPinnedPreview) {
                QtGap(QtSpacing.Text)
                DesktopScenePreview(desktopPreviewScene(when (route) {
                    "personal-wallpaper", "personal-home-background", "personal-greeting" -> "home"
                    "personal-second-background" -> "second"
                    else -> category
                }),
                    bridge, model, previewRefresh)
                if (route == "personal" && bridge.connected && frame != null) {
                    QtGap(QtSpacing.Text)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = QtSpacing.Text),
                        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                    ) {
                        tabs.forEach { (id, label) ->
                            val active = category == id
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
        if (showPinnedPreview && route != "personal") {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.line))
        }

        CompositionLocalProvider(LocalSettingsRoot provides false) {
            val scroll = LocalPageScroll.current ?: rememberScrollState()
            val mediaRoute = route == "personal-wallpaper-media" || route == "personal-saver-media"
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (mediaRoute) Modifier else Modifier.verticalScroll(scroll))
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
                            (key != "clockStyle" || latest.str("appearance", "layout") == "gallery" && latest.bool("appearance", "showTime"))) {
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
                        "wallpaper" -> WallpaperCategorySection(frame, model, go) { subSheet = "topshelf-support" }
                        "dock" -> DockCategorySection(frame, model, { subSheet = it }, ::openFieldPicker)
                        "second" -> SecondScreenCategorySection(frame, model, go)
                        "saver" -> ScreensaverCategorySection(frame, model, go, { pickMedia("image/*", "wall") }, ::openFieldPicker)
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
                    "personal" -> renderCategory(category)
                    "personal-section-quick" -> renderCategory("quick")
                    in personalCategories.map { "personal-section-${it.first}" } -> renderCategory(category)
                    "personal-wallpaper" -> WallpaperSettings(frame, model, go, { subSheet = it }, ::openFieldPicker)
                    "personal-home-background", "personal-second-background" ->
                        BackgroundSettings(frame, model, route == "personal-second-background", ::openFieldPicker)
                    "personal-wallpaper-media", "personal-saver-media" -> MediaLibraryScreen(
                        frame, model, route == "personal-saver-media", back, { mime, target -> pickMedia(mime, target) },
                        onRename = { id, name ->
                            renameTargetId = id; renameOriginal = name; renameDraft = name; subSheet = "rename-media"
                        },
                    )
                    "personal-greeting" -> Greeting211Subpage(frame, model) { pickMedia("image/*", kind = "avatar") }
                    "personal-moviewall" -> MovieWallSources(frame, go)
                    in movieWallProviders.keys.map { "personal-moviewall-$it" } ->
                        MovieWallSourceScreen(frame, model, route.removePrefix("personal-moviewall-"))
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

    if (bridge.connected && frame != null) when (subSheet) {
        "topshelf-support" -> QtSheet("顶部内容预览支持的应用", "", { subSheet = null }) {
            val apps = frame.fieldMeta("topShelf")?.optJSONArray("supportedApps")
            if (apps != null) QtGroup {
                for (i in 0 until apps.length()) QtRow(apps.optString(i), last = i == apps.length() - 1)
            }
        }
        "rotation-interval" -> RotationIntervalSheet(frame, model) { subSheet = null }
        "upload-media" -> uploadUri?.let { uri ->
            val close = { uploadUri = null; subSheet = null }
            fun submit(apply: Boolean) {
                val current = model.state.value.tvBridge
                if (current.session == uploadSession && !current.syncing &&
                    (uploadTarget != "screensaver" || current.frame?.domainRevision("screensaver") == uploadRevision)) {
                    model.bridgeUpload(uri, "wallpaper", uploadName, if (uploadTarget == "wall") "" else uploadTarget, apply)
                    close()
                }
            }
            QtSheet("上传素材", uploadName, close) {
                QtButton("保存到素材库", enabled = !bridge.syncing) { submit(false) }
                if (uploadTarget != "wall") {
                    QtGap(QtSpacing.Related)
                    QtButton("保存并应用", secondary = true, enabled = !bridge.syncing) { submit(true) }
                }
            }
        }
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
        "rename-media" -> QtSheet("重命名", "", { subSheet = null }) {
            QtField("素材名称", renameDraft, { renameDraft = it.take(48) }, "输入新名称")
            QtGap()
            QtButton("保存名称", enabled = renameDraft.isNotBlank() && !bridge.syncing) {
                model.bridgeApply("catalog", "renameMedia", JSONObject().put("id", renameTargetId)
                    .put("originalName", renameOriginal).put("name", renameDraft.trim()), fullRefresh = true) { subSheet = null }
            }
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
    val timeEnabled = frame.bool("appearance", "showTime")
    val dateEnabled = frame.bool("appearance", "showDate")
    QtGroup {
        SettingsChoice(frame, "appearance", "layout", "桌面布局", !syncing, onOpenPicker)
        val greeting = frame.str("greeting", "greeting")
        val greetingStatus = when {
            frame.fieldMeta("showGreeting") == null -> greeting.takeIf(String::isNotBlank)
            !frame.bool("greeting", "showGreeting") -> if (frame.bool("greeting", "showAvatar")) "仅头像" else "已关闭"
            else -> greeting.ifBlank { "跟随时间" }
        }
        val simple = frame.fieldMeta("showTime") == null
        QtRow(if (simple) "问候语" else "问候语与头像", value = greetingStatus,
            last = simple, onClick = { go("personal-greeting") })
        if (simple) return@QtGroup
        SettingsToggle(frame, model, "appearance", "showTime", "时间", !syncing)
        if (frame.str("appearance", "layout") == "gallery") {
            SettingsChoice(frame, "appearance", "clockStyle", "时钟样式", !syncing && timeEnabled, onOpenPicker)
        }
        SettingsToggle(frame, model, "appearance", "showSeconds", "显示秒数", !syncing && timeEnabled)
        SettingsToggle(frame, model, "appearance", "showDate", "日期", !syncing)
        SettingsToggle(frame, model, "appearance", "showLunarDate", "显示农历", !syncing && dateEnabled)
        SettingsToggle(frame, model, "weather", "weatherEnabled", "天气", !syncing)
        val buttons = frame.list("buttons", "homeButtons")
        val hasQuickEntry = frame.fieldOptions("quickControlVisibility").isNotEmpty()
        QtRow("首页按钮", value = if (buttons.isEmpty()) "未添加" else "${buttons.size} 个按钮",
            last = !hasQuickEntry, onClick = { onOpenSheet("home-buttons") })
        SettingsChoice(frame, "buttons", "quickControlVisibility", "快捷控制按钮", !syncing, onOpenPicker, last = true)
    }
}

@Composable
private fun WallpaperCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit, showSupport: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val supported = frame.fieldMeta("topShelf")?.optJSONArray("supportedApps")
    val hasSupportedApps = (supported?.length() ?: 0) > 0
    val title = frame.fieldTitle("topShelf", "顶部内容预览")
    QtGroup {
        QtRow("切换方式", value = frame.optionLabel("wallpaper", "wallMode"), onClick = { go("personal-wallpaper") })
        if (frame.fieldMeta("topShelf") != null) {
            QtRow(title, onClick = if (hasSupportedApps) showSupport else null, trailing = {
                QtSwitch(frame.bool("appearance", "topShelf"), title, !syncing) {
                    model.bridgeApply("appearance", "topShelf", it)
                }
            })
        }
        SettingsToggle(frame, model, "dock", "globalGlass", "全局玻璃效果", !syncing)
        QtRow("首页背景", value = "${frame.optionLabel("appearance", "homeBlurMode")}  ${frame.int("appearance", "homeBlur")}%",
            last = true, onClick = { go("personal-home-background") })
    }
}

@Composable
private fun WallpaperSettings(
    frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit,
    openSheet: (String) -> Unit, onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val mode = frame.str("wallpaper", "wallMode")
    val daily = mode == "daily"
    val movie = daily && frame.str("wallpaper", "dailySource") == "movie-daily"
    val quote = frame.bool("appearance", "showHomeQuote")
    val movieInfo = frame.bool("appearance", "showMovieInfo")
    QtGroup {
        SettingsChoice(frame, "wallpaper", "wallMode", "切换方式", !syncing, onOpenPicker, refresh = true)
        QtRow("动态天气壁纸组件", onClick = { go("general-components") })
        if (mode == "fixed" || mode == "rotation") {
            QtRow("选择壁纸", value = frame.mediaName(frame.str("wallpaper", "wallpaper")),
                onClick = { go("personal-wallpaper-media") })
        }
        if (mode == "rotation" && (frame.fieldMeta("rotationSeconds") != null || frame.fieldMeta("rotation") != null)) {
            val seconds = frame.int("wallpaper", "rotationSeconds", frame.int("wallpaper", "rotation") * 60)
            val label = if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60} 分钟" else "$seconds 秒"
            QtRow("轮换间隔", value = label, enabled = !syncing && seconds > 0, onClick = { openSheet("rotation-interval") })
        }
        SettingsToggle(frame, model, "wallpaper", "wallSound", "背景声音", !syncing)
        if (daily) {
            SettingsChoice(frame, "wallpaper", "dailySource", "图片来源", !syncing, onOpenPicker, refresh = true)
            if (movie) SettingsToggle(frame, model, "appearance", "showMovieInfo", "显示影片信息", !syncing,
                reason = if (quote) "请先关闭每日格言" else null)
            QtRow("当前图片详情", value = frame.domain("wallpaper").optJSONObject("dailyWallpaper")?.optString("title"),
                onClick = { openSheet("daily-details") })
        }
        SettingsToggle(frame, model, "appearance", "showHomeQuote", "显示每日格言", !syncing, last = true,
            reason = if (movie && movieInfo) "请先关闭影片信息" else null)
    }
    if (mode == "weather") {
        QtGap()
        QtGroup {
            SettingsToggle(frame, model, "wallpaper", "dayNight", "随昼夜变化", !syncing)
            QtRow("天气位置", value = frame.str("weather", "city").takeIf(String::isNotBlank), onClick = { go("tv-weather-location") })
            QtRow("来源与服务", last = true, onClick = { go("tv-weather-sources") })
        }
    }
}

@Composable
private fun DockCategorySection(
    frame: TvBridgeFrame, model: AssistantViewModel,
    onOpenSheet: (String) -> Unit, onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtGroup {
        SettingsToggle(frame, model, "appearance", "homeApps", "首页应用区域", !syncing)
        SettingsChoice(frame, "appearance", "appNames", "首页应用名称", !syncing, onOpenPicker)
        SettingsChoice(frame, "appearance", "iconSize", "图标大小", !syncing, onOpenPicker)
        SettingsChoice(frame, "appearance", "iconShape", "图标外形", !syncing, onOpenPicker)
        SettingsChoice(frame, "dock", "dockLimit", "显示应用上限", !syncing, onOpenPicker)
        if (frame.fieldMeta("dockScale") != null) {
            QtRow("Dock 应用", value = "${frame.list("dock", "dockApps").size} 个应用", onClick = { onOpenSheet("dock-apps") })
            val maximum = dockScaleLimit(frame)
            if (maximum > 70) {
                BridgeRangeRow(frame.fieldTitle("dockScale", "Dock 栏大小"), model, "dock", "dockScale",
                    frame.int("dock", "dockScale", 100).coerceAtMost(maximum), 70, maximum, 5, "%")
            } else {
                QtRow(frame.fieldTitle("dockScale", "Dock 栏大小"), value = "70%")
            }
            SettingsToggle(frame, model, "dock", "dockMagnify", "聚焦放大", !syncing)
            if (frame.bool("dock", "dockMagnify")) {
                BridgeRangeRow(frame.fieldTitle("dockMagnification", "放大幅度"), model, "dock", "dockMagnification",
                    frame.int("dock", "dockMagnification", 120), 100, 160, 5, "%")
            }
            SettingsToggle(frame, model, "dock", "dockBackground", "Dock 背景", !syncing, last = true)
        }
    }
}

private fun dockScaleLimit(frame: TvBridgeFrame): Int {
    val visible = frame.homeApps().filterNot { it.optBoolean("hidden") || it.optBoolean("disabled") || it.optBoolean("removed") }
        .map { it.optString("id") }.toSet()
    val count = frame.list("dock", "dockApps").count(visible::contains).coerceAtMost(frame.int("dock", "dockLimit", 5))
    if (count < 1) return 130
    val aspect = if (frame.str("appearance", "iconShape", "rectangle") == "rectangle") 16.0 / 9 else 1.0
    val capacity = (864 - 2 * 16.75 - 8 * (count - 1)) / count
    val base = when (frame.str("appearance", "iconSize")) {
        "small" -> 112
        "large" -> 168
        else -> 144
    } * minOf(1.0, capacity / 144)
    val names = frame.str("appearance", "appNames")
    val heightLimit = (540 - 32.4 - (if (names == "top-left") 344 else 280) - 2 * 16.75 -
        (if (names == "below") 25.6 else 0.0)) * aspect
    return (5 * kotlin.math.floor((minOf(capacity, heightLimit) / base * 100 + .001) / 5)).toInt().coerceIn(70, 130)
}

@Composable
private fun SecondScreenCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtGroup {
        SettingsToggle(frame, model, "appearance", "secondNames", "第二屏应用名称", !syncing)
        QtRow("第二屏背景", value = "模糊 ${frame.int("appearance", "secondBlur")}%  亮度 ${frame.int("appearance", "secondBrightness")}%",
            last = true, onClick = { go("personal-second-background") })
    }
}

@Composable
private fun BackgroundSettings(
    frame: TvBridgeFrame, model: AssistantViewModel, second: Boolean,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val prefix = if (second) "second" else "home"
    QtGroup {
        if (!second) SettingsChoice(frame, "appearance", "homeBlurMode", "首页模糊方式", !syncing, onOpenPicker)
        BridgeRangeRow("模糊度", model, "appearance", "${prefix}Blur", frame.int("appearance", "${prefix}Blur"), 0, 100, 5, "%")
        BridgeRangeRow("亮度", model, "appearance", "${prefix}Brightness", frame.int("appearance", "${prefix}Brightness", 100), 20, 100, 5, "%")
        BridgeRangeRow("淡入时间", model, "appearance", "${prefix}Fade", frame.int("appearance", "${prefix}Fade", 600),
            0, 1200, 100, "秒", last = true, divisor = 1000)
    }
}

@Composable
private fun ScreensaverCategorySection(
    frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit, pickWall: () -> Unit,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val mode = frame.str("screensaver", "saverContent", "follow")
    val digital = mode == "clock"
    val flip = mode == "flip-clock"
    val analog = digital && frame.bool("screensaver", "saverAnalogClock")
    val largeDate = digital && !analog && frame.str("screensaver", "saverDigitalLayout") == "large-date"
    val calendar = digital && frame.bool("screensaver", "saverCalendar")
    val composed = analog || largeDate || calendar
    QtGroup {
        SettingsChoice(frame, "screensaver", "idle", "闲置等待时间", !syncing, onOpenPicker)
        SettingsToggle(frame, model, "screensaver", "saverDoubleOk", "双击 OK 进屏保", !syncing)
        SettingsChoice(frame, "screensaver", "saverContent", "屏保内容", !syncing, onOpenPicker)
        if (digital) {
            SettingsToggle(frame, model, "screensaver", "saverAnalogClock", "模拟时钟", !syncing)
            if (analog) SettingsChoice(frame, "screensaver", "saverAnalogStyle", "表盘样式", !syncing, onOpenPicker)
            else SettingsChoice(frame, "screensaver", "saverDigitalLayout", "数字排版", !syncing, onOpenPicker)
            SettingsToggle(frame, model, "screensaver", "saverCalendar", "日历", !syncing)
            if (calendar || largeDate) SettingsToggle(frame, model, "screensaver", "saverLunarDate", "显示农历", !syncing)
            if (!largeDate) SettingsToggle(frame, model, "screensaver", "saverSeconds", "显示秒", !syncing)
        }
        if (flip) {
            SettingsToggle(frame, model, "screensaver", "saverFlipSeconds", "显示秒", !syncing)
            SettingsToggle(frame, model, "screensaver", "saverFlipSound", "翻页声音", !syncing)
        }
        when (mode) {
            "custom" -> {
                val id = frame.str("screensaver", "saverMedia")
                QtRow("屏保素材", value = if (id == "blank") "空白背景" else frame.mediaName(id),
                    onClick = { go("personal-saver-media") })
            }
            "movie-wall" -> QtRow("电影海报来源", value = frame.movieWallSummary(), onClick = { go("personal-moviewall") })
            "wall" -> {
                val wall = frame.previewWall(false)
                val (columns, rows) = wall.grid()
                QtRow("壁纸素材", value = if (wall.ids.isEmpty()) "上传静态壁纸" else "${wall.ids.size} 张  $columns × $rows",
                    enabled = !syncing, onClick = pickWall)
            }
        }
        val showClock = frame.bool("screensaver", "saverClock")
        val showWeather = frame.bool("screensaver", "saverWeather")
        if (!digital && !flip) SettingsToggle(frame, model, "screensaver", "saverClock", "显示时钟", !syncing)
        if (!flip && !composed && (showClock || digital)) {
            SettingsChoice(frame, "screensaver", "saverClockPosition", "时钟位置", !syncing, onOpenPicker)
        }
        SettingsToggle(frame, model, "screensaver", "saverWeather", "显示天气", !syncing)
        if (showWeather) SettingsChoice(frame, "screensaver", "saverWeatherPosition", "天气位置", !syncing, onOpenPicker)
        if (frame.fieldDisabledReason("saverSound") == null) {
            SettingsToggle(frame, model, "screensaver", "saverSound", "屏保声音", !syncing, last = digital)
        }
        if (!digital) SettingsToggle(frame, model, "appearance", "showScreensaverQuote", "显示每日格言", !syncing, last = true)
    }
    if (frame.metadata.optJSONObject("actions")?.optBoolean("quick.run") == true) {
        QtGap()
        QtButton("电视预览", enabled = !syncing) { model.bridgeApply("quick", "run", "screensaver") }
    }
}

private fun TvBridgeFrame.mediaName(id: String) = wallpapers().firstOrNull { it.optString("id") == id }?.optString("name")

internal fun TvBridgeFrame.fieldTitle(key: String, fallback: String): String =
    fieldMeta(key)?.optString("title")?.takeIf(String::isNotBlank) ?: fallback

private fun TvBridgeFrame.optionLabel(domain: String, field: String): String {
    val value = value(domain, field)
    return fieldOptions(field).firstOrNull { it.first == value }?.second ?: value?.toString().orEmpty()
}

@Composable
private fun SettingsToggle(
    frame: TvBridgeFrame, model: AssistantViewModel, domain: String, field: String, fallback: String,
    enabled: Boolean, last: Boolean = false, reason: String? = null,
) {
    if (frame.fieldMeta(field) == null || frame.value(domain, field) == null) return
    BridgeToggle(frame.fieldTitle(field, fallback), frame.bool(domain, field), enabled, last,
        disabledReason = frame.fieldDisabledReason(field) ?: reason) { model.bridgeApply(domain, field, it) }
}

@Composable
private fun SettingsChoice(
    frame: TvBridgeFrame, domain: String, field: String, fallback: String,
    enabled: Boolean, open: (String, String, String, Boolean) -> Unit, last: Boolean = false, refresh: Boolean = false,
) {
    if (frame.fieldOptions(field).isEmpty()) return
    val title = frame.fieldTitle(field, fallback)
    FieldPickerRow(frame, field, domain, title, enabled, last) { open(title, field, domain, refresh) }
}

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
                                    draft = null
                                }) { next ->
                                    if (next != (draft ?: localVal)) {
                                        draft = next
                                        model.bridgeAdjust(meta.domain, meta.field, next)
                                    }
                                }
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
    frame: TvBridgeFrame, model: AssistantViewModel,
    onOpenPicker: (String, String, String, Boolean) -> Unit,
) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtGroup {
        SettingsToggle(frame, model, "feedback", "keySounds", "按键音", !syncing)
        SettingsChoice(frame, "feedback", "keySoundTheme", "按键音色", !syncing, onOpenPicker, last = true)
    }
}

@Composable
private fun Greeting211Subpage(frame: TvBridgeFrame, model: AssistantViewModel, onPickAvatar: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    var editGreeting by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable(frame.str("greeting", "greeting")) { mutableStateOf(frame.str("greeting", "greeting")) }
    QtGroup {
        SettingsToggle(frame, model, "greeting", "showGreeting", "问候语", !syncing)
        SettingsToggle(frame, model, "greeting", "showAvatar", "显示头像", !syncing)
        QtRow("头像", value = if (frame.str("greeting", "avatar").isBlank()) "未设置" else "已设置",
            enabled = !syncing, onClick = onPickAvatar)
        QtRow("问候语内容", value = frame.str("greeting", "greeting").takeIf(String::isNotBlank),
            last = true, enabled = !syncing, onClick = { editGreeting = true })
    }
    if (editGreeting) QtSheet("问候语", "", { editGreeting = false }) {
        QtField(
            "问候语内容", text, { text = it.take(80) }, "输入自定义问候语",
            supportingText = "留空时按时段自动问候",
        )
        QtGap()
        QtButton("保存", enabled = !syncing) {
            model.bridgeApply("greeting", "greeting", text.trim()) { editGreeting = false }
        }
    }
}

@Composable
private fun HomeButtonsSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val ids = frame.list("buttons", "homeButtons")
    val catalog = frame.homeButtonCatalog()
    val available = catalog.filter { it.optString("id") !in ids }
    var replacement by remember { mutableStateOf<String?>(null) }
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
                            if (available.isNotEmpty()) Text("替换", fontSize = QtType.Caption.fontSize,
                                color = LocalPrototypeColors.current.accent, modifier = Modifier.clickable(enabled = !syncing) { replacement = id })
                            Text("移除", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.danger, modifier = Modifier.clickable(enabled = !syncing) {
                                model.bridgeApply("buttons", "homeButtons", JSONArray(ids.filter { it != id }))
                            })
                        }
                    })
                }
            }
            QtGap()
        }
        val currentReplacement = replacement?.takeIf(ids::contains)
        if ((ids.size < 3 || currentReplacement != null) && available.isNotEmpty()) {
            QtSection(if (currentReplacement == null) "添加首页按钮" else "替换首页按钮")
            QtGap(QtSpacing.Text)
            QtGroup {
                available.forEachIndexed { idx, item ->
                    val id = item.optString("id")
                    QtRow(item.optString("title", id), icon = Glyph.Plus, last = idx == available.lastIndex, enabled = !syncing, onClick = {
                        val next = if (currentReplacement == null) ids + id
                            else ids.map { existing -> if (existing == currentReplacement) id else existing }
                        model.bridgeApply("buttons", "homeButtons", JSONArray(next)) { replacement = null }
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
    QtSheet("Dock 应用", "${dockIds.size} / $limit", close) {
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
                            Text("移除", fontSize = QtType.Caption.fontSize, color = LocalPrototypeColors.current.danger, modifier = Modifier.clickable(enabled = !syncing) {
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
            QtSection("添加 Dock 应用"); QtGap(QtSpacing.Text)
            QtGroup {
                available.forEachIndexed { idx, app ->
                    val id = app.optString("id")
                    QtRow(app.optString("name", id), icon = Glyph.Plus, last = idx == available.lastIndex, enabled = !syncing, onClick = {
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
                    model.bridgeApply("quick", "reset", true, fullRefresh = true) { close() }
                }
            }
        }
    }
}

@Composable
private fun DailyWallpaperSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val info = frame.domain("wallpaper").optJSONObject("dailyWallpaper") ?: frame.metadata.optJSONObject("dailyWallpaper") ?: JSONObject()
    QtSheet("当前图片详情", info.optString("copyright", ""), close) {
        info.optString("title").takeIf(String::isNotBlank)?.let { title ->
            Text(title, color = LocalPrototypeColors.current.ink, fontWeight = FontWeight.SemiBold)
            QtGap(QtSpacing.Related)
        }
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
    divisor: Int = 1,
) {
    val c = LocalPrototypeColors.current
    val bridge = model.state.collectAsState().value.tvBridge
    var draft by remember(bridge.session, domain, field) { mutableStateOf<Int?>(null) }
    val local = draft ?: bridge.pendingAdjustments[domain to field] ?: value
    val display = if (divisor == 1 || local % divisor == 0) (local / divisor).toString() else (local.toDouble() / divisor).toString()
    Column {
        Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
            Row {
                Text(title, Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight)
                Text("$display$unit", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            }
            QtGap(QtSpacing.Text)
            QtRangeSlider(title, local.coerceIn(min, max), min, max, step, onChangeFinished = {
                draft = null
            }) { next ->
                    if (next != (draft ?: local)) {
                        draft = next
                        model.bridgeAdjust(domain, field, next)
                    }
                }
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = QtSpacing.Content).height(0.5.dp).background(c.line))
    }
}
