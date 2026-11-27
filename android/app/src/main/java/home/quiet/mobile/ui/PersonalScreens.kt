package home.quiet.mobile.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import home.quiet.mobile.R
import home.quiet.mobile.data.*
import home.quiet.mobile.task.*
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable fun PersonalScreen(route: String, state: AssistantState, model: AssistantViewModel, go: (String) -> Unit, back: () -> Unit, manage: () -> Unit = {}) {
    if (route == "personal-child") { ChildModeScreen(state, model, go, manage); return }
    Personal211Hub(route, state, model, go, back, manage)
    return
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val editorExit = LocalEditorExit.current
    val p = state.preferences.personal
    val ready = state.personalSettingsReady
    val hasPreview = state.preferences.personalPreviewAvailable
    val confirmed = ready && !state.preferences.personalDirty
    val previewStatus = when {
        state.device == null -> if (state.preferences.personalDirty) "未连接  草稿未同步" else "未连接  手机预览"
        state.busy && state.activeTask == "APPLY_PERSONAL" -> "正在同步"
        state.personalLink.status == "CONFLICT" -> "设置冲突  未应用"
        !ready -> "手机预览  未同步"
        state.preferences.personalDirty -> "有调整未应用"
        state.personalLink.status == "SYNCED" -> "设置已读回"
        state.preferences.live -> "调整后同步"
        else -> "待手动应用"
    }
    val connectionLabel = when {
        state.device == null -> "连接电视"
        ready -> "设置连接与授权"
        !state.installRead -> "核对 QuietTV 安装状态"
        state.setup == null -> "前往安装 QuietTV"
        else -> "连接电视设置"
    }
    val media = PersonalMedia.builtIn + state.preferences.media
    val saver = route == "personal-saver"
    var category by rememberSaveable(route) { mutableStateOf("image") }
    var candidate by rememberSaveable(route) { mutableStateOf(if (saver) p.saverMedia else p.wallpaper) }
    var second by rememberSaveable { mutableStateOf(false) }
    var draftJson by rememberSaveable(route) { mutableStateOf(p.json()) }
    var greetingText by rememberSaveable(route) { mutableStateOf(p.greetingText) }
    val draft = PersonalSettings.parse(draftJson).copy(greetingText = greetingText)
    DisposableEffect(route) {
        val editor = if (route == "personal-greeting") EditorExit("首页问候语与头像") {
            val edited = PersonalSettings.parse(draftJson).copy(greetingText = greetingText)
            val saved = model.state.value.preferences.personal
            edited.greeting != saved.greeting || edited.greetingText != saved.greetingText || edited.avatar != saved.avatar || edited.avatarImage != saved.avatarImage
        } else null
        if (editor != null) editorExit.editor = editor
        onDispose { if (editor != null) editorExit.clear(editor) }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    var connection by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pickingAvatar by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val pageScroll = rememberSaveable(route, saver = LazyListState.Saver) { LazyListState() }
    fun change(value: PersonalSettings) = model.setPersonal(value)
    fun connect() {
        when {
            state.device == null -> go("connect")
            ready -> connection = true
            !state.installRead -> model.readInstallation()
            state.setup == null -> go("home")
            else -> connection = true
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            runCatching { withContext(Dispatchers.IO) {
                val mime = context.contentResolver.getType(uri) ?: error("无法识别素材格式，请重新选择")
                require(if (pickingAvatar) mime.startsWith("image/") else mime.startsWith(if (category == "video") "video/" else "image/")) { "所选文件格式与当前素材类型不一致" }
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                var name = "手机素材"; var size = -1L
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) { name = it.getString(0) ?: name; if (!it.isNull(1)) size = it.getLong(1) }
                }
                require(size <= 512L * 1024 * 1024) { "素材大于 512 MB，请选择较小的文件" }
                if (pickingAvatar) {
                    check(loadBitmap(context, uri, false) != null) { "头像无法解码，请选择常规图片格式" }
                    "avatar" to PersonalMedia("", name, "image", uri.toString(), size)
                } else {
                    check(loadBitmap(context, uri, mime.startsWith("video/")) != null) { "手机无法预览此素材，请检查文件格式" }
                    "media" to PersonalMedia(UUID.randomUUID().toString(), name.take(120), if (mime.startsWith("video/")) "video" else "image", uri.toString(), size)
                }
            } }.onSuccess { (kind, value) ->
                if (kind == "avatar") draftJson = draft.copy(avatarImage = value.uri, avatar = true).json()
                else { model.addMedia(value); candidate = value.id }
            }.onFailure { notice = it.message ?: "素材读取失败，请重新选择" }
            importing = false
        }
    }
    fun pick(avatar: Boolean = false) { pickingAvatar = avatar; picker.launch(arrayOf(if (avatar || category == "image") "image/*" else "video/*")) }
    fun choose(m: PersonalMedia) {
        if (m.kind == "daily" || m.previewKind == "daily") {
            if (!state.personalLink.loaded || "daily" !in state.personalLink.capabilities?.mediaIds.orEmpty()) { notice = "每日一图需要电视素材接口返回实际图片；当前保留预览，不替代为其他图片。"; return }
            change(p.copy(wallpaper = m.id, rotation = 0)); return
        }
        change(if (saver) p.copy(saverMedia = m.id) else if (m.kind == "video") p.copy(wallpaper = m.id, rotation = 0)
            else p.copy(wallpaper = m.id, staticWallpaper = m.id, rotation = p.staticRotation))
    }
    LazyColumn(Modifier.fillMaxSize(), state = pageScroll, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
        item { CurrentTelevision(state, manage); QtGap() }
        if(route=="personal")item{QtGroup{QtRow("儿童模式",detail="使用时长、答题与家长控制",icon=Glyph.Lock,last=true,onClick={go("personal-child")})};QtGap()}
        if (route == "personal") item { QtHeading("个性化", "调整壁纸、屏保与桌面显示。"); QtGap(if (hasPreview) QtSpacing.Content else QtSpacing.Section) }
        if (hasPreview) stickyHeader {
            PersonalPreview(if (route == "personal-greeting") draft else p,
                media.firstOrNull { it.id == if (route in listOf("personal-wallpaper", "personal-saver")) candidate else p.wallpaper },
                saver = saver, second = route == "personal-display" && second, status = previewStatus,
                source = if (state.preferences.personalReadAt > 0 && state.preferences.personalSource.isNotBlank())
                    "基于 ${state.preferences.personalSource}  ${SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(state.preferences.personalReadAt))} 读回的配置" else "手机草稿  未核对电视当前配置")
        }
        item { Column {
            if(route=="personal-display")WeatherBackgroundSetting(state,model,go)
            if (hasPreview) QtGap()
            if (!hasPreview) {
                QtEmpty("尚未读取电视设置", "连接电视后读取，或先在手机中预览。", illustration = EmptyIllustration.Settings)
                QtGap(QtSpacing.Section)
                QtButton(connectionLabel, enabled = !state.busy, onClick = ::connect)
                QtGap(QtSpacing.Related)
                QtButton("在手机中预览", secondary = true, enabled = !state.busy, onClick = model::startPersonalPreview)
            } else when (route) {
                "personal" -> {
                    QtGroup {
                        QtRow("壁纸", value = media.firstOrNull { it.id == p.wallpaper }?.name ?: "素材不可用", icon = Glyph.Image, onClick = { go("personal-wallpaper") })
                        QtRow("屏保", value = if (p.saverWait == 0) "自动进入已关闭" else "${p.saverWait} 分钟后", icon = Glyph.Play, onClick = { go("personal-saver") })
                        QtRow("桌面显示", value = if (p.layout == "classic") "经典布局" else "艺术画廊", icon = Glyph.Tv, last = true, onClick = { go("personal-display") })
                    }
                    QtGap(QtSpacing.Section); QtSection("与电视同步"); QtGap(QtSpacing.Text)
                    ConnectionSummary(state.connectionStatus, state.connectionMethod)
                    QtGap(QtSpacing.Related)
                    QtGroup {
                        QtRow("实时调整", detail = if (ready) "调整后同步到电视" else "连接并载入电视配置后可用", trailing = { QtSwitch(ready && state.preferences.live, "实时调整", enabled = ready && !state.busy, onChange = model::setLive) })
                        QtRow("设置同步", value = when {
                            state.device == null -> "未连接"
                            ready -> "设置连接已核对"
                            state.personalLink.status == "READY_TO_LOAD" -> "待载入电视配置"
                            !state.installRead -> "安装状态待核对"
                            state.setup == null -> "QuietTV 待安装"
                            else -> "设置接口待核对"
                        }, last = true, onClick = if (state.device != null) ({ connect() }) else null)
                    }
                    QtGap()
                    QtButton(connectionLabel, secondary = ready, enabled = !state.busy, onClick = ::connect)
                }
                "personal-wallpaper", "personal-saver" -> {
                    if (saver) {
                        QtSection("自动进入屏保"); QtGap(QtSpacing.Text)
                        val waits = listOf(0, 1, 5, 10, 15)
                        QtChoices(waits.map(::minute), minute(p.saverWait)) { selected -> change(p.copy(saverWait = waits.first { minute(it) == selected })) }
                        QtGap(QtSpacing.Related)
                        QtGroup {
                            PersonalToggle("屏保显示时间", p.saverTime) { change(p.copy(saverTime = it)) }
                            PersonalToggle("屏保显示天气", p.saverWeather, last = true) { change(p.copy(saverWeather = it)) }
                        }
                        QtGap(QtSpacing.Section); QtSection("屏保素材"); QtGap(QtSpacing.Text)
                    }
                    QtSegments(listOf("静态壁纸", "动态壁纸"), if (category == "image") "静态壁纸" else "动态壁纸") {
                        category = if (it == "静态壁纸") "image" else "video"
                        val selected = media.firstOrNull { it.id == if (saver) p.saverMedia else p.wallpaper }
                        candidate = selected?.takeIf { (it.kind == "video") == (category == "video") }?.id
                            ?: media.firstOrNull { (it.kind == "video") == (category == "video") }?.id ?: "default"
                    }
                    val pool = media.filter { (it.kind == "video") == (category == "video") }
                    QtGap(if (pool.isEmpty()) QtSpacing.Section else QtSpacing.Related)
                    if (pool.isEmpty()) QtEmpty("暂无视频素材", "从手机选择，核对电视格式后使用。", illustration = EmptyIllustration.Media)
                    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                        pool.forEach { m -> Column(Modifier.width(142.dp).clip(RoundedCornerShape(12.dp))
                            .border(2.dp, if (candidate == m.id) c.accent else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { candidate = m.id }.padding(QtSpacing.Text)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).clip(RoundedCornerShape(7.dp)).background(TvPreviewColors.Surface)) {
                                MediaPicture(m, Modifier.fillMaxSize())
                                if (m.id == if (saver) p.saverMedia else p.wallpaper) QtIcon(Glyph.Success, Modifier.align(Alignment.BottomEnd).padding(QtSpacing.Inline), Color.White, 18.dp)
                            }
                            Text(m.name, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.ink, modifier = Modifier.padding(top = QtSpacing.Text))
                            Text(if (m.id == if (saver) p.saverMedia else p.wallpaper) if (confirmed) if (saver) "当前屏保" else "当前壁纸" else "已用于预览"
                                else if (m.kind == "daily") "必应中国" else if (m.kind == "video") "视频" else "", fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, color = c.muted, modifier = Modifier.padding(top = QtSpacing.Inline))
                        } }
                    }
                    QtGap(if (pool.isEmpty()) QtSpacing.Section else QtSpacing.Content)
                    QtButton(if (importing) "正在读取素材" else "从手机添加${if (category == "image") "图片" else "视频"}", secondary = true, enabled = !importing) { pick() }
                    val m = media.firstOrNull { it.id == candidate }
                    val current = candidate == if (saver) p.saverMedia else p.wallpaper
                    QtGap(QtSpacing.Related)
                    QtButton(if (current) if (confirmed) if (saver) "当前屏保" else "当前壁纸" else "已用于预览"
                        else if (!ready) if (saver) "用于屏保预览" else "用于壁纸预览"
                        else if (saver) "设为屏保" else "应用壁纸", enabled = m != null && !current) { m?.let(::choose) }
                    if (!saver) {
                        QtGap(QtSpacing.Section); QtSection("播放设置"); QtGap(QtSpacing.Text)
                        QtGroup { QtRow("轮播间隔", if (category == "video") "至少两个视频" else "至少两张图片", value = minute(p.rotation), last = true) }
                        val times = listOf(0, 1, 5, 15, 30, 60)
                        QtGap(QtSpacing.Related)
                        QtChoices(times.map(::minute), minute(p.rotation), enabled = { it == minute(0) || media.count { m -> m.kind == category } >= 2 }) { label ->
                            val value = times.first { minute(it) == label }
                            val first = m?.takeIf { it.kind == category } ?: media.firstOrNull { it.kind == category }
                            change(p.copy(rotation = value, staticRotation = if (category == "image") value else p.staticRotation,
                                wallpaper = if (value != 0 && first != null) first.id else p.wallpaper,
                                staticWallpaper = if (value != 0 && category == "image" && first != null) first.id else p.staticWallpaper))
                        }
                        if (category == "video") { QtGap(QtSpacing.Related); QtGroup {
                            val dynamic = media.firstOrNull { it.id == p.wallpaper }?.let { it.kind == "video" || it.kind == "daily" || it.previewKind == "daily" } == true
                            PersonalToggle("启用动态壁纸", dynamic, enabled = pool.isNotEmpty()) { if (it) m?.let(::choose) else change(p.copy(wallpaper = p.staticWallpaper, rotation = p.staticRotation)) }
                            PersonalToggle("壁纸声音", p.sound, last = true) { change(p.copy(sound = it)) }
                        } }
                    }
                    if (m != null && m.kind !in listOf("theme", "daily")) { QtGap(QtSpacing.Related); QtTextButton("移除所选壁纸", enabled = false) {} }
                }
                "personal-display" -> {
                    QtSection("布局方式"); QtGap(QtSpacing.Text)
                    QtSegments(listOf("经典布局", "艺术画廊"), if (p.layout == "classic") "经典布局" else "艺术画廊") { change(p.copy(layout = if (it == "经典布局") "classic" else "gallery")) }
                    QtGap(QtSpacing.Section); QtSection("首页信息"); QtGap(QtSpacing.Text)
                    QtGroup {
                        PersonalToggle("显示问候语", p.greeting) { change(p.copy(greeting = it)) }
                        PersonalToggle("显示时间", p.time) { change(p.copy(time = it)) }
                        PersonalToggle("显示日期", p.date) { change(p.copy(date = it)) }
                        PersonalToggle("显示天气", p.weather) { change(p.copy(weather = it)) }
                        QtRow("首页问候语", value = p.greetingText.ifBlank { "未设置" }, last = true, onClick = { go("personal-greeting") })
                    }
                    QtGap(QtSpacing.Section); QtSection("应用显示"); QtGap(QtSpacing.Text)
                    QtGroup {
                        PersonalToggle("首屏应用", p.homeApps) { change(p.copy(homeApps = it)) }
                        PersonalToggle("Dock 背景", p.dock) { change(p.copy(dock = it)) }
                        PersonalToggle("首页应用标题", p.appTitles) { change(p.copy(appTitles = it)) }
                        PersonalToggle("第二屏应用名称", p.secondNames, last = true) { change(p.copy(secondNames = it)) }
                    }
                    QtGap(QtSpacing.Section); QtSection("壁纸效果"); QtGap(QtSpacing.Text)
                    QtSegments(listOf("首页", "第二屏"), if (second) "第二屏" else "首页") { second = it == "第二屏" }
                    QtGap(QtSpacing.Related)
                    QtGroup {
                        PersonalRange("模糊度", if (second) p.secondBlur else p.homeBlur, 0, 100, 5, if (second) "第二屏" else "首页") { change(if (second) p.copy(secondBlur = it) else p.copy(homeBlur = it)) }
                        PersonalRange("亮度", if (second) p.secondBrightness else p.homeBrightness, 20, 100, 5, if (second) "第二屏" else "首页") { change(if (second) p.copy(secondBrightness = it) else p.copy(homeBrightness = it)) }
                        PersonalRange("淡入时间", if (second) p.secondFade else p.homeFade, 0, 1200, 100, if (second) "第二屏" else "首页") { change(if (second) p.copy(secondFade = it) else p.copy(homeFade = it)) }
                    }
                    QtGap(QtSpacing.Section); QtSection("右侧快捷按钮"); QtGap(QtSpacing.Text)
                    QtGroup {
                        PersonalToggle("显示信号源", p.input) { change(p.copy(input = it)) }
                        PersonalToggle("显示网络", p.network) { change(p.copy(network = it)) }
                        PersonalToggle("显示设置", p.settings, last = true) { change(p.copy(settings = it)) }
                    }
                    QtGap(QtSpacing.Section); QtSection("操作反馈"); QtGap(QtSpacing.Text)
                    QtGroup { PersonalToggle("按键音", p.keySounds, last = true) { change(p.copy(keySounds = it)) } }
                }
                "personal-greeting" -> {
                    QtGroup { PersonalToggle("显示问候语", draft.greeting, last = true) { draftJson = draft.copy(greeting = it).json() } }
                    QtGap()
                    QtField("首页显示的文字", draft.greetingText, { greetingText = it.take(80) }, "输入想在首页显示的文字")
                    QtGap()
                    QtGroup { PersonalToggle("显示头像", draft.avatar, enabled = draft.avatarImage.isNotBlank(), last = true) { draftJson = draft.copy(avatar = it).json() } }
                    QtGap()
                    QtButton(if (draft.avatarImage.isBlank()) "添加头像" else "更换头像", secondary = true, enabled = !importing) { pick(true) }
                    QtGap(QtSpacing.Related)
                    QtButton(if (ready) "保存问候语" else "保存到手机") { editorExit.clear(); change(p.copy(greeting = draft.greeting, greetingText = draft.greetingText, avatar = draft.avatar, avatarImage = draft.avatarImage)); back() }
                    QtGap(QtSpacing.Related)
                    QtTextButton("取消编辑", onClick = back)
                }
            }
            if (route != "personal-greeting" && state.device != null) { QtGap(QtSpacing.Related); QtNotice(if (state.busy && state.activeTask == "APPLY_PERSONAL") state.phase else state.personalLink.message) }
            if (media.firstOrNull { it.id == candidate }?.let { it.kind == "video" && it.previewKind == "thumbnail" } == true) { QtGap(QtSpacing.Related); QtNotice("此电视视频当前显示已核验的静态缩略图，手机未下载完整视频。") }
            if (hasPreview && route != "personal-greeting" && state.preferences.personalDirty) {
                QtGap()
                QtButton("应用到电视", enabled = ready && !state.busy, onClick = model::applyPersonal)
                QtGap(QtSpacing.Related)
                QtTextButton("放弃未应用调整", enabled = !state.busy) {
                    confirmation.ask(ConfirmationContent("放弃未应用的调整？", listOf("调整范围" to "壁纸、屏保与桌面显示"),
                        "还原手机预览，已同步的电视设置不变。", "放弃调整", "继续调整", ConfirmationTone.Danger, Glyph.Restore),
                        { !it.busy && it.preferences.personalDirty && it.preferences.personal == p }) { model.discardPersonal() }
                }
            }
        } }
    }
    if (connection) QtSheet("连接电视设置", "需要电视 QuietTV 支持手机连接，并在电视上确认设置访问。", { connection = false }) {
        var desktopRead by rememberSaveable(state.device?.key) { mutableStateOf(false) }
        QtNotice(state.personalLink.message)
        QtGap()
        QtRow("读取桌面维护状态","可选  需电视单独批准，不更改接管设置",last=true,trailing={QtSwitch(desktopRead,"读取桌面维护状态",enabled=!state.busy,onChange={desktopRead=it})})
        QrCapture(state.device?.uniqueIdentity == true && !state.busy) { raw -> model.bindPersonal(raw,desktopRead) }
        QtGap(QtSpacing.Related)
        QtButton("使用已保存授权重新核对", secondary = true, enabled = state.device != null && !state.busy, onClick = model::connectPersonal)
        if (state.personalLink.binding != null) {
            QtGap(QtSpacing.Related)
            QtButton("载入电视当前配置", enabled = state.device != null && !state.busy) {
                val run = { model.loadPersonalFromTv(); connection = false }
                if (!state.preferences.personalDirty) run() else confirmation.ask(ConfirmationContent("载入电视当前配置？", confirmationDevice(state),
                    "替换当前预览，原预览另存。手机调整不会发送到电视。", "确认载入", "保留预览", ConfirmationTone.Warning, Glyph.Restore),
                    { it.matchesConfirmation(state) && it.personalLink.binding == state.personalLink.binding && it.preferences.personal == p }, run)
            }
            QtGap(QtSpacing.Related)
            QtNotice("载入会更新手机预览，当前手机预览另存。首次授权不会自动发送原有手机预览。")
            QtGap(QtSpacing.Related)
            QtTextButton("载入此电视的手机草稿", enabled = state.device != null && !state.busy) {
                val run = { model.restorePersonalPhoneDraft(); connection = false }
                if (!state.preferences.personalDirty) run() else confirmation.ask(ConfirmationContent("载入已保存的手机草稿？", confirmationDevice(state),
                    "替换当前预览，不会自动同步到电视。", "载入草稿", "继续调整", ConfirmationTone.Warning, Glyph.Restore),
                    { it.matchesConfirmation(state) && it.preferences.personal == p }, run)
            }
            QtGap(QtSpacing.Related)
            QtTextButton("解除此手机的设置授权", enabled = state.device != null && !state.busy) {
                confirmation.ask(ConfirmationContent("解除此手机的设置授权？", confirmationDevice(state),
                    "再次使用需在电视上授权，ADB 授权保留。", "解除授权", "保留授权", ConfirmationTone.Danger, Glyph.Lock),
                    { it.matchesConfirmation(state) && it.personalLink.binding == state.personalLink.binding }) { model.revokePersonal() }
            }
        }
        if (state.busy) { QtGap(QtSpacing.Related); QtNotice(state.phase) }
        state.error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
        QtGap(QtSpacing.Related)
        QtTextButton("关闭") { connection = false }
    }
    notice?.let { message -> QtSheet("素材说明", message, { notice = null }) { QtButton("知道了") { notice = null } } }
}

private fun minute(value: Int) = when (value) { 0 -> "关闭"; 60 -> "1 小时"; else -> "$value 分钟" }
@Composable private fun PersonalToggle(title: String, checked: Boolean, last: Boolean = false, enabled: Boolean = true, change: (Boolean) -> Unit) {
    QtRow(title, last = last, trailing = { QtSwitch(checked, title, enabled, change) })
}
@Composable private fun PersonalRange(title: String, value: Int, min: Int, max: Int, step: Int, screen: String, change: (Int) -> Unit) {
    val c = LocalPrototypeColors.current
    Column(Modifier.padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related)) {
        Row { Text(title, Modifier.weight(1f), color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight); Text(if (title == "淡入时间") String.format(Locale.CHINA, "%.1f 秒", value / 1000f) else "$value%", color = c.muted, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight) }
        QtGap(QtSpacing.Text)
        QtRangeSlider("$screen$title", value, min, max, step, change)
    }
}
@Composable private fun PersonalPreview(p: PersonalSettings, media: PersonalMedia?, saver: Boolean, second: Boolean, status: String, source: String) {
    val c = LocalPrototypeColors.current
    var clock by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); clock = Date() } }
    val fade = if (saver) 600 else if (second) p.secondFade else p.homeFade
    val fadeAlpha = remember { Animatable(0f) }
    LaunchedEffect(media?.id, saver, second, fade) {
        fadeAlpha.snapTo(if (fade == 0) 1f else 0f)
        if (fade > 0) fadeAlpha.animateTo(1f, tween(fade, easing = CubicBezierEasing(.25f, .1f, .25f, 1f)))
    }
    Column(Modifier.fillMaxWidth().background(c.background)) {
        Row(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Text)) {
            Text(if (saver) "屏保预览" else if (second) "第二屏预览" else "首页预览", Modifier.weight(1f), color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
            Text(status, color = c.accent, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9).graphicsLayer { alpha = fadeAlpha.value }.border(2.dp, TvPreviewColors.Border, RoundedCornerShape(9.dp)).clip(RoundedCornerShape(9.dp)).background(TvPreviewColors.Night)) {
            val width = maxWidth; val height = maxHeight
            val blur = if (saver) 0 else if (second) p.secondBlur else p.homeBlur
            val brightness = if (saver) 100 else if (second) p.secondBrightness else p.homeBrightness
            MediaPicture(media, Modifier.fillMaxSize().blur((blur / 8f).dp), play = media?.kind == "video" && media.previewKind == "full", sound = p.sound && !saver)
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = (100 - brightness) / 100f)))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.13f), Color.Transparent, Color.Black.copy(alpha = 0.53f)))))
            if (saver) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                if (p.saverTime) Text(SimpleDateFormat("HH:mm", Locale.CHINA).format(clock), fontSize = QtType.LargeTitle.fontSize, color = Color.White)
                if (p.saverWeather) Text("天气待同步", fontSize = QtType.Caption.fontSize, color = Color.White)
            } else if (second) Column(Modifier.fillMaxSize().padding(horizontal = width * .14f, vertical = height * .12f), verticalArrangement = Arrangement.SpaceAround) {
                repeat(2) { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { repeat(4) { PreviewApp(row * 4 + it, p.secondNames) } } }
            } else {
                Column(Modifier.align(if (p.layout == "gallery") Alignment.TopCenter else Alignment.TopStart).padding(top = height * .11f, start = if (p.layout == "gallery") 0.dp else width * .06f),
                    horizontalAlignment = if (p.layout == "gallery") Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                    if (p.greeting) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                        if (p.avatar && p.avatarImage.isNotBlank()) MediaPicture(PersonalMedia("avatar", "头像", "image", p.avatarImage), Modifier.size(19.dp).clip(CircleShape))
                        Text(p.greetingText, color = Color.White, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 230.dp))
                    }
                    if (p.time) Text(SimpleDateFormat("HH:mm", Locale.CHINA).format(clock), color = Color.White, fontSize = if (p.layout == "gallery") QtType.Title2.fontSize else QtType.LargeTitle.fontSize, lineHeight = 34.sp)
                    if (p.date) Text(SimpleDateFormat("M月d日  EEEE", Locale.CHINA).format(clock), color = Color.White, fontSize = QtType.Caption.fontSize)
                    if (p.weather) Text("天气待同步", color = Color.White, fontSize = QtType.Caption.fontSize)
                }
                Column(Modifier.align(Alignment.TopEnd).padding(top = height * .15f, end = width * .06f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                    if (p.input) QtIcon(Glyph.Tv, color = Color.White, size = 13.dp)
                    if (p.network) QtIcon(Glyph.Link, color = Color.White, size = 13.dp)
                    if (p.settings) QtIcon(Glyph.Settings, color = Color.White, size = 13.dp)
                }
                if (p.homeApps) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = height * .07f).clip(RoundedCornerShape(12.dp))
                    .background(if (p.dock) TvPreviewColors.Surface.copy(alpha = .4f) else Color.Transparent).padding(start = QtSpacing.Related, end = QtSpacing.Related, top = QtSpacing.Text, bottom = QtSpacing.Inline), horizontalArrangement = Arrangement.spacedBy(if (p.layout == "gallery") 18.dp else 14.dp)) {
                    repeat(4) { PreviewApp(it, p.appTitles) }
                }
            }
        }
        Text(source, color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    }
}
@Composable private fun PreviewApp(index: Int, title: Boolean) {
    // Neutral slots illustrate visibility/layout; the TV's app placement has not been read.
    val colors = listOf(0xFFAF52DE, 0xFF007AFF, 0xFFFF9500, 0xFF007AFF, 0xFF007AFF, 0xFF8E8E93, 0xFF8E8E93, 0xFF30B85B)
    Column(Modifier.width(42.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
        QtIconBox(Glyph.Apps, Color(colors[index]), size = 30.dp, iconSize = 19.dp)
        if (title) Text("应用 ${index + 1}", color = Color.White, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, maxLines = 1, modifier = Modifier.wrapContentWidth(unbounded = true))
    }
}
@Composable fun MediaPicture(media: PersonalMedia?, modifier: Modifier, play: Boolean = false, sound: Boolean = false) {
    val context = LocalContext.current
    val uri = media?.uri.orEmpty()
    val currentSound by rememberUpdatedState(sound)
    if (uri.isNotBlank() && media?.kind == "video" && media.previewKind == "full" && play) {
        key(uri) {
        val owner = LocalLifecycleOwner.current
        var view by remember { mutableStateOf<VideoView?>(null) }
        var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
        AndroidView(factory = { VideoView(it).also { video -> view = video; video.setVideoURI(Uri.parse(uri)); video.setOnPreparedListener { prepared -> player = prepared; prepared.isLooping = true
            prepared.setVolume(if (currentSound) 1f else 0f, if (currentSound) 1f else 0f)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) video.start()
        } } }, modifier = modifier, update = { player?.setVolume(if (sound) 1f else 0f, if (sound) 1f else 0f) })
        DisposableEffect(owner, uri) {
            val observer = LifecycleEventObserver { _, event -> when (event) {
                Lifecycle.Event.ON_RESUME -> view?.start()
                Lifecycle.Event.ON_PAUSE -> view?.pause()
                else -> Unit
            } }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer); view?.stopPlayback(); player = null }
        }
        }
    } else if (uri.isNotBlank()) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { runCatching { loadBitmap(context, Uri.parse(uri), media?.kind == "video" && media.previewKind == "full") }.getOrNull() } }
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
        else Box(modifier.background(TvPreviewColors.Surface), contentAlignment = Alignment.Center) { QtIcon(if (media?.kind == "video") Glyph.Video else Glyph.Image, color = Color.White) }
    } else if (media?.id in listOf("coast", "mountains")) {
        Image(painterResource(if (media?.id == "mountains") R.drawable.personal_mountains else R.drawable.personal_coast), null, modifier, contentScale = ContentScale.Crop)
    } else Box(modifier.background(Brush.radialGradient(listOf(TvPreviewColors.Glow, TvPreviewColors.Night, TvPreviewColors.Shadow))), contentAlignment = Alignment.Center) {
        if (media?.id == "daily") QtIcon(Glyph.Image, color = Color.White)
    }
}
private fun loadBitmap(context: android.content.Context, uri: Uri, video: Boolean): android.graphics.Bitmap? {
    if (video) { val retriever = MediaMetadataRetriever(); return try { retriever.setDataSource(context, uri)
        if (android.os.Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1280, 720) else retriever.getFrameAtTime(0)
    } finally { retriever.release() } }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth in 1..30000 && bounds.outHeight in 1..30000) { "图片尺寸无法读取或过大" }
    val sample = BitmapFactory.Options().apply { inSampleSize = 1; while (bounds.outWidth / inSampleSize > 1280 || bounds.outHeight / inSampleSize > 1280) inSampleSize *= 2 }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, sample) }
}
