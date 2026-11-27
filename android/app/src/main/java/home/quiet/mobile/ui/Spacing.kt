package home.quiet.mobile.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Internal gaps belong to components; gaps between components are placed by their parent. */
object QtSpacing {
    val Inline = 4.dp
    val Text = 8.dp
    val Related = 12.dp
    val Content = 16.dp
    val Wide = 20.dp
    val Block = 24.dp
    val Section = 32.dp
}

@Composable fun QtGap(size: Dp = QtSpacing.Content) = Spacer(Modifier.height(size))
