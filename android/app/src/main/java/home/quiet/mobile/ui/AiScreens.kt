package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun AiScreens(route:String,state:AssistantState,model:AssistantViewModel,go:(String)->Unit,onHandoff:(AiHomeHandoff)->Unit) {
    val ai=state.ai;val c=LocalPrototypeColors.current
    val confirmation=LocalConfirmation.current
    val editorExit=LocalEditorExit.current
    var question by rememberSaveable { mutableStateOf(ai.question) }
    var includeApp by rememberSaveable { mutableStateOf(false) }
    var allowTools by rememberSaveable { mutableStateOf(false) }
    var requestTools by remember { mutableStateOf(false) }
    var requestRevision by remember { mutableLongStateOf(0L) }
    var context by remember { mutableStateOf<String?>(null) }
    var requestKey by remember { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf("") }
    if(route=="ai-settings") {
        var endpoint by rememberSaveable(ai.config?.endpoint) { mutableStateOf(ai.config?.endpoint.orEmpty()) }
        var name by rememberSaveable(ai.config?.model) { mutableStateOf(ai.config?.model.orEmpty()) }
        // Intentionally not saveable: never put an API credential in instance state.
        var key by remember { mutableStateOf("") }
        var searchKey by remember { mutableStateOf("") }
        DisposableEffect(route, ai.config) {
            val editor=EditorExit("模型配置") {
                val current=model.state.value.ai
                !current.saving && (endpoint.trim()!=current.config?.endpoint.orEmpty() || name.trim()!=current.config?.model.orEmpty() || key.isNotEmpty() || searchKey.isNotEmpty())
            }
            editorExit.editor=editor
            onDispose { editorExit.clear(editor) }
        }
        QtField("服务地址",endpoint,{endpoint=it},"请输入 HTTPS 服务地址")
        QtGap()
        QtField("模型名称",name,{name=it},"请输入模型名称")
        val addressChanged = ai.config != null && endpoint.trim() != ai.config.endpoint
        val savedKey = ai.hasKey && !addressChanged
        QtGap()
        QtField("API Key（模型密钥）",key,{key=it},if(savedKey) "留空保留已保存的密钥" else "请输入 API Key",transformation=PasswordVisualTransformation())
        QtGap(QtSpacing.Text)
        Text(if(key.isNotEmpty()) "待保存" else if(savedKey) "已保存" else "未设置",color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        if(addressChanged) { QtGap(QtSpacing.Related); QtNotice("服务地址已更改，请填写对应的模型密钥。") }
        QtGap(QtSpacing.Related)
        QtNotice("支持流式 Chat Completions；协助安装配置还需模型支持工具调用。")
        QtGap()
        QtButton("保存配置",enabled=!ai.busy && !ai.saving) { val submitted=key;model.saveAi(endpoint,name,submitted) {if(key==submitted)key=""} }
        if(ai.hasKey) { QtGap(QtSpacing.Related); QtTextButton("移除此手机的模型凭据",enabled=!ai.busy && !ai.saving) {
            confirmation.ask(ConfirmationContent("移除此手机的模型凭据？", listOf("服务地址" to ai.config?.destination.orEmpty(), "模型" to ai.config?.model.orEmpty()),
                "仅移除本机凭据，不撤销服务商密钥。", "移除凭据", "保留凭据", ConfirmationTone.Danger, Glyph.Lock),
                {!it.ai.busy && !it.ai.saving && it.ai.hasKey && it.ai.config==ai.config}) {model.clearAiKey()}
        } }
        QtGap()
        QtField("Brave Search API Key（选填）",searchKey,{searchKey=it},if(ai.hasSearchKey)"已保存，填写可更换" else "联网检索需单独配置",transformation=PasswordVisualTransformation())
        QtGap(QtSpacing.Related)
        QtNotice("搜索凭据仅发送给 Brave Search，模型与搜索均不影响基础安装。保存不会发起付费请求。")
        QtGap(QtSpacing.Related)
        QtButton("保存搜索凭据",secondary=true,enabled=searchKey.isNotEmpty() && !ai.busy && !ai.saving) {
            val submitted=searchKey;model.saveSearchKey(submitted){if(searchKey==submitted)searchKey=""}
        }
        if(ai.hasSearchKey)QtTextButton("移除此手机的搜索凭据",enabled=!ai.busy && !ai.saving,onClick=model::clearSearchKey)
        if(ai.message.isNotBlank()) Text(ai.message,color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight,modifier=Modifier.padding(top=QtSpacing.Related))
    } else {
        QtGroup {
            QtRow("当前模型", value = ai.config?.model?.takeIf { ai.hasKey } ?: "未配置", last = true)
        }
        if (ai.answer.isNotEmpty()) {
            QtGap(QtSpacing.Related)
            QtNotice(ai.answer)
        }
        val homePrompt=if(state.setup?.complete==true) "查看设置结果" else if(state.setup?.configured==true) "继续验证 QuietTV" else if(state.setup!=null) "继续配置 QuietTV" else "帮我安装 QuietTV"
        QtGap()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            listOf(homePrompt, "这个应用可以停用吗", "分析连接失败").forEach { value ->
                Box(Modifier.heightIn(min = 48.dp).clickable { question = value }, contentAlignment = Alignment.Center) {
                    Text(value, Modifier.clip(RoundedCornerShape(99.dp)).background(c.surface)
                        .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text),
                        color = c.accent, style = QtType.Footnote)
                }
            }
        }
        QtGap()
        QtField("电视问题", question, { question = it.take(2000) }, "输入你想解决的电视问题…", framed = true)
        if(state.appDetails!=null) { QtGap(QtSpacing.Related); QtRow("附上当前应用状态","仅含所选包、版本与启用状态",last=true) {QtSwitch(includeApp,"附上当前应用状态"){includeApp=it}} }
        QtGap()
        QtGroup {
            QtRow("允许读取现场并生成方案", last = true, trailing = {
                QtSwitch(allowTools, "允许读取现场并生成方案", enabled = !ai.busy) { allowTools = it }
            })
        }
        QtGap(QtSpacing.Related)
        QtButton(if(ai.busy) "正在处理" else if(allowTools) "生成并准备方案" else "生成建议",enabled=question.isNotBlank() && !ai.busy && !ai.saving && (!allowTools || !state.busy)) {
            if(ai.config==null || !ai.hasKey) go("ai-settings") else {context=model.aiContext(includeApp);requestKey=state.device?.key;requestRevision=state.operationRevision;requestTools=allowTools;prompt=question}
        }
        if(ai.busy) { QtGap(QtSpacing.Related); QtTextButton("停止本次请求",onClick=model::stopAi) }
        if(ai.message.isNotBlank()) Text(ai.message,color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight,modifier=Modifier.padding(top=QtSpacing.Related))
        if(ai.usage.isNotEmpty()) { QtGap(QtSpacing.Text); Text(ai.usage,color=c.muted,fontSize = QtType.Caption.fontSize,lineHeight = QtType.Caption.lineHeight) }
        ai.handoff?.let { request ->
            QtGap(QtSpacing.Related)
            QtButton(request.tool.title,enabled=request.matches(state)) { onHandoff(request) }
            if(!request.matches(state)) { QtGap(QtSpacing.Related); QtNotice("现场已变化，请重新读取并生成方案。") }
        }
        if(ai.answer.isNotEmpty() && ai.handoff==null) {
            val matches=ai.targetKey==state.device?.key
            QtGap(QtSpacing.Related)
            QtButton("返回当前安装配置任务",secondary=true,enabled=matches && !state.busy) {go("home")}
            QtGap(QtSpacing.Related)
            QtButton("查看应用资格",secondary=true,enabled=matches && !state.busy) {go("apps")}
            QtGap(QtSpacing.Related)
            QtTextButton("打开连接诊断",enabled=matches && !state.busy) {go("adb")}
            if(!matches) { QtGap(QtSpacing.Related); QtNotice("设备已变化，请重新读取现场并生成建议。旧建议不能沿用到另一台电视。") }
        }
        if (ai.config != null && ai.hasKey) {
            AgentTaskPanel(state, model, home.quiet.mobile.ai.BuiltInSkill.Installation, onHandoff)
        }

    }
    if(context!=null) QtSheet("预览本次模型请求","发送到 ${ai.config?.destination.orEmpty()}  模型 ${ai.config?.model.orEmpty()}。由该服务处理，可能产生费用。",{context=null}) {
        Text("$prompt\n\n${context.orEmpty()}",color=c.ink,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        QtGap(QtSpacing.Related)
        QtNotice("未附加截图、文件、完整应用列表或设备地址。请勿在问题中输入访问凭据。")
        if(requestTools) { QtGap(QtSpacing.Related); QtNotice("本次最多十二轮模型，可读取当前任务现场、按已配置能力联网检索并准备方案。核对结果会发送给同一模型服务；电视写入与实际观察由你确认。") }
        QtGap()
        QtButton("发送本次请求") {val data=context.orEmpty();context=null;model.askAi(prompt,data,requestKey,requestTools,requestRevision)}
    }
}
