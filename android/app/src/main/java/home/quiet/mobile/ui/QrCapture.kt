package home.quiet.mobile.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import home.quiet.mobile.personal.QrDecoder
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User-controlled system camera/picker. No camera or gallery access in the background. */
@Composable fun QrCapture(enabled: Boolean, decoded: (String) -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var capture by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    fun read(uri: Uri) { scope.launch {
        busy = true; error = null
        try { val raw = withContext(Dispatchers.IO) { QrDecoder.decode(context, uri) }; decoded(raw) }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = e.message?.takeIf { it.any { c -> c.code > 127 } } ?: "二维码读取未完成，请重新选择清晰图片" }
        finally { busy = false }
    } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success) capture?.let { read(Uri.parse(it)) }; capture = null }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) read(uri) }
    QtButton(if (busy) "正在识别二维码" else "扫描电视二维码", enabled = enabled && !busy) {
        try {
            val directory = File(context.cacheDir, "qr_capture"); check(directory.isDirectory || directory.mkdirs())
            val file = File(directory, "capture-${UUID.randomUUID()}.jpg")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".qrfiles", file)
            capture = uri.toString(); camera.launch(uri)
        } catch (_: Exception) { capture = null; error = "系统相机不可用，可选择二维码图片" }
    }
    QtGap(QtSpacing.Related)
    QtTextButton("选择二维码图片", enabled = enabled && !busy) { picker.launch("image/*") }
    error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
}
