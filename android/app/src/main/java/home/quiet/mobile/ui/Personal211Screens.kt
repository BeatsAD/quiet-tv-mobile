package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    "home" to "桌面显示",
    "wallpaper" to "壁纸",
    "dock" to "菜单栏",
    "second" to "第二屏",
    "saver" to "屏保",
    "quick" to "快捷控制",
    "icons" to "图标与反馈",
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
        value = if (path.isBlank() || token.isBlank()) null else {
            val bytes = model.bridgeFetchImage(path)
            if (bytes != null) withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() }
            else null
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
    var previewTab by rememberSaveable { mutableStateOf("home") }
    var uploadKind by rememberSaveable { mutableStateOf("wallpaper") }
    var uploadTarget by rememberSaveable { mutableStateOf("") }
    var subSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var renameTargetId by rememberSaveable { mutableStateOf("") }
    var renameOriginal by rememberSaveable { mutableStateOf("") }
    var renameDraft by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(category) {
        previewTab = when (category) {
            "saver" -> "saver"
            "second" -> "second"
            in setOf("home", "wallpaper", "dock", "quick", "icons") -> "home"
            else -> previewTab
        }
    }

    // Auto-connect ADB bridge when device is connected and bridge is idle.
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    // Lightweight polling while viewing personalization with active bridge.
    LaunchedEffect(state.device?.key, bridge.connected, route) {
        if (bridge.connected && route.startsWith("personal")) {
            while (true) {
                delay(4000)
                if (!model.state.value.tvBridge.syncing) model.refreshTvBridge(full = false)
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
            route in setOf("personal-greeting", "personal-moviewall", "personal-icons")
        )

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content).padding(top = QtSpacing.Related)) {
            if (route == "personal") {
                CurrentTelevision(state, manage)
                Row(
                    Modifier.fillMaxWidth().padding(top = QtSpacing.Inline),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "桌面",
                        Modifier.weight(1f),
                        color = c.ink,
                        fontSize = if (showPinnedPreview) QtType.Title2.fontSize else QtType.LargeTitle.fontSize,
                        lineHeight = if (showPinnedPreview) QtType.Title2.lineHeight else QtType.LargeTitle.lineHeight,
                        fontWeight = FontWeight.Bold,
                    )
                    if (bridge.connected && frame != null) {
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !bridge.syncing, role = Role.Button) { model.refreshTvBridge(full = true) }
                                .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
                        ) {
                            QtIcon(Glyph.Refresh, color = c.accent, size = 16.dp)
                            Text(if (bridge.syncing) "刷新中" else "刷新", color = c.accent, fontSize = QtType.Footnote.fontSize)
                        }
                    }
                }
            }
            if (showPinnedPreview && frame != null) {
                QtGap(QtSpacing.Text)
                LiveTvPreviewCard(frame, model, previewTab) { previewTab = it }
                if (route == "personal") {
                    QtGap(QtSpacing.Text)
                    val tabs = personalCategories + ("more" to "更多")
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = QtSpacing.Text),
                        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                    ) {
                        tabs.forEach { (id, label) ->
                            val active = activeCategory == id
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp))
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

        Column(
            Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(LocalPageScroll.current ?: rememberScrollState())
                .padding(horizontal = QtSpacing.Content)
                .padding(top = QtSpacing.Related, bottom = QtSpacing.Block),
        ) {
            if (state.device == null) {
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

            @Composable
            fun renderCategory(target: String) {
                when (target) {
                    "home" -> HomeCategorySection(frame, model, go) { subSheet = it }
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
                    )
                    "dock" -> DockCategorySection(frame, model) { subSheet = it }
                    "second" -> SecondScreenCategorySection(frame, model)
                    "saver" -> ScreensaverCategorySection(frame, model) { mime ->
                        uploadKind = "wallpaper"; uploadTarget = "screensaver"
                        filePicker.launch(arrayOf(mime))
                    }
                    "quick" -> QuickControlCategorySection(frame, model) { subSheet = it }
                    "icons" -> IconsAndFeedbackSection(frame, model, go)
                    "more" -> {
                        QtGroup {
                            QtRow("儿童模式", value = if (frame.bool("child", "childEnabled")) "已开启" else null,
                                icon = Glyph.Lock, onClick = { go("personal-child") })
                            QtRow("天气", icon = Glyph.Sun, onClick = { go("tv-weather") })
                            QtRow("信号源与开机", icon = Glyph.Tv, onClick = { go("tv-inputs") })
                            QtRow("备忘录", icon = Glyph.Record, last = true, onClick = { go("tv-memos") })
                        }
                    }
                }
            }

            when (route) {
                "personal" -> renderCategory(activeCategory)
                in personalCategories.map { "personal-section-${it.first}" } -> renderCategory(category)
                "personal-greeting" -> Greeting211Subpage(frame, model, back) {
                    uploadKind = "avatar"; uploadTarget = ""; filePicker.launch(arrayOf("image/*"))
                }
                "personal-moviewall" -> MovieWall211Subpage(frame, model)
                "personal-icons" -> IconLibrary211Subpage(frame, model) { pkg ->
                    uploadKind = "icon"; uploadTarget = pkg; filePicker.launch(arrayOf("image/*"))
                }
                else -> {
                    QtNotice("已切换到统一桌面设置。")
                    QtButton("返回桌面") { go("personal") }
                }
            }

            state.error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
        }
    }

    // Sub-sheets for Dock apps, Home buttons, Quick controls, Media rename
    if (frame != null) when (subSheet) {
        "home-buttons" -> HomeButtonsSheet(frame, model) { subSheet = null }
        "dock-apps" -> DockAppsSheet(frame, model) { subSheet = null }
        "quick-picker", "quick-range" -> QuickPickerSheet(frame, model, subSheet == "quick-range") { subSheet = null }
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
private fun LiveTvPreviewCard(frame: TvBridgeFrame, model: AssistantViewModel, tab: String, onTab: (String) -> Unit) {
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
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Inline), verticalAlignment = Alignment.CenterVertically) {
            listOf("home" to "桌面显示", "second" to "第二屏", "saver" to "屏保").forEach { (id, label) ->
                Text(label, fontSize = QtType.Caption.fontSize, fontWeight = if (tab == id) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (tab == id) c.accent else c.muted,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onTab(id) }.padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline))
            }
            Spacer(Modifier.weight(1f))
            val weatherInfo = frame.domain("weatherInfo")
            val weatherSummary = weatherInfo.optString("weatherText", "").ifBlank {
                val temp = weatherInfo.optString("temperature", "")
                if (temp.isNotBlank()) "${weatherInfo.optString("city")} $temp".trim() else ""
            }
            Text(weatherSummary.ifBlank { frame.metadata.optJSONObject("device")?.optString("version").orEmpty().let { if (it.isNotBlank()) "QuietTV $it" else "" } },
                fontSize = QtType.Caption.fontSize, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp)).border(1.5.dp, c.line, RoundedCornerShape(12.dp)).background(TvPreviewColors.Night)) {
            val w = maxWidth; val h = maxHeight
            BridgeImage(previewPath, model, Modifier.fillMaxSize().blur((blur / 8f).dp), fallback = {})
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = ((100 - brightness) / 100f).coerceIn(0f, 0.85f))))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.56f)))))
            if (tab == "saver") {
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
                    if (frame.bool("screensaver", "saverWeather")) {
                        val wi = frame.domain("weatherInfo")
                        val wText = wi.optString("weatherText", "").ifBlank { "${wi.optString("condition", "天气")} ${wi.optString("temperature", "")}".trim() }
                        Text(wText, fontSize = QtType.Caption.fontSize, color = Color.White)
                    }
                    Text(saverModeLabel(saverMode), fontSize = QtType.Caption.fontSize, color = Color.White.copy(alpha = 0.72f))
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
                    Modifier.align(if (gallery) Alignment.TopCenter else Alignment.TopStart).padding(top = h * 0.1f, start = if (gallery) 0.dp else w * 0.06f),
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
                        Text(SimpleDateFormat(fmt, Locale.CHINA).format(clock), color = Color.White, fontSize = if (gallery) QtType.Title2.fontSize else QtType.Title2.fontSize, fontWeight = FontWeight.SemiBold)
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
        }
    }
}

@Composable
private fun HomeCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit, onOpenSheet: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtSection("布局与风格"); QtGap(QtSpacing.Text)
    FieldSelectRow(frame, "layout", "appearance", "布局方式", model, syncing)
    QtGap(QtSpacing.Related)
    QtGroup {
        if (frame.fieldMeta("topShelf") != null) {
            BridgeToggle("TopShelf 顶部推荐栏", frame.bool("appearance", "topShelf"), !syncing) { model.bridgeApply("appearance", "topShelf", it) }
        }
        if (frame.fieldMeta("globalGlass") != null) {
            BridgeToggle("全局毛玻璃效果", frame.bool("dock", "globalGlass"), !syncing) { model.bridgeApply("dock", "globalGlass", it) }
        }
        BridgeToggle("显示“看电视”入口", frame.bool("appearance", "showWatchTv"), !syncing, last = true) { model.bridgeApply("appearance", "showWatchTv", it) }
    }

    QtGap(QtSpacing.Section); QtSection("时间、日期与问候语"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("显示问候语", frame.bool("greeting", "showGreeting", true), !syncing) { model.bridgeApply("greeting", "showGreeting", it) }
        QtRow("问候语与头像", value = frame.str("greeting", "greeting").ifBlank { "自动问候" }, icon = Glyph.Info, onClick = { go("personal-greeting") })
        BridgeToggle("显示时间", frame.bool("appearance", "showTime", true), !syncing) { model.bridgeApply("appearance", "showTime", it) }
        if (frame.fieldMeta("clockStyle") != null) {
            val opts = frame.fieldOptions("clockStyle")
            val cur = frame.str("appearance", "clockStyle")
            QtRow("时钟样式", value = opts.firstOrNull { it.first.toString() == cur }?.second ?: cur, onClick = {
                if (opts.isNotEmpty()) {
                    val idx = (opts.indexOfFirst { it.first.toString() == cur } + 1) % opts.size
                    model.bridgeApply("appearance", "clockStyle", opts[idx].first)
                }
            })
        }
        BridgeToggle("显示秒", frame.bool("appearance", "showSeconds"), !syncing) { model.bridgeApply("appearance", "showSeconds", it) }
        BridgeToggle("显示日期", frame.bool("appearance", "showDate", true), !syncing) { model.bridgeApply("appearance", "showDate", it) }
        BridgeToggle("显示农历", frame.bool("appearance", "showLunarDate"), !syncing) { model.bridgeApply("appearance", "showLunarDate", it) }
        BridgeToggle("显示天气", frame.bool("weather", "weatherEnabled", true), !syncing) { model.bridgeApply("weather", "weatherEnabled", it) }
        BridgeToggle("显示每日一句", frame.bool("appearance", "showHomeQuote"), !syncing) { model.bridgeApply("appearance", "showHomeQuote", it) }
        BridgeToggle("显示电影信息", frame.bool("appearance", "showMovieInfo"), !syncing, last = true) { model.bridgeApply("appearance", "showMovieInfo", it) }
    }

    QtGap(QtSpacing.Section); QtSection("首页按钮与快捷控制入口"); QtGap(QtSpacing.Text)
    val buttons = frame.list("buttons", "homeButtons")
    QtGroup {
        QtRow("首页按钮", value = if (buttons.isEmpty()) "未添加" else "${buttons.size} 个按钮", icon = Glyph.Settings, onClick = { onOpenSheet("home-buttons") })
        val qvOpts = frame.fieldOptions("quickControlVisibility")
        val qvCur = frame.str("buttons", "quickControlVisibility")
        if (qvOpts.isNotEmpty()) {
            QtRow("快捷控制入口", value = qvOpts.firstOrNull { it.first.toString() == qvCur }?.second ?: qvCur, last = true, onClick = {
                val idx = (qvOpts.indexOfFirst { it.first.toString() == qvCur } + 1) % qvOpts.size
                model.bridgeApply("buttons", "quickControlVisibility", qvOpts[idx].first)
            })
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
) {
    val c = LocalPrototypeColors.current
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val wallMode = frame.str("wallpaper", "wallMode", "fixed")
    val currentWall = frame.str("wallpaper", "wallpaper")
    val modeOpts = frame.fieldOptions("wallMode").ifEmpty {
        listOf("fixed" to "固定一张", "rotation" to "自动轮换", "daily" to "每日更新", "weather" to "动态天气")
    }

    QtSection("切换方式"); QtGap(QtSpacing.Text)
    QtChoices(modeOpts.map { it.second }, modeOpts.firstOrNull { it.first.toString() == wallMode }?.second ?: "固定一张") { title ->
        val target = modeOpts.firstOrNull { it.second == title }?.first ?: return@QtChoices
        model.bridgeApply("wallpaper", "wallMode", target, fullRefresh = true)
    }

    QtGap(QtSpacing.Related)
    when (wallMode) {
        "rotation" -> {
            val sec = frame.int("wallpaper", "rotationSeconds", 300)
            val presets = listOf(60 to "1 分钟", 300 to "5 分钟", 900 to "15 分钟", 1800 to "30 分钟", 3600 to "1 小时")
            QtSection("轮换间隔"); QtGap(QtSpacing.Text)
            QtChoices(presets.map { it.second }, presets.firstOrNull { it.first == sec }?.second ?: "${sec} 秒") { label ->
                presets.firstOrNull { it.second == label }?.let { model.bridgeApply("wallpaper", "rotationSeconds", it.first) }
            }
        }
        "daily" -> {
            val srcOpts = frame.fieldOptions("dailySource")
            val curSrc = frame.str("wallpaper", "dailySource")
            QtGroup {
                if (srcOpts.isNotEmpty()) {
                    QtRow("每日图片来源", value = srcOpts.firstOrNull { it.first.toString() == curSrc }?.second ?: curSrc, onClick = {
                        val idx = (srcOpts.indexOfFirst { it.first.toString() == curSrc } + 1) % srcOpts.size
                        model.bridgeApply("wallpaper", "dailySource", srcOpts[idx].first, fullRefresh = true)
                    })
                }
                QtRow("查看今日图片详情", value = frame.domain("wallpaper").optJSONObject("dailyWallpaper")?.optString("title").orEmpty().ifBlank { "查看" }, onClick = { onOpenSheet("daily-details") })
                QtRow("立即刷新每日壁纸", icon = Glyph.Refresh, last = true, enabled = !syncing, onClick = { model.bridgeApply("wallpaper", "dailyRefresh", true, fullRefresh = true) })
            }
        }
        "weather" -> {
            QtGroup {
                BridgeToggle("昼夜光影变化", frame.bool("wallpaper", "dayNight", true), !syncing) { model.bridgeApply("wallpaper", "dayNight", it) }
                QtRow("动态天气资源管理", detail = "在通用设置下载或卸载天气资源", icon = Glyph.Sun, last = true, onClick = { go("general-components") })
            }
        }
    }

    QtGap(QtSpacing.Section); QtSection("影视墙与海报同步"); QtGap(QtSpacing.Text)
    val mw = frame.domain("movieWall").optJSONObject("movieWall") ?: JSONObject()
    val mwStatus = mw.optString("status", "")
    val mwMessage = mw.optString("statusMessage", mw.optString("message", ""))
    QtGroup {
        QtRow("影视墙配置", detail = mwMessage.ifBlank { "连接飞牛 / Plex / Emby / SMB 并同步电影海报" }, value = mwStatus.ifBlank { "去配置" }, icon = Glyph.Video, last = true, onClick = { go("personal-moviewall") })
    }

    QtGap(QtSpacing.Section); QtSection("电视壁纸素材库"); QtGap(QtSpacing.Text)
    val wallpapers = frame.wallpapers()
    if (wallpapers.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            wallpapers.forEach { w ->
                val id = w.optString("id")
                val name = w.optString("name", id)
                val selected = id == currentWall
                val canRename = w.optBoolean("canRename", false)
                val canDelete = w.optBoolean("canDelete", false)
                Column(Modifier.width(152.dp).clip(RoundedCornerShape(12.dp))
                    .background(c.surface)
                    .border(2.dp, if (selected) c.accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable(enabled = !syncing) { model.bridgeApply("wallpaper", "wallpaper", id, fullRefresh = true) }
                    .padding(QtSpacing.Text)) {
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
        Box(Modifier.weight(1f)) { QtButton("上传图片壁纸", secondary = true, enabled = !syncing) { onPickWallpaper("image/*", "") } }
        Box(Modifier.weight(1f)) { QtButton("上传视频壁纸", secondary = true, enabled = !syncing) { onPickWallpaper("video/*", "") } }
    }
    if (frame.bool("wallpaper", "wallVideo")) {
        QtGap(QtSpacing.Related)
        QtGroup { BridgeToggle("动态壁纸声音", frame.bool("wallpaper", "wallSound"), !syncing, last = true) { model.bridgeApply("wallpaper", "wallSound", it) } }
    }

    QtGap(QtSpacing.Section); QtSection("首页背景效果"); QtGap(QtSpacing.Text)
    FieldSelectRow(frame, "homeBlurMode", "appearance", "模糊方式", model, syncing)
    QtGap(QtSpacing.Related)
    QtGroup {
        BridgeRangeRow("背景模糊", frame.int("appearance", "homeBlur", 0), 0, 100, 5, "%") { model.bridgeApply("appearance", "homeBlur", it) }
        BridgeRangeRow("背景明暗", frame.int("appearance", "homeBrightness", 100), 20, 100, 5, "%") { model.bridgeApply("appearance", "homeBrightness", it) }
        BridgeRangeRow("淡入时间", frame.int("appearance", "homeFade", 600), 0, 1200, 100, "ms") { model.bridgeApply("appearance", "homeFade", it) }
    }
}

@Composable
private fun DockCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, onOpenSheet: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val dockApps = frame.list("dock", "dockApps")
    QtSection("菜单栏 / Dock 应用"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("显示首屏应用", frame.bool("appearance", "homeApps", true), !syncing) { model.bridgeApply("appearance", "homeApps", it) }
        QtRow("Dock 应用编排", detail = "添加、移除或调整首页应用顺序", value = "${dockApps.size} 个应用", icon = Glyph.Apps, onClick = { onOpenSheet("dock-apps") })
        BridgeToggle("Dock 背景", frame.bool("dock", "dockBackground", true), !syncing) { model.bridgeApply("dock", "dockBackground", it) }
        BridgeToggle("聚焦放大效果", frame.bool("dock", "dockMagnify"), !syncing, last = true) { model.bridgeApply("dock", "dockMagnify", it) }
    }
    QtGap(QtSpacing.Section); QtSection("图标与尺寸"); QtGap(QtSpacing.Text)
    FieldSelectRow(frame, "appNames", "appearance", "应用名称位置", model, syncing)
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "iconSize", "appearance", "图标大小", model, syncing)
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "iconShape", "appearance", "图标形状", model, syncing)
    QtGap(QtSpacing.Related)
    QtGroup {
        BridgeRangeRow("Dock 上限", frame.int("dock", "dockLimit", 5), 5, 12, 1, " 个") { model.bridgeApply("dock", "dockLimit", it) }
        BridgeRangeRow("Dock 缩放", frame.int("dock", "dockScale", 100), 70, 130, 5, "%") { model.bridgeApply("dock", "dockScale", it) }
        if (frame.bool("dock", "dockMagnify")) {
            BridgeRangeRow("放大倍率", frame.int("dock", "dockMagnification", 120), 100, 160, 5, "%") { model.bridgeApply("dock", "dockMagnification", it) }
        }
    }
}

@Composable
private fun SecondScreenCategorySection(frame: TvBridgeFrame, model: AssistantViewModel) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtSection("第二屏应用显示"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("显示第二屏应用名称", frame.bool("appearance", "secondNames", true), !syncing) { model.bridgeApply("appearance", "secondNames", it) }
        BridgeToggle("隐藏已放首页的应用", frame.bool("appearance", "secondHideHomeApps"), !syncing, last = true) { model.bridgeApply("appearance", "secondHideHomeApps", it) }
    }
    QtGap(QtSpacing.Section); QtSection("第二屏背景效果"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeRangeRow("背景模糊", frame.int("appearance", "secondBlur", 35), 0, 100, 5, "%") { model.bridgeApply("appearance", "secondBlur", it) }
        BridgeRangeRow("背景明暗", frame.int("appearance", "secondBrightness", 80), 20, 100, 5, "%") { model.bridgeApply("appearance", "secondBrightness", it) }
        BridgeRangeRow("淡入时间", frame.int("appearance", "secondFade", 600), 0, 1200, 100, "ms") { model.bridgeApply("appearance", "secondFade", it) }
    }
}

@Composable
private fun ScreensaverCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, onPickMedia: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val saverMode = frame.str("screensaver", "saverContent", "follow")
    QtSection("自动进入与内容模式"); QtGap(QtSpacing.Text)
    FieldSelectRow(frame, "idle", "screensaver", "闲置等待时间", model, syncing)
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "saverContent", "screensaver", "屏保内容", model, syncing)
    QtGap(QtSpacing.Related)
    QtButton("在电视立即预览屏保", secondary = true, enabled = !syncing) { model.bridgeApply("quick", "run", "screensaver") }

    QtGap(QtSpacing.Section); QtSection("时钟、日历与信息"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("显示时钟", frame.bool("screensaver", "saverClock", true), !syncing) { model.bridgeApply("screensaver", "saverClock", it) }
        BridgeToggle("显示天气", frame.bool("screensaver", "saverWeather", true), !syncing) { model.bridgeApply("screensaver", "saverWeather", it) }
        BridgeToggle("显示每日一句", frame.bool("appearance", "showScreensaverQuote"), !syncing) { model.bridgeApply("appearance", "showScreensaverQuote", it) }
        if (saverMode == "clock") {
            BridgeToggle("模拟时钟", frame.bool("screensaver", "saverAnalogClock"), !syncing) { model.bridgeApply("screensaver", "saverAnalogClock", it) }
            BridgeToggle("显示日历", frame.bool("screensaver", "saverCalendar"), !syncing) { model.bridgeApply("screensaver", "saverCalendar", it) }
            BridgeToggle("显示农历", frame.bool("screensaver", "saverLunarDate"), !syncing) { model.bridgeApply("screensaver", "saverLunarDate", it) }
            BridgeToggle("显示秒", frame.bool("screensaver", "saverSeconds"), !syncing, last = true) { model.bridgeApply("screensaver", "saverSeconds", it) }
        } else if (saverMode == "flip") {
            BridgeToggle("翻页显示秒", frame.bool("screensaver", "saverFlipSeconds"), !syncing) { model.bridgeApply("screensaver", "saverFlipSeconds", it) }
            BridgeToggle("翻页声音", frame.bool("screensaver", "saverFlipSound"), !syncing, last = true) { model.bridgeApply("screensaver", "saverFlipSound", it) }
        } else {
            BridgeToggle("屏保视频声音", frame.bool("screensaver", "saverSound"), !syncing, last = true) { model.bridgeApply("screensaver", "saverSound", it) }
        }
    }
    if (saverMode == "clock") {
        QtGap(QtSpacing.Related)
        if (frame.bool("screensaver", "saverAnalogClock")) FieldSelectRow(frame, "saverAnalogStyle", "screensaver", "表盘样式", model, syncing)
        else FieldSelectRow(frame, "saverDigitalLayout", "screensaver", "数字排版", model, syncing)
    }
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "saverClockPosition", "screensaver", "时钟位置", model, syncing)
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "saverWeatherPosition", "screensaver", "天气位置", model, syncing)
    if (saverMode == "custom") {
        QtGap(QtSpacing.Related)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            Box(Modifier.weight(1f)) { QtButton("上传屏保图片", secondary = true, enabled = !syncing) { onPickMedia("image/*") } }
            Box(Modifier.weight(1f)) { QtButton("上传屏保视频", secondary = true, enabled = !syncing) { onPickMedia("video/*") } }
        }
    }
}

@Composable
private fun QuickControlCategorySection(frame: TvBridgeFrame, model: AssistantViewModel, onOpenSheet: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val audio = frame.domain("audio")
    if (audio.optBoolean("available", false)) {
        QtSection("电视音量"); QtGap(QtSpacing.Text)
        QtGroup {
            BridgeRangeRow("媒体音量", audio.optInt("volume", 0), 0, audio.optInt("maximum", 15).coerceAtLeast(1), 1, "") {
                model.bridgeApply("audio", "volume", it)
            }
        }
        QtGap(QtSpacing.Section)
    }
    val current = frame.list("quick", "quickControls")
    val catalog = frame.quickCatalog().associateBy { it.optString("id") }
    for (range in listOf(false, true)) {
        val items = current.filter { (it in quickRanges) == range }
        val used = items.count { it != "desktopSettings" }
        val limit = if (range) 2 else 8
        QtSection(if (range) "调节项  $used / $limit" else "快捷按钮  $used / $limit")
        QtGap(QtSpacing.Text)
        QtGroup {
            items.forEachIndexed { index, id ->
                QtRow(catalog[id]?.optString("title") ?: id, trailing = {
                    Row {
                        if (index > 0) androidx.compose.material3.TextButton(enabled = !syncing, onClick = {
                            val ordered = current.toMutableList()
                            java.util.Collections.swap(ordered, ordered.indexOf(id), ordered.indexOf(items[index - 1]))
                            model.bridgeApply("quick", "quickControls", JSONArray(ordered))
                        }) { Text("上移", style = QtType.Footnote) }
                        if (id != "desktopSettings") androidx.compose.material3.TextButton(enabled = !syncing, onClick = {
                            model.bridgeApply("quick", "quickControls", JSONArray(current - id))
                        }) { Text("移除", style = QtType.Footnote) }
                    }
                })
            }
            if (used < limit) QtRow(if (range) "添加调节项" else "添加快捷按钮", last = true, enabled = !syncing,
                onClick = { onOpenSheet(if (range) "quick-range" else "quick-picker") })
        }
        QtGap()
    }
    QtGap(QtSpacing.Section); QtSection("立即在电视执行"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("打开电视网络设置", icon = Glyph.Link, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "network") })
        QtRow("打开电视蓝牙设置", icon = Glyph.Settings, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "bluetooth") })
        QtRow("打开电视系统设置", icon = Glyph.Settings, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "systemSettings") })
        QtRow("切换已配置信号源", icon = Glyph.Tv, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "source") })
        QtRow("返回电视原桌面", icon = Glyph.Home, last = true, enabled = !syncing, onClick = { model.bridgeApply("quick", "run", "original") })
    }
}

@Composable
private fun IconsAndFeedbackSection(frame: TvBridgeFrame, model: AssistantViewModel, go: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    QtSection("图标库与封面"); QtGap(QtSpacing.Text)
    val iconLib = frame.metadata.optJSONObject("iconLibrary")
    val targetCount = iconLib?.optJSONArray("targets")?.length() ?: 0
    QtGroup {
        QtRow("应用图标库与批量替换", detail = "浏览图标库、一键匹配美化或上传自定义封面", value = if (targetCount > 0) "$targetCount 个应用" else "进入", icon = Glyph.Apps, last = true, onClick = { go("personal-icons") })
    }
    QtGap(QtSpacing.Section); QtSection("操作反馈"); QtGap(QtSpacing.Text)
    QtGroup {
        BridgeToggle("遥控器按键音", frame.bool("feedback", "keySounds"), !syncing, last = true) { model.bridgeApply("feedback", "keySounds", it) }
    }
    QtGap(QtSpacing.Related)
    FieldSelectRow(frame, "keySoundTheme", "feedback", "按键音色", model, syncing)
}

@Composable
private fun Greeting211Subpage(frame: TvBridgeFrame, model: AssistantViewModel, back: () -> Unit, onPickAvatar: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    var text by rememberSaveable(frame.str("greeting", "greeting")) { mutableStateOf(frame.str("greeting", "greeting")) }
    QtHeading("问候语与头像", "支持留空使用电视自动分时段问候语。")
    QtGap()
    QtGroup {
        BridgeToggle("显示问候语", frame.bool("greeting", "showGreeting", true), !syncing) { model.bridgeApply("greeting", "showGreeting", it) }
        BridgeToggle("显示头像", frame.bool("greeting", "showAvatar"), !syncing, last = true) { model.bridgeApply("greeting", "showAvatar", it) }
    }
    QtGap()
    QtField("首页问候语", text, { text = it.take(80) }, frame.str("greeting", "automaticGreeting", "留空自动按时段问候"), framed = true)
    QtGap()
    QtButton("保存问候语到电视", enabled = !syncing) { model.bridgeApply("greeting", "greeting", text.trim()) { back() } }
    QtGap(QtSpacing.Related)
    QtButton("从手机上传头像", secondary = true, enabled = !syncing, onClick = onPickAvatar)
}

@Composable
private fun MovieWall211Subpage(frame: TvBridgeFrame, model: AssistantViewModel) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val mw = frame.domain("movieWall").optJSONObject("movieWall") ?: JSONObject()
    var provider by rememberSaveable { mutableStateOf(mw.optString("provider", "media").ifBlank { "media" }) }
    var address by rememberSaveable { mutableStateOf(mw.optString("address", "")) }
    var username by rememberSaveable { mutableStateOf(mw.optString("username", "")) }
    var password by rememberSaveable { mutableStateOf("") }

    QtHeading("影视墙设置", "连接飞牛 / Plex / Emby / SMB，同步海报到壁纸与屏保。")
    QtGap()
    val statusText = mw.optString("statusMessage", mw.optString("message", ""))
    if (statusText.isNotBlank()) { QtNotice(statusText); QtGap(QtSpacing.Related) }
    val synced = mw.optInt("posterCount", mw.optInt("count", 0))
    val syncErr = mw.optString("error", "")
    QtGroup {
        QtRow("当前状态", value = mw.optString("status", "未连接"))
        QtRow("已同步海报", value = "$synced 张", last = syncErr.isBlank())
        if (syncErr.isNotBlank()) QtRow("最近提示", detail = syncErr, last = true)
    }
    QtGap(QtSpacing.Section); QtSection("海报来源连接"); QtGap(QtSpacing.Text)
    val providers = listOf("media" to "飞牛 / Emby", "plex" to "Plex", "smb" to "SMB 共享")
    QtChoices(providers.map { it.second }, providers.firstOrNull { it.first == provider }?.second ?: "飞牛 / Emby") { label ->
        provider = providers.firstOrNull { it.second == label }?.first ?: "media"
    }
    QtGap(QtSpacing.Related)
    QtField("服务器地址", address, { address = it }, if (provider == "smb") "例如 smb://192.168.0.10/movies" else "例如 http://192.168.0.10:8096", framed = true)
    QtGap(QtSpacing.Related)
    if (provider != "plex") {
        QtField("账号", username, { username = it }, if (provider == "smb") "SMB 用户名（可留空匿名）" else "媒体服务账号", framed = true)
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
            QtButton("刷新当前片库", secondary = true, enabled = !syncing) {
                if (provider == "smb") model.bridgeApply("movieWall", "syncSmb", "smb", fullRefresh = true)
                else model.bridgeApply("movieWall", "sync", provider, fullRefresh = true)
            }
        }
        Box(Modifier.weight(1f)) {
            QtButton("刷新同步进度", secondary = true, enabled = !syncing) { model.refreshTvBridge(full = true) }
        }
    }
}

@Composable
private fun IconLibrary211Subpage(frame: TvBridgeFrame, model: AssistantViewModel, onPickCustomIcon: (String) -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val iconLib = frame.metadata.optJSONObject("iconLibrary")
    val targets = iconLib?.optJSONArray("targets")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
    var overwriteExisting by rememberSaveable { mutableStateOf(false) }

    QtHeading("应用图标库", "一键批量美化桌面应用图标，或逐个上传自定义图标。")
    QtGap()
    QtGroup {
        BridgeToggle("批量替换时覆盖已有自定义图标", overwriteExisting, !syncing, last = true) { overwriteExisting = it }
    }
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Box(Modifier.weight(1f)) {
            QtButton("一键批量匹配", enabled = !syncing) {
                model.bridgeApply("icons", "batch", JSONObject().put("overwrite", overwriteExisting), fullRefresh = true)
            }
        }
        Box(Modifier.weight(1f)) {
            QtButton("刷新在线图标库", secondary = true, enabled = !syncing) {
                model.bridgeApply("icons", "refresh", JSONObject(), fullRefresh = true)
            }
        }
    }
    QtGap(QtSpacing.Section); QtSection("按应用更换图标（${targets.size}）"); QtGap(QtSpacing.Text)
    if (targets.isEmpty()) {
        QtEmpty("暂无可更换图标的应用", "刷新图标库或确认电视桌面应用列表已加载。", illustration = EmptyIllustration.Apps)
    } else {
        QtGroup {
            targets.forEachIndexed { idx, app ->
                val pkg = app.optString("id")
                val name = app.optString("name", pkg)
                val custom = app.optBoolean("custom", false)
                QtRow(name, detail = if (custom) "已使用自定义图标" else "默认图标", last = idx == targets.lastIndex, trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        Text("上传", fontSize = QtType.Footnote.fontSize, color = LocalPrototypeColors.current.accent, modifier = Modifier.clickable(enabled = !syncing) { onPickCustomIcon(pkg) })
                        if (custom) Text("恢复", fontSize = QtType.Footnote.fontSize, color = LocalPrototypeColors.current.muted, modifier = Modifier.clickable(enabled = !syncing) {
                            model.bridgeApply("icons", "restore", JSONObject().put("package", pkg), fullRefresh = true)
                        })
                    }
                })
            }
        }
    }
}

@Composable
private fun HomeButtonsSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val ids = frame.list("buttons", "homeButtons")
    val catalog = frame.homeButtonCatalog()
    QtSheet("首页按钮", "最多添加 3 个右侧/顶部快捷按钮。", close) {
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
            QtSection("可添加按钮"); QtGap(QtSpacing.Text)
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
    QtSheet("Dock 应用编排", "当前 ${dockIds.size} / $limit 个首页应用。", close) {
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
            QtSection("添加到首页 Dock"); QtGap(QtSpacing.Text)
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
private fun QuickPickerSheet(frame: TvBridgeFrame, model: AssistantViewModel, range: Boolean, close: () -> Unit) {
    val syncing = model.state.collectAsState().value.tvBridge.syncing
    val current = frame.list("quick", "quickControls")
    val available = frame.quickCatalog().filter { val id = it.optString("id"); id !in current && id != "desktopSettings" && (id in quickRanges) == range }
    QtSheet("添加快捷控制项", "", close) {
        if (available.isEmpty()) QtNotice("全部快捷控制项均已添加。")
        else QtGroup {
            available.forEachIndexed { idx, item ->
                val id = item.optString("id")
                QtRow(item.optString("title", id), icon = Glyph.Plus, last = idx == available.lastIndex, enabled = !syncing, onClick = {
                    model.bridgeApply("quick", "quickControls", JSONArray(current + id))
                    close()
                })
            }
        }
    }
}

@Composable
private fun DailyWallpaperSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val info = frame.domain("wallpaper").optJSONObject("dailyWallpaper") ?: frame.metadata.optJSONObject("dailyWallpaper") ?: JSONObject()
    QtSheet(info.optString("title", "今日每日壁纸"), info.optString("copyright", ""), close) {
        BridgeImage("/wallpaper/daily", model, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(10.dp)))
        val desc = info.optString("description", info.optString("summary", ""))
        if (desc.isNotBlank()) { QtGap(QtSpacing.Related); Text(desc, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = LocalPrototypeColors.current.muted) }
        QtGap()
        QtButton("立即刷新下一张") { model.bridgeApply("wallpaper", "dailyRefresh", true, fullRefresh = true); close() }
    }
}

@Composable
private fun FieldSelectRow(frame: TvBridgeFrame, key: String, domain: String, title: String, model: AssistantViewModel, syncing: Boolean) {
    val options = frame.fieldOptions(key)
    if (options.isEmpty()) return
    val currentVal = frame.value(domain, key)?.toString().orEmpty()
    val currentTitle = options.firstOrNull { it.first.toString() == currentVal }?.second ?: options.first().second
    Text(title, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = LocalPrototypeColors.current.muted, modifier = Modifier.padding(start = QtSpacing.Content, bottom = QtSpacing.Inline))
    QtChoices(options.map { it.second }, currentTitle, enabled = { !syncing }) { chosen ->
        options.firstOrNull { it.second == chosen }?.let { model.bridgeApply(domain, key, it.first) }
    }
}

@Composable
private fun BridgeToggle(title: String, checked: Boolean, enabled: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) {
    QtRow(title, last = last, trailing = { QtSwitch(checked, title, enabled, onChange) })
}

@Composable
private fun BridgeRangeRow(title: String, value: Int, min: Int, max: Int, step: Int, unit: String, onCommit: (Int) -> Unit) {
    val c = LocalPrototypeColors.current
    var local by remember(value) { mutableIntStateOf(value) }
    LaunchedEffect(local) {
        if (local != value) {
            delay(180)
            onCommit(local)
        }
    }
    Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Text)) {
        Row {
            Text(title, Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight)
            Text("$local$unit", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        }
        QtGap(QtSpacing.Text)
        QtRangeSlider(title, local, min, max, step) { local = it }
    }
}

private fun saverModeLabel(mode: String) = when (mode) {
    "follow" -> "跟随桌面"
    "clock" -> "数字时间"
    "flip" -> "翻页时钟"
    "custom" -> "自定义素材"
    "wall" -> "壁纸墙"
    "movieWall" -> "影视墙"
    else -> mode
}
