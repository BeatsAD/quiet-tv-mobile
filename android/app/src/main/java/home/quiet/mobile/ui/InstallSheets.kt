package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*

@Composable fun InstallSheets(sheet: String?, state: AssistantState, model: AssistantViewModel, pick: () -> Unit, close: () -> Unit, show: (String) -> Unit, onAgentHandoff:(AiHomeHandoff)->Unit = {}) {
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val stage = if (sheet == "home-configuring") "home-configure" else sheet
    var checking by rememberSaveable(stage) { mutableStateOf<Int?>(null) }
    var checkingColdBoot by rememberSaveable(stage) { mutableStateOf(false) }
    var defaultHome by rememberSaveable(stage) { mutableStateOf(true) }
    var details by rememberSaveable(stage) { mutableStateOf(false) }
    if (sheet == "home-plan" || sheet == "package") QtSheet(if (sheet == "home-plan") "安装 QuietTV" else "安装包确认", "", close) {
        val device = state.device; val artifact = state.artifact; val plan = state.installPlan
        QtGroup {
            QtRow(device?.model ?: "尚未连接电视", device?.let { "Android ${it.release}  当前用户 ${it.user}" }, icon = Glyph.Tv)
            QtRow(artifact?.label ?: "QuietTV 适配安装包", artifact?.let { "${it.versionName}  构建 ${it.versionCode}" }, icon = Glyph.Package, last = true)
        }
        if (plan != null) QtRow("安装方式", value = if (plan.existing?.installed == true) "覆盖升级  保留现有数据" else "当前用户安装", last = true)
        if (artifact != null) {
            QtTextButton(if (details) "收起安装详情" else "安装详情") { details = !details }
            if (details) QtGroup {
                QtRow("应用身份", detail = artifact.packageName)
                QtRow("签名核验", value = "完整签名已通过")
                QtRow("文件来源", value = when { artifact.origin == "SIGNED_RELEASE" -> "官方签名发布清单"; artifact.origin.startsWith("RECOVERY:") -> "记录中的 APK 副本"; artifact.origin == "TV_DOWNLOAD" -> "电视 Download 目录"; else -> "手机本地文件" })
                QtRow("最低安卓版本", value = "API ${artifact.minimumSdk}")
                QtRow("原生架构", value = artifact.abis.joinToString("  ").ifBlank { "不限定架构" })
                QtRow("文件大小", value = formatSize(artifact.bytes), last = plan == null)
                if (plan != null) {
                    QtRow("可用空间", value = formatSize(plan.freeBytes))
                    QtRow("原默认桌面", detail = plan.originalHome ?: "此固件尚不能明确读取", last = true)
                }
            }
            if (artifact.splitRequired) { QtGap(QtSpacing.Related); QtNotice("此 APK 需要分包集合，当前不会安装。", true) }
            if (artifact.origin.startsWith("RECOVERY:")) { QtGap(QtSpacing.Related); QtNotice("APK 副本可重装应用，不能恢复账号、设置和进度。") }
        }
        if (state.busy) {
            Text(state.phase, color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp))
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), color = c.accent, trackColor = c.soft)
        }
        if (plan != null) { QtGap(); QtButton("确认安装", enabled = !state.busy && device?.uniqueIdentity == true && !state.hasPendingDesktopWrite()) { model.installPrepared(); if (sheet == "home-plan") show("home-progress") else close() } }
        else {
            if (artifact != null) { QtGap(); QtButton("核对安装条件", enabled = !state.busy && device != null && !artifact.splitRequired, onClick = model::prepareInstall) }
            if (sheet == "home-plan" && artifact == null) { QtGap(); QtButton("获取官方适配包", enabled = !state.busy && device != null, onClick = model::prepareRecommended) }
        }
        if(state.hasPendingDesktopWrite()) {
            QtGap(QtSpacing.Related)
            QtNotice("有结果未知的写入。先读取实际结果，不会重复安装。",true)
            QtTextButton("重新核对安装与桌面",enabled=!state.busy,onClick=model::readInstallation)
        }
        QtGap(QtSpacing.Related)
        QtButton("选择本地 APK", secondary = true, enabled = !state.busy, onClick = pick)
        state.error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
        AgentTaskPanel(state,model,home.quiet.mobile.ai.BuiltInSkill.Installation,onAgentHandoff)
        QtTextButton("取消", onClick = close)
    }
    if (sheet == "home-progress") QtSheet("安装 QuietTV", "", close) {
        Text(state.phase, color = c.ink, fontSize = 17.sp, lineHeight = 24.sp)
        if (state.busy) {
            state.progress?.let { progress ->
                androidx.compose.material3.LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), color = c.accent, trackColor = c.soft)
                Text("${(progress.fraction * 100).toInt()}%", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            } ?: androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), color = c.accent, trackColor = c.soft)
        }
        state.device?.let { QtRow(it.model, "当前用户 ${it.user}", icon = Glyph.Tv, last = true) }
        if(!state.busy && state.hasPendingDesktopWrite()) QtNotice("现场尚未与原记录匹配。保留待核对状态，请勿重复安装或更改桌面。",true)
        state.error?.let { QtNotice(it, true) }
        QtGap()
        if (!state.busy && state.device == null) QtButton("重新连接并核对") { show("home-connect") }
        else if (!state.busy) QtButton("核对安装状态") { model.readInstallation() }
        if(!state.busy)AgentTaskPanel(state,model,home.quiet.mobile.ai.BuiltInSkill.Diagnosis,onAgentHandoff)
        QtTextButton("收起", onClick = close)
        if (state.busy) QtTextButton("停止后续步骤") { confirmation.stopTask(state, model) }
    }
    if (sheet == "home-configure" || sheet == "home-configuring") QtSheet("配置 QuietTV", "", close) {
        QtGroup { QtRow("设为默认桌面", icon = Glyph.Home, last = true, trailing = { QtSwitch(defaultHome, "设为默认桌面", enabled = !state.busy, onChange = { defaultHome = it }) }) }
        QtTextButton(if (details) "收起更多配置" else "更多配置") { details = !details }
        if (details) {
            QtGroup {
                QtRow("ADB 保持", "需要电视端已认证的配置接口", icon = Glyph.Link, last = true, trailing = { QtSwitch(false, "ADB 保持", enabled = false, onChange = {}) })
            }
            DesktopPlanPanel(state,model)
            QtNotice("保留原桌面与恢复记录。配置读回不代表使用效果已验证。")
        }
        if (!state.homeSupported && defaultHome) QtNotice("此固件默认桌面配置路线尚未适配，可在电视上设置后重新核对。")
        if (state.busy) Text(state.phase, color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
        state.error?.let { QtNotice(it, true) }
        QtGap()
        QtButton("保存并继续", enabled = !state.busy && state.setup != null && !state.hasPendingDesktopWrite() && state.desktopJournal?.status !in setOf("APPLIED","PARTIAL","APPLYING","RESTORING","UNKNOWN") && (!defaultHome || state.homeSupported)) {
            val setup = state.setup ?: return@QtButton
            val choice = defaultHome
            val nextHome = if (choice) setup.desiredHome else setup.originalHome
            val run = { model.configureDesktop(choice); show("home-configuring") }
            val changesHome = nextHome != null && nextHome != setup.observedHome && (choice || setup.observedHome == setup.desiredHome)
            if (!changesHome) run() else confirmation.ask(ConfirmationContent(
                if (choice) "设为默认桌面？" else "恢复原默认桌面？",
                confirmationDevice(state) + listOf("当前桌面" to setup.observedHome.orEmpty(), "变更后" to nextHome.orEmpty()),
                if (choice) "可按记录恢复原桌面。" else "QuietTV 与其他应用保留。",
                if (choice) "设置桌面" else "恢复桌面", "暂不更改", icon = Glyph.Home),
                { it.matchesConfirmation(state) && it.setup == setup }, run)
        }
        QtTextButton("重新核对安装与桌面", enabled = !state.busy, onClick = model::readInstallation)
        val proposal=state.ai.proposal
        if(proposal?.route=="system_settings" && proposal.available) {
            QtButton("打开电视桌面设置",secondary=true,enabled=!state.busy && !state.hasPendingDesktopWrite()) {
                confirmation.ask(ConfirmationContent("打开电视桌面设置？",confirmationDevice(state),"请在电视上选择 QuietTV，返回后重新核对。","打开设置",icon=Glyph.Settings),
                    {it.matchesConfirmation(state) && it.ai.proposal==proposal}){model.openDesktopSettings()}
            }
        }
        AgentTaskPanel(state,model,home.quiet.mobile.ai.BuiltInSkill.Desktop,onAgentHandoff)
        QtTextButton("稍后配置", onClick = close)
    }
    if (sheet == "home-verify") QtSheet(checking?.let { checkNames[it] } ?: if (state.setup?.complete == true) "设置已完成" else "验证使用效果", "", { if (checking != null) checking = null else close() }) {
        val index = checking
        if (index != null) {
            if(index==1) {
                QtRow("正在记录",value=if(checkingColdBoot)"断电冷启动" else "系统重启",last=true)
                QtTextButton(if(checkingColdBoot)"切换到重启记录" else "切换到冷启动记录"){checkingColdBoot=!checkingColdBoot}
            }
            Text("请根据此次配置后的实际观察记录结果。", color = c.muted, fontSize = 14.sp, lineHeight = 22.sp)
            QtGap()
            fun record(value:String) { if(index==1 && checkingColdBoot)model.recordColdBootCheck(value) else model.recordUsageCheck(index,value);checking=null }
            QtButton("记录通过") { record("PASS") }
            QtGap(QtSpacing.Related)
            QtButton("记录未通过", secondary = true) { record("FAIL") }
            QtTextButton("稍后验证") { record("PENDING") }
        } else {
            Text("按实际观察逐项记录，可稍后继续。", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 16.dp))
            QtGroup { checkNames.forEachIndexed { i, name ->
                val check = state.setup?.checks?.get(i)
                val value=if(i==1 && check?.value=="PASS" && state.setup?.coldBoot?.value!="PASS") "冷启动${checkLabel(state.setup?.coldBoot?.value)}" else checkLabel(check?.value)
                QtRow(name, value = value, icon = if (check?.value == "PASS" && (i!=1 || state.setup?.coldBoot?.value=="PASS")) Glyph.Success else Glyph.Tv, last = i == 3,
                    enabled = state.setup?.configured == true && !state.busy, onClick = { checking = i;checkingColdBoot=i==1 && check?.value=="PASS" })
            } }
            QtTextButton("读取当前开机与前台状态",enabled=state.device!=null && !state.busy && state.setup!=null,onClick=model::readBootEvidence)
            state.setup?.bootEvidence?.let{e-> QtNotice("当前样本  ${e.uptimeSeconds?.let{"运行 $it 秒"} ?: "运行时长未读取"}\n前台  ${e.foregroundPackage ?: "未能核对"}\n${if(e.changedBoot)"与上次样本的开机标识不同。" else "当前样本不能判断是否经历重启。"}不能据此确认首个可操作桌面或冷启动通过。")}
            AgentTaskPanel(state,model,home.quiet.mobile.ai.BuiltInSkill.Diagnosis,onAgentHandoff)
            QtTextButton(if (state.setup?.complete == true) "完成" else "稍后验证", onClick = close)
        }
    }
}
private fun checkLabel(value: String?) = when (value) { "PASS" -> "已通过"; "FAIL" -> "未通过"; else -> "待验证" }
