package home.quiet.mobile.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

/** A single, serial, traditional TCP ADB session. No automatic retry or writes. */
class AdbClient(private val tlsUpgrade: ((Socket, AdbIdentity, Endpoint) -> Socket)? = null,
    private val transport: ((Endpoint) -> Socket)? = null) : Closeable {
    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false
    @Volatile private var mirrorStreams: AdbMultiplexer? = null
    private var nextId = 1
    private var maxPayload = 4096
    private var inspectedApi = 17
    @Volatile var tlsNegotiated = false
        private set
    fun connect(endpoint: Endpoint, identity: AdbIdentity, requireTls: Boolean = false, awaitingAuthorization: () -> Unit) {
        check(!closed && socket == null) { "连接已停止，请创建新会话" }
        val connection = transport?.invoke(endpoint) ?: Socket()
        socket = connection
        try {
            if (closed) throw IOException("连接已取消")
            if (!connection.isConnected) connection.connect(InetSocketAddress(endpoint.host, endpoint.port), 8000)
            connection.soTimeout = 60000
            connection.tcpNoDelay = true
            send(AdbPacket(AdbPacket.CNXN, 0x01000000, 4096, "host::\u0000".toByteArray()))
            var challenges = 0
            var encrypted = false
            while (true) {
                val packet = receive()
                when (packet.command) {
                    AdbPacket.CNXN -> { require(!requireTls || encrypted) { "配对后的连接端口未提供 TLS，请核对连接端口" }; require(packet.arg1 in 1..AdbPacket.MAX_PAYLOAD) { "ADB 最大帧长无效" }; maxPayload = minOf(packet.arg1, 65536); socket?.soTimeout = 15000; return }
                    AdbPacket.AUTH -> {
                        require(!encrypted && !requireTls) { "此端口要求传统授权，请核对无线调试连接端口" }
                        require(packet.arg0 == 1 && packet.payload.size == 20) { "ADB 认证响应无效" }
                        when (++challenges) {
                            1 -> send(AdbPacket(AdbPacket.AUTH, 2, 0, identity.sign(packet.payload)))
                            2 -> { awaitingAuthorization(); send(AdbPacket(AdbPacket.AUTH, 3, 0, identity.publicKey())) }
                            else -> throw IOException("电视未接受授权，请在电视上核对调试确认框")
                        }
                    }
                    AdbPacket.STLS -> {
                        val upgrade = tlsUpgrade ?: throw IOException("此客户端未配置 TLS 配对连接通道")
                        require(!encrypted && packet.arg0 == 0x01000000) { "TLS 握手版本或状态无效" }
                        send(AdbPacket(AdbPacket.STLS, 0x01000000, 0))
                        socket = upgrade(connection, identity, endpoint); encrypted = true; tlsNegotiated = true
                    }
                    else -> throw IOException("目标未返回有效 ADB 握手，请核对调试端口")
                }
            }
        } catch (failure: Exception) { close(); throw failure }
    }
    private fun send(packet: AdbPacket) = packet.writeTo(requireNotNull(socket).getOutputStream())
    private fun receive() = AdbPacket.readFrom(requireNotNull(socket).getInputStream())

    private fun openService(service: String): AdbStream {
        require(service.toByteArray().size < 4096 && !service.contains('\u0000'))
        mirrorStreams?.let { return it.open(service) }
        val id = nextId++
        send(AdbPacket(AdbPacket.OPEN, id, 0, "$service\u0000".toByteArray()))
        var latePackets = 0
        var lateCloses = 0
        while (true) {
            val p = receive()
            if (p.arg1 in 1 until id && p.command == AdbPacket.CLSE) {
                require(++lateCloses <= 4096) { "ADB 过期流响应过多" }; continue
            }
            if (p.arg1 in 1 until id && p.command in setOf(AdbPacket.WRTE, AdbPacket.OKAY)) {
                require(++latePackets <= 16) { "ADB 过期流响应过多" }; continue
            }
            require(p.arg1 == id) { "ADB 会话标识不匹配" }
            if (p.command == AdbPacket.CLSE) throw AdbServiceUnavailable()
            require(p.command == AdbPacket.OKAY && p.arg0 > 0) { "ADB 流打开响应无效" }
            return AdbStream(id, p.arg0, maxPayload, ::send, ::receive)
        }
    }
    private fun serviceBytes(service: String, limit: Int): ByteArray = openService(service).use { stream ->
        val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while (true) { val n = stream.input.read(buffer); if (n == -1) break
            require(out.size() + n <= limit) { "ADB 响应大小超限" }; out.write(buffer, 0, n)
        }; out.toByteArray()
    }
    private fun readShell(command: String, limit: Int = 1024 * 1024) = serviceBytes("shell:$command", limit).toString(Charsets.UTF_8).trim()
    private fun checked(command: String, limit: Int = 1024 * 1024): String {
        val marker = "QT" + UUID.randomUUID().toString().replace("-", "")
        val raw = readShell("( $command ); __qt_rc=$?; echo; echo \"$marker:" + "$" + "__qt_rc\"", limit)
        val result = Regex("(?:^|\\r?\\n)" + marker + ":([0-9]{1,3})$").find(raw)
            ?: throw IOException("电视没有返回可核对的退出状态，结果待核对")
        val code = result.groupValues[1].toInt()
        if (code != 0) throw CommandRejectedException(code, diagnosticCode(raw.substring(0,result.range.first)))
        return raw.substring(0, result.range.first).trim()
    }
    /** A real transport deadline: closes blocked reads/writes, not just a coroutine wrapper. */
    @Synchronized internal fun <T> performanceDeadline(timeoutMs: Long = 60_000, block: () -> T): T =
        transportDeadline(timeoutMs, block)

    private fun <T> transportDeadline(timeoutMs: Long, block: () -> T): T {
        require(timeoutMs in 1..60_000)
        val timer = java.util.Timer("quiet-adb-deadline", true)
        val timeout = object : java.util.TimerTask() { override fun run() { close() } }
        timer.schedule(timeout, timeoutMs)
        try { return block() } finally { timeout.cancel(); timer.cancel() }
    }
    @Synchronized fun performanceQuery(query: PerformanceQuery, user: Int = 0, pkg: String = "", pid: Int = 0): String {
        require(user >= 0)
        val command = when (query) {
            PerformanceQuery.CPU -> "cat /proc/stat"
            PerformanceQuery.MEMORY -> "cat /proc/meminfo"
            PerformanceQuery.BOOT -> "cat /proc/sys/kernel/random/boot_id"
            PerformanceQuery.FOREGROUND -> "dumpsys activity activities"
            PerformanceQuery.HOME -> "cmd package resolve-activity --brief --user $user -a android.intent.action.MAIN -c android.intent.category.HOME"
            PerformanceQuery.PACKAGE_UIDS -> "pm list packages -U --user $user"
            PerformanceQuery.PROCESSES -> "ps -A -o UID,PID,NAME"
            PerformanceQuery.PSS -> { require(pid in 1..4194304); "dumpsys meminfo $pid" }
            PerformanceQuery.PACKAGE -> "dumpsys package ${PackageState.packageName(pkg)}"
            PerformanceQuery.PROCESS_STAT -> { require(pid in 1..4194304); "cat /proc/$pid/stat" }
        }
        return try { checked(command, query.limit) } catch(e:IllegalArgumentException) {
            if(e.message=="ADB 响应大小超限")throw PerformanceQueryUnavailable() else throw e
        }
    }
    @Synchronized fun listDirectory(path: String): List<RemoteFile> {
        RemotePaths.directory(path)
        checkDirectory(path)
        val files = openService("sync:").use { SyncProtocol(it.input, it.output).list(path) }
        // Legacy LIST can end without entries when a mount disappears. Recheck before showing empty.
        if (files.isEmpty()) checkDirectory(path)
        return files
    }
    @Synchronized fun listDownload(): List<RemoteFile> = listDirectory(RemotePaths.DOWNLOAD)
    private fun checkDirectory(path: String) {
        val quoted = RemotePaths.quote(path)
        val status = checked("if test ! -d $quoted; then echo QT_DIR_UNAVAILABLE; elif test ! -r $quoted || test ! -x $quoted; then echo QT_DIR_DENIED; elif (cd $quoted && ls -a . >/dev/null 2>&1); then echo QT_DIR_OK; else echo QT_DIR_DENIED; fi")
        when (status) {
            "QT_DIR_OK" -> Unit
            "QT_DIR_DENIED" -> throw DirectoryAccessException("无权限读取此目录，请选择其他目录")
            "QT_DIR_UNAVAILABLE" -> throw DirectoryAccessException("目录不存在、未挂载或不可访问，请返回上一级核对")
            else -> throw IOException("目录可读状态无法核对，未将其显示为空目录")
        }
    }
    @Synchronized fun pullDownload(path: String, output: OutputStream, limit: Long, progress: (Long) -> Unit): Long {
        RemotePaths.download(path)
        return openService("sync:").use { SyncProtocol(it.input, it.output).receive(path, output, limit, progress) }
    }
    @Synchronized fun pushNewDownload(name: String, input: InputStream, length: Long, progress: (Long) -> Unit): String {
        RemotePaths.name(name)
        require(name.startsWith("quiet-upload-")) { "上传必须使用助手新建文件名" }
        val path = "/sdcard/Download/$name"
        checked("test -d /sdcard/Download && test ! -e " + RemotePaths.quote(path))
        openService("sync:").use { SyncProtocol(it.input, it.output).send(path, input, length, progress) }
        return path
    }
    /** Session-specific helper. The upstream cleanup process unlinks its own classpath. */
    @Synchronized internal fun startMirrorServer(scid: String, helper: ByteArray, user: Int, softwareEncoder: Boolean): AdbStream {
        require(scid.matches(Regex("[0-7][0-9a-f]{7}")))
        val digest = MessageDigest.getInstance("SHA-256").digest(helper).joinToString("") { "%02x".format(it) }
        require(digest == home.quiet.mobile.mirror.MirrorWire.SHA256) { "画面组件校验失败" }
        val path = "/data/local/tmp/quiet-mobile-mirror-$scid.jar"
        assertCurrentUser(user)
        checked("test ! -e $path")
        try {
            openService("sync:").use { SyncProtocol(it.input, it.output).send(path, helper.inputStream(), helper.size.toLong()) {} }
            val readback = ByteArrayOutputStream(helper.size)
            openService("sync:").use { SyncProtocol(it.input, it.output).receive(path, readback, helper.size.toLong()) {} }
            require(readback.toByteArray().contentEquals(helper)) { "电视端画面组件校验失败" }
            checked("chmod 444 $path")
            assertCurrentUser(user)
            check(mirrorStreams == null)
            requireNotNull(socket).soTimeout = 0
            mirrorStreams = AdbMultiplexer(nextId, maxPayload, ::send, ::receive)
            val codec = if (!softwareEncoder) "" else if (inspectedApi < 29) "video_encoder=OMX.google.h264.encoder " else "video_encoder=c2.android.avc.encoder "
            return openService("shell:CLASSPATH=$path exec app_process / com.genymobile.scrcpy.Server " +
                "${home.quiet.mobile.mirror.MirrorWire.VERSION} scid=$scid tunnel_forward=true send_device_meta=false " +
                "audio=false video_codec=h264 max_size=1280 max_fps=30 video_bit_rate=3000000 " +
                codec + "video_codec_options=i-frame-interval=2 power_on=false clipboard_autosync=false log_level=warn")
        } catch (failure: Exception) {
            runCatching { checked("rm -f $path") }
            throw failure
        }
    }

    @Synchronized internal fun openMirrorSocket(scid: String): AdbStream {
        require(scid.matches(Regex("[0-7][0-9a-f]{7}")))
        return openService("localabstract:scrcpy_$scid")
    }

    @Synchronized fun screenshot(): ByteArray {
        val bytes = serviceBytes("exec:screencap -p", 32 * 1024 * 1024)
        if (bytes.size < 24 || !bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(-119,80,78,71,13,10,26,10)))
            throw CaptureUnavailableException()
        return bytes
    }
    @Synchronized fun screenPower() = ScreenPower.parse(checked("dumpsys power"))
    @Synchronized fun power(command: PowerCommand, before: ScreenPower, api: Int) {
        when (command) {
            PowerCommand.Sleep -> {
                if (api < 20) require(before == ScreenPower.Awake) { "无法核对亮屏状态" }
                if (api < 20) checked("input keyevent 26") else try {
                    checked("input keyevent 223")
                } catch (error: CommandRejectedException) {
                    if (!error.diagnostic.equals("Unknown keycode", true) || screenPower() != ScreenPower.Awake) throw error
                    checked("input keyevent 26")
                }
            }
            PowerCommand.Wake -> {
                if (api < 20) require(before == ScreenPower.Asleep) { "无法核对待机状态" }
                checked(if (api < 20) "input keyevent 26" else "input keyevent 224")
            }
            PowerCommand.Restart -> checked("reboot")
            PowerCommand.Shutdown -> checked("reboot -p")
        }
    }
    @Synchronized fun activeMac(host: String): String? {
        val routes = readShell("ip -o -4 addr show")
        val iface = routes.lineSequence().map { it.trim().split(Regex("""\s+""")) }
            .firstOrNull { it.size >= 4 && it[2] == "inet" && it[3].substringBefore('/') == host }
            ?.get(1)?.substringBefore('@')?.takeIf { it.matches(Regex("[a-zA-Z0-9_.-]{1,15}")) } ?: return null
        return readShell("cat /sys/class/net/$iface/address").trim().takeIf(NetworkWake::validMac)
    }
    @Synchronized fun displayInfo() = listOf("wm size", "wm density").map { command ->
        Regex("""(?m)^(?:Physical|Override) (?:size|density): ([0-9x]+)""").findAll(readShell(command)).lastOrNull()?.groupValues?.get(1)
    }
    @Synchronized fun openSettings(destination: TvSettings, user: Int, api: Int) {
        val scope = if (api >= 17) "--user $user " else ""
        val result = checked("am start -W ${scope}-a android.settings.${destination.action}")
        if (result.contains("Error", true) || result.contains("Exception")) throw CommandRejectedException(1, "电视未提供此设置入口")
    }
    @Synchronized fun sleepTimeout(user: Int) = checked("settings --user $user get system screen_off_timeout").toLongOrNull()
    @Synchronized fun setSleepTimeout(user: Int, minutes: Int) {
        require(minutes in listOf(1, 5, 15, 30, 60))
        checked("settings --user $user put system screen_off_timeout ${minutes * 60000}")
        check(sleepTimeout(user) == minutes * 60000L) { "休眠时间未读回，请核对电视设置" }
    }
    @Synchronized fun systemBackgroundCleanup() {
        checked("am kill-all")
    }
    @Synchronized fun onlyUser(user: Int) = Regex("""UserInfo\{(\d+):""")
        .findAll(checked("pm list users")).map { it.groupValues[1].toInt() }.toList() == listOf(user)
    @Synchronized fun supportsCacheOnly() = readShell("pm help").lineSequence().any {
        it.trimStart().removePrefix("pm ").startsWith("clear ") && it.contains("--cache-only")
    }
    @Synchronized fun clearCache(pkg: String, user: Int) {
        PackageState.packageName(pkg)
        check(supportsCacheOnly()) { "此电视未提供单应用缓存清理" }
        check(checked("pm clear --user $user --cache-only $pkg").lineSequence().any { it.trim() == "Success" }) { "电视未确认清理缓存" }
    }
    @Synchronized fun key(key: RemoteKey) { checked("input keyevent ${key.code}") }
    @Synchronized fun text(value: String) {
        require(value.length in 1..200 && value.all { it.code in 32..126 } && !value.contains("%s")) { "当前输入通道仅支持 1 至 200 个英文、数字与常规符号，中文需电视输入接口" }
        checked("input text " + RemotePaths.quote(value.replace(" ", "%s")))
    }
    /** Fixed provider operations over an already authorized ADB session; no arbitrary shell or URL. */
    @Synchronized fun componentCall(pkg: String, user: Int, method: String = "state", arg: String? = null): org.json.JSONObject {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        require(method in setOf("state", "download", "cancel", "uninstall", "wallpaper", "phone-session", "remote-state", "remote-start", "remote-pause", "remote-login", "remote-offer"))
        if(method in setOf("download","cancel")) require(arg in setOf("weather","tailscale")) else if(method == "uninstall") require(arg == "weather") else if(method == "wallpaper") require(arg in setOf("fixed","weather")) else require(arg == null)
        assertCurrentUser(user)
        val output = checked("content call --user $user --uri content://$pkg.components --method $method" + if(arg == null) "" else " --arg $arg",262144)
        val encoded = Regex("result=([A-Za-z0-9+/=]+)").find(output)?.groupValues?.get(1)
            ?: throw java.io.IOException("电视组件接口不可用，请安装支持组件下载的 QuietTV 后重新核对")
        val json = org.json.JSONObject(android.util.Base64.decode(encoded,android.util.Base64.DEFAULT).toString(Charsets.UTF_8))
        require(json.getInt("protocol") == 1 && json.getString("packageName") == pkg) { "组件回执不属于当前电视应用" }
        return json
    }
    /** Opens a bounded ADB TCP tunnel to the TV's local PhoneSettingsServer (127.0.0.1:port). */
    @Synchronized internal fun openTcp(port: Int, host: String? = null): AdbStream {
        require(port in 1..65535)
        return openService("tcp:$port")
    }
    /** Explicit QuietTV 2.1.1 desktop guard / maintenance ADB operations over the already authorized session. */
    @Synchronized fun grantSecureSettings(pkg: String, user: Int, api: Int) {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        assertCurrentUser(user)
        val userArg = if (api >= 23) "--user $user " else ""
        checked("pm grant ${userArg}$pkg android.permission.WRITE_SECURE_SETTINGS")
        if (api >= 21) runCatching { checked("appops set ${if (api >= 23) "--user $user " else ""}$pkg GET_USAGE_STATS allow") }
    }
    @Synchronized fun inspectHomeGuard(pkg: String, user: Int, api: Int): org.json.JSONObject? {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        assertCurrentUser(user)
        val userArg = if (api >= 17) "--user $user " else ""
        val raw = try {
            checked("am broadcast ${userArg}-n $pkg/.HomeGuardSetupReceiver -a $pkg.CONFIGURE_HOME_GUARD --ei user $user --ez inspect true", 262144)
        } catch (_: CommandRejectedException) { return null }
        val (code, data) = parseBroadcastReply(raw)
        if (code != -1 || !data.startsWith("{")) return null
        return runCatching { org.json.JSONObject(data) }.getOrNull()
    }
    @Synchronized fun configureHomeGuard(
        pkg: String, user: Int, api: Int, home: String? = null, enable: Boolean = false,
        resume: Boolean = false, keepAdb: Boolean? = null, adbPort: Int? = null,
        adbOnly: Boolean = false, pause: Boolean = false,
    ): Pair<Boolean, String> {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        if (home != null) PackageState.component(home)
        if (adbPort != null) require(adbPort in 1..65535)
        assertCurrentUser(user)
        val args = StringBuilder("am broadcast ")
        if (api >= 17) args.append("--user ").append(user).append(' ')
        args.append("-n ").append(pkg).append("/.HomeGuardSetupReceiver -a ").append(pkg).append(".CONFIGURE_HOME_GUARD --ei user ").append(user)
        if (pause) args.append(" --ez pause true")
        else if (adbOnly) {
            args.append(" --ez adb_only true --ez keep_adb ").append(keepAdb == true)
            if (keepAdb == true && adbPort != null) args.append(" --ei adb_port ").append(adbPort)
        } else {
            if (enable) args.append(" --ez enable true")
            if (resume) args.append(" --ez resume true")
            if (home != null) args.append(" --es home ").append(RemotePaths.quote(home))
            if (keepAdb != null) args.append(" --ez keep_adb ").append(keepAdb)
            if (keepAdb == true && adbPort != null) args.append(" --ei adb_port ").append(adbPort)
        }
        val raw = checked(args.toString(), 262144)
        val (code, data) = parseBroadcastReply(raw)
        return (code == -1) to data
    }
    @Synchronized fun inspectMaintenance(pkg: String, user: Int, api: Int): org.json.JSONObject? {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        assertCurrentUser(user)
        val userArg = if (api >= 17) "--user $user " else ""
        val raw = try {
            checked("am broadcast ${userArg}-n $pkg/.DeviceMaintenanceReceiver -a $pkg.DEVICE_MAINTENANCE --ei user $user --es operation inspect", 262144)
        } catch (_: CommandRejectedException) { return null }
        val (code, data) = parseBroadcastReply(raw)
        if (code != -1 || !data.startsWith("{")) return null
        return runCatching { org.json.JSONObject(data) }.getOrNull()
    }
    @Synchronized fun runMaintenance(pkg: String, user: Int, api: Int, operation: String, resume: Boolean = false): Pair<Boolean, String> {
        require(pkg in setOf("home.quiet.tv", "com.coocaa.quiettv", "home.quiet.tv.scopeqa") && user >= 0)
        require(operation in setOf("proxy_repair", "boot_home_reconcile"))
        assertCurrentUser(user)
        val userArg = if (api >= 17) "--user $user " else ""
        val extra = if (resume) " --ez resume true" else ""
        val raw = checked("am broadcast ${userArg}-n $pkg/.DeviceMaintenanceReceiver -a $pkg.DEVICE_MAINTENANCE --ei user $user --es operation $operation$extra", 262144)
        val (code, data) = parseBroadcastReply(raw)
        return (code == -1) to data
    }
    @Synchronized fun assertCurrentUser(expected: Int) {
        require(currentUser() == expected) { "电视当前用户已变化，请重新连接并核对" }
    }

    @Synchronized internal fun probeCurrentUser(expected: Int, timeoutMs: Long = 2500): Boolean {
        if (closed || socket == null) return false
        return try {
            transportDeadline(timeoutMs) { currentUser() == expected }
        } catch (_: Exception) {
            false
        }
    }
    @Synchronized fun packageState(pkg: String, user: Int): PackageState? {
        PackageState.packageName(pkg); require(user >= 0)
        val names = checked("pm list packages -u " + (if(inspectedApi>=17) "--user $user " else { require(user==0); "" }) + pkg).lineSequence().filter { it.isNotBlank() }.map {
            require(it.startsWith("package:")) { "包列表响应无法核对" }; PackageState.packageName(it.removePrefix("package:"))
        }.toList()
        if (pkg !in names) return null
        val dump = checked("dumpsys package $pkg")
        // A package retained by the system can be absent for this user. Never equate that with deletion.
        val paths = checked("pm path $pkg").lineSequence().filter { it.isNotBlank() }.map {
            require(it.startsWith("package:")) { "安装包路径响应无法核对" }; PackageState.apkPath(it.removePrefix("package:"))
        }.toList()
        require(paths.size in 1..100) { "安装包路径无法核对" }
        return PackageState.parseDump(pkg, user, dump, paths, inspectedApi)
    }
    @Synchronized fun pullInstalledApk(path: String, output: OutputStream, progress: (Long) -> Unit = {}): Long {
        PackageState.apkPath(path)
        return openService("sync:").use { SyncProtocol(it.input, it.output).receive(path, output, 512L * 1024 * 1024, progress) }
    }
    @Synchronized fun installedApkHash(path: String): String? {
        PackageState.apkPath(path)
        val result = try { checked("sha256sum " + RemotePaths.quote(path)) } catch (_: CommandRejectedException) { return null }
        return Regex("^([0-9a-fA-F]{64})\\s+\\*?" + Regex.escape(path) + "$").matchEntire(result)?.groupValues?.get(1)?.lowercase()
    }
    @Synchronized fun packageMetadata(helper: ByteArray, user: Int, beforeStage: (String, String, String) -> Unit): List<PackageMetadata> {
        require(user >= 0 && helper.size in 1..131072)
        val hash = MessageDigest.getInstance("SHA-256").digest(helper).joinToString("") { "%02x".format(it) }
        val path = "/data/local/tmp/quiet-mobile-query-$hash.jar"
        val quoted = RemotePaths.quote(path)
        try {
            val present = checked("if test -e $quoted; then echo PRESENT; else echo MISSING; fi")
            require(present in setOf("PRESENT", "MISSING"))
            if (present == "MISSING") {
                beforeStage(path, "临时只读查询工具不存在", "bytes=${helper.size} sha256=$hash  不安装应用或更改包状态")
                openService("sync:").use { SyncProtocol(it.input, it.output).send(path, helper.inputStream(), helper.size.toLong()) {} }
            }
            val readback = ByteArrayOutputStream()
            openService("sync:").use { SyncProtocol(it.input, it.output).receive(path, readback, helper.size.toLong()) {} }
            require(readback.toByteArray().contentEquals(helper)) { "电视查询工具内容不匹配，停止执行" }
            assertCurrentUser(user)
            val raw = checked("CLASSPATH=$quoted app_process / home.quiet.mobile.query.PackageQuery $user", 4 * 1024 * 1024)
            val result = parsePackageMetadata(raw, user)
            assertCurrentUser(user)
            return result
        } catch (_: CommandRejectedException) { throw MetadataUnavailableException() }
    }
    @Synchronized fun storageSpace(): StorageSpace? {
        val result = try { checked("df -k /data") } catch (_: CommandRejectedException) { return null }
        val row = result.lineSequence().map { it.trim().split(Regex("\\s+")) }.lastOrNull {
            it.size >= 4 && it[1].toLongOrNull() != null && it[2].toLongOrNull() != null && it[3].toLongOrNull() != null
        } ?: return null
        val total = row[1].toLong(); val free = row[3].toLong()
        if (total !in 1..Long.MAX_VALUE / 1024 || free !in 0..total) return null
        return StorageSpace(total * 1024, free * 1024)
    }
    @Synchronized fun supportedAbis(): List<String> {
        val list = readShell("getprop ro.product.cpu.abilist").trim().ifEmpty { readShell("getprop ro.product.cpu.abi").trim() }
        val values = list.split(',').map { it.trim() }.distinct()
        require(values.isNotEmpty() && values.all { it in setOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64") }) { "电视实际系统架构无法核对" }
        return values
    }
    @Synchronized fun installSpace(): Long {
        if(inspectedApi<21)return legacyInstallSpace(checked("df /data"))
        val output = try { checked("df -k /data") } catch(_:CommandRejectedException) { "" }
        val lines = output.lineSequence().map { it.trim().split(Regex("\\s+")) }.toList()
        val row = lines.lastOrNull { it.size >= 4 && it[1].toLongOrNull() != null && it[2].toLongOrNull() != null && it[3].toLongOrNull() != null }
            ?: return legacyInstallSpace(checked("df /data"))
        return requireNotNull(row[3].toLongOrNull()).also { require(it >= 0 && it <= Long.MAX_VALUE / 1024) } * 1024
    }
    @Synchronized fun defaultHome(user: Int, api: Int): String? {
        require(user >= 0)
        if (api < 24) return null // older default-HOME routes require firmware-specific evidence.
        val output = try { checked("cmd package resolve-activity --brief --user $user -a android.intent.action.MAIN -c android.intent.category.HOME") }
            catch (_: CommandRejectedException) { return null }
        val components = output.lineSequence().map { it.trim() }.filter { '/' in it && it.none(Char::isWhitespace) }.toList()
        return components.singleOrNull()?.let(PackageState::component)?.takeUnless { it.contains("ResolverActivity") }
    }
    @Synchronized fun canSetHome(api: Int): Boolean = api >= 24 && Regex("(?m)^\\s*set-home-activity(?:\\s|$)").containsMatchIn(readShell("cmd package help"))
    @Synchronized fun setHome(component: String, user: Int) {
        PackageState.component(component); require(user >= 0)
        checked("cmd package set-home-activity --user $user " + RemotePaths.quote(component))
    }
    @Synchronized fun homeSettings(user:Int,api:Int):String? {
        require(user>=0)
        if(api<24)return null
        val raw=try { checked("cmd package resolve-activity --brief --user $user -a android.settings.HOME_SETTINGS") }
            catch(_:CommandRejectedException){return null}
        return raw.lineSequence().map{it.trim()}.filter{'/' in it && it.none(Char::isWhitespace)}.singleOrNull()
            ?.let { runCatching { PackageState.component(it) }.getOrNull() }
            ?.takeIf{it.substringBefore('/') in setOf("com.android.settings","com.android.tv.settings") && !it.contains("ResolverActivity")}
    }
    @Synchronized fun firmwareBuild():String = checked("getprop ro.build.display.id").filter{it.code in 32..126}.take(160)
    @Synchronized fun bootSample(user: Int): Triple<String?, Long?, String?> {
        require(user >= 0); assertCurrentUser(user)
        val id = try { checked("cat /proc/sys/kernel/random/boot_id", 256).takeIf { it.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")) } } catch (_: CommandRejectedException) { null }
        val uptime = try { checked("cat /proc/uptime", 256).substringBefore(' ').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.toLong() } catch (_: CommandRejectedException) { null }
        val activities = checked("dumpsys activity activities")
        val packages = Regex("(?m)^.*(?:mResumedActivity|mFocusedActivity):[^\\r\\n]*\\bu$user\\s+([A-Za-z_][A-Za-z0-9_.]*)/")
            .findAll(activities).map { it.groupValues[1] }.distinct().toList()
        return Triple(id, uptime, packages.singleOrNull())
    }
    @Synchronized fun stageApk(id: String, input: InputStream, bytes: Long, progress: (Long) -> Unit): String {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        val path = "/data/local/tmp/quiet-mobile-$id.apk"
        checked("test -d /data/local/tmp && test ! -e " + RemotePaths.quote(path))
        openService("sync:").use { SyncProtocol(it.input, it.output).send(path, input, bytes, progress) }
        return path
    }
    @Synchronized fun stagedApkHash(path: String, bytes: Long): String {
        require(path.matches(Regex("/data/local/tmp/quiet-mobile-[a-f0-9-]{36}\\.apk")))
        val digest = MessageDigest.getInstance("SHA-256")
        val sink = object : OutputStream() { override fun write(b: Int) { digest.update(b.toByte()) }
            override fun write(b: ByteArray, offset: Int, count: Int) { digest.update(b, offset, count) } }
        val count = openService("sync:").use { SyncProtocol(it.input, it.output).receive(path, sink, bytes) {} }
        require(count == bytes) { "电视安装包读回长度不一致" }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    @Synchronized fun assertInstallUser(api:Int,user:Int) { installUserArguments(api,user,if(api in 16..20)readShell("pm list users") else "") }
    @Synchronized fun installStagedApk(path: String, api: Int, user: Int) {
        require(path.matches(Regex("/data/local/tmp/quiet-mobile-[a-f0-9-]{36}\\.apk")) && user >= 0)
        val arguments=installUserArguments(api,user,if(api in 16..20)readShell("pm list users") else "")
        val output = try { checked("pm install -r " + arguments + RemotePaths.quote(path)) }
            catch(e:CommandRejectedException) { if(e.diagnostic.startsWith("INSTALL_"))throw InstallRejectedException(e.diagnostic);throw e }
        diagnosticCode(output).takeIf{it.startsWith("INSTALL_")}?.let{throw InstallRejectedException(it)}
        require(output.lineSequence().any { it.trim() == "Success" }) { "系统未确认安装成功，保留结果待核对" }
    }
    @Synchronized fun packageCommands(): Set<String> {
        val output = readShell("pm help")
        return setOf("enable", "disable", "disable-user", "disable-until-used", "default-state", "uninstall", "install-existing").filter { name ->
            Regex("(?m)^\\s*(?:pm )?" + Regex.escape(name) + "(?:\\s|$)").containsMatchIn(output)
        }.toSet() + if (output.lineSequence().any { it.trimStart().removePrefix("pm ").startsWith("clear ") && it.contains("--cache-only") }) setOf("clear-cache-only") else emptySet()
    }
    @Synchronized fun roleProtection(pkg: String, user: Int): Pair<Boolean, List<String>> {
        PackageState.packageName(pkg); require(user >= 0)
        val reasons = mutableListOf<String>(); var complete = true
        for (name in listOf("default_input_method", "enabled_input_methods", "enabled_accessibility_services")) {
            val value = try { checked("settings --user $user get secure $name") } catch (_: CommandRejectedException) { complete = false; continue }
            if (value.isBlank() || value == "null") continue
            val components = value.split(':').map { it.substringBefore(';') }
            if (components.any { !it.matches(Regex("[A-Za-z_][A-Za-z0-9_.]*/[A-Za-z_.$][A-Za-z0-9_.$]*")) }) { complete = false; continue }
            if (components.any { it.substringBefore('/') == pkg }) reasons.add(if (name == "enabled_accessibility_services") "正在启用的无障碍或守护服务" else "正在使用或启用的输入法")
        }
        val admins = try { checked("dumpsys device_policy") } catch (_: CommandRejectedException) { complete = false; "" }
        if (!admins.contains("Device Policy Manager") && !admins.contains("Can't find service: device_policy")) complete = false
        if (devicePolicyProtectsPackage(admins, pkg)) reasons.add("设备管理服务中存在此应用")
        return complete to reasons.distinct()
    }
    @Synchronized fun startApplication(component: String, user: Int, api: Int) {
        PackageState.component(component); require(user >= 0 && (api >= 17 || user == 0))
        val out = try { checked("am start -W " + (if (api >= 17) "--user $user " else "") + "-n " + RemotePaths.quote(component) + " -a android.intent.action.MAIN") }
            catch(e:CommandRejectedException) { throw OpenRejectedException() }
        if(out.contains("Error:") || out.contains("Exception"))throw OpenRejectedException()
        repeat(5) { attempt ->
            if(foregroundMatches(component,user,api))return
            if(attempt<4)Thread.sleep(200)
        }
        throw ForegroundUnconfirmedException()
    }
    @Synchronized fun foregroundMatches(component:String,user:Int,api:Int):Boolean =
        foregroundMatches(readShell("dumpsys activity activities"),component,user,api)

    @Synchronized fun stopApplication(pkg: String, user: Int, api: Int) {
        PackageState.packageName(pkg); require(user >= 0 && (api >= 17 || user == 0))
        checked("am force-stop " + (if (api >= 17) "--user $user " else "") + pkg)
    }
    @Synchronized fun setApplicationEnabled(pkg: String, value: Int, user: Int, api: Int) {
        PackageState.packageName(pkg); require(user >= 0 && (api >= 17 || user == 0))
        val command = when (value) { 0 -> "default-state"; 1 -> "enable"; 2 -> "disable"; 3 -> "disable-user"; 4 -> "disable-until-used"; else -> error("不支持的启用状态") }
        require(command in packageCommands()) { "本机没有匹配原状态的启用命令，停止修改" }
        checked("pm $command " + (if (api >= 17) "--user $user " else "") + pkg)
    }
    @Synchronized fun uninstallCurrentUser(pkg: String, user: Int, api: Int) {
        PackageState.packageName(pkg); require(api >= 17 && user >= 0 && "uninstall" in packageCommands()) { "本机当前用户卸载能力尚未核对" }
        val output = checked("pm uninstall --user $user $pkg")
        require(output.lineSequence().any { it.trim() == "Success" }) { "系统未确认当前用户卸载，结果待核对" }
    }
    @Synchronized fun restoreCurrentUser(pkg: String, user: Int) {
        PackageState.packageName(pkg); require(user >= 0 && "install-existing" in packageCommands()) { "本机没有已核对的恢复安装能力" }
        checked("pm install-existing --user $user $pkg")
    }
    @Synchronized fun deleteDownload(file: RemoteFile) {
        RemotePaths.download(file.path)
        require(file.regular && listDownload().firstOrNull { it.path == file.path } == file) { "文件状态已变化，请重新读取后核对" }
        val path = RemotePaths.quote(file.path)
        checked("test -f $path && test ! -L $path && rm $path")
        require(listDownload().none { it.path == file.path }) { "文件删除结果待核对" }
    }
    @Synchronized fun inspect(endpoint: Endpoint): DeviceSnapshot {
        fun property(name: String) = readShell("getprop $name").also {
            require(it.length <= 1024 && !it.contains('\u0000')) { "设备属性响应无效" }
        }
        val manufacturer = property("ro.product.manufacturer")
        val model = property("ro.product.model")
        val api = property("ro.build.version.sdk").toIntOrNull() ?: error("无法读取电视 API，身份尚未核实")
        require(api>=14) { "电视系统版本低于当前安装范围" }; inspectedApi=api
        val release = property("ro.build.version.release")
        val abi = property("ro.product.cpu.abi")
        val fingerprint = property("ro.build.fingerprint")
        val serial = property("ro.serialno")
        val user = currentUser()
        require(model.isNotBlank() && fingerprint.isNotBlank() && abi.isNotBlank()) { "设备身份字段不完整，暂不保存连接结论" }
        // Some vendors omit a unique serial. Such a profile cannot be safely identified after reconnect.
        val verifiedIdentity = serial.isNotBlank() && serial != "unknown"
        val key = MessageDigest.getInstance("SHA-256").digest("$serial|$fingerprint|$user".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val fingerprintHash = MessageDigest.getInstance("SHA-256").digest(fingerprint.toByteArray()).joinToString("") { "%02x".format(it) }
        return DeviceSnapshot(key, manufacturer, model, api, release, abi, user, endpoint, System.currentTimeMillis(), verifiedIdentity, fingerprintHash)
    }
    private fun currentUser(): Int = if(inspectedApi<17) legacyOwner(inspectedApi,if(inspectedApi==16)readShell("pm list users") else "")
        else readShell("am get-current-user").toIntOrNull()?.takeIf { it >= 0 } ?: parseForegroundUser(readShell("dumpsys activity activities"))
    @Synchronized fun listPackages(user: Int, system: Boolean): List<String> {
        require(user >= 0)
        val output = readShell("pm list packages ${if (system) "-s" else "-3"} --user $user")
        val lines = output.lineSequence().filter { it.isNotBlank() }.toList()
        require(lines.all { it.startsWith("package:") && it.removePrefix("package:").matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")) }) {
            "电视未提供可识别的应用列表，不能据此判断没有应用"
        }
        return lines.map { it.removePrefix("package:") }.distinct().sorted()
    }
    @Synchronized fun packageUid(pkg: String, user: Int): Int {
        PackageState.packageName(pkg); require(user >= 0)
        val output = checked("pm list packages -U --user $user $pkg")
        val rows = output.lineSequence().filter { it.isNotBlank() }.toList()
        val uid = rows.mapNotNull { Regex("^package:" + Regex.escape(pkg) + "[ \\t]+uid:([0-9]+)$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.singleOrNull()
        require(uid != null && uid >= 0) { "当前用户的应用 UID 无法明确读取，停止设置服务绑定" }
        return uid
    }
    override fun close() { closed = true; mirrorStreams?.finish(); val previous = socket; socket = null; runCatching { previous?.close() } }
}

internal fun parseForegroundUser(output: String): Int {
    val users = Regex("(?m)^\\s*(?:mResumedActivity|mFocusedActivity|topResumedActivity)\\s*[:=]\\s*ActivityRecord\\{[^\\r\\n}]*\\bu([0-9]+)\\b").findAll(output)
        .mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()
    if (users.size != 1) throw IOException("无法唯一核对前台安卓用户，请打开电视桌面后重新连接")
    return users.single()
}

data class DeviceSnapshot(
    val key: String, val manufacturer: String, val model: String, val api: Int, val release: String,
    val abi: String, val user: Int, val endpoint: Endpoint, val readAt: Long, val uniqueIdentity: Boolean,
    val fingerprintHash: String = "",
)

internal fun parseBroadcastReply(output: String): Pair<Int, String> {
    val resultMatch = Regex("Broadcast completed: result=(-?[0-9]+)").find(output)
    val code = resultMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val dataPrefix = "data=\""
    val start = output.indexOf(dataPrefix, resultMatch?.range?.first ?: 0)
    if (start < 0) return code to ""
    val end = output.lastIndexOf('"')
    if (end <= start + dataPrefix.length) return code to ""
    return code to output.substring(start + dataPrefix.length, end)
}
internal fun diagnosticCode(output:String):String = Regex("INSTALL_(?:FAILED|PARSE_FAILED)_[A-Z0-9_]{1,80}|SecurityException|Permission denied|Unknown command|Unknown option|Unknown keycode",RegexOption.IGNORE_CASE)
    .find(output)?.value.orEmpty()
internal class AdbServiceUnavailable : IOException("电视拒绝打开请求通道")
class CommandRejectedException(val exitCode: Int,val diagnostic:String="") : IOException("电视拒绝本次操作  退出码 $exitCode"+if(diagnostic.isEmpty())"" else "  $diagnostic")
class CaptureUnavailableException : IOException("电视当前未提供可用截图，请检查电视显示状态或当前内容")
