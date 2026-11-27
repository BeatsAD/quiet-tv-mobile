package home.quiet.mobile.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import home.quiet.mobile.ai.*
import home.quiet.mobile.task.*

/** Same-page entry; a selected skill supplies the goal, no chat input required. */
@Composable fun AgentTaskPanel(state:AssistantState,model:AssistantViewModel,skill:BuiltInSkill,onHandoff:(AiHomeHandoff)->Unit) {
    val c=LocalPrototypeColors.current
    val confirmation=LocalConfirmation.current
    val session=state.ai.session?.takeIf{it.deviceKey==state.device?.key && (if(skill==BuiltInSkill.Application)it.appPackage!=null && it.appPackage==state.appDetails?.state?.packageName else it.appPackage==null)}
    fun request(resume:Boolean) {
        val expected=state
        val selected=if(resume)session?.skill ?: skill else skill
        confirmation.ask(ConfirmationContent(
            if(resume)"继续本次研究？" else "AI ${selected.title}",
            confirmationDevice(expected)+listOf("模型服务" to expected.ai.config?.destination.orEmpty(),"模型" to expected.ai.config?.model.orEmpty(),
                "联网检索" to if(expected.ai.hasSearchKey)"已配置" else "未配置"),
            model.aiContext(selected==BuiltInSkill.Application)+"\n\n本任务最多十二轮模型请求，可能产生服务费用。按已配置能力检索必要资料，写入仍通过原有确认；可随时暂停。不会上传截图、完整应用列表或访问凭据。",
            if(resume)"核对现场并继续" else "开始本次研究",icon=Glyph.Ai),
            {it.matchesAgentPreview(expected,selected) && (!resume || it.ai.session?.id==expected.ai.session?.id)}) {
            if(resume)model.resumeAgent() else model.startSkill(selected,expected)
        }
    }
    QtGap(QtSpacing.Related)
    if(state.ai.config==null || !state.ai.hasKey) {
        QtNotice("AI 为可选能力，可在“我的”中配置模型。当前安装与管理流程无需 AI。")
    } else {
        QtTextButton(if(state.ai.busy)"正在研究解决办法" else "AI ${skill.title}",enabled=!state.busy && !state.ai.busy && !state.ai.saving) {request(false)}
    }
    if(session!=null) {
        Text(session.message.ifBlank{state.ai.message},color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        if(state.ai.answer.isNotBlank()) { QtGap(QtSpacing.Text);Text(state.ai.answer,color=c.ink,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight) }
        state.ai.proposal?.let { proposal ->
            QtGap(QtSpacing.Related);QtNotice(proposal.reason+"\n"+proposal.limitation,!proposal.available)
            proposal.sources.forEach{url->Text(url,color=c.muted,fontSize = QtType.Caption.fontSize,lineHeight = QtType.Caption.lineHeight)}
        }
        state.ai.handoff?.takeIf{it.tool!=InstallTool.ProposeApp}?.let { request ->
            QtGap(QtSpacing.Related);QtButton(request.tool.title,enabled=request.matches(state)){onHandoff(request)}
        }
        if(state.ai.busy) QtTextButton("暂停 AI 研究",onClick=model::stopAi)
        else if(session.canResume(state.device?.key,state.device?.user,state.ai.config?.json(),state.appDetails?.state?.packageName,state.appDetails?.state?.versionCode))
            QtTextButton("核对并继续本次研究",enabled=!state.busy && state.ai.hasKey){request(true)}
    }
}
