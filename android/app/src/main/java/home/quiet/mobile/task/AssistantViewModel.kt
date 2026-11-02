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
)

class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as QuietApplication
    private val dao = app.database.assistantDao()
    private val mutable = MutableStateFlow(AssistantState())
    val state = mutable.asStateFlow()
    private val discovery = DeviceDiscovery(app)
    private var searchJob: Job? = null
    private var operation: Job? = null
    private var previewJob: Job? = null
    private var client: AdbClient? = null
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) { viewModelScope.launch {
            if (mutable.value.device != null || mutable.value.busy) disconnect("手机网络已变化，请重新连接并核对")
        } }
    }
    init {
        connectivity.registerDefaultNetworkCallback(callback)
        viewModelScope.launch {
            app.preferences.values.collect { prefs -> mutable.update { it.copy(preferences = prefs) } }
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
            old.copy(discoveries = (old.discoveries.filterNot { it.host == device.host && it.port == device.port } + device).take(30))
        } }, failed = { mutable.update { it.copy(searching = false, searchMessage = "搜索不可用，请检查局域网权限或使用 IP 连接") } })
        searchJob = viewModelScope.launch {
            delay(8000); discovery.close()
            mutable.update { it.copy(searching = false, searchMessage = if (it.discoveries.isEmpty()) "没有发现广播服务，可使用 IP 连接" else "选择设备后仍需授权并核对身份") }
        }
    }
    fun stopSearch() { searchJob?.cancel(); discovery.close(); mutable.update { it.copy(searching = false) } }

    fun connect(address: String, port: String) {
        if (!mutable.value.ready || mutable.value.busy) return
        val endpoint = try { Endpoint.parse(address, port) } catch (e: IllegalArgumentException) {
            mutable.update { it.copy(error = e.message) }; return
        }
        stopSearch(); client?.close()
        mutable.update { it.copy(busy = true, device = null, apps = emptyList(), appsRead = false, error = null, phase = "正在连接电视") }
        val session = AdbClient(); client = session
        operation = viewModelScope.launch {
            var taskId: Long? = null
            var interrupted = false
            try {
                val result = withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    taskId = dao.insertTask(TaskEntry().apply { createdAt = now; updatedAt = now })
                    dao.updateTask(taskId!!, "CONNECTING", "正在建立 ADB 通道", false, "", now)
                    session.connect(endpoint, IdentityStore(app).load()) {
                        mutable.update { it.copy(phase = "请在电视上允许此手机的调试授权") }
                        dao.updateTask(taskId!!, "AUTHORIZING", "等待电视授权", false, "", System.currentTimeMillis())
                    }
                    mutable.update { it.copy(phase = "正在核对设备与安卓用户") }
                    dao.updateTask(taskId!!, "READING", "读取设备身份和当前用户", false, "", System.currentTimeMillis())
                    val snapshot = session.inspect(endpoint)
                    val previous = dao.devices().firstOrNull { it.host == endpoint.host && it.port == endpoint.port }
                    if (previous != null && previous.identityKey != snapshot.key) {
                        throw IOException("此地址的设备或固件身份已变化，请核对后使用新的设备连接信息")
                    }
                    if (snapshot.uniqueIdentity) dao.saveDevice(DeviceEntry().apply {
                        identityKey = snapshot.key; manufacturer = snapshot.manufacturer; model = snapshot.model
                        api = snapshot.api.toString(); release = snapshot.release; abi = snapshot.abi
                        androidUser = snapshot.user.toString(); host = endpoint.host; this.port = endpoint.port; readAt = snapshot.readAt
                    })
                    dao.updateTask(taskId!!, "COMPLETED", if (snapshot.uniqueIdentity) "设备与当前安卓用户已读取  未修改电视" else "设备信息已读取  缺少唯一标识  不保存设备绑定", false, snapshot.key, System.currentTimeMillis())
                    snapshot
                }
                ensureActive()
                mutable.update { it.copy(device = result, busy = false, phase = "局域网已连接", error = null) }
            } catch (cancelled: CancellationException) { interrupted = true; throw cancelled }
            catch (failure: Exception) {
                session.close()
                val message = errorMessage(failure)
                taskId?.let { withContext(NonCancellable + Dispatchers.IO) {
                    dao.updateTask(it, "FAILED", message, false, "", System.currentTimeMillis())
                } }
                mutable.update { it.copy(busy = false, device = null, phase = "连接未完成", error = message) }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    taskId?.let { id ->
                        if (interrupted) dao.updateTask(id, "INTERRUPTED", "连接已停止  未修改电视", false, "", System.currentTimeMillis())
                    }
                    val records = dao.tasks(); val cached = dao.devices().firstOrNull()
                    mutable.update { it.copy(records = records, cached = cached) }
                }
            }
        }
    }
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
    fun disconnect(reason: String = "已断开手机连接") {
        stopSearch(); client?.close(); client = null; operation?.cancel()
        mutable.update { it.copy(device = null, busy = false, phase = reason, error = null, apps = emptyList(), appsRead = false) }
    }
    override fun onCleared() { client?.close(); discovery.close(); connectivity.unregisterNetworkCallback(callback) }
    private fun errorMessage(failure: Exception): String = when (failure) {
        is SocketTimeoutException -> "连接或授权超时，请核对电视地址、调试端口和授权提示"
        is SecurityException -> "局域网访问被系统拒绝，请在手机设置中检查权限"
        is IOException -> failure.message?.takeIf { it.any { c -> c.code > 127 } } ?: "连接不可用，请检查网络、端口及电视授权"
        is IllegalArgumentException, is IllegalStateException -> failure.message ?: "设备响应无法核对"
        else -> "本次检查未完成，请重新连接核对；现有记录保留"
    }
}
