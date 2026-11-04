package home.quiet.mobile.ui

import androidx.compose.runtime.*
import home.quiet.mobile.desktop.*
import home.quiet.mobile.adb.sameHome
import home.quiet.mobile.task.*

@Composable fun DesktopPlanPanel(state: AssistantState, model: AssistantViewModel) {
    val confirmation=LocalConfirmation.current
    val plans=state.desktopPlans
    val alternatives=plans.filter{it.available && it.route!=DesktopRoute.STANDARD}
    if(plans.isEmpty()) {
        QtTextButton("检查可用设置方式",enabled=state.device!=null && !state.busy,onClick=model::inspectDesktopRoutes)
        return
    }
    if(alternatives.isEmpty()) QtNotice("暂时没有适用的其他设置方式。")
    alternatives.forEach { plan ->
        if(plan.route==DesktopRoute.ORIGINAL_DISABLE) {
            QtNotice("此电视可保留原桌面安装和数据，通过停用原桌面来设置 QuietTV。"+plan.recovery)
            QtButton("停用原桌面并设置",secondary=true,enabled=!state.busy && !state.hasPendingDesktopWrite()) {
                confirmation.ask(ConfirmationContent("停用原桌面并接管？",confirmationDevice(state)+listOf("原桌面" to plan.originalHome.orEmpty(),"接管桌面" to plan.desiredHome.orEmpty()),
                    "保留原桌面安装和数据。停用后部分厂商桌面功能可能不可用。"+plan.recovery,"确认接管","暂不更改",icon=Glyph.Home),
                    {it.matchesConfirmation(state) && plan in it.desktopPlans && System.currentTimeMillis()-plan.createdAt in 0..300000}){model.applyDesktopTakeover(plan)}
            }
        }
        if(plan.route==DesktopRoute.SYSTEM_SETTINGS) {
            QtButton("在电视上选择桌面",secondary=true,enabled=!state.busy && !state.hasPendingDesktopWrite()) {
                confirmation.ask(ConfirmationContent("打开电视桌面设置？",confirmationDevice(state),"请在电视选择 QuietTV，返回后重新检查。","打开设置",icon=Glyph.Settings),
                    {it.matchesConfirmation(state) && plan in it.desktopPlans}){model.openDesktopSettings()}
            }
            QtTextButton("已在电视选择，重新检查",enabled=!state.busy,onClick=model::readInstallation)
        }
    }
}

@Composable fun DesktopMaintenancePanel(state: AssistantState, model: AssistantViewModel) {
    QtTextButton("核对电视维护接口",enabled=state.device!=null && !state.busy,onClick=model::readDesktopService)
    state.desktopService?.let { QtNotice("维护接口  ${it.route?.title ?: "未选择路线"}  ${if(it.enabled)"已启用" else "未启用"}\n接口声明不代表本机已具备执行资格。") }
    QtRow("ADB 保持","需要电视端已认证的配置接口",value="未开放",icon=Glyph.Link,last=true)
    state.error?.let{QtNotice(it,true)}
}

@Composable fun DesktopRecoveryScreen(state: AssistantState, model: AssistantViewModel) {
    val confirmation=LocalConfirmation.current
    val journal=state.desktopJournal?.takeUnless{it.status in setOf("RESTORED","NOT_SENT")}
    QtHeading("回到熟悉的桌面",state.device?.let{"${state.targetName}  当前用户 ${it.user}"} ?: "连接后核对当前设备")
    QtGap()
    val home=journal?.plan?.originalHome ?: state.setup?.originalHome
    QtRow("恢复目标",detail=home ?: "尚无可恢复记录")
    if(journal!=null) {
        QtRow("恢复内容",detail="原启用状态  原默认桌面")
        QtRow("接管记录",value=when(journal.status){"APPLIED"->"已应用";"PARTIAL"->"部分变更已读回";"BASELINE"->"接管前状态";else->"待核对"},last=true)
    } else QtRow("QuietTV 安装",value="保留",last=true)
    QtGap(QtSpacing.Related)
    QtNotice(journal?.plan?.recovery ?: "仅恢复原默认桌面，保留应用和数据。")
    QtGap()
    val canRestore=state.device?.uniqueIdentity==true && !state.busy && !state.hasPendingDesktopWrite() &&
        if(journal!=null) journal.status in setOf("APPLIED","PARTIAL","BASELINE") else state.setup?.let{it.originalHome!=null && !sameHome(it.originalHome,it.desiredHome) && sameHome(it.observedHome,it.desiredHome)}==true
    QtButton("恢复原桌面",enabled=canRestore) {
        confirmation.ask(ConfirmationContent("恢复原桌面？",confirmationDevice(state)+("恢复目标" to home.orEmpty()),
            journal?.plan?.recovery ?: "QuietTV 与其他应用保留。","恢复桌面","暂不更改",icon=Glyph.Home),
            {it.matchesConfirmation(state) && it.desktopJournal==state.desktopJournal && it.setup==state.setup}){
            if(journal!=null)model.restoreDesktopTakeover() else model.restoreDesktop()
        }
    }
    QtTextButton("核对安装与接管记录",enabled=state.device!=null && !state.busy,onClick=model::readInstallation)
    state.error?.let{QtNotice(it,true)}
}
