package home.quiet.mobile.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import home.quiet.mobile.ai.BuiltInSkill
import home.quiet.mobile.task.*
import home.quiet.mobile.adb.sameHome

/** The footer is outside the scrolling body. All writes still use the existing confirmed task. */
@Composable fun DesktopConfigureSheet(state: AssistantState, model: AssistantViewModel, close: () -> Unit,
    show: (String) -> Unit, onAgentHandoff: (AiHomeHandoff) -> Unit, onRecovery: () -> Unit) {
    val c=LocalPrototypeColors.current
    val confirmation=LocalConfirmation.current
    var defaultHome by rememberSaveable(state.device?.key,state.device?.user) { mutableStateOf(true) }
    var aiDetails by rememberSaveable(state.device?.key,state.device?.user) { mutableStateOf(false) }
    val pending=state.hasPendingDesktopWrite()
    val blocked=state.desktopJournal?.status in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN")
    val homeIssue=if(!state.installRead) "尚未核对默认桌面状态，请重新检查。" else
        defaultHomeIssue(state.setup?.observedHome,state.setup?.desiredHome,state.homeSupported)
    val unsupported=defaultHome && homeIssue!=null
    val needsSolutions=state.device!=null && !pending && !blocked && (unsupported || !state.error.isNullOrBlank())
    val aiRunning=state.ai.busy && state.ai.session?.let{it.deviceKey==state.device?.key && it.user==state.device?.user && it.appPackage==null}==true
    QtSheet("配置 QuietTV","",close,footer={
        QtButton("保存并继续",enabled=state.device!=null && !state.busy && state.setup!=null && !pending && !blocked && !unsupported) {
            val setup=state.setup ?: return@QtButton
            val choice=defaultHome
            val nextHome=if(choice)setup.desiredHome else setup.originalHome
            val run={model.configureDesktop(choice);show("home-configuring")}
            val changesHome=nextHome!=null && !sameHome(nextHome,setup.observedHome) && (choice || sameHome(setup.observedHome,setup.desiredHome))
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
        if(pending) { QtGap(QtSpacing.Related);QtNotice("上次操作结果尚未确认，先检查电视当前状态。",true) }
        else if(blocked) { QtGap(QtSpacing.Related);QtNotice("已有桌面接管记录，请先查看恢复方案。")
            QtTextButton("查看恢复方案",enabled=!state.busy,onClick=onRecovery) }
        else if(unsupported && state.device!=null) { QtGap(QtSpacing.Related);QtNotice(requireNotNull(homeIssue)) }
        if(state.busy) { QtGap(QtSpacing.Related);Text(state.phase,color=c.muted,fontSize=14.sp,lineHeight=22.sp) }
        state.error?.let{QtGap(QtSpacing.Related);QtNotice(it,true)}
        if(state.device==null) QtTextButton("重新连接电视",enabled=!state.busy){show("home-connect")}
        else if(pending || unsupported || !state.error.isNullOrBlank()) QtTextButton("重新检查",enabled=!state.busy,onClick=model::readInstallation)
        if(needsSolutions) { QtGap(QtSpacing.Related);DesktopPlanPanel(state,model) }
        if(needsSolutions || aiRunning) {
            QtGap(QtSpacing.Related)
            QtDisclosure(if(aiRunning)"查看解决进度（AI）" else "查找解决办法（AI）",aiDetails,{aiDetails=!aiDetails}) {
                AgentTaskPanel(state,model,BuiltInSkill.Desktop){request->onAgentHandoff(request)}
            }
        }
    }
}
