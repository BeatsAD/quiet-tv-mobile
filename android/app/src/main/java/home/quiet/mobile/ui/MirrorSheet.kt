package home.quiet.mobile.ui

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import home.quiet.mobile.mirror.*
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable internal fun MirrorSheet(state: AssistantState, model: AssistantViewModel, library: Boolean,
    close: () -> Unit, connect: () -> Unit) {
    val target = state.controlTarget()
    val device = state.device
    var viewing by remember(device, library) { mutableStateOf(false) }
    var recordOnStart by remember(device, library) { mutableStateOf(false) }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var session by remember { mutableStateOf<MirrorSession?>(null) }
    var softwareEncoder by remember(device) { mutableStateOf(false) }
    var offerRetry by remember(device) { mutableStateOf(false) }
    var startupError by remember(device) { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                recordOnStart = false
                viewing = false
                session?.let(model::releaseMirror)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val live = session?.state?.collectAsState()?.value
    DisposableEffect(viewing, surface, device) {
        val active = if (viewing && surface != null && device != null) model.openMirror(surface!!, device, softwareEncoder) else null
        session = active
        if (viewing && surface != null && active == null) {
            startupError = "请回到前台，重新核对电视连接。"
            recordOnStart = false
            viewing = false
        }
        onDispose { active?.let(model::releaseMirror) }
    }
    LaunchedEffect(live?.active) {
        if (live?.active == false) {
            offerRetry = live.encoderRetry
            startupError = live.message
            recordOnStart = false
            viewing = false
        }
    }
    LaunchedEffect(session, live?.active, live?.size, live?.message, recordOnStart) {
        val active = session
        if (recordOnStart && active != null && live?.active == true && live.size != null && live.message.isEmpty()) {
            recordOnStart = false
            active.startRecording()
        }
    }
    val recording = live?.recordingSince
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = target?.let { model.recordingDirectory(it.first, it.second) }
    var pending by rememberSaveable(target) { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val name = pending
        pending = null
        if (uri != null && directory != null && name != null && name == File(name).name && name.endsWith(".mp4")) {
            scope.launch {
                val success = withContext(Dispatchers.IO) { runCatching {
                    val file = File(directory, name)
                    require(file.isFile && file.canonicalFile.parentFile == directory.canonicalFile)
                    file.inputStream().use { source -> requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { sink -> source.copyTo(sink) } }
                }.isSuccess }
                Toast.makeText(context, if (success) "已导出录屏" else "录屏导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val clips by produceState(emptyList<File>(), directory, recording, live?.active) {
        value = withContext(Dispatchers.IO) { directory?.listFiles { f -> f.isFile && f.extension == "mp4" }
            ?.sortedByDescending { it.lastModified() }.orEmpty() }
    }
    QtSheet(if (library) "录屏" else "实时画面", state.targetName, close, height = fullSheetHeight()) {
        if (viewing && device != null) {
            val currentSize = live?.size
            val onSurface by rememberUpdatedState<(Surface?) -> Unit> { surface = it }
            val sendTouch by rememberUpdatedState<(Int, Float, Float) -> Unit> { action, x, y ->
                if (currentSize != null) session?.touch(action, x, y, currentSize)
            }
            val ratio = currentSize?.let { it.width.toFloat() / it.height } ?: (16f / 9f)
            val maxPreviewHeight = fullSheetHeight() * 0.52f
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AndroidView(factory = { appContext ->
                    TextureView(appContext).apply {
                        contentDescription = "电视实时画面，可点击或滑动"
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private var handle: Surface? = null
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                handle = Surface(st)
                                onSurface(handle)
                            }
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                session?.close()
                                onSurface(null)
                                handle?.release()
                                return true
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                        var pointer = -1
                        setOnTouchListener { v, event ->
                            val action = event.actionMasked
                            if (action == MotionEvent.ACTION_DOWN) {
                                pointer = event.getPointerId(0)
                                v.parent.requestDisallowInterceptTouchEvent(true)
                            }
                            val index = event.findPointerIndex(pointer)
                            if (index >= 0 && v.width > 0 && v.height > 0) {
                                val up = action in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL) ||
                                    action == MotionEvent.ACTION_POINTER_UP && event.actionIndex == index
                                val wire = when {
                                    up -> 1
                                    action == MotionEvent.ACTION_DOWN -> 0
                                    action == MotionEvent.ACTION_MOVE -> 2
                                    else -> -1
                                }
                                if (wire >= 0) sendTouch(wire, (event.getX(index) / v.width).coerceIn(0f, 1f),
                                    (event.getY(index) / v.height).coerceIn(0f, 1f))
                                if (up) {
                                    pointer = -1
                                    v.parent.requestDisallowInterceptTouchEvent(false)
                                    if (action == MotionEvent.ACTION_UP) v.performClick()
                                }
                            }
                            true
                        }
                    }
                }, modifier = Modifier.width(minOf(maxWidth, maxPreviewHeight * ratio)).aspectRatio(ratio).background(Color.Black))
            }
            QtGap()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                val keysEnabled = !state.busy && device.uniqueIdentity
                Box(Modifier.weight(1f)) { QtButton("返回", secondary = true, enabled = keysEnabled) { model.sendKey(home.quiet.mobile.adb.RemoteKey.Back) } }
                Box(Modifier.weight(1f)) { QtButton("HOME", secondary = true, enabled = keysEnabled) { model.sendKey(home.quiet.mobile.adb.RemoteKey.Home) } }
                Box(Modifier.weight(1f)) { QtButton("菜单", secondary = true, enabled = keysEnabled) { model.sendKey(home.quiet.mobile.adb.RemoteKey.Menu) } }
            }
            QtGap(QtSpacing.Related)
            val info = live?.message ?: startupError
            if (info.isNotBlank()) QtNotice(info)
            if (recording != null) {
                var seconds by remember(recording) { mutableIntStateOf(0) }
                LaunchedEffect(recording) { while (true) { seconds = ((SystemClock.elapsedRealtime() - recording) / 1000).toInt(); delay(500) } }
                QtButton("停止并保存  %d:%02d".format(seconds / 60, seconds % 60)) { session?.endRecording() }
            } else {
                QtButton(if (recordOnStart) "正在准备录屏…" else "开始录屏",
                    enabled = !recordOnStart && live?.active == true && currentSize != null) { session?.startRecording() }
            }
            QtButton("结束查看", secondary = true) {
                recordOnStart = false
                viewing = false
            }
        } else {
            if (startupError.isNotBlank()) QtNotice(startupError)
            when {
                device == null -> QtButton("连接电视", onClick = connect)
                !device.uniqueIdentity -> QtNotice("请先核对电视身份。")
                device.api < 21 -> QtNotice("实时画面和录屏需要 Android 5 或更高版本的电视。")
                else -> QtButton(if (library) "开始录屏" else "开始查看", enabled = !state.busy && !state.deviceListBusy) {
                    softwareEncoder = false
                    startupError = ""
                    recordOnStart = library
                    viewing = true
                }
            }
            if (offerRetry && device?.uniqueIdentity == true) QtButton("使用软件编码器重试", secondary = true, enabled = !state.busy && !state.deviceListBusy) {
                softwareEncoder = true
                offerRetry = false
                startupError = ""
                recordOnStart = library
                viewing = true
            }
        }
        QtNotice("查看时可点按或滑动电视画面。录屏仅保存画面，每段最长 3 分钟。离开画面或将助手切到后台会结束查看并保存已录内容。")
        if (library || clips.isNotEmpty()) {
            QtGap()
            if (clips.isEmpty()) QtNotice("这台电视还没有已保存的录屏。")
            else QtGroup { clips.forEach { clip ->
                QtRow(DateFormat.getDateTimeInstance().format(Date(clip.lastModified())), value = "导出 MP4",
                    icon = Glyph.Video, last = clip == clips.last(), enabled = !viewing, onClick = {
                        pending = clip.name
                        export.launch("QuietTV-${clip.lastModified()}.mp4")
                    })
            } }
        }
    }
}
