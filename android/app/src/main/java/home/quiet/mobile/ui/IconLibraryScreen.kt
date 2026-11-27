package home.quiet.mobile.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

private val iconNames = mapOf(
    "apple" to "苹果风格", "flat" to "扁平化", "soft" to "轻拟物", "3d" to "3D 风格", "pixel" to "像素风",
    "icon" to "纯图标", "text" to "文字＋图标", "transparent" to "透明背景",
    "rectangle" to "圆角矩形", "square" to "圆角正方形", "circle" to "圆形",
)

private fun JSONArray?.objects() = this?.let { array ->
    (0 until array.length()).mapNotNull(array::optJSONObject)
}.orEmpty()

private fun JSONArray?.strings() = this?.let { array ->
    (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
}.orEmpty()

private data class IconQuery(val style: String, val shape: String, val form: String, val revision: Long) {
    fun json() = JSONObject().put("style", style).put("shape", shape).put("form", form)
    fun resource(id: String, preview: Boolean = false): String =
        "/api/resources/icon-library/$style/$id/$shape/$form/${if (preview) "preview" else "thumb"}?v=$revision"
}

@Composable
internal fun IconLibraryScreen(state: AssistantState, model: AssistantViewModel, pkg: String?, connect: () -> Unit) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        Column(Modifier.fillMaxWidth().padding(QtSpacing.Content)) {
            QtEmpty(if (state.device == null) "连接电视后读取图标库" else bridge.message, illustration = EmptyIllustration.Apps)
            QtGap()
            if (state.device == null) QtButton("连接电视", onClick = connect)
            else QtButton("重新读取", enabled = !bridge.syncing) { model.connectTvBridge() }
        }
        return
    }
    key(bridge.session, frame.generation, pkg) {
        IconLibraryContent(state, frame, model, pkg)
    }
}

@Composable
private fun IconLibraryContent(state: AssistantState, frame: TvBridgeFrame, model: AssistantViewModel, pkg: String?) {
    val c = LocalPrototypeColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val confirmation = LocalConfirmation.current
    val catalog = frame.metadata.optJSONObject("iconLibrary")
    val revision = catalog?.optLong("revision") ?: 0
    val styles = catalog?.optJSONArray("styles").strings()
    val names = catalog?.optJSONObject("styleNames")
    val targets = frame.iconTargets().associateBy { it.optString("id") }
    val target = pkg?.let(targets::get)
    val shape = frame.str("appearance", "iconShape").takeIf { it in setOf("rectangle", "square", "circle") } ?: "rectangle"
    val forms = if (shape == "rectangle") listOf("icon", "text", "transparent") else listOf("icon", "transparent")
    var requestedStyle by rememberSaveable { mutableStateOf("apple") }
    var requestedForm by rememberSaveable { mutableStateOf("text") }
    val style = requestedStyle.takeIf(styles::contains) ?: styles.firstOrNull().orEmpty()
    val form = requestedForm.takeIf(forms::contains) ?: forms.first()
    val query = IconQuery(style, shape, form, revision)
    val currentQuery by rememberUpdatedState(query)
    val enabled = state.device?.uniqueIdentity == true && !state.busy && !state.tvBridge.syncing
    var requested by remember { mutableStateOf<IconQuery?>(null) }
    var result by remember { mutableStateOf<Pair<IconQuery, JSONObject>?>(null) }
    var coverCustom by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable(style, shape, form, revision) { mutableStateOf("") }
    var selectedCoverKey by rememberSaveable(style, shape, form, revision) { mutableStateOf("") }
    var crop by remember { mutableStateOf<Bitmap?>(null) }
    var cropTarget by remember { mutableStateOf("") }
    var preparing by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf<String?>(null) }
    val match = result?.takeIf { it.first == query }?.second
    val rows = match?.optJSONArray("rows").objects()
    val candidates = remember(catalog, query) {
        catalog?.optJSONArray("items").objects().filter { item ->
            item.optString("style") == style && (item.optJSONArray("variants")?.objects()?.any {
                it.optString("shape") == shape && it.optString("form") == form
            } ?: true)
        }
    }
    val selected = candidates.firstOrNull { it.optString("id") == selectedId }
    val selectedPreview = selected?.let { query.resource(selectedId, preview = true) }.orEmpty()
    val coverKey = target?.optString("coverKey").orEmpty()
    val previewReady by produceState(false, selectedPreview, coverKey) {
        value = false
        if (selectedPreview.isNotBlank() && selectedCoverKey == coverKey) {
            val bytes = model.bridgeFetchImage(selectedPreview)
            if (bytes != null) value = withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                bounds.outWidth > 0 && bounds.outHeight > 0
            }
        }
    }
    LaunchedEffect(enabled, query, requested) {
        if (pkg != null || !enabled || style.isBlank() || revision <= 0 || requested == query) return@LaunchedEffect
        delay(180)
        requested = query
        model.bridgeApply("icons", "match", query.json()) { receipt ->
            val plan = receipt?.optJSONObject("operation")
            if (currentQuery == query && plan != null && plan.optLong("catalogVersion") == revision &&
                plan.optString("planId").isNotBlank()) result = query to plan
        }
    }
    val updates = rows.filter { row ->
        val custom = row.optBoolean("custom")
        row.optString("id").isNotBlank() && row.optString("status") != "current" &&
            (row.optString("status") == "ready" && !custom ||
                coverCustom && custom && row.optBoolean("automatic") && row.optJSONArray("candidates")?.length() == 1)
    }
    fun matchingTarget(): Boolean {
        val live = model.state.value
        return live.matchesConfirmation(state) && live.tvBridge.session == state.tvBridge.session &&
            live.tvBridge.frame?.str("appearance", "iconShape").orEmpty().ifBlank { "rectangle" } == shape &&
            live.tvBridge.frame?.iconTargets()?.any { it.optString("id") == pkg && it.optString("coverKey") == coverKey } == true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && target != null && matchingTarget()) {
            preparing = true
            imageError = null
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { readIconSource(context.contentResolver, uri) }.getOrNull()
                }
                preparing = false
                if (!matchingTarget()) return@launch
                if (bitmap == null) imageError = "无法读取所选图片"
                else {
                    cropTarget = "$pkg|$shape|$coverKey"
                    crop = bitmap
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = QtSpacing.Content)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = QtSpacing.Related),
            verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            if (pkg == null) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("图标风格", style = QtType.Headline, color = c.ink, modifier = Modifier.weight(1f))
                    QtTextButton("刷新", icon = Glyph.Refresh, enabled = enabled, modifier = Modifier) {
                        result = null
                        requested = null
                        model.bridgeApply("icons", "refresh", JSONObject())
                    }
                }
                Text("当前桌面形状  ${iconNames.getValue(shape)}", style = QtType.Caption, color = c.muted)
            }
            if (pkg != null) item {
                if (target == null) QtNotice("此应用当前无法更换图标")
                else {
                    QtGroup {
                        Row(Modifier.fillMaxWidth().padding(QtSpacing.Content),
                            horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                IconArtwork(target.optString("cover").ifBlank { target.optString("icon") }, model, shape, Modifier.fillMaxWidth())
                                Text("当前图标", color = c.muted, style = QtType.Caption)
                            }
                            QtIcon(Glyph.Right, color = c.muted, size = 18.dp)
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                IconArtwork(selectedPreview, model, shape, Modifier.fillMaxWidth())
                                Text(selected?.optString("name") ?: "选择后预览", color = c.muted, style = QtType.Caption,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            QtTextButton(if (preparing) "正在读取图片" else "相册上传裁剪", icon = Glyph.Upload, modifier = Modifier,
                                enabled = enabled && !preparing && coverKey.isNotBlank()) { picker.launch("image/*") }
                            QtTextButton("恢复默认", modifier = Modifier, enabled = enabled && coverKey.isNotBlank() && target.optBoolean("customCover")) {
                                confirmation.ask(ConfirmationContent("恢复默认图标？", confirmationDevice(state) +
                                    ("目标应用" to target.optString("name", pkg)), "此应用的自定义图标将被移除。", "恢复默认"),
                                    { matchingTarget() }) {
                                    model.bridgeApply("icons", "restore", JSONObject().put("package", pkg).put("coverKey", coverKey)) {
                                        selectedId = ""
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (styles.isNotEmpty()) item {
                IconChoiceRow("图标风格", styles, style, { names?.optString(it)?.takeIf(String::isNotBlank) ?: iconNames[it] ?: it },
                    enabled) { requestedStyle = it }
                QtGap(QtSpacing.Text)
                IconChoiceRow("呈现形式", forms, form, { iconNames.getValue(it) }, enabled) { requestedForm = it }
            }
            if (pkg == null) {
                item { QtSection("匹配预览（${updates.size} 个应用将被更新）") }
                if (rows.isEmpty()) item {
                    val message = when {
                        styles.isEmpty() -> catalog?.optString("problem").orEmpty().ifBlank { "图标库尚未读取" }
                        state.tvBridge.syncing -> "正在匹配图标"
                        match == null -> "匹配结果尚未读取"
                        else -> "此组合暂无匹配应用"
                    }
                    QtEmpty(message, illustration = EmptyIllustration.Apps)
                }
                items((rows.size + 2) / 3) { index ->
                    IconGridRow(rows.drop(index * 3).take(3)) { row, modifier ->
                        val id = row.optString("id")
                        val pkgId = row.optString("package")
                        val current = targets[pkgId]
                        val willUpdate = row in updates
                        IconTile(row.optString("name", pkgId),
                            if (willUpdate) query.resource(id) else current?.optString("cover")?.ifBlank { current.optString("icon") }.orEmpty(),
                            model, shape, modifier, note = when {
                                row.optBoolean("custom") && !willUpdate -> "保留自定义"
                                row.optString("status") == "current" -> "已是当前图标"
                                else -> null
                            })
                    }
                }
                item {
                    QtGroup {
                        QtRow("覆盖已有自定义图标", last = true, trailing = {
                            QtSwitch(coverCustom, "覆盖已有自定义图标", enabled && match != null) { coverCustom = it }
                        })
                    }
                }
            } else {
                if (candidates.isEmpty()) item {
                    QtEmpty(catalog?.optString("problem").orEmpty().ifBlank { "当前组合暂无图标" }, illustration = EmptyIllustration.Apps)
                }
                items((candidates.size + 2) / 3) { index ->
                    IconGridRow(candidates.drop(index * 3).take(3)) { item, modifier ->
                        val id = item.optString("id")
                        IconTile(item.optString("name", id), query.resource(id), model, shape, modifier, selected = id == selectedId,
                            choose = if (enabled && coverKey.isNotBlank()) ({
                                selectedId = id
                                selectedCoverKey = coverKey
                            }) else null)
                    }
                }
            }
            imageError?.let { message -> item { QtNotice(message, true) } }
            state.error?.let { message -> item { QtNotice(message, true) } }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = QtSpacing.Text)) {
            if (pkg == null) {
                QtButton("一键批量替换（${updates.size} 个应用）", enabled = enabled && updates.isNotEmpty() && match != null) {
                    val plan = match ?: return@QtButton
                    val selection = JSONArray(updates.map { row ->
                        JSONObject().put("package", row.optString("package")).put("id", row.optString("id"))
                    })
                    val payload = JSONObject().put("planId", plan.optString("planId"))
                        .put("requestId", UUID.randomUUID().toString().replace("-", "")).put("coverCustom", coverCustom).put("selected", selection)
                    confirmation.ask(ConfirmationContent("批量替换 ${updates.size} 个应用的图标？", confirmationDevice(state),
                        "将使用当前匹配预览中的图标。", "批量替换"),
                        { it.matchesConfirmation(state) && it.tvBridge.session == state.tvBridge.session &&
                            it.tvBridge.frame?.domainRevision("icons") == frame.domainRevision("icons") }) {
                        model.bridgeApply("icons", "batch", payload) { requested = null; result = null }
                    }
                }
            } else {
                QtButton("应用此图标", enabled = enabled && previewReady && selected != null &&
                    coverKey.isNotBlank() && coverKey == selectedCoverKey) {
                    if (matchingTarget()) {
                        model.bridgeApply("icons", "apply", query.json().put("package", pkg).put("id", selectedId)
                            .put("coverKey", coverKey).put("catalogVersion", revision)) { selectedId = "" }
                    }
                }
            }
        }
    }
    crop?.let { source ->
        IconCropSheet(source, shape, { crop = null }) { cropped ->
            if (!matchingTarget() || model.state.value.tvBridge.syncing) return@IconCropSheet
            crop = null
            val destination = cropTarget
            scope.launch {
                imageError = null
                try {
                    val file = withContext(Dispatchers.IO) {
                        File.createTempFile("quiet-icon-", ".png", context.cacheDir).also { output ->
                            try {
                                output.outputStream().use { check(cropped.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            } catch (error: Exception) {
                                output.delete()
                                throw error
                            }
                        }
                    }
                    if (!matchingTarget()) file.delete()
                    else model.bridgeUpload(Uri.fromFile(file), "icon", "app-icon.png", destination,
                        onFinished = { file.delete() })
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    imageError = "无法保存裁剪后的图片"
                } finally {
                    if (cropped !== source) cropped.recycle()
                }
            }
        }
    }
}

@Composable
private fun IconChoiceRow(label: String, values: List<String>, current: String, title: (String) -> String,
                          enabled: Boolean, select: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        values.forEach { value ->
            val active = value == current
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button) { select(value) },
                contentAlignment = Alignment.Center) {
                Text(title(value), Modifier.clip(CircleShape).background(if (active) c.accent else c.surface)
                    .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text),
                    color = if (active) androidx.compose.ui.graphics.Color.White else c.ink, style = QtType.Footnote,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun IconGridRow(items: List<JSONObject>, tile: @Composable (JSONObject, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        items.forEach { tile(it, Modifier.weight(1f)) }
        repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun IconTile(name: String, path: String, model: AssistantViewModel, shape: String, modifier: Modifier,
                     note: String? = null, selected: Boolean = false, choose: (() -> Unit)? = null) {
    val c = LocalPrototypeColors.current
    val rounded = RoundedCornerShape(12.dp)
    Column(modifier.heightIn(min = 105.dp).clip(rounded).background(c.surface)
        .then(if (selected) Modifier.border(1.5.dp, c.accent, rounded) else Modifier)
        .then(if (choose != null) Modifier.clickable(role = Role.Button, onClick = choose) else Modifier)
        .padding(QtSpacing.Text), horizontalAlignment = Alignment.CenterHorizontally) {
        IconArtwork(path, model, shape, Modifier.fillMaxWidth().height(53.dp))
        QtGap(QtSpacing.Inline)
        Text(name, style = QtType.Caption, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = QtType.Caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun IconArtwork(path: String, model: AssistantViewModel, shape: String, modifier: Modifier) {
    val outline = if (shape == "circle") CircleShape else RoundedCornerShape(8.dp)
    BridgeImage(path, model, modifier.aspectRatio(if (shape == "rectangle") 16f / 9f else 1f).clip(outline),
        contentScale = ContentScale.Fit) {
        QtIcon(Glyph.Image, color = LocalPrototypeColors.current.muted, size = 22.dp)
    }
}

private fun readIconSource(resolver: ContentResolver, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = maxOf(info.size.width, info.size.height).coerceAtLeast(2048) / 2048f
        decoder.setTargetSize((info.size.width / scale).toInt().coerceAtLeast(1), (info.size.height / scale).toInt().coerceAtLeast(1))
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}

@Composable
private fun IconCropSheet(source: Bitmap, shape: String, close: () -> Unit, confirm: (Bitmap) -> Unit) {
    val aspect = if (shape == "rectangle") 16f / 9f else 1f
    val image = remember(source) { source.asImageBitmap() }
    var zoom by remember(source) { mutableFloatStateOf(1f) }
    var center by remember(source) { mutableStateOf(Offset(.5f, .5f)) }
    fun rect(): Pair<IntOffset, IntSize> {
        val width = (minOf(source.width.toFloat(), source.height * aspect) / zoom).roundToInt().coerceIn(1, source.width)
        val height = (width / aspect).roundToInt().coerceIn(1, source.height)
        return IntOffset((center.x * source.width - width / 2f).roundToInt().coerceIn(0, source.width - width),
            (center.y * source.height - height / 2f).roundToInt().coerceIn(0, source.height - height)) to IntSize(width, height)
    }
    QtSheet("裁剪图标", "拖动调整位置，双指缩放。", close) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(aspect)
            .clip(if (shape == "circle") CircleShape else RoundedCornerShape(12.dp))
            .pointerInput(source, shape) {
                detectTransformGestures { _, pan, scale, _ ->
                    zoom = (zoom * scale).coerceIn(1f, 5f)
                    val (origin, cropped) = rect()
                    center = Offset(
                        ((origin.x + cropped.width / 2f - pan.x / size.width * cropped.width) / source.width).coerceIn(0f, 1f),
                        ((origin.y + cropped.height / 2f - pan.y / size.height * cropped.height) / source.height).coerceIn(0f, 1f),
                    )
                }
            }) {
            val (offset, cropped) = rect()
            drawImage(image, srcOffset = offset, srcSize = cropped,
                dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)))
        }
        QtGap(QtSpacing.Related)
        QtButton("上传此图标") {
            val (offset, size) = rect()
            confirm(Bitmap.createBitmap(source, offset.x, offset.y, size.width, size.height))
        }
    }
}
