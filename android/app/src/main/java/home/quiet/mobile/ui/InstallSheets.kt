package home.quiet.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*

@Composable internal fun PhoneAppInstallSheet(
    state: AssistantState,
    close: () -> Unit,
    pick: () -> Unit,
    install: (InstallPlan) -> Unit,
    reconcile: () -> Unit,
) {
    val colors = LocalPrototypeColors.current
    val device = state.device
    val plan = state.phoneAppInstallPlan?.takeIf { device != null && it.deviceKey == device.key && it.user == device.user }
    val pending = state.hasPendingDesktopWrite()
    val canRetry = device != null && (plan == null || state.error != null)
    val closeLabel = if (state.busy && state.activeTask == "INSTALL_APK") "收起" else "取消"
    QtSheet("确认安装", "", close, wrapContent = true, footer = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            Box(Modifier.weight(.7f)) { QtButton(closeLabel, secondary = true, onClick = close) }
            Box(Modifier.weight(1.3f)) {
                when {
                    pending -> QtButton("核对安装结果", enabled = !state.busy && device != null, onClick = reconcile)
                    canRetry && !state.busy -> QtButton("重新选择 APK", onClick = pick)
                    else -> QtButton("安装到电视", enabled = !state.busy && device?.uniqueIdentity == true && plan != null) {
                        plan?.let(install)
                    }
                }
            }
        }
    }) {
        if (plan != null && device != null) {
            val apk = plan.artifact
            QtGroup {
                QtRow(apk.label, "版本 ${apk.versionName.ifBlank { apk.versionCode.toString() }}",
                    minHeight = 60.dp, leading = { ArchiveIcon(apk.path, 35.dp) }, last = true)
            }
            QtGap()
            Text("安装详情", style = QtType.Footnote, color = colors.ink, fontWeight = FontWeight.SemiBold)
            QtGap(QtSpacing.Text)
            val details = listOf(
                "文件" to "${apk.name}  ${formatSize(apk.bytes)}",
                "来源" to "手机本地文件",
                "签名校验" to "通过",
                "电视系统" to "Android ${device.release}",
            )
            QtGroup {
                details.forEachIndexed { index, (label, value) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp)
                        .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Text),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                        Text(label, style = QtType.Footnote, color = colors.ink)
                        Text(value, modifier = Modifier.weight(1f), style = QtType.Footnote,
                            color = colors.muted, textAlign = TextAlign.End)
                    }
                    if (index < details.lastIndex) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(colors.line))
                }
            }
        }
        if (state.busy) {
            if (plan != null) QtGap(QtSpacing.Related)
            Text(state.phase, style = QtType.Footnote, color = colors.muted)
            QtGap(QtSpacing.Text)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.soft)
        } else {
            val message = state.error ?: when {
                pending -> "安装结果待核对。"
                device == null -> "电视连接已断开，请重新连接。"
                !device.uniqueIdentity -> "当前电视仅支持读取，无法安装。"
                plan == null -> "请选择要安装的 APK。"
                else -> null
            }
            if (message != null) {
                if (plan != null) QtGap(QtSpacing.Related)
                QtNotice(message, true)
            }
        }
    }
}

@Composable fun InstallSheets(sheet: String?, state: AssistantState, model: AssistantViewModel, pick: () -> Unit, close: () -> Unit, show: (String) -> Unit, onAgentHandoff:(AiHomeHandoff)->Unit = {}, onRecovery:()->Unit = {}, performance:()->Unit = {}, openPersonal: () -> Unit = {}) {
    val c = LocalPrototypeColors.current
    val confirmation = LocalConfirmation.current
    val stage = if (sheet == "home-configuring") "home-configure" else sheet
    var checking by rememberSaveable(stage) { mutableStateOf<Int?>(null) }
    var checkingColdBoot by rememberSaveable(stage) { mutableStateOf(false) }
    var details by rememberSaveable(stage) { mutableStateOf(false) }
    if (sheet == "home-plan" || sheet == "package") QtSheet(if (sheet == "home-plan") "安装 QuietTV" else "安装包确认", "", close, height = if (sheet == "home-plan") fullSheetHeight() else null) {
        val device = state.device; val artifact = state.artifact; val plan = state.installPlan
        QtGroup {
            QtRow(device?.model ?: "尚未连接电视", device?.let { "Android ${it.release}  当前用户 ${it.user}" }, icon = Glyph.Tv)
            QtRow(artifact?.label ?: "QuietTV 适配安装包", artifact?.let { "${it.versionName}  构建 ${it.versionCode}" }, icon = Glyph.Package, last = true)
        }
        if (plan != null) QtRow("安装方式", value = if(plan.existing?.versionCode==plan.artifact.versionCode) "同版重新安装  保留现有数据" else if (plan.existing?.installed == true) "覆盖升级  保留现有数据" else "当前用户安装", last = true)
        val releaseNotes = state.selectedRelease?.takeIf { sheet == "home-plan" && (artifact == null || artifact.sha256 == it.sha256) }
        if (releaseNotes != null && (releaseNotes.features.isNotEmpty() || releaseNotes.fixes.isNotEmpty())) {
            QtGap(QtSpacing.Related)
            val lines = buildList {
                add("适配档位  ${releaseNotes.compatibilityLabel}")
                releaseNotes.features.take(3).forEachIndexed { idx, text -> add("${idx + 1}. $text") }
                releaseNotes.fixes.take(2).forEach { text -> add("修复  $text") }
            }
            QtNotice(lines.joinToString("\n"))
        }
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
            Text(state.phase, color = c.muted, fontSize = QtType.Footnote.fontSize, modifier = Modifier.padding(top = QtSpacing.Content))
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = QtSpacing.Related), color = c.accent, trackColor = c.soft)
        }
        PerformanceBaselinePrompt(state,performance)
        if (plan != null) { QtGap(); QtButton("确认安装", enabled = !state.busy && device?.uniqueIdentity == true && !state.hasPendingDesktopWrite() && (sheet!="home-plan" || plan.purpose==InstallPurpose.QUIET_TV)) { model.installPrepared(); if (sheet == "home-plan") show("home-progress") else close() } }
        else {
            if (artifact != null) { QtGap(); QtButton("核对安装条件", enabled = !state.busy && device != null && !artifact.splitRequired, onClick = { model.prepareInstall(if(sheet=="home-plan") InstallPurpose.QUIET_TV else InstallPurpose.GENERAL) }) }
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
    if (sheet == "home-progress") QtSheet("安装 QuietTV", "", close, height = fullSheetHeight()) {
        val installing = state.busy && state.activeTask in installTasks
        val installed = state.device != null && state.installRead && state.setup != null
        TvInstallPreviewCard(
            state = state,
            title = state.phase.substringBefore("  ").ifBlank { "安装 QuietTV" },
            installing = installing,
            installed = installed,
            complete = false,
        )
        QtGap()
        Text(state.phase, color = c.ink, fontSize = QtType.Body.fontSize, lineHeight = QtType.Body.lineHeight)
        if (state.busy) {
            state.progress?.let { progress ->
                androidx.compose.material3.LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth().padding(top = QtSpacing.Content), color = c.accent, trackColor = c.soft)
                Text("${(progress.fraction * 100).toInt()}%", color = c.muted, fontSize = QtType.Footnote.fontSize, modifier = Modifier.padding(top = QtSpacing.Text))
            } ?: androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = QtSpacing.Content), color = c.accent, trackColor = c.soft)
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
    if(sheet=="home-result") QtSheet("QuietTV 已安装", "", close, height = fullSheetHeight()) {
        val receipt=state.installation?.takeIf { r->state.device?.let(r::belongsTo)==true }
        if(receipt!=null && state.installRead) {
            QtGroup {
                QtRow(state.targetName,"当前用户 ${receipt.user}",icon=Glyph.Tv)
                QtRow("QuietTV", "${receipt.versionName}  构建 ${receipt.versionCode}",icon=Glyph.Package,last=true)
            }
            QtNotice(if(receipt.taskId>0) "安装结果已读回并保存。" else "已读取此电视的安装状态。")
            if(receipt.enabled !in 0..1) QtNotice("QuietTV 当前已停用，保留原状态，不会自动启用。")
            val launchText=when(receipt.launch) {
                LaunchStatus.VERIFIED->"已核对 QuietTV 位于前台"
                LaunchStatus.PENDING->"打开请求已准备，结果需核对"
                LaunchStatus.UNCONFIRMED->"安装已完成，打开结果尚未确认"
                LaunchStatus.REFUSED->"安装已完成，电视未接受打开请求"
                else->null
            }
            launchText?.let{QtNotice(it)}
            state.error?.let{QtNotice(it,true)}
            QtGap()
            QtButton(if(state.busy) "正在处理" else "打开 QuietTV",enabled=receipt.canOpen && !state.busy && !state.hasPendingDesktopWrite(),onClick=model::openQuietTv)
            QtGap(QtSpacing.Related)
            QtButton("去桌面设置外观",secondary=true,enabled=!state.busy){ close(); openPersonal() }
            QtGap(QtSpacing.Related)
            QtButton("完成",secondary=true,enabled=!state.busy,onClick=close)
            QtTextButton("检查 QuietTV 更新",enabled=!state.busy && !state.hasPendingDesktopWrite()) { show("home-plan");model.prepareRecommended() }
            QtTextButton("设置默认桌面与守护",enabled=!state.busy && !state.hasPendingDesktopWrite()) { show("home-configure") }
            if(state.setup?.configured==true) QtTextButton("查看使用验证",enabled=!state.busy) { show("home-verify") }
        } else {
            QtNotice("先重新核对此电视的安装状态。")
            QtButton("核对安装状态",enabled=!state.busy && state.device!=null,onClick=model::readInstallation)
        }
        if(state.hasPendingDesktopWrite()) QtTextButton("核对操作结果",enabled=!state.busy,onClick=model::readInstallation)
    }
    if (sheet == "home-configure" || sheet == "home-configuring") DesktopConfigureSheet(state,model,close,show,onAgentHandoff,onRecovery)
    if (sheet == "home-verify") QtSheet(checking?.let { checkNames[it] } ?: if (state.setup?.complete == true) "设置已完成" else "验证使用效果", "", { if (checking != null) checking = null else close() }, height = fullSheetHeight()) {
        val index = checking
        if (index != null) {
            if(index==1) {
                QtRow("正在记录",value=if(checkingColdBoot)"断电冷启动" else "系统重启",last=true)
                QtTextButton(if(checkingColdBoot)"切换到重启记录" else "切换到冷启动记录"){checkingColdBoot=!checkingColdBoot}
            }
            Text("请根据此次配置后的实际观察记录结果。", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            QtGap()
            fun record(value:String) { if(index==1 && checkingColdBoot)model.recordColdBootCheck(value) else model.recordUsageCheck(index,value);checking=null }
            QtButton("记录通过") { record("PASS") }
            QtGap(QtSpacing.Related)
            QtButton("记录未通过", secondary = true) { record("FAIL") }
            QtTextButton("稍后验证") { record("PENDING") }
        } else {
            Text("按实际观察逐项记录，可稍后继续。", color = c.muted, fontSize = QtType.Footnote.fontSize, modifier = Modifier.padding(bottom = QtSpacing.Content))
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
