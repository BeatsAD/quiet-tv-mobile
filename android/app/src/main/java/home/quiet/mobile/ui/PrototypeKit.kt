package home.quiet.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import kotlin.math.roundToInt
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.R

enum class Glyph(val drawable: Int) {
    Tv(R.drawable.qt_desktop), Apps(R.drawable.qt_grid), Files(R.drawable.qt_archive), Tools(R.drawable.qt_mixer_horizontal),
    Back(R.drawable.qt_chevron_left), Chevron(R.drawable.qt_chevron_right), Link(R.drawable.qt_link2), Lock(R.drawable.qt_lock_closed),
    Play(R.drawable.qt_play), Image(R.drawable.qt_image), Settings(R.drawable.qt_gear), Restore(R.drawable.qt_reset),
    Record(R.drawable.qt_file_text), Ai(R.drawable.qt_star), Info(R.drawable.qt_info_circled), Refresh(R.drawable.qt_reload),
    Bell(R.drawable.qt_bell), Plus(R.drawable.qt_plus), Home(R.drawable.qt_home), Check(R.drawable.qt_check),
    Success(R.drawable.qt_check_circled), Warning(R.drawable.qt_exclamation_triangle), Download(R.drawable.qt_download),
    Upload(R.drawable.qt_upload), Package(R.drawable.qt_box), Stop(R.drawable.qt_stop), File(R.drawable.qt_file),
    Video(R.drawable.qt_video), Share(R.drawable.qt_share1), Close(R.drawable.qt_cross2), Up(R.drawable.qt_arrow_up),
    Down(R.drawable.qt_arrow_down), Left(R.drawable.qt_arrow_left), Right(R.drawable.qt_arrow_right), Menu(R.drawable.qt_hamburger_menu), Sun(R.drawable.qt_sun),
    Backpack(R.drawable.qt_backpack), Camera(R.drawable.qt_camera), Trash(R.drawable.qt_trash),
    Code(R.drawable.qt_code), Mobile(R.drawable.qt_mobile), ActivityLog(R.drawable.qt_activity_log),
    Moon(R.drawable.qt_moon), Update(R.drawable.qt_update), ChatBubble(R.drawable.qt_chat_bubble), Tailscale(R.drawable.qt_tailscale),
}
data class PrototypeColors(val background: Color, val surface: Color, val soft: Color, val ink: Color, val muted: Color,
    val line: Color, val accent: Color, val good: Color, val warning: Color, val danger: Color)
val LocalPrototypeColors = staticCompositionLocalOf { prototypeColors(true) }
fun prototypeColors(dark: Boolean) = if (dark) PrototypeColors(Color.Black, Color(0xFF1C1C1E), Color(0xFF2C2C2E),
    Color.White, Color(0xFF98989E), Color(0xFF38383A), Color(0xFF0A84FF), Color(0xFF6ED5B3), Color(0xFFFFD18A), Color(0xFFFF9A9F))
else PrototypeColors(Color(0xFFF2F2F7), Color.White, Color(0xFFE3E3E8), Color.Black, Color(0xFF8E8E93),
    Color(0xFFD1D1D6), Color(0xFF007AFF), Color(0xFF25845F), Color(0xFF986224), Color(0xFFC3414D))

@Composable fun QtIcon(icon: Glyph, modifier: Modifier = Modifier, color: Color = LocalPrototypeColors.current.accent, size: Dp = 22.dp) {
    Icon(painterResource(icon.drawable), null, modifier.size(size), tint = color)
}
@Composable fun QtIconBox(icon: Glyph, color: Color? = null, size: Dp = 29.dp, iconSize: Dp = if (size > 40.dp) 32.dp else 20.dp) {
    val tone = color ?: when (icon) {
        Glyph.Settings, Glyph.Tools -> Color(0xFF8E8E93)
        Glyph.Ai, Glyph.Share -> Color(0xFFAF52DE)
        Glyph.Restore, Glyph.Home, Glyph.Success -> Color(0xFF30B85B)
        Glyph.Files -> Color(0xFFFF9500)
        else -> Color(0xFF007AFF)
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(if (size > 40.dp) 17.dp else 7.dp)).background(tone), contentAlignment = Alignment.Center) {
        QtIcon(icon, color = Color.White, size = iconSize)
    }
}

@Composable fun QtRangeSlider(label: String, value: Int, minimum: Int, maximum: Int, step: Int, onChange: (Int) -> Unit) {
    val c = LocalPrototypeColors.current
    val radius = with(LocalDensity.current) { 8.dp.toPx() }
    var width by remember { mutableIntStateOf(1) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    val change by rememberUpdatedState(onChange)
    fun snapped(raw: Float) = (minimum + ((raw - minimum) / step).roundToInt() * step).coerceIn(minimum, maximum)
    fun fromPosition(x: Float) {
        if (width <= radius * 2 || !x.isFinite()) return
        val part = ((x - radius) / (width - radius * 2)).coerceIn(0f, 1f)
        change(snapped(minimum + part * (maximum - minimum)))
    }
    val drag = rememberDraggableState { delta -> dragPosition = (dragPosition + delta).coerceIn(0f, width.toFloat()); fromPosition(dragPosition) }
    // Preserve the prototype's 28dp visual row; the transparent gesture area is 48dp
    // and stays within the surrounding row padding.
    Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().requiredHeight(48.dp).onSizeChanged { width = it.width }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), minimum.toFloat()..maximum.toFloat(), (maximum - minimum) / step - 1)
                setProgress { target -> if (!target.isFinite()) false else { change(snapped(target)); true } }
            }
            .onKeyEvent { event -> if (event.type == KeyEventType.KeyDown && event.key in listOf(Key.DirectionLeft, Key.DirectionRight)) {
                change((value + if (event.key == Key.DirectionRight) step else -step).coerceIn(minimum, maximum)); true
            } else false }
            .focusable()
            .pointerInput(minimum, maximum, step, width) { detectTapGestures { fromPosition(it.x) } }
            .draggable(drag, Orientation.Horizontal, onDragStarted = { dragPosition = it.x; fromPosition(it.x) })) {
            val start = Offset(radius, size.height / 2); val end = Offset(size.width - radius, start.y)
            val fraction = ((value - minimum).toFloat() / (maximum - minimum)).coerceIn(0f, 1f)
            val thumb = Offset(start.x + (end.x - start.x) * fraction, start.y)
            drawLine(c.line, start, end, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            drawLine(c.soft, start, end, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(c.accent, start, thumb, strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(c.accent, radius, thumb)
        }
    }
}
@Composable fun QtGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalPrototypeColors.current.surface), content = content)
}
@Composable fun QtRow(title: String, detail: String? = null, value: String? = null, icon: Glyph? = null,
    color: Color? = null, last: Boolean = false, minHeight: Dp = 52.dp, danger: Boolean = false,
    enabled: Boolean = true, onClick: (() -> Unit)? = null, metadata: String? = null,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = LocalPrototypeColors.current
    Column {
        val click = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button,
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
        Row(Modifier.fillMaxWidth().heightIn(min = minHeight).then(click).padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (leading != null) leading() else if (icon != null) QtIconBox(icon, color = if (danger) Color(0xFFFF3B30) else color)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                Text(title, color = if (danger) c.danger else if (enabled) c.ink else c.muted, fontSize = 17.sp,
                    fontWeight = FontWeight.Normal, lineHeight = 24.sp)
                if (!detail.isNullOrBlank()) Text(detail, color = c.muted, fontSize = 13.sp, lineHeight = 20.sp)
                if (!metadata.isNullOrBlank()) Text(metadata, color = c.muted, fontSize = 12.sp, lineHeight = 18.sp)
            }
            trailing?.invoke()
            if (!value.isNullOrBlank()) Text(value, color = c.muted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.widthIn(max = 155.dp))
            if (onClick != null) QtIcon(Glyph.Chevron, color = c.muted, size = 16.dp)
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = if (icon == null) 16.dp else 57.dp).height(.5.dp).background(c.line))
    }
}
@Composable fun QtSection(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = LocalPrototypeColors.current.muted,
        modifier = Modifier.padding(start = QtSpacing.Content))
}
@Composable fun QtHeading(title: String? = null, detail: String? = null) {
    val c = LocalPrototypeColors.current
    Column {
        if (title != null) Text(title, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 41.sp, letterSpacing = (-.7).sp, color = c.ink)
        if (detail != null) Text(detail, color = c.muted, fontSize = 14.sp, lineHeight = 22.sp,
            modifier = Modifier.padding(top = if (title == null) 0.dp else QtSpacing.Text))
    }
}
@Composable fun QtButton(text: String, enabled: Boolean = true, secondary: Boolean = false, danger: Boolean = false,
    icon: Glyph? = null, home: Boolean = false, onClick: () -> Unit) {
    val c = LocalPrototypeColors.current
    val ink = if (danger) c.danger else if (secondary) c.accent else Color.White
    val bg = if (secondary || danger) c.surface else Color(0xFF0071E3)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = if (home) 52.dp else 49.dp)
        .graphicsLayer { scaleX = if (pressed) .99f else 1f; scaleY = scaleX }
        .alpha(if (enabled) 1f else .42f).clip(RoundedCornerShape(10.dp)).background(bg)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text, Alignment.CenterHorizontally)) {
        icon?.let { QtIcon(it, color = ink) }
        Text(text, fontSize = if (home) 18.sp else 16.sp, fontWeight = if (secondary) FontWeight.Medium else FontWeight.SemiBold,
            lineHeight = 24.sp, color = ink)
    }
}
@Composable fun QtTextButton(text: String, enabled: Boolean = true, danger: Boolean = false, icon: Glyph? = null, onClick: () -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).alpha(if (enabled) 1f else .42f)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
        .padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { QtIcon(it, color = if (danger) c.danger else c.accent, size = 18.dp) }
        Text(text, fontSize = 14.sp, lineHeight = 22.sp, color = if (danger) c.danger else c.accent)
    }
}
@Composable fun QtNotice(text: String, warning: Boolean = false) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        QtIcon(if (warning) Glyph.Warning else Glyph.Info, color = if (warning) c.warning else c.accent, size = 17.dp,
            modifier = Modifier.padding(top = 2.dp))
        Text(text, color = c.muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
    }
}
@Composable fun QtSwitch(checked: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = LocalPrototypeColors.current
    val background by animateColorAsState(if (checked) Color(0xFF34C759) else c.soft, label = "switch")
    val offset by animateDpAsState(if (checked) 20.dp else 0.dp, label = "switch-thumb")
    Box(Modifier.size(51.dp, 31.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(55.dp, 48.dp).semantics { contentDescription = label; role = Role.Switch; toggleableState = if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }
            .clickable(enabled = enabled, role = Role.Switch, interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(!checked) }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(51.dp, 31.dp).alpha(if (enabled) 1f else .42f).clip(CircleShape).background(background)) {
                Box(Modifier.padding(2.dp).offset(x = offset).size(27.dp).background(Color.White, CircleShape))
            }
        }
    }
}
@Composable fun QtSegments(options: List<String>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(c.soft).padding(QtSpacing.Inline), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
        options.forEach { item -> Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(7.dp))
            .background(if (selected == item) c.surface else Color.Transparent)
            .selectable(selected == item, role = Role.RadioButton, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onSelect(item) }).padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text), contentAlignment = Alignment.Center) {
            Text(item, color = if (selected == item) c.ink else c.muted, fontSize = 14.sp, lineHeight = 22.sp)
        } }
    }
}
@Composable fun QtChoices(options: List<String>, selected: String, enabled: (String) -> Boolean = { true }, onSelect: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        options.forEach { item -> Box(Modifier.heightIn(min = 48.dp).alpha(if (enabled(item)) 1f else .42f).clip(RoundedCornerShape(9.dp))
            .background(c.surface).border(1.dp, if (item == selected) c.accent else c.line, RoundedCornerShape(9.dp))
            .selectable(item == selected, enabled = enabled(item), role = Role.RadioButton, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onSelect(item) }).padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text), contentAlignment = Alignment.Center) {
            Text(item, fontSize = 13.sp, lineHeight = 20.sp, color = if (selected == item) c.accent else c.ink)
        } }
    }
}
@Composable fun QtField(label: String, value: String, onValueChange: (String) -> Unit, placeholder: String = "", numeric: Boolean = false,
    multiline: Boolean = false, transformation: VisualTransformation = VisualTransformation.None, framed: Boolean = false) {
    val c = LocalPrototypeColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(if (multiline) 12.dp else 9.dp)
    Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        Text(label, fontSize = 13.sp, lineHeight = 20.sp, color = c.muted)
        BasicTextField(value, onValueChange, modifier = Modifier.fillMaxWidth().heightIn(min = if (multiline) 124.dp else 49.dp)
            .clip(shape).background(if (framed) c.soft else c.surface)
            .then(if (framed) Modifier.border(1.dp, if (focused) c.accent else c.line, shape) else Modifier)
            .padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related)
            .semantics { contentDescription = label },
            textStyle = TextStyle(fontSize = 17.sp, color = c.ink, lineHeight = 24.sp), cursorBrush = SolidColor(c.accent),
            singleLine = !multiline, keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
            visualTransformation = transformation, interactionSource = interaction,
            decorationBox = { inner -> Box { if (value.isEmpty()) Text(placeholder, color = c.muted, fontSize = 14.sp, lineHeight = 22.sp); inner() } })
    }
}
@Composable fun QtDisclosure(title: String, expanded: Boolean, onChange: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalPrototypeColors.current
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
        .clickable(role = Role.Button, onClick = onChange).padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related)) { Text(title, fontSize = 16.sp, lineHeight = 24.sp, color = c.accent) }
    if (expanded) { QtGap(QtSpacing.Related); content() }
}
@Composable fun QtEmpty(title: String, detail: String = "", icon: Glyph? = null, illustration: EmptyIllustration? = null) {
    val c = LocalPrototypeColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Text), horizontalAlignment = Alignment.CenterHorizontally) {
        if (illustration != null) EmptyStateArtwork(illustration)
        else if (icon != null) QtIcon(icon, color = c.muted, size = 38.dp)
        if (illustration != null || icon != null) QtGap(QtSpacing.Related)
        Text(title, fontSize = 15.sp, lineHeight = 22.sp, color = c.ink, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, color = c.muted, fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = QtSpacing.Text))
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun QtSheet(title: String, description: String, dismiss: () -> Unit, height: Dp? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalPrototypeColors.current
    val dark = c.background == Color.Black
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (dark) c.surface else c.background, contentColor = c.ink, shape = shape, dragHandle = null) {
        // Draw inside the positioned sheet: an outer border precedes Material3's anchor offset.
        val sheetHeight = height ?: if (footer != null) 480.dp else null
        Column(Modifier.fillMaxWidth().then(if (sheetHeight != null) Modifier.height(sheetHeight) else Modifier)
            .then(if (dark) Modifier.border(1.dp, c.line, shape) else Modifier)) {
            Box(Modifier.align(Alignment.CenterHorizontally).semantics(mergeDescendants = true) {
                dismiss { dismiss(); true }
            }) { BottomSheetDefaults.DragHandle() }
            BoxWithConstraints(Modifier.fillMaxWidth().then(if (sheetHeight != null) Modifier.weight(1f) else Modifier)
                .then(if(footer==null)Modifier.navigationBarsPadding().imePadding() else Modifier)) {
            Column(Modifier.fillMaxWidth().then(if(footer!=null)Modifier.testTag("sheet-scroll-body") else Modifier).verticalScroll(rememberScrollState()).heightIn(min = if (height != null) maxHeight else 0.dp)
                .padding(horizontal = QtSpacing.Content).padding(bottom = QtSpacing.Section)) {
                Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                if (description.isNotBlank()) Text(description, fontSize = 14.sp, lineHeight = 22.sp, color = c.muted, modifier = Modifier.padding(top = QtSpacing.Text))
                QtGap()
                content()
            }
            }
            if (footer != null) Column(Modifier.fillMaxWidth().testTag("sheet-footer").navigationBarsPadding().imePadding()) {
                Box(Modifier.fillMaxWidth().height(.5.dp).background(c.line))
                Column(Modifier.fillMaxWidth().padding(horizontal=QtSpacing.Content).padding(top=QtSpacing.Text,bottom=QtSpacing.Text),content=footer)
            }
        }
    }
}
@Composable fun QtBottomBar(selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    val items = listOf("home" to "电视", "personal" to "个性化", "apps" to "应用", "files" to "文件", "tools" to "工具")
    Column(Modifier.background(c.background).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(.5.dp).background(c.line))
        Row(Modifier.fillMaxWidth().height(76.dp)) { items.forEach { (route, name) ->
            Column(Modifier.weight(1f).fillMaxHeight().selectable(route == selected, enabled = enabled, role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onSelect(route) })
                .padding(top = 8.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                val color = if (route == selected) c.accent else c.muted
                if (route == "personal") Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(25.dp), tint = color)
                else QtIcon(when (route) { "home" -> Glyph.Tv; "apps" -> Glyph.Apps; "files" -> Glyph.Files; else -> Glyph.Tools }, color = color, size = 25.dp)
                Text(name, fontSize = 11.sp, lineHeight = 16.sp, color = color)
            }
        } }
    }
}
