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
    QtSheet("配置 QuietTV","",close,height=fullSheetHeight(),footer={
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
        if (state.homeStep() == HomeStep.Verify) QtTextButton("继续验证", enabled = !state.busy) { show("home-verify") }
        QtTextButton("稍后配置",onClick=close)
    }) {
        Text(state.device?.let{"${state.targetName}  当前用户 ${it.user}"} ?: "尚未连接电视",color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        QtGap(QtSpacing.Related)
        if (state.device != null && state.installRead && state.setup == null && !pending && !state.busy && state.error == null) {
            QtNotice("请先在电视页安装 QuietTV。")
            return@QtSheet
        }
        QtGroup { QtRow("设为默认桌面",icon=Glyph.Home,last=true,trailing={QtSwitch(defaultHome,"设为默认桌面",enabled=!state.busy,onChange={defaultHome=it})}) }
        QtGap(QtSpacing.Text)
        Text("保留原桌面和应用数据。",color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        val guard = state.tvGuard
        if (guard != null && state.device != null && !pending) {
            QtGap(QtSpacing.Content)
            QtSection("桌面守护与调试保持")
            QtGap(QtSpacing.Text)
            var chosenOriginal by rememberSaveable(state.device.key, guard.selectedOriginal, guard.candidates.joinToString(",")) {
                mutableStateOf(guard.selectedOriginal.ifBlank { guard.candidates.firstOrNull().orEmpty() })
            }
            QtGroup {
                QtRow("桌面守护", detail = if (guard.active) "已启用  原桌面 ${guard.selectedOriginal.substringBefore('/')}" else if (!guard.supported) "当前系统档位不适用" else if (guard.paused) "已暂停" else "未启用", value = if (guard.active) "运行中" else if (guard.paused) "已暂停" else "未开启", icon = Glyph.Lock)
                QtRow("安全设置权限", value = if (guard.writeSecureGranted) "已授予" else "启用时自动授予", icon = Glyph.Settings)
                QtRow("保持电视 ADB 常开", detail = if (guard.adbReady) "重启后尝试恢复调试开关" else "防重启后失去手机连接", last = true, trailing = {
                    QtSwitch(guard.keepAdb, "保持电视 ADB 常开", enabled = !state.busy && guard.adbOnlySupported) { model.setTvKeepAdb(it) }
                })
            }
            if (guard.supported && guard.candidates.size > 1) {
                QtGap(QtSpacing.Related)
                QtChoices(guard.candidates.map { it.substringBefore('/') }, chosenOriginal.substringBefore('/')) { pkg ->
                    chosenOriginal = guard.candidates.firstOrNull { it.substringBefore('/') == pkg } ?: chosenOriginal
                }
            }
            if (guard.supported) {
                QtGap(QtSpacing.Related)
                if (guard.active) {
                    QtButton("暂停桌面守护", secondary = true, enabled = !state.busy) { model.pauseTvGuard() }
                } else {
                    QtButton(if (guard.paused) "恢复桌面守护" else "授予权限并启用桌面守护", secondary = !unsupported, enabled = !state.busy) {
                        model.enableTvGuard(chosenOriginal.ifBlank { null }, resume = guard.paused)
                    }
                }
                if (guard.proxyActive) {
                    QtGap(QtSpacing.Related)
                    QtTextButton("修复桌面中转代理", enabled = !state.busy, onClick = model::repairTvProxy)
                }
            }
            if (guard.problem.isNotBlank()) { QtGap(QtSpacing.Text); QtNotice(guard.problem, true) }
        }
        if(pending) { QtGap(QtSpacing.Related);QtNotice("上次操作结果尚未确认，先检查电视当前状态。",true) }
        else if(blocked) { QtGap(QtSpacing.Related);QtNotice("已有桌面接管记录，请先查看恢复方案。")
            QtTextButton("查看恢复方案",enabled=!state.busy,onClick=onRecovery) }
        else if(unsupported && state.device!=null) { QtGap(QtSpacing.Related);QtNotice(requireNotNull(homeIssue)) }
        if(state.busy) { QtGap(QtSpacing.Related);Text(state.phase,color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight) }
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
