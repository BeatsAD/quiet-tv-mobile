package home.quiet.mobile.task

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import home.quiet.mobile.QuietApplication
import home.quiet.mobile.adb.*
import home.quiet.mobile.data.*
import java.io.IOException
import java.io.File
import java.io.OutputStream
import android.net.Uri
import android.graphics.BitmapFactory
import java.security.MessageDigest
import java.util.UUID
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ListedApp(val packageName: String, val system: Boolean)
data class AssistantState(
    val ready: Boolean = false,
    val preferences: Preferences = Preferences(),
    val device: DeviceSnapshot? = null,
    val cached: DeviceEntry? = null,
    val busy: Boolean = false,
    val phase: String = "尚未连接电视",
    val error: String? = null,
    val records: List<TaskEntry> = emptyList(),
    val apps: List<ListedApp> = emptyList(),
    val appsRead: Boolean = false,
    val discoveries: List<DiscoveredDevice> = emptyList(),
    val searching: Boolean = false,
    val searchMessage: String = "搜索真实广播的 ADB 服务",
    val files: List<RemoteFile> = emptyList(),
    val filesRead: Boolean = false,
    val capture: Capture? = null,
    val feedback: String? = null,
    val identityConflict: IdentityConflict? = null,
)
data class Capture(val path: String, val deviceKey: String, val createdAt: Long)
data class IdentityConflict(val previous: DeviceEntry, val candidate: DeviceSnapshot, val tls: Boolean)
private data class IdentityApproval(val previousKey: String, val newKey: String, val endpoint: Endpoint, val tls: Boolean)

internal fun identityMatches(previous: String?, actual: String, approvedPrevious: String?, approvedActual: String?) =
    previous == null || previous == actual || (previous == approvedPrevious && actual == approvedActual)

internal class TaskExecution(private val context: kotlin.coroutines.CoroutineContext, private val send: (String, String, String) -> Unit) {
    fun checkActive() = context.ensureActive()
    operator fun invoke(target: String, baseline: String, expected: String) { checkActive(); send(target, baseline, expected) }
}

class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as QuietApplication
    private val dao = app.database.assistantDao()
    private val mutable = MutableStateFlow(AssistantState())
    val state = mutable.asStateFlow()
    private val discovery = DeviceDiscovery(app)
    private var searchJob: Job? = null
    private var operation: Job? = null
    private var previewJob: Job? = null
    private var pendingPersonal: PersonalSettings? = null
    private var client: AdbClient? = null
    @Volatile private var pairingClient: AdbPairing? = null
    private var pendingIdentityApproval: IdentityApproval? = null
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) { viewModelScope.launch {
            if (mutable.value.device != null || mutable.value.busy) disconnect("手机网络已变化，请重新连接并核对")
        } }
    }
    init {
        connectivity.registerDefaultNetworkCallback(callback)
        viewModelScope.launch {
            app.preferences.values.collect { prefs ->
                if (prefs.personal == pendingPersonal) pendingPersonal = null
                val display = pendingPersonal?.let { prefs.copy(personal = it, personalDirty = true) } ?: prefs
                mutable.update { it.copy(preferences = display) }
            }
        }
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) {
                dao.recoverInterrupted(System.currentTimeMillis())
                dao.tasks() to dao.devices().firstOrNull()
            }
            mutable.update { it.copy(ready = true, records = stored.first, cached = stored.second) }
        }
    }
    fun setDark(value: Boolean) { viewModelScope.launch { app.preferences.setDark(value) } }
    fun setPersonal(value: PersonalSettings) {
        val normalized = value.normalized()
        pendingPersonal = normalized
        mutable.update { it.copy(preferences = it.preferences.copy(personal = normalized)) }
        viewModelScope.launch { app.preferences.setPersonal(normalized) }
    }
    fun discardPersonal() { pendingPersonal = null; viewModelScope.launch { app.preferences.discardPersonal() } }
    fun addMedia(value: PersonalMedia) {
        val media = (mutable.value.preferences.media + value).distinctBy { it.id }.take(100)
        mutable.update { it.copy(preferences = it.preferences.copy(media = media)) }
        viewModelScope.launch { app.preferences.setMedia(media) }
    }
    fun setLive(value: Boolean) { viewModelScope.launch { app.preferences.setLive(value) } }
    fun setAutoUpdate(value: Boolean) { viewModelScope.launch { app.preferences.setAutoUpdate(value) } }
    fun setPreview(value: Preferences) {
        mutable.update { it.copy(preferences = value) }
        previewJob?.cancel()
        previewJob = viewModelScope.launch { delay(200); app.preferences.setPreview(value) }
    }
    fun search() {
        if (mutable.value.busy) return
        searchJob?.cancel()
        mutable.update { it.copy(searching = true, discoveries = emptyList(), searchMessage = "正在搜索局域网 ADB 服务") }
        discovery.start(found = { device -> mutable.update { old ->
            old.copy(discoveries = (old.discoveries.filterNot { it.host == device.host && it.port == device.port && it.kind == device.kind } + device).take(30))
        } }, failed = { mutable.update { it.copy(searching = false, searchMessage = "搜索不可用，请检查局域网权限或使用 IP 连接") } })
        searchJob = viewModelScope.launch {
            delay(8000); discovery.close()
            mutable.update { it.copy(searching = false, searchMessage = if (it.discoveries.isEmpty()) "没有发现广播服务，可使用 IP 连接" else "选择设备后仍需授权并核对身份") }
        }
    }
    fun stopSearch() { searchJob?.cancel(); discovery.close(); mutable.update { it.copy(searching = false) } }

    fun connect(address: String, port: String, pairingPort: String? = null, pairingCode: String? = null) {
        if (!mutable.value.ready || mutable.value.busy) return
        val approval = pendingIdentityApproval; pendingIdentityApproval = null
        val endpoint = try { Endpoint.parse(address, port) } catch (e: IllegalArgumentException) {
            mutable.update { it.copy(error = e.message) }; return
        }
        val pairEndpoint = try {
            if (pairingPort == null) null else {
                require(pairingCode?.matches(Regex("[0-9]{6}")) == true) { "请输入电视显示的六位配对码" }
                Endpoint.parse(address, pairingPort)
            }
        } catch (e: IllegalArgumentException) { mutable.update { it.copy(error = e.message) }; return }
        stopSearch(); client?.close()
        mutable.update { it.copy(busy = true, device = null, apps = emptyList(), appsRead = false, files = emptyList(), filesRead = false, capture = null, feedback = null, identityConflict = null, error = null, phase = "正在连接电视") }
        val session = AdbClient(AdbTls::upgrade); client = session
        operation = viewModelScope.launch {
            var taskId: Long? = null
            var interrupted = false
            var pairingSent = false
            try {
                val result = withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    taskId = dao.insertTask(TaskEntry().apply {
                        createdAt = now; updatedAt = now; writeOperation = pairEndpoint != null
                        if (pairEndpoint != null) { kind = "PAIR_AND_CONNECT"; title = "配对并核对电视" }
                    })
                    dao.updateTask(taskId!!, "CONNECTING", "正在建立 ADB 通道", false, "", now)
                    val identity = IdentityStore(app).load()
                    if (pairEndpoint != null) {
                        check(dao.prepareSend(taskId!!, "adb-pair:${pairEndpoint.host}:${pairEndpoint.port}", "新配对授权尚未核对", "配对后仍需 TLS 连接与设备核对", -1, System.currentTimeMillis()) == 1)
                        pairingSent = true
                        val pair = AdbPairing(); pairingClient = pair
                        try {
                            ensureActive()
                            mutable.update { it.copy(phase = "正在配对  请保持电视配对页面有效") }
                            pair.pair(pairEndpoint, requireNotNull(pairingCode).toByteArray(Charsets.US_ASCII), identity)
                        } finally { pair.close(); if (pairingClient === pair) pairingClient = null }
                        ensureActive()
                        mutable.update { it.copy(phase = "已完成配对  正在连接并核对身份") }
                    }
                    ensureActive()
                    session.connect(endpoint, identity, requireTls = pairEndpoint != null || approval?.takeIf { it.endpoint == endpoint }?.tls == true) {
                        mutable.update { it.copy(phase = "请在电视上允许此手机的调试授权") }
                        dao.updateTask(taskId!!, "AUTHORIZING", "等待电视授权", pairingSent, "", System.currentTimeMillis())
                    }
                    mutable.update { it.copy(phase = "正在核对设备与安卓用户") }
                    dao.updateTask(taskId!!, "READING", "读取设备身份和当前用户", pairingSent, "", System.currentTimeMillis())
                    val snapshot = session.inspect(endpoint)
                    dao.identifyTask(taskId!!, snapshot.key, snapshot.user)
                    val previous = dao.devices().firstOrNull { it.host == endpoint.host && it.port == endpoint.port }
                    val confirmed = approval?.takeIf { it.endpoint == endpoint }
                    if (!identityMatches(previous?.identityKey, snapshot.key, confirmed?.previousKey, confirmed?.newKey)) {
                        mutable.update { it.copy(identityConflict = IdentityConflict(requireNotNull(previous), snapshot, session.tlsNegotiated)) }
                        throw IOException("此地址的设备或固件身份已变化，请核对后使用新的设备连接信息")
                    }
                    if (snapshot.uniqueIdentity) dao.saveDevice(DeviceEntry().apply {
                        identityKey = snapshot.key; manufacturer = snapshot.manufacturer; model = snapshot.model
                        api = snapshot.api.toString(); release = snapshot.release; abi = snapshot.abi
                        androidUser = snapshot.user.toString(); host = endpoint.host; this.port = endpoint.port; readAt = snapshot.readAt
                    })
                    dao.updateTask(taskId!!, "COMPLETED", if (snapshot.uniqueIdentity) if (pairingSent) "配对与 TLS 连接已完成  设备与当前用户已核对" else "设备与当前安卓用户已读取  未修改电视" else "设备信息已读取  缺少唯一标识  不保存设备绑定", pairingSent, snapshot.key, System.currentTimeMillis())
                    snapshot
                }
                ensureActive()
                mutable.update { it.copy(device = result, busy = false, phase = "局域网已连接", error = null) }
            } catch (cancelled: CancellationException) { interrupted = true; throw cancelled }
            catch (failure: Exception) {
                session.close()
                val message = errorMessage(failure)
                taskId?.let { withContext(NonCancellable + Dispatchers.IO) {
                    dao.updateTask(it, if (pairingSent) "UNKNOWN" else "FAILED", message, pairingSent, "", System.currentTimeMillis())
                } }
                if (client === session) mutable.update { it.copy(busy = false, device = null, phase = "连接未完成", error = message) }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    taskId?.let { id ->
                        if (interrupted) dao.updateTask(id, if (pairingSent) "UNKNOWN" else "INTERRUPTED", if (pairingSent) "配对已停止  授权结果待核对  不自动重试" else "连接已停止  未修改电视", pairingSent, "", System.currentTimeMillis())
                    }
                    val records = dao.tasks(); val cached = dao.devices().firstOrNull()
                    mutable.update { it.copy(records = records, cached = cached) }
                }
            }
        }
    }
    fun confirmIdentityChange() {
        if (mutable.value.busy) return
        val conflict = mutable.value.identityConflict ?: return
        pendingIdentityApproval = IdentityApproval(conflict.previous.identityKey, conflict.candidate.key, conflict.candidate.endpoint, conflict.tls)
        connect(conflict.candidate.endpoint.host, conflict.candidate.endpoint.port.toString())
    }
    fun cancelIdentityChange() { pendingIdentityApproval = null; mutable.update { it.copy(identityConflict = null) } }
    fun readApps() {
        val device = mutable.value.device ?: return
        val session = client ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        operation = viewModelScope.launch {
            try {
                val apps = withContext(Dispatchers.IO) {
                    session.listPackages(device.user, system = false).map { ListedApp(it, false) } +
                        session.listPackages(device.user, system = true).map { ListedApp(it, true) }
                }
                mutable.update { it.copy(busy = false, apps = apps.distinctBy(ListedApp::packageName).sortedBy(ListedApp::packageName), appsRead = true) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { disconnect("应用读取未完成，连接需要重新核对"); mutable.update { it.copy(error = errorMessage(e)) } }
        }
    }
    private fun <T> execute(kind: String, title: String, write: Boolean = false,
        summary: String, work: (AdbClient, DeviceSnapshot, TaskExecution) -> T, apply: (T) -> Unit = {}) {
        val device = mutable.value.device ?: return
        val session = client ?: return
        if (mutable.value.busy || !mutable.value.ready) return
        if (write && !device.uniqueIdentity) { mutable.update { it.copy(error = "设备缺少唯一标识，保持只读") }; return }
        mutable.update { it.copy(busy = true, error = null, feedback = null, phase = title) }
        operation = viewModelScope.launch {
            var id: Long? = null
            var sent = false
            var finished = false
            try {
                val value = withContext(Dispatchers.IO) {
                    id = dao.insertTask(TaskEntry().apply {
                        this.kind = kind; this.title = title; deviceKey = device.key; writeOperation = write; androidUser = device.user
                        createdAt = System.currentTimeMillis(); updatedAt = createdAt
                    })
                    session.assertCurrentUser(device.user)
                    dao.updateTask(id!!, "READING", "已核对当前用户，正在执行请求", false, device.key, System.currentTimeMillis())
                    val controls = TaskExecution(coroutineContext) { target, baseline, expected ->
                        check(write) { "只读任务不能发送写入" }
                        check(dao.prepareSend(id!!, target, baseline, expected, device.user, System.currentTimeMillis()) == 1) { "任务计划未能保存，停止发送" }
                        sent = true
                    }
                    val result = work(session, device, controls)
                    dao.updateTask(id!!, "COMPLETED", summary, sent, device.key, System.currentTimeMillis())
                    finished = true
                    result
                }
                ensureActive()
                apply(value)
                mutable.update { it.copy(busy = false, feedback = summary, phase = "局域网已连接") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                val message = errorMessage(e)
                withContext(NonCancellable + Dispatchers.IO) { id?.let {
                    dao.updateTask(it, if (sent) "UNKNOWN" else "FAILED", message, sent, device.key, System.currentTimeMillis())
                }; finished = true }
                session.close()
                if (client === session) { client = null; mutable.update { it.copy(busy = false, device = null, error = message, phase = "连接需重新核对", capture = null) } }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (!finished) id?.let { dao.updateTask(it, if (sent) "UNKNOWN" else "INTERRUPTED", if (sent) "操作已发出  结果待核对  不自动重发" else "任务已中断  未发送写入", sent, device.key, System.currentTimeMillis()) }
                    val records = dao.tasks(); mutable.update { it.copy(records = records) }
                }
            }
        }
    }
    fun readFiles() = execute("LIST_FILES", "读取电视目录", summary = "已读取 Download 单层目录  未修改文件",
        work = { session, device, _ -> require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }; session.listDownload() }, apply = { result -> mutable.update { it.copy(files = result, filesRead = true) } })
    fun checkConnection() = execute("CHECK_CONNECTION", "检查管理连接", summary = "握手后的设备身份与当前用户已重新读回  未修改电视",
        work = { session, device, _ -> session.inspect(device.endpoint).also { require(it.key == device.key) { "当前会话的设备身份已变化，请重新连接核对" } } },
        apply = { device -> mutable.update { it.copy(device = device) } })
    fun sendKey(key: RemoteKey) = execute("REMOTE_KEY", "发送遥控按键", write = true,
        summary = "按键指令已发送  画面效果请在电视上观察", work = { session, _, sent -> sent("keyevent:${key.code}", "当前用户已核对", "退出码 0  画面效果待观察"); session.key(key) })
    fun sendText(value: String) {
        if (value.length !in 1..200 || value.any { it.code !in 32..126 } || value.contains("%s")) {
            mutable.update { it.copy(error = "当前输入通道仅支持 1 至 200 个英文、数字与常规符号，中文需电视输入接口") }; return
        }
        execute("REMOTE_TEXT", "发送输入文字", write = true, summary = "文字指令已发送  输入结果请在电视上观察",
            work = { session, _, sent -> sent("focused-input", "当前用户已核对  不记录输入文字", "退出码 0  输入效果待观察"); session.text(value) })
    }
    fun screenshot() = execute("SCREENSHOT", "读取电视画面", summary = "已读取当前电视截图  未修改电视",
        work = { session, device, _ ->
            val bytes = session.screenshot()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 16777216) { "截图尺寸无法核对或超限" }
            val file = File(app.cacheDir, "capture-${UUID.randomUUID()}.png")
            file.outputStream().use { it.write(bytes) }
            Capture(file.absolutePath, device.key, System.currentTimeMillis())
        }, apply = { capture -> mutable.update { it.copy(capture = capture) } })
    fun pullFile(file: RemoteFile, destination: Uri, expectedDeviceKey: String) {
        if (mutable.value.device?.key != expectedDeviceKey) { mutable.update { it.copy(error = "设备已变化，请重新选择文件") }; return }
        require(file.regular && !file.directory)
        execute("PULL_FILE", "保存电视文件", summary = "文件字节与目录大小已核对  已保存到所选手机位置",
            work = { session, device, _ ->
                require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }
                val fresh = session.listDownload().firstOrNull { it.path == file.path }
                require(fresh == file && fresh.regular) { "文件状态已变化，请刷新目录后重新选择" }
                require(file.bytes <= 512L * 1024 * 1024) { "单文件传输上限为 512 MB" }
                requireNotNull(app.contentResolver.openOutputStream(destination)).use { target ->
                    val size = session.pullDownload(file.path, target, file.bytes) { n -> mutable.update { it.copy(phase = "正在接收文件  $n / ${file.bytes} 字节") } }
                    require(size == file.bytes) { "接收长度与目录记录不一致，请重新核对" }
                }
            })
    }
    fun pushFile(uri: Uri, name: String, expectedDeviceKey: String) {
        if (mutable.value.device?.key != expectedDeviceKey) { mutable.update { it.copy(error = "设备已变化，请重新选择发送目标") }; return }
        runCatching { RemotePaths.name(name) }.onFailure { mutable.update { s -> s.copy(error = "文件名包含不支持的路径字符，请重新选择") }; return }
        execute("PUSH_FILE", "发送文件到电视", write = true, summary = "新文件已发送  长度与 SHA-256 读回一致  未执行 APK 安装",
            work = { session, device, sent ->
                require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }
                val cached = File(app.cacheDir, "upload-${UUID.randomUUID()}.bin")
                val digest = MessageDigest.getInstance("SHA-256")
                var length = 0L
                try { (app.contentResolver.openInputStream(uri) ?: throw IOException("无法读取所选手机文件，请重新选择")).use { source -> cached.outputStream().use { target ->
                    val buffer = ByteArray(65536)
                    while (true) { val n = source.read(buffer); if (n == -1) break
                        sent.checkActive()
                        length += n; require(length <= 512L * 1024 * 1024) { "单文件传输上限为 512 MB" }
                        digest.update(buffer, 0, n); target.write(buffer, 0, n)
                    }
                } } } catch (e: SecurityException) { throw IOException("手机文件读取授权已失效，请重新选择", e) }
                  catch (e: IOException) { throw IOException("手机文件准备未完成，请检查来源权限和可用空间", e) }
                val expected = digest.digest()
                val newName = "quiet-upload-${UUID.randomUUID()}-${name.take(45)}"
                require(session.listDownload().none { it.name == newName }) { "目标文件名已存在，请重新选择发送" }
                sent("/sdcard/Download/$newName", "目标文件不存在", "bytes=$length sha256=" + expected.joinToString("") { "%02x".format(it) })
                val path = cached.inputStream().use { source -> session.pushNewDownload(newName, source, length) { n -> mutable.update { it.copy(phase = "正在发送文件  $n / $length 字节") } } }
                mutable.update { it.copy(phase = "正在读回文件校验") }
                val actual = MessageDigest.getInstance("SHA-256")
                val sink = object : OutputStream() { override fun write(value: Int) { actual.update(value.toByte()) }
                    override fun write(bytes: ByteArray, start: Int, size: Int) { actual.update(bytes, start, size) } }
                val count = session.pullDownload(path, sink, length) {}
                require(count == length && MessageDigest.isEqual(expected, actual.digest())) { "电视文件校验未通过，保留为结果待核对" }
                session.listDownload()
            }, apply = { files -> mutable.update { it.copy(files = files, filesRead = true) } })
    }
    fun deleteFile(file: RemoteFile, expectedDeviceKey: String) {
        if (mutable.value.device?.key != expectedDeviceKey) { mutable.update { it.copy(error = "设备已变化，请重新核对删除目标") }; return }
        execute("DELETE_FILE", "删除单个电视文件", write = true, summary = "所选单个文件已删除  已读回核对  未处理其他文件或目录",
            work = { session, device, sent ->
                require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }
                val current = session.listDownload().firstOrNull { it.path == file.path }
                require(file.regular && current == file) { "文件状态已变化，请刷新后重新核对" }
                sent(file.path, "mode=${file.mode} bytes=${file.bytes} mtime=${file.modified}", "目标单文件不存在  无数据恢复"); session.deleteDownload(file); session.listDownload()
            }, apply = { files -> mutable.update { it.copy(files = files, filesRead = true) } })
    }
    fun disconnect(reason: String = "已断开手机连接") {
        pendingIdentityApproval = null
        stopSearch(); pairingClient?.close(); pairingClient = null; client?.close(); client = null; operation?.cancel()
        mutable.update { it.copy(device = null, busy = false, phase = reason, error = null, apps = emptyList(), appsRead = false, files = emptyList(), filesRead = false, capture = null, feedback = null, identityConflict = null) }
    }
    override fun onCleared() { pairingClient?.close(); client?.close(); discovery.close(); connectivity.unregisterNetworkCallback(callback) }
    private fun errorMessage(failure: Exception): String = when (failure) {
        is SocketTimeoutException -> "连接或授权超时，请核对电视地址、调试端口和授权提示"
        is SecurityException -> "局域网访问被系统拒绝，请在手机设置中检查权限"
        is IOException -> failure.message?.takeIf { it.any { c -> c.code > 127 } } ?: "连接不可用，请检查网络、端口及电视授权"
        is IllegalArgumentException, is IllegalStateException -> failure.message ?: "设备响应无法核对"
        else -> "本次检查未完成，请重新连接核对；现有记录保留"
    }
}
