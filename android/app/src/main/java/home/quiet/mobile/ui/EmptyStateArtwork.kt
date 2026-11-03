package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import home.quiet.mobile.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class EmptyIllustration(@get:DrawableRes val drawable: Int) {
    Connection(R.drawable.qt_empty_connection),
    Search(R.drawable.qt_empty_search),
    Authorization(R.drawable.qt_empty_authorization),
    Settings(R.drawable.qt_empty_settings),
    Apps(R.drawable.qt_empty_apps),
    Folder(R.drawable.qt_empty_folder),
    Records(R.drawable.qt_empty_records),
    Media(R.drawable.qt_empty_media),
    Pending(R.drawable.qt_empty_pending),
}

/** Local, density-independent artwork. Only decode the visible scene, away from composition. */
@Composable internal fun EmptyStateArtwork(illustration: EmptyIllustration, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    key(resources, illustration) {
        val bitmap by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                requireNotNull(BitmapFactory.decodeResource(resources, illustration.drawable)).asImageBitmap()
            }
        }
        Box(modifier.size(200.dp, 140.dp)) {
            bitmap?.let { Image(it, null, Modifier.fillMaxSize().alpha(.5f), contentScale = ContentScale.Fit) }
        }
    }
}
