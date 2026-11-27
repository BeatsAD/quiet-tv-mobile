package home.quiet.mobile.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.PasswordVisualTransformation
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.AssistantViewModel
import org.json.JSONObject

internal val movieWallProviders = linkedMapOf(
    "feiniu" to "媒体服务器",
    "plex" to "Plex",
    "smb" to "NAS 共享文件夹（SMB）",
)

private val movieWallStatus = mapOf(
    "working" to "正在连接或同步",
    "unauthorized" to "认证失败，请检查账号和密码后重新连接",
    "plex-auth" to "Plex 授权失败，请检查访问令牌",
    "smb-auth" to "无法读取共享文件夹，请检查账号和权限",
    "smb-folder" to "请检查 SMB 共享地址",
    "smb-empty" to "共享目录里没有可用海报，请检查 poster.jpg 等图片",
    "smb-failed" to "读取共享失败，请检查网络与 SMB 服务",
    "empty-libraries" to "该账号暂无可用媒体库",
    "empty-movies" to "此媒体库暂无电影",
    "empty-posters" to "此媒体库暂无可用海报",
    "failed" to "同步失败，请检查服务器地址和网络",
)

private fun TvBridgeFrame.movieWall() = domain("movieWall").optJSONObject("movieWall") ?: JSONObject()
private val JSONObject.posterCount get() = optJSONArray("ids")?.length() ?: 0

internal fun TvBridgeFrame.movieWallSummary(): String {
    val wall = movieWall()
    return when {
        wall.optBoolean("busy") -> "正在同步"
        wall.posterCount > 0 -> "已缓存 ${wall.posterCount} 张"
        wall.optBoolean("connected") -> "选择媒体库"
        else -> "选择来源"
    }
}

@Composable
internal fun MovieWallSources(frame: TvBridgeFrame, go: (String) -> Unit) {
    val wall = frame.movieWall()
    val sources = wall.optJSONObject("sources")
    QtGroup {
        movieWallProviders.entries.forEachIndexed { index, (provider, title) ->
            val source = sources?.optJSONObject(provider)
            val status = when {
                wall.optBoolean("connected") && wall.optString("provider") == provider -> "使用中"
                source?.optString("address")?.isNotBlank() == true -> "已连接"
                else -> null
            }
            QtRow(title, value = status, last = index == movieWallProviders.size - 1,
                onClick = { go("personal-moviewall-$provider") })
        }
    }
    if (!wall.optBoolean("busy") && wall.posterCount > 0) {
        QtGap(QtSpacing.Related)
        QtNotice("已缓存 ${wall.posterCount} 张海报")
    }
    movieWallStatus[wall.optString("status")]?.let { status ->
        QtGap(QtSpacing.Related)
        QtNotice(status)
    }
}

@Composable
internal fun MovieWallSourceScreen(frame: TvBridgeFrame, model: AssistantViewModel, provider: String) {
    val bridge = model.state.collectAsState().value.tvBridge
    val wall = frame.movieWall()
    val source = wall.optJSONObject("sources")?.optJSONObject(provider) ?: JSONObject()
    val savedAddress = source.optString("address")
    val savedName = source.optString("username")
    val smb = provider == "smb"
    val plex = provider == "plex"
    var editing by rememberSaveable(bridge.session?.deviceKey, provider) { mutableStateOf(false) }
    var requestedOperation by remember(bridge.session, provider) { mutableStateOf<Long?>(null) }
    var address by rememberSaveable(bridge.session?.deviceKey, provider, savedAddress, editing) { mutableStateOf(savedAddress) }
    var username by rememberSaveable(bridge.session?.deviceKey, provider, savedName, editing) { mutableStateOf(savedName) }
    var secret by remember(bridge.session, provider, editing) { mutableStateOf("") }
    val busy = wall.optBoolean("busy")
    val owned = wall.optString("operationProvider") == provider
    val status = if (owned) wall.optString("status") else ""
    val operation = wall.optLong("operation")
    val progress = if (busy && owned) wall.optJSONObject("syncProgress") else null
    val form = editing || savedAddress.isBlank()
    val enabled = !busy && !bridge.syncing && requestedOperation == null
    val canConnect = enabled && address.isNotBlank() && (smb || plex || username.isNotBlank()) && (!plex || secret.isNotBlank())

    LaunchedEffect(operation, busy, status, requestedOperation) {
        val requested = requestedOperation ?: return@LaunchedEffect
        if (operation < requested || busy && operation == requested) return@LaunchedEffect
        requestedOperation = null
        if (operation == requested && status in setOf("synced", "connected", "empty-libraries")) editing = false
    }

    if (form) {
        QtField(if (smb) "共享地址" else "服务器地址", address, { address = it.take(1024) },
            if (smb) "smb://NAS/Movies" else "", framed = true)
        if (!plex) {
            QtGap(QtSpacing.Related)
            QtField(if (smb) "账号（访客留空）" else "账号", username, { username = it.take(256) }, framed = true)
        }
        QtGap(QtSpacing.Related)
        QtField(if (plex) "访问令牌" else "密码", secret, { secret = it.take(if (plex) 2048 else 512) },
            if (provider == "feiniu") "未设置时留空" else "", framed = true, transformation = PasswordVisualTransformation())
        QtGap()
        QtButton(if (smb) "同步海报" else "连接", enabled = canConnect) {
            model.bridgeConnectMovieWall(provider, address.trim(), if (plex) "" else username.trim(), secret) {
                requestedOperation = it
            }
            secret = ""
        }
        if (savedAddress.isNotBlank()) {
            QtGap(QtSpacing.Related)
            QtButton("取消", secondary = true, enabled = enabled) { editing = false }
        }
    } else {
        QtGroup {
            QtRow("连接设置", value = savedAddress, enabled = enabled, last = !smb, onClick = { editing = true })
            if (smb) QtRow("同步海报", enabled = enabled, last = true, onClick = {
                if (source.optBoolean("canSync")) model.bridgeApply("movieWall", "syncSmb", "smb", fullRefresh = true)
                else editing = true
            })
        }
        val libraries = source.optJSONArray("libraries")
        if (!smb && libraries != null && libraries.length() > 0) {
            QtGap(QtSpacing.Section)
            QtSection("片库")
            QtGap(QtSpacing.Text)
            QtGroup {
                for (index in 0 until libraries.length()) {
                    val library = libraries.optJSONObject(index) ?: continue
                    val id = library.optString("id")
                    if (id.isBlank()) continue
                    val action = when {
                        progress?.optString("library") == id -> "同步中"
                        wall.optString("provider") == provider && source.optString("library") == id -> "重新同步"
                        else -> "同步"
                    }
                    QtRow(library.optString("name", id), value = action, enabled = enabled, last = index == libraries.length() - 1,
                        onClick = { model.bridgeApply("movieWall", "syncLibrary", id, fullRefresh = true) })
                }
            }
        }
    }
    val total = progress?.optInt("total") ?: 0
    val feedback = when {
        total > 0 -> "已处理 ${progress?.optInt("processed") ?: 0} 张，共 $total 张"
        requestedOperation != null || bridge.syncing || busy && owned -> if (smb) "正在扫描共享文件夹" else "正在连接或同步"
        status == "synced" -> "已缓存 ${wall.posterCount} 张海报"
        else -> movieWallStatus[status]
    }
    if (feedback != null) {
        QtGap(QtSpacing.Related)
        QtNotice(feedback, warning = !busy && status in movieWallStatus && status != "working")
    }
}
