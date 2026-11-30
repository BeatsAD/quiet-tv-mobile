package home.quiet.mobile.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.task.AssistantViewModel
import org.json.JSONObject

private const val builtinWallpaper = "yosemite-valley"

internal fun TvBridgeFrame.selectableDesktopMedia(saver: Boolean, videos: Boolean): List<JSONObject> {
    val domain = if (saver) "screensaver" else "wallpaper"
    val hidden = bool(domain, if (saver) "saverBuiltinHidden" else "wallpaperBuiltinHidden")
    return wallpapers().filter { media ->
        val id = media.optString("id")
        val kind = media.optString("kind")
        id.isNotBlank() && kind != "daily" && kind != "color" && !(hidden && id == builtinWallpaper) &&
            (media.optBoolean("video") || kind == "video") == videos
    }
}

@Composable
internal fun MediaLibraryScreen(
    frame: TvBridgeFrame, model: AssistantViewModel, saver: Boolean, back: () -> Unit,
    onUpload: (String, String) -> Unit, onRename: (String, String) -> Unit,
) {
    val state = model.state.collectAsState().value
    val session = state.tvBridge.session
    val syncing = state.tvBridge.syncing
    val domain = if (saver) "screensaver" else "wallpaper"
    val setting = if (saver) "saverMedia" else "wallpaper"
    val selected = frame.str(domain, setting)
    val confirmation = LocalConfirmation.current
    var video by rememberSaveable(domain, session?.deviceKey) { mutableStateOf(false) }
    val entries = frame.selectableDesktopMedia(saver, video)
    val hidden = frame.bool(domain, if (saver) "saverBuiltinHidden" else "wallpaperBuiltinHidden")
    val canRestore = !video && hidden && frame.wallpapers().any {
        it.optString("id") == builtinWallpaper && it.optBoolean("canDelete")
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        item {
            QtSegments(listOf("静态壁纸", "视频壁纸"), if (video) "视频壁纸" else "静态壁纸") {
                video = it == "视频壁纸"
            }
            QtGap(QtSpacing.Related)
            QtButton("上传素材", secondary = true, enabled = !syncing) {
                onUpload(if (video) "video/*" else "image/*", if (saver) "screensaver" else "")
            }
        }
        if (canRestore) item {
            QtGroup {
                QtRow("恢复默认素材", enabled = !syncing, last = true,
                    onClick = { model.bridgeApply(domain, "builtinMediaVisible", true, fullRefresh = true) })
            }
        }
        if (entries.isEmpty()) item { QtNotice(if (video) "暂无视频壁纸" else "暂无静态壁纸") }
        items(entries, key = { it.optString("id") }) { entry ->
            val id = entry.optString("id")
            val name = entry.optString("name", id)
            val builtin = id == builtinWallpaper
            val canRename = entry.optBoolean("canRename")
            val canDelete = entry.optBoolean("canDelete", canRename)
            QtGroup {
                QtRow(name, value = if (id == selected) "正在使用" else null, enabled = !syncing,
                    last = !canRename && !canDelete,
                    leading = {
                        if (entry.optLong("bytes") > 0) {
                            BridgeImage("/wallpaper/${Uri.encode(id)}", model,
                                Modifier.size(64.dp, 38.dp).clip(RoundedCornerShape(6.dp)),
                                revision = entry.optString("posterVersion").ifBlank { entry.optLong("bytes").toString() })
                        } else QtIcon(if (video) Glyph.Video else Glyph.Image)
                    },
                    onClick = {
                        val current = model.state.value.tvBridge
                        if (current.session == session &&
                            current.frame?.domainRevision(domain) == frame.domainRevision(domain) &&
                            current.frame?.selectableDesktopMedia(saver, video)?.any { it.optString("id") == id } == true) {
                            model.bridgeApply(domain, setting, id, fullRefresh = true) { back() }
                        }
                    })
                if (canRename) QtRow("重命名", enabled = !syncing, last = !canDelete, onClick = { onRename(id, name) })
                if (canDelete) QtRow("删除素材", enabled = !syncing, danger = true, last = true, onClick = {
                    confirmation.ask(ConfirmationContent(
                        "删除素材？", confirmationDevice(state) + ("素材" to name),
                        if (builtin) "素材将从当前素材库隐藏，可恢复。正在使用时，电视会切换背景。"
                        else "删除后无法恢复。正在使用该素材的桌面或屏保会切换背景。",
                        "删除", tone = ConfirmationTone.Danger, icon = Glyph.Trash),
                        { current ->
                            current.matchesConfirmation(state) && !current.tvBridge.syncing && current.tvBridge.session == session &&
                                current.tvBridge.frame?.domainRevision(domain) == frame.domainRevision(domain) &&
                                current.tvBridge.frame?.domainRevision("catalog") == frame.domainRevision("catalog") &&
                                current.tvBridge.frame?.selectableDesktopMedia(saver, video)?.any { media ->
                                    media.optString("id") == id && media.optBoolean("canDelete", media.optBoolean("canRename"))
                                } == true
                        }
                    ) {
                        if (builtin) model.bridgeApply(domain, "builtinMediaVisible", false, fullRefresh = true)
                        else model.bridgeApply("wallpaper", "removeMedia", id, fullRefresh = true)
                    }
                })
            }
        }
    }
}

@Composable
internal fun RotationIntervalSheet(frame: TvBridgeFrame, model: AssistantViewModel, close: () -> Unit) {
    val bridge = model.state.collectAsState().value.tvBridge
    val seconds = frame.fieldMeta("rotationSeconds") != null
    val field = if (seconds) "rotationSeconds" else "rotation"
    val current = frame.int("wallpaper", field)
    val options = frame.fieldOptions(field).mapNotNull { (value, title) -> (value as? Int)?.let { it to title } }
    var minutes by rememberSaveable { mutableStateOf(!seconds || current >= 60 && current % 60 == 0) }
    var custom by rememberSaveable { mutableStateOf(options.none { it.first == current }) }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    val unit = if (minutes) "分钟" else "秒"
    val multiplier = if (seconds && minutes) 60 else 1
    val minimum = if (minutes) 1 else frame.fieldMeta(field)?.optInt("min", 3) ?: 3
    val maximum = if (seconds) (frame.fieldMeta(field)?.optInt("max", 86400) ?: 86400) / multiplier else 1440
    val input = draft ?: if (current % multiplier == 0) (current / multiplier).toString() else ""
    val value = input.toIntOrNull()
    val enabled = !bridge.syncing && frame.fieldDisabledReason(field) == null
    fun apply(amount: Int) {
        if (!enabled) return
        val payload = frame.wallpaperIntervalValue(field, amount) ?: return
        model.bridgeApply("wallpaper", field, payload) { close() }
    }
    QtSheet("轮换间隔", "", close) {
        if (seconds) {
            QtSegments(listOf("秒", "分钟"), unit) {
                if (enabled) {
                    minutes = it == "分钟"
                    draft = null
                    custom = false
                }
            }
            QtGap(QtSpacing.Related)
        }
        QtGroup {
            options.filter { (number, _) -> !seconds || (number >= 60) == minutes }.forEach { (number, title) ->
                QtRow(title, value = if (number == current && !custom) "已选" else null, enabled = enabled, onClick = { apply(number) })
            }
            QtRow("自定义", enabled = enabled, value = if (custom) "已选" else null, last = true, onClick = { custom = !custom })
        }
        if (custom) {
            QtGap(QtSpacing.Related)
            QtField(
                "自定义轮换间隔（$unit）", input,
                { draft = it.filter { char -> char in '0'..'9' }.take(maximum.toString().length) },
                numeric = true, enabled = enabled, supportingText = frame.fieldDisabledReason(field),
                error = if (input.isNotEmpty() && (value == null || value !in minimum..maximum))
                    "请输入 $minimum～$maximum $unit" else null,
            )
            QtGap(QtSpacing.Related)
            QtButton("应用间隔", enabled = enabled && value != null && value in minimum..maximum) {
                value?.let { apply(it * multiplier) }
            }
        }
    }
}
