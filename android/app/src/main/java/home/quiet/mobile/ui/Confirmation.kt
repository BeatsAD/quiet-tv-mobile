package home.quiet.mobile.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import home.quiet.mobile.remote.RemoteNodeService
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel

enum class ConfirmationTone { Normal, Warning, Danger }
data class ConfirmationContent(
    val title: String,
    val facts: List<Pair<String, String>>,
    val consequence: String,
    val confirm: String,
    val cancel: String = "取消",
    val tone: ConfirmationTone = ConfirmationTone.Normal,
    val icon: Glyph = Glyph.Info,
)
class PendingConfirmation(val content: ConfirmationContent, val valid: (AssistantState) -> Boolean, val action: () -> Unit)

@Stable class ConfirmationController {
    var pending by mutableStateOf<PendingConfirmation?>(null)
        private set
    fun ask(content: ConfirmationContent, valid: (AssistantState) -> Boolean = { true }, action: () -> Unit) {
        pending = PendingConfirmation(content, valid, action)
    }
    fun dismiss(request: PendingConfirmation? = pending) { if (pending === request) pending = null }
    fun accept(request: PendingConfirmation, current: AssistantState) {
        if (pending !== request) return
        pending = null
        if (request.valid(current)) request.action()
    }
}
val LocalConfirmation = staticCompositionLocalOf { ConfirmationController() }

class EditorExit(val content: String, val dirty: () -> Boolean)
class EditorExitGuard {
    var editor: EditorExit? = null
    fun clear(owner: EditorExit? = editor) { if (editor === owner) editor = null }
    fun leave(confirm: ConfirmationController, action: () -> Unit) {
        val current = editor
        if (current == null || !current.dirty()) { action(); return }
        confirm.ask(ConfirmationContent("放弃本次编辑？", listOf("编辑内容" to current.content),
            "未保存的修改将丢失。", "放弃修改", "继续编辑", ConfirmationTone.Danger, Glyph.Restore),
            valid = { editor === current && current.dirty() }) { clear(current); action() }
    }
}
val LocalEditorExit = staticCompositionLocalOf { EditorExitGuard() }

internal fun AssistantState.matchesConfirmation(expected: AssistantState): Boolean =
    operationRevision == expected.operationRevision && device === expected.device && busy == expected.busy

internal fun confirmationDevice(state: AssistantState): List<Pair<String, String>> =
    state.device?.let { listOf("目标电视" to "${state.targetName}  用户 ${it.user}") }.orEmpty()

@Composable fun ConfirmationHost(controller: ConfirmationController, current: AssistantState, latest: () -> AssistantState = { current }) {
    controller.pending?.let { request ->
        val remote by RemoteNodeService.states.collectAsStateWithLifecycle()
        val valid = request.valid(current)
        LaunchedEffect(request, valid, remote.state) { if (!valid) controller.dismiss(request) }
        if (valid) QtConfirmDialog(request.content, { controller.dismiss(request) }) { controller.accept(request, latest()) }
    }
}

@Composable fun QtConfirmDialog(content: ConfirmationContent, dismiss: () -> Unit, confirm: () -> Unit) {
    val c = LocalPrototypeColors.current
    val muted = c.muted
    val soft = if (c.background == Color.Black) c.soft else c.background
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val width = with(density) { window.width.toDp() }
    val height = with(density) { window.height.toDp() }
    val stacked = density.fontScale > 1.15f || width < 350.dp
    val cancelFocus = remember { FocusRequester() }
    val tone = when (content.tone) { ConfirmationTone.Normal -> c.accent; ConfirmationTone.Warning -> c.warning; ConfirmationTone.Danger -> c.danger }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(QtSpacing.Content).widthIn(max = 344.dp).fillMaxWidth()
            .heightIn(max = (height - 64.dp).coerceAtLeast(180.dp))
            .clip(RoundedCornerShape(20.dp)).background(c.surface)
            .border(1.dp, c.line, RoundedCornerShape(20.dp)).padding(QtSpacing.Block)) {
            Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                QtIcon(content.icon, Modifier.padding(top = QtSpacing.Inline), color = tone, size = 20.dp)
                Text(content.title, color = c.ink, fontSize = QtType.Title3.fontSize, lineHeight = QtType.Title3.lineHeight, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (content.facts.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(soft).padding(QtSpacing.Related),
                        verticalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                        content.facts.forEach { (label, value) ->
                            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                                Text(label, color = muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                                Text(value, color = c.ink, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                            } else Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
                                Text(label, Modifier.width(56.dp * density.fontScale), color = muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                                Text(value, Modifier.weight(1f), color = c.ink, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                            }
                        }
                    }
                }
                if (content.consequence.isNotBlank()) Text(content.consequence, color = if (content.tone == ConfirmationTone.Warning) tone else muted,
                    fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Related))
            }
            Spacer(Modifier.height(24.dp))
            val primary = if (content.tone == ConfirmationTone.Danger) c.danger else c.accent
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                ConfirmationButton(content.confirm, primary, Color.White, Modifier.fillMaxWidth(), confirm)
                ConfirmationButton(content.cancel, soft, c.ink, Modifier.fillMaxWidth().focusRequester(cancelFocus), dismiss)
            } else Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                ConfirmationButton(content.cancel, soft, c.ink, Modifier.weight(1f).focusRequester(cancelFocus), dismiss)
                ConfirmationButton(content.confirm, primary, Color.White, Modifier.weight(1f), confirm)
            }
        }
        LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide(); cancelFocus.requestFocus() }
    }
}

@Composable private fun ConfirmationButton(label: String, background: Color, ink: Color, modifier: Modifier, action: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(background)
        .clickable(role = Role.Button, onClick = action).padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Related), contentAlignment = Alignment.Center) {
        Text(label, color = ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight, fontWeight = FontWeight.SemiBold)
    }
}

internal fun ConfirmationController.disconnect(state: AssistantState, model: AssistantViewModel, after: () -> Unit = {}) {
    if (state.busy) { stopTask(state, model, after = after); return }
    if (state.device == null) { model.disconnect(); after(); return }
    ask(ConfirmationContent("断开当前电视连接？", confirmationDevice(state), "仅结束手机会话，电视 ADB 与授权保留。",
        "断开连接", "保持连接", icon = Glyph.Link), { it.matchesConfirmation(state) }) { model.disconnect(); after() }
}

internal fun ConfirmationController.stopTask(state: AssistantState, model: AssistantViewModel, token: String? = null, after: () -> Unit = {}) {
    if (!state.busy) return
    ask(ConfirmationContent("停止任务并断开连接？", confirmationDevice(state) + ("当前任务" to state.phase),
        "已发出的操作可能继续生效，重连后需核对。", "停止并断开", "继续任务", ConfirmationTone.Warning, Glyph.Warning),
        { it.matchesConfirmation(state) && it.busy && (token == null || model.foregroundTaskId() == token) }) {
        model.disconnect("任务已停止，重新连接后先核对已发出的操作"); after()
    }
}

internal fun ConfirmationController.reconnect(state: AssistantState, method: String, destination: String? = null, action: () -> Unit) {
    if (state.busy) return
    if (state.device == null) { action(); return }
    ask(ConfirmationContent("切换当前连接？", confirmationDevice(state) + listOfNotNull("连接方式" to method, destination?.let { "连接地址" to it }),
        "结束当前会话，重新核对电视身份。", "切换连接", "保持连接", ConfirmationTone.Warning, Glyph.Link),
        { it.matchesConfirmation(state) }, action)
}

internal fun ConfirmationController.pauseRemote(state: AssistantState, model: AssistantViewModel, context: Context, token: String? = null) {
    val session = RemoteNodeService.activeSession ?: return
    if (token != null && token != session) return
    val interrupted = state.remoteConnected && state.busy
    ask(ConfirmationContent("暂停远程访问？", confirmationDevice(state).ifEmpty { listOf("连接范围" to "本助手的远程访问") },
        if (interrupted) "远程任务将中断，已发出的操作需核对。绑定与登录保留。" else "结束远程会话，绑定与登录保留。",
        "暂停访问", "保持开启", ConfirmationTone.Warning, Glyph.Link),
        { RemoteNodeService.activeSession == session && it.matchesConfirmation(state) }) {
        model.remotePaused(); context.stopService(Intent(context, RemoteNodeService::class.java))
    }
}
