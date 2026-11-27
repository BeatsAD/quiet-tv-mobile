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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

private val quickRanges = setOf("brightness", "volume", "homeBlur", "dockScale", "dockMagnification")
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
    fallback: @Composable BoxScope.() -> Unit = { QtIcon(Glyph.Image, color = Color.White) },
) {
    val token = model.state.collectAsState().value.tvBridge.session?.token.orEmpty()
    val bitmap by produceState<android.graphics.Bitmap?>(null, path, token) {
        value = null
        if (path.isNotBlank() && token.isNotBlank()) {
            val bytes = model.bridgeFetchImage(path)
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

    val previewTab = when (category) {
        "saver" -> "saver"
        "second" -> "second"
        "quick" -> "quick"
        else -> "home"
    }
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

    val showPinnedPreview = bridge.connected && frame != null && (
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
            if (showPinnedPreview && frame != null) {
                QtGap(QtSpacing.Text)
                LiveTvPreviewCard(frame, model, previewTab)
                if (route == "personal") {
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
                    if (opts.isEmpty()) return
                    val cur = frame.value(domain, key)?.toString().orEmpty()
                    picker = PickerRequest(title, opts, cur) { chosen ->
                        model.bridgeApply(domain, key, chosen, fullRefresh = fullRefresh)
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
private fun LiveTvPreviewCard(frame: TvBridgeFrame, model: AssistantViewModel, tab: String) {
    val c = LocalPrototypeColors.current
    var clock by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); clock = Date() } }
    val layout = frame.str("appearance", "layout", "classic")
    val blur = if (tab == "saver") 0 else if (tab == "second") frame.int("appearance", "secondBlur", 35) else frame.int("appearance", "homeBlur", 0)
    val brightness = if (tab == "saver") 100 else if (tab == "second") frame.int("appearance", "secondBrightness", 80) else frame.int("appearance", "homeBrightness", 100)
    val wallId = if (tab == "saver") frame.str("screensaver", "saverMedia", frame.str("wallpaper", "wallpaper")) else frame.str("wallpaper", "wallpaper")
    val previewPath = remember(wallId, frame.str("wallpaper", "previewKey")) {
        if (wallId.isBlank() || wallId == "default") "/wallpaper/__current-background"
        else "/wallpaper/${URLEncoder.encode(wallId, "UTF-8")}"
    }
    val weatherInfo = frame.domain("weatherInfo")
    val weatherBadge = weatherInfo.optString("weatherText", "").ifBlank {
        val temp = weatherInfo.optString("temperature", "")
        if (temp.isNotBlank()) "${weatherInfo.optString("condition")} $temp".trim() else ""
    }
    val modeBadge = when (tab) {
        "second" -> "第二屏预览"
        "saver" -> "屏保预览"
        "quick" -> ""
        else -> "首屏预览"
    }

    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(16f / 9)
            .clip(RoundedCornerShape(14.dp))
            .border(0.5.dp, c.line, RoundedCornerShape(14.dp))
            .background(TvPreviewColors.Night),
    ) {
        val w = maxWidth; val h = maxHeight
        BridgeImage(previewPath, model, Modifier.fillMaxSize().blur((blur / 8f).dp), fallback = {})
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = ((100 - brightness) / 100f).coerceIn(0f, 0.85f))))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.56f)))))

        if (tab == "quick") {
            QuickControlPanelPreview(frame, Modifier.fillMaxSize().padding(8.dp))
        } else if (tab == "saver") {
            val saverMode = frame.str("screensaver", "saverContent", "follow")
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                if (frame.bool("screensaver", "saverClock", true) || saverMode in setOf("clock", "flip")) {
                    val fmt = if (frame.bool("screensaver", "saverSeconds") || frame.bool("screensaver", "saverFlipSeconds")) "HH:mm:ss" else "HH:mm"
                    Text(SimpleDateFormat(fmt, Locale.CHINA).format(clock), fontSize = QtType.LargeTitle.fontSize, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                if (frame.bool("screensaver", "saverLunarDate")) {
                    val lunar = frame.metadata.optJSONObject("saverLunar")?.optString("text").orEmpty()
                    if (lunar.isNotBlank()) Text(lunar, fontSize = QtType.Caption.fontSize, color = TvPreviewColors.Text)
                }
                if (frame.bool("screensaver", "saverWeather") && weatherBadge.isNotBlank()) {
                    Text(weatherBadge, fontSize = QtType.Caption.fontSize, color = Color.White)
                }
            }
        } else if (tab == "second") {
            val names = frame.homeApps().take(8).map { it.optString("name", "应用") }
            Column(Modifier.fillMaxSize().padding(horizontal = w * 0.1f, vertical = h * 0.12f), verticalArrangement = Arrangement.SpaceAround) {
                repeat(2) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        repeat(4) { col ->
                            val idx = row * 4 + col
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                                Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.33f)))
                                if (frame.bool("appearance", "secondNames", true)) {
                                    Text(names.getOrElse(idx) { "应用 ${idx + 1}" }, fontSize = QtType.Caption.fontSize, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val gallery = layout == "gallery"
            Column(
                Modifier.align(if (gallery) Alignment.TopCenter else Alignment.TopStart)
                    .padding(top = h * 0.1f, start = if (gallery) 0.dp else w * 0.06f),
                horizontalAlignment = if (gallery) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
            ) {
                if (frame.bool("greeting", "showGreeting", true)) {
                    val gText = frame.str("greeting", "greeting").ifBlank { frame.str("greeting", "automaticGreeting", "欢迎回家") }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                        val avatar = frame.str("greeting", "avatar")
                        if (frame.bool("greeting", "showAvatar") && avatar.isNotBlank()) {
                            BridgeImage("/$avatar", model, Modifier.size(18.dp).clip(CircleShape))
                        }
                        Text(gText, color = Color.White, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (frame.bool("appearance", "showTime", true)) {
                    val fmt = if (frame.bool("appearance", "showSeconds")) "HH:mm:ss" else "HH:mm"
                    Text(SimpleDateFormat(fmt, Locale.CHINA).format(clock), color = Color.White, fontSize = QtType.Title2.fontSize, fontWeight = FontWeight.SemiBold)
                }
                if (frame.bool("appearance", "showDate", true)) {
                    val lunar = if (frame.bool("appearance", "showLunarDate")) "  ${frame.str("appearance", "lunarDate")}" else ""
                    Text(SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(clock) + lunar, color = Color.White.copy(alpha = 0.9f), fontSize = QtType.Caption.fontSize)
                }
                if (frame.bool("appearance", "showHomeQuote")) {
                    val quote = frame.str("appearance", "dailyQuote")
                    if (quote.isNotBlank()) Text(quote, color = Color.White.copy(alpha = 0.8f), fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = w * 0.7f))
                }
            }
            if (frame.bool("weather", "weatherEnabled", true) && weatherBadge.isNotBlank()) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(QtSpacing.Text)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
                ) {
                    Text(weatherBadge, fontSize = QtType.Caption.fontSize, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (frame.bool("appearance", "homeApps", true)) {
                val dockIds = frame.list("dock", "dockApps")
                val appMap = frame.homeApps().associateBy { it.optString("id") }
                val shown = dockIds.take(minOf(frame.int("dock", "dockLimit", 5), 6)).map { id ->
                    val app = appMap[id]
                    (app?.optString("name") ?: id.substringAfterLast('.')) to (app?.optString("cover").orEmpty().ifBlank { app?.optString("icon").orEmpty() })
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = h * 0.08f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (frame.bool("dock", "dockBackground", true)) TvPreviewColors.Surface.copy(alpha = .4f) else Color.Transparent)
                        .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Inline),
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                ) {
                    val items = if (shown.isNotEmpty()) shown else listOf("应用 1" to "", "应用 2" to "", "应用 3" to "", "应用 4" to "")
                    items.forEach { (name, iconPath) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(40.dp)) {
                            if (iconPath.isNotBlank()) {
                                BridgeImage(iconPath, model, Modifier.size(34.dp, 22.dp).clip(RoundedCornerShape(5.dp)), fallback = {
                                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.33f)))
                                })
                            } else {
                                Box(Modifier.size(34.dp, 22.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.33f)))
                            }
                            if (frame.str("appearance", "appNames", "below") != "hidden") {
                                Text(name, color = Color.White, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (modeBadge.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(QtSpacing.Text)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
            ) {
                Text(modeBadge, fontSize = QtType.Caption.fontSize, color = Color.White.copy(alpha = 0.9f))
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

private fun quickShortTitle(id: String, full: String): String = when (id) {
    "desktopSettings" -> "桌面设置"
    "network" -> "网络"
    "screensaver" -> "屏保"
    "wallpaper" -> "壁纸"
    "mute" -> "壁纸声"
    "saverSound" -> "屏保声"
    "transfer" -> "传文件"
    "systemSettings" -> "原设置"
    "apps" -> "应用"
    else -> full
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
private fun QuickControlPanelPreview(frame: TvBridgeFrame, modifier: Modifier = Modifier) {
    val current = frame.list("quick", "quickControls")
    val catalog = frame.quickCatalog().associateBy { it.optString("id") }
    val buttons = current.filter { it !in quickRanges }.let { list ->
        if ("desktopSettings" in list) list else listOf("desktopSettings") + list
    }.take(9)
    val normalCount = buttons.count { it != "desktopSettings" }
    val ranges = current.filter { it in quickRanges }.take(2)

    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(TvPreviewColors.QuickPanelTop, TvPreviewColors.QuickPanelBottom)))
            .border(0.75.dp, TvPreviewColors.QuickBorder, RoundedCornerShape(12.dp))
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1.36f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (r in 0 until 3) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 3) {
                        val id = buttons.getOrNull(r * 3 + col)
                        if (id == null) {
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(TvPreviewColors.QuickCardEmpty).border(0.5.dp, TvPreviewColors.QuickBorder, RoundedCornerShape(7.dp)))
                        } else {
                            val active = quickSoundState(frame, id) == true
                            val title = quickShortTitle(id, catalog[id]?.optString("title") ?: id)
                            val fg = if (active) TvPreviewColors.QuickCardActiveInk else Color.White
                            Column(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp))
                                    .background(if (active) TvPreviewColors.QuickCardActive else TvPreviewColors.QuickCardIdle)
                                    .padding(horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                            ) {
                                QtIcon(quickGlyphFor(id), color = fg, size = 13.dp)
                                Text(title, color = fg, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("快捷控制", color = Color.White, fontSize = QtType.Caption.fontSize, fontWeight = FontWeight.Bold)
                Text("$normalCount/8", color = TvPreviewColors.ScreenMuted, fontSize = QtType.Caption.fontSize)
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (ranges.isEmpty()) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(0.5.dp, TvPreviewColors.QuickBorder, RoundedCornerShape(8.dp)).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text("未添加调节项", color = TvPreviewColors.ScreenMuted, fontSize = QtType.Caption.fontSize)
                    }
                } else {
                    ranges.forEach { rid ->
                        val meta = quickRangeMeta(frame, rid)
                        val fraction = if (meta.available && meta.max > meta.min) ((meta.value - meta.min).toFloat() / (meta.max - meta.min)).coerceIn(0f, 1f) else 0f
                        val label = if (!meta.available) (if (rid == "volume") "系统控制" else "未开启")
                        else if (rid == "volume") "${(fraction * 100).toInt()}%" else "${meta.value}${meta.unit}"
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(TvPreviewColors.QuickCardIdle).padding(horizontal = 7.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(meta.title, color = Color.White, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(label, color = TvPreviewColors.Text, fontSize = QtType.Caption.fontSize)
                            }
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(TvPreviewColors.QuickBorder)) {
                                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(Color.White))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("手机设置", color = TvPreviewColors.ScreenMuted, fontSize = QtType.Caption.fontSize)
                Text("实时预览", color = TvPreviewColors.ScreenMuted, fontSize = QtType.Caption.fontSize)
            }
        }
    }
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
            if (frame.fieldOptions("clockStyle").isNotEmpty()) {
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
    val syncing = model.state.collectAsState().value.tvBridge.syncing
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
            val sec = frame.int("wallpaper", "rotationSeconds", 300)
            val presets = listOf<Pair<Any, String>>(60 to "1 分钟", 300 to "5 分钟", 900 to "15 分钟", 1800 to "30 分钟", 3600 to "1 小时")
            val curLabel = presets.firstOrNull { it.first == sec }?.second ?: "$sec 秒"
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("轮换间隔", value = curLabel, last = true, enabled = !syncing, onClick = {
                    onOpenCustomPicker(PickerRequest("轮换间隔", presets, sec.toString()) { chosen ->
                        model.bridgeApply("wallpaper", "rotationSeconds", chosen)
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
                Column(
                    Modifier.width(148.dp).clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .border(2.dp, if (selected) c.accent else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable(enabled = !syncing) { model.bridgeApply("wallpaper", "wallpaper", id, fullRefresh = true) }
                        .padding(QtSpacing.Text),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).clip(RoundedCornerShape(8.dp))) {
                        BridgeImage("/wallpaper/${URLEncoder.encode(id, "UTF-8")}", model, Modifier.fillMaxSize())
                        if (selected) QtIcon(Glyph.Success, Modifier.align(Alignment.BottomEnd).padding(QtSpacing.Inline), Color.White, 18.dp)
                    }
                    Text(name, fontSize = QtType.Footnote.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.ink, modifier = Modifier.padding(top = QtSpacing.Inline))
                    Row(Modifier.fillMaxWidth().padding(top = QtSpacing.Inline), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        if (canRename) Text("改名", fontSize = QtType.Caption.fontSize, color = c.accent, modifier = Modifier.clickable { onRenameMedia(id, name) })
                        if (canDelete) Text("删除", fontSize = QtType.Caption.fontSize, color = c.danger, modifier = Modifier.clickable { model.bridgeApply("wallpaper", "delete", id, fullRefresh = true) })
                        if (!canRename && !canDelete) Text(if (w.optBoolean("video")) "视频" else "内置", fontSize = QtType.Caption.fontSize, color = c.muted)
                    }
                }
            }
        }
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) { QtButton("上传图片", secondary = true, enabled = !syncing) { onPickWallpaper("image/*", "") } }
        Box(Modifier.weight(1f)) { QtButton("上传视频", secondary = true, enabled = !syncing) { onPickWallpaper("video/*", "") } }
    }
    if (frame.bool("wallpaper", "wallVideo")) {
        QtGap(QtSpacing.Related)
        QtGroup { BridgeToggle("动态壁纸声音", frame.bool("wallpaper", "wallSound"), !syncing, last = true) { model.bridgeApply("wallpaper", "wallSound", it) } }
    }

    QtGap(QtSpacing.Section); QtSection("背景效果"); QtGap(QtSpacing.Text)
    QtGroup {
        if (frame.fieldOptions("homeBlurMode").isNotEmpty()) {
            FieldPickerRow(frame, "homeBlurMode", "appearance", "模糊方式", !syncing) {
                onOpenPicker("模糊方式", "homeBlurMode", "appearance", false)
            }
        }
        BridgeRangeRow("背景模糊", frame.int("appearance", "homeBlur", 0), 0, 100, 5, "%") { model.bridgeApply("appearance", "homeBlur", it) }
        BridgeRangeRow("背景明暗", frame.int("appearance", "homeBrightness", 100), 20, 100, 5, "%") { model.bridgeApply("appearance", "homeBrightness", it) }
        BridgeRangeRow("淡入时间", frame.int("appearance", "homeFade", 600), 0, 1200, 100, "ms", last = true) { model.bridgeApply("appearance", "homeFade", it) }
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
            BridgeRangeRow("应用上限", frame.int("dock", "dockLimit", 5), 5, 12, 1, " 个") { model.bridgeApply("dock", "dockLimit", it) }
            BridgeRangeRow("Dock 缩放", frame.int("dock", "dockScale", 100), 70, 130, 5, "%", last = !magnify) { model.bridgeApply("dock", "dockScale", it) }
            if (magnify) {
                BridgeRangeRow("放大倍率", frame.int("dock", "dockMagnification", 120), 100, 160, 5, "%", last = true) { model.bridgeApply("dock", "dockMagnification", it) }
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
        BridgeRangeRow("背景模糊", frame.int("appearance", "secondBlur", 35), 0, 100, 5, "%") { model.bridgeApply("appearance", "secondBlur", it) }
        BridgeRangeRow("背景明暗", frame.int("appearance", "secondBrightness", 80), 20, 100, 5, "%") { model.bridgeApply("appearance", "secondBrightness", it) }
        BridgeRangeRow("淡入时间", frame.int("appearance", "secondFade", 600), 0, 1200, 100, "ms", last = true) { model.bridgeApply("appearance", "secondFade", it) }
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
        } else if (saverMode == "flip") {
            BridgeToggle("翻页显示秒", frame.bool("screensaver", "saverFlipSeconds"), !syncing) { model.bridgeApply("screensaver", "saverFlipSeconds", it) }
            BridgeToggle("翻页声音", frame.bool("screensaver", "saverFlipSound"), !syncing, last = true) { model.bridgeApply("screensaver", "saverFlipSound", it) }
        } else {
            BridgeToggle("视频声音", frame.bool("screensaver", "saverSound"), !syncing, last = true) { model.bridgeApply("screensaver", "saverSound", it) }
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
    val syncing = model.state.collectAsState().value.tvBridge.syncing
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
            val statusLabel = when {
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
                            Text(statusLabel, color = if (sound == true) c.good else c.muted, fontSize = QtType.Caption.fontSize, fontWeight = FontWeight.Medium)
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
            var localVal by remember(id, meta.value) { mutableIntStateOf(meta.value) }
            LaunchedEffect(localVal) {
                if (meta.available && localVal != meta.value) {
                    delay(180)
                    model.bridgeApply(meta.domain, meta.field, localVal)
                }
            }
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
                                QtRangeSlider(meta.title, localVal, meta.min, meta.max, meta.step) { localVal = it }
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
        BridgeToggle("头像", frame.bool("greeting", "showAvatar"), !syncing, last = true) { model.bridgeApply("greeting", "showAvatar", it) }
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
        BridgeImage("/wallpaper/daily", model, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(10.dp)))
        val desc = info.optString("description", info.optString("summary", ""))
        if (desc.isNotBlank()) { QtGap(QtSpacing.Related); Text(desc, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = LocalPrototypeColors.current.muted) }
        QtGap()
        QtButton("换下一张") { model.bridgeApply("wallpaper", "dailyRefresh", true, fullRefresh = true); close() }
    }
}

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
    QtRow(title = title, value = currentTitle, last = last, enabled = enabled, onClick = onClick)
}

@Composable
private fun BridgeToggle(title: String, checked: Boolean, enabled: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) {
    QtRow(title, last = last, trailing = { QtSwitch(checked, title, enabled, onChange) })
}

@Composable
private fun BridgeRangeRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    last: Boolean = false,
    onCommit: (Int) -> Unit,
) {
    val c = LocalPrototypeColors.current
    var local by remember(value) { mutableIntStateOf(value) }
    LaunchedEffect(local) {
        if (local != value) {
            delay(180)
            onCommit(local)
        }
    }
    Column {
        Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
            Row {
                Text(title, Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight)
                Text("$local$unit", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            }
            QtGap(QtSpacing.Text)
            QtRangeSlider(title, local, min, max, step) { local = it }
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = QtSpacing.Content).height(0.5.dp).background(c.line))
    }
}
