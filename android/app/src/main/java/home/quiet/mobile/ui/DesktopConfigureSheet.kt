package home.quiet.mobile.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import home.quiet.mobile.ai.BuiltInSkill
import home.quiet.mobile.task.*

/** The footer is outside the scrolling body. All writes still use the existing confirmed task. */
@Composable fun DesktopConfigureSheet(state: AssistantState, model: AssistantViewModel, close: () -> Unit,
    show: (String) -> Unit, onAgentHandoff: (AiHomeHandoff) -> Unit) {
    val c=LocalPrototypeColors.current
    val confirmation=LocalConfirmation.current
    var defaultHome by rememberSaveable(state.device?.key) { mutableStateOf(true) }
    var details by rememberSaveable(state.device?.key) { mutableStateOf(false) }
    var routes by rememberSaveable(state.device?.key) { mutableStateOf(false) }
    var aiDetails by rememberSaveable(state.device?.key) { mutableStateOf(false) }
    val blocked=state.desktopJournal?.status in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN")
    QtSheet("配置 QuietTV","",close,footer={
        QtButton("保存并继续",enabled=!state.busy && state.setup!=null && !state.hasPendingDesktopWrite() && !blocked && (!defaultHome || state.homeSupported)) {
            val setup=state.setup ?: return@QtButton
            val choice=defaultHome
            val nextHome=if(choice)setup.desiredHome else setup.originalHome
            val run={model.configureDesktop(choice);show("home-configuring")}
            val changesHome=nextHome!=null && nextHome!=setup.observedHome && (choice || setup.observedHome==setup.desiredHome)
            if(!changesHome)run() else confirmation.ask(ConfirmationContent(
                if(choice)"设为默认桌面？" else "恢复原默认桌面？",
                confirmationDevice(state)+listOf("当前桌面" to setup.observedHome.orEmpty(),"变更后" to nextHome.orEmpty()),
                if(choice)"可按记录恢复原桌面。" else "QuietTV 与其他应用保留。",
                if(choice)"设置桌面" else "恢复桌面","暂不更改",icon=Glyph.Home),
                {it.matchesConfirmation(state) && it.setup==setup},run)
        }
        QtTextButton("稍后配置",onClick=close)
    }) {
        Text(state.device?.let{"${state.targetName}  当前用户 ${it.user}"} ?: "尚未连接电视",color=c.muted,fontSize=13.sp,lineHeight=20.sp)
        QtGap(QtSpacing.Related)
        QtGroup { QtRow("设为默认桌面",icon=Glyph.Home,last=true,trailing={QtSwitch(defaultHome,"设为默认桌面",enabled=!state.busy,onChange={defaultHome=it})}) }
        QtGap(QtSpacing.Text)
        Text("保留原桌面和应用数据。",color=c.muted,fontSize=13.sp,lineHeight=20.sp)
        if(state.hasPendingDesktopWrite()) { QtGap(QtSpacing.Related);QtNotice("有待核对的写入，请先重新核对桌面。",true)
            QtTextButton("重新核对安装与桌面",enabled=!state.busy,onClick=model::readInstallation) }
        else if(blocked) { QtGap(QtSpacing.Related);QtNotice("已有专项接管记录，请先在恢复中心核对或恢复原桌面。") }
        else if(!state.homeSupported && defaultHome) { QtGap(QtSpacing.Related);QtNotice("此电视暂不支持直接设置，可在更多配置中查看其他接管方式。") }
        if(state.busy) { QtGap(QtSpacing.Related);Text(state.phase,color=c.muted,fontSize=14.sp,lineHeight=22.sp) }
        state.error?.let{QtGap(QtSpacing.Related);QtNotice(it,true)}
        QtGap(QtSpacing.Related)
        QtDisclosure(if(details)"收起更多配置" else "更多配置",details,{details=!details}) {
            QtDisclosure(if(routes)"收起其他接管方式" else "其他接管方式",routes,{routes=!routes}) { DesktopPlanPanel(state,model) }
            if(!state.hasPendingDesktopWrite()) QtTextButton("重新核对安装与桌面",enabled=!state.busy,onClick=model::readInstallation)
            QtDisclosure(if(aiDetails)"收起 AI 详情" else "AI 协助",aiDetails,{aiDetails=!aiDetails}) {
                AgentTaskPanel(state,model,BuiltInSkill.Desktop){request->onAgentHandoff(request)}
            }
        }
        if(!details && state.ai.busy) QtTextButton("查看 AI 进度"){details=true;aiDetails=true}
    }
}
