package home.quiet.mobile.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.ai.InstallTool
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.results.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

internal val rootRoutes = setOf("home", "personal", "apps", "tools")
private data class ConnectionCommand(val host: String, val port: String, val pairingPort: String?, val code: String?, val expected: AssistantState)
@Composable fun AssistantApp(model: AssistantViewModel, notification: NotificationConfirmation? = null, settingsRequest: Int = 0, quickRequest: String? = null, quickHandled: () -> Unit = {}, notificationHandled: () -> Unit = {}) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val confirmation = remember { ConfirmationController() }
    val editorExit = remember { EditorExitGuard() }
    var pendingConnection by remember { mutableStateOf<ConnectionCommand?>(null) }
    var route by rememberSaveable { mutableStateOf("home") }
    var selected by rememberSaveable { mutableStateOf("home") }
    val homeScroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val appsScroll = rememberLazyListState()
    val routeScroll = rememberSaveable(route, saver = ScrollState.Saver) { ScrollState(0) }
    val bodyScroll = if (route == "home") homeScroll else routeScroll
    val history = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf<String>() }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var performanceReturn by rememberSaveable { mutableStateOf<String?>(null) }
    val performanceDrafts=rememberSaveableStateHolder()
    fun openPerformance() { performanceReturn=sheet;sheet="performance" }
    var adKindName by rememberSaveable { mutableStateOf<String?>(null) }
    var adKey by rememberSaveable { mutableStateOf<String?>(null) }
    var adFingerprint by rememberSaveable { mutableStateOf("") }
    var adUser by rememberSaveable { mutableIntStateOf(0) }
    var adRevision by rememberSaveable { mutableStateOf("") }
    var adChange by rememberSaveable { mutableLongStateOf(0L) }
    var adSavePending by rememberSaveable { mutableStateOf(false) }
    val adTarget=adKey?.let { AdContext(it,adFingerprint,adUser,adRevision,adChange) }
    val adKind=AdKind.entries.firstOrNull { it.name==adKindName }
    fun closeAd() {
        sheet = if (adTarget != null && state.adContext == adTarget) "home-ad-observations" else null
        adKindName = null
        adKey = null
        adSavePending = false
    }
    fun openAd(kind:AdKind) {
        if(state.busy || state.deviceListBusy)return
        val target=state.adContext ?: return
        adKindName=kind.name;adKey=target.deviceKey;adFingerprint=target.fingerprintHash;adUser=target.user
        adRevision=target.setupRevision;adChange=target.changeTaskId;adSavePending=false;sheet="ad-observation"
    }
    var connectionSource by rememberSaveable { mutableStateOf<String?>(null) }
    var connectionDirectory by rememberSaveable { mutableStateOf(home.quiet.mobile.adb.RemotePaths.DOWNLOAD) }
    var connectionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val dark = if (state.preferences.followSystem) isSystemInDarkTheme() else state.preferences.dark
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("5555") }
    var auto by rememberSaveable { mutableStateOf(true) }
    var pairing by rememberSaveable { mutableStateOf(false) }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connectionSubmitted by rememberSaveable { mutableStateOf(false) }
    var renameDeviceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var deviceNameDraft by rememberSaveable { mutableStateOf("") }
    var allDeviceRecords by rememberSaveable { mutableStateOf(false) }
    var pendingPermission by remember { mutableStateOf("search") }
    var appPackage by rememberSaveable { mutableStateOf("") }
    var appFilter by rememberSaveable { mutableStateOf(defaultAppFilter) }
    var appOutcomeName by rememberSaveable { mutableStateOf<String?>(null) }
    var outcomesFromHome by rememberSaveable { mutableStateOf(false) }
    var appOutcomeTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val appOutcomeFilter = AppOutcomeFilter.entries.firstOrNull { it.name == appOutcomeName }
    var filePath by rememberSaveable { mutableStateOf("") }
    var fileDeviceKey by rememberSaveable { mutableStateOf("") }
    var report by remember { mutableStateOf("") }
    var selectedRecord by rememberSaveable { mutableStateOf<Long?>(null) }
    var returnControl by rememberSaveable { mutableStateOf<String?>(null) }
    var taskPage by rememberSaveable { mutableStateOf<String?>(null) }
    var errorPage by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.activeTask, state.error) {
        if (state.activeTask != null && state.error == null) taskPage = route
        if (state.error != null) {
            errorPage = taskPage ?: route
            taskPage = null
        } else {
            errorPage = null
            if (!state.busy) taskPage = null
        }
    }
    fun initializeConnection(source: String) {
        connectionSource = source; connectionDirectory = state.fileDirectory
        connectionTarget = state.selectedDevice?.identityKey ?: state.device?.key
        host = state.selectedDevice?.host.orEmpty(); port = state.selectedDevice?.port?.toString() ?: "5555"
        auto = state.selectedDevice == null; pairing = false; connectionSubmitted = false
    }
    fun navigate(next: String) {
        if (next == "files" && route == "file-detail" && history.lastOrNull() == "files") { history.removeLast(); route = "files"; return }
        focus.clearFocus(); model.stopSearch()
        if (next in setOf("connect", "authorize") || next == "adb-guide") {
            if (next != "authorize") pairCode = ""
            if (next == "connect" && (connectionSource == null || sheet !in setOf("home-connect", "home-authorize", "home-guide"))) {
                initializeConnection(route)
            }
            sheet = when (next) { "connect" -> "home-connect"; "authorize" -> "home-authorize"; else -> "home-guide" }
            return
        }
        if (next !in setOf("connect", "authorize")) pairCode = ""
        if (next in rootRoutes) {
            history.clear(); selected = next; outcomesFromHome = false
            if (next == "apps") { appFilter = defaultAppFilter; appOutcomeName = null }
        } else if (next != route) history.add(route)
        route = next
    }
    fun go(next: String) {
        if (next != route) {
            if (next in setOf("connect", "authorize") || next == "adb-guide" && sheet in setOf("home-connect", "home-authorize")) navigate(next)
            else editorExit.leave(confirmation) { navigate(next) }
        }
    }
    LaunchedEffect(settingsRequest) { if(settingsRequest>0)editorExit.leave(confirmation){history.clear();history.add("tools");selected="tools";route="remote"} }
    fun back() { editorExit.leave(confirmation) {
        focus.clearFocus(); model.stopSearch(); route = history.removeLastOrNull() ?: selected
        if (route in rootRoutes) selected = route
    } }
    DisposableEffect(route, sheet, state.identityConflict, confirmation.pending) {
        val activity = context as? home.quiet.mobile.MainActivity
        activity?.volumeControl = route in setOf("home", "remote-control") && sheet == null &&
            state.identityConflict == null && confirmation.pending == null
        onDispose { activity?.volumeControl = false }
    }
    LaunchedEffect(quickRequest, state.ready) {
        if (!state.ready || quickRequest == null) return@LaunchedEffect
        editorExit.leave(confirmation) {
            if (sheet in setOf("mirror", "recordings")) sheet = null
            navigate("home")
            if (quickRequest == home.quiet.mobile.QuickControls.POWER) sheet = "power-menu"
            else { navigate("remote-control"); if (state.device == null) navigate("connect") }
        }
        quickHandled()
    }
    LaunchedEffect(state.device?.key, state.device?.user, state.targetName, state.preferences.controlNotification) {
        val target = state.device?.takeIf { state.preferences.controlNotification && it.uniqueIdentity }
        home.quiet.mobile.QuickControls.notification(context, target?.key, target?.user, state.targetName)
    }
    fun openOutcomes(filter: AppOutcomeFilter?) {
        if (state.busy || state.deviceListBusy) return
        sheet = null
        focus.clearFocus(); model.stopSearch(); appFilter = "已处理"; appOutcomeName = filter?.name; outcomesFromHome = true
        history.clear(); history.add("home"); selected = "apps"; route = "apps"
        scope.launch { appsScroll.scrollToItem(0) }
    }
    var apkSelectionData by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingForAppList by rememberSaveable { mutableStateOf(false) }
    var pickingForQuietTvUpdate by rememberSaveable { mutableStateOf(false) }
    var phoneInstallSubmitted by rememberSaveable { mutableStateOf(false) }
    val apkDocument = remember { ActivityResultContracts.OpenDocument() }
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = apkDocument.parseResult(result.resultCode, result.data)
        val selection = apkSelectionData?.let { runCatching { ApkSelection.parse(it) }.getOrNull() }
        val fromAppList = pickingForAppList
        val fromQuietTvUpdate = pickingForQuietTvUpdate
        apkSelectionData = null
        pickingForAppList = false
        pickingForQuietTvUpdate = false
        if (uri != null && selection != null) scope.launch {
            val name = withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull() } ?: "手机安装包.apk"
            if (fromAppList) {
                if (route == "apps" && (sheet == null || sheet == "app-install")) {
                    if (model.preparePhoneAppInstall(uri, name, selection)) sheet = "app-install"
                    else notice = "电视连接或任务已变化，请重新选择 APK。"
                }
            } else if (fromQuietTvUpdate) {
                if (sheet == "home-update") model.prepareQuietTvUpdateApk(uri, name, selection)
            } else model.chooseApk(uri, name, selection)
        }
    }
    fun openApkPicker(purpose: InstallPurpose, forAppList: Boolean = false) {
        if (apkSelectionData != null || model.state.value.busy || model.state.value.deviceListBusy) return
        apkSelectionData = model.apkSelection(purpose).json()
        pickingForAppList = forAppList
        pickingForQuietTvUpdate = sheet == "home-update" && purpose == InstallPurpose.QUIET_TV
        try {
            val intent = apkDocument.createIntent(context, arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
            if (forAppList) intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            apkPicker.launch(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            apkSelectionData = null
            pickingForAppList = false
            pickingForQuietTvUpdate = false
            notice = "手机没有可用的系统文件选择器。"
        }
    }
    fun closePhoneAppInstall() {
        sheet = null
        model.dismissPhoneAppInstall()
    }
    LaunchedEffect(sheet, state.phoneAppInstallPlan) {
        if (sheet != "app-install" && state.phoneAppInstallPlan != null) model.dismissPhoneAppInstall()
    }
    LaunchedEffect(phoneInstallSubmitted, state.busy) {
        if (phoneInstallSubmitted && !state.busy) {
            phoneInstallSubmitted = false
            if (state.error == null && state.device != null && state.feedback != null && state.phoneAppInstallPlan == null) {
                if (sheet == "app-install") closePhoneAppInstall()
                notice = "应用已安装到电视"
                if (route == "apps") model.readApps(refreshOutcomes = false)
            }
        }
    }
    fun openQuietTvConfiguration() {
        if (state.device == null) {
            go("connect")
            returnControl = "home-configure"
        } else {
            sheet = "home-configure"
            model.readInstallation()
        }
    }
    fun openQuietTvUpdate() {
        val phase = model.state.value.currentQuietTvUpdate?.phase
        if (phase?.inProgress == true || phase in setOf(QuietTvUpdatePhase.Pending, QuietTvUpdatePhase.Complete) ||
            model.prepareRecommended(updateOnly = true) != null) sheet = "home-update"
    }
    fun reconnectForQuietTvUpdate() {
        val update = model.state.value.currentQuietTvUpdate ?: return
        go("connect")
        host = update.target.endpoint.host
        port = update.target.endpoint.port.toString()
        auto = false
        returnControl = "home-update"
    }
    fun homeAction() {
        val update = state.currentQuietTvUpdate
        if (update != null && (update.phase.inProgress || update.phase == QuietTvUpdatePhase.Pending)) {
            sheet = "home-update"
            return
        }
        if (state.busy) { sheet = if (state.device == null && state.connectionStatus.inProgress) "home-authorize" else "home-progress"; return }
        if (state.device == null) { go("connect"); return }
        go("home")
        when(state.homeStep()) {
            HomeStep.Reconcile -> { sheet="home-progress";model.readInstallation() }
            HomeStep.Inspect -> { sheet="home-plan";model.prepareHomeInstallation() }
            HomeStep.Install -> { sheet="home-plan";if(state.installPlan?.purpose!=InstallPurpose.QUIET_TV)model.prepareHomeInstallation() }
            else -> Unit
        }
    }
    fun agentHandoff(request:AiHomeHandoff) {
        if(!model.consumeAiHandoff(request))return
        when(request.tool) {
            InstallTool.Restore -> go("recovery")
            InstallTool.ProposeApp -> go("app-detail")
            else -> {go("home");sheet=when(request.tool){
                InstallTool.Install->"home-plan";InstallTool.Configure,InstallTool.ProposeDesktop->"home-configure"
                InstallTool.Verify->"home-verify";InstallTool.Connect->{initializeConnection("home");"home-connect"};else->null}}
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { if (pendingPermission == "search") model.search() else {
            pendingConnection?.let { command ->
                if (model.state.value.matchesConfirmation(command.expected)) model.connect(command.host, command.port, command.pairingPort, command.code, expectedDevice = command.expected.selectedDevice)
            }
            pendingConnection = null; pairCode = ""
        } }
        else { pendingConnection = null; model.connectionRejected("局域网访问尚未获准，可在手机设置中允许后重试。") }
    }
    fun portError(value: String): String? =
        if ((connectionSubmitted || value.isNotBlank()) && (value.toIntOrNull() ?: 0) !in 1..65535) "请输入 1～65535 的端口" else null
    val hostError = remember(connectionSubmitted, host) {
        if (connectionSubmitted && runCatching { Endpoint.parse(host, "5555") }.isFailure)
            "请输入电视显示的 IP 地址，不含协议或路径" else null
    }
    val codeValid = pairCode.length == 6 && pairCode.all { it in '0'..'9' }
    fun networkAction(action: String) {
        focus.clearFocus()
        val command = ConnectionCommand(host, port, if (pairing) pairPort else null, if (pairing) pairCode else null, state)
        val run = {
            if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED) {
                pendingPermission = action; pendingConnection = if (action == "search") null else command
                permission.launch("android.permission.ACCESS_LOCAL_NETWORK")
            } else if (action == "search") model.search() else {
                model.connect(command.host, command.port, command.pairingPort, command.code, expectedDevice = command.expected.selectedDevice); pairCode = ""
            }
        }
        if (action == "search") run() else confirmation.reconnect(state, "局域网", "${command.host}:${command.port}", run)
    }
    val reportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) } }.isSuccess }
            notice = if (saved) "文件已保存，可在所选位置查看并自行分享" else "保存未完成，请检查文件位置"
        }
    }
    fun saveRecords() {
        report = buildString {
            appendLine("QuietTV 助手 ${BuildConfig.VERSION_NAME}")
            appendLine("本机操作记录  不含设备地址、密钥及配对码")
            state.records.filter { allDeviceRecords || it.deviceKey == (state.device?.key ?: state.selectedDevice?.identityKey) }.forEach { appendLine("${recordTime(it.updatedAt)}  ${it.title}  ${recordStatus(it.state)}\n${it.detail}") }
        }
        reportPicker.launch("QuietTV助手_操作记录.txt")
    }
    BackHandler(history.isNotEmpty()) { back() }
    val connecting = route == "connect" || sheet == "home-connect"
    LaunchedEffect(route, state.device?.key) {
        val key = state.device?.key
        if (route == "device" && key != null) {
            model.state.first { !it.busy || it.device?.key != key }
            if (model.state.value.device?.key == key) model.readDeviceInfo()
        }
    }
    LaunchedEffect(connecting, auto) { if (connecting && auto) networkAction("search") }
    LaunchedEffect(route, state.device, state.outcomeDeviceKey, state.outcomeUser, state.ready) {
        if (!state.ready || route !in setOf("apps", "app-detail")) return@LaunchedEffect
        model.loadAppListCache()
        val target = state.device ?: return@LaunchedEffect
        if (route != "apps" || outcomesFromHome && appFilter == "已处理") return@LaunchedEffect
        val current = model.state.first { it.device !== target || !it.busy }
        if (current.device === target && !current.appsRead) model.readApps(refreshOutcomes = false)
    }
    LaunchedEffect(route, state.device?.key, state.busy, state.tvBridge.status) {
        if (route == "apps" && state.device != null && !state.busy && state.tvBridge.status == "IDLE") {
            model.connectTvBridge(silent = true)
        }
    }
    LaunchedEffect(route, state.tvBridge.session) {
        if (route == "apps" && state.tvBridge.session != null) {
            while (true) {
                kotlinx.coroutines.delay(4000)
                val current = model.state.value
                if (current.tvBridge.connected && !current.tvBridge.syncing && !current.busy) {
                    model.refreshTvBridge(silent = true)
                }
            }
        }
    }
    LaunchedEffect(state.connectionStatus) {
        if (state.connectionStatus.inProgress) {
            if (sheet == "home-connect") sheet = "home-authorize"
        }
    }
    LaunchedEffect(state.device?.key) {
        if (state.device != null && connectionSource != null) {
            val source = connectionSource
            connectionSource = null
            val flowVisible = sheet in setOf("home-connect", "home-authorize", "home-guide")
            val requestedControl = returnControl
            returnControl = null
            if (flowVisible && route == source && requestedControl != null) {
                sheet = requestedControl
                when (requestedControl) {
                    "home-configure" -> model.readInstallation()
                    "home-update" -> {
                        val update = state.currentQuietTvUpdate
                        if (update == null) {
                            sheet = null
                            model.readInstallation()
                        } else if (update.phase == QuietTvUpdatePhase.Pending) model.reconcileQuietTvUpdate()
                        else model.prepareRecommended(updateOnly = true)
                    }
                }
                return@LaunchedEffect
            }
            if (source == "performance") { if(flowVisible)sheet="performance"; return@LaunchedEffect }
            if (flowVisible) sheet = null
            if (route != source) return@LaunchedEffect
            when {
                route == "apps" && appOutcomeFilter != null -> model.readAppOutcomes()
                route == "app-recommendations" -> model.readApps()
                route == "files" -> model.readFiles(if (connectionTarget == state.device?.key) connectionDirectory else home.quiet.mobile.adb.RemotePaths.DOWNLOAD)
                route == "home" -> model.readInstallation()
                route.startsWith("personal") -> model.readInstallation()
                route == "device" -> model.readDeviceInfo()
            }
        }
    }
    var offeredInstall by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf(false) }
    val nextHomeStep = state.homeStep()
    LaunchedEffect(route, sheet, state.device?.key, nextHomeStep, state.busy) {
        if (route == "home" && sheet == null && nextHomeStep == HomeStep.Install && !state.busy && !offeredInstall) {
            offeredInstall = true
            sheet = "home-plan"
            model.prepareHomeInstallation()
        }
    }
    LaunchedEffect(state.ready, state.outcomeDeviceKey, state.outcomeUser) {
        if (!state.ready) return@LaunchedEffect
        val target = "${state.outcomeDeviceKey}:${state.outcomeUser}"
        if (appOutcomeTarget != null && appOutcomeTarget != target) {
            appFilter = defaultAppFilter; appOutcomeName = null; outcomesFromHome = false; appPackage = ""
            if (route == "app-detail") navigate("apps")
            if(sheet=="performance")sheet=null
            if(sheet=="ad-observation")closeAd()
            if (sheet in setOf("home-ad-observations", "home-outcomes")) sheet = null
            performanceReturn=null
        }
        appOutcomeTarget = target
    }
    LaunchedEffect(state.busy,state.adObservations,state.feedback) {
        if(sheet=="ad-observation" && adSavePending && !state.busy && state.error==null && state.feedback=="本次广告观察已保存到手机")closeAd()
    }
    LaunchedEffect(state.busy, state.setup, state.installation, state.error, state.pendingDesktopTasks) {
        if (!state.busy && state.device != null && state.installRead && !state.hasPendingDesktopWrite()) {
            val receipt = state.installation
            when (sheet) {
                "home-progress" -> if (receipt != null && (state.error == null || receipt.launch == LaunchStatus.REFUSED)) sheet = null
                "home-configuring" -> if (state.error == null) sheet = if (state.homeStep() == HomeStep.Configure) "home-configure" else "home-verify"
            }
        }
    }
    LaunchedEffect(state.busy, state.installRead, state.setup) {
        if (!state.busy && state.error == null && state.installRead && route == "home" && sheet == "home-plan" &&
            state.setup != null && state.artifact == null && !state.hasPendingDesktopWrite()) sheet = null
    }
    LaunchedEffect(dark) {
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (context as? ComponentActivity)?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    LaunchedEffect(notification, state.ready) {
        if (notification != null && state.ready) {
            when (notification.action) {
                NotificationConfirmation.STOP_TASK -> if (model.foregroundTaskId() == notification.token) confirmation.stopTask(state, model, notification.token)
                NotificationConfirmation.PAUSE_REMOTE -> confirmation.pauseRemote(state, model, context, notification.token)
            }
            notificationHandled()
        }
    }
    AssistantTheme(dark) {
      CompositionLocalProvider(LocalConfirmation provides confirmation, LocalEditorExit provides editorExit) {
        val c = LocalPrototypeColors.current
        fun closeConnection() {
            returnControl = null
            focus.clearFocus(); model.stopSearch(); pairCode = ""; connectionSubmitted = false
            if (!state.connectionStatus.inProgress) connectionSource = null
            sheet = null
        }
        val connectionContent: @Composable ColumnScope.() -> Unit = {
            Text("目标电视  ${state.targetName.takeUnless { it == "尚未连接电视" } ?: "新电视"}", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            QtGap(QtSpacing.Related)
            if (state.connectionStatus in setOf(ConnectionStatus.Interrupted, ConnectionStatus.Pending)) QtNotice(state.connectionStatus.hint, true)
            CompositionLocalProvider(LocalPrototypeColors provides c.copy(muted = c.muted)) {
                ProvideTextStyle(LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold)) {
                    QtSegments(listOf("自动搜索", "IP 连接"), if (auto) "自动搜索" else "IP 连接") { auto = it == "自动搜索"; pairing = false; pairCode = ""; connectionSubmitted = false; if (!auto) model.stopSearch() }
                }
            }
            if (auto) {
                if (state.searching && state.discoveries.isEmpty()) SearchRadar()
                else if (state.discoveries.isEmpty()) {
                    Text(state.searchMessage.ifBlank { "未发现设备，可使用 IP 连接。" }, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(vertical = QtSpacing.Content))
                }
                if (state.discoveries.isNotEmpty()) { QtGap(); QtGroup { state.discoveries.forEachIndexed { i, d ->
                    QtRow(d.name, "${d.host}:${d.port}", icon = Glyph.Tv, last = i == state.discoveries.lastIndex, onClick = {
                        host = d.host; auto = false
                        if (d.kind == home.quiet.mobile.adb.AdbServiceKind.Pairing) { pairPort = d.port.toString(); pairing = true; pairCode = "" }
                        else { port = d.port.toString(); pairing = false; networkAction("connect") }
                    })
                } } }
                if (!state.searching) {
                    QtGap()
                    Spacer(Modifier.weight(1f))
                    QtButton("重新搜索") { networkAction("search") }
                }
            } else {
                QtGap()
                QtField("电视 IP 地址", host, { host = it }, "输入电视显示的 IP", error = hostError)
                QtGap()
                QtField("连接端口", port, { port = it.filter { char -> char in '0'..'9' }.take(5) },
                    numeric = true, error = portError(port))
                QtGap(QtSpacing.Related)
                QtTextButton(if (pairing) "收起无线调试配对" else "电视要求输入配对码？") { pairing = !pairing; if (!pairing) pairCode = "" }
                if (pairing) {
                    QtGap(QtSpacing.Related)
                    QtField("配对端口", pairPort, { pairPort = it.filter { char -> char in '0'..'9' }.take(5) },
                        numeric = true, error = portError(pairPort))
                    QtGap()
                    QtField("六位配对码", pairCode, { pairCode = it.filter { char -> char in '0'..'9' }.take(6) },
                        "输入电视上显示的配对码", numeric = true,
                        error = if (connectionSubmitted && !codeValid) "请输入电视显示的六位配对码" else null)
                    QtGap(QtSpacing.Text)
                    Text("配对端口与连接端口分别填写，以电视显示为准。", fontSize = QtType.Caption.fontSize, lineHeight = QtType.Caption.lineHeight, color = c.muted)
                }
                QtGap()
                Spacer(Modifier.weight(1f))
                QtButton(if (pairing) "配对并连接" else "连接电视", enabled = state.ready && !state.busy) {
                    val validHost = runCatching { Endpoint.parse(host, "5555") }.isSuccess
                    val validPort = (port.toIntOrNull() ?: 0) in 1..65535
                    val validPair = !pairing || ((pairPort.toIntOrNull() ?: 0) in 1..65535 && codeValid)
                    connectionSubmitted = !(validHost && validPort && validPair)
                    if (connectionSubmitted) focus.clearFocus() else networkAction("connect")
                }
                if (state.cached != null) QtTextButton("使用上次连接地址") { state.cached?.let { host = it.host; port = it.port.toString() } }
            }
            state.error?.let { QtNotice(it, true) }
            if ((auto && !state.searching && state.discoveries.isEmpty()) || state.connectionStatus == ConnectionStatus.Failed || state.error != null) {
                QtTextButton("如何开启电视 ADB") { go("adb-guide") }
            }
        }
        val authorizationContent: @Composable () -> Unit = {
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(vertical = QtSpacing.Content), showMethod = false)
            Text(state.connectionStatus.hint, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            QtRow("目标电视", value = state.targetName, last = true)
            QtRow("目标地址", value = "$host:$port", last = true)
            state.error?.let { QtNotice(it, true) }
            if (state.connectionStatus == ConnectionStatus.Failed || state.error != null) QtTextButton("如何开启电视 ADB") { go("adb-guide") }
            if (!state.busy) { QtGap(); QtButton(if (pairing) "返回核对配对信息" else "重新连接") { if (pairing) go("connect") else networkAction("connect") } }
            QtTextButton("取消连接") { confirmation.disconnect(state, model) { connectionSource = null; closeConnection() } }
        }
        Box(Modifier.fillMaxSize()) {
        Scaffold(containerColor = c.background, contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = { QtBottomBar(selected, true) { next ->
                if (next == route) { history.clear(); outcomesFromHome = false; if (next == "apps") { appFilter = defaultAppFilter; appOutcomeName = null } }
                else go(next)
            } }) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
                if (route !in rootRoutes && route != "files") Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = QtSpacing.Text)) {
                    run {
                        Row(Modifier.align(Alignment.CenterStart).height(48.dp).clickable(role = Role.Button) { back() }.padding(horizontal = QtSpacing.Inline), verticalAlignment = Alignment.CenterVertically) {
                            QtIcon(Glyph.Back); Text("返回", color = c.accent, fontSize = QtType.Body.fontSize, lineHeight = QtType.Body.lineHeight)
                        }
                        Text(pageTitle(route), color = c.ink, fontSize = QtType.Headline.fontSize, lineHeight = QtType.Headline.lineHeight, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                        if (route == "ai") Box(Modifier.align(Alignment.CenterEnd)) {
                            QtTextButton("模型设置", modifier = Modifier) { go("ai-settings") }
                        }
                    }
                }
                val compact by remember(bodyScroll) { derivedStateOf { bodyScroll.value > 150 } }
                if (compact && route in rootRoutes) Text(when (route) { "home" -> state.targetName; "apps" -> "应用"; "personal" -> "桌面"; else -> "我的" },
                    Modifier.align(Alignment.CenterHorizontally).padding(vertical = QtSpacing.Related), style = QtType.Headline, color = c.ink)
                CompositionLocalProvider(LocalSettingsRoot provides (route == "personal" || route == "tools"),
                    LocalNavigationTitle provides if (route in rootRoutes) null else pageTitle(route), LocalPageScroll provides bodyScroll) {
                if (route in setOf("personal-icons", "app-icon-picker")) {
                    IconLibraryScreen(state, model, appPackage.takeIf { route == "app-icon-picker" }, { go("connect") })
                } else if (route == "files") {
                    FilesScreen(state, model, { go("file-transfers") }, { go("connect") },
                        open = { file, key -> filePath = file.path; fileDeviceKey = key; go("file-detail") },
                        back = ::back, manage = { sheet = "devices" })
                } else if (route.startsWith("personal")) key(state.selectedDevice?.identityKey ?: state.device?.key) {
                    PersonalScreen(route, state, model, ::go, ::back, { editorExit.leave(confirmation) { sheet = "devices" } })
                }
                else Column(Modifier.fillMaxSize().then(if (route == "apps") Modifier else Modifier.verticalScroll(bodyScroll)).padding(horizontal = QtSpacing.Content).padding(top = QtSpacing.Related, bottom = QtSpacing.Block)) {
                    if (route == "app-recommendations") { CurrentTelevision(state) { sheet = "devices" }; QtGap() }
                    when (route) {
                        "home" -> InstallHome(
                            state = state,
                            menu = { sheet = "devices" },
                            action = ::homeAction,
                            guide = { go("adb-guide") },
                            stop = { confirmation.stopTask(state, model) },
                            control = { dest ->
                                when {
                                    dest in setOf("recordings", "power-menu") -> sheet = dest
                                    state.device == null && dest == "power" -> sheet = "power-menu"
                                    state.device == null && dest in setOf("input", "mirror") -> { go("connect"); returnControl = dest }
                                    state.device == null -> { go("connect") }
                                    dest == "power" -> if (state.currentPower?.actionable == true) model.togglePower() else sheet = "power-menu"
                                    dest == "screenshot" -> { go(dest); model.screenshot() }
                                    dest in setOf("input", "mirror") -> sheet = dest
                                    else -> go(dest)
                                }
                            },
                            openOutcomes = { sheet = "home-outcomes" },
                            observeAds = { sheet = "home-ad-observations" },
                            updateQuietTv = ::openQuietTvUpdate,
                            viewVerification = { sheet = "home-verify" },
                        )
                        "connect" -> connectionContent()
                        "authorize" -> authorizationContent()
                        "apps" -> AppListScreen(state, {
                            when {
                                appFilter == "已处理" -> model.readAppOutcomes()
                                appFilter == "已隐藏" && state.tvBridge.connected -> model.bridgeApply("apps", "refresh", true, fullRefresh = true)
                                else -> model.readApps(refreshOutcomes = false)
                            }
                        },
                            { appPackage = it; model.clearAppInspection(); go("app-detail") },
                            { if (state.device == null) go("connect") else openApkPicker(InstallPurpose.GENERAL, forAppList = true) }, { go("connect") }, {go("app-recommendations")},
                            appFilter, { appFilter = it; appOutcomeName = null; if (it == "已处理" && state.device != null) model.readAppOutcomes() }, appOutcomeFilter,
                            { appOutcomeName = null; appFilter = "已处理" }, if (outcomesFromHome) ({ back() }) else null, { go("personal-icons") },
                            { appPackage = it; model.clearAppInspection(); model.readApp(it); sheet = "app-actions" },
                            manage = { sheet = "devices" },
                            reorder = { order, revision ->
                                val live = model.state.value
                                if (live.device == state.device && live.tvBridge.frame?.domainRevision("dock") == revision) {
                                    model.bridgeApply("dock", "gridOrder", org.json.JSONArray(order), fullRefresh = true)
                                }
                            },
                            listState = appsScroll,
                            modifier = Modifier.weight(1f),
                            fetchCover = { path, fallback ->
                                BridgeImage(path, model, Modifier.size(42.dp, 30.dp).clip(RoundedCornerShape(7.dp))) {
                                    ListedAppIcon(fallback)
                                }
                            })
                        "app-recommendations" -> AppRecommendationsScreen(state,model,{ appPackage = it; model.clearAppInspection(); go("app-detail") },{go("connect")})
                        "app-detail" -> ManagedAppScreen(state, model, appPackage, { go("ai") }, { sheet = "package" }, { go("connect") }, ::openPerformance, { go("app-icon-picker") }, { go("tv-app-folder-destination") })
                        "file-transfers" -> FileTransfersScreen(state)
                        "file-detail" -> FileDetailScreen(state, model, state.files.firstOrNull { it.path == filePath }, fileDeviceKey, { go("files") }, { sheet = "package" })
                        "tools" -> ToolsScreen(state, model, ::go, ::openQuietTvConfiguration)
                        "assistant-support" -> QtGroup {
                            QtRow("助手版本更新", value = home.quiet.mobile.BuildConfig.VERSION_NAME, onClick = { go("updates") })
                            QtRow("关于", onClick = { go("about") })
                            QtRow("帮助反馈", last = true, onClick = { go("help") })
                        }
                        "appearance" -> {
                            QtGroup {
                                QtRow("跟随系统", value = if (state.preferences.followSystem) "已选" else null,
                                    onClick = { model.setFollowSystem(true) })
                                QtRow("浅色", value = if (!state.preferences.followSystem && !dark) "已选" else null,
                                    onClick = { model.setDark(false) })
                                QtRow("深色外观", last = true, trailing = {
                                    QtSwitch(!state.preferences.followSystem && dark, "深色外观", onChange = model::setDark)
                                })
                            }
                        }
                        "tv-weather", "tv-weather-location", "tv-weather-city", "tv-weather-sources" ->
                            TvWeatherSettingsScreen(state, model, ::go, section = route, back = ::back)
                        "tv-backup" -> TvBackupScreen(state, model, ::go)
                        "tv-inputs" -> TvInputsAndBootScreen(state, model, ::go)
                        "tv-app-folders", "tv-app-folder-destination" ->
                            TvAppFolderSettings(state, model, appPackage.takeIf { route == "tv-app-folder-destination" }, ::go, ::back)
                        "tv-cache" -> TvCacheScreen(state, model, ::go)
                        "tv-memos" -> TvMemosScreen(state, model, ::go)
                        "tv-update" -> TvUpdateAndDiagnosticsScreen(state, model, ::go)
                        "device" -> DeviceScreen(state, model) { go(if (state.device == null) "connect" else "home") }
                        "adb", "adb-close", "adb-guide" -> AdbScreens(route, state, model, ::go)
                        "records" -> {
                            val target = state.device?.key ?: state.selectedDevice?.identityKey
                            QtMenu("范围", listOf("当前电视", "全部设备"), if (allDeviceRecords) "全部设备" else "当前电视") { allDeviceRecords = it == "全部设备" }
                            val shown = state.records.filter { allDeviceRecords || target != null && it.deviceKey == target }
                            if (shown.isEmpty()) { QtGap(QtSpacing.Section); QtEmpty("暂无操作记录") }
                            if (shown.isNotEmpty()) QtGap()
                            shown.forEach { r -> QtGroup { QtRow(r.title, listOfNotNull(state.deviceLabel(r.deviceKey, "其他电视").takeIf { r.deviceKey.isNotBlank() }, recordObject(r), recordTime(r.updatedAt)).joinToString("\n"), value = recordStatus(r.state), icon = Glyph.Record, last = true, onClick = { selectedRecord = r.id }) }; QtGap(QtSpacing.Related) }
                            QtGap(if (state.records.isEmpty()) QtSpacing.Section else QtSpacing.Inline)
                            QtButton("保存记录文本", secondary = true, onClick = ::saveRecords)
                        }
                        "recovery" -> RecoveryScreen(route, state, ::go, model::restoreDesktop) { pkg -> appPackage = pkg; model.clearAppInspection(); go("app-detail") }
                        "restore" -> DesktopRecoveryScreen(state,model)
                        "about" -> AboutScreen()
                        "updates" -> UpdateScreen(state, model)
                        "help" -> HelpScreen(state, { value -> report = value; sheet = "feedback" })
                        "general-components", "general-remote" -> ComponentScreens(route,state,model,::go)
                        "remote", "remote-login", "remote-bind", "remote-tv-auth", "remote-status", "remote-check" -> RemoteScreens(route, state, model, ::go)
                        "ai", "ai-settings" -> AiScreens(route,state,model,::go,::agentHandoff)
                        "remote-control" -> RemoteControlScreen(state, model, { go("connect") }) { go("screenshot"); model.screenshot() }
                        "screenshot" -> ScreenshotScreen(state, model) { go("connect") }
                    }
                    state.error?.takeIf {
                        it != state.currentQuietTvUpdate?.message && sheet == null && route == errorPage &&
                            route !in setOf("connect", "authorize", "appearance", "about") &&
                            !(route == "tv-backup" && it == state.tvBridge.message)
                    }?.let { Text(it, color = if (state.device == null && state.connectionStatus.tone == ConnectionTone.Warning) connectionColor(state.connectionStatus) else c.danger,
                        fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Related).semantics { liveRegion = LiveRegionMode.Polite }) }
                }
            }
        }
        }
        val transfer = state.activeTask in setOf("PUSH_FILE", "PULL_FILE", "EXPORT_APK")
        val updateInProgress = state.currentQuietTvUpdate?.phase?.inProgress == true
        if (state.busy && (transfer || state.activeTask in installTasks && !(route == "home" && updateInProgress)) && sheet == null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp)) {
                Button(shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = c.accent), onClick = {
                    if (transfer) { if (route != "file-transfers") go("file-transfers") }
                    else sheet = if (updateInProgress) "home-update" else "home-progress"
                }) {
                    val percent = state.progress?.takeIf { it.total > 0 }?.let { "  ${(it.fraction * 100).toInt()}%" }.orEmpty()
                    Text(state.phase.ifBlank { "查看进度" } + percent, style = QtType.Footnote, maxLines = 2)
                }
            }
        }
        }
        if (sheet == "app-actions") AppActionsSheet(state, model, appPackage) { sheet = null }
        if (sheet == "mirror" || sheet == "recordings") {
            val destination = sheet!!
            MirrorSheet(state, model, destination == "recordings", { sheet = null }, {
                go("connect")
                returnControl = destination
            })
        }
        if (sheet == "power-menu") PowerMenu(state, model, { sheet = null }, { sheet = null; go("connect"); returnControl = "power-menu" })
        if (sheet == "input") key(state.device?.key, state.device?.user) {
            TextEntrySheet(state, model) { sheet = null }
        }
        if (state.identityConflict == null && sheet in setOf("home-connect", "home-authorize", "home-guide")) {
            QtSheet(if (sheet == "home-guide") "开启电视 ADB" else "连接电视", "", ::closeConnection,
                height = when (sheet) { "home-guide" -> with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * 0.92f }; "home-connect" -> if (pairing) fullSheetHeight() else 480.dp; else -> null }) {
                when (sheet) {
                    "home-connect" -> connectionContent()
                    "home-authorize" -> authorizationContent()
                    else -> AdbGuideScreen(compact = true) { go("connect") }
                }
            }
        }
        if (sheet == "home-update") {
            val update = state.currentQuietTvUpdate
            if (update != null) QuietTvUpdateSheet(
                state, update,
                close = { sheet = null; model.dismissQuietTvUpdate() },
                check = { if (state.device == null) reconnectForQuietTvUpdate() else model.prepareRecommended(updateOnly = true) },
                pick = { openApkPicker(InstallPurpose.QUIET_TV) },
                confirm = { model.installPrepared(updateOnly = true) },
                reconcile = { if (state.device == null) reconnectForQuietTvUpdate() else model.reconcileQuietTvUpdate() },
                openPerformance = ::openPerformance,
            ) else LaunchedEffect(state.ready) { if (state.ready) sheet = null }
        }
        InstallSheets(sheet, state, model, {
            openApkPicker(if (sheet == "home-plan") InstallPurpose.QUIET_TV else InstallPurpose.GENERAL)
        }, { sheet = null }, { next ->
            if (next == "home-connect" && sheet in setOf("home-configure", "home-configuring")) openQuietTvConfiguration()
            else sheet = next
        }, ::agentHandoff, { sheet = null; go("restore") }, ::openPerformance)
        if (sheet == "home-ad-observations" && state.homeStep() == HomeStep.Complete) {
            QtSheet("广告观察", state.targetName, { sheet = null }) {
                HomeAdObservations(state.adContext, state.adObservations, state.busy || state.deviceListBusy, ::openAd)
            }
        }
        if (sheet == "home-outcomes" && state.homeStep() == HomeStep.Complete) {
            QtSheet("已处理应用回溯", state.targetName, { sheet = null }, height = fullSheetHeight()) {
                val enabled = !state.busy && !state.deviceListBusy
                state.appOutcomes?.let { summary ->
                    HomeAppOutcomes(summary, state.device != null, !enabled, model::readAppOutcomes, ::openOutcomes)
                }
                QtTextButton("查看全部已处理", enabled = enabled) { openOutcomes(null) }
                HomePerformance(state, ::openPerformance)
            }
        }
        if (sheet == "app-install") PhoneAppInstallSheet(
            state, ::closePhoneAppInstall,
            pick = { openApkPicker(InstallPurpose.GENERAL, forAppList = true) },
            install = { plan -> phoneInstallSubmitted = model.installPhoneApp(plan) },
            reconcile = model::readInstallation,
        )
        if(sheet=="performance")performanceDrafts.SaveableStateProvider("performance:${state.outcomeDeviceKey}:${state.outcomeUser}") {
            PerformanceSheet(state,model,{sheet=performanceReturn;performanceReturn=null},{initializeConnection("performance");sheet="home-connect"})
        }
        if(sheet=="ad-observation" && adTarget!=null && adKind!=null)AdObservationSheet(adKind,adTarget,state.adContext,state.targetName,state.adObservations,
            state.busy,state.error,{result -> adSavePending=true;model.recordAdObservation(adTarget,adKind,result)},::closeAd)
        if (sheet == "devices") QtSheet("你的电视", "选择电视进行管理，左滑移除设备。", { sheet = null }) {
            fun choose(key: String?) {
                val previousDirectory = state.fileDirectory
                val previousTarget = state.selectedDevice?.identityKey ?: state.device?.key
                val next = {
                    model.selectDevice(key) {
                        val target = model.state.value.selectedDevice
                        host = target?.host.orEmpty(); port = target?.port?.toString() ?: "5555"
                        auto = target == null; pairing = false; pairCode = ""
                        val alreadyConnected = model.state.value.device?.key == key && key != null
                        connectionSource = if (alreadyConnected) null else route
                        connectionTarget = key
                        connectionDirectory = if (key != null && key == previousTarget) previousDirectory else home.quiet.mobile.adb.RemotePaths.DOWNLOAD
                        sheet = if (alreadyConnected) null else "home-connect"
                    }
                }
                if (state.device != null && state.device?.key != key) confirmation.ask(ConfirmationContent("切换电视？",
                    listOf("当前电视" to state.targetName, "切换到" to (key?.let { id -> state.devices.firstOrNull { it.identityKey == id }?.let { state.deviceLabel(id, it.model) } } ?: "添加电视")),
                    "结束当前手机连接，保留各台电视的配置和记录。", "切换电视", cancel = "保持当前", icon = Glyph.Tv),
                    valid = { !it.busy && !it.deviceListBusy && it.device?.key == state.device?.key }, action = next)
                else next()
            }
            if (state.devices.isEmpty()) Text("还没有保存的电视，连接并核对后会加入列表。", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            state.devices.forEach { d ->
                SavedTelevisionRow(d, state.deviceLabel(d.identityKey, d.model), state.selectedDevice?.identityKey == d.identityKey,
                    state.device?.key == d.identityKey, !state.busy && !state.deviceListBusy,
                    select = { choose(d.identityKey) }, rename = { renameDeviceKey = d.identityKey; deviceNameDraft = state.deviceLabel(d.identityKey, d.model); sheet = "device-name" },
                    remove = { confirmation.ask(ConfirmationContent("删除这台电视？", listOf("设备" to state.deviceLabel(d.identityKey, d.model)),
                        "仅移除手机设备档案，历史记录保留。电视上的应用、设置和授权不变。", "删除设备", cancel = "保留设备", tone = ConfirmationTone.Danger, icon = Glyph.Trash),
                        valid = { !it.busy && !it.deviceListBusy && it.devices.any { entry -> entry.identityKey == d.identityKey } }) { model.forgetDevice(d.identityKey) } })
                QtGap(QtSpacing.Related)
            }
            QtButton("添加电视", enabled = !state.busy && !state.deviceListBusy, icon = Glyph.Plus) { choose(null) }
            if (state.device != null || state.busy) { QtGap(QtSpacing.Related); QtTextButton("断开手机连接") { confirmation.disconnect(state, model) { sheet = null } } }
        }
        if (sheet == "device-name") QtSheet("备注名称", "", { sheet = "devices" }) {
            QtField("电视备注", deviceNameDraft, { deviceNameDraft = it.take(40) }, "例如：父母家客厅")
            QtGap()
            QtButton("保存备注", enabled = deviceNameDraft.isNotBlank() && !state.deviceListBusy) { renameDeviceKey?.let { key -> model.renameDevice(key, deviceNameDraft) { sheet = "devices" } } }
            QtTextButton("取消") { sheet = "devices" }
        }
        if (sheet == "feedback") QtSheet("反馈内容预览", "核对内容后，保存到手机并自行分享。", { sheet = null }) {
            Text(report, color = c.ink, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            QtGap()
            QtButton("保存反馈文件") { sheet = null; reportPicker.launch("QuietTV助手_问题反馈.txt") }
        }
        state.identityConflict?.let { conflict -> QtConfirmDialog(ConfirmationContent("设备身份发生变化",
            listOf("原设备" to "${conflict.previous.manufacturer}  ${conflict.previous.model}",
                "原系统" to "Android ${conflict.previous.release}  用户 ${conflict.previous.androidUser}",
                "当前设备" to "${conflict.candidate.manufacturer}  ${conflict.candidate.model}",
                "当前系统" to "Android ${conflict.candidate.release}  用户 ${conflict.candidate.user}"),
            if (conflict.candidate.uniqueIdentity) "核对后重新绑定，历史记录保留。" else "缺少稳定标识，仅建立本次只读连接。",
            if (conflict.candidate.uniqueIdentity) "重新绑定" else "只读连接", tone = ConfirmationTone.Warning, icon = Glyph.Warning),
            model::cancelIdentityChange) { if (model.state.value.identityConflict === conflict && !model.state.value.busy) model.confirmIdentityChange() } }
        selectedRecord?.let { id -> state.records.firstOrNull { it.id == id }?.let { record ->
            QtSheet(record.title, "${recordTime(record.updatedAt)}  ${recordStatus(record.state)}", { selectedRecord = null }) {
                QtGroup {
                    QtRow("执行结果", detail = record.detail)
                    QtRow("安卓用户", value = if (record.androidUser >= 0) record.androidUser.toString() else "尚未记录")
                    QtRow("操作目标", detail = record.target.ifBlank { "本次没有写入目标" })
                    QtRow("原状态", detail = record.baseline.ifBlank { "没有系统变更基线" })
                    QtRow("预期结果", detail = record.expected.ifBlank { "只读查询" }, last = true)
                }
                if (record.state == "UNKNOWN") { QtGap(QtSpacing.Related); QtNotice("指令可能已经发出，请重新连接并核对现场结果。此记录不会触发自动重发。", true) }
                if (record.kind == "APPLY_PERSONAL" && record.state == "UNKNOWN") { QtGap(); QtButton("查询原设置请求结果", enabled = state.device?.key == record.deviceKey && state.personalLink.status in setOf("READY_TO_LOAD", "READY", "SYNCED", "CONFLICT") && !state.busy) { model.reconcilePersonal(record.id) } }
                QtGap()
                QtButton("关闭") { selectedRecord = null }
            }
        } }
        LaunchedEffect(state.feedback) {
            state.feedback?.takeIf { sheet in setOf(null, "input", "power-menu") && route in setOf("home", "remote-control", "device", "app-detail", "tv-memos") }?.let {
                android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        LaunchedEffect(notice) { notice?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show(); notice = null } }
        ConfirmationHost(confirmation, state) { model.state.value }
      }
    }
}

@Composable private fun ToolsScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit, configureQuietTv: () -> Unit) {
    val c = LocalPrototypeColors.current
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> model.setControlNotification(granted) }
    val d = state.device
    val frame = state.tvBridge.frame
    val weatherInfo = frame?.domain("weatherInfo")
    val weatherVal = weatherInfo?.optString("weatherText").orEmpty().ifBlank { weatherInfo?.optString("locatedCity").orEmpty() }.takeIf(String::isNotBlank)
    val memoCount = frame?.domain("memos")?.optJSONArray("notes")?.length() ?: 0
    val bootVal = frame?.domain("boot")?.optString("bootLabel").orEmpty().takeIf(String::isNotBlank)
    val backupCount = frame?.domain("backup")?.optJSONArray("backups")?.length() ?: 0

    // 顶部电视摘要卡（直达设备信息，列表内不再重复放设备信息行）
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface)
            .clickable(role = Role.Button) { go("device") }
            .padding(QtSpacing.Content),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related),
    ) {
        QtIconBox(Glyph.Tv, color = QtTint.Blue, size = 44.dp, iconSize = 22.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
            Text(state.targetName, color = c.ink, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val infoLine = listOfNotNull(
                if (d != null) "已连接" else state.connectionStatus.label,
                d?.let { "Android ${it.release}" },
                state.deviceInfo?.storage?.let { "剩余 ${if (it.free >= 1073741824L) String.format(Locale.CHINA, "%.1f GB", it.free / 1073741824.0) else formatSize(it.free)}" },
            ).joinToString("  ")
            Text(infoLine, color = if (d != null) c.good else c.muted, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        QtIcon(Glyph.Chevron, color = c.muted, size = 16.dp)
    }

    QtGap(QtSpacing.Section); QtSection("电视模块"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("快捷控制", icon = Glyph.Tools, onClick = { go("personal-section-quick") })
        QtRow("儿童模式", value = if (frame?.bool("child", "childEnabled") == true) "已开启" else null, icon = Glyph.Child, color = QtTint.Orange, onClick = { go("personal-child") })
        QtRow("天气与定位", value = weatherVal, icon = Glyph.Sun, color = QtTint.Blue, onClick = { go("tv-weather") })
        QtRow("备忘录", value = if (memoCount > 0) "$memoCount 条" else null, icon = Glyph.Record, color = QtTint.Green, onClick = { go("tv-memos") })
        val showFolders = frame == null || frame.hasDomain("appFolders")
        QtRow("启动与信号源", value = bootVal, icon = Glyph.Plug, color = QtTint.Purple, last = !showFolders, onClick = { go("tv-inputs") })
        if (showFolders) QtRow("应用文件夹", icon = Glyph.Files, color = QtTint.Blue, last = true,
            value = frame?.domain("appFolders")?.let {
                if (it.optBoolean("enabled")) "${it.optJSONArray("folders")?.length() ?: 0} 个文件夹" else "已关闭"
            }, onClick = { go("tv-app-folders") })
    }

    QtGap(QtSpacing.Section); QtSection("电视管理"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("配置 QuietTV", value = "默认桌面与守护", icon = Glyph.Shield, color = QtTint.Green,
            enabled = !state.busy && !state.deviceListBusy, onClick = configureQuietTv)
        QtRow("文件", icon = Glyph.Files, color = QtTint.Orange, onClick = { go("files") })
        QtRow("备份与恢复", value = if (backupCount > 0) "$backupCount 份" else null, icon = Glyph.Record, color = QtTint.Green, onClick = { go("tv-backup") })
        QtRow("恢复中心", icon = Glyph.Restore, color = QtTint.Purple, onClick = { go("recovery") })
        val showCache = frame == null || frame.hasDomain("cache")
        if (showCache) QtRow("清除缓存", value = frame?.str("cache", "label")?.takeIf(String::isNotBlank),
            icon = Glyph.Trash, onClick = { go("tv-cache") })
        QtRow("电视更新与诊断", icon = Glyph.Download, color = QtTint.DarkGray, last = true, onClick = { go("tv-update") })
    }

    QtGap(QtSpacing.Section); QtSection("连接与记录"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("ADB 与守护", value = if (d != null) (state.connectionMethod?.label ?: "已连接") else null, icon = Glyph.Code, color = QtTint.Cyan, onClick = { go("adb") })
        QtRow("Tailscale 组网", icon = Glyph.Tailscale, color = QtTint.Charcoal, onClick = { go("remote") })
        QtRow("操作记录", value = "${state.records.size} 条", icon = Glyph.ActivityLog, color = QtTint.Orange, last = true, onClick = { go("records") })
    }

    QtGap(QtSpacing.Section); QtSection("助手设置"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("外观", value = if (state.preferences.followSystem) "跟随系统" else if (state.preferences.dark) "深色" else "浅色",
            icon = Glyph.Moon, color = QtTint.Indigo, onClick = { go("appearance") })
        QtRow("快捷控制通知", icon = Glyph.Bell, color = QtTint.Red, trailing = { QtSwitch(state.preferences.controlNotification, "快捷控制通知") { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else model.setControlNotification(enabled)
        } })
        QtRow("桌面小组件", icon = Glyph.Apps, color = QtTint.Blue, onClick = { home.quiet.mobile.ControlWidget.request(context) })
        QtRow("AI 助手", icon = Glyph.Ai, color = QtTint.Purple, onClick = { go("ai") })
        QtRow("助手更新与反馈", value = BuildConfig.VERSION_NAME, icon = Glyph.Update, color = QtTint.Gray,
            last = true, onClick = { go("assistant-support") })
    }
}
internal fun pageTitle(route: String) = personalCategories.firstOrNull { route == "personal-section-${it.first}" }?.second ?: mapOf("files" to "文件", "assistant-support" to "助手更新与反馈", "appearance" to "外观", "general-components" to "动态天气资源", "general-remote" to "组网组件", "connect" to "连接电视", "authorize" to "连接进度", "device" to "设备信息", "app-detail" to "应用详情", "file-detail" to "文件详情", "file-transfers" to "传输记录",
    "personal-child" to "儿童模式", "personal-wallpaper" to "桌面背景", "personal-wallpaper-media" to "壁纸素材", "personal-saver-media" to "屏保素材",
    "personal-home-background" to "首页背景", "personal-second-background" to "第二屏背景", "personal-section-quick" to "快捷控制", "personal-saver" to "屏保", "personal-display" to "桌面显示", "personal-greeting" to "问候语与头像", "personal-moviewall" to "电影海报来源", "personal-moviewall-feiniu" to "媒体服务器",
    "personal-moviewall-plex" to "Plex", "personal-moviewall-smb" to "NAS 共享文件夹（SMB）", "personal-icons" to "一键换图标", "app-icon-picker" to "更换图标", "tv-weather" to "天气设置", "tv-weather-location" to "天气位置", "tv-weather-city" to "手动选择位置", "tv-weather-sources" to "来源与服务", "tv-backup" to "桌面备份与恢复", "tv-inputs" to "启动与信号源", "tv-memos" to "电视备忘录", "tv-update" to "电视软件更新与诊断", "adb" to "ADB 与守护", "adb-close" to "关闭网络 ADB", "adb-guide" to "电视调试设置",
    "tv-app-folders" to "应用文件夹", "tv-app-folder-destination" to "移到文件夹", "tv-cache" to "清除缓存",
    "app-recommendations" to "停用建议", "recovery" to "恢复中心", "restore" to "恢复原桌面", "remote" to "Tailscale 组网", "remote-login" to "登录私有网络", "remote-bind" to "扫码绑定电视", "remote-tv-auth" to "电视入网授权", "remote-status" to "远程访问", "remote-check" to "远程连接检查", "ai" to "AI 助手", "ai-settings" to "模型设置", "remote-control" to "遥控器", "screenshot" to "屏幕截图",
    "records" to "操作记录", "about" to "关于", "updates" to "版本更新", "help" to "帮助反馈")[route] ?: "QuietTV 助手"
internal fun recordObject(record: TaskEntry): String? {
    val target = record.target.substringBefore('\n').trim()
    if (target.isBlank()) return null
    return when (record.kind) {
        "PUSH_FILE", "PULL_FILE", "DELETE_FILE", "READ_REMOTE_APK" -> target.substringAfterLast('/').replaceFirst(Regex("^quiet-upload-[a-f0-9-]{36}-"), "")
        "PACKAGE_ACTION" -> target.substringBefore('/')
        "INSTALL_APK", "CONFIGURE_HOME", "RESTORE_HOME" -> target.substringBefore("  ")
        else -> null
    }
}
internal fun recordTime(value: Long) = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(value))
internal fun recordStatus(value: String) = when (value) { "COMPLETED" -> "已完成"; "FAILED", "NOT_COMPLETED" -> "未完成"; "PARTIAL" -> "部分完成"; "WAITING_USER" -> "待系统确认"; "UNKNOWN" -> "结果待核对"; "INTERRUPTED" -> "已中断"; "AUTHORIZING" -> "等待授权"; "READING" -> "正在读回"; else -> "进行中" }
