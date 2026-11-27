package home.quiet.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import home.quiet.mobile.remote.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun RemoteScreens(route: String, state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val node by RemoteNodeService.states.collectAsStateWithLifecycle()
    val confirmation = LocalConfirmation.current
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    val binding = state.remoteBinding; val enabled = node.state !in setOf("OFF","Stopped","ERROR")
    LaunchedEffect(node.state) { if(node.state in setOf("OFF","Stopped","ERROR")) model.remotePaused() }
    fun connectRemote() { confirmation.reconnect(state, "远程") { model.connectRemote() } }
    fun start() { if(!home.quiet.components.ComponentRepository.get(context).isReady("tailscale")){go("general-remote");return};error = null; try { context.startForegroundService(Intent(context,RemoteNodeService::class.java).setAction("START")) } catch(_:Exception) { error = "系统未允许开启远程连接，请返回助手重试" } }
    fun login() { scope.launch {
        opening = true; error = null
        try {
            val url = withContext(Dispatchers.IO) { val core = RemoteNodeService.core(context); core.login(); var value = core.status().authUrl; repeat(12) { if(value.isEmpty()) { kotlinx.coroutines.delay(250); value = core.status().authUrl } }; value }
            require(RemoteCore.validLogin(url))
            context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
        } catch(e:Exception) { if(e is kotlinx.coroutines.CancellationException) throw e; error = "尚未取得可核对的登录地址，请检查节点状态后重试" }
        finally { opening = false }
    } }
    when(route) {
        "remote" -> {
            val repository = remember(context) { home.quiet.components.ComponentRepository.get(context) }
            var phoneReady by remember { mutableStateOf(repository.isReady("tailscale")) }
            DisposableEffect(repository) {
                val listener = home.quiet.components.ComponentRepository.Listener { phoneReady = repository.isReady("tailscale") }
                repository.add(listener)
                onDispose { repository.remove(listener) }
            }
            LaunchedEffect(state.device?.key, state.device?.user) {
                if (state.device != null && !state.busy) model.readTvComponents()
            }
            val tvReady = tvComponentSnapshot(state)?.optJSONObject("tailscale")?.optBoolean("ready") == true
            QtSection("配置步骤")
            QtGap(QtSpacing.Text)
            QtGroup {
                QtRow("1 准备两端组件", value = when {
                    phoneReady && tvReady -> "已就绪"
                    !phoneReady -> "手机待下载"
                    else -> "电视待确认"
                }, onClick = { go("general-remote") })
                QtRow("2 登录私有网络", value = if (node.running) "已登录" else node.label,
                    onClick = { go(if (phoneReady) "remote-login" else "general-remote") })
                QtRow("3 扫码绑定电视", value = if (binding != null) "已绑定" else "待绑定",
                    enabled = node.running, onClick = { go("remote-bind") })
                QtRow("4 移动网络检查", value = if (state.remoteCheckedAt > 0) "已检查" else "待检查", last = true,
                    enabled = binding != null && node.running, onClick = { go("remote-check") })
            }
            QtGap()
            QtButton(when {
                !phoneReady || !node.running -> "开启远程访问"
                binding == null -> "扫码绑定电视"
                else -> "查看远程状态"
            }) {
                go(when {
                    !phoneReady -> "general-remote"
                    !node.running -> "remote-login"
                    binding == null -> "remote-bind"
                    else -> "remote-status"
                })
            }
        }
        "remote-login" -> {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(LocalPrototypeColors.current.surface),contentAlignment=Alignment.Center) {QtIcon(Glyph.Lock,size=38.dp)}
            QtGap()
            QtHeading("登录私有网络","使用你的 Tailscale 账号，为手机助手开启加密连接。")
            QtGap()
            QtGroup { QtRow("登录对象",value="QuietTV 手机助手"); QtRow("授权方式",value="浏览器登录"); QtRow("连接范围",value="本助手的远程管理",last=true) }
            QtGap(QtSpacing.Related)
            QtNotice("开启后与 Tailscale 控制服务交换账号授权、节点公钥与连接元信息。登录地址由组网节点实际返回，电视入网和 ADB 授权分别确认。")
            QtGap()
            QtButton(if(!enabled) "开启远程连接" else if(node.running) "已完成登录，继续" else if(opening) "正在取得登录地址" else "开启浏览器登录",enabled=!opening) { if(!enabled) start() else if(node.running) go("remote-bind") else login() }
            QtGap(QtSpacing.Related)
            QtRow("手机节点",value=node.label,last=true)
            QtGap(QtSpacing.Related)
            QtTextButton("稍后设置") { go("remote") }
        }
        "remote-bind" -> {
            QtHeading("扫码绑定电视","在电视 QuietTV 中打开“通用设置 → Tailscale 组网”，显示二维码。")
            QtGap()
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LocalPrototypeColors.current.surface).padding(QtSpacing.Content),horizontalAlignment=Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max=230.dp).fillMaxWidth().aspectRatio(1f).border(2.dp,LocalPrototypeColors.current.accent,RoundedCornerShape(22.dp)),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(QtSpacing.Content,Alignment.CenterVertically)) {QtIcon(Glyph.Camera,size=48.dp);Text("将电视二维码放入框内",color=LocalPrototypeColors.current.accent,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)}
                Text("仅识别 QuietTV 的远程绑定信息",color=LocalPrototypeColors.current.muted,fontSize = QtType.Caption.fontSize,lineHeight = QtType.Caption.lineHeight,modifier=Modifier.padding(top=QtSpacing.Text))
            }
            QtGap()
            QrCapture(state.device!=null && !state.remoteConnected && !state.busy,model::bindRemote)
            if(binding!=null) { QtGap(QtSpacing.Related); QtGroup { QtRow("绑定目标",value=binding.service.peer.packageName); QtRow("当前用户",value=binding.service.peer.androidUser.toString()); QtRow("助手绑定",value="已批准",last=true) }; QtGap(); QtButton("查看远程状态") { go("remote-status") } }
            QtGap(QtSpacing.Related)
            QtNotice(if(state.device==null || state.remoteConnected) "首次绑定请先通过局域网连接并核对电视。" else "二维码需要电视配套接口。电视明确批准后才保存绑定，入网不代替 ADB 授权。")
            QtGap(QtSpacing.Related)
            QtTextButton("使用局域网连接电视") { go("connect") }
        }
        "remote-tv-auth" -> {
            QtHeading("授权电视入网","请在电视通用设置中开启组网节点，并完成其实际登录和网络审批。")
            QtGap()
            QtNotice("电视入网网址应由电视节点提供。手机不会根据二维码自动授权另一台节点；完成后重新扫描并核对绑定。")
            QtGap()
            QtButton("返回扫码绑定") { go("remote-bind") }
        }
        "remote-check" -> {
            QtHeading("检查远程连接","先切换手机到移动网络，再检查这台电视。")
            QtGap()
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Related))
            QtGroup { QtRow("手机节点",value=node.label); QtRow("电视绑定",value=if(binding!=null) "已保存  待核对" else "未绑定"); QtRow("异地检查",value=if(state.remoteCheckedAt>0) recordTime(state.remoteCheckedAt) else "待移动网络验证",last=true) }
            QtGap(QtSpacing.Section)
            QtEmpty(if(state.remoteCheckedAt>0) "本次连接检查完成" else "等待开始检查", "节点绑定与实际 ADB 分别核对，电视画面仍需现场确认。",
                icon = if(state.remoteCheckedAt>0) Glyph.Success else null, illustration = if(state.remoteCheckedAt>0) null else EmptyIllustration.Search)
            QtGap(QtSpacing.Section)
            QtButton(if(state.remoteConnected) "已切换移动网络，开始检查" else "先连接电视",enabled=node.running && binding!=null && !state.busy) { if(state.remoteConnected) model.checkRemote() else connectRemote() }
        }
        else -> {
            QtHeading("远程访问",if(binding==null) "绑定电视后开始远程管理" else "当前用户 ${binding.service.peer.androidUser}")
            QtGap()
            QtGroup { QtRow("远程访问",if(enabled) "使用组网加密通道" else "已暂停，绑定与授权保留",last=true) { QtSwitch(enabled,"远程访问") { if(enabled) confirmation.pauseRemote(state, model, context) else start() } } }
            QtGap(QtSpacing.Section); QtSection("连接状态"); QtGap(QtSpacing.Text)
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Related))
            QtGroup { QtRow("手机节点",value=node.label); QtRow("电视绑定",value=if(binding!=null) "已保存" else "未绑定"); QtRow("组网通道",value=if(node.running) "节点在线  电视待核对" else node.label); QtRow("管理授权",value=if(state.device!=null) "本次连接已核对" else "连接后核对"); QtRow("异地检查",value=if(state.remoteCheckedAt>0) "本次检查完成" else "待移动网络验证",last=true) }
            QtGap()
            QtButton(if(!enabled) "重新开启远程访问" else if(binding==null) "扫码绑定电视" else if(state.remoteConnected) "返回电视管理" else "连接并核对电视",enabled=!state.busy) { if(!enabled) start() else if(binding==null) go("remote-bind") else if(state.remoteConnected) go("home") else connectRemote() }
            QtGap(QtSpacing.Related)
            QtButton("检查远程连接",secondary=true,enabled=binding!=null && node.running) { go("remote-check") }
            QtGap(QtSpacing.Related)
            QtNotice("组网节点在线、ADB 已授权和电视已亮屏是不同状态。")
            QtGap(QtSpacing.Related)
            QtTextButton("使用局域网连接电视") { go("connect") }
            if(binding!=null) { QtGap(QtSpacing.Related); QtTextButton("解除电视绑定",enabled=state.device?.key==binding.service.peer.deviceKey && node.running && !state.busy) {
                confirmation.ask(ConfirmationContent("解除这台电视的绑定？", confirmationDevice(state),
                    "再次远程访问需重新绑定，组网账号与 ADB 授权保留。", "解除绑定", "保留绑定", ConfirmationTone.Danger, Glyph.Lock),
                    { it.matchesConfirmation(state) && it.remoteBinding == binding }) { model.revokeRemote() }
            } }
        }
    }
    error?.let { QtGap(QtSpacing.Related); QtNotice(it,true) }
}
