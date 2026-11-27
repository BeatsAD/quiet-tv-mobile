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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.R

enum class Glyph(val drawable: Int) {
    Power(R.drawable.qt_power), Tv(R.drawable.qt_desktop), Apps(R.drawable.qt_grid), Files(R.drawable.qt_archive), Tools(R.drawable.qt_mixer_horizontal),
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
    Eraser(R.drawable.qt_eraser), Ban(R.drawable.qt_ban), Dots(R.drawable.qt_dots), Wand(R.drawable.qt_wand),
    Child(R.drawable.qt_child), Plug(R.drawable.qt_plug), Shield(R.drawable.qt_shield), Search(R.drawable.qt_search),
    Bluetooth(R.drawable.qt_bluetooth), Wifi(R.drawable.qt_wifi), Volume(R.drawable.qt_volume), Pencil(R.drawable.qt_pencil),
    Keyboard(R.drawable.qt_keyboard), Cast(R.drawable.qt_cast), VideoCamera(R.drawable.qt_video_camera),
    ChevronDown(R.drawable.qt_chevron_down), Grip(R.drawable.qt_grip),
}
@Composable fun QtIcon(icon: Glyph, modifier: Modifier = Modifier, color: Color = LocalPrototypeColors.current.accent, size: Dp = 22.dp) {
    Icon(painterResource(icon.drawable), null, modifier.size(size), tint = color)
}
@Composable fun QtIconBox(icon: Glyph, color: Color? = null, size: Dp = 29.dp, iconSize: Dp = if (size > 40.dp) 32.dp else 18.dp) {
    val tone = color ?: when (icon) {
        Glyph.Settings, Glyph.Tools, Glyph.Info, Glyph.ChatBubble -> QtTint.Gray
        Glyph.Update -> QtTint.DarkGray
        Glyph.Ai, Glyph.Share, Glyph.Plug, Glyph.Wand -> QtTint.Purple
        Glyph.Moon -> QtTint.Indigo
        Glyph.Code -> QtTint.Cyan
        Glyph.Tailscale -> QtTint.Charcoal
        Glyph.Bell -> QtTint.Red
        Glyph.Restore, Glyph.Home, Glyph.Success, Glyph.Shield -> QtTint.Green
        Glyph.Files, Glyph.Child, Glyph.ActivityLog -> QtTint.Orange
        else -> QtTint.Blue
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(if (size > 40.dp) 15.dp else 7.5.dp)).background(tone), contentAlignment = Alignment.Center) {
        QtIcon(icon, color = Color.White, size = iconSize)
    }
}

@Composable fun QtRangeSlider(label: String, value: Int, minimum: Int, maximum: Int, step: Int,
    onChangeFinished: (() -> Unit)? = null, onChange: (Int) -> Unit) {
    val c = LocalPrototypeColors.current
    val radius = with(LocalDensity.current) { 8.dp.toPx() }
    var width by remember { mutableIntStateOf(1) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onChangeFinished)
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
                setProgress { target -> if (!target.isFinite()) false else { change(snapped(target)); finish?.invoke(); true } }
            }
            .onKeyEvent { event -> if (event.type == KeyEventType.KeyDown && event.key in listOf(Key.DirectionLeft, Key.DirectionRight)) {
                change((value + if (event.key == Key.DirectionRight) step else -step).coerceIn(minimum, maximum)); finish?.invoke(); true
            } else false }
            .focusable()
            .pointerInput(minimum, maximum, step, width) { detectTapGestures { fromPosition(it.x); finish?.invoke() } }
            .draggable(drag, Orientation.Horizontal, onDragStarted = { dragPosition = it.x; fromPosition(it.x) },
                onDragStopped = { finish?.invoke() })) {
            val start = Offset(radius, size.height / 2); val end = Offset(size.width - radius, start.y)
            val fraction = ((value - minimum).toFloat() / (maximum - minimum)).coerceIn(0f, 1f)
            val thumb = Offset(start.x + (end.x - start.x) * fraction, start.y)
            drawLine(c.soft, start, end, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(c.accent, start, thumb, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(c.line, radius + 0.5.dp.toPx(), thumb)
            drawCircle(Color.White, radius, thumb)
        }
    }
}
internal val LocalSettingsRoot = compositionLocalOf { false }
internal val LocalNavigationTitle = compositionLocalOf<String?> { null }
internal val LocalPageScroll = compositionLocalOf<ScrollState?> { null }

@Composable internal fun QtMenu(label: String, options: List<String>, selected: String, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("$label  $selected", style = QtType.Subhead, color = LocalPrototypeColors.current.accent) }
        DropdownMenu(expanded, { expanded = false }, containerColor = LocalPrototypeColors.current.surface) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option, style = QtType.Body, color = LocalPrototypeColors.current.ink) },
                    onClick = { expanded = false; select(option) })
            }
        }
    }
}

@Composable fun QtGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(LocalPrototypeColors.current.surface), content = content)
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
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
            if (leading != null) leading() else if (icon != null) {
                if (LocalSettingsRoot.current) QtIconBox(icon, color = if (danger) QtTint.Red else color)
                else QtIcon(icon, color = if (danger) c.danger else c.muted)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                Text(title, color = if (danger) c.danger else if (enabled) c.ink else c.muted, fontSize = QtType.Body.fontSize,
                    fontWeight = FontWeight.Normal, lineHeight = QtType.Body.lineHeight)
                if (!detail.isNullOrBlank()) Text(detail, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                if (!metadata.isNullOrBlank()) Text(metadata, color = c.muted, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight)
            }
            trailing?.invoke()
            if (!value.isNullOrBlank()) Text(value, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.widthIn(max = 155.dp))
            if (onClick != null) QtIcon(Glyph.Chevron, color = c.muted, size = 16.dp)
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = if (icon == null) 16.dp else 57.dp).height(.5.dp).background(c.line))
    }
}
@Composable fun QtSection(text: String) {
    Text(text, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = LocalPrototypeColors.current.muted,
        modifier = Modifier)
}
@Composable fun QtHeading(title: String? = null, detail: String? = null) {
    val c = LocalPrototypeColors.current
    Column {
        if (title != null && LocalNavigationTitle.current == null) Text(title, fontSize = QtType.LargeTitle.fontSize, fontWeight = FontWeight.Bold, lineHeight = QtType.LargeTitle.lineHeight, letterSpacing = (-.7).sp, color = c.ink)
        if (detail != null) Text(detail, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight,
            modifier = Modifier.padding(top = if (title == null) 0.dp else QtSpacing.Text))
    }
}
@Composable fun QtButton(text: String, enabled: Boolean = true, secondary: Boolean = false, danger: Boolean = false,
    icon: Glyph? = null, home: Boolean = false, onClick: () -> Unit) {
    val c = LocalPrototypeColors.current
    val ink = if (danger) c.danger else if (secondary) c.accent else Color.White
    val bg = if (secondary || danger) c.surface else c.accent
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp)
        .graphicsLayer { scaleX = if (pressed) .99f else 1f; scaleY = scaleX }
        .alpha(if (enabled) 1f else .42f).clip(RoundedCornerShape(12.dp)).background(bg)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text, Alignment.CenterHorizontally)) {
        icon?.let { QtIcon(it, color = ink) }
        Text(text, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.SemiBold, lineHeight = QtType.Headline.lineHeight, color = ink)
    }
}
@Composable fun QtTextButton(text: String, enabled: Boolean = true, danger: Boolean = false, icon: Glyph? = null,
    modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val c = LocalPrototypeColors.current
    Row(modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .42f)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
        .padding(QtSpacing.Text), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { QtIcon(it, color = if (danger) c.danger else c.accent, size = 18.dp) }
        Text(text, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = if (danger) c.danger else c.accent)
    }
}
@Composable fun QtNotice(text: String, warning: Boolean = false) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        QtIcon(if (warning) Glyph.Warning else Glyph.Info, color = if (warning) c.warning else c.accent, size = 17.dp,
            modifier = Modifier.padding(top = QtSpacing.Inline))
        Text(text, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.weight(1f))
    }
}
@Composable fun QtSwitch(checked: Boolean, label: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = LocalPrototypeColors.current
    val background by animateColorAsState(if (checked) QtTint.Green else c.soft, label = "switch")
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
            Text(item, color = if (selected == item) c.ink else c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
        } }
    }
}
@Composable fun QtChoices(options: List<String>, selected: String, enabled: (String) -> Boolean = { true }, onSelect: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        options.forEach { item -> Box(Modifier.heightIn(min = 48.dp).alpha(if (enabled(item)) 1f else .42f).clip(RoundedCornerShape(9.dp))
            .background(c.surface).border(1.dp, if (item == selected) c.accent else c.line, RoundedCornerShape(9.dp))
            .selectable(item == selected, enabled = enabled(item), role = Role.RadioButton, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onSelect(item) }).padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text), contentAlignment = Alignment.Center) {
            Text(item, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = if (selected == item) c.accent else c.ink)
        } }
    }
}
private data class QtFieldColors(
    val fill: Color,
    val outline: Color,
    val secondaryText: Color,
    val disabledFill: Color,
    val disabledOutline: Color,
    val disabledText: Color,
    val error: Color,
)

private val lightField = QtFieldColors(
    Color.White, Color(0xFF7A808C), Color(0xFF596273), Color(0xFFEBEDF0),
    Color(0xFFCDD0D7), Color(0xFF656C79), Color(0xFFB42318),
)
private val darkField = QtFieldColors(
    Color(0xFF27282E), Color(0xFF858891), Color(0xFFADB3BF), Color(0xFF1C1C1E),
    Color(0xFF41454D), Color(0xFF969DAA), Color(0xFFFF7774),
)

@Composable
fun QtField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    numeric: Boolean = false,
    multiline: Boolean = false,
    transformation: VisualTransformation = VisualTransformation.None,
    enabled: Boolean = true,
    supportingText: String? = null,
    error: String? = null,
) {
    val c = LocalPrototypeColors.current
    val field = if (c.background == Color.Black) darkField else lightField
    val visibleError = error?.takeIf { enabled }
    Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        Text(label, style = QtType.Footnote, color = if (enabled) c.ink else field.disabledText)
        QtTextInput(
            label, value, onValueChange, placeholder, Modifier.fillMaxWidth(),
            enabled = enabled, numeric = numeric, multiline = multiline,
            transformation = transformation, error = visibleError,
        )
        (visibleError ?: supportingText)?.let { message ->
            Text(message, style = QtType.Footnote, color = when {
                visibleError != null -> field.error
                !enabled -> field.disabledText
                else -> field.secondaryText
            })
        }
    }
}

@Composable
internal fun QtTextInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    numeric: Boolean = false,
    multiline: Boolean = false,
    transformation: VisualTransformation = VisualTransformation.None,
    error: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalPrototypeColors.current
    val field = if (c.background == Color.Black) darkField else lightField
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val activeBorder = enabled && (error != null || focused)
    val outline = when {
        !enabled -> field.disabledOutline
        error != null -> field.error
        focused -> c.accent
        else -> field.outline
    }
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .heightIn(min = if (multiline) 124.dp else 50.dp)
            .clip(shape)
            .background(if (enabled) field.fill else field.disabledFill)
            .border(if (activeBorder) 2.dp else 1.dp, outline, shape)
            .semantics {
                contentDescription = label
                if (!enabled) disabled()
                if (enabled && error != null) this.error(error)
            },
        enabled = enabled,
        textStyle = QtType.Callout.copy(color = if (enabled) c.ink else field.disabledText),
        cursorBrush = SolidColor(if (error != null) field.error else c.accent),
        singleLine = !multiline,
        keyboardOptions = KeyboardOptions(keyboardType = when {
            numeric && transformation is PasswordVisualTransformation -> KeyboardType.NumberPassword
            numeric -> KeyboardType.Number
            transformation is PasswordVisualTransformation -> KeyboardType.Password
            else -> KeyboardType.Text
        }),
        visualTransformation = transformation,
        interactionSource = interaction,
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().padding(
                    start = QtSpacing.Content,
                    end = if (enabled && trailing != null) QtSpacing.Inline else QtSpacing.Content,
                    top = if (multiline) QtSpacing.Related else 0.dp,
                    bottom = if (multiline) QtSpacing.Related else 0.dp,
                ),
                verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
            ) {
                leading?.invoke()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            placeholder,
                            color = if (enabled) field.secondaryText else field.disabledText,
                            style = QtType.Callout,
                            maxLines = if (multiline) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (!enabled) QtIcon(Glyph.Lock, color = field.disabledText, size = 18.dp)
                else trailing?.invoke()
            }
        },
    )
}
@Composable fun QtDisclosure(title: String, expanded: Boolean, onChange: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalPrototypeColors.current
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
        .clickable(role = Role.Button, onClick = onChange).padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related)) { Text(title, fontSize = QtType.Callout.fontSize, lineHeight = QtType.Callout.lineHeight, color = c.accent) }
    if (expanded) { QtGap(QtSpacing.Related); content() }
}
@Composable fun QtEmpty(title: String, detail: String = "", icon: Glyph? = null, illustration: EmptyIllustration? = null) {
    val c = LocalPrototypeColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Text), horizontalAlignment = Alignment.CenterHorizontally) {
        if (illustration != null) EmptyStateArtwork(illustration)
        else if (icon != null) QtIcon(icon, color = c.muted, size = 38.dp)
        if (illustration != null || icon != null) QtGap(QtSpacing.Related)
        Text(title, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight, color = c.ink, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, textAlign = TextAlign.Center, modifier = Modifier.padding(top = QtSpacing.Text))
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun QtSheet(title: String, description: String, dismiss: () -> Unit, height: Dp? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null, protectDraft: Boolean = false, wrapContent: Boolean = false,
    centerTitle: Boolean = false, cornerRadius: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit) {
    val c = LocalPrototypeColors.current
    val dark = c.background == Color.Black
    val shape = RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)
    val protected by rememberUpdatedState(protectDraft)
    val requestDismiss by rememberUpdatedState(dismiss)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { next ->
        if (protected && next == SheetValue.Hidden) { requestDismiss(); false } else true
    })
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheetState,
        containerColor = if (dark) c.surface else c.background, contentColor = c.ink, shape = shape, dragHandle = null) {
        // Draw inside the positioned sheet: an outer border precedes Material3's anchor offset.
        val sheetHeight = height ?: if (footer != null && !wrapContent) 480.dp else null
        Column(Modifier.fillMaxWidth().then(if (sheetHeight != null) Modifier.height(sheetHeight) else Modifier)
            .then(if (dark) Modifier.border(1.dp, c.line, shape) else Modifier)) {
            Box(Modifier.align(Alignment.CenterHorizontally).semantics(mergeDescendants = true) {
                dismiss { dismiss(); true }
            }) { BottomSheetDefaults.DragHandle() }
            BoxWithConstraints(Modifier.fillMaxWidth().then(
                if (sheetHeight != null || footer != null) Modifier.weight(1f, fill = sheetHeight != null) else Modifier
            )
                .then(if(footer==null)Modifier.navigationBarsPadding().imePadding() else Modifier)) {
            Column(Modifier.fillMaxWidth().then(if(footer!=null)Modifier.testTag("sheet-scroll-body") else Modifier).verticalScroll(rememberScrollState()).heightIn(min = if (height != null) maxHeight else 0.dp)
                .padding(horizontal = QtSpacing.Content).padding(bottom = QtSpacing.Section)) {
                Text(title, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight, fontWeight = FontWeight.SemiBold, color = c.ink,
                    modifier = if (centerTitle) Modifier.fillMaxWidth() else Modifier,
                    textAlign = if (centerTitle) TextAlign.Center else TextAlign.Start)
                if (description.isNotBlank()) Text(description, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, color = c.muted, modifier = Modifier.padding(top = QtSpacing.Text))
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
@Composable internal fun fullSheetHeight() = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() * 0.92f }

@Composable fun QtBottomBar(selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    val items = listOf("home" to "电视", "personal" to "桌面", "apps" to "应用", "tools" to "我的")
    Column(Modifier.background(c.background).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(.5.dp).background(c.line))
        Row(Modifier.fillMaxWidth().height(76.dp)) { items.forEach { (route, name) ->
            Column(Modifier.weight(1f).fillMaxHeight().selectable(route == selected, enabled = enabled, role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { onSelect(route) })
                .padding(top = QtSpacing.Text, bottom = QtSpacing.Text), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline, Alignment.CenterVertically)) {
                val color = if (route == selected) c.accent else c.muted
                if (route == "personal") Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(25.dp), tint = color)
                else QtIcon(when (route) { "home" -> Glyph.Tv; "apps" -> Glyph.Apps; "files" -> Glyph.Files; else -> Glyph.Tools }, color = color, size = 25.dp)
                Text(name, fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, color = color)
            }
        } }
    }
}
