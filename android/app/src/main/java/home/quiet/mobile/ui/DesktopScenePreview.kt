package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.TvBridgeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class DesktopPreviewScene(val label: String) {
    Home("首屏预览"), Second("第二屏预览"), Saver("屏保预览")
}

internal fun desktopPreviewScene(category: String) = when (category) {
    "second" -> DesktopPreviewScene.Second
    "saver" -> DesktopPreviewScene.Saver
    else -> DesktopPreviewScene.Home
}

internal fun TvBridgeFrame.previewApps(second: Boolean): List<JSONObject> {
    val visible = homeApps().filter { app ->
        app.optString("id").isNotBlank() && !app.optBoolean("hidden") &&
            !app.optBoolean("disabled") && !app.optBoolean("removed")
    }.associateBy { it.optString("id") }
    val pinned = list("dock", "dockApps").mapNotNull(visible::get)
        .take(int("dock", "dockLimit", 5).coerceIn(0, 12))
    val dockVisible = bool("appearance", "homeApps", true)
    if (!second) return pinned.takeIf { dockVisible }.orEmpty()
    val orderedIds = (list("dock", "gridOrder") + visible.keys).distinct()
    val excluded = if (dockVisible && bool("appearance", "secondHideHomeApps")) pinned.map { it.optString("id") }.toSet()
        else emptySet()
    return orderedIds.filterNot(excluded::contains).mapNotNull(visible::get)
}

internal data class PreviewWall(val ids: List<String>, val revision: String, val movies: Boolean) {
    fun grid(): Pair<Int, Int> {
        val count = ids.size
        if (!movies) {
            val columns = if (count <= 2) 1 else if (count <= 6) 2 else if (count <= 12) 3 else 4
            val rows = if (count <= 3) 1 else if (count <= 9) 2 else if (count <= 16) 3 else 4
            return columns to rows
        }
        val rows = if (count <= 6) 1 else if (count < 18) 2 else 3
        val columns = if (count >= 24) 8 else if (rows == 3) maxOf(6, (count - 1) / 3) else minOf(6, count / rows)
        return columns to rows
    }

    fun path(id: String): String = if (movies) "/api/resources/movie-wall/${Uri.encode(id)}"
        else "/wallpaper/${Uri.encode(id)}"
}

internal fun TvBridgeFrame.previewWall(movies: Boolean): PreviewWall {
    val wall = domain("movieWall").optJSONObject("movieWall")
    val ids = if (movies) {
        val array = wall?.optJSONArray("ids") ?: JSONArray()
        (0 until array.length()).map { array.optString(it) }
    } else {
        wallpapers().filter { it.optString("kind") == "image" && !it.optBoolean("video") }
            .map { it.optString("id") }.filter { it.startsWith("user-") }
    }
    val revision = if (movies) wall?.optString("revision").orEmpty() else domainRevision("catalog")
    return PreviewWall(ids.filter(String::isNotBlank).distinct(), revision, movies)
}

@Composable
internal fun DesktopScenePreview(scene: DesktopPreviewScene, bridge: TvBridgeState, model: AssistantViewModel, refresh: Int) {
    val c = LocalPrototypeColors.current
    val frame = bridge.frame
    val session = bridge.session
    val outline = RoundedCornerShape(14.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(outline).border(0.5.dp, c.line, outline)
            .background(TvPreviewColors.Night).semantics { contentDescription = scene.label },
        contentAlignment = Alignment.Center,
    ) {
        if (!bridge.connected || frame == null || session == null) {
            SceneText(if (bridge.status == "CONNECTING") "正在读取电视设置…" else "电视预览暂不可用", maxWidth * .035f)
            return@BoxWithConstraints
        }
        val source = SceneArtworkSource(model, session, refresh)
        val saver = scene == DesktopPreviewScene.Saver
        val second = scene == DesktopPreviewScene.Second
        val mode = frame.str("screensaver", "saverContent", "follow")
        val clockOnly = saver && mode in setOf("clock", "flip-clock")
        val wallMode = saver && mode in setOf("wall", "movie-wall")
        val custom = saver && mode == "custom"
        val wallpaper = frame.str("wallpaper", "wallpaper")
        val imageId = if (custom) frame.str("screensaver", "saverMedia") else wallpaper
        if (!clockOnly && !wallMode && imageId.isNotBlank() && imageId != "blank") {
            val weather = !custom && frame.str("wallpaper", "wallMode") == "weather"
            val path = if (weather) "/wallpaper/__current-background" else "/wallpaper/${Uri.encode(imageId)}"
            val imageRevision = when {
                custom -> frame.domainRevision("catalog")
                weather -> frame.domainRevision("weatherInfo") + frame.domainRevision("wallpaper")
                else -> frame.str("wallpaper", "previewKey")
            }
            val posterVersion = frame.wallpapers().firstOrNull { it.optString("id") == imageId }?.optString("posterVersion").orEmpty()
            val prefix = if (second) "second" else "home"
            val brightness = if (saver) 100 else bridge.previewValue(frame, "appearance", "${prefix}Brightness", 100)
            val blur = if (saver) 0 else bridge.previewValue(frame, "appearance", "${prefix}Blur", 0)
            SceneImage(source, path, if (weather) imageRevision else "$imageRevision:$posterVersion", 1050, Modifier.fillMaxSize().blur(maxWidth * (blur.coerceIn(0, 100) / 2000f)))
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = (100 - brightness.coerceIn(20, 100)) / 100f)))
        }
        when (scene) {
            DesktopPreviewScene.Home -> HomeScene(frame, bridge, source, maxWidth, maxHeight)
            DesktopPreviewScene.Second -> SecondScene(frame, source, maxWidth)
            DesktopPreviewScene.Saver -> {
                val wall = if (wallMode) frame.previewWall(mode == "movie-wall") else null
                if (wall?.ids?.isEmpty() == true) {
                    SceneText(if (wall.movies) "同步电影海报后即可预览" else "上传静态壁纸后即可预览", maxWidth * .035f)
                } else {
                    if (wall != null) WallScene(wall, source, maxWidth, maxHeight)
                    SaverScene(frame, mode, maxWidth)
                }
            }
        }
    }
}

private data class SceneArtworkSource(val model: AssistantViewModel, val session: TvBridgeSession, val refresh: Int) {
    suspend fun artwork(path: String, revision: String, maxWidth: Int): ImageBitmap? {
        if (path.isBlank()) return null
        val bytes = model.bridgeFetchImage(path, revision, expected = session) ?: return null
        return withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (options.outWidth / options.inSampleSize > maxWidth * 2) options.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    }
}

@Composable
private fun SceneImage(
    source: SceneArtworkSource,
    path: String,
    revision: String,
    maxWidth: Int,
    modifier: Modifier,
    scale: ContentScale = ContentScale.Crop,
    fallback: @Composable () -> Unit = {},
) {
    var bitmap by remember(source.session, path, revision, maxWidth) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(source, path, revision, maxWidth) {
        if (bitmap == null) bitmap = source.artwork(path, revision, maxWidth)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image == null) fallback()
        else Image(image, null, Modifier.fillMaxSize(), contentScale = scale)
    }
}

private fun TvBridgeState.previewValue(frame: TvBridgeFrame, domain: String, field: String, fallback: Int) =
    pendingAdjustments[domain to field] ?: frame.int(domain, field, fallback)

@Composable
private fun BoxScope.HomeScene(frame: TvBridgeFrame, bridge: TvBridgeState, source: SceneArtworkSource, width: Dp, height: Dp) {
    val gallery = frame.str("appearance", "layout") == "gallery"
    val time = previewTime(frame, frame.bool("appearance", "showSeconds"))
    val apps = remember(frame.metadata, frame.domain("dock"), frame.bool("appearance", "homeApps", true)) { frame.previewApps(false) }
    val showName = frame.str("appearance", "appNames")
    val shape = frame.str("appearance", "iconShape", "rectangle")
    val cardRatio = if (shape == "rectangle") 16f / 9f else 1f
    val dockScale = bridge.previewValue(frame, "dock", "dockScale", 100).coerceIn(70, 130) / 100f
    val base = when (frame.str("appearance", "iconSize")) {
        "small" -> .116f
        "large" -> .175f
        else -> .150f
    }
    val cardWidth = width * minOf(base * dockScale, .81f / apps.size.coerceAtLeast(1), .31f * cardRatio)
    val timeStyle = frame.str("appearance", "clockStyle")
    val weather = frame.str("weatherInfo", "weatherText")
    Column(
        Modifier.align(if (gallery) Alignment.TopCenter else Alignment.TopStart).padding(width * .035f),
        horizontalAlignment = if (gallery) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(width * .006f),
    ) {
        val avatar = frame.str("greeting", "avatar")
        val greeting = frame.str("greeting", "greeting").ifBlank { frame.str("greeting", "automaticGreeting") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(width * .013f)) {
            if (frame.bool("greeting", "showAvatar") && avatar.isNotBlank()) {
                SceneImage(source, avatar, "", 112, Modifier.size(width * .048f).clip(CircleShape))
            }
            if (frame.bool("greeting", "showGreeting", true) && greeting.isNotBlank()) SceneText(greeting, width * .025f)
            if (!gallery && frame.bool("weather", "weatherEnabled", true) && weather.isNotBlank()) SceneText(weather, width * .022f)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(width * .018f)) {
            if (frame.bool("appearance", "showTime", true)) {
                if (gallery && timeStyle.startsWith("analog")) {
                    SceneClock(time.toLocalTime(), width * .13f, timeStyle == "analog-dark")
                } else {
                    SceneText(time.format(if (frame.bool("appearance", "showSeconds")) clockWithSeconds else clockMinutes), width * .09f)
                }
            }
            if (frame.bool("appearance", "showDate", true)) {
                Column {
                    SceneText(time.format(dateLabel), width * .024f)
                    if (frame.bool("appearance", "showLunarDate") && frame.str("appearance", "lunarDate").isNotBlank()) {
                        SceneText(frame.str("appearance", "lunarDate"), width * .021f)
                    }
                }
            }
        }
        if (gallery && frame.bool("weather", "weatherEnabled", true) && weather.isNotBlank()) SceneText(weather, width * .022f)
        if (frame.bool("appearance", "showHomeQuote")) {
            val quote = frame.domain("appearance").optJSONObject("dailyQuote")
            quote?.optString("text")?.takeIf(String::isNotBlank)?.let { SceneText(it, width * .02f) }
        }
    }
    if (frame.str("buttons", "quickControlVisibility") != "focus") {
        QtIcon(Glyph.Tv, Modifier.align(Alignment.TopEnd).padding(width * .032f).clip(CircleShape)
            .background(Color.Black.copy(alpha = .25f)).padding(width * .012f), Color.White, width * .025f)
    }
    if (apps.isNotEmpty()) {
        val backdrop = if (frame.bool("dock", "dockBackground")) Color.Black.copy(alpha = .26f) else Color.Transparent
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = height * .074f),
            horizontalAlignment = if (showName == "top-left") Alignment.Start else Alignment.CenterHorizontally,
        ) {
            if (showName == "top-left") SceneText(apps.first().optString("name"), width * .023f)
            Row(
                Modifier.clip(RoundedCornerShape(width * .025f)).background(backdrop).padding(width * .012f),
                horizontalArrangement = Arrangement.spacedBy(width * .012f),
            ) {
                apps.forEach { app -> AppSceneCard(app, source, cardWidth, shape, showName == "below", width * .02f) }
            }
        }
    }
}

@Composable
private fun BoxScope.SecondScene(frame: TvBridgeFrame, source: SceneArtworkSource, width: Dp) {
    val shape = frame.str("appearance", "iconShape", "rectangle")
    val columns = if (shape == "rectangle") when (frame.str("appearance", "iconSize")) {
        "small" -> 6
        "large" -> 4
        else -> 5
    } else 7
    val names = frame.bool("appearance", "secondNames")
    val apps = remember(frame.metadata, frame.domain("dock"), frame.domain("appearance")) { frame.previewApps(true) }
    val cardWidth = width * (if (shape == "rectangle") .82f else .70f) / columns
    Column(
        Modifier.align(Alignment.TopStart).padding(start = width * .053f, top = width * .045f),
        verticalArrangement = Arrangement.spacedBy(width * .022f),
    ) {
        apps.take(columns * if (shape == "rectangle") 3 else 4).chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(width * .02f)) {
                row.forEach { app -> AppSceneCard(app, source, cardWidth, shape, names, width * .021f) }
            }
        }
    }
}

@Composable
private fun AppSceneCard(app: JSONObject, source: SceneArtworkSource, width: Dp, shape: String, showName: Boolean, labelSize: Dp) {
    val round = if (shape == "circle") CircleShape else RoundedCornerShape(width * .14f)
    val ratio = if (shape == "rectangle") 16f / 9f else 1f
    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        SceneImage(source, app.optString("cover", app.optString("icon")), "", 190,
            Modifier.fillMaxWidth().aspectRatio(ratio).clip(round).background(Color.Black.copy(alpha = .36f)),
            scale = if (app.optString("coverFit") == "contain") ContentScale.Fit else ContentScale.Crop) {
            SceneText(app.optString("name"), labelSize)
        }
        if (showName) SceneText(app.optString("name"), labelSize)
    }
}

@Composable
private fun BoxScope.WallScene(wall: PreviewWall, source: SceneArtworkSource, width: Dp, height: Dp) {
    val (columns, rows) = wall.grid()
    if (columns == 0 || rows == 0) return
    val count = columns * rows
    val widthRatio = if (wall.movies) minOf(1f, (columns * 2f / (rows * 3f)) / (16f / 9f)) else 1f
    val wallWidth = width * widthRatio
    val wallHeight = if (wall.movies) wallWidth / (columns * 2f / (rows * 3f)) else height
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val cells = remember(source.session, wall) { wall.ids.take(count).toMutableStateList() }
    LaunchedEffect(lifecycle, source, wall) {
        if (wall.ids.size <= count) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var slot = 0
            var next = count
            while (true) {
                delay(5000)
                val id = wall.ids[next]
                if (id !in cells && source.model.bridgeFetchImage(wall.path(id), wall.revision, source.session) != null) {
                    cells[slot] = id
                    slot = (slot + 1) % count
                }
                next = (next + 1) % wall.ids.size
            }
        }
    }
    Column(Modifier.align(Alignment.Center).width(wallWidth).height(wallHeight)) {
        cells.toList().chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(wallHeight / rows)) {
                row.forEach { id ->
                    SceneImage(source, wall.path(id), wall.revision, if (wall.movies) 196 else 300,
                        Modifier.width(wallWidth / columns).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun BoxScope.SaverScene(frame: TvBridgeFrame, mode: String, width: Dp) {
    val flip = mode == "flip-clock"
    val clockOnly = mode == "clock" || flip
    val showSeconds = (flip && frame.bool("screensaver", "saverFlipSeconds")) ||
        (mode == "clock" && frame.bool("screensaver", "saverSeconds"))
    val time = previewTime(frame, showSeconds)
    val position = if (flip) Alignment.Center else previewPosition(frame.str("screensaver", "saverClockPosition", "center"))
    val weather = frame.str("weatherInfo", "weatherText")
    if (frame.bool("screensaver", "saverClock", true) || clockOnly) {
        Column(Modifier.align(position).padding(width * .035f), horizontalAlignment = Alignment.CenterHorizontally) {
            val analog = mode == "clock" && frame.bool("screensaver", "saverAnalogClock")
            val largeDate = mode == "clock" && frame.str("screensaver", "saverDigitalLayout") == "large-date"
            if (largeDate) SceneText(time.format(dateLabel), width * .074f)
            if (analog) SceneClock(time.toLocalTime(), width * .26f, false)
            else {
                val label = time.format(if (showSeconds && !largeDate) clockWithSeconds else clockMinutes)
                if (flip) {
                    Row(horizontalArrangement = Arrangement.spacedBy(width * .01f)) {
                        label.split(':').forEach { digits ->
                            Box(Modifier.clip(RoundedCornerShape(width * .018f)).background(Color(0xFF25252A))
                                .padding(horizontal = width * .026f, vertical = width * .015f)) {
                                SceneText(digits, width * .115f)
                            }
                        }
                    }
                } else SceneText(label, width * if (largeDate) .042f else .134f)
            }
            if (mode == "clock" && frame.bool("screensaver", "saverCalendar") && !largeDate) {
                SceneText(time.format(dateLabel), width * .03f)
            }
        }
    }
    if (frame.bool("screensaver", "saverWeather") && weather.isNotBlank()) {
        val weatherPosition = previewPosition(frame.str("screensaver", "saverWeatherPosition", "bottom-left"))
        SceneText(weather, width * .027f, Modifier.align(weatherPosition)
            .offset(y = if (weatherPosition == position) width * .12f else 0.dp).padding(width * .035f))
    }
    if (!clockOnly && frame.bool("appearance", "showScreensaverQuote")) {
        frame.domain("appearance").optJSONObject("dailyQuote")?.optString("text")?.takeIf(String::isNotBlank)?.let {
            SceneText(it, width * .022f, Modifier.align(Alignment.BottomCenter).padding(width * .026f))
        }
    }
}

private fun previewPosition(value: String) = when (value) {
    "top-left" -> Alignment.TopStart
    "top-right" -> Alignment.TopEnd
    "bottom-left" -> Alignment.BottomStart
    "bottom-right" -> Alignment.BottomEnd
    else -> Alignment.Center
}

private val clockMinutes = DateTimeFormatter.ofPattern("HH:mm")
private val clockWithSeconds = DateTimeFormatter.ofPattern("HH:mm:ss")
private val dateLabel = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)

@Composable
private fun previewTime(frame: TvBridgeFrame, seconds: Boolean): ZonedDateTime {
    val timeZone = frame.metadata.optString("timeZone")
    val zone = remember(timeZone) { runCatching { ZoneId.of(timeZone) }.getOrDefault(ZoneId.systemDefault()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember(zone) { mutableStateOf(ZonedDateTime.now(zone)) }
    LaunchedEffect(lifecycle, zone, seconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val period = if (seconds) 1000L else 60000L
            while (true) {
                now = ZonedDateTime.now(zone)
                delay(period - Math.floorMod(System.currentTimeMillis(), period))
            }
        }
    }
    return now
}

@Composable
private fun SceneClock(time: LocalTime, width: Dp, dark: Boolean) {
    Canvas(Modifier.size(width)) {
        val ink = if (dark) Color.White else Color(0xFF212126)
        drawCircle(if (dark) Color(0xFF242429) else Color.White)
        fun point(fraction: Float, length: Float): Offset {
            val angle = fraction * 2 * PI - PI / 2
            return center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * size.width * length
        }
        repeat(12) { mark -> drawLine(ink, point(mark / 12f, .41f), point(mark / 12f, .45f), size.width * .013f) }
        drawLine(ink, center, point((time.hour % 12 + time.minute / 60f) / 12f, .23f), size.width * .034f, StrokeCap.Round)
        drawLine(ink, center, point(time.minute / 60f, .35f), size.width * .023f, StrokeCap.Round)
        drawCircle(ink, size.width * .024f)
    }
}

@Composable
private fun SceneText(text: String, font: Dp, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontSize = with(LocalDensity.current) { font.toSp() }, fontWeight = FontWeight.Medium,
        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = .8f), Offset(0f, 1f), 4f)))
}
