package home.quiet.mobile.ui

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.R

@Composable fun SearchRadar() {
    val c = LocalPrototypeColors.current
    val resolver = LocalContext.current.contentResolver
    var animate by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { animate = ValueAnimator.areAnimatorsEnabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val angle: State<Float> = if (animate) {
        rememberInfiniteTransition(label = "搜索雷达").animateFloat(
            initialValue = 45f, targetValue = 405f,
            animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "扫描扇面")
    } else rememberUpdatedState(45f)
    val tint = ColorFilter.tint(c.accent)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.qt_radar_grid), null, Modifier.requiredSize(108.dp), colorFilter = ColorFilter.tint(if (c.ink == Color.Black) c.accent else Color(0xFF78B8EC)))
            Image(painterResource(R.drawable.qt_radar_sweep), null,
                Modifier.requiredSize(97.dp).graphicsLayer { rotationZ = angle.value }, colorFilter = tint)
            QtIcon(Glyph.Tv, color = if (c.ink == Color.Black) c.accent else Color(0xFFABDFFF), size = 14.dp)
        }
        Text("正在搜索附近的电视", color = if (c.ink == Color.Black) Color(0xFF63636B) else c.muted,
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp))
    }
}
