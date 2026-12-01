package home.quiet.mobile.task

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import home.quiet.mobile.QuietApplication
import home.quiet.mobile.adb.*
import home.quiet.mobile.data.*
import home.quiet.mobile.release.*
import home.quiet.mobile.apps.*
import home.quiet.mobile.rules.AppAction
import home.quiet.mobile.rules.*
import home.quiet.mobile.desktop.*
import home.quiet.mobile.personal.*
import home.quiet.mobile.remote.*
import home.quiet.mobile.ai.*
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.io.File
import java.io.OutputStream
import android.net.Uri
import android.content.Intent
import androidx.core.content.FileProvider
import android.graphics.BitmapFactory
import java.security.MessageDigest
import java.util.UUID
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import home.quiet.mobile.results.*

data class ListedApp(val packageName: String, val system: Boolean, val label: String? = null, val enabled: Int? = null, val bytes: Long? = null,
    val versionName: String? = null, val versionCode: Long? = null, val icon: String? = null)
private val readsWithConnectionProbe = setOf("LIST_APPS", "READ_APP", "READ_APP_OUTCOMES", "PREPARE_INSTALL", "READ_SETUP", "READ_DEVICE_INFO")

private data class AppsReadResult(
    val apps: List<ListedApp>, val message: String?, val profile: FirmwareProfile?,
    val retained: Set<RetainedFunction>, val snapshot: AppListSnapshot?,
)
data class BackupRestoreRequest(val id: String, val previousRecord: String)

data class TvBridgeState(
    val status: String = "IDLE",
    val session: TvBridgeSession? = null,
    val frame: TvBridgeFrame? = null,
    val message: String = "连接电视后自动读取桌面设置",
    val syncing: Boolean = false,
    val parentRecovery: String? = null,
    val backupRestore: BackupRestoreRequest? = null,
    val weatherPlaces: List<JSONObject> = emptyList(),
    val aboutDevice: JSONObject? = null,
    val aboutRuntime: JSONObject? = null,
    val pendingAdjustments: Map<Pair<String, String>, Int> = emptyMap(),
) {
    val connected: Boolean get() = status == "CONNECTED" && session != null && frame != null
}
data class DeviceInfo(val storage: StorageSpace?, val quietPackages: List<PackageState>, val readAt: Long, val display: List<String?> = emptyList(), val mac: String? = null)
class TaskPreconditionException(message: String) : IllegalStateException(message)
class InstallSourceException(message: String) : IllegalStateException(message)
data class AssistantState(
    val screenPower: ScreenPower = ScreenPower.Unknown,
    val tvComponents: String = "",
    val tvComponentsTarget: String = "",
    val tvBridge: TvBridgeState = TvBridgeState(),
    val childLink: ChildLink = ChildLink(),
    val ready: Boolean = false,
    val preferences: Preferences = Preferences(),
    val device: DeviceSnapshot? = null,
    val cached: DeviceEntry? = null,
    val devices: List<DeviceEntry> = emptyList(),
    val selectedDevice: DeviceEntry? = null,
    val deviceNames: Map<String, String> = emptyMap(),
    val deviceListBusy: Boolean = false,
    val busy: Boolean = false,
    val operationRevision: Long = 0,
    val phase: String = "尚未连接电视",
    val error: String? = null,
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val connectionMethod: ConnectionMethod = ConnectionMethod.Lan,
    val records: List<TaskEntry> = emptyList(),
    val pendingDesktopTasks: List<TaskEntry> = emptyList(),
    val apps: List<ListedApp> = emptyList(),
    val appsRead: Boolean = false,
    val appsMessage: String? = null,
    val appListSnapshot: AppListSnapshot? = null,
    val deviceInfo: DeviceInfo? = null,
    val discoveries: List<DiscoveredDevice> = emptyList(),
    val searching: Boolean = false,
    val searchMessage: String = "搜索真实广播的 ADB 服务",
    val files: List<RemoteFile> = emptyList(),
    val filesRead: Boolean = false,
    val fileDirectory: String = RemotePaths.DOWNLOAD,
    val capture: Capture? = null,
    val feedback: String? = null,
    val identityConflict: IdentityConflict? = null,
    val artifact: ApkArtifact? = null,
    val installPlan: InstallPlan? = null,
    val phoneAppInstallPlan: InstallPlan? = null,
    val artifactPurpose: InstallPurpose = InstallPurpose.GENERAL,
    val installation: InstallationReceipt? = null,
    val setup: DesktopSetup? = null,
    val installRead: Boolean = false,
    val homeSupported: Boolean = false,
    val activeTask: String? = null,
    val progress: TransferProgress? = null,
    val appDetails: AppDetails? = null,
    val appChanges: List<AppChange> = emptyList(),
    val appChangesIncomplete: Int = 0,
    val appOutcomeEvidence: AppOutcomeEvidence? = null,
    val performanceReport: PerformanceReport? = null,
    val performanceProgress: PerformanceProgress? = null,
    val adObservations: AdObservations? = null,
    val desktopPlans: List<DesktopPlan> = emptyList(),
    val desktopJournal: DesktopJournal? = null,
    val desktopService: DesktopServiceStatus? = null,
    val tvGuard: TvGuardStatus? = null,
    val selectedRelease: ReleaseArtifact? = null,
    val quietTvUpdate: QuietTvUpdate? = null,
    val retainedFunctions: Set<RetainedFunction> = RetainedFunction.entries.toSet(),
    val recommendationProfile: FirmwareProfile? = null,
    val mobileUpdate: MobileUpdateState = MobileUpdateState(),
    val personalLink: PersonalLink = PersonalLink(),
    val remoteBinding: RemoteBinding? = null,
    val remoteConnected: Boolean = false,
    val remoteCheckedAt: Long = 0,
    val ai: AiState = AiState(),
) {
    val outcomeDeviceKey get() = device?.key ?: selectedDevice?.identityKey
    val outcomeUser get() = device?.user ?: selectedDevice?.androidUser?.toIntOrNull()
    val cachedAppList get() = appListSnapshot?.takeIf {
        device?.uniqueIdentity != false && it.matches(outcomeDeviceKey, outcomeUser)
    }
    val showingCachedApps get() = !appsRead && apps.isEmpty() && cachedAppList != null
    val visibleApps get() = if (showingCachedApps) cachedAppList?.apps.orEmpty() else apps
    val adContext:AdContext? get() {
        val d=device ?: return null;val s=setup ?: return null
        if(!d.uniqueIdentity || !d.fingerprintHash.matches(Regex("[a-f0-9]{64}")) || s.deviceKey!=d.key || !s.complete || hasPendingDesktopWrite())return null
        return AdContext(d.key,d.fingerprintHash,d.user,s.revision,latestAdChange(records,d.key,d.user))
    }
    val performance get() = performanceReport?.takeIf { it.deviceKey == outcomeDeviceKey && it.user == outcomeUser &&
        (device == null || device.uniqueIdentity && it.fingerprintHash == device.fingerprintHash) }
    val appOutcomes: AppOutcomeSummary? get() {
        val key = outcomeDeviceKey ?: return null
        val user = outcomeUser ?: return null
        if (device?.uniqueIdentity == false) return null
        return AppOutcomes.summarize(appChanges, records, key, user, appOutcomeEvidence, appChangesIncomplete)
    }
    val appRecommendations get() = apps.map { a -> AppRecommendations.evaluate(RecommendationInput(a.packageName,a.system,a.versionCode,a.enabled),recommendationProfile,retainedFunctions,
        appDetails?.takeIf { it.deviceKey==device?.key && it.user==device?.user }) }
    fun deviceLabel(key: String, fallback: String): String = deviceNames[key]?.takeIf { it.isNotBlank() } ?: fallback
    val currentQuietTvUpdate get() = quietTvUpdate?.takeIf { update ->
        device?.let(update::matches)
            ?: (selectedDevice?.let { it.identityKey == update.target.key && it.androidUser.toIntOrNull() == update.target.user } != false)
    }
    val currentPower get() = screenPower.takeIf { device != null }
    val targetName: String get() = device?.let { deviceLabel(it.key, it.model) }
        ?: selectedDevice?.let { deviceLabel(it.identityKey, it.model) } ?: "尚未连接电视"
    val personalSettingsReady: Boolean get() = device?.let { target ->
        target.uniqueIdentity && personalLink.loaded && personalLink.status in setOf("READY", "SYNCED") &&
            personalLink.snapshot != null && personalLink.capabilities != null &&
            personalLink.binding?.peer?.let { it.deviceKey == target.key && it.androidUser == target.user } == true
    } == true
}
data class Capture(val path: String, val deviceKey: String, val createdAt: Long)
data class TransferProgress(val bytes: Long, val total: Long) { val fraction get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f }
data class IdentityConflict(val previous: DeviceEntry, val candidate: DeviceSnapshot, val tls: Boolean)
private data class IdentityApproval(val previousKey: String, val newKey: String, val endpoint: Endpoint, val tls: Boolean)

internal fun identityMatches(previous: String?, actual: String, approvedPrevious: String?, approvedActual: String?) =
    previous == null || previous == actual || (previous == approvedPrevious && actual == approvedActual)

internal class TaskExecution(private val context: kotlin.coroutines.CoroutineContext, val taskId: Long = -1, private val send: (String, String, String) -> Unit) {
    fun checkActive() = context.ensureActive()
    operator fun invoke(target: String, baseline: String, expected: String) { checkActive(); send(target, baseline, expected) }
}

class AssistantViewModel internal constructor(application: Application, private val createAiClient:(AiConfig,SecretStore)->AiClient) : AndroidViewModel(application) {
    constructor(application:Application):this(application,{config,vault->AiClient(config,vault)})
    private val app = application as QuietApplication
    private val dao = app.database.assistantDao()
    private val outcomeStore = AppOutcomeStore(dao)
    private val performanceStore = PerformanceStore(dao)
    private val adStore = AdObservationStore(dao)
    private val mutable = MutableStateFlow(AssistantState())
    val state = mutable.asStateFlow()
    private val discovery = DeviceDiscovery(app)
    private var searchJob: Job? = null
    private var operation: Job? = null
    private var phoneEpoch = 0L
    private var previewJob: Job? = null
    private var pendingPersonal: PersonalSettings? = null
    @Volatile private var settingsClient: SettingsClient? = null
    @Volatile private var tvBridgeClient: TvBridgeClient? = null
    private var bridgeAdjustmentJob: Job? = null
    private var bridgeAdjustmentSession: TvBridgeSession? = null
    private val bridgeImageCache = object : android.util.LruCache<String, ByteArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private val sceneImageRequests = Semaphore(3)
    @Volatile private var remoteClient: RemoteBindingClient? = null
    @Volatile private var aiClient: AiClient? = null
    private var aiJob: Job? = null
    @Volatile private var webResearch: WebResearch? = null
    private val agentStoreLock = Mutex()
    private var agentEpoch = 0L
    private var personalBaseline: PersonalSettings? = null
    private val personalFields = linkedMapOf<String, Long>()
    private var personalSequence = 0L
    private var personalPreviewEpoch = 0L
    @Volatile private var uiActive = false
    private var personalLiveJob: Job? = null
    private var personalDraftJob: Job? = null
    private val personalDraftLock = Mutex()
    private val observationLock = Mutex()
    private val recommendationLock = Mutex()
    @Volatile private var client: AdbClient? = null
    private var mirror: home.quiet.mobile.mirror.MirrorSession? = null
    @Volatile private var pairingClient: AdbPairing? = null
    private var pendingIdentityApproval: IdentityApproval? = null
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var connectionProbe: Job? = null
    private var lastAutomaticReconnectAt: Long? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            viewModelScope.launch { checkAfterNetworkChange() }
        }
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
                dao.tasks() to dao.devices()
            }
            val selection = withContext(Dispatchers.IO) { dao.item("selected-device") }
            val selected = if (selection == null) stored.second.firstOrNull() else stored.second.firstOrNull {
                it.identityKey == runCatching { JSONObject(selection.json).getString("key") }.getOrNull()
            }
            val names = withContext(Dispatchers.IO) { dao.items("DEVICE_NAME").mapNotNull { item ->
                runCatching { JSONObject(item.json).let { it.getString("deviceKey") to it.getString("name") } }.getOrNull()
            }.toMap() }
            mutable.update { it.copy(ready = false, records = stored.first, cached = stored.second.firstOrNull(), devices = stored.second,
                selectedDevice = selected, deviceNames = names,
                connectionStatus = if (stored.first.any { r -> r.state == "UNKNOWN" && r.writeOperation && r.deviceKey == selected?.identityKey }) ConnectionStatus.Pending else it.connectionStatus) }
            val outcomes = withContext(Dispatchers.IO) { outcomeStore.records() to selected?.androidUser?.toIntOrNull()?.let { user -> outcomeStore.load(selected.identityKey, user) } }
            mutable.update { it.copy(appChanges = outcomes.first.changes, appChangesIncomplete = outcomes.first.incomplete, appOutcomeEvidence = outcomes.second) }
            val performance = withContext(Dispatchers.IO) { selected?.androidUser?.toIntOrNull()?.let { performanceStore.recovered(selected.identityKey,it) } }
            mutable.update { if (it.outcomeDeviceKey == selected?.identityKey) it.copy(performanceReport=performance) else it }
            val ads=withContext(Dispatchers.IO) { selected?.androidUser?.toIntOrNull()?.let { adStore.load(selected.identityKey,it) } }
            mutable.update { if(it.outcomeDeviceKey==selected?.identityKey)it.copy(adObservations=ads) else it }
            val remote = withContext(Dispatchers.IO) { selected?.let { remoteForDevice(it.identityKey) } }
            mutable.update { if (it.selectedDevice?.identityKey == selected?.identityKey) it.copy(remoteBinding = remote) else it }
            val ai = withContext(Dispatchers.IO) { val config = dao.item("ai-config")?.json?.let { runCatching { AiConfig.parse(it) }.getOrNull() }; val key = config?.let { runCatching { SecretStore(app).read(it.credentialName) }.getOrNull() }; val has = key!=null; key?.fill(0); val search=runCatching{SecretStore(app).read(WebResearch.CREDENTIAL)}.getOrNull();val hasSearch=search!=null;search?.fill(0); AiState(config=config,hasKey=has,hasSearchKey=hasSearch,session=selected?.let{loadAgent(it.identityKey)}) }
            mutable.update { it.copy(ready=true,ai=ai.copy(answer=ai.session?.lastAnswer().orEmpty())) }
            finishMobileUpdate(false)
        }
    }
    fun setControlNotification(value: Boolean) { viewModelScope.launch { app.preferences.setControlNotification(value) } }
    fun setFollowSystem(value: Boolean) { viewModelScope.launch { app.preferences.setFollowSystem(value) } }
    fun setDark(value: Boolean) { viewModelScope.launch { app.preferences.setDark(value) } }
    private fun remoteForDevice(key: String): RemoteBinding? = dao.item("remote-binding:$key")?.takeIf { it.kind == "REMOTE_BINDING" }
        ?.json?.let { runCatching { RemoteBinding.parse(it) }.getOrNull() }
    private suspend fun storeDeviceDraft(key: String, preferences: Preferences) {
        SecretStore(app).put("personal-draft:$key", preferences.personal.json().toByteArray())
        val context = JSONObject().put("baseline", app.preferences.deviceDraftBaseline() ?: preferences.personal.json())
            .put("dirty", preferences.personalDirty)
        SecretStore(app).put("personal-context:$key", context.toString().toByteArray())
    }
    private suspend fun restoreDeviceDraft(key: String?): Pair<PersonalSettings?, Boolean> {
        val saved = key?.let { SecretStore(app).read("personal-draft:$it") }
        val personal = try { saved?.let { PersonalSettings.parse(it.toString(Charsets.UTF_8)) } } finally { saved?.fill(0) }
        val meta = key?.let { SecretStore(app).read("personal-context:$it") }
        val context = try { meta?.let { JSONObject(it.toString(Charsets.UTF_8)) } } finally { meta?.fill(0) }
        val dirty = context?.optBoolean("dirty") ?: (personal != null)
        app.preferences.activateDeviceDraft(personal ?: PersonalSettings(), personal != null, context?.optString("baseline"), dirty)
        return personal to dirty
    }
    fun selectDevice(key: String?, after: () -> Unit = {}) {
        if (mutable.value.busy || mutable.value.deviceListBusy || !mutable.value.ready) return
        val selected = key?.let { id -> mutable.value.devices.firstOrNull { it.identityKey == id } ?: return }
        if (mutable.value.device?.key == key && key != null) { after(); return }
        val previous = mutable.value.selectedDevice?.identityKey ?: mutable.value.device?.key
        val draft = mutable.value.preferences.let { it.copy(personalDirty = it.personalDirty || pendingPersonal != null) }
        mutable.update { it.copy(deviceListBusy = true, quietTvUpdate = null) }
        disconnect()
        personalDraftJob?.cancel(); previewJob?.cancel(); pendingPersonal = null; stopAi()
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (previous != null && draft.personalPreviewAvailable) storeDeviceDraft(previous, draft)
                    val restored = restoreDeviceDraft(key)
                    saveDocument("selected-device", "DEVICE_SELECTION", JSONObject().put("key", key.orEmpty()).toString())
                    Triple(restored.first, restored.second, key?.let(::remoteForDevice))
                }
                val outcome = withContext(Dispatchers.IO) { selected?.androidUser?.toIntOrNull()?.let { user -> outcomeStore.load(selected.identityKey, user) } }
                val performance = withContext(Dispatchers.IO) { selected?.androidUser?.toIntOrNull()?.let { performanceStore.recovered(selected.identityKey,it) } }
                val ads=withContext(Dispatchers.IO) { selected?.androidUser?.toIntOrNull()?.let { adStore.load(selected.identityKey,it) } }
                mutable.update { it.copy(selectedDevice = selected, remoteBinding = result.third, setup = null, artifact = null, appDetails = null, appOutcomeEvidence = outcome, performanceReport=performance,performanceProgress=null,adObservations=ads,
                    personalLink = PersonalLink(), ai = it.ai.copy(answer = "", targetKey = null, session = null, proposal = null, routes = null, handoff = null),
                    preferences = it.preferences.copy(personal = result.first ?: PersonalSettings(), personalPreviewAvailable = true,
                        personalDirty = result.second, personalReadAt = 0, personalSource = ""), deviceListBusy = false) }
                val agent=withContext(Dispatchers.IO){key?.let(::loadAgent)}
                mutable.update{it.copy(ai=it.ai.copy(session=agent,answer=agent?.lastAnswer().orEmpty()))}
                after()
            } catch (e: Exception) { mutable.update { it.copy(deviceListBusy = false, error = "设备切换未完成，原记录保留，请重试") } }
        }
    }
    fun renameDevice(key: String, name: String, after: () -> Unit = {}) {
        val label = name.trim()
        if (label.isEmpty() || label.length > 40 || mutable.value.busy || mutable.value.deviceListBusy || mutable.value.devices.none { it.identityKey == key }) return
        mutable.update { it.copy(deviceListBusy = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { saveDocument("device-name:$key", "DEVICE_NAME", JSONObject().put("deviceKey", key).put("name", label).toString()) }
                mutable.update { it.copy(deviceNames = it.deviceNames + (key to label), deviceListBusy = false) }; after()
            } catch (e: Exception) { mutable.update { it.copy(deviceListBusy = false, error = "备注未保存，请重试") } }
        }
    }
    fun forgetDevice(key: String) {
        if (mutable.value.busy || mutable.value.deviceListBusy || mutable.value.devices.none { it.identityKey == key }) return
        val current = mutable.value.device?.key == key || mutable.value.selectedDevice?.identityKey == key
        val draft = mutable.value.preferences.let { it.copy(personalDirty = it.personalDirty || pendingPersonal != null) }
        mutable.update { it.copy(deviceListBusy = true) }
        if (current) disconnect()
        viewModelScope.launch {
            try {
                val devices = withContext(Dispatchers.IO) {
                    if (current && draft.personalPreviewAvailable) {
                        personalDraftJob?.cancel(); pendingPersonal = null
                        storeDeviceDraft(key, draft)
                    }
                    dao.forgetDevice(key)
                    app.getSharedPreferences("television-wake", 0).edit().remove(key).apply()
                    if (current) {
                        saveDocument("selected-device", "DEVICE_SELECTION", JSONObject().put("key", "").toString())
                        app.preferences.activateDeviceDraft(PersonalSettings(), false)
                    }
                    dao.devices()
                }
                mutable.update { it.copy(devices = devices, cached = devices.firstOrNull(), deviceListBusy = false,
                    selectedDevice = if (current) null else it.selectedDevice, setup = if (current) null else it.setup,
                    remoteBinding = if (current) null else it.remoteBinding, personalLink = if (current) PersonalLink() else it.personalLink,
                    artifact = if (current) null else it.artifact, appDetails = if (current) null else it.appDetails,
                    appOutcomeEvidence = if (current) null else it.appOutcomeEvidence) }
            } catch (e: Exception) { mutable.update { it.copy(deviceListBusy = false, error = "设备移除未完成，请重新核对列表") } }
        }
    }
    fun startPersonalPreview() { viewModelScope.launch { app.preferences.setPersonal(mutable.value.preferences.personal) } }
    fun setPersonal(value: PersonalSettings) {
        personalPreviewEpoch++
        val normalized = value.normalized()
        val previous = JSONObject(mutable.value.preferences.personal.json())
        val next = JSONObject(normalized.json())
        if (mutable.value.personalSettingsReady) {
            next.keys().forEach { key -> if (previous.get(key) != next.get(key) && key in mutable.value.personalLink.capabilities?.fields.orEmpty()) personalFields[key] = ++personalSequence }
        }
        pendingPersonal = normalized
        mutable.update { it.copy(preferences = it.preferences.copy(personal = normalized)) }
        val deviceKey = mutable.value.device?.key ?: mutable.value.selectedDevice?.identityKey
        viewModelScope.launch { app.preferences.setPersonal(normalized) }
        personalDraftJob?.cancel()
        if (deviceKey != null) personalDraftJob = viewModelScope.launch {
            delay(250)
            try { personalDraftLock.withLock { ensureActive(); withContext(Dispatchers.IO) { val context = coroutineContext; SecretStore(app).put("personal-draft:$deviceKey", normalized.json().toByteArray(), context::ensureActive) } } }
            catch (e: Exception) { if (e is CancellationException) throw e; if (mutable.value.device?.key == deviceKey) mutable.update { it.copy(error = "此电视的手机草稿加密保存未完成，原草稿保留") } }
        }
        schedulePersonal()
    }
    fun discardPersonal() { personalPreviewEpoch++; personalLiveJob?.cancel(); personalFields.clear(); personalSequence++; pendingPersonal = null; viewModelScope.launch { app.preferences.discardPersonal() } }
    fun addMedia(value: PersonalMedia) {
        val media = (mutable.value.preferences.media + value).distinctBy { it.id }.take(100)
        mutable.update { it.copy(preferences = it.preferences.copy(media = media)) }
        viewModelScope.launch { app.preferences.setMedia(media) }
    }
    fun setLive(value: Boolean) {
        if (!mutable.value.personalSettingsReady || mutable.value.busy) return
        viewModelScope.launch { app.preferences.setLive(value) }
    }
    internal fun openMirror(surface: android.view.Surface, expected: DeviceSnapshot, softwareEncoder: Boolean): home.quiet.mobile.mirror.MirrorSession? {
        val primary = client ?: return null
        val before = mutable.value
        if (!uiActive || before.device != expected || !expected.uniqueIdentity || expected.api < 21 || before.busy || before.deviceListBusy) return null
        closeMirror()
        val remote = if (before.remoteConnected) remoteClient?.binding ?: return null else null
        val route = remote?.let { RemoteBindingClient(it, SecretStore(app), RemoteNodeService.core(app)) }
        fun current(): Boolean {
            val now = mutable.value
            return uiActive && client === primary && now.device == expected && !now.busy && !now.deviceListBusy &&
                now.remoteConnected == before.remoteConnected
        }
        val session = home.quiet.mobile.mirror.MirrorSession(app, expected, primary.tlsNegotiated,
            { AdbClient(AdbTls::upgrade, route?.let { bridge -> { _: Endpoint -> bridge.openAdb { check(current()) } } }) },
            ::current, { primary.assertCurrentUser(expected.user) }, recordingDirectory(expected.key, expected.user),
            { route?.close() }, softwareEncoder)
        mirror = session
        session.start(surface)
        return session
    }

    internal fun recordingDirectory(key: String, user: Int): File {
        val id = ApkInspector.sha256("$user:$key".toByteArray())
        return File(app.filesDir, "screen-recordings/$id")
    }

    internal fun releaseMirror(session: home.quiet.mobile.mirror.MirrorSession) {
        if (mirror === session) mirror = null
        session.close()
    }

    private fun closeMirror() {
        mirror?.close()
        mirror = null
    }
    fun setUiActive(value: Boolean) { uiActive = value; if (!value) {
        closeMirror()
        personalLiveJob?.cancel()
        if (mutable.value.activeTask == "MEASURE_PERFORMANCE") disconnect("测量已中断，请回到前台后重新发起")
    } }
    private fun schedulePersonal() {
        personalLiveJob?.cancel()
        if (!uiActive || !mutable.value.preferences.live || !mutable.value.personalSettingsReady || personalFields.isEmpty()) return
        val binding = mutable.value.personalLink.binding ?: return
        personalLiveJob = viewModelScope.launch {
            delay(220)
            state.first { !it.busy || it.device?.key != binding.peer.deviceKey }
            if (uiActive && mutable.value.device?.key == binding.peer.deviceKey && mutable.value.personalSettingsReady) applyPersonal()
        }
    }
    private fun verifiedSettingsPeer(session: AdbClient, device: DeviceSnapshot, pkg: String): VerifiedServicePeer {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa", "com.ts.launcher") && device.uniqueIdentity)
        val installed = session.packageState(pkg, device.user) ?: error("请先安装支持手机设置连接的 QuietTV")
        require(installed.installed && installed.enabled in 0..1 && device.fingerprintHash.matches(Regex("[0-9a-f]{64}"))) { "当前用户的 QuietTV 或固件身份尚未核对" }
        val archive = installedArtifact(session, installed, device, {}, identityOnly = true)
        return VerifiedServicePeer(device.key, device.user, device.endpoint.host, pkg, session.packageUid(pkg, device.user), installed.versionCode, device.fingerprintHash, archive.signers)
    }
    private fun assertSettingsSession(session: AdbClient, device: DeviceSnapshot, remote: SettingsClient) {
        val peer = remote.binding.peer
        require(peer.deviceKey == device.key && peer.androidUser == device.user && peer.fingerprintHash == device.fingerprintHash &&
            session.packageState(peer.packageName, device.user)?.let { it.installed && it.versionCode == peer.versionCode && it.enabled in 0..1 } == true && session.packageUid(peer.packageName, device.user) == peer.uid) { "设置目标的应用或用户状态已变化，请重新连接设置服务" }
    }
    private var componentPeer: VerifiedServicePeer? = null
    private var componentsMonitor: Job? = null
    private fun componentTarget(device: DeviceSnapshot) = "${device.key}:${device.user}"
    private fun componentPeer(session: AdbClient, device: DeviceSnapshot): VerifiedServicePeer {
        componentPeer?.takeIf { it.deviceKey==device.key && it.androidUser==device.user && session.packageState(it.packageName,device.user)?.versionCode==it.versionCode && session.packageUid(it.packageName,device.user)==it.uid }?.let { return it }
        for(pkg in listOf("home.quiet.tv.scopeqa","home.quiet.tv","com.coocaa.quiettv")) {
            val installed=session.packageState(pkg,device.user) ?: continue
            if(!installed.installed || installed.enabled !in 0..1)continue
            val reply=runCatching { session.componentCall(pkg,device.user) }.getOrNull() ?: continue
            val peer=verifiedSettingsPeer(session,device,pkg)
            require(reply.getInt("uid")==peer.uid && reply.getLong("versionCode")==peer.versionCode) { "电视组件应用身份已变化" }
            componentPeer=peer;return peer
        }
        throw TaskPreconditionException("请先安装支持组件下载的 QuietTV，再重新读取")
    }
    fun readTvComponents() = execute("READ_COMPONENTS","读取电视组件",summary="已核对当前电视组件状态  未启动下载或组网",work={session,device,c ->
        val peer=componentPeer(session,device);c.checkActive();Pair(componentTarget(device),session.componentCall(peer.packageName,device.user))
    },apply={result->mutable.update { it.copy(tvComponents=result.second.toString(),tvComponentsTarget=result.first) }})
    fun tvComponentAction(id: String, action: String) {
        require(id in setOf("weather","tailscale") && action in setOf("download","cancel","uninstall") && (action!="uninstall" || id=="weather"))
        execute("COMPONENT_ACTION",when(action){"download"->"准备电视组件下载";"uninstall"->"卸载天气资源";else->"取消电视组件下载"},write=true,summary=if(action=="uninstall")"卸载请求已受理  结果由电视读回" else "电视组件请求已确认  下载进度由电视读回，未启用功能",work={session,device,c ->
            val peer=componentPeer(session,device)
            if(action=="uninstall")require(session.componentCall(peer.packageName,device.user).getJSONObject("weather").optBoolean("uninstallSupported")) { "请先更新电视端 QuietTV，再卸载天气资源" }
            c("component:$id","当前电视与应用身份已核对",action)
            val reply=session.componentCall(peer.packageName,device.user,action,id);require(reply.getInt("uid")==peer.uid && reply.getLong("versionCode")==peer.versionCode)
            Pair(componentTarget(device),reply)
        },apply={result->mutable.update { it.copy(tvComponents=result.second.toString(),tvComponentsTarget=result.first) }})
    }
    fun setTvWeather(enabled: Boolean) = execute("SET_WEATHER_BACKGROUND","设置电视天气背景",write=true,summary="电视背景方式已读回确认",work={session,device,c ->
        val peer=componentPeer(session,device);c("wallpaper:weather","当前电视组件与应用已核对",if(enabled)"天气背景" else "固定背景")
        val reply=session.componentCall(peer.packageName,device.user,"wallpaper",if(enabled)"weather" else "fixed");require(reply.getInt("uid")==peer.uid && reply.getLong("versionCode")==peer.versionCode)
        require(reply.getString("wallMode")==if(enabled)"weather" else "fixed") { "电视背景方式尚未确认" };Pair(componentTarget(device),reply)
    },apply={result->mutable.update { it.copy(tvComponents=result.second.toString(),tvComponentsTarget=result.first) }})
    fun observeComponents(active: Boolean) {
        componentsMonitor?.cancel();componentsMonitor=null
        if(!active)return
        componentsMonitor=viewModelScope.launch { while(isActive) {
            delay(1500)
            val before=mutable.value;val device=before.device;val session=client;val peer=componentPeer
            if(uiActive && !before.busy && device!=null && session!=null && peer?.deviceKey==device.key && peer.androidUser==device.user) {
                runCatching { withContext(Dispatchers.IO){session.componentCall(peer.packageName,device.user)} }.onSuccess { reply ->
                    if(client===session && mutable.value.device?.key==device.key && reply.optInt("uid")==peer.uid && reply.optLong("versionCode")==peer.versionCode)
                        mutable.update { it.copy(tvComponents=reply.toString(),tvComponentsTarget=componentTarget(device)) }
                }
            }
        } }
    }
    private var childClient: ChildModeClient? = null
    fun connectTvBridge(silent: Boolean = false) = openTvBridge(silent)

    private fun openTvBridge(silent: Boolean, recovering: Boolean = false, writeUnconfirmed: Boolean = false) {
        val current = mutable.value
        val device = current.device ?: return
        val adb = client ?: return
        if (current.tvBridge.status == "CONNECTING") return
        fun currentTarget(): Boolean = client === adb &&
            mutable.value.device?.let { it.key == device.key && it.user == device.user } == true
        val interruptedWrite = "上次操作结果未确认，请核对电视状态后再试。"
        val opening = if (recovering) "正在重新连接电视设置…" else "正在通过 ADB 获取电视设置…"
        tvBridgeClient = null
        bridgeImageCache.evictAll()
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(status = "CONNECTING", session = null, frame = null,
            syncing = true, pendingAdjustments = emptyMap(), parentRecovery = null, message = opening)) }
        viewModelScope.launch {
            try {
                val (bridge, frame) = withContext(Dispatchers.IO) {
                    var pkgFound: String? = null
                    var reply: JSONObject? = null
                    for (pkg in listOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa")) {
                        val st = adb.packageState(pkg, device.user) ?: continue
                        if (!st.installed || st.enabled !in 0..1) continue
                        pkgFound = pkg
                        reply = runCatching { adb.componentCall(pkg, device.user, "phone-session") }.getOrNull()
                        if (reply != null && reply.optString("token").isNotBlank()) break
                    }
                    if (pkgFound == null) throw TaskPreconditionException("尚未安装 QuietTV，请先在电视页安装")
                    if (reply == null || reply.optString("token").isBlank()) {
                        throw TaskPreconditionException("当前电视 QuietTV 版本尚不支持 ADB 免扫码同步，请先更新电视端 QuietTV")
                    }
                    val session = TvBridgeSession.fromProviderReply(device.key, device.user, reply, device.endpoint.host, mutable.value.remoteConnected)
                    val bridgeClient = TvBridgeClient(session) { if (client === adb) adb else null }
                    val initial = bridgeClient.bootstrap()
                    bridgeClient to initial
                }
                if (!currentTarget()) return@launch
                tvBridgeClient = bridge
                val message = when {
                    writeUnconfirmed -> "电视设置已重新连接。$interruptedWrite"
                    recovering -> "电视设置已重新连接"
                    else -> "已通过 ADB 直连同步  无需扫码"
                }
                mutable.update { it.copy(
                    tvBridge = it.tvBridge.copy(status = "CONNECTED", session = bridge.session, frame = frame,
                        syncing = false, message = message),
                    error = if (writeUnconfirmed) message else it.error,
                ) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (!currentTarget()) return@launch
                val unsupported = e is TaskPreconditionException
                val reason = e.message?.takeIf(String::isNotBlank) ?: "读取电视设置未完成，请重试"
                val msg = if (writeUnconfirmed) "$reason。$interruptedWrite" else reason
                mutable.update { it.copy(
                    tvBridge = it.tvBridge.copy(status = if (unsupported) "UNSUPPORTED" else "ERROR", syncing = false, message = msg),
                    error = if (silent) it.error else msg,
                ) }
            }
        }
    }
    private fun recoverTvBridge(
        bridge: TvBridgeClient, failure: Exception, silent: Boolean = false, writeUnconfirmed: Boolean = false,
    ): Boolean {
        if (!failure.isTvBridgeSessionLost() || tvBridgeClient !== bridge) return false
        openTvBridge(silent, recovering = true, writeUnconfirmed = writeUnconfirmed)
        return true
    }

    @Volatile private var bridgePolling = false
    fun refreshTvBridge(full: Boolean = false, silent: Boolean = false) {
        val bridge = tvBridgeClient ?: run { if (!silent) connectTvBridge(); return }
        val device = mutable.value.device ?: return
        val currentFrame = mutable.value.tvBridge.frame
        if (mutable.value.tvBridge.syncing) return
        if (silent) {
            if (bridgePolling || currentFrame == null) return
            bridgePolling = true
            viewModelScope.launch {
                try {
                    val updated = withContext(Dispatchers.IO) {
                        val delta = bridge.poll(currentFrame)
                        if (delta != null && delta.domainRevision("catalog") != currentFrame.domainRevision("catalog")) {
                            bridge.bootstrap()
                        } else delta
                    }
                    if (updated != null && tvBridgeClient === bridge && mutable.value.device == device) {
                        mutable.update {
                            if (it.tvBridge.syncing || it.tvBridge.frame !== currentFrame) it
                            else it.copy(tvBridge = it.tvBridge.copy(status = "CONNECTED", frame = updated))
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (mutable.value.device == device && !mutable.value.tvBridge.syncing) {
                        recoverTvBridge(bridge, e, silent = true)
                    }
                } finally {
                    bridgePolling = false
                }
            }
            return
        }
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true)) }
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    if (full || currentFrame == null) bridge.bootstrap() else bridge.poll(currentFrame) ?: currentFrame
                }
                if (tvBridgeClient !== bridge || mutable.value.device?.key != device.key) return@launch
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(status = "CONNECTED", frame = updated, syncing = false, message = "已与电视同步")) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (tvBridgeClient !== bridge || mutable.value.device?.key != device.key) return@launch
                if (recoverTvBridge(bridge, e)) return@launch
                val friendly = bridgeErrorMessage(e, "刷新未完成")
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = friendly)) }
            }
        }
    }
    fun bridgeAdjust(domain: String, field: String, value: Int) {
        val bridge = tvBridgeClient ?: return
        val device = mutable.value.device ?: return
        val session = mutable.value.tvBridge.session ?: return
        fun current(state: AssistantState) =
            tvBridgeClient === bridge && state.device == device && state.tvBridge.session == session && state.tvBridge.connected
        if (!current(mutable.value)) return
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(pendingAdjustments = it.tvBridge.pendingAdjustments + ((domain to field) to value))) }
        if (bridgeAdjustmentJob?.isActive == true && bridgeAdjustmentSession == session) return
        bridgeAdjustmentSession = session
        bridgeAdjustmentJob?.cancel()
        bridgeAdjustmentJob = viewModelScope.launch {
            while (true) {
                val ready = mutable.first { !current(it) || (!it.tvBridge.syncing && !it.busy && !it.deviceListBusy) }
                if (!current(ready)) break
                val (key, target) = ready.tvBridge.pendingAdjustments.entries.firstOrNull() ?: break
                val (targetDomain, targetField) = key
                var saved = ready.tvBridge.frame?.value(targetDomain, targetField) == target
                if (!saved) {
                    bridgeApply(targetDomain, targetField, target) { saved = true }?.join()
                }
                if (!current(mutable.value)) break
                mutable.update { state ->
                    val pending = state.tvBridge.pendingAdjustments
                    val next = when {
                        !saved -> emptyMap()
                        pending[key] == target -> pending - key
                        else -> pending
                    }
                    state.copy(tvBridge = state.tvBridge.copy(pendingAdjustments = next))
                }
                if (!saved) break
                delay(150)
            }
            mutable.update { state ->
                if (state.tvBridge.session == session && !current(state)) {
                    state.copy(tvBridge = state.tvBridge.copy(pendingAdjustments = emptyMap()))
                } else state
            }
        }
    }

    fun bridgeApply(
        domain: String, field: String, value: Any, fullRefresh: Boolean = false,
        awaitTask: Boolean = false, onDone: ((JSONObject?) -> Unit)? = null,
    ): Job? {
        if (mutable.value.tvBridge.syncing) return null
        val bridge = tvBridgeClient ?: run { connectTvBridge(); return null }
        val frame = mutable.value.tvBridge.frame ?: run { refreshTvBridge(true); return null }
        val device = mutable.value.device ?: return null
        fun active(): Boolean = tvBridgeClient === bridge &&
            mutable.value.device?.let { it.key == device.key && it.user == device.user } == true
        fun requireActive() { if (!active()) throw CancellationException("目标电视已切换") }
        val copyingText = domain == "power" && field == "clipboard"
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true, message = "正在同步到电视…"),
            error = null, feedback = if (copyingText) null else it.feedback) }
        return viewModelScope.launch {
            try {
                val (receipt, refreshed) = withContext(Dispatchers.IO) {
                    var base = frame
                    val res = try {
                        bridge.apply(base, domain, field, value, check = ::requireActive)
                    } catch (conflict: TvBridgeHttpException) {
                        if (conflict.status != 409) throw conflict
                        base = bridge.bootstrap(::requireActive)
                        if (awaitTask || domain in setOf("power", "apps", "dock", "files", "backup", "memos", "icons",
                                "wallpaper", "movieWall", "inputs", "boot", "bootAds", "appFolders", "cache") ||
                            domain == "screensaver" && field in setOf("saverMedia", "builtinMediaVisible")) {
                            if (active()) mutable.update { it.copy(tvBridge = it.tvBridge.copy(frame = base)) }
                            throw conflict
                        }
                        bridge.apply(base, domain, field, value, check = ::requireActive)
                    }
                    val operation = res.optJSONObject("operation")
                    if (operation?.optBoolean("endsConnection") == true && domain == "backup" && field == "restore") {
                        return@withContext res to null
                    }
                    val taskId = operation?.optString("taskId").orEmpty()
                    if (awaitTask || domain == "icons" && field != "match") {
                        require(taskId.isNotBlank()) { "未收到操作凭据，请重新读取电视状态核对" }
                    }
                    if (taskId.isNotBlank() && (awaitTask || domain in setOf("icons", "wallpaper"))) {
                        val finished = withTimeoutOrNull(90_000) {
                            var task = bridge.task(taskId, ::requireActive)
                            while (task.optString("state") in setOf("queued", "running", "ready")) {
                                val stage = task.optString("message")
                                if (awaitTask && stage.isNotBlank() && active()) {
                                    mutable.update { it.copy(tvBridge = it.tvBridge.copy(message = stage)) }
                                }
                                delay(600)
                                task = bridge.task(taskId, ::requireActive)
                            }
                            task
                        } ?: throw IOException("暂未核对操作结果，请先刷新电视状态")
                        if (finished.optString("state") != "completed") {
                            throw IOException(finished.optString("message").ifBlank { "操作未完成，请刷新电视状态核对" })
                        }
                        operation?.put("message", finished.optString("message"))
                        finished.optJSONObject("result")?.let { operation?.put("result", it) }
                        if (domain == "wallpaper") bridgeImageCache.evictAll()
                    }
                    val needsMetadata = fullRefresh || domain in setOf("catalog", "icons", "wallpaper", "apps", "backup", "files", "appFolders") ||
                        (domain == "appearance" && field == "showWatchTv") ||
                        (domain == "screensaver" && field in setOf("saverContent", "saverMedia"))
                    val immediate = if (!needsMetadata && res.optJSONObject("operation") == null &&
                        domain in setOf("appearance", "audio", "buttons", "dock", "feedback", "greeting", "quick", "screensaver", "weather")) {
                        base.mergeCommit(domain, res)
                    } else null
                    val next = immediate ?: if (needsMetadata) bridge.bootstrap(::requireActive)
                        else bridge.poll(base, ::requireActive) ?: bridge.bootstrap(::requireActive)
                    if (domain == "cache") bridgeImageCache.evictAll()
                    res to next
                }
                if (!active()) return@launch
                if (refreshed == null) {
                    tvBridgeClient = null
                    bridgeImageCache.evictAll()
                    val pending = BackupRestoreRequest(value.toString(), frame.domain("backup").optJSONObject("lastRestore")?.toString().orEmpty())
                    mutable.update { it.copy(tvBridge = it.tvBridge.copy(status = "RESTORING", session = null, frame = null,
                        syncing = false, backupRestore = pending, message = "电视已受理恢复  恢复完成后请重新读取结果")) }
                    return@launch
                }
                val msg = receipt.optJSONObject("operation")?.optString("message").orEmpty().ifBlank { "已同步到电视" }
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(status = "CONNECTED", frame = refreshed, syncing = false, message = msg),
                    feedback = if (copyingText) "已写入电视剪贴板，请在电视输入框粘贴。" else msg) }
                onDone?.invoke(receipt)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (!active()) return@launch
                if (recoverTvBridge(bridge, e, writeUnconfirmed = true)) return@launch
                val friendly = bridgeErrorMessage(e, "设置同步失败")
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = friendly), error = friendly) }
            }
        }
    }
    private fun bridgeErrorMessage(e: Exception, fallback: String): String {
        val raw = e.message.orEmpty()
        return if (e is IOException && (raw.contains("Broken pipe", true) || raw.contains("reset", true) || raw.contains("closed", true) || raw.contains("EOF", true))) {
            "电视连接已中断，请重新连接后重试"
        } else raw.ifBlank { fallback }
    }
    fun bridgeParent(action: String, pin: String = "", newPin: String = "", onSuccess: () -> Unit = {}) {
        val bridge = tvBridgeClient ?: return
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true), error = null) }
        viewModelScope.launch {
            try {
                val (res, next) = withContext(Dispatchers.IO) {
                    val reply = bridge.parent(action, pin, newPin)
                    reply to bridge.bootstrap()
                }
                val recovery = res.optString("recovery").takeIf(String::isNotBlank)
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(frame = next, syncing = false, parentRecovery = recovery ?: it.tvBridge.parentRecovery, message = "家长验证已更新")) }
                onSuccess()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = e.message ?: "家长验证失败"), error = e.message) }
            }
        }
    }
    fun bridgeConnectMovieWall(provider: String, address: String, username: String, password: String, onDone: (Long) -> Unit) {
        val bridge = tvBridgeClient ?: return
        val current = mutable.value.tvBridge
        val frame = current.frame ?: return
        if (!current.connected || current.syncing || frame.domain("movieWall").optJSONObject("movieWall")?.optBoolean("busy") == true) return
        fun active() = tvBridgeClient === bridge && mutable.value.tvBridge.session == bridge.session
        fun requireActive() { if (!active()) throw CancellationException("目标电视已切换") }
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true, message = "正在连接海报来源…"), error = null) }
        viewModelScope.launch {
            try {
                val (operation, next) = withContext(Dispatchers.IO) {
                    val result = bridge.connectMovieWall(provider, address, username, password, frame.domainRevision("movieWall"), ::requireActive)
                    val operationId = result.optLong("operation")
                    require(operationId > 0L) { "电视未确认连接操作，请刷新查看状态" }
                    operationId to bridge.bootstrap(::requireActive)
                }
                if (!active()) return@launch
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(frame = next, syncing = false, message = "电视正在处理连接请求")) }
                onDone(operation)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (!active()) return@launch
                val message = bridgeErrorMessage(e, "海报来源连接失败")
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = message), error = message) }
            }
        }
    }
    fun bridgeSearchPlaces(query: String) {
        val bridge = tvBridgeClient ?: return
        if (query.isBlank()) return
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true), error = null) }
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { bridge.places(query) }
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, weatherPlaces = list, message = if (list.isEmpty()) "未找到匹配城市" else "找到 ${list.size} 个城市")) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = e.message ?: "城市查询失败"), error = e.message) }
            }
        }
    }
    fun bridgeLoadAbout(runtime: Boolean = false) {
        val bridge = tvBridgeClient ?: return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { bridge.about(runtime) } }.onSuccess { json ->
                mutable.update { it.copy(tvBridge = if (runtime) it.tvBridge.copy(aboutRuntime = json) else it.tvBridge.copy(aboutDevice = json)) }
            }
        }
    }
    fun bridgeUpload(uri: Uri, kind: String, displayName: String, target: String = "", apply: Boolean = true,
        onFinished: () -> Unit = {}, onDone: () -> Unit = {}) {
        val bridge = tvBridgeClient ?: return onFinished()
        val frame = mutable.value.tvBridge.frame ?: return onFinished()
        if (mutable.value.tvBridge.syncing) return onFinished()
        fun active() = tvBridgeClient === bridge && mutable.value.tvBridge.session == bridge.session
        fun requireActive() { if (!active()) throw CancellationException("目标电视已切换") }
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true, message = "正在准备上传 $displayName…"), error = null) }
        viewModelScope.launch {
            var temp: File? = null
            try {
                val (task, refreshed) = withContext(Dispatchers.IO) {
                    val mime = app.contentResolver.getType(uri) ?: java.net.URLConnection.guessContentTypeFromName(displayName) ?: "application/octet-stream"
                    val file = File(app.cacheDir, "bridge-up-${UUID.randomUUID()}.bin").also { temp = it }
                    (app.contentResolver.openInputStream(uri) ?: throw IOException("无法读取所选文件")).use { input ->
                        file.outputStream().use { out -> input.copyTo(out) }
                    }
                    var result = bridge.upload(frame, file, kind, displayName, mime, target, apply, { done, total ->
                        val pct = if (total > 0) ((done * 100) / total).toInt() else 0
                        if (active()) mutable.update { it.copy(tvBridge = it.tvBridge.copy(message = "正在上传 $displayName  $pct%")) }
                    }, ::requireActive)
                    if (kind == "backup" && result.optString("state") in setOf("receiving", "running")) {
                        val taskId = result.getString("taskId")
                        result = withTimeoutOrNull(90_000) {
                            var task = result
                            while (task.optString("state") in setOf("receiving", "running")) {
                                delay(600)
                                task = bridge.task(taskId, ::requireActive)
                            }
                            task
                        } ?: throw IOException("备份上传结果待核对，请重新读取电视备份")
                    }
                    if (kind == "backup" && result.optString("state") == "ready") {
                        throw IOException("电视未确认收到备份文件，请重新选择文件")
                    }
                    result to bridge.bootstrap(::requireActive)
                }
                if (!active() || mutable.value.device?.user != bridge.session.androidUser) return@launch
                if (kind in setOf("wallpaper", "icon", "backup") && task.optString("state") != "completed") {
                    throw IOException(task.optString("message").ifBlank { "上传结果待核对" })
                }
                val msg = task.optString("message").ifBlank { "上传已完成" }
                bridgeImageCache.evictAll()
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(frame = refreshed, syncing = false, message = msg), feedback = msg) }
                onDone()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (active() && !recoverTvBridge(bridge, e, writeUnconfirmed = true)) {
                    mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = e.message ?: "上传未完成"), error = e.message) }
                }
            } finally {
                temp?.delete()
                onFinished()
            }
        }
    }
    internal fun bridgeDownload(export: TvBridgeExport, destination: Uri, onDone: () -> Unit = {}) {
        val bridge = tvBridgeClient ?: return
        if (bridge.session != export.session || mutable.value.tvBridge.syncing) return
        fun active() = tvBridgeClient === bridge && mutable.value.tvBridge.session == export.session
        fun requireActive() { if (!active()) throw CancellationException("电视设置会话已变化") }
        mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = true, message = "正在从电视保存文件…"), error = null) }
        viewModelScope.launch {
            var temp: File? = null
            try {
                withContext(Dispatchers.IO) {
                    requireActive()
                    if (app.cacheDir.usableSpace < export.bytes) throw IOException("手机空间不足，无法保存这份导出文件")
                    val file = File.createTempFile("bridge-export-", ".bin", app.cacheDir).also { temp = it }
                    bridge.download(export, file, ::requireActive)
                    requireActive()
                    (app.contentResolver.openOutputStream(destination, "wt") ?: throw IOException("无法写入所选位置")).use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    }
                }
                if (!active()) return@launch
                mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = "文件已保存到手机")) }
                onDone()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (active()) {
                    val msg = e.message ?: "保存未完成"
                    mutable.update { it.copy(tvBridge = it.tvBridge.copy(syncing = false, message = msg), error = msg) }
                }
            } finally {
                temp?.delete()
            }
        }
    }
    suspend fun bridgeFetchImage(relativePath: String, revision: String = "", expected: TvBridgeSession? = null): ByteArray? {
        if (relativePath.isBlank()) return null
        val bridge = tvBridgeClient ?: return null
        if (expected != null && bridge.session != expected) return null
        val key = "${bridge.session.token}:$relativePath:$revision"
        bridgeImageCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val context = currentCoroutineContext()
            fun active() {
                context.ensureActive()
                if (tvBridgeClient !== bridge) throw CancellationException("目标电视已切换")
            }
            try {
                val bytes = if (expected == null) bridge.fetchBytes(relativePath, ::active)
                    else sceneImageRequests.withPermit {
                        bridgeImageCache.get(key) ?: bridge.fetchBytes(relativePath, ::active)
                    }
                active()
                bytes.also {
                    if (bytes.size in 1..4 * 1024 * 1024) bridgeImageCache.put(key, bytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
    private fun childKey(device: DeviceSnapshot) = "child-binding:${device.key}:${device.user}"
    private fun childPendingKey(device: DeviceSnapshot) = "child-pending:${device.key}:${device.user}"
    private fun currentChild(device: DeviceSnapshot): ChildModeClient {
        val remote = childClient ?: throw TaskPreconditionException("请先连接儿童模式服务")
        require(!mutable.value.remoteConnected && remote.binding.peer.deviceKey == device.key && remote.binding.peer.androidUser == device.user && remote.binding.peer.fingerprintHash == device.fingerprintHash) { "请在同一局域网重新连接目标电视" }
        return remote
    }
    fun bindChild(raw: String) {
        if(raw.toByteArray().size !in 1..8192) return
        execute("BIND_CHILD", "连接儿童模式", write = true, summary = "儿童模式已连接", work = { session, device, c ->
            require(!mutable.value.remoteConnected) { "请在同一局域网连接儿童模式" }
            val peer = verifiedSettingsPeer(session, device, JSONObject(raw).getString("packageName"))
            val binding = ServiceOffer.parse(raw, peer, audience = "child").use { offer ->
                c("child-binding:${peer.uid}", "请求儿童模式设置与立即答题", "由电视确认此手机")
                SettingsClient.bind(offer, ClientIdentity(), SecretStore(app), c::checkActive) { phase -> mutable.update { it.copy(phase = phase) } }
            }
            saveDocument(childKey(device), "CHILD_BINDING", binding.json())
            val remote = ChildModeClient(binding, SecretStore(app))
            try { remote.handshake(c::checkActive); remote to remote.read(c::checkActive) } catch(e:Exception) { remote.close();throw e }
        }, apply = { (remote, frame) -> childClient?.close();childClient=remote;mutable.update { it.copy(childLink=ChildLink(remote.binding,frame,"儿童模式已连接")) } })
    }
    fun connectChild() = execute("READ_CHILD", "读取儿童模式", summary = "儿童模式状态已读回", work = { session, device, c ->
        require(!mutable.value.remoteConnected) { "请在同一局域网连接儿童模式" }
        val binding = dao.item(childKey(device))?.json?.let(ServiceBinding::parse) ?: throw TaskPreconditionException("请扫描电视儿童模式中的手机助手连接码")
        require(verifiedSettingsPeer(session,device,binding.peer.packageName)==binding.peer) { "电视身份已变化，请重新扫码" }
        val remote=ChildModeClient(binding,SecretStore(app))
        try {
            remote.handshake(c::checkActive)
            val pending=dao.item(childPendingKey(device))?.json?.let { JSONObject(it).optString("requestId").takeIf(String::isNotBlank) }
            var unresolved=pending
            if(pending!=null) { try { if(remote.receipt(pending,c::checkActive)) unresolved=null } catch(e:SettingsRejected) { unresolved=null } }
            if(unresolved==null) saveDocument(childPendingKey(device),"CHILD_REQUEST","{}")
            Triple(remote,remote.read(c::checkActive),unresolved)
        } catch(e:Exception) {remote.close();throw e}
    }, apply = { (remote,frame,pending) -> childClient?.close();childClient=remote;mutable.update { it.copy(childLink=ChildLink(remote.binding,frame,if(pending==null)"儿童模式已连接" else "原请求结果未知，未重发",pending)) } })
    fun readChild() = execute("READ_CHILD", "更新儿童模式", summary="儿童模式状态已更新", work={ _,device,c ->
        val remote=currentChild(device);val link=mutable.value.childLink
        var pending=link.pending
        if(pending!=null) {try{if(remote.receipt(pending,c::checkActive))pending=null}catch(e:SettingsRejected){pending=null}}
        if(pending==null)saveDocument(childPendingKey(device),"CHILD_REQUEST","{}")
        remote.read(c::checkActive) to pending
    },apply={ (frame,pending) -> mutable.update {it.copy(childLink=it.childLink.copy(frame=frame,pending=pending,message=if(pending==null)"设置已读回" else "原请求结果未知，未重发"))} })
    fun childParent(action:String,pin:String,newPin:String="") = execute("CHILD_PARENT","家长验证",write=true,summary="家长验证已完成",work={_,device,c ->
        val remote=currentChild(device);c("child-parent:${remote.binding.bindingId}",action,"验证家长身份")
        val result=remote.parent(action,pin,newPin,c::checkActive)
        remote.read(c::checkActive) to result.optString("recovery").takeIf(String::isNotBlank)
    },apply={ (frame,recovery)->mutable.update {it.copy(childLink=it.childLink.copy(frame=frame,recovery=recovery,message="家长验证已完成"))} })
    fun writeChild(domain:String,field:String,value:Any,baseFrame:String) {
        if(mutable.value.childLink.pending!=null)return
        execute("WRITE_CHILD","保存儿童模式",write=true,summary="儿童模式设置已保存并读回",work={session,device,c ->
            val remote=currentChild(device)
            require(session.packageState(remote.binding.peer.packageName,device.user)?.versionCode==remote.binding.peer.versionCode && session.packageUid(remote.binding.peer.packageName,device.user)==remote.binding.peer.uid) {"电视应用已变化，请重新连接"}
            val body=ChildModeClient.request(baseFrame,domain,field,value);val id=body.getString("requestId")
            saveDocument(childPendingKey(device),"CHILD_REQUEST",body.toString())
            mutable.update {it.copy(childLink=it.childLink.copy(pending=id))}
            c("child-request:$id",body.getString("revision"),"$domain/$field")
            try { remote.apply(body,c::checkActive) } catch(e:SettingsRejected) {
                saveDocument(childPendingKey(device),"CHILD_REQUEST","{}")
                mutable.update {it.copy(childLink=it.childLink.copy(pending=null,message=e.message ?: "本次未保存"))};throw e
            }
            saveDocument(childPendingKey(device),"CHILD_REQUEST","{}")
            remote.read(c::checkActive)
        },apply={frame->mutable.update{it.copy(childLink=it.childLink.copy(frame=frame,pending=null,message="设置已保存并读回"))}})
    }
    fun endChildCheck() = execute("READ_CHILD","结束原请求核对",summary="保留原请求记录，未重发",work={_,device,c ->
        val frame=currentChild(device).read(c::checkActive)
        saveDocument(childPendingKey(device),"CHILD_REQUEST","{}");frame
    },apply={frame->mutable.update{it.copy(childLink=it.childLink.copy(frame=frame,pending=null,message="已读取当前状态，原请求未重发"))}})
    fun loadChildThumbnails() = execute("READ_CHILD","读取屏保预览",summary="屏保预览已读取",work={_,device,c ->
        val remote=currentChild(device);listOf("cloud","forest","space").associateWith{remote.thumbnail(it,c::checkActive)}
    },apply={images->mutable.update{it.copy(childLink=it.childLink.copy(thumbnails=images))}})
    fun bindPersonal(raw: String, desktopRead: Boolean = false) {
        if (raw.toByteArray().size !in 1..8192) { mutable.update { it.copy(error = "连接二维码大小无效") }; return }
        execute("BIND_SETTINGS", "授权电视设置访问", write = true, summary = "电视已批准此手机的设置访问  能力与配置已读取  尚未应用手机预览",
            work = { session, device, c ->
                val pkg = JSONObject(raw).getString("packageName")
                val peer = verifiedSettingsPeer(session, device, pkg)
                val binding = ServiceOffer.parse(raw, peer).use { offer ->
                    c("settings:${peer.uid}", if(desktopRead)"请求设置、素材与桌面维护只读访问" else "仅请求设置与素材访问", "电视明确确认  独立凭据保存  不授予 ADB 权限")
                    SettingsClient.bindWithDesktopRead(offer, ClientIdentity(), SecretStore(app), desktopRead, c::checkActive) { phase -> mutable.update { it.copy(phase = phase) } }
                }
                saveDocument("settings-binding:${device.key}", "SETTINGS_BINDING", binding.json())
                val remote = SettingsClient(binding, SecretStore(app))
                try { val caps = remote.handshake(c::checkActive); val snapshot = remote.read(c::checkActive); Triple(remote, caps, snapshot) }
                catch (e: Exception) { remote.close(); throw e }
            }, apply = { (remote, caps, snapshot) ->
                settingsClient?.close(); settingsClient = remote; personalFields.clear(); personalBaseline = null
                mutable.update { it.copy(personalLink = PersonalLink("READY_TO_LOAD", remote.binding, caps, snapshot, false, "设置访问已授权，请读取电视配置后开始调整")) }
            })
    }
    fun connectPersonal() = execute("READ_SETTINGS_SERVICE", "核对电视设置服务", summary = "设置服务身份、授权与当前修订已读回  未应用手机草稿",
        work = { session, device, c ->
            val binding = dao.item("settings-binding:${device.key}")?.json?.let(ServiceBinding::parse) ?: throw TaskPreconditionException("此电视尚无手机设置授权，请扫描电视的连接二维码")
            val route = mutable.value.remoteBinding?.takeIf { mutable.value.remoteConnected }
            val actualPeer = verifiedSettingsPeer(session, device, binding.peer.packageName)
            require((if(route!=null) actualPeer.copy(host=binding.peer.host) else actualPeer) == binding.peer) { "电视应用、用户、固件或连接地址已变化，请重新扫描连接二维码" }
            if(route!=null) require(route.service.peer == binding.peer && route.service.tvId == binding.tvId && route.service.certificatePin == binding.certificatePin) { "设置授权与远程绑定不是同一电视服务，请在电视旁重新核对" }
            val remote = if(route==null) SettingsClient(binding, SecretStore(app)) else SettingsClient(binding,SecretStore(app),route.origin) { host,port ->
                require(host.removeSurrounding("[","]") == route.ip && port == route.port)
                RemoteNodeService.core(app).dial(BoundRemoteEndpoint(route.nodeId,route.ip,route.port))
            }
            try { val caps = remote.handshake(c::checkActive); val snapshot = remote.read(c::checkActive); Triple(remote, caps, snapshot) }
            catch (e: Exception) { remote.close(); throw e }
        }, apply = { (remote, caps, snapshot) ->
            settingsClient?.close(); settingsClient = remote; personalFields.clear(); personalBaseline = null
            mutable.update { it.copy(personalLink = PersonalLink("READY_TO_LOAD", remote.binding, caps, snapshot, false, "已读取电视当前修订，手机原预览尚未发送")) }
        })
    private fun mediaMap(device: String): MutableMap<String, String> {
        val raw = dao.item("settings-media:$device")?.json ?: "{}"
        val json = JSONObject(raw); return json.keys().asSequence().associateWith { json.getString(it) }.toMutableMap()
    }
    private fun saveMediaMap(device: String, values: Map<String, String>) = saveDocument("settings-media:$device", "SETTINGS_MEDIA", JSONObject(values).toString())
    private fun phoneSettings(snapshot: SettingsSnapshot, mappings: Map<String, String>, media: List<PersonalMedia>, previous: PersonalSettings): PersonalSettings {
        val values = JSONObject(previous.json())
        snapshot.values.keys().forEach { key ->
            val value = snapshot.values.get(key)
            val display = if (key in setOf("wallpaper", "staticWallpaper", "saverMedia") && value is String && (value.startsWith("asset:") || value == "daily"))
                media.firstOrNull { mappings[it.id] == value }?.id ?: value
                else if (key == "avatarImage" && value is String && value.startsWith("asset:")) mappings.entries.firstOrNull { it.value == value && it.key.startsWith("content://${app.packageName}.personalmedia/") }?.key ?: ""
                else value
            values.put(key, display)
        }
        return PersonalSettings.parse(values.toString())
    }
    fun loadPersonalFromTv() {
        val remote = settingsClient ?: return
        val previewEpoch = personalPreviewEpoch
        execute("LOAD_PERSONAL_PREVIEW", "载入电视配置", summary = "电视配置与可读素材缩略图已载入手机  原手机预览另存  未修改电视",
            work = { session, device, c ->
                assertSettingsSession(session, device, remote)
                val caps = remote.handshake(c::checkActive); val snapshot = remote.read(c::checkActive)
                val mappings = mediaMap(remote.binding.storageScope); val library = mutable.value.preferences.media.toMutableList()
                val ids = listOf("wallpaper", "staticWallpaper", "saverMedia", "avatarImage").mapNotNull { snapshot.values.opt(it) as? String }.filter { it.startsWith("asset:") || it == "daily" }.distinct()
                for (id in ids) {
                    val entry = remote.thumbnail(app, id, c::checkActive).copy(id = "tv:${device.key.take(16)}:$id")
                    library.removeAll { it.id == entry.id }; library.add(entry); mappings[entry.id] = id; mappings[entry.uri] = id
                }
                saveMediaMap(remote.binding.storageScope, mappings)
                val previous = mutable.value.preferences.personal
                SecretStore(app).put("personal-preview-before:${device.key}", previous.json().toByteArray())
                val phone = phoneSettings(snapshot, mappings, library, previous)
                Triple(phone, library.take(100), snapshot) to caps
            }, apply = { (values, caps) ->
                val (phone, media, snapshot) = values
                if (previewEpoch != personalPreviewEpoch) {
                    mutable.update { it.copy(personalLink = it.personalLink.copy(status = "READY_TO_LOAD", loaded = false, snapshot = snapshot, capabilities = caps, message = "读取期间手机预览有新调整，保留预览，请再次确认载入")) }
                    return@execute
                }
                personalFields.clear(); personalBaseline = phone; pendingPersonal = phone
                val merged = (media + mutable.value.preferences.media).distinctBy { it.id }.take(100)
                val readAt = System.currentTimeMillis()
                val source = mutable.value.device?.let { "${it.model}  用户 ${it.user}" }.orEmpty()
                mutable.update { it.copy(preferences = it.preferences.copy(personal = phone, media = merged, personalDirty = false, personalPreviewAvailable = true, personalReadAt = readAt, personalSource = source), personalLink = it.personalLink.copy(status = "READY", loaded = true, snapshot = snapshot, capabilities = caps, message = "已载入电视配置  后续调整按当前修订提交")) }
                viewModelScope.launch { app.preferences.setMedia(merged); app.preferences.acknowledgePersonal(phone, source = source, readAt = readAt) }
            })
    }
    fun restorePersonalPhoneDraft() {
        val key = mutable.value.device?.key ?: return
        if (mutable.value.busy) return
        viewModelScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { SecretStore(app).read("personal-draft:$key") } ?: error("此电视尚无已保存的手机草稿")
                try {
                if (mutable.value.device?.key != key || mutable.value.busy) return@launch
                val draft = PersonalSettings.parse(raw.toString(Charsets.UTF_8)); personalFields.clear(); personalBaseline = null; personalLiveJob?.cancel(); pendingPersonal = draft
                mutable.update { it.copy(preferences = it.preferences.copy(personal = draft, personalPreviewAvailable = true, personalReadAt = 0, personalSource = ""), personalLink = it.personalLink.copy(status = "PREVIEW", loaded = false, message = "已载入此电视的手机草稿，尚未发送；读取电视配置后再调整")) }
                app.preferences.setPersonal(draft, fromPhoneDraft = true)
                } finally { raw.fill(0) }
            } catch (e: Exception) { if (e is CancellationException) throw e; if (mutable.value.device?.key == key) mutable.update { it.copy(error = "手机草稿未能读取，当前预览保留") } }
        }
    }
    fun applyPersonal() {
        val remote = settingsClient ?: return
        val link = mutable.value.personalLink
        val baseline = personalBaseline ?: return
        if (!mutable.value.personalSettingsReady || personalFields.isEmpty() || mutable.value.busy) return
        val snapshot = link.snapshot ?: return
        val fields = personalFields.toMap(); val phone = mutable.value.preferences.personal
        execute("APPLY_PERSONAL", "应用个性化调整", write = true, summary = "本次设置已保存并读回  素材只在完整校验后引用",
            work = { session, device, c ->
                assertSettingsSession(session, device, remote)
                val caps = remote.capabilities ?: error("设置能力尚未核对")
                val patch = JSONObject(); val values = JSONObject(phone.json()); val mappings = mediaMap(remote.binding.storageScope)
                val library = mutable.value.preferences.media.toMutableList(); var marked = false; var mediaCommitted = 0
                val request = UUID.randomUUID().toString()
                fun mark() { if (!marked) {
                    saveDocument("settings-request:$request", "SETTINGS_REQUEST", JSONObject().put("deviceKey", device.key).put("user", device.user).put("bindingId", remote.binding.bindingId).put("requestId", request).put("baseRevision", snapshot.revision).put("taskId", c.taskId).put("mediaCommitted", 0).toString())
                    SecretStore(app).put("settings-request:$request", JSONObject().put("phone", phone.json()).put("baseline", baseline.json()).toString().toByteArray())
                    c("settings-request:$request", "revision=${snapshot.revision} fields=" + fields.keys.sorted().joinToString(","), "保存并读回新修订  不记录问候语或素材内容"); marked = true
                } }
                for (field in fields.keys) {
                    var value: Any = values.get(field)
                    if (field in setOf("wallpaper", "staticWallpaper", "saverMedia", "avatarImage") && value is String && value.isNotEmpty() && value !in caps.mediaIds) {
                        val ref = value
                        val known = mappings[ref]?.takeIf { it in remote.capabilities?.mediaIds.orEmpty() }
                        value = known ?: run {
                            val local = if (field == "avatarImage") PersonalMedia(ref, "头像", "image", ref) else library.firstOrNull { it.id == ref } ?: error("所选手机素材无法读取")
                            require(local.previewKind == "full") { "此项仅为电视素材缩略图，请选择原始素材" }
                            val kind = if (field == "avatarImage") "avatar" else local.kind
                            require(kind in caps.mediaKinds) { "电视尚不支持所选素材类型，保留手机预览" }
                            val material = PersonalAssets.prepare(app, Uri.parse(local.uri), kind, caps.maximumMediaBytes, c::checkActive)
                            val hash = ApkInspector.sha256(material.file)
                            val pending = dao.items("SETTINGS_UPLOAD").map { it to JSONObject(it.json) }.firstOrNull { (_, json) -> json.optString("deviceKey") == device.key && json.optString("bindingId") == remote.binding.bindingId && json.optString("sha256") == hash && json.optString("state") != "COMMITTED" }
                            val recovered = pending?.let { (record, json) ->
                                val (state, asset) = remote.uploadResult(json.getString("uploadId"), material.file.length(), hash, c::checkActive)
                                require(state != "UNKNOWN") { "上次素材传输结果未知，停止新传输，请先核对电视资料库" }
                                saveDocument(record.key, "SETTINGS_UPLOAD", json.put("state", state).apply { if (asset != null) put("assetId", asset) }.toString()); asset
                            }
                            mark()
                            val asset = recovered ?: remote.upload(material.file, kind, material.mime, c::checkActive, { n -> mutable.update { it.copy(phase = "正在传输素材  $n / ${material.file.length()} 字节") } }) { upload ->
                                saveDocument("settings-upload:${c.taskId}", "SETTINGS_UPLOAD", JSONObject().put("deviceKey", device.key).put("bindingId", remote.binding.bindingId).put("uploadId", upload).put("sha256", hash).put("bytes", material.file.length()).put("state", "ALLOCATED").toString())
                            }
                            if (recovered == null) {
                                mediaCommitted++
                                dao.item("settings-upload:${c.taskId}")?.let { record -> saveDocument(record.key, "SETTINGS_UPLOAD", JSONObject(record.json).put("state", "COMMITTED").put("assetId", asset).toString()) }
                                dao.item("settings-request:$request")?.let { record -> saveDocument(record.key, "SETTINGS_REQUEST", JSONObject(record.json).put("mediaCommitted", mediaCommitted).toString()) }
                            }
                            mappings[ref] = asset; mappings[material.uri] = asset; saveMediaMap(remote.binding.storageScope, mappings)
                            if (field != "avatarImage") { library.removeAll { it.id == local.id }; library.add(local.copy(uri = material.uri, bytes = material.file.length())) }
                            asset
                        }
                    }
                    patch.put(field, value)
                }
                mark(); c.checkActive()
                SecretStore(app).put("settings-request:$request", JSONObject().put("phone", phone.json()).put("baseline", baseline.json()).put("wirePatch", patch).toString().toByteArray())
                mutable.update { it.copy(phase = "正在提交并核对设置  修订 ${snapshot.revision}") }
                val actual = remote.apply(request, snapshot.revision, patch, c::checkActive)
                if (actual.values.optString("wallpaper") == "daily" && patch.optString("wallpaper") == "daily") {
                    val entry = remote.thumbnail(app, "daily", c::checkActive).copy(id = "tv:${device.key.take(16)}:daily")
                    library.removeAll { it.id == entry.id }; library.add(entry); mappings[entry.id] = "daily"; mappings[entry.uri] = "daily"; saveMediaMap(remote.binding.storageScope, mappings)
                }
                val newBaseline = phoneSettings(actual, mappings, library, baseline)
                Triple(actual, newBaseline, library.take(100))
            }, apply = { (actual, newBaseline, media) ->
                val current = JSONObject(mutable.value.preferences.personal.json()); val accepted = JSONObject(newBaseline.json())
                fields.forEach { (key, sequence) -> if (personalFields[key] == sequence) { personalFields.remove(key); current.put(key, accepted.get(key)) } }
                val draft = PersonalSettings.parse(current.toString()); personalBaseline = newBaseline; pendingPersonal = draft
                val merged = (media + mutable.value.preferences.media).distinctBy { it.id }.take(100)
                val readAt = System.currentTimeMillis()
                val source = mutable.value.device?.let { "${it.model}  用户 ${it.user}" }.orEmpty()
                mutable.update { it.copy(preferences = it.preferences.copy(personal = draft, media = merged, personalReadAt = readAt, personalSource = source), personalLink = it.personalLink.copy(status = "SYNCED", snapshot = actual, capabilities = remote.capabilities, message = "本次调整已保存并读回", appliedAt = readAt)) }
                viewModelScope.launch { app.preferences.setMedia(merged); app.preferences.acknowledgePersonal(newBaseline, draft, source, readAt) }
                schedulePersonal()
            })
    }
    fun reconcilePersonal(taskId: Long) {
        val remote = settingsClient ?: return
        execute("CHECK_PERSONAL_RESULT", "核对上次设置结果", summary = "原设置请求的保存回执已核对  未重发旧调整  当前配置需另行读取",
            work = { session, device, c ->
                assertSettingsSession(session, device, remote)
                val task = dao.task(taskId) ?: error("原任务记录不存在")
                require(task.kind == "APPLY_PERSONAL" && task.sent && task.deviceKey == device.key && task.androidUser == device.user && task.target.startsWith("settings-request:")) { "原设置任务与当前设备或用户不同" }
                val request = task.target.removePrefix("settings-request:")
                val meta = dao.item("settings-request:$request")?.json?.let(::JSONObject) ?: error("原请求信息不足")
                require(meta.getLong("taskId") == taskId && meta.getString("bindingId") == remote.binding.bindingId) { "原请求不属于此设置绑定" }
                val actual = remote.requestResult(request, c::checkActive) ?: error("电视未保留此请求的确定结果，不自动重发")
                val secret = SecretStore(app).read("settings-request:$request") ?: error("原设置计划不足，保留待核对")
                try {
                    val patch = JSONObject(secret.toString(Charsets.UTF_8)).getJSONObject("wirePatch")
                    require(actual.saved && patch.keys().asSequence().all { patch.get(it) == actual.values.get(it) }) { "原请求回执与保存计划不匹配，保留待核对" }
                } finally { secret.fill(0) }
                dao.updateTask(task.id, "COMPLETED", "原设置请求的确定保存回执已查询  未重发  不代表当前配置未再改变", true, device.key, System.currentTimeMillis()); actual
            }, apply = { actual -> personalFields.clear(); personalBaseline = null; mutable.update { it.copy(personalLink = it.personalLink.copy(status = "READY_TO_LOAD", loaded = false, snapshot = actual, message = "原请求结果已核对，请重新载入电视当前配置")) } })
    }
    fun revokePersonal() {
        val remote = settingsClient ?: return
        execute("REVOKE_SETTINGS", "解除此手机的设置授权", write = true, summary = "电视已确认撤销本设置绑定  本机对应凭据已失效",
            work = { session, device, c -> assertSettingsSession(session, device, remote); c("settings-binding:${remote.binding.bindingId}", "已认证的设置绑定", "此绑定已撤销"); remote.revoke(c::checkActive) },
            apply = { remote.close(); settingsClient = null; personalFields.clear(); personalBaseline = null; personalLiveJob?.cancel(); mutable.update { it.copy(personalLink = PersonalLink(message = "此手机的设置授权已解除")) } })
    }
    fun setAutoUpdate(value: Boolean) { viewModelScope.launch { app.preferences.setAutoUpdate(value) } }
    fun setPreview(value: Preferences) {
        mutable.update { it.copy(preferences = value) }
        previewJob?.cancel()
        previewJob = viewModelScope.launch { delay(200); app.preferences.setPreview(value) }
    }
    fun search() {
        if (mutable.value.busy) return
        searchJob?.cancel()
        mutable.update { it.copy(searching = true, discoveries = emptyList(), searchMessage = "正在搜索局域网 ADB 服务",
            connectionStatus = if (it.device == null) ConnectionStatus.Searching else it.connectionStatus,
            connectionMethod = if (it.device == null) ConnectionMethod.Lan else it.connectionMethod) }
        discovery.start(found = { device -> mutable.update { old ->
            old.copy(discoveries = (old.discoveries.filterNot { it.host == device.host && it.port == device.port && it.kind == device.kind } + device).take(30))
        } }, failed = { mutable.update { it.copy(searching = false, searchMessage = "搜索不可用，请检查局域网权限或使用 IP 连接",
            connectionStatus = if (it.device == null && it.connectionStatus == ConnectionStatus.Searching) ConnectionStatus.Failed else it.connectionStatus) } })
        searchJob = viewModelScope.launch {
            delay(8000); discovery.close()
            mutable.update { it.copy(searching = false, searchMessage = if (it.discoveries.isEmpty()) "没有发现广播服务，可使用 IP 连接" else "选择设备后仍需授权并核对身份",
                connectionStatus = if (it.device == null && it.connectionStatus == ConnectionStatus.Searching) {
                    if (it.discoveries.isEmpty()) ConnectionStatus.Disconnected else ConnectionStatus.Discovered
                } else it.connectionStatus) }
        }
    }
    fun stopSearch() { searchJob?.cancel(); discovery.close(); mutable.update { it.copy(searching = false,
        connectionStatus = if (it.connectionStatus == ConnectionStatus.Searching) {
            if (it.discoveries.isEmpty()) ConnectionStatus.Disconnected else ConnectionStatus.Discovered
        } else it.connectionStatus) } }
    fun connectionRejected(message: String, method: ConnectionMethod = ConnectionMethod.Lan) {
        mutable.update { it.copy(error = message, connectionStatus = if (it.device == null) ConnectionStatus.Failed else it.connectionStatus,
            connectionMethod = if (it.device == null) method else it.connectionMethod) }
    }

    fun saveAi(endpoint:String,model:String,key:String,onSaved:()->Unit = {}) {
        if(mutable.value.ai.busy || mutable.value.ai.saving) return
        mutable.update { it.copy(ai=it.ai.copy(saving=true)) }
        viewModelScope.launch {
            try {
                val config=AiConfig(endpoint.trim(),model.trim())
                withContext(Dispatchers.IO) {
                    if(key.isNotEmpty()) { require(key.length in 8..4096 && key.all {it.code in 33..126}) { "请填写有效 API Key" }; val bytes=key.toByteArray();try{SecretStore(app).put(config.credentialName,bytes)}finally{bytes.fill(0)} }
                    else { require(config.endpoint==mutable.value.ai.config?.endpoint && mutable.value.ai.hasKey) { "请为此服务地址填写 API Key" } }
                    saveDocument("ai-config","AI_CONFIG",config.json())
                }
                mutable.update { it.copy(ai=it.ai.copy(config=config,hasKey=true,saved=true,saving=false,message="模型配置已在本机保存  尚未发起模型请求")) }; onSaved()
            } catch(e:Exception) { if(e is CancellationException)throw e;mutable.update { it.copy(ai=it.ai.copy(saved=false,saving=false,message="配置未能保存，请核对 HTTPS 地址、模型名称与访问凭据")) } }
        }
    }
    fun clearAiKey() {
        val config=mutable.value.ai.config ?: return
        if(mutable.value.ai.saving) return
        stopAi()
        mutable.update { it.copy(ai=it.ai.copy(hasKey=false,message="正在移除此手机的模型凭据")) }
        viewModelScope.launch { try { withContext(Dispatchers.IO){SecretStore(app).revoke(config.credentialName)};mutable.update{it.copy(ai=it.ai.copy(hasKey=false,saved=false,message="此手机的模型凭据已移除"))} }catch(e:Exception){if(e is CancellationException)throw e;mutable.update{it.copy(ai=it.ai.copy(message="凭据移除未完成，请重试"))}} }
    }
    fun aiContext(includeApp:Boolean):String {
        val s=mutable.value
        return buildString {
            s.device?.let { appendLine("设备：${it.manufacturer.take(80)} ${it.model.take(80)}  Android ${it.release.take(40)}  API ${it.api}  当前用户 ${it.user}") } ?: appendLine("当前未连接电视，没有现场设备读取结果。")
            appendLine("安装状态：${if(!s.installRead) "未读取" else s.setup?.let { "QuietTV ${it.versionCode}  已读取，配置${if(it.configured) "已保存" else "尚未完成"}  使用观察${it.passedChecks}/4" } ?: "当前用户未安装"}")
            appendLine("默认桌面配置资格：${if(s.homeSupported) "现场接口已核对，实际使用需另验" else "尚未核对或不支持"}")
            if(includeApp) s.appDetails?.let { appendLine("用户选择的应用：${it.state.packageName}  版本 ${it.state.versionCode}  当前用户已安装 ${it.state.installed}  启用状态 ${it.state.enabled}") }
            appendLine("没有机型规则时可以调查并提出候选方案，系统组件执行资格由本机校验。没有截图、IP、设备序列号、密钥、完整应用列表或文件内容。")
        }.take(8000)
    }
    fun askAi(question:String,context:String,expectedKey:String?,allowTools:Boolean=false,expectedRevision:Long=mutable.value.operationRevision) {
        if(allowTools) { startAgent(BuiltInSkill.Installation,question,context,expectedKey,expectedRevision);return }
        val start=mutable.value;val config=start.ai.config ?: return
        if(start.ai.busy || start.ai.saving || !start.ai.hasKey || start.device?.key!=expectedKey)return
        val modelClient=createAiClient(config,SecretStore(app));aiClient=modelClient
        mutable.update{it.copy(ai=it.ai.copy(busy=true,question=question,answer="",message="正在请求 ${config.destination}",targetKey=expectedKey,handoff=null))}
        aiJob=viewModelScope.launch {
            try {
                val result=withContext(Dispatchers.IO){modelClient.ask(question,context,{ensureActive();check(aiClient===modelClient && mutable.value.device===start.device)}) { text->mutable.update{it.copy(ai=it.ai.copy(answer=text))} }}
                mutable.update{it.copy(ai=it.ai.copy(answer=result.text,message=result.outcome,usage=result.usage))}
            } catch(e:Exception) { if(e is CancellationException)throw e;mutable.update{it.copy(ai=it.ai.copy(message="模型请求未完成，现场与进度保留"))} }
            finally {modelClient.close();if(aiClient===modelClient){aiClient=null;mutable.update{it.copy(ai=it.ai.copy(busy=false))}}}
        }
    }
    fun startSkill(skill:BuiltInSkill,expected:AssistantState) {
        if(!mutable.value.matchesAgentPreview(expected,skill))return
        startAgent(skill,skill.goal,aiContext(skill==BuiltInSkill.Application),expected.device?.key,expected.operationRevision)
    }
    private fun startAgent(skill:BuiltInSkill,question:String,context:String,key:String?,revision:Long) {
        val s=mutable.value;val d=s.device;val config=s.ai.config
        if(d==null || config==null || !s.ai.hasKey || s.ai.busy || s.ai.saving || s.busy || d.key!=key || s.operationRevision!=revision) {
            mutable.update{it.copy(ai=it.ai.copy(message="请先连接并核对同一电视，配置可选模型后再开始"))};return
        }
        if(skill==BuiltInSkill.Application && s.appDetails==null)return
        val history=AiClient.messages(question,context,true)
        history.getJSONObject(0).put("content",history.getJSONObject(0).getString("content")+"\n内置 skill：${skill.title}\n${skill.instructions}")
        val session=AgentSession(deviceKey=d.key,user=d.user,config=config.json(),skill=skill,question=question,context=context,
            history=history.toString(),appPackage=if(skill==BuiltInSkill.Application)s.appDetails?.state?.packageName else null,
            appVersion=if(skill==BuiltInSkill.Application)s.appDetails?.state?.versionCode else null)
        mutable.update{it.copy(ai=it.ai.copy(session=session,proposal=null,handoff=null,answer="",targetKey=d.key))}
        runAgent(session)
    }
    private fun loadAgent(key:String):AgentSession?=dao.item("agent-session:$key")?.json?.let{raw->runCatching{AgentSession.parse(raw).let{if(it.stage in setOf(AgentPhase.FINISHED,AgentPhase.UNKNOWN))it else it.transition(AgentPhase.PAUSED,"上次研究已暂停，连接并核对后继续")}}.getOrNull()}
    private fun persistAgent(session:AgentSession) {
        val raw=session.json();val now=System.currentTimeMillis()
        dao.saveAgentCheckpoint(SavedItem().apply{key="agent-session:${session.deviceKey}";kind="AGENT_SESSION";json=raw;updatedAt=now},
            SavedItem().apply{key="agent-history:${session.id}";kind="AGENT_HISTORY";json=raw;updatedAt=now})
    }
    private suspend fun checkpoint(session:AgentSession) {
        val updated=session.copy(updatedAt=System.currentTimeMillis())
        require(updated.json().length<=200000)
        agentStoreLock.withLock {
            val current=mutable.value.ai.session
            if(current?.id!=updated.id || current.deviceKey!=updated.deviceKey)return@withLock
            withContext(Dispatchers.IO){persistAgent(updated)}
            mutable.update { if(it.ai.session?.id==updated.id)it.copy(ai=it.ai.copy(session=updated,message=updated.message)) else it }
        }
    }
    fun resumeAgent() {
        val s=mutable.value;val session=s.ai.session ?: return
        if(!session.canResume(s.device?.key,s.device?.user,s.ai.config?.json(),s.appDetails?.state?.packageName,s.appDetails?.state?.versionCode) || s.busy || s.ai.busy || s.ai.saving || !s.ai.hasKey)return
        runAgent(session)
    }
    private fun runAgent(initial:AgentSession) {
        val config=mutable.value.ai.config ?: return
        val modelClient=createAiClient(config,SecretStore(app));val research=WebResearch(SecretStore(app));aiClient=modelClient;webResearch=research
        mutable.update{it.copy(ai=it.ai.copy(busy=true,handoff=null,proposal=null,message="正在继续${initial.skill.title}"))}
        aiJob=viewModelScope.launch {
            var session=initial;var revision=mutable.value.operationRevision
            fun active(){ensureActive();val s=mutable.value;check(aiClient===modelClient && s.ai.session?.id==session.id && s.device?.key==session.deviceKey && s.device?.user==session.user && s.operationRevision==revision && s.ai.config==config){"任务现场已变化"}}
            fun facts():JSONObject {
                val s=mutable.value;val record=s.records.firstOrNull{it.deviceKey==session.deviceKey && it.androidUser==session.user && it.kind in setOf("READ_SETUP","CONFIGURE_HOME","RESTORE_HOME","INSTALL_APK","PREPARE_INSTALL","INSPECT_HOME_ROUTES","OPEN_HOME_SETTINGS","READ_APP")}
                return JSONObject().put("installed",s.installRead && s.setup!=null).put("installationRead",s.installRead).put("planReady",s.installPlan!=null)
                    .put("agentPhase",session.stage.name).put("agentNextAction",session.nextAction).put("nextStep",s.homeStep().name).put("pendingWrite",s.hasPendingDesktopWrite()).put("actualHome",s.setup?.observedHome)
                    .put("desiredHome",s.setup?.desiredHome).put("physicalChecks",JSONArray(s.setup?.checks?.map{it.value}.orEmpty()))
                    .put("error",s.error?.take(1000)).put("lastTask",record?.let{JSONObject().put("kind",it.kind).put("state",it.state).put("sent",it.sent).put("nextAction",it.executionSnapshot().nextAction).put("detail",it.detail.take(1000))})
                    .put("application",s.appDetails?.takeIf{it.state.packageName==session.appPackage}?.let { JSONObject().put("package",it.state.packageName)
                        .put("version",it.state.versionCode).put("enabled",it.state.enabled).put("allowed",JSONArray(it.eligibility.allowed.map{a->a.name})).put("protection",JSONArray(it.eligibility.reasons)) })
            }
            try {
                active()
                if(session.pending!=null) {
                    val previous=session.pending!!
                    val task=withContext(Dispatchers.IO){if(session.nativeTaskId>=0)dao.task(session.nativeTaskId)?.takeIf{it.deviceKey==session.deviceKey && it.androidUser==session.user && session.acceptsNative(it.kind)} else null}
                    val result=JSONObject().put("status",task?.state ?: "NOT_SENT_OR_UNCONFIRMED").put("sent",task?.sent ?: false)
                        .put("message","先核对当前现场，不重放上次请求").put("facts",facts())
                    val history=JSONArray(session.history).put(JSONObject().put("role","tool").put("tool_call_id",previous.id).put("content",result.toString()))
                    session=session.copy(history=history.toString(),pending=null,nativeTaskId=-1)
                }
                session=session.transition(AgentPhase.RUNNING,"正在读取现场与研究方案");checkpoint(session)
                while(session.rounds<AgentSession.MAX_ROUNDS) {
                    active()
                    val history=JSONArray(session.history)
                    require(history.toString().length<=100000){"本次上下文已达预算"}
                    session=session.copy(rounds=session.rounds+1);checkpoint(session)
                    val result=withContext(Dispatchers.IO){modelClient.askTurn(session.question,session.context,true,history,{active()}) { text->mutable.update{it.copy(ai=it.ai.copy(answer=text))} }}
                    active();mutable.update{it.copy(ai=it.ai.copy(usage=result.usage))}
                    val call=result.toolCall
                    if(call==null) {history.put(JSONObject().put("role","assistant").put("content",result.text));session=session.copy(history=history.toString()).transition(if(result.complete)AgentPhase.FINISHED else AgentPhase.PAUSED,if(result.complete)"研究已结束，安装与实体验证以实际记录为准" else result.outcome);checkpoint(session);break}
                    session=session.admit(call,revision)
                    history.put(JSONObject().put("role","assistant").put("content",result.text.ifBlank{null}).put("tool_calls",JSONArray().put(call.json())))
                    session=session.copy(history=history.toString());checkpoint(session)
                    val args=JSONObject(call.arguments)
                    var reply=JSONObject()
                    if(call.tool in setOf(InstallTool.ReadInstallation,InstallTool.PrepareOfficial,InstallTool.InspectApp,InstallTool.InspectRoutes)) {
                        val before=mutable.value.operationRevision
                        val job=when(call.tool){InstallTool.ReadInstallation->readInstallation();InstallTool.PrepareOfficial->if(!mutable.value.hasPendingDesktopWrite())prepareRecommended() else null
                            InstallTool.InspectApp->session.appPackage?.let(::readApp);else->inspectDesktopRoutes()}
                        require(job!=null && mutable.value.operationRevision==before+1){"此工具当前没有执行资格"}
                        revision=before+1;job.join();ensureActive()
                        reply=facts().put("status",if(mutable.value.error==null)"READ_BACK" else "FAILED")
                        if(call.tool==InstallTool.InspectRoutes)reply.put("routes",mutable.value.ai.routes?.json())
                        if(mutable.value.device?.key!=session.deviceKey || mutable.value.device?.user!=session.user) {
                            history.put(JSONObject().put("role","tool").put("tool_call_id",call.id).put("content",reply.toString()))
                            session=session.copy(history=history.toString(),pending=null).transition(AgentPhase.PAUSED,"读取结果已保存，重新连接核对后继续研究")
                            checkpoint(session);break
                        }
                        active()
                    } else if(call.tool==InstallTool.Search || call.tool==InstallTool.ReadSource) {
                        reply=try{withContext(Dispatchers.IO){if(call.tool==InstallTool.Search) {if(mutable.value.ai.hasSearchKey)research.search(args.getString("query"),::active) else JSONObject().put("status","SEARCH_NOT_CONFIGURED").put("message","联网检索尚未配置，继续本地诊断")} else research.source(args.getString("url"),session.sources,::active)}}
                            catch(e:Exception){if(e is CancellationException)throw e;JSONObject().put("status","REFERENCE_UNAVAILABLE").put("message","检索或正文读取未完成，可改用其他来源或继续本地诊断")}
                        reply.optJSONArray("results")?.let{a->session=session.copy(sources=(session.sources+(0 until a.length()).map{a.getJSONObject(it).getString("url")}).distinct().take(20))}
                    } else {
                        val now=mutable.value
                        require(!now.busy && !now.hasPendingDesktopWrite()){"有未核对的写入，先读取现场"}
                        var allowed=true
                        when(call.tool) {
                            InstallTool.Install->require(now.installPlan?.let{it.deviceKey==session.deviceKey && System.currentTimeMillis()-it.createdAt in 0..300000}==true){"请先准备此电视的有效安装计划"}
                            InstallTool.Configure->require(now.installRead && now.setup!=null){"请先核对安装状态"}
                            InstallTool.Restore->require(now.desktopJournal?.status in setOf("APPLIED","PARTIAL","BASELINE") || now.setup?.let{it.originalHome!=null && it.recoveryTaskId>=0}==true){"没有匹配的桌面恢复记录"}
                            InstallTool.Verify->require(now.setup?.configured==true){"请先配置桌面"}
                            InstallTool.Connect->allowed=false
                            InstallTool.ProposeDesktop,InstallTool.ProposeApp->{
                                val sources=args.getJSONArray("sources").let{a->(0 until a.length()).map{a.getString(it)}}
                                require(sources.all{it in session.sources}){"来源不属于本次调查"}
                                var proposal=if(call.tool==InstallTool.ProposeDesktop)(now.ai.routes ?: DesktopRoutes(null,false,null)).proposal(args.getString("route"),args.getString("reason"),sources)
                                    else AgentProposal("app_disable",args.getString("reason"),sources,now.appDetails?.let{it.state.packageName==session.appPackage && it.state.versionCode==session.appVersion && AppAction.DISABLE in it.eligibility.allowed && now.appChanges.none{c->c.deviceKey==session.deviceKey && c.pkg==session.appPackage && c.status=="PLANNED"}}==true,
                                        now.appDetails?.eligibility?.reasons?.joinToString("  ").orEmpty().ifBlank{"仅作用于当前已核对应用，保留数据与恢复记录"})
                                if(call.tool==InstallTool.ProposeDesktop && (now.setup==null || !now.installRead || proposal.route=="standard_home" && now.setup.desiredHome==null))
                                    proposal=proposal.copy(available=false,limitation="请先核对此电视的QuietTV安装与桌面组件")
                                allowed=proposal.available
                                mutable.update{it.copy(ai=it.ai.copy(proposal=proposal))}
                                withContext(Dispatchers.IO){saveDocument("agent-candidate:${session.id}:${session.rounds}","AGENT_CANDIDATE",JSONObject().put("deviceKey",session.deviceKey).put("user",session.user)
                                    .put("route",proposal.route).put("reason",proposal.reason).put("sources",JSONArray(sources)).put("eligible",allowed).put("evidenceLevel","CANDIDATE_ONLY")
                                    .put("nativePlan",now.desktopPlans.singleOrNull{it.route.wire==proposal.route}?.json() ?: JSONObject.NULL).put("limitation",proposal.limitation).toString())}
                                if(!allowed)reply.put("status","UNSUPPORTED_OR_PROTECTED").put("reason",proposal.limitation)
                            }
                            else->error("此工具没有原生执行路线")
                        }
                        if(allowed) {
                            session=session.copy(waitRevision=revision).transition(AgentPhase.WAITING_ACTION,"方案已保存，等待在当前步骤确认");checkpoint(session)
                            mutable.update{it.copy(ai=it.ai.copy(handoff=AiHomeHandoff(call.tool,it)))}
                            break
                        }
                        if(call.tool==InstallTool.Connect)reply.put("status","TARGET_ALREADY_BOUND")
                    }
                    history.put(JSONObject().put("role","tool").put("tool_call_id",call.id).put("content",reply.toString()))
                    session=session.copy(history=history.toString(),pending=null).transition(AgentPhase.RUNNING,"已取得结果，继续判断下一步");checkpoint(session)
                }
                if(session.stage==AgentPhase.RUNNING)checkpoint(session.transition(AgentPhase.PAUSED,"已达十二轮预算，进度与资料已保留"))
            } catch(e:Exception) {
                if(e is CancellationException)throw e
                val safe=mutable.value.ai.session?.takeIf{it.id==session.id} ?: initial
                withContext(NonCancellable){checkpoint(safe.transition(AgentPhase.PAUSED,if(e.message.orEmpty().contains("预算"))"已达本次研究预算，进度保留" else "研究已暂停，先核对现场再继续"))}
            } finally {
                modelClient.close();research.close()
                if(aiClient===modelClient){aiClient=null;webResearch=null;mutable.update{it.copy(ai=it.ai.copy(busy=false))}}
            }
        }
    }
    fun consumeAiHandoff(request:AiHomeHandoff):Boolean {
        val current=mutable.value;val valid=current.ai.handoff===request && request.matches(current)
        mutable.update{it.copy(ai=it.ai.copy(handoff=null,message=if(valid)"请在当前任务中核对并确认" else "现场已变化，请重新读取"))}
        return valid
    }
    fun stopAi() {
        agentEpoch++
        aiClient?.close();webResearch?.close();aiClient=null;webResearch=null;aiJob?.cancel()
        val saved=mutable.value.ai.session?.takeUnless{it.stage in setOf(AgentPhase.FINISHED,AgentPhase.UNKNOWN)}?.transition(AgentPhase.PAUSED,"已暂停后续研究，已发出的操作需核对")
        mutable.update{it.copy(ai=it.ai.copy(busy=false,handoff=null,session=saved ?: it.ai.session,message="已停止后续请求，进度保留"))}
        if(saved!=null)viewModelScope.launch {
            agentStoreLock.withLock {
                val selected=mutable.value.ai.session
                if(selected!=null && selected.deviceKey==saved.deviceKey && selected.id!=saved.id)return@withLock
                val latest=selected?.takeIf{it.id==saved.id}?.transition(AgentPhase.PAUSED,saved.message) ?: saved
                withContext(Dispatchers.IO){persistAgent(latest)}
                mutable.update{if(it.ai.session?.id==latest.id)it.copy(ai=it.ai.copy(session=latest)) else it}
            }
        }
    }
    private fun ruleCatalog() = DeviceRuleCatalog.parse(app.assets.open("device-rules.json").bufferedReader().use { it.readText() })
    private fun desktopJournal(key: String) = dao.item("desktop-journal:$key")?.json?.let(DesktopJournal::parse)
    private fun saveDesktopJournal(journal: DesktopJournal) = saveDocument("desktop-journal:${journal.plan.deviceKey}", "DESKTOP_JOURNAL", journal.json())
    private fun desktopPlans(s: AdbClient, d: DeviceSnapshot, c: TaskExecution): List<DesktopPlan> {
        val setup = dao.item("setup:${d.key}")?.json?.let(DesktopSetup::parse)
            ?: throw TaskPreconditionException("请先核对 QuietTV 安装与桌面")
        val home = s.defaultHome(d.user, d.api)
        val originalHome = home?.takeUnless { sameHome(it,setup.desiredHome) } ?: setup.originalHome
        val port = AdbDesktopPort( s, d, app.installedApks, c::checkActive)
        val original = originalHome?.let { port.readPackage(it.substringBefore('/')) }
        val quiet = setup.desiredHome?.let { port.readPackage(it.substringBefore('/')) }
        return DesktopPlanner.plans(d, home, originalHome, setup.desiredHome, original, quiet, s.packageCommands(), s.canSetHome(d.api), s.homeSettings(d.user, d.api), ruleCatalog().profile(d))
    }
    fun inspectDesktopRoutes()=execute("INSPECT_HOME_ROUTES","检查桌面接管路线",summary="已核对系统HOME、接管条件与恢复能力，未改变桌面",
        work={s,d,c->
            val home=s.defaultHome(d.user,d.api)
            val plans = if (dao.item("setup:${d.key}") != null) desktopPlans(s,d,c) else emptyList()
            Triple(DesktopRoutes(home,home!=null && s.canSetHome(d.api),s.homeSettings(d.user,d.api),s.firmwareBuild(),plans),plans,desktopJournal(d.key))
        }, apply={ (routes,plans,journal)->mutable.update{it.copy(ai=it.ai.copy(routes=routes),desktopPlans=plans,desktopJournal=journal)}})

    fun applyDesktopTakeover(plan: DesktopPlan) {
        if (plan !in mutable.value.desktopPlans || !plan.available || plan.route != DesktopRoute.ORIGINAL_DISABLE) return
        execute("TAKEOVER_HOME", "接管当前用户桌面", write=true, summary="接管状态已读回  原桌面保留安装  开机与实体操作仍需验证",
            work={s,d,c->
                if(System.currentTimeMillis()-plan.createdAt !in 0..300000 || plan.deviceKey!=d.key || plan.user!=d.user)throw TaskPreconditionException("接管计划已过期，请重新核对")
                require(desktopJournal(d.key)?.status !in setOf("APPLIED","PARTIAL","PLANNED","APPLYING","RESTORING","UNKNOWN")) { "已有接管或待核对记录，请先核对或恢复" }
                val fresh=desktopPlans(s,d,c).single { it.route==plan.route }
                require(fresh.available && fresh.copy(id=plan.id,createdAt=plan.createdAt)==plan) { "接管条件已变化，请重新准备方案" }
                var journal=DesktopJournal(plan,c.taskId); saveDesktopJournal(journal)
                var marked=false
                DesktopTakeover(AdbDesktopPort(s,d,app.installedApks,c::checkActive)).apply(plan,{ step->
                    journal=journal.copy(status="APPLYING",sentSteps=(journal.sentSteps+step).distinct()); saveDesktopJournal(journal)
                    if(!marked){c(plan.id,"HOME=${plan.baselineHome}","HOME=${plan.desiredHome} originalEnabled=3");marked=true}
                    c.checkActive()
                },{step->journal=journal.copy(verifiedSteps=(journal.verifiedSteps+step).distinct());saveDesktopJournal(journal)})
                journal=journal.copy(status="APPLIED");saveDesktopJournal(journal)
                val setup=dao.item("setup:${d.key}")!!.json.let(DesktopSetup::parse).copy(configured=true,observedHome=plan.desiredHome,
                    revision=UUID.randomUUID().toString(),checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null,route=plan.route.wire)
                saveDocument("setup:${d.key}","SETUP",setup.json());journal to setup
            },apply={(journal,setup)->mutable.update{it.copy(desktopJournal=journal,setup=setup,desktopPlans=emptyList())}})
    }
    private fun requireDesktopJournalSource(journal: DesktopJournal, d: DeviceSnapshot) {
        val source=dao.task(journal.sourceTaskId)
        require(journal.plan.deviceKey==d.key && journal.plan.user==d.user && journal.plan.fingerprintHash==d.fingerprintHash && source!=null &&
            source.sent && source.kind=="TAKEOVER_HOME" && source.deviceKey==d.key && source.androidUser==d.user && source.target==journal.plan.id &&
            source.baseline=="HOME=${journal.plan.baselineHome}" && source.expected=="HOME=${journal.plan.desiredHome} originalEnabled=3") { "接管记录与已发送任务或现场身份不匹配" }
    }
    private fun reconcileDesktop(s: AdbClient,d: DeviceSnapshot,c: TaskExecution): DesktopJournal? {
        var journal=desktopJournal(d.key) ?: return null
        if(journal.status in setOf("RESTORED","NOT_SENT"))return journal
        val task=dao.task(journal.taskId) ?: throw TaskPreconditionException("接管任务记录缺失")
        if(!task.sent && journal.operation=="APPLY"){journal=journal.copy(status="NOT_SENT");saveDesktopJournal(journal);return journal}
        requireDesktopJournalSource(journal,d)
        val outcome=DesktopTakeover(AdbDesktopPort(s,d,app.installedApks,c::checkActive)).inspect(journal.plan,journal.sentSteps)
        val status=when(outcome){DesktopOutcome.APPLIED->"APPLIED";DesktopOutcome.RESTORED->"RESTORED";DesktopOutcome.BASELINE->"BASELINE";DesktopOutcome.PARTIAL->"PARTIAL";DesktopOutcome.CONFLICT->"UNKNOWN"}
        journal=journal.copy(status=status);saveDesktopJournal(journal)
        if(status!="UNKNOWN" && task.sent) {
            val success=if(journal.operation=="RESTORE")status=="RESTORED" else status=="APPLIED"
            dao.updateTask(task.id,if(success)"COMPLETED" else "PARTIAL","已核对接管现场  未重发任何写入  状态 $status",true,d.key,System.currentTimeMillis())
        }
        return journal
    }
    fun restoreDesktopTakeover() = execute("RESTORE_TAKEOVER", "恢复接管前的原桌面", write=true, summary="原启用状态与默认桌面已恢复并读回  QuietTV 与数据保留",
        work={s,d,c->
            var journal=desktopJournal(d.key) ?: throw TaskPreconditionException("没有此电视的专项接管记录")
            requireDesktopJournalSource(journal,d)
            require(journal.status in setOf("APPLIED","PARTIAL","BASELINE")) { "请先核对接管现场" }
            journal=journal.copy(taskId=c.taskId,operation="RESTORE",status="RESTORING");saveDesktopJournal(journal)
            var marked=false
            DesktopTakeover(AdbDesktopPort(s,d,app.installedApks,c::checkActive)).restore(journal.plan,journal.sentSteps,{step->
                journal=journal.copy(sentSteps=(journal.sentSteps+step).distinct());saveDesktopJournal(journal)
                if(!marked){c(journal.plan.id,"接管记录=${journal.plan.id}","HOME=${journal.plan.originalHome} originalEnabled=${journal.plan.original?.enabled}");marked=true}
                c.checkActive()
            },{step->journal=journal.copy(verifiedSteps=(journal.verifiedSteps+step).distinct());saveDesktopJournal(journal)})
            journal=journal.copy(status="RESTORED");saveDesktopJournal(journal)
            val setup=dao.item("setup:${d.key}")?.json?.let(DesktopSetup::parse)?.copy(configured=false,observedHome=journal.plan.originalHome,
                revision=UUID.randomUUID().toString(),checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null,route="standard_home")
            setup?.let{saveDocument("setup:${d.key}","SETUP",it.json())};journal to setup
        },apply={(journal,setup)->mutable.update{it.copy(desktopJournal=journal,setup=setup,desktopPlans=emptyList())}})
    fun openDesktopSettings() {
        execute("OPEN_HOME_SETTINGS","打开电视桌面设置",write=true,summary="设置入口已打开，选择结果需重新读取，未记录为配置成功",
            work={s,d,c->val component=s.homeSettings(d.user,d.api) ?: throw TaskPreconditionException("此固件没有已核对的桌面设置入口")
                c(component,"HOME=${s.defaultHome(d.user,d.api)}","仅打开系统页面，用户选择后需核对HOME")
                s.startApplication(component,d.user,d.api)})
    }
    fun readDesktopService()=execute("READ_DESKTOP_SERVICE","核对电视维护接口",summary="电视维护接口状态已读取",
        work={s,d,c->
            val pkg = listOf("home.quiet.tv","com.coocaa.quiettv").firstOrNull { s.packageState(it,d.user)?.installed == true }
                ?: throw TaskPreconditionException("当前用户尚未安装 QuietTV")
            val guard = s.inspectHomeGuard(pkg, d.user, d.api)
            val maintenance = s.inspectMaintenance(pkg, d.user, d.api)
            guard?.let { TvGuardStatus.parse(pkg, it, maintenance) }
        },apply={guard->mutable.update{it.copy(tvGuard=guard,feedback=if(guard==null)"此版本电视未提供 2.1.1 守护维护接口，请先更新电视端 QuietTV" else "已读取电视桌面守护与 ADB 保持状态")}})
    fun enableTvGuard(originalHome: String? = null, resume: Boolean = false) = execute("CONFIGURE_TV_GUARD", "配置电视桌面守护", write = true,
        summary = "桌面守护配置已发送并读回，请在电视核对 HOME 键与重启表现",
        work = { s, d, c ->
            val pkg = mutable.value.setup?.packageName?.takeIf { it in QuietTvIdentity.packages }
                ?: listOf("home.quiet.tv","com.coocaa.quiettv").firstOrNull { s.packageState(it,d.user)?.installed == true }
                ?: throw TaskPreconditionException("请先安装 QuietTV 2.1.1")
            c("tv-guard:$pkg", "授予 WRITE_SECURE_SETTINGS 并配置桌面守护", "启用守护  保留原桌面与数据")
            s.grantSecureSettings(pkg, d.user, d.api)
            val (ok, data) = s.configureHomeGuard(pkg, d.user, d.api, home = originalHome?.takeIf(String::isNotBlank), enable = true, resume = resume)
            val guard = s.inspectHomeGuard(pkg, d.user, d.api)
            val maintenance = s.inspectMaintenance(pkg, d.user, d.api)
            if (!ok) {
                val msg = if (data.startsWith("{")) runCatching { JSONObject(data).optString("problem") }.getOrNull().orEmpty() else data
                if (msg.isNotBlank()) throw TaskPreconditionException(msg)
            }
            guard?.let { TvGuardStatus.parse(pkg, it, maintenance) } ?: throw TaskPreconditionException("守护配置后无法读回状态，请更新电视端 QuietTV")
        }, apply = { guard -> mutable.update { it.copy(tvGuard = guard) } })
    fun pauseTvGuard() = execute("PAUSE_TV_GUARD", "暂停电视桌面守护", write = true,
        summary = "已暂停电视桌面守护与中转，原桌面与 QuietTV 均保留",
        work = { s, d, c ->
            val pkg = mutable.value.tvGuard?.packageName ?: mutable.value.setup?.packageName ?: "home.quiet.tv"
            c("tv-guard-pause:$pkg", "暂停桌面守护", "恢复原桌面自由切换，保留安装")
            val (ok, data) = s.configureHomeGuard(pkg, d.user, d.api, pause = true)
            if (!ok && data.isNotBlank() && !data.startsWith("{")) throw TaskPreconditionException(data)
            val guard = s.inspectHomeGuard(pkg, d.user, d.api)
            val maintenance = s.inspectMaintenance(pkg, d.user, d.api)
            guard?.let { TvGuardStatus.parse(pkg, it, maintenance) }
        }, apply = { guard -> mutable.update { it.copy(tvGuard = guard) } })
    fun setTvKeepAdb(enabled: Boolean) = execute("SET_TV_KEEP_ADB", if (enabled) "开启电视 ADB 常开" else "关闭电视 ADB 常开", write = true,
        summary = if (enabled) "电视 ADB 保持已开启并读回，重启后仍需实际核对" else "电视 ADB 保持已关闭并读回",
        work = { s, d, c ->
            val pkg = mutable.value.tvGuard?.packageName ?: mutable.value.setup?.packageName
                ?: listOf("home.quiet.tv","com.coocaa.quiettv").firstOrNull { s.packageState(it,d.user)?.installed == true }
                ?: throw TaskPreconditionException("请先安装 QuietTV")
            c("tv-keep-adb:$pkg", "ADB 保持=${!enabled}", "ADB 保持=$enabled")
            if (enabled) s.grantSecureSettings(pkg, d.user, d.api)
            val port = if (enabled && d.api < 30 && d.endpoint.port in 1..65535 && !mutable.value.remoteConnected) d.endpoint.port else null
            val (ok, data) = s.configureHomeGuard(pkg, d.user, d.api, keepAdb = enabled, adbPort = port, adbOnly = true)
            if (!ok && data.isNotBlank() && !data.startsWith("{")) throw TaskPreconditionException(data)
            val guard = s.inspectHomeGuard(pkg, d.user, d.api)
            val maintenance = s.inspectMaintenance(pkg, d.user, d.api)
            guard?.let { TvGuardStatus.parse(pkg, it, maintenance) }
        }, apply = { guard -> mutable.update { it.copy(tvGuard = guard) } })
    fun repairTvProxy() = execute("REPAIR_TV_PROXY", "修复电视桌面中转", write = true,
        summary = "桌面中转修复请求已执行并读回",
        work = { s, d, c ->
            val pkg = mutable.value.tvGuard?.packageName ?: mutable.value.setup?.packageName ?: "home.quiet.tv"
            c("tv-proxy-repair:$pkg", "检查并修复 HOME 代理", "恢复中转就绪状态")
            val (ok, data) = s.runMaintenance(pkg, d.user, d.api, "proxy_repair", resume = true)
            if (!ok && data.isNotBlank() && !data.startsWith("{")) throw TaskPreconditionException(data)
            val guard = s.inspectHomeGuard(pkg, d.user, d.api)
            val maintenance = s.inspectMaintenance(pkg, d.user, d.api)
            guard?.let { TvGuardStatus.parse(pkg, it, maintenance) }
        }, apply = { guard -> mutable.update { it.copy(tvGuard = guard) } })
    fun saveSearchKey(key:String,onSaved:()->Unit={}) {
        if(mutable.value.ai.busy || mutable.value.ai.saving)return
        mutable.update{it.copy(ai=it.ai.copy(saving=true))}
        viewModelScope.launch {
            try {
                require(key.length in 8..4096 && key.all{it.code in 33..126})
                withContext(Dispatchers.IO){val bytes=key.toByteArray();try{SecretStore(app).put(WebResearch.CREDENTIAL,bytes)}finally{bytes.fill(0)}}
                mutable.update{it.copy(ai=it.ai.copy(hasSearchKey=true,message="联网检索凭据已保存，尚未发起请求"))};onSaved()
            } catch(e:Exception){if(e is CancellationException)throw e;mutable.update{it.copy(ai=it.ai.copy(message="搜索凭据保存未完成"))}}
            finally{mutable.update{it.copy(ai=it.ai.copy(saving=false))}}
        }
    }
    fun clearSearchKey() {
        if(mutable.value.ai.busy || mutable.value.ai.saving)return
        mutable.update{it.copy(ai=it.ai.copy(saving=true))}
        viewModelScope.launch {
            try{withContext(Dispatchers.IO){SecretStore(app).revoke(WebResearch.CREDENTIAL)};mutable.update{it.copy(ai=it.ai.copy(hasSearchKey=false,message="此手机的联网检索凭据已移除"))}}
            finally{mutable.update{it.copy(ai=it.ai.copy(saving=false))}}
        }
    }

    fun bindRemote(raw: String) {
        if(raw.toByteArray().size !in 1..8192) return
        execute("BIND_REMOTE", "绑定电视远程访问", write = true, summary = "应用远程绑定与电视节点已核对  ADB管理授权仍需独立连接",
            work = { session,device,c ->
                require(!mutable.value.remoteConnected) { "首次绑定请使用已核对的局域网连接" }
                val peer = verifiedSettingsPeer(session,device,JSONObject(raw).getString("packageName"))
                val service = ServiceOffer.parse(raw,peer,audience="remote").use { offer ->
                    c("remote-binding:${peer.uid}","仅请求本手机的远程访问","电视批准此绑定  独立ADB授权不受替代")
                    SettingsClient.bind(offer,ClientIdentity(),SecretStore(app),c::checkActive) { phase -> mutable.update { it.copy(phase=phase) } }
                }
                val binding = RemoteBindingClient.readLan(service,SecretStore(app),c::checkActive)
                saveDocument("remote-binding:${device.key}","REMOTE_BINDING",binding.json()); binding
            }, apply = { binding -> mutable.update { it.copy(remoteBinding=binding,remoteCheckedAt=0) } })
    }
    fun connectRemote() {
        val current = mutable.value
        val binding = current.remoteBinding ?: return
        val selected = current.selectedDevice
        if (selected == null || binding.service.peer.deviceKey != selected.identityKey || binding.service.peer.androidUser.toString() != selected.androidUser) {
            connectionRejected("远程绑定与所选电视或安卓用户不同，请重新选择设备", ConnectionMethod.Remote); return
        }
        connect(binding.ip, binding.port.toString(), remote = binding, expectedDevice = selected)
    }
    fun remotePaused() { if(mutable.value.remoteConnected) disconnect("内置远程已暂停  绑定与恢复记录保留") }
    fun checkRemote() = execute("CHECK_REMOTE", "核对异地管理连接", summary = "手机移动网络、绑定节点、实际ADB身份及当前用户已读回  电视画面需现场确认",
        work = { session,device,c ->
            require(mutable.value.remoteConnected) { "请先通过内置节点连接电视" }
            val network = connectivity.activeNetwork; val caps = network?.let(connectivity::getNetworkCapabilities)
            require(caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true && !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) { "手机当前并非已核对的移动网络，请切换后再检查" }
            requireNotNull(remoteClient).check(c::checkActive); require(session.inspect(device.endpoint).key == device.key) { "实际ADB身份已变化" }; System.currentTimeMillis()
        }, apply = { time -> mutable.update { it.copy(remoteCheckedAt=time) } })
    fun revokeRemote() = execute("REVOKE_REMOTE", "撤销此手机的电视远程绑定", write = true, summary = "电视已确认撤销此应用远程绑定  组网账号与独立ADB授权保留",
        work = { session,device,c ->
            val binding = mutable.value.remoteBinding ?: error("没有远程绑定")
            require(device.key == binding.service.peer.deviceKey && device.user == binding.service.peer.androidUser) { "当前电视与撤销目标不同" }
            assertSettingsSession(session,device,SettingsClient(binding.service,SecretStore(app)).also { it.close() })
            c("remote-binding:${binding.service.bindingId}","已认证远程绑定","电视撤销此绑定与活动桥接")
            RemoteBindingClient(binding,SecretStore(app),RemoteNodeService.core(app)).use { it.revoke(c::checkActive) }
            saveDocument("remote-binding:${device.key}","REMOTE_REVOKED",binding.json())
        }, apply = { if(mutable.value.remoteConnected) disconnect("此手机的电视远程绑定已撤销"); mutable.update { it.copy(remoteBinding=null,remoteCheckedAt=0) } })

    private fun checkAfterNetworkChange() {
        val session = client ?: return
        val device = mutable.value.device ?: return
        if (connectionProbe?.isActive == true) return
        connectionProbe = viewModelScope.launch {
            delay(350)
            val current = state.first { it.device !== device || !it.busy }
            if (client !== session || current.device !== device) return@launch
            val alive = withContext(Dispatchers.IO) { session.probeCurrentUser(device.user) }
            if (!alive && client === session && mutable.value.device === device && !mutable.value.busy) {
                val wasRemote = mutable.value.remoteConnected
                val tls = session.tlsNegotiated
                disconnect("电视连接已中断，请重新核对", intentional = false)
                if (!wasRemote) reconnectAuthorizedLan(device, tls)
            }
        }
    }

    private fun reconnectAuthorizedLan(device: DeviceSnapshot, tls: Boolean) {
        val before = mutable.value
        val target = before.selectedDevice?.takeIf {
            device.uniqueIdentity && it.identityKey == device.key && it.androidUser == device.user.toString() &&
                it.host == device.endpoint.host && it.port == device.endpoint.port
        } ?: return
        fun hasWriteAwaitingReadback(state: AssistantState) = (state.pendingDesktopTasks + state.records)
            .any { pendingDesktopWrite(it, device.key, device.user) }
        if (!uiActive || hasWriteAwaitingReadback(before)) return
        val now = SystemClock.elapsedRealtime()
        if (lastAutomaticReconnectAt?.let { now - it < 30_000 } == true) return
        lastAutomaticReconnectAt = now
        viewModelScope.launch {
            delay(750)
            val current = mutable.value
            if (uiActive && current.device == null && !current.busy && !current.deviceListBusy &&
                current.operationRevision == before.operationRevision && current.selectedDevice?.identityKey == target.identityKey &&
                current.connectionStatus == ConnectionStatus.Interrupted && !hasWriteAwaitingReadback(current)) {
                connect(target.host, target.port.toString(), expectedDevice = target, reuseAuthorization = true, requireExistingTls = tls)
            }
        }
    }

    fun connect(address: String, port: String, pairingPort: String? = null, pairingCode: String? = null,
        remote: RemoteBinding? = null, expectedDevice: DeviceEntry? = null,
        reuseAuthorization: Boolean = false, requireExistingTls: Boolean = false) {
        if (!mutable.value.ready || mutable.value.busy || mutable.value.deviceListBusy) return
        val approval = pendingIdentityApproval; pendingIdentityApproval = null
        val endpoint = try { Endpoint.parse(address, port) } catch (e: IllegalArgumentException) {
            connectionRejected(e.message ?: "连接地址无效", if (remote == null) ConnectionMethod.Lan else ConnectionMethod.Remote); return
        }
        val pairEndpoint = try {
            if (pairingPort == null) null else {
                require(pairingCode?.matches(Regex("[0-9]{6}")) == true) { "请输入电视显示的六位配对码" }
                Endpoint.parse(address, pairingPort)
            }
        } catch (e: IllegalArgumentException) { connectionRejected(e.message ?: "配对信息无效"); return }
        childClient?.close();childClient=null
        closeMirror(); stopSearch(); client?.close(); remoteClient?.close(); remoteClient = null; settingsClient?.close(); settingsClient = null; personalLiveJob?.cancel(); personalFields.clear(); personalBaseline = null
        mutable.update { it.copy(operationRevision = it.operationRevision + 1, busy = true, device = null, deviceInfo = null, desktopPlans=emptyList(), desktopJournal=null, desktopService=null, tvGuard=null, selectedRelease=null, recommendationProfile=null, retainedFunctions=RetainedFunction.entries.toSet(), appsMessage = null, remoteConnected = false, apps = emptyList(), appsRead = false, files = emptyList(), filesRead = false, fileDirectory = RemotePaths.DOWNLOAD, capture = null, feedback = null, identityConflict = null, error = null, phase = "正在连接电视",
            phoneAppInstallPlan = null, connectionMethod = if (remote == null) ConnectionMethod.Lan else ConnectionMethod.Remote,
            connectionStatus = if (pairEndpoint == null) ConnectionStatus.Connecting else ConnectionStatus.Pairing,
            childLink=ChildLink(),personalLink = it.personalLink.copy(status = "OFFLINE", loaded = false, message = "连接后重新核对设置服务")) }
        val bridge = remote?.let { RemoteBindingClient(it, SecretStore(app), RemoteNodeService.core(app)) }; remoteClient = bridge
        val session = AdbClient(AdbTls::upgrade, if(bridge != null) ({ _: Endpoint -> bridge.openAdb { operation?.ensureActive() } }) else null); client = session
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
                            mutable.update { it.copy(phase = "正在配对  请保持电视配对页面有效", connectionStatus = ConnectionStatus.Pairing) }
                            pair.pair(pairEndpoint, requireNotNull(pairingCode).toByteArray(Charsets.US_ASCII), identity)
                        } finally { pair.close(); if (pairingClient === pair) pairingClient = null }
                        ensureActive()
                        mutable.update { it.copy(phase = "已完成配对  正在连接并核对身份", connectionStatus = ConnectionStatus.Connecting) }
                    }
                    ensureActive()
                    session.connect(endpoint, identity, requireTls = requireExistingTls || pairEndpoint != null || approval?.takeIf { it.endpoint == endpoint }?.tls == true) {
                        ensureActive()
                        if (reuseAuthorization) throw IOException("电视需要重新授权，请手动连接")
                        mutable.update { it.copy(phase = "请在电视上允许此手机的调试授权", connectionStatus = ConnectionStatus.AwaitingAuthorization) }
                        dao.updateTask(taskId!!, "AUTHORIZING", "等待电视授权", pairingSent, "", System.currentTimeMillis())
                    }
                    ensureActive()
                    mutable.update { it.copy(phase = "正在核对设备与安卓用户", connectionStatus = ConnectionStatus.Verifying) }
                    dao.updateTask(taskId!!, "READING", "读取设备身份和当前用户", pairingSent, "", System.currentTimeMillis())
                    val snapshot = session.inspect(endpoint)
                    require(expectedDevice == null || snapshot.key == expectedDevice.identityKey && snapshot.user.toString() == expectedDevice.androidUser) {
                        "实际电视或安卓用户与所选设备不同，已停止连接，请从添加电视重新核对"
                    }
                    if(remote != null) {
                        require(snapshot.uniqueIdentity && snapshot.key == remote.service.peer.deviceKey && snapshot.user == remote.service.peer.androidUser) { "远程ADB目标与已绑定电视不同，停止连接" }
                        require(verifiedSettingsPeer(session,snapshot,remote.service.peer.packageName).copy(host = remote.service.peer.host) == remote.service.peer) { "远程电视应用或固件已变化，请在电视旁重新绑定" }
                    }
                    dao.identifyTask(taskId!!, snapshot.key, snapshot.user)
                    val previous = dao.devices().firstOrNull { it.host == endpoint.host && it.port == endpoint.port }
                    val confirmed = approval?.takeIf { it.endpoint == endpoint }
                    if (!identityMatches(previous?.identityKey, snapshot.key, confirmed?.previousKey, confirmed?.newKey)) {
                        mutable.update { it.copy(identityConflict = IdentityConflict(requireNotNull(previous), snapshot, session.tlsNegotiated)) }
                        throw IOException("此地址的设备或固件身份已变化，请核对后使用新的设备连接信息")
                    }
                    if (snapshot.uniqueIdentity && remote == null) dao.saveDevice(DeviceEntry().apply {
                        identityKey = snapshot.key; manufacturer = snapshot.manufacturer; model = snapshot.model
                        api = snapshot.api.toString(); release = snapshot.release; abi = snapshot.abi
                        androidUser = snapshot.user.toString(); host = endpoint.host; this.port = endpoint.port; readAt = snapshot.readAt
                    })
                    if (snapshot.uniqueIdentity) saveDocument("selected-device", "DEVICE_SELECTION", JSONObject().put("key", snapshot.key).toString())
                    if (snapshot.uniqueIdentity && mutable.value.selectedDevice?.identityKey != snapshot.key) {
                        val previous = mutable.value.selectedDevice?.identityKey
                        val preferences = mutable.value.preferences
                        personalDraftJob?.cancel(); pendingPersonal = null
                        if (previous != null && preferences.personalPreviewAvailable) storeDeviceDraft(previous, preferences)
                        restoreDeviceDraft(snapshot.key)
                    }
                    dao.updateTask(taskId!!, "COMPLETED", if (snapshot.uniqueIdentity) if (pairingSent) "配对与 TLS 连接已完成  设备与当前用户已核对" else "设备与当前安卓用户已读取  未修改电视" else "设备信息已读取  缺少唯一标识  不保存设备绑定", pairingSent, snapshot.key, System.currentTimeMillis())
                    snapshot
                }
                ensureActive()
                val pending=withContext(Dispatchers.IO){dao.pendingDesktopWrites(result.key,result.user)}
                val outcomes = withContext(Dispatchers.IO) {
                    if (result.uniqueIdentity) outcomeStore.refresh(session, result) { coroutineContext.ensureActive() } else null
                }
                ensureActive()
                val performance = withContext(Dispatchers.IO) { if (result.uniqueIdentity) performanceStore.recovered(result.key,result.user) else null }
                val ads=withContext(Dispatchers.IO) { if(result.uniqueIdentity)adStore.load(result.key,result.user) else null }
                val power = withContext(Dispatchers.IO) {
                    if (result.uniqueIdentity && remote == null) {
                        val mac = session.activeMac(result.endpoint.host)
                        val wake = app.getSharedPreferences("television-wake", 0)
                        wake.edit().putString("${result.key}:${result.user}", mac?.let { "${result.endpoint.host}|$it" }).apply()
                    }
                    try { session.screenPower() } catch (_: CommandRejectedException) { ScreenPower.Unknown }
                }
                mutable.update { it.copy(device = result,screenPower = power,appOutcomeEvidence = outcomes,desktopPlans=emptyList(),desktopJournal=null,desktopService=null,tvGuard=null,selectedRelease=null,tvBridge=TvBridgeState(),recommendationProfile=null,retainedFunctions=RetainedFunction.entries.toSet(),pendingDesktopTasks=pending,busy = false, phase = "已连接", connectionStatus = ConnectionStatus.Connected, error = null, installPlan = null, setup = null, installRead = false, installation = null, remoteConnected = remote != null, remoteCheckedAt = 0) }
                mutable.update { it.copy(performanceReport=performance,performanceProgress=null,adObservations=ads) }
                connectTvBridge(silent = true)
            } catch (cancelled: CancellationException) { interrupted = true; throw cancelled }
            catch (failure: Exception) {
                session.close()
                bridge?.close()
                val message = errorMessage(failure)
                taskId?.let { withContext(NonCancellable + Dispatchers.IO) {
                    dao.updateTask(it, if (pairingSent) "UNKNOWN" else "FAILED", message, pairingSent, "", System.currentTimeMillis())
                } }
                if (client === session) mutable.update { it.copy(busy = false, device = null, deviceInfo = null, desktopPlans=emptyList(), desktopJournal=null, desktopService=null, recommendationProfile=null, retainedFunctions=RetainedFunction.entries.toSet(), appsMessage = null, remoteConnected = false, remoteCheckedAt = 0, phase = "连接未完成", connectionStatus = if (pairingSent) ConnectionStatus.Pending else ConnectionStatus.Failed, error = message) }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    taskId?.let { id ->
                        if (interrupted) dao.updateTask(id, if (pairingSent) "UNKNOWN" else "INTERRUPTED", if (pairingSent) "配对已停止  授权结果待核对  不自动重试" else "连接已停止  未修改电视", pairingSent, "", System.currentTimeMillis())
                    }
                    val records = dao.tasks(); val devices = dao.devices()
                    val selected = mutable.value.device?.key?.let { key -> devices.firstOrNull { it.identityKey == key } } ?: mutable.value.selectedDevice
                    val remoteBinding = selected?.let { remoteForDevice(it.identityKey) }
                    mutable.update { it.copy(records = records, cached = devices.firstOrNull(), devices = devices, selectedDevice = selected, remoteBinding = remoteBinding,
                        connectionStatus = if (pairingSent && interrupted && it.device == null && it.connectionStatus in setOf(ConnectionStatus.Disconnected, ConnectionStatus.Interrupted)) ConnectionStatus.Pending else it.connectionStatus) }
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
    private fun saveDocument(key: String, kind: String, json: String) = dao.saveItem(SavedItem().apply {
        this.key = key; this.kind = kind; this.json = json; updatedAt = System.currentTimeMillis()
    })
    private fun appChanges() = outcomeStore.records().changes
    private fun saveAppChange(change: AppChange) = saveDocument("app-change:${change.id}", "APP_CHANGE", change.json())
    private fun observeAppOutcome(device: DeviceSnapshot, pkg: String, details: AppDetails?) {
        val latest = AppOutcomes.latest(appChanges(), dao.tasks(), device.key, device.user).firstOrNull { it.pkg == pkg } ?: return
        if (latest.status != "APPLIED" || latest.action !in setOf("DISABLE", "UNINSTALL")) return
        val identity = AppOutcomes.identity(latest, details?.archive?.signers, details?.state?.versionCode)
        val verified = if (identity == AppOutcomeIdentity.MATCH && details != null)
            if (details.state.system) "SYSTEM" else "USER" else "UNKNOWN"
        outcomeStore.observe(device, latest, details?.state, verified, identity)
    }
    fun readAppOutcomes() = execute("READ_APP_OUTCOMES", "核对已处理应用", summary = "已核对当前用户的处理记录与应用状态  未修改电视应用",
        work = { session, device, controls ->
            require(device.uniqueIdentity) { "设备缺少稳定身份，不能关联处理记录" }
            outcomeStore.refresh(session, device, controls::checkActive)
        }, apply = { evidence -> mutable.update { it.copy(appOutcomeEvidence = evidence) } })
    private fun requireAppChangeSource(change: AppChange, device: DeviceSnapshot) {
        val task = dao.task(change.taskId)
        require(task != null && task.sent && task.writeOperation && task.kind == "PACKAGE_ACTION" && task.deviceKey == device.key && task.androidUser == device.user && task.target == change.pkg) { "原任务缺少已发送的匹配记录，停止恢复" }
    }
    fun clearAppInspection() {
        mutable.update { it.copy(appDetails = null) }
    }

    fun readApp(pkg: String) = execute("READ_APP", "核对应用身份与资格", summary = "应用归档、当前用户状态、关键角色和本机命令能力已核对  未修改电视",
        work = { s, d, c -> ApplicationManager(app, archives = app.installedApks).read(s, d, pkg, c::checkActive).also { observeAppOutcome(d, pkg, it) } }, apply = { details ->
            mutable.update { old -> old.copy(appDetails = details, apps = old.apps.map { listed ->
                if (listed.packageName == pkg && details != null) listed.copy(label = details.archive?.label, enabled = details.state.enabled, bytes = details.archive?.bytes, versionName = details.state.versionName, versionCode = details.state.versionCode) else listed
            }) }
        })
    fun changeApp(action: AppAction, restorationId: String? = null) {
        if(mutable.value.ai.session?.pending?.tool==InstallTool.ProposeApp && action!=AppAction.DISABLE)stopAi()
        val details = mutable.value.appDetails ?: return
        execute("PACKAGE_ACTION", when (action) { AppAction.CLEAR_CACHE -> "清除缓存"; AppAction.OPEN -> "打开应用"; AppAction.STOP -> "停止应用运行"; AppAction.DISABLE -> "停用当前用户应用"; AppAction.ENABLE -> "启用当前用户应用";
            AppAction.UNINSTALL -> "卸载当前用户应用"; else -> "按记录恢复应用" }, write = true,
            summary = when (action) { AppAction.CLEAR_CACHE -> "系统已确认清理此应用缓存"; AppAction.UNINSTALL -> "当前用户卸载已读回  APK 副本单独保存  账号与私有数据不能凭副本恢复"; AppAction.STOP -> "应用停止状态已读回  未更改启用与开机配置";
                AppAction.OPEN -> "打开请求与前台应用身份已核对"; else -> "当前用户的安装或启用状态已读回  原状态记录保留" },
            work = { s, d, c ->
                if(action in setOf(AppAction.DISABLE,AppAction.ENABLE,AppAction.UNINSTALL,AppAction.RESTORE_ENABLED,AppAction.RESTORE_INSTALLED) && appChanges().any{it.deviceKey==d.key && it.user==d.user && it.pkg==details.state.packageName && it.status=="PLANNED"})
                    throw TaskPreconditionException("此应用有待核对的变更，请先读取现场，不会重发")
                val restoration = restorationId?.let { dao.item("app-change:$it")?.json?.let(AppChange::parse) }
                restoration?.let { requireAppChangeSource(it, d) }
                val after = ApplicationManager(app, archives = app.installedApks).perform(s, d, details, action, restoration, c, ::saveAppChange)
                observeAppOutcome(d, details.state.packageName, after)
                after to appChanges()
            }, apply = { (after, changes) -> mutable.update { it.copy(appDetails = after, appChanges = changes, appsRead = false, installRead = if (details.state.packageName in setOf("home.quiet.tv", "com.coocaa.quiettv", "com.ts.launcher")) false else it.installRead,
                apps = it.apps.mapNotNull { listed -> if (listed.packageName != details.state.packageName) listed else after?.takeIf { a -> a.state.installed }?.let { a -> ListedApp(listed.packageName, a.state.system, a.archive?.label, a.state.enabled, a.archive?.bytes, a.state.versionName, a.state.versionCode, listed.icon) } }) } })
    }
    fun prepareAppRecovery(id: String) {
        if (mutable.value.busy) return
        val change = mutable.value.appChanges.firstOrNull { it.id == id && it.deviceKey == mutable.value.device?.key && it.status == "APPLIED" } ?: return
        if (change.action == "UNINSTALL" && change.backup != null) {
            val artifact = change.backup.copy(origin = "RECOVERY:$id")
            mutable.update { it.copy(artifact = artifact, artifactPurpose=InstallPurpose.GENERAL, installPlan = null) }; prepareInstall()
        } else readApp(change.pkg)
    }
    fun reconcileAppChange(id: String) = execute("CHECK_APP_CHANGE", "重新核对应用变更", summary = "已读取当前应用状态并核对记录  未重发变更指令",
        work = { s, d, c ->
            val change = dao.item("app-change:$id")?.json?.let(AppChange::parse) ?: error("应用变更记录不存在")
            require(change.deviceKey == d.key && change.user == d.user && change.status == "PLANNED") { "此记录不是当前设备与用户的待核对项" }
            val actual = ApplicationManager(app, archives = app.installedApks).read(s, d, change.pkg, c::checkActive)
            if (dao.task(change.taskId)?.sent != true) {
                saveAppChange(change.copy(status = "NOT_SENT")); return@execute actual to appChanges()
            }
            requireAppChangeSource(change, d)
            if (actual != null) require(actual.state.versionCode == change.version && actual.archive?.signers == change.signers) { "应用身份或版本已变化，继续保留待核对状态" }
            val matches = if (!change.expectedInstalled) actual?.state?.installed != true else actual?.state?.let { it.installed && it.enabled == change.expectedEnabled } == true
            require(matches) { "当前现场不符合记录的预期状态，保留待核对，不自动重发或恢复" }
            saveAppChange(change.copy(status = "APPLIED")); observeAppOutcome(d, change.pkg, actual); actual to appChanges()
        }, apply = { (details, changes) -> mutable.update { it.copy(appDetails = details, appChanges = changes) } })
    fun exportApk(destination: Uri, pkg: String, expectedDeviceKey: String) {
        if (mutable.value.device?.key != expectedDeviceKey) { mutable.update { it.copy(error = "设备已变化，请重新核对导出目标") }; return }
        execute("EXPORT_APK", "导出单 APK 副本", summary = "APK 副本已保存  包名、签名与字节摘要已核对  不包含账号或私有数据",
            work = { s, d, c ->
                val details = ApplicationManager(app, archives = app.installedApks).read(s, d, pkg, c::checkActive) ?: error("应用信息无法读取")
                val artifact = details.archive ?: error("当前只支持导出完整单 APK，不生成缺少分包的副本")
                require(!artifact.splitRequired && AppAction.EXPORT in details.eligibility.allowed) { "分包应用不能作为完整单 APK 导出" }
                val digest = MessageDigest.getInstance("SHA-256"); var bytes = 0L
                requireNotNull(app.contentResolver.openOutputStream(destination)).use { out -> File(artifact.path).inputStream().use { input ->
                    val buffer = ByteArray(65536); while (true) { c.checkActive(); val n = input.read(buffer); if (n == -1) break; out.write(buffer, 0, n); digest.update(buffer, 0, n); bytes += n }
                } }
                require(bytes == artifact.bytes && digest.digest().joinToString("") { "%02x".format(it) } == artifact.sha256) { "导出字节校验未通过，请重新保存" }
                val readback = MessageDigest.getInstance("SHA-256"); var count = 0L
                (app.contentResolver.openInputStream(destination) ?: throw IOException("手机未提供副本读回，文件结果待核对")).use { input ->
                    val b = ByteArray(65536); while (true) { c.checkActive(); val n = input.read(b); if (n == -1) break
                        count += n; require(count <= artifact.bytes) { "导出文件读回长度超限" }; readback.update(b, 0, n)
                    }
                }
                require(count == artifact.bytes && readback.digest().joinToString("") { "%02x".format(it) } == artifact.sha256) { "手机 APK 副本读回摘要未匹配，结果待核对" }
            })
    }
    fun prepareRemoteApk(file: RemoteFile, key: String) {
        if (mutable.value.device?.key != key) { mutable.update { it.copy(error = "文件所属设备已变化") }; return }
        mutable.update { it.copy(artifact = null, installPlan = null) }
        execute("READ_REMOTE_APK", "核对电视目录安装包", summary = "电视目录 APK 已复制核验并生成安装计划  尚未安装",
            work = { s, d, c ->
                require(d.user == 0 && file.regular && file.bytes in 1..MAX_APK_BYTES && file.name.endsWith(".apk", true)) { "当前仅支持已核对用户0的 Download 单 APK" }
                require(s.listDownload().firstOrNull { it.path == file.path } == file) { "文件状态已变化，请刷新目录" }
                val directory = File(app.filesDir, "apk_artifacts"); check(directory.isDirectory || directory.mkdirs())
                val target = File(directory, "tv-file-${UUID.randomUUID()}.apk")
                val bytes = target.outputStream().use { s.pullDownload(file.path, it, file.bytes) { n -> c.checkActive(); mutable.update { old -> old.copy(phase = "正在读取安装包  $n / ${file.bytes} 字节") } } }
                require(bytes == file.bytes && s.listDownload().firstOrNull { it.path == file.path } == file) { "读取期间文件发生变化，请重新核对" }
                val artifact = ApkInspector(app).inspect(target, d.api, file.name).copy(origin = "TV_DOWNLOAD")
                saveDocument("artifact:${artifact.id}", "ARTIFACT", artifact.json()); buildInstallPlan(s, d, artifact, c::checkActive)
            }, apply = { plan -> mutable.update { it.copy(artifact = plan.artifact, artifactPurpose=InstallPurpose.GENERAL, installPlan = plan) } })
    }
    private suspend fun beginForeground(title: String): ForegroundTransfer {
        val transfer = ForegroundTransfer(title) { disconnect("任务已停止，重新连接后先核对已发出的操作") }
        app.foregroundTransfer = transfer
        try {
            app.startForegroundService(android.content.Intent(app, TransferService::class.java).putExtra("task", transfer.id))
            withTimeout(5000) { transfer.ready.await() }
            return transfer
        } catch (e: Exception) { endForeground(transfer); throw e }
    }
    private fun endForeground(transfer: ForegroundTransfer?) {
        if (transfer != null && app.foregroundTransfer === transfer) {
            app.foregroundTransfer = null; app.stopService(android.content.Intent(app, TransferService::class.java))
        }
    }
    private fun <T> phoneTask(kind: String, title: String, summary: String, work: (TaskExecution) -> T, apply: (T) -> Unit) {
        if (mutable.value.busy || !mutable.value.ready) return
        val epoch = ++phoneEpoch
        mutable.update { it.copy(operationRevision = it.operationRevision + 1, busy = true, error = null, feedback = null, phase = title, activeTask = kind) }
        operation = viewModelScope.launch {
            var taskId: Long? = null; var foreground: ForegroundTransfer? = null
            try {
                foreground = beginForeground(title)
                val value = withContext(Dispatchers.IO) {
                    taskId = dao.insertTask(TaskEntry().apply { this.kind = kind; this.title = title; androidUser = -1; createdAt = System.currentTimeMillis(); updatedAt = createdAt })
                    dao.updateTask(taskId!!, "READING", "手机任务正在执行", false, "", System.currentTimeMillis())
                    val controls = TaskExecution(coroutineContext, taskId!!) { _, _, _ -> error("此手机读取任务不能发送电视写入") }
                    val result = work(controls); controls.checkActive()
                    dao.updateTask(taskId!!, "COMPLETED", summary, false, "", System.currentTimeMillis()); result
                }
                ensureActive(); if (epoch == phoneEpoch) { apply(value); mutable.update { it.copy(busy = false, phase = summary, activeTask = null, progress = null) } }
            } catch (e: Exception) {
                val message = if (e is CancellationException) "手机任务已停止  不自动重试" else errorMessage(e).takeIf { it.any { c -> c.code > 127 } } ?: "手机任务未完成，请检查来源、网络与空间"
                withContext(NonCancellable + Dispatchers.IO) { taskId?.let { dao.updateTask(it, if (e is CancellationException) "INTERRUPTED" else "FAILED", message, false, "", System.currentTimeMillis()) } }
                if (epoch == phoneEpoch) mutable.update { it.copy(busy = false, error = if (e is CancellationException) null else message, activeTask = null, mobileUpdate = it.mobileUpdate.copy(status = if (e is CancellationException) MobileUpdatePhase.INTERRUPTED.name else MobileUpdatePhase.ERROR.name, message = message)) }
                if (e is CancellationException) throw e
            } finally {
                endForeground(foreground)
                withContext(NonCancellable + Dispatchers.IO) { val records = dao.tasks(); mutable.update { it.copy(records = records) } }
            }
        }
    }
    fun checkMobileUpdate() {
        if (mutable.value.busy || !mutable.value.ready) return
        val repository = MobileUpdates(app)
        val trusted = runCatching { repository.trust }
        if (trusted.isFailure) { mutable.update { it.copy(mobileUpdate = MobileUpdateState(MobileUpdatePhase.ERROR.name, "助手发布配置无法核对，请使用经过确认的分发包。")) }; return }
        if (trusted.getOrNull() == null) { mutable.update { it.copy(mobileUpdate = MobileUpdateState(MobileUpdatePhase.UNCONFIGURED.name, "助手的独立签名发布渠道尚未配置，当前不能确认最新版本。")) }; return }
        mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(status = MobileUpdatePhase.CHECKING.name, message = "正在检查助手版本")) }
        phoneTask("CHECK_MOBILE_UPDATE", "检查助手版本", "助手独立发布清单已验签并核对当前包身份",
            work = { c ->
                val minimum = dao.item("mobile-update:revision")?.json?.toLongOrNull() ?: 1L
                repository.check(minimum, c::checkActive).also { saveDocument("mobile-update:revision", "MOBILE_UPDATE", it.revision.toString()) }
            }, apply = { catalog -> mutable.update { it.copy(mobileUpdate = MobileUpdateState(if (catalog.release == null) MobileUpdatePhase.CURRENT.name else MobileUpdatePhase.AVAILABLE.name, if (catalog.release == null) "此受信发布通道暂无更高的适配构建。" else "已发现适配版本", catalog.release)) } })
    }
    fun downloadMobileUpdate() {
        if (mutable.value.busy || !mutable.value.ready) return
        val release = mutable.value.mobileUpdate.release ?: return
        mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(status = MobileUpdatePhase.DOWNLOADING.name, received = 0, message = "正在下载并核验助手更新")) }
        phoneTask("DOWNLOAD_MOBILE_UPDATE", "下载助手更新", "助手更新包的清单、长度、摘要与完整APK签名已核验",
            work = { c -> MobileUpdates(app).download(release, c::checkActive) { n -> mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(status = MobileUpdatePhase.DOWNLOADING.name, received = n)) } } },
            apply = { file -> mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(status = MobileUpdatePhase.READY.name, path = file.absolutePath, message = "安装包已核验，等待系统安装确认")) } })
    }
    fun installMobileUpdate(launch: (Intent) -> Unit) {
        if (mutable.value.busy) return
        val release = mutable.value.mobileUpdate.release ?: return
        val path = mutable.value.mobileUpdate.path ?: return
        if (!app.packageManager.canRequestPackageInstalls()) {
            try {
                launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
                mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(message = "按系统提示允许此来源后，返回并再次点击安装新版。")) }
            } catch (_: Exception) { mutable.update { it.copy(error = "手机系统未提供此来源安装授权页面，请在系统设置中核对") } }
            return
        }
        val epoch = ++phoneEpoch
        mutable.update { it.copy(busy = true, error = null) }
        operation = viewModelScope.launch {
            var id: Long? = null; var marked = false
            try {
                withContext(Dispatchers.IO) {
                    val repository = MobileUpdates(app); repository.validateFile(File(path), release)
                    id = dao.insertTask(TaskEntry().apply { kind = "INSTALL_MOBILE_UPDATE"; title = "更新手机助手"; writeOperation = true; androidUser = -1; createdAt = System.currentTimeMillis(); updatedAt = createdAt })
                    val json = org.json.JSONObject().put("taskId", id).put("packageName", app.packageName).put("versionCode", release.code).put("signers", org.json.JSONArray(release.signers))
                    saveDocument("mobile-update:pending", "MOBILE_UPDATE", json.toString())
                    ensureActive()
                    check(dao.prepareSend(id!!, app.packageName, "phoneUid=${android.os.Process.myUid()} versionCode=${repository.installedCode()}", "versionCode=${release.code}", -1, System.currentTimeMillis()) == 1)
                    marked = true
                }
                ensureActive()
                val uri = FileProvider.getUriForFile(app, app.packageName + ".apkfiles", File(path))
                launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                withContext(Dispatchers.IO) { dao.awaitInstaller(id!!, System.currentTimeMillis()) }
                mutable.update { it.copy(busy = false, mobileUpdate = it.mobileUpdate.copy(status = MobileUpdatePhase.INSTALLER_PENDING.name, message = "等待系统安装确认，取消会保留当前助手与记录。")) }
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.IO) { id?.let { dao.updateTask(it, if (marked) "UNKNOWN" else "FAILED", "系统安装交接未完成，请重新核对当前版本", marked, "", System.currentTimeMillis()) } }
                if (e is CancellationException) throw e
                if (epoch == phoneEpoch) mutable.update { it.copy(busy = false, error = "系统安装交接未完成，请检查安装来源权限或稍后重试") }
            } finally { withContext(NonCancellable + Dispatchers.IO) { val records = dao.tasks(); mutable.update { it.copy(records = records) } } }
        }
    }
    fun finishMobileUpdate(returnedFromInstaller: Boolean) { viewModelScope.launch {
        try { withContext(Dispatchers.IO) {
            val pending = dao.item("mobile-update:pending")?.json?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return@withContext
            val task = dao.task(pending.getLong("taskId")) ?: return@withContext
            require(task.kind == "INSTALL_MOBILE_UPDATE" && pending.getString("packageName") == app.packageName) { "更新来源记录无法核对" }
            if (task.state == "COMPLETED" || task.state == "NOT_COMPLETED") return@withContext
            val repository = MobileUpdates(app)
            val expected = pending.getJSONArray("signers").let { a -> (0 until a.length()).map { a.getString(it) }.sorted() }
            val done = task.sent && pending.getString("packageName") == app.packageName && repository.installedCode() == pending.getLong("versionCode") && repository.installedSigners() == expected
            dao.updateTask(task.id, if (done) "COMPLETED" else if (returnedFromInstaller) "NOT_COMPLETED" else "UNKNOWN",
                if (done) "手机实际包身份、签名与新版构建号已读回" else "尚未读到待安装版本  当前助手与记录保留  不自动安装", task.sent, "", System.currentTimeMillis())
            mutable.update { it.copy(mobileUpdate = it.mobileUpdate.copy(status = if (done) MobileUpdatePhase.INSTALLED.name else MobileUpdatePhase.READY.name, message = if (done) "手机助手已更新，实际版本已核对" else "尚未读到新版，请核对系统安装结果")) }
            val records = dao.tasks(); mutable.update { it.copy(records = records) }
        } } catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = "助手更新结果暂时无法核对，原记录保留") } }
    } }
    fun apkSelection(purpose: InstallPurpose) = mutable.value.let { ApkSelection(it.device?.key, it.device?.user, it.operationRevision, purpose) }
    private fun importPhoneApk(uri: Uri, name: String, checkActive: () -> Unit): ApkArtifact {
        val inspector = ApkInspector(app)
        val file = inspector.copy(uri, { bytes ->
            mutable.update { it.copy(phase = "正在读取手机安装包  $bytes 字节") }
        }, checkActive)
        val artifact = inspector.inspect(file, displayName = name)
        checkActive()
        saveDocument("artifact:${artifact.id}", "ARTIFACT", artifact.json())
        return artifact
    }

    fun chooseApk(uri: Uri, name: String, selection: ApkSelection? = null) {
        if (selection != null && !selection.matches(mutable.value)) return
        val expected = mutable.value
        val purpose = selection?.purpose ?: InstallPurpose.GENERAL
        if (mutable.value.busy || !mutable.value.ready) return
        mutable.update { it.copy(busy = true, error = null, installPlan = null, phase = "正在读取手机安装包") }
        operation = viewModelScope.launch {
            try {
                val artifact = withContext(Dispatchers.IO) {
                    importPhoneApk(uri, name, coroutineContext::ensureActive)
                }
                mutable.update { if (it.operationRevision == expected.operationRevision && it.device === expected.device) it.copy(artifact = artifact, artifactPurpose = purpose, busy = false, phase = "安装包已读取", feedback = "完整签名已核验  连接后核对目标兼容性") else it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { if (it.operationRevision == expected.operationRevision && it.device === expected.device) it.copy(busy = false, error = errorMessage(e), phase = "安装包读取未完成") else it } }
        }
    }
    fun preparePhoneAppInstall(uri: Uri, name: String, selection: ApkSelection): Boolean {
        val current = mutable.value
        if (selection.purpose != InstallPurpose.GENERAL || !selection.matches(current) ||
            !current.ready || current.device == null || client == null) return false
        mutable.update { it.copy(phoneAppInstallPlan = null) }
        return execute("PREPARE_INSTALL", "正在读取手机安装包",
            summary = "安装包已核对，等待确认",
            work = { session, device, task ->
                phoneInstallPlan(session, device, task, uri, name, InstallPurpose.GENERAL)
            }, apply = { plan -> mutable.update { it.copy(phoneAppInstallPlan = plan) } }) != null
    }

    private fun phoneInstallPlan(
        session: AdbClient, device: DeviceSnapshot, task: TaskExecution, uri: Uri, name: String,
        purpose: InstallPurpose,
    ): InstallPlan {
        val artifact = try {
            importPhoneApk(uri, name, task::checkActive)
        } catch (e: IOException) {
            throw TaskPreconditionException(errorMessage(e))
        } catch (e: IllegalArgumentException) {
            throw TaskPreconditionException(errorMessage(e))
        } catch (_: SecurityException) {
            throw TaskPreconditionException("无法读取所选 APK，请重新选择文件")
        }
        task.checkActive()
        mutable.update { it.copy(phase = "正在核对安装条件") }
        return try {
            buildInstallPlan(session, device, artifact, task::checkActive, purpose)
        } catch (e: ApkValidationException) {
            throw TaskPreconditionException(errorMessage(e))
        } catch (e: IllegalArgumentException) {
            throw TaskPreconditionException(errorMessage(e))
        }
    }

    fun prepareQuietTvUpdateApk(uri: Uri, name: String, selection: ApkSelection) {
        val current = mutable.value
        val existing = current.currentQuietTvUpdate ?: return
        val device = current.device ?: return
        if (!existing.matches(device) || selection.purpose != InstallPurpose.QUIET_TV ||
            !selection.matches(current) || !current.ready || client == null || current.hasPendingDesktopWrite()) return
        val update = existing.copy(phase = QuietTvUpdatePhase.ReadingApk, message = null)
        mutable.update { it.copy(quietTvUpdate = update, installPlan = null, artifact = null, selectedRelease = null) }
        execute(
            "PREPARE_INSTALL", "正在校验本地 APK", summary = "本地安装包已核对，等待确认",
            work = { s, d, c ->
                phoneInstallPlan(s, d, c, uri, name, InstallPurpose.QUIET_TV).also {
                    if (!it.isQuietTvUpdate) throw TaskPreconditionException("请选择高于当前版本的 QuietTV 安装包")
                }
            },
            apply = { plan ->
                mutable.update { if (it.quietTvUpdate !== update) it else it.copy(
                    quietTvUpdate = update.copy(phase = QuietTvUpdatePhase.Ready, version = plan.existing?.versionName),
                    artifact = plan.artifact, artifactPurpose = plan.purpose, installPlan = plan, homeSupported = plan.homeSupported,
                ) }
            },
            settle = { state, _ -> updateFailure(state, update, QuietTvUpdatePhase.InvalidApk) },
        )
    }

    private fun updateFailure(state: AssistantState, expected: QuietTvUpdate, phase: QuietTvUpdatePhase): AssistantState =
        if (state.quietTvUpdate !== expected) state else state.copy(
            quietTvUpdate = expected.copy(phase = phase, message = state.error),
        )

    fun dismissPhoneAppInstall() {
        mutable.update { it.copy(phoneAppInstallPlan = null) }
    }

    private fun saveInstallation(receipt: InstallationReceipt, expected:DeviceSnapshot) {
        if(mutable.value.device !== expected)throw CancellationException("已过期的安装读取")
        saveDocument("installation:${receipt.deviceKey}", "INSTALLATION", receipt.json())
        mutable.update { if (it.device?.let(receipt::belongsTo) == true) it.copy(installation=receipt) else it }
    }
    private fun installedArtifact(session: AdbClient, pkg: PackageState, device: DeviceSnapshot, active: () -> Unit, identityOnly: Boolean = false): ApkArtifact =
        app.installedApks.read(session, device, pkg, active, identityOnly)
    private fun buildInstallPlan(session: AdbClient, device: DeviceSnapshot, artifact: ApkArtifact, active: () -> Unit, purpose: InstallPurpose = InstallPurpose.GENERAL): InstallPlan {
        active();session.assertInstallUser(device.api,device.user)
        if(artifact.packageName in setOf("home.quiet.tv","com.coocaa.quiettv") && desktopJournal(device.key)?.status in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN"))
            throw TaskPreconditionException("请先恢复专项桌面接管，再升级 QuietTV，避免使原恢复记录失效")
        active(); require(!artifact.splitRequired) { "此文件属于分包应用，需要完整分包集合，当前不执行" }
        require(artifact.minimumSdk <= device.api) { "安装包最低需要 Android API ${artifact.minimumSdk}，此电视为 ${device.api}" }
        val verified = ApkInspector(app).inspect(File(artifact.path), device.api, artifact.name)
        require(verified.sha256 == artifact.sha256 && verified.packageName == artifact.packageName && verified.signers == artifact.signers) { "手机安装包已变化，请重新选择" }
        if(purpose==InstallPurpose.QUIET_TV || verified.packageName in QuietTvIdentity.packages) {
            val catalog=ReleaseRepository(app).trustedCatalog(dao.item("catalog:revision")?.json?.toLongOrNull() ?: 12L)
            try { QuietTvIdentity.requireTrusted(verified,catalog) } catch(e:IllegalArgumentException) { throw TaskPreconditionException(e.message.orEmpty()) }
        }
        val abis = session.supportedAbis()
        require(artifact.abis.isEmpty() || artifact.abis.any(abis::contains)) { "安装包原生架构与电视实际系统不兼容" }
        val existing = session.packageState(artifact.packageName, device.user)
        if (artifact.origin.startsWith("RECOVERY:")) {
            val change = dao.item("app-change:${artifact.origin.removePrefix("RECOVERY:")}")?.json?.let(AppChange::parse) ?: error("恢复来源记录不存在")
            requireAppChangeSource(change, device)
            require(change.deviceKey == device.key && change.user == device.user && change.pkg == artifact.packageName && change.status == "APPLIED" &&
                change.backup?.sha256 == artifact.sha256 && existing?.installed != true) { "APK 恢复来源与当前设备、用户或应用状态不同" }
        }
        val installed=existing?.let { installedArtifact(session, it, device, active) }
        val signers = installed?.signers.orEmpty()
        require(existing == null || !existing.system) { "目标包属于系统应用，需精确固件适配后才能替换" }
        require(signers.isEmpty() || signers == artifact.signers) { "安装包签名与已安装应用不同，停止覆盖升级" }
        require(existing == null || artifact.versionCode >= existing.versionCode) { "安装包构建号低于现有版本，停止降级" }
        if(installed!=null && verified.packageName in QuietTvIdentity.packages) {
            try { requireQuietTvUpgrade(verified,installed) } catch(e:IllegalArgumentException) { throw TaskPreconditionException(e.message.orEmpty()) }
        }
        val free = session.installSpace()
        require(free >= artifact.bytes * 3 + 64L * 1024 * 1024) { "可用空间不足，需预留传输、系统安装与解包空间" }
        val home = session.defaultHome(device.user, device.api)
        val inspected=verified.copy(id=artifact.id,origin=artifact.origin,revision=artifact.revision)
        return InstallPlan(inspected, device.key, device.user, existing, signers, home, home!=null && inspected.defaultHome(home)!=null && session.canSetHome(device.api), free, abis, System.currentTimeMillis(), purpose)
    }
    fun prepareInstall(purpose: InstallPurpose = mutable.value.artifactPurpose) {
        val artifact = mutable.value.artifact ?: return
        execute("PREPARE_INSTALL", "核对安装条件", summary = "安装计划已核对  尚未向电视发送安装写入",
            work = { s, d, c -> buildInstallPlan(s, d, artifact, c::checkActive, purpose) }, apply = { plan -> mutable.update { it.copy(installPlan = plan, homeSupported = plan.homeSupported) } })
    }
    private fun <T> fromInstallSource(work:()->T):T = try { work() }
        catch(e:CancellationException){throw e}
        catch(e:Exception){throw InstallSourceException(when(e){
            is ReleaseSourceUnavailable -> e.message.orEmpty()
            is ApkValidationException,is IllegalArgumentException -> "安装包或发布信息校验未通过，可选择可信本地 APK。电视连接保留。"
            is SocketTimeoutException -> "安装包来源超时，可重试或选择本地 APK。电视连接保留。"
            else -> "安装包获取失败，请检查网络与手机空间，或选择本地 APK。电视连接保留。"
        })}
    private data class InstallRecommendation(
        val plan: InstallPlan?,
        val status: ReleaseStatus,
        val version: String? = null,
    )

    private fun recommendedPlan(s:AdbClient,d:DeviceSnapshot,c:TaskExecution,updateOnly:Boolean = false):InstallRecommendation {
        if(dao.pendingDesktopWrites(d.key,d.user).isNotEmpty())throw TaskPreconditionException("存在结果未知的写入，请先核对安装与桌面")
        val revision=dao.item("catalog:revision")?.json?.toLongOrNull() ?: 12L
        val repository=ReleaseRepository(app)
        val known=listOfNotNull(s.packageState("home.quiet.tv",d.user),s.packageState("com.coocaa.quiettv",d.user)).filter{it.installed}
        if(known.size>1)throw TaskPreconditionException("检测到两个 QuietTV 包，请从本地选包并明确升级目标")
        val existing=known.singleOrNull()
        if (updateOnly && existing == null) {
            c.checkActive()
            mutable.update { if (it.device === d) it.copy(installRead = false, installation = null, setup = null, tvGuard = null) else it }
            throw TaskPreconditionException("当前电视未安装 QuietTV，请返回电视页核对安装状态")
        }
        val catalog=fromInstallSource { repository.catalog(revision,c::checkActive) }
        saveDocument("catalog:revision","CATALOG",catalog.revision.toString())
        val installed=existing?.let{installedArtifact(s,it,d,c::checkActive)}
        val decision=catalog.select(d.api,s.supportedAbis(),installed)
        if (updateOnly && decision.status in setOf(ReleaseStatus.CURRENT, ReleaseStatus.NEWER_LOCAL)) {
            return InstallRecommendation(null, decision.status, installed?.versionName)
        }
        val selected=decision.artifact ?: throw TaskPreconditionException(decision.message)
        mutable.update { if (it.device === d) it.copy(selectedRelease = selected) else it }
        val artifact=fromInstallSource {
            val file=repository.download(selected,c::checkActive){n,total->mutable.update{it.copy(phase="正在下载安装包  $n / $total 字节",progress=TransferProgress(n,total))}}
            ApkInspector(app).inspect(file,d.api,"QuietTV ${selected.versionName}").copy(origin="SIGNED_RELEASE",revision=selected.revision).also{
                require(it.packageName==selected.packageName && it.versionCode==selected.code && it.versionName==selected.versionName &&
                    it.signers==selected.signers && it.minimumSdk==selected.minSdk && it.abis.sorted()==selected.abis.sorted() && it.sha256==selected.sha256 && it.bytes==selected.bytes)
            }
        }
        saveDocument("artifact:${artifact.id}","ARTIFACT",artifact.json())
        return InstallRecommendation(buildInstallPlan(s,d,artifact,c::checkActive,InstallPurpose.QUIET_TV), decision.status, installed?.versionName)
    }
    fun prepareRecommended(updateOnly: Boolean = false): Job? {
        val current = mutable.value
        val device = current.device ?: return null
        if (current.busy || current.deviceListBusy || !current.ready || client == null) return null
        val update = if (updateOnly) QuietTvUpdate(device, QuietTvUpdatePhase.Checking,
            current.installation?.takeIf { it.belongsTo(device) }?.versionName) else null
        mutable.update { it.copy(artifact = null, installPlan = null, selectedRelease = null,
            quietTvUpdate = update ?: it.quietTvUpdate) }
        return execute(
            "DOWNLOAD_QUIETTV", if (updateOnly) "检查 QuietTV 更新" else "获取 QuietTV 适配安装包",
            summary = if (updateOnly) "已核对发布清单和当前版本" else "官方签名清单、文件摘要和安装条件已核对  尚未安装",
            work = { s, d, c -> recommendedPlan(s, d, c, updateOnly) },
            apply = { result ->
                mutable.update {
                    val next = if (update == null || it.quietTvUpdate !== update) it.quietTvUpdate else update.copy(
                        version = result.version ?: update.version,
                        phase = when (result.status) {
                            ReleaseStatus.CURRENT -> QuietTvUpdatePhase.Current
                            ReleaseStatus.NEWER_LOCAL -> QuietTvUpdatePhase.AheadOfRelease
                            else -> QuietTvUpdatePhase.Ready
                        },
                    )
                    val plan = result.plan
                    it.copy(quietTvUpdate = next, artifact = plan?.artifact, installPlan = plan,
                        artifactPurpose = plan?.purpose ?: it.artifactPurpose, homeSupported = plan?.homeSupported ?: it.homeSupported)
                }
            },
            settle = update?.let { expected -> { state, _ -> updateFailure(state, expected, QuietTvUpdatePhase.CheckFailed) } },
        )
    }

    fun dismissQuietTvUpdate() {
        mutable.update { if (it.quietTvUpdate?.phase == QuietTvUpdatePhase.Complete) it.copy(quietTvUpdate = null) else it }
    }
    fun prepareHomeInstallation() = execute("PREPARE_HOME","核对并准备安装",summary="首页安装条件已读取  安装与桌面写入仍需确认",
        work={s,d,c->
            val result=readDesktopSetup(s,d,c)
            // Keep the successful read if downloading fails afterwards.
            c.checkActive()
            mutable.update{if(it.device===d)it.copy(setup=result.first,installRead=true,homeSupported=result.second,installPlan=null,artifact=null) else it}
            if(result.first==null && dao.pendingDesktopWrites(d.key,d.user).isEmpty()) recommendedPlan(s,d,c).plan else null
        },apply={plan->if(plan!=null)mutable.update{it.copy(artifact=plan.artifact,artifactPurpose=plan.purpose,installPlan=plan,homeSupported=plan.homeSupported)}})
    fun installPrepared(updateOnly: Boolean = false) {
        val plan = mutable.value.installPlan ?: return
        val update = if (updateOnly) mutable.value.currentQuietTvUpdate?.takeIf { it.phase == QuietTvUpdatePhase.Ready } ?: return else null
        if (!startInstallation(plan, updateOnly) && update != null) {
            mutable.update { updateFailure(it, update, QuietTvUpdatePhase.InstallFailed) }
        }
    }

    fun installPhoneApp(plan: InstallPlan): Boolean =
        mutable.value.phoneAppInstallPlan === plan && startInstallation(plan)

    private fun startInstallation(plan: InstallPlan, updateOnly: Boolean = false): Boolean {
        val current = mutable.value
        if (current.hasPendingDesktopWrite()) {
            mutable.update { it.copy(error = "有结果未知的写入，请先重新核对。不会重复安装。") }
            return false
        }
        if (updateOnly && !plan.isQuietTvUpdate) {
            mutable.update { it.copy(error = "请选择高于当前版本的 QuietTV 安装包") }
            return false
        }
        val device = current.device
        if (device == null || plan.deviceKey != device.key || plan.user != device.user || System.currentTimeMillis() - plan.createdAt > 300000) {
            mutable.update { it.copy(
                error = "安装计划已过期或目标已变化，请重新核对",
                installPlan = it.installPlan.takeUnless { candidate -> candidate === plan },
                phoneAppInstallPlan = it.phoneAppInstallPlan.takeUnless { candidate -> candidate === plan },
            ) }
            return false
        }
        val update = if (updateOnly) current.currentQuietTvUpdate?.takeIf { it.matches(device) }
            ?.copy(phase = QuietTvUpdatePhase.Updating, message = null) ?: return false else null
        if (update != null) {
            if (!current.ready || current.busy || current.deviceListBusy || client == null || !device.uniqueIdentity) return false
            mutable.update { it.copy(quietTvUpdate = update) }
        }
        val openAfterInstall = plan.purpose == InstallPurpose.QUIET_TV && plan.existing?.installed != true
        return execute("INSTALL_APK", "安装并读回应用", write = true, summary = "系统安装成功  包名、版本与签名已读回  未清除旧版数据",
            afterSuccess = if (openAfterInstall) ({ openQuietTv()?.join() }) else null,
            settle = update?.let { expected -> { state, task -> settleQuietTvInstallation(state, expected, task) } },
            work = { s, d, c ->
                val fresh = buildInstallPlan(s, d, plan.artifact, c::checkActive, plan.purpose)
                require(fresh.existing?.json() == plan.existing?.json() && fresh.existingSigners == plan.existingSigners && sameHome(fresh.originalHome,plan.originalHome)) { "安装前状态已变化，请重新确认计划" }
                val artifact = plan.artifact
                saveDocument("install-plan:${c.taskId}", "INSTALL_PLAN", JSONObject().put("purpose",plan.purpose.name).put("deviceKey",d.key).put("user",d.user).put("artifactId",artifact.id).toString())
                c("${artifact.packageName}  ${artifact.sha256}", plan.baseline + "  HOME=" + plan.originalHome.orEmpty(), "versionCode=${artifact.versionCode}  signer=" + artifact.signers.joinToString(","))
                val path = File(artifact.path).inputStream().use { input -> s.stageApk(UUID.randomUUID().toString(), input, artifact.bytes) { n -> c.checkActive(); mutable.update { it.copy(phase = "正在传输安装包  $n / ${artifact.bytes} 字节", progress = TransferProgress(n, artifact.bytes)) } } }
                c.checkActive(); mutable.update { it.copy(phase = "正在读回传输文件", progress = null) }
                require(s.stagedApkHash(path, artifact.bytes) == artifact.sha256) { "电视安装包 SHA-256 读回不一致，停止安装" }
                c.checkActive(); s.assertCurrentUser(d.user)
                mutable.update { it.copy(phase = "正在等待系统安装结果") }; s.installStagedApk(path, d.api, d.user)
                c.checkActive(); mutable.update { it.copy(phase = "正在读回应用身份与版本") }
                val installed = s.packageState(artifact.packageName, d.user) ?: error("安装后无法读取应用")
                val readback = installedArtifact(s, installed, d, c::checkActive)
                require(installed.installed && readback.versionCode == artifact.versionCode && readback.signers == artifact.signers && readback.sha256 == artifact.sha256) { "系统安装返回后，应用身份或版本读回未匹配" }
                if (artifact.origin.startsWith("RECOVERY:")) {
                    val change = dao.item("app-change:${artifact.origin.removePrefix("RECOVERY:")}")?.json?.let(AppChange::parse) ?: error("恢复记录无法读回")
                    saveAppChange(change.copy(status = "RESTORED"))
                }
                if (artifact.packageName in setOf("home.quiet.tv", "com.coocaa.quiettv", "com.ts.launcher")) {
                    c.checkActive(); saveInstallation(InstallationReceipt.observed(d,installed,readback,c.taskId),d)
                    val previous = dao.item("setup:${d.key}")?.json?.let(DesktopSetup::parse)
                    val observed=s.defaultHome(d.user,d.api)
                    val desired=artifact.defaultHome(observed)
                    val original = previous?.takeIf { it.packageName == artifact.packageName }?.originalHome ?: plan.originalHome?.takeUnless { sameHome(it,desired) }
                    val previousHome=previous?.takeIf{it.packageName==artifact.packageName}
                    val setup = previousHome?.refreshed(artifact.versionCode,desired,observed)?.copy(revision=UUID.randomUUID().toString(),
                        configured=previousHome.configured && sameHome(desired,previousHome.desiredHome) && sameHome(observed,desired),checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null)
                        ?: DesktopSetup(d.key,artifact.packageName,artifact.versionCode,UUID.randomUUID().toString(),original,desired,observed,false)
                    saveDocument("setup:${d.key}", "SETUP", setup.json()); setup
                } else null
            }, apply = { setup ->
                if (setup != null) { childClient?.close();childClient=null;settingsClient?.close(); settingsClient = null; personalLiveJob?.cancel(); personalFields.clear(); personalBaseline = null }
                mutable.update { it.copy(setup = setup ?: it.setup, installRead = if (setup != null) true else it.installRead, deviceInfo = if (setup != null) null else it.deviceInfo,
                    installPlan = it.installPlan.takeUnless { candidate -> candidate === plan },
                    phoneAppInstallPlan = it.phoneAppInstallPlan.takeUnless { candidate -> candidate === plan }, appsRead = false,
                    childLink=if(setup!=null)ChildLink(message="QuietTV 已更新，请重新核对儿童模式连接") else it.childLink,personalLink = if (setup != null) PersonalLink(message = "QuietTV 已更新，请重新核对设置服务") else it.personalLink) }
            }) != null
    }
    private fun settleQuietTvInstallation(state: AssistantState, update: QuietTvUpdate, task: TaskEntry?): AssistantState {
        if (state.quietTvUpdate !== update) return state
        val receipt = state.installation?.takeIf { receipt -> state.device?.let { update.matches(it) && receipt.belongsTo(it) } == true }
        val verified = task?.state == "COMPLETED" && receipt != null &&
            task.target == "${receipt.packageName}  ${receipt.sha256}" &&
            task.expected == "versionCode=${receipt.versionCode}  signer=${receipt.signers.joinToString(",")}"
        val next = when {
            verified -> update.copy(phase = QuietTvUpdatePhase.Complete, version = receipt?.versionName, message = null)
            task != null && (task.executionSnapshot().needsReadback || task.state == "COMPLETED" && state.device == null) ->
                update.copy(phase = QuietTvUpdatePhase.Pending, installTaskId = task.id, message = null)
            update.phase == QuietTvUpdatePhase.Reconciling && task == null -> update.copy(phase = QuietTvUpdatePhase.Pending, message = null)
            else -> update.copy(phase = QuietTvUpdatePhase.InstallFailed, message = state.error)
        }
        return state.copy(quietTvUpdate = next)
    }

    fun reconcileQuietTvUpdate() {
        val state = mutable.value
        val update = state.currentQuietTvUpdate?.takeIf { it.phase == QuietTvUpdatePhase.Pending } ?: return
        val target = state.device?.takeIf(update::matches) ?: return
        if (!state.ready || state.busy || state.deviceListBusy || client == null || update.installTaskId == null) return
        val reading = update.copy(phase = QuietTvUpdatePhase.Reconciling)
        mutable.update { it.copy(quietTvUpdate = reading) }
        execute(
            "READ_SETUP", "正在核对更新结果", summary = "已读取当前用户的安装与桌面  未重发未知写入",
            work = { s, d, c -> readDesktopSetup(s, d, c) },
            apply = { (setup, supported) ->
                mutable.update { if (it.device === target) it.copy(setup = setup, homeSupported = supported, installRead = true) else it }
            },
            settle = { current, _ ->
                val recorded = current.records.firstOrNull { it.id == reading.installTaskId }
                settleQuietTvInstallation(current, reading, recorded)
            },
        )
    }

    fun openQuietTv(): Job? {
        val receipt=mutable.value.installation ?: return null
        if(mutable.value.hasPendingDesktopWrite() || !receipt.canOpen)return null
        return execute("OPEN_QUIETTV","打开 QuietTV",write=true,summary="已核对 QuietTV 位于当前用户前台",work={s,d,c->
            val pkg=s.packageState(receipt.packageName,d.user) ?: run {
                c.checkActive();mutable.update{if(it.device===d)it.copy(installation=null) else it}
                throw TaskPreconditionException("QuietTV 已不在当前用户，请重新核对安装")
            }
            val apk=installedArtifact(s,pkg,d,c::checkActive)
            if(!receipt.matches(d,pkg,apk)) { mutable.update{it.copy(installation=null)};throw TaskPreconditionException("QuietTV 身份或启用状态已变化，请重新核对安装") }
            QuietTvIdentity.requireTrusted(apk,ReleaseRepository(app).trustedCatalog(dao.item("catalog:revision")?.json?.toLongOrNull() ?: 12L))
            c.checkActive();s.assertCurrentUser(d.user)
            val next=receipt.copy(launch=LaunchStatus.PENDING,launchTaskId=c.taskId)
            c.checkActive();saveInstallation(next,d)
            c(receipt.component!!,"versionCode=${receipt.versionCode}","sha256=${receipt.sha256}")
            try { s.startApplication(receipt.component,d.user,d.api) }
            catch(e:Exception) { if(e is CancellationException)throw e
                c.checkActive();saveInstallation(next.copy(launch=if(e is OpenRejectedException)LaunchStatus.REFUSED else LaunchStatus.UNCONFIRMED),d);throw e }
            next.copy(launch=LaunchStatus.VERIFIED).also{c.checkActive();saveInstallation(it,d)}
        },apply={receipt->mutable.update{it.copy(installation=receipt)}})
    }
    private fun readDesktopSetup(s:AdbClient,d:DeviceSnapshot,c:TaskExecution):Pair<DesktopSetup?,Boolean> {
        val packages=listOfNotNull(s.packageState("home.quiet.tv",d.user),s.packageState("com.coocaa.quiettv",d.user)).filter{it.installed}
        if(packages.size>1)throw TaskPreconditionException("存在两个 QuietTV 包，请在应用中心分别核对")
        val pkg=packages.singleOrNull()
        val home=s.defaultHome(d.user,d.api)
        val artifact=pkg?.let{installedArtifact(s,it,d,c::checkActive)}
        val receipt = if(pkg != null && artifact != null) {
            try { QuietTvIdentity.requireTrusted(artifact,ReleaseRepository(app).trustedCatalog(dao.item("catalog:revision")?.json?.toLongOrNull() ?: 12L)) }
            catch(e:IllegalArgumentException) { mutable.update{if(it.device===d)it.copy(installation=null) else it};throw TaskPreconditionException(e.message.orEmpty()) }
            val old=dao.item("installation:${d.key}")?.json?.let(InstallationReceipt::parse)
            // APK identity proves installation, never the foreground of a previous launch.
            (old?.takeIf{it.matches(d,pkg,artifact)}?.copy(readAt=System.currentTimeMillis(),launch=LaunchStatus.NOT_REQUESTED,launchTaskId=-1)
                ?: InstallationReceipt.observed(d,pkg,artifact)).also{c.checkActive();saveInstallation(it,d)}
        } else null
        mutable.update{if(it.device===d)it.copy(installation=receipt) else it}
        val previous=dao.item("setup:${d.key}")?.json?.let(DesktopSetup::parse)
        var setup=artifact?.let{
            val desired=it.defaultHome(home)
            if(previous?.packageName==it.packageName) previous.refreshed(it.versionCode,desired,home)
            else DesktopSetup(d.key,it.packageName,it.versionCode,UUID.randomUUID().toString(),home?.takeUnless{h->sameHome(h,desired)},desired,home,false)
        }
        if(pkg!=null && pkg.enabled !in 0..1)setup=setup?.copy(configured=false,checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null)
        setup?.let{saveDocument("setup:${d.key}","SETUP",it.json())}
        val recovery=dao.item("home-recovery:${d.key}")?.json?.let(DesktopSetup::parse)
        for(task in dao.pendingDesktopWrites(d.key,d.user)) {
            c.checkActive()
            if(task.kind in setOf("TAKEOVER_HOME","RESTORE_TAKEOVER"))continue
            if(task.kind=="OPEN_QUIETTV") {
                if(receipt!=null && task.target==receipt.component && task.expected=="sha256=${receipt.sha256}") {
                    val shown=receipt.canOpen && s.foregroundMatches(task.target,d.user,d.api)
                    c.checkActive();saveInstallation(receipt.copy(launch=if(shown)LaunchStatus.VERIFIED else LaunchStatus.UNCONFIRMED,launchTaskId=task.id),d)
                    dao.updateTask(task.id,if(shown)"COMPLETED" else "FAILED",if(shown)"当前前台已核对  未重发打开" else "当前未核对到前台  安装保留  未重发打开",true,d.key,System.currentTimeMillis())
                } else dao.updateTask(task.id,"FAILED","当前安装身份已变化或不存在  无法确认原打开结果  未重发打开",true,d.key,System.currentTimeMillis())
                continue
            }
            var unchanged=false
            val matched=if(task.kind=="INSTALL_APK") {
                val parts=task.target.split("  ")
                if(parts.size!=2 || !parts[1].matches(Regex("[a-f0-9]{64}"))) false else {
                    val current=s.packageState(parts[0],d.user)
                    val actual=if(current?.installed==true) if(artifact?.packageName==parts[0])artifact else installedArtifact(s,current,d,c::checkActive) else null
                    val baseline=task.baseline.substringBefore("  HOME=")
                    unchanged=if(baseline=="当前用户未安装此应用") current?.installed!=true
                        else current?.json()==baseline && actual!=null && task.expected.substringAfter("  signer=","")==actual.signers.joinToString(",")
                    actual!=null && actual.sha256==parts[1] && task.expected=="versionCode=${actual.versionCode}  signer="+actual.signers.joinToString(",")
                }
            } else {
                val source=recovery?.takeIf{it.deviceKey==d.key && it.recoveryTaskId>=0}
                val change=source?.let{dao.task(it.recoveryTaskId)}
                var validSource=change?.let{it.sent && it.kind=="CONFIGURE_HOME" && it.deviceKey==d.key && it.androidUser==d.user && sameHome(it.target,source.desiredHome)}==true
                if(validSource && source!=null) {
                    val original=source.originalHome?.let{s.packageState(it.substringBefore('/'),d.user)}
                    validSource=original!=null && original.installed && original.enabled in 0..1 && original.json()==source.originalHomeState &&
                        source.originalHomeSigners.isNotEmpty() && installedArtifact(s,original,d,c::checkActive,identityOnly=true).signers==source.originalHomeSigners
                }
                val settingHome=task.kind=="CONFIGURE_HOME" && task.id==source?.recoveryTaskId && sameHome(task.target,source.desiredHome)
                val restoringHome=sameHome(task.target,source?.originalHome) && matchesHomeReceipt(task.baseline,source?.desiredHome)
                val validTarget=validSource && (settingHome || restoringHome)
                unchanged=validTarget && matchesHomeReceipt(task.baseline,home)
                val match=validTarget && matchesHomeReceipt(task.expected,home) && sameHome(task.target,home)
                if(match && source!=null && setup?.packageName==source.packageName) {
                    setup=setup?.copy(
                        originalHome=source.originalHome,originalHomeState=source.originalHomeState,originalHomeSigners=source.originalHomeSigners,
                        recoveryTaskId=source.recoveryTaskId,configured=settingHome,checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null)
                }
                match
            }
            if(matched || unchanged)dao.updateTask(task.id,if(matched) "COMPLETED" else "FAILED",
                if(matched) "重新读取后与本次目标完全匹配  未重发操作  实际使用仍需验证" else "重新读取后与变更前一致  未达到目标  未重发操作",true,d.key,System.currentTimeMillis())
        }
        val journal=reconcileDesktop(s,d,c)
        if(journal!=null && journal.status !in setOf("NOT_SENT","BASELINE","RESTORED") && setup!=null) {
            val applied=journal.status=="APPLIED"
            val route=if(applied) "original_disable" else "standard_home"
            if(setup.configured!=applied || setup.route!=route) setup=setup.copy(configured=applied,route=route,
                revision=UUID.randomUUID().toString(),checks=List(4){UsageCheck()},coldBoot=UsageCheck(),bootEvidence=null)
        }
        mutable.update{if(it.device===d)it.copy(desktopJournal=journal,desktopPlans=emptyList()) else it}
        setup?.let{saveDocument("setup:${d.key}","SETUP",it.json())}
        val guardStatus = pkg?.let { p ->
            runCatching {
                val guard = s.inspectHomeGuard(p.packageName, d.user, d.api)
                val maintenance = if (guard != null) s.inspectMaintenance(p.packageName, d.user, d.api) else null
                guard?.let { TvGuardStatus.parse(p.packageName, it, maintenance) }
            }.getOrNull()
        }
        mutable.update { if (it.device === d) it.copy(tvGuard = guardStatus) else it }
        return setup to (home!=null && (setup==null || setup.desiredHome!=null) && s.canSetHome(d.api))
    }
    fun readInstallation() = execute("READ_SETUP","核对安装与桌面状态",summary="已读取当前用户的安装与桌面  未重发未知写入",
        work={s,d,c->readDesktopSetup(s,d,c)},apply={ (setup,supported)->mutable.update{it.copy(setup=setup,homeSupported=supported,installRead=true)} })
    fun configureDesktop(setDefault: Boolean) {
        if(mutable.value.hasPendingDesktopWrite()){mutable.update{it.copy(error="请先核对结果未知的安装或桌面变更")};return}
        val setup = mutable.value.setup ?: return
        execute("CONFIGURE_HOME", "保存 QuietTV 桌面配置", write = setDefault || setup.desiredHome != null && sameHome(setup.observedHome,setup.desiredHome), summary = "桌面配置与默认值已读回  实体操作效果仍需逐项验证",
            work = { s, d, c ->
                require(desktopJournal(d.key)?.status !in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN")) { "请先通过专项记录恢复原桌面" }
                require(setup.deviceKey == d.key && s.packageState(setup.packageName, d.user)?.let { it.installed && it.versionCode == setup.versionCode } == true) { "QuietTV 安装状态已变化，请重新核对" }
                val before = s.defaultHome(d.user, d.api)
                var originalHome = setup.originalHome
                var originalState = setup.originalHomeState
                var originalSigners = setup.originalHomeSigners
                if (!setDefault && before != null && sameHome(before,setup.desiredHome)) {
                    val recorded = dao.item("home-recovery:${d.key}")?.json?.let(DesktopSetup::parse) ?: error("没有此手机已发出的默认桌面变更记录")
                    requireHomeChangeSource(recorded, d)
                    val original = verifyOriginalHome(s, d, recorded, c)
                    require(s.canSetHome(d.api)) { "原桌面恢复路线尚未核对" }
                    c(original, "HOME=$before", "HOME=$original")
                    s.setHome(original, d.user); c.checkActive()
                    require(sameHome(s.defaultHome(d.user, d.api),original)) { "取消默认桌面后读回未匹配" }
                }
                if (setDefault) {
                    val issue=defaultHomeIssue(before,setup.desiredHome,sameHome(before,setup.desiredHome) || s.canSetHome(d.api))
                    if(issue!=null)throw TaskPreconditionException(issue)
                    require(before!=null && setup.desiredHome!=null)
                    if (!sameHome(before,setup.desiredHome)) {
                        val originalPackage = s.packageState(before.substringBefore('/'), d.user) ?: error("原桌面应用身份无法核对")
                        require(originalPackage.installed && originalPackage.enabled in 0..1) { "原默认桌面当前不可用" }
                        val originalArchive = installedArtifact(s, originalPackage, d, c::checkActive, identityOnly = true)
                        originalHome = before; originalState = originalPackage.json(); originalSigners = originalArchive.signers
                        val baseline = setup.copy(originalHome = before, originalHomeState = originalState, originalHomeSigners = originalSigners, observedHome = before, recoveryTaskId = c.taskId)
                        saveDocument("home-recovery:${d.key}", "HOME_RECOVERY", baseline.json())
                        c(setup.desiredHome, "HOME=$before", "HOME=${setup.desiredHome}")
                        s.setHome(setup.desiredHome, d.user); c.checkActive()
                    }
                    require(sameHome(s.defaultHome(d.user, d.api),setup.desiredHome)) { "默认桌面读回未匹配，结果待核对" }
                }
                val home = s.defaultHome(d.user, d.api)
                val changed = !setup.configured || !sameHome(setup.observedHome,home)
                val next = setup.copy(configured = true, originalHome = originalHome, originalHomeState = originalState, originalHomeSigners = originalSigners, observedHome = home, revision = if (changed) UUID.randomUUID().toString() else setup.revision, checks = if (changed) List(4) { UsageCheck() } else setup.checks, coldBoot = if(changed) UsageCheck() else setup.coldBoot, bootEvidence = if(changed) null else setup.bootEvidence,
                    recoveryTaskId = if (setDefault && !sameHome(before,setup.desiredHome)) c.taskId else setup.recoveryTaskId)
                saveDocument("setup:${d.key}", "SETUP", next.json()); next
            }, apply = { setup -> mutable.update { it.copy(setup = setup) } })
    }
    private fun requireHomeChangeSource(baseline: DesktopSetup, device: DeviceSnapshot) {
        val task = dao.task(baseline.recoveryTaskId)
        require(task != null && task.sent && task.writeOperation && task.kind == "CONFIGURE_HOME" && task.deviceKey == device.key && task.androidUser == device.user && sameHome(task.target,baseline.desiredHome)) { "缺少已发送的匹配桌面变更记录，停止恢复" }
    }
    private fun verifyOriginalHome(session: AdbClient, device: DeviceSnapshot, baseline: DesktopSetup, controls: TaskExecution): String {
        val original = baseline.originalHome?.takeUnless { sameHome(it,baseline.desiredHome) } ?: error("没有改变前的其他桌面记录，停止恢复")
        require(baseline.originalHomeState != null && baseline.originalHomeSigners.isNotEmpty()) { "原桌面包身份记录不足，请在电视系统设置中手动选择桌面" }
        val pkg = session.packageState(original.substringBefore('/'), device.user) ?: error("原桌面应用已不存在")
        require(pkg.installed && pkg.enabled in 0..1 && pkg.json() == baseline.originalHomeState) { "原桌面的版本或用户状态与记录不同，停止恢复" }
        require(installedArtifact(session, pkg, device, controls::checkActive, identityOnly = true).signers == baseline.originalHomeSigners) { "原桌面签名与记录不同，停止恢复" }
        return original
    }
    fun recordUsageCheck(index: Int, value: String) {
        if (index !in 0..3 || value !in setOf("PENDING", "PASS", "FAIL") || mutable.value.busy) return
        viewModelScope.launch { observationLock.withLock {
            val setup = mutable.value.setup ?: return@withLock
            if (!setup.configured || mutable.value.device?.key != setup.deviceKey || mutable.value.busy || mutable.value.hasPendingDesktopWrite()) return@withLock
            val next = setup.copy(checks = setup.checks.toMutableList().apply { set(index, UsageCheck(value, System.currentTimeMillis())) })
            try {
                withContext(Dispatchers.IO) { saveDocument("setup:${next.deviceKey}", "SETUP", next.json()) }
                if (mutable.value.setup?.revision == next.revision && mutable.value.device?.key == next.deviceKey) mutable.update { it.copy(setup = next) }
            } catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = "观察结果未能保存，请重试") } }
        } }
    }
    fun recordColdBootCheck(value: String) {
        if(value !in setOf("PENDING","PASS","FAIL") || mutable.value.busy)return
        viewModelScope.launch { observationLock.withLock {
            val setup=mutable.value.setup ?: return@withLock
            if(!setup.configured || mutable.value.device?.key!=setup.deviceKey || mutable.value.hasPendingDesktopWrite())return@withLock
            val next=setup.copy(coldBoot=UsageCheck(value,System.currentTimeMillis()))
            try {
                withContext(Dispatchers.IO){saveDocument("setup:${next.deviceKey}","SETUP",next.json())}
                mutable.update{if(it.device?.key==next.deviceKey && it.setup?.revision==next.revision)it.copy(setup=next) else it}
            } catch(e:Exception){if(e is CancellationException)throw e;mutable.update{it.copy(error="冷启动观察记录未能保存，请重试")}}
        } }
    }
    fun readBootEvidence() = execute("READ_BOOT_EVIDENCE","读取开机与前台状态",summary="已保存当前开机样本  不代表冷启动或首个可操作桌面已通过",
        work={s,d,c->
            val setup=dao.item("setup:${d.key}")?.json?.let(DesktopSetup::parse) ?: throw TaskPreconditionException("请先核对安装与配置")
            c.checkActive();val sample=s.bootSample(d.user);val home=s.defaultHome(d.user,d.api)
            val observed=setup.withObservedHome(home)
            val evidence=BootEvidence(sample.first,sample.second,sample.third,home,d.key,d.user,observed.revision,System.currentTimeMillis(),setup.bootEvidence?.bootId)
            val next=observed.copy(bootEvidence=evidence);saveDocument("setup:${d.key}","SETUP",next.json());next
        },apply={setup->mutable.update{it.copy(setup=setup)}})
    fun restoreDesktop() = execute("RESTORE_HOME", "恢复原桌面", write = true, summary = "原默认桌面已恢复并读回  QuietTV 与其他配置保留",
        work = { s, d, c ->
            require(desktopJournal(d.key)?.status !in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN")) { "请先通过专项接管记录恢复原启用状态" }
            if(dao.pendingDesktopWrites(d.key,d.user).isNotEmpty())throw TaskPreconditionException("请先核对结果未知的桌面变更，再决定恢复")
            val baseline = dao.item("home-recovery:${d.key}")?.json?.let(DesktopSetup::parse) ?: error("没有匹配此设备与固件的原桌面记录")
            requireHomeChangeSource(baseline, d)
            val original = verifyOriginalHome(s, d, baseline, c)
            require(baseline.desiredHome != null && sameHome(s.defaultHome(d.user, d.api),baseline.desiredHome)) { "现场默认桌面与本次变更结果不同，请重新核对" }
            c(original, "HOME=${baseline.desiredHome}", "HOME=$original")
            s.setHome(original, d.user); c.checkActive()
            require(sameHome(s.defaultHome(d.user, d.api),original)) { "恢复默认桌面后读回未匹配" }
            val next = baseline.copy(configured = false, observedHome = original, revision = UUID.randomUUID().toString(), checks = List(4) { UsageCheck() }, coldBoot=UsageCheck(), bootEvidence=null)
            saveDocument("setup:${d.key}", "SETUP", next.json()); next
        }, apply = { setup -> mutable.update { it.copy(setup = setup) } })
    fun readDeviceInfo() = execute("READ_DEVICE_INFO", "读取设备信息", summary = "已读取存储和当前用户的 QuietTV 状态  未修改应用状态",
        work = { s, d, _ -> DeviceInfo(s.storageSpace(), listOfNotNull(s.packageState("home.quiet.tv", d.user), s.packageState("com.coocaa.quiettv", d.user)).filter { it.installed }, System.currentTimeMillis(), s.displayInfo(), if (!mutable.value.remoteConnected) s.activeMac(d.endpoint.host) else null) },
        apply = { info -> mutable.update { it.copy(deviceInfo = info) } })
    suspend fun loadAppListCache() {
        val initial = mutable.value
        val key = initial.outcomeDeviceKey ?: return
        val user = initial.outcomeUser ?: return
        if (initial.cachedAppList != null || initial.device?.uniqueIdentity == false) return
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                dao.item(AppListSnapshot.storageKey(key, user))?.takeIf { it.kind == AppListSnapshot.KIND }
                    ?.let { AppListSnapshot.parse(it.json) }?.takeIf { it.matches(key, user) }
            }.getOrNull()
        } ?: return
        mutable.update {
            if (it.outcomeDeviceKey == key && it.outcomeUser == user && it.cachedAppList == null) {
                it.copy(appListSnapshot = cached)
            } else it
        }
    }

    private fun saveAppList(device: DeviceSnapshot, apps: List<ListedApp>): AppListSnapshot? {
        if (!device.uniqueIdentity) return null
        val snapshot = AppListSnapshot(device.key, device.user, System.currentTimeMillis(), apps)
        runCatching {
            val raw = snapshot.json().let { rich ->
                if (rich.toByteArray().size <= 900_000) rich else snapshot.json(includeIcons = false)
            }
            if (raw.toByteArray().size <= 900_000) {
                saveDocument(AppListSnapshot.storageKey(device.key, device.user), AppListSnapshot.KIND, raw)
            }
        }
        return snapshot
    }

    fun readApps(refreshOutcomes: Boolean = true) = execute("LIST_APPS", "读取当前用户应用", write = mutable.value.device?.uniqueIdentity == true,
        summary = "当前用户的应用信息已读取  未修改应用状态",
        work = { session, device, controls ->
            mutable.update { if (it.device === device) it.copy(appsMessage = null) else it }
            val basic = (session.listPackages(device.user, system = false).map { ListedApp(it, false) } +
                session.listPackages(device.user, system = true).map { ListedApp(it, true) }).distinctBy { it.packageName }.sortedBy { it.packageName }
            controls.checkActive()
            mutable.update {
                if (it.device === device && !it.appsRead && it.visibleApps.isEmpty()) {
                    it.copy(apps = basic, appsMessage = "已读取应用列表，正在补充名称和图标")
                } else it
            }
            val result=if (!device.uniqueIdentity) basic to "缺少稳定设备标识，保持只读包名列表" else try {
                val helper = app.assets.open("package-query.jar").use { it.readBytes() }
                val metadata = session.packageMetadata(helper, device.user, controls::invoke).associateBy { it.packageName }
                if (metadata.keys != basic.map { it.packageName }.toSet() || basic.any { metadata[it.packageName]?.system != it.system })
                    basic to "应用列表在读取期间变化，请重新读取后核对" else
                    basic.map { entry -> val m = metadata.getValue(entry.packageName)
                        entry.copy(label = m.label, enabled = m.enabled, bytes = m.bytes, versionName = m.versionName, versionCode = m.versionCode, icon = m.icon)
                    } to null
            } catch (unavailable: MetadataUnavailableException) { basic to unavailable.message }
            val functions=dao.item("retained-functions:${device.key}")?.json?.let { raw->val list=JSONObject(raw).getJSONArray("functions")
                (0 until list.length()).map{RetainedFunction.valueOf(list.getString(it))}.toSet() } ?: RetainedFunction.entries.toSet()
            if (refreshOutcomes && device.uniqueIdentity) outcomeStore.refresh(session, device, controls::checkActive)
            controls.checkActive()
            AppsReadResult(result.first, result.second, ruleCatalog().profile(device), functions, saveAppList(device, result.first))
        }, apply = { result -> mutable.update {
            it.copy(apps = result.apps, appsRead = true, appsMessage = result.message,
                recommendationProfile = result.profile, retainedFunctions = result.retained,
                appListSnapshot = result.snapshot ?: it.appListSnapshot)
        } })
    fun retainFunction(function: RetainedFunction, retained: Boolean) {
        val before=mutable.value;val device=before.device ?: return
        if(before.busy)return
        val functions=if(retained)before.retainedFunctions+function else before.retainedFunctions-function
        mutable.update{it.copy(retainedFunctions=functions)}
        viewModelScope.launch { try { recommendationLock.withLock { withContext(Dispatchers.IO){saveDocument("retained-functions:${device.key}","RETAINED_FUNCTIONS",JSONObject().put("functions",JSONArray(functions.map{it.name})).toString())} } }
            catch(e:Exception){if(e is CancellationException)throw e;mutable.update{if(it.device===device)it.copy(error="保留功能偏好未能保存，请重试") else it}} }
    }
    private fun <T> execute(kind: String, title: String, write: Boolean = false,
        summary: String, afterSuccess: (suspend () -> Unit)? = null,
        settle: ((AssistantState, TaskEntry?) -> AssistantState)? = null,
        work: (AdbClient, DeviceSnapshot, TaskExecution) -> T, apply: (T) -> Unit = {}): Job? {
        val device = mutable.value.device ?: return null
        val session = client ?: return null
        val agent = mutable.value.ai.session?.takeIf{it.stage==AgentPhase.WAITING_ACTION && it.waitRevision==mutable.value.operationRevision && it.deviceKey==device.key && it.user==device.user && it.acceptsNative(kind)}
        if (mutable.value.busy || !mutable.value.ready) return null
        if (write && !device.uniqueIdentity) { mutable.update { it.copy(error = "设备缺少唯一标识，保持只读") }; return null }
        mutable.update { it.copy(operationRevision = it.operationRevision + 1, busy = true, error = null, feedback = null, phase = title, activeTask = kind, progress = null) }
        operation = viewModelScope.launch {
            var id: Long? = null
            var sent = false
            var finished = false
            var foreground: ForegroundTransfer? = null
            try {
                if (kind in setOf("PUSH_FILE", "PULL_FILE", "INSTALL_APK", "DOWNLOAD_QUIETTV", "SCREENSHOT", "READ_SETUP", "PREPARE_HOME", "PREPARE_INSTALL", "EXPORT_APK", "READ_APP", "PACKAGE_ACTION", "INSPECT_HOME_ROUTES", "TAKEOVER_HOME", "RESTORE_TAKEOVER", "READ_REMOTE_APK", "BIND_REMOTE", "REVOKE_REMOTE", "CHECK_REMOTE", "BIND_SETTINGS", "READ_SETTINGS_SERVICE", "LOAD_PERSONAL_PREVIEW", "APPLY_PERSONAL")) foreground = beginForeground(title)
                val value = withContext(Dispatchers.IO) {
                    val task=TaskEntry().apply {
                        this.kind = kind; this.title = title; deviceKey = device.key; writeOperation = write; androidUser = device.user
                        createdAt = System.currentTimeMillis(); updatedAt = createdAt
                    }
                    id = dao.insertTask(task);task.id=id!!
                    if(agent!=null)agentStoreLock.withLock {
                        val latest=mutable.value.ai.session?.takeIf{it.id==agent.id} ?: return@withLock
                        val waiting=latest.claimNative(task,agent.pending?.id ?: return@withLock,agent.waitRevision) ?: return@withLock
                        persistAgent(waiting)
                        // A pause during the IO write must not be replaced by the earlier waiting phase.
                        mutable.update{state ->
                            val current=state.ai.session?.takeIf{it.id==agent.id}
                            val accepted=current?.claimNative(task,agent.pending.id,agent.waitRevision)
                            if(accepted!=null)state.copy(ai=state.ai.copy(session=accepted)) else state
                        }
                    }
                    session.assertCurrentUser(device.user)
                    if(write && kind in setOf("INSTALL_APK","CONFIGURE_HOME","RESTORE_HOME","TAKEOVER_HOME","RESTORE_TAKEOVER","OPEN_QUIETTV") && dao.pendingDesktopWrites(device.key,device.user).isNotEmpty())
                        throw TaskPreconditionException("有结果未知的安装或桌面写入，请先重新核对，不会重复发送")
                    dao.updateTask(id!!, "READING", "已核对当前用户，正在执行请求", false, device.key, System.currentTimeMillis())
                    val controls = TaskExecution(coroutineContext, id!!) { target, baseline, expected ->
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
                if (afterSuccess == null) mutable.update { it.copy(busy = false, feedback = summary, phase = "已连接", activeTask = null, progress = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                var message = errorMessage(e)
                val confirmedNoChange = e is CommandRejectedException && kind in setOf("OPEN_SETTINGS", "READ_POWER") || e is SettingsConflict || e is SettingsRejected || e is InstallRejectedException || e is OpenRejectedException || e is InstallUserUnavailableException
                withContext(NonCancellable + Dispatchers.IO) { id?.let {
                    val target = dao.task(it)?.target.orEmpty()
                    val media = if (target.startsWith("settings-request:")) dao.item("settings-request:${target.removePrefix("settings-request:")}")?.json?.let { raw -> JSONObject(raw).optInt("mediaCommitted", 0) } ?: 0 else 0
                    if (media > 0) message = "已确认 $media 个素材加入电视资料库  $message"
                    dao.updateTask(it, TaskState.failed(sent, confirmedNoChange, media).name, message, sent, device.key, System.currentTimeMillis())
                }; finished = true }
                if ((e is TaskPreconditionException || e is InstallSourceException) && !sent) {
                    if (client === session) mutable.update { it.copy(busy = false, error = message, phase = "已连接", activeTask = null, progress = null,
                        personalLink = if (kind == "READ_SETTINGS_SERVICE") it.personalLink.copy(status = "UNBOUND", loaded = false, message = message) else it.personalLink) }
                } else if (kind == "LIST_FILES" && e is DirectoryAccessException || kind == "SCREENSHOT" && e is CaptureUnavailableException) {
                    if (client === session) mutable.update { it.copy(busy = false, error = message, phase = "已连接", activeTask = null, progress = null) }
                } else if (e is InstallRejectedException || e is OpenRejectedException || e is InstallUserUnavailableException || e is ForegroundUnconfirmedException && kind=="OPEN_QUIETTV") {
                    if(client===session)mutable.update{it.copy(busy=false,error=message,phase="已连接",activeTask=null,progress=null)}
                } else if (confirmedNoChange) {
                    if (client === session) mutable.update { it.copy(busy = false, error = message, phase = "已连接", activeTask = null, progress = null,
                        personalLink = it.personalLink.copy(status = if (e is SettingsConflict) "CONFLICT" else "REJECTED", loaded = false, snapshot = (e as? SettingsConflict)?.snapshot ?: it.personalLink.snapshot, message = message)) }
                } else {
                    val checkConnection = kind in readsWithConnectionProbe && (!sent || kind == "LIST_APPS") && client === session
                    val stillConnected = checkConnection && withContext(Dispatchers.IO) {
                        session.probeCurrentUser(device.user)
                    }
                    if (client === session && stillConnected) {
                        mutable.update { it.copy(busy = false, error = message, phase = "已连接", activeTask = null, progress = null,
                            appsMessage = if (kind == "LIST_APPS") "应用列表刷新未完成，$message" else it.appsMessage) }
                    } else {
                        val autoReconnect = checkConnection && !sent && !mutable.value.remoteConnected
                        val tls = session.tlsNegotiated
                        session.close()
                        if (client === session) {
                            childClient?.close(); childClient = null
                            settingsClient?.close(); settingsClient = null
                            tvBridgeClient = null
                            bridgeImageCache.evictAll()
                            personalLiveJob?.cancel()
                            client = null
                            mutable.update { it.copy(busy = false, device = null, deviceInfo = null,
                                desktopPlans = emptyList(), desktopJournal = null, desktopService = null,
                                recommendationProfile = null, retainedFunctions = RetainedFunction.entries.toSet(),
                                apps = emptyList(), appsRead = false, appsMessage = null, appDetails = null,
                                tvBridge = TvBridgeState(), remoteConnected = false, remoteCheckedAt = 0,
                                error = message, phase = "连接需重新核对",
                                connectionStatus = disconnectedStatus(intentional = false, unconfirmedWrite = sent),
                                capture = null, activeTask = null, progress = null,
                                childLink = it.childLink.copy(frame = null, message = "连接已中断，请重连后核对原请求"),
                                personalLink = it.personalLink.copy(status = "OFFLINE", loaded = false, message = "连接中断，设置结果需重新核对")) }
                            if (autoReconnect) reconnectAuthorizedLan(device, tls)
                        }
                    }
                }
                return@launch
            } finally {
                endForeground(foreground)
                withContext(NonCancellable + Dispatchers.IO) {
                    if (!finished) id?.let { dao.updateTask(it, TaskState.interrupted(write, sent).name, if (sent) "操作已发出  结果待核对  不自动重发" else "任务已中断  未发送写入", sent, device.key, System.currentTimeMillis()) }
                    val records = dao.tasks(); val changes = outcomeStore.records();val pending=dao.pendingDesktopWrites(device.key,device.user)
                    val target = mutable.value.let { it.outcomeDeviceKey to it.outcomeUser }
                    val evidence = target.first?.let { key -> target.second?.let { user -> outcomeStore.load(key, user) } }
                    val performance = target.first?.let { key -> target.second?.let { user -> performanceStore.load(key,user) } }
                    mutable.update {
                        val snapshot = it.copy(records = records,pendingDesktopTasks=if(it.device==null || it.device.key==device.key)pending else it.pendingDesktopTasks,
                        appChanges = changes.changes, appChangesIncomplete = changes.incomplete,
                        appOutcomeEvidence = if (it.outcomeDeviceKey == target.first && it.outcomeUser == target.second) evidence else it.appOutcomeEvidence,
                        performanceReport = if (it.outcomeDeviceKey == target.first && it.outcomeUser == target.second) performance else it.performanceReport,
                        performanceProgress = if(kind=="MEASURE_PERFORMANCE" && it.performanceProgress?.reportId==performance?.id) null else it.performanceProgress,
                        connectionStatus = if (sent && !finished && it.device == null && it.connectionStatus in setOf(ConnectionStatus.Disconnected, ConnectionStatus.Interrupted)) ConnectionStatus.Pending else it.connectionStatus)
                        settle?.invoke(snapshot, records.firstOrNull { task -> task.id == id }) ?: snapshot
                    }
                }
                if(agent!=null && id!=null)viewModelScope.launch { finishAgentNative(agent,id!!) }
            }
            if (afterSuccess != null) {
                ensureActive()
                if (client === session && mutable.value.device === device) {
                    mutable.update { it.copy(busy = false, feedback = summary, phase = "已连接", activeTask = null, progress = null) }
                    afterSuccess()
                }
            }
        }
        return operation
    }
    private suspend fun finishAgentNative(before:AgentSession,taskId:Long) {
        val epoch=agentEpoch
        val task=withContext(Dispatchers.IO){dao.task(taskId)} ?: return
        var consumed:AgentSession?=null
        var wasWaiting=false
        agentStoreLock.withLock {
            val current=mutable.value.ai.session ?: return@withLock
            if(current.id!=before.id || current.pending?.id!=before.pending?.id || current.nativeTaskId!=taskId)return@withLock
            val snapshot=mutable.value
            val result=JSONObject().put("status",task.state).put("sent",task.sent).put("taskId",task.id).put("action",task.title).put("detail",task.detail.take(1000))
                .put("nextAction",task.executionSnapshot().nextAction)
                .put("observedHome",snapshot.setup?.takeIf{it.deviceKey==current.deviceKey}?.observedHome)
                .put("application",snapshot.appDetails?.takeIf{it.deviceKey==current.deviceKey && it.user==current.user && it.state.packageName==current.appPackage}?.let{JSONObject().put("enabled",it.state.enabled).put("installed",it.state.installed)})
                .put("message","仅记录本步骤回执，实际使用观察仍需用户验证")
            val next=current.completeNative(task,result)?.copy(updatedAt=System.currentTimeMillis()) ?: return@withLock
            require(next.json().length<=200000)
            withContext(Dispatchers.IO){persistAgent(next)}
            mutable.update { if(it.ai.session?.id==current.id && it.ai.session.pending?.id==current.pending?.id && it.ai.session.nativeTaskId==taskId)
                it.copy(ai=it.ai.copy(session=next,message=next.message)) else it }
            consumed=next;wasWaiting=current.stage==AgentPhase.WAITING_NATIVE
        }
        val next=consumed ?: return
        val s=mutable.value
        if(epoch==agentEpoch && s.ai.session===next && task.state==TaskState.COMPLETED.name && task.kind!="OPEN_HOME_SETTINGS" && wasWaiting && s.device?.key==next.deviceKey && s.device.user==next.user &&
            s.operationRevision==before.waitRevision+1 && !s.busy && !s.ai.busy && next.canResume(s.device.key,s.device.user,s.ai.config?.json(),s.appDetails?.state?.packageName,s.appDetails?.state?.versionCode)) runAgent(next)
    }
    fun readFiles(path: String = mutable.value.fileDirectory) {
        runCatching { RemotePaths.directory(path) }.onFailure { mutable.update { s -> s.copy(error = "电视目录路径无效") }; return }
        execute("LIST_FILES", "读取电视目录", summary = "已读取电视目录 $path  未修改文件",
            work = { session, device, _ -> require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }; session.listDirectory(path) },
            apply = { result -> mutable.update { it.copy(files = result, filesRead = true, fileDirectory = path) } })
    }
    fun checkConnection() = execute("CHECK_CONNECTION", "检查管理连接", summary = "握手后的设备身份与当前用户已重新读回  未修改电视",
        work = { session, device, _ -> session.inspect(device.endpoint).also { require(it.key == device.key) { "当前会话的设备身份已变化，请重新连接核对" } } },
        apply = { device -> mutable.update { it.copy(device = device) } })
    fun readPower() = execute("READ_POWER", "读取电源状态", summary = "已查询电视电源",
        work = { session, _, _ -> session.screenPower() }, apply = { power -> mutable.update { it.copy(screenPower = power) } })

    fun togglePower() {
        val before = mutable.value.currentPower ?: return
        if (before.actionable) sendPower(if (before == ScreenPower.Awake) PowerCommand.Sleep else PowerCommand.Wake, before)
    }

    fun sendPower(command: PowerCommand, expected: ScreenPower? = null) = execute("TV_POWER", command.label,
        write = true, summary = "电源指令已发送，实际状态以读回或现场为准", work = { session, device, sent ->
            val before = session.screenPower()
            if (expected != null && before != expected) throw TaskPreconditionException("电源状态已变化，请重新读取")
            if ((command == PowerCommand.Sleep && before == ScreenPower.Asleep) ||
                (command == PowerCommand.Wake && before == ScreenPower.Awake)) return@execute before
            if (device.api < 20 && !before.actionable && command in setOf(PowerCommand.Sleep, PowerCommand.Wake))
                throw TaskPreconditionException("旧系统需先核对亮屏状态")
            sent(command.name, before.label, command.label)
            session.power(command, before, device.api)
            if (command == PowerCommand.Sleep || command == PowerCommand.Wake) session.screenPower() else ScreenPower.Unknown
        }, apply = { after -> mutable.update { it.copy(screenPower = after) } })

    fun canWakeSelected(): Boolean = mutable.value.selectedDevice?.let { wakeMac(it) != null } == true

    private fun wakeMac(target: DeviceEntry): String? {
        val saved = app.getSharedPreferences("television-wake", 0)
            .getString("${target.identityKey}:${target.androidUser}", null) ?: return null
        return saved.substringAfter('|').takeIf { saved.substringBefore('|') == target.host && NetworkWake.validMac(it) }
    }

    fun wakeSelected() {
        val target = mutable.value.selectedDevice ?: return
        if (mutable.value.busy || mutable.value.deviceListBusy) return
        val mac = wakeMac(target) ?: return
        mutable.update { it.copy(deviceListBusy = true, error = null, feedback = null) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { NetworkWake.send(app, target.host, mac) }
                mutable.update { it.copy(feedback = "已发送网络唤醒包，请重新连接核对") }
            } catch (error: Exception) { mutable.update { it.copy(error = error.message ?: "网络唤醒未发送") } }
            finally { mutable.update { it.copy(deviceListBusy = false) } }
        }
    }

    fun setScreenTimeout(minutes: Int) = execute("SCREEN_TIMEOUT", "设置屏幕休眠时间", write = true,
        summary = "屏幕休眠时间已读回", work = { session, device, sent ->
            if (device.api < 17) throw TaskPreconditionException("电视未提供按用户设置休眠时间")
            val before = session.sleepTimeout(device.user) ?: throw TaskPreconditionException("无法读取原休眠时间")
            sent("screen_off_timeout", before.toString(), (minutes * 60000L).toString())
            session.setSleepTimeout(device.user, minutes)
        })

    fun openSystemSettings(destination: TvSettings) = execute("OPEN_SETTINGS", "打开电视设置", write = true,
        summary = "电视已接收设置跳转", work = { session, device, sent ->
            sent(destination.name, "当前用户已核对", destination.label)
            session.openSettings(destination, device.user, device.api)
        })

    fun cleanBackground() = execute("CLEAN_BACKGROUND", "清理后台", write = true,
        summary = "系统已处理可回收后台进程", work = { session, device, sent ->
            if (!session.onlyUser(device.user)) throw TaskPreconditionException("多用户或用户范围不明，无法单独清理当前用户后台")
            sent("background-processes", "已核对唯一安卓用户", "系统选择可回收的后台进程")
            session.systemBackgroundCleanup()
        })

    fun sendKey(key: RemoteKey) = execute("REMOTE_KEY", "发送遥控按键", write = true,
        summary = "按键指令已发送  画面效果请在电视上观察", work = { session, _, sent -> sent("keyevent:${key.code}", "当前用户已核对", "退出码 0  画面效果待观察"); session.key(key) })
    fun sendText(value: String, onSent: () -> Unit = {}) {
        if (value.length in 1..200 && (value.any { it.code !in 32..126 } || value.contains("%s")) &&
            mutable.value.device?.uniqueIdentity == true && mutable.value.tvBridge.frame?.bool("power", "clipboardAvailable") == true) {
            bridgeApply("power", "clipboard", value) { onSent() }
            return
        }
        if (value.length !in 1..200 || value.any { it.code !in 32..126 } || value.contains("%s")) {
            mutable.update { it.copy(error = "当前输入通道仅支持 1 至 200 个英文、数字与常规符号，中文需电视输入接口") }; return
        }
        execute("REMOTE_TEXT", "发送输入文字", write = true, summary = "文字指令已发送，请查看电视输入框。",
            work = { session, _, sent -> sent("focused-input", "当前用户已核对  不记录输入文字", "退出码 0  输入效果待观察"); session.text(value) }, apply = { onSent() })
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
            }, apply = { files -> mutable.update { it.copy(files = files, filesRead = true, fileDirectory = RemotePaths.DOWNLOAD) } })
    }
    fun deleteFile(file: RemoteFile, expectedDeviceKey: String) {
        if (mutable.value.device?.key != expectedDeviceKey) { mutable.update { it.copy(error = "设备已变化，请重新核对删除目标") }; return }
        execute("DELETE_FILE", "删除单个电视文件", write = true, summary = "所选单个文件已删除  已读回核对  未处理其他文件或目录",
            work = { session, device, sent ->
                require(device.user == 0) { "非零用户的共享存储映射尚未适配，保持只读" }
                val current = session.listDownload().firstOrNull { it.path == file.path }
                require(file.regular && current == file) { "文件状态已变化，请刷新后重新核对" }
                sent(file.path, "mode=${file.mode} bytes=${file.bytes} mtime=${file.modified}", "目标单文件不存在  无数据恢复"); session.deleteDownload(file); session.listDownload()
            }, apply = { files -> mutable.update { it.copy(files = files, filesRead = true, fileDirectory = RemotePaths.DOWNLOAD) } })
    }
    fun foregroundTaskId(): String? = app.foregroundTransfer?.id
    fun recordAdObservation(expected:AdContext,kind:AdKind,result:AdResult) {
        val state=mutable.value
        if(!state.ready || state.busy || state.deviceListBusy || state.adContext!=expected)return
        val revision=state.operationRevision+1
        mutable.update { it.copy(busy=true,activeTask="RECORD_AD_OBSERVATION",operationRevision=it.operationRevision+1,error=null,feedback=null) }
        viewModelScope.launch { observationLock.withLock {
            try {
                check(mutable.value.adContext==expected) { "当前配置已变化，请重新打开观察项" }
                val saved=withContext(Dispatchers.IO) { adStore.record(expected,kind,result) }
                mutable.update { if(it.adContext==expected && it.operationRevision==revision)it.copy(adObservations=saved,feedback="本次广告观察已保存到手机") else it }
            } catch(e:Exception) { if(e is CancellationException)throw e;mutable.update { if(it.operationRevision==revision)it.copy(error=e.message?.takeIf { message->message.any { c->c.code>127 } } ?: "观察未能保存，原记录保留，请重试") else it } }
            finally { mutable.update { if(it.operationRevision==revision && it.activeTask=="RECORD_AD_OBSERVATION")it.copy(busy=false,activeTask=null) else it } }
        } }
    }
    fun newPerformanceComparison() {
        val state=mutable.value;val d=state.device ?: return
        if(state.busy || state.deviceListBusy || !state.ready)return
        val revision=state.operationRevision+1
        fun current(s:AssistantState)=s.operationRevision==revision && s.activeTask=="NEW_COMPARISON" &&
            s.device?.key==d.key && s.device.user==d.user && s.device.fingerprintHash==d.fingerprintHash
        mutable.update { it.copy(busy=true,activeTask="NEW_COMPARISON",operationRevision=revision,error=null) }
        viewModelScope.launch {
            try {
                val report=withContext(Dispatchers.IO){performanceStore.create(d)}
                mutable.update { if(current(it))it.copy(performanceReport=report) else it }
            } catch(e:Exception) { if(e is CancellationException)throw e;mutable.update { if(current(it))it.copy(error=errorMessage(e)) else it } }
            finally { mutable.update { if(current(it))it.copy(busy=false,activeTask=null) else it } }
        }
    }
    fun collectPerformance(baseline:Boolean,scene:PerformanceScene) {
        personalLiveJob?.cancel()
        execute("MEASURE_PERFORMANCE","采集桌面性能",summary="性能数据已保存  未修改电视",
            work={session,d,controls ->
                if(!d.uniqueIdentity || d.fingerprintHash.isBlank())throw TaskPreconditionException("缺少稳定设备身份，暂不能建立对比")
                val previous=performanceStore.load(d.key,d.user) ?: performanceStore.create(d)
                if(previous.fingerprintHash!=d.fingerprintHash)throw TaskPreconditionException("固件身份不同，请开始新的对比")
                val report=try { performanceStore.begin(previous,baseline) } catch(e:IllegalArgumentException){throw TaskPreconditionException(e.message ?: "请开始新的对比")}
                val watermark=dao.latestSentWrite(d.key,d.user)
                val revision=mutable.value.setup?.takeIf { it.deviceKey==d.key }?.revision.orEmpty()
                mutable.update { it.copy(performanceReport=report,performanceProgress=PerformanceProgress(report.id,"正在核对桌面与场景")) }
                try {
                    val sample=session.performanceDeadline {
                        PerformanceCollector(AdbPerformanceSource(session,d)).collect(d,scene,revision,watermark,{
                            controls.checkActive()
                            require(client===session && mutable.value.device?.key==d.key && mutable.value.device?.user==d.user) { "目标已变化，本轮未保存" }
                            require(dao.latestSentWrite(d.key,d.user)==watermark) { "测量期间有新的操作，本轮未保存" }
                        },{stage -> mutable.update { if(it.performanceProgress?.reportId==report.id)it.copy(phase=stage,performanceProgress=PerformanceProgress(report.id,stage)) else it }})
                    }
                    performanceStore.finish(report,sample)
                } catch(e:Exception) {
                    performanceStore.interrupt(d.key,d.user,report.id,if(e is CancellationException)"测量已中断，原数据保留" else errorMessage(e))
                    when(e) { is CancellationException -> throw e; is IllegalArgumentException, is IllegalStateException, is CommandRejectedException -> throw TaskPreconditionException(e.message ?: "场景无法核对，请调整后重试"); else -> throw e }
                }
            },apply={report -> mutable.update { if(it.outcomeDeviceKey==report.deviceKey && it.outcomeUser==report.user)it.copy(performanceReport=report) else it }})
    }
    fun cancelPerformance() { if(mutable.value.activeTask=="MEASURE_PERFORMANCE")disconnect("测量已取消，原数据保留") }
    fun disconnect(reason: String = "已断开手机连接", intentional: Boolean = true) {
        closeMirror()
        childClient?.close();childClient=null; tvBridgeClient=null; bridgeImageCache.evictAll()
        phoneEpoch++
        stopAi()
        personalLiveJob?.cancel(); settingsClient?.close(); settingsClient = null; remoteClient?.close(); remoteClient = null; personalFields.clear(); personalBaseline = null
        pendingIdentityApproval = null
        stopSearch(); pairingClient?.close(); pairingClient = null; client?.close(); client = null; operation?.cancel()
        mutable.update { it.copy(operationRevision = it.operationRevision + 1, device = null, deviceInfo = null, desktopPlans=emptyList(), desktopJournal=null, desktopService=null, tvGuard=null, selectedRelease=null, tvBridge=TvBridgeState(), recommendationProfile=null, retainedFunctions=RetainedFunction.entries.toSet(), appsMessage = null, remoteConnected = false, remoteCheckedAt = 0, busy = false, phase = reason, connectionStatus = disconnectedStatus(intentional), error = null, apps = emptyList(), appsRead = false, files = emptyList(), filesRead = false, fileDirectory = RemotePaths.DOWNLOAD, capture = null, feedback = null, identityConflict = null, installPlan = null, installRead = false, installation = null, homeSupported = false, progress = null, activeTask = null,
            phoneAppInstallPlan = null, mobileUpdate = if (it.mobileUpdate.phase == MobileUpdatePhase.DOWNLOADING) it.mobileUpdate.copy(status = MobileUpdatePhase.INTERRUPTED.name, message = "更新下载已停止，未发起安装") else it.mobileUpdate,
            childLink = ChildLink(message="未连接  请重新核对儿童模式服务"),personalLink = it.personalLink.copy(status = "OFFLINE", loaded = false, message = "未连接  手机预览与草稿保留")) }
    }
    override fun onCleared() { closeMirror(); childClient?.close();webResearch?.close();aiClient?.close();aiJob?.cancel();personalDraftJob?.cancel(); personalLiveJob?.cancel(); settingsClient?.close(); remoteClient?.close(); pairingClient?.close(); client?.close(); discovery.close(); connectivity.unregisterNetworkCallback(callback) }
    private fun errorMessage(failure: Exception): String = when (failure) {
        is SocketTimeoutException -> "连接或授权超时，请核对电视地址、调试端口和授权提示"
        is SecurityException -> "局域网访问被系统拒绝，请在手机设置中检查权限"
        is IOException -> failure.message?.takeIf { it.any { c -> c.code > 127 } } ?: "连接不可用，请检查网络、端口及电视授权"
        is IllegalArgumentException, is IllegalStateException -> failure.message ?: "设备响应无法核对"
        else -> "本次检查未完成，请重新连接核对；现有记录保留"
    }
}
