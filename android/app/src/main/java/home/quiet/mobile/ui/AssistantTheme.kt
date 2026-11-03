package home.quiet.mobile.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

private val darkPalette = darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White,
    background = Color.Black, onBackground = Color.White,
    surface = Color(0xFF1C1C1E), onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFFAAAAAF),
    outlineVariant = Color(0xFF38383A), error = Color(0xFFFF9A9F),
)
private val lightPalette = lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White,
    background = Color(0xFFF2F2F7), onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFE3E3E8), onSurfaceVariant = Color(0xFF63636B),
    outlineVariant = Color(0xFFD1D1D6), error = Color(0xFFC3414D),
)
@Composable fun AssistantTheme(dark: Boolean, home: Boolean = false, content: @Composable () -> Unit) {
    val colors = prototypeColors(dark).let { if (home && !dark) it.copy(background = Color.White) else it }
    CompositionLocalProvider(LocalPrototypeColors provides colors) {
    MaterialTheme(colorScheme = if (dark) darkPalette else lightPalette,
        typography = Typography(bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 22.sp),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 20.sp)), content = content)
    }
}
