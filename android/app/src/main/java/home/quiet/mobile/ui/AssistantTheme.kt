package home.quiet.mobile.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal object QtType {
    val LargeTitle = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold)
    val Title2 = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val Title3 = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
    val Headline = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontSize = 17.sp, lineHeight = 22.sp)
    val Callout = TextStyle(fontSize = 16.sp, lineHeight = 21.sp)
    val Subhead = TextStyle(fontSize = 15.sp, lineHeight = 20.sp)
    val Footnote = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
}

data class PrototypeColors(val background: Color, val surface: Color, val soft: Color, val ink: Color, val muted: Color,
    val line: Color, val accent: Color, val good: Color, val warning: Color, val danger: Color, val tertiary: Color)
val LocalPrototypeColors = staticCompositionLocalOf { prototypeColors(true) }

object QtTint {
    val Blue = Color(0xFF007AFF)
    val Green = Color(0xFF34C759)
    val Orange = Color(0xFFFF9500)
    val Purple = Color(0xFFAF52DE)
    val Indigo = Color(0xFF5856D6)
    val Cyan = Color(0xFF32ADE6)
    val Charcoal = Color(0xFF1C1C1E)
    val DarkGray = Color(0xFF636366)
    val Gray = Color(0xFF8E8E93)
    val Red = Color(0xFFFF3B30)
}
private val lightText = Color(0xFF3C3C43)
private val darkText = Color(0xFFEBEBF5)
private val light = PrototypeColors(Color(0xFFF2F2F7), Color.White, Color(0xFFE5E5EA), Color.Black,
    lightText.copy(alpha = .60f), lightText.copy(alpha = .29f), QtTint.Blue, QtTint.Green,
    QtTint.Orange, QtTint.Red, lightText.copy(alpha = .30f))
private val night = PrototypeColors(Color.Black, Color(0xFF1C1C1E), Color(0xFF2C2C2E), Color.White,
    darkText.copy(alpha = .60f), Color(0xFF545458).copy(alpha = .60f), Color(0xFF0A84FF),
    Color(0xFF30D158), Color(0xFFFF9F0A), Color(0xFFFF453A), darkText.copy(alpha = .30f))
fun prototypeColors(dark: Boolean) = if (dark) night else light

@Composable fun AssistantTheme(dark: Boolean, home: Boolean = false, content: @Composable () -> Unit) {
    val c = prototypeColors(dark)
    val palette = (if (dark) darkColorScheme() else lightColorScheme()).copy(primary = c.accent,
        onPrimary = Color.White, background = c.background, onBackground = c.ink, surface = c.surface,
        onSurface = c.ink, surfaceVariant = c.soft, onSurfaceVariant = c.muted, outlineVariant = c.line, error = c.danger)
    CompositionLocalProvider(LocalPrototypeColors provides c) {
        MaterialTheme(colorScheme = palette, typography = Typography(displaySmall = QtType.LargeTitle, titleLarge = QtType.Title2,
            titleMedium = QtType.Headline, bodyLarge = QtType.Body, bodyMedium = QtType.Subhead, bodySmall = QtType.Footnote,
            labelSmall = QtType.Caption), content = content)
    }
}

internal object TvPreviewColors {
    val Surface = Color(0xFF183448)
    val Night = Color(0xFF0A111D)
    val Shadow = Color(0xFF05070C)
    val Border = Color(0xFF3B3C40)
    val Glow = Color(0xFF44698E)
    val Text = Color(0xFFE0E6F0)
    val ScreenMask = Color(0xF2080E18)
    val ScreenMuted = Color(0xFFBDC6D5)
    val ScreenAccent = Color(0xFF64B4FF)
    val Track = Color(0xFF2C384A)
    val QuickPanelTop = Color(0xEB1C334E)
    val QuickPanelBottom = Color(0xF209182E)
    val QuickCardActive = Color(0xFFE2EDF8)
    val QuickCardActiveInk = Color(0xFF081229)
    val QuickCardIdle = Color(0x26FFFFFF)
    val QuickCardEmpty = Color(0x0DFFFFFF)
    val QuickBorder = Color(0x29FFFFFF)
}
