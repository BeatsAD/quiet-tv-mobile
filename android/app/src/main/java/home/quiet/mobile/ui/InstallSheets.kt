package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.task.*

@Composable fun InstallSheets(sheet: String?, state: AssistantState, model: AssistantViewModel, pick: () -> Unit, close: () -> Unit) {
    val c = LocalPrototypeColors.current
    var checking by rememberSaveable { mutableStateOf<Int?>(null) }
    var defaultHome by rememberSaveable(sheet) { mutableStateOf(true) }
    if (sheet == "home-plan" || sheet == "package") QtSheet(if (sheet == "home-plan") "确认安装计划" else "安装包确认", "核对目标电视与安装包。", close) {
        val device = state.device; val artifact = state.artifact; val plan = state.installPlan
        QtGroup {
            QtRow(device?.model ?: "尚未连接电视", device?.let { "Android ${it.release}  当前用户 ${it.user}" }, value = if (device != null) "已核对" else "未连接", icon = Glyph.Tv)
            QtRow(artifact?.label ?: "QuietTV 适配安装包", artifact?.let { "${it.versionName}  构建 ${it.versionCode}\n${it.packageName}" } ?: "下载官方版本，或选择手机上的完整 APK", icon = Glyph.Package, last = true)
        }
        if (artifact != null) {
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("签名核验", value = "完整签名已通过")
                QtRow("文件来源", value = when { artifact.origin == "SIGNED_RELEASE" -> "官方签名发布清单"; artifact.origin.startsWith("RECOVERY:") -> "记录中的 APK 副本"; artifact.origin == "TV_DOWNLOAD" -> "电视 Download 目录"; else -> "手机本地文件" })
                QtRow("最低安卓版本", value = "API ${artifact.minimumSdk}")
                QtRow("原生架构", value = artifact.abis.joinToString("  ").ifBlank { "不限定架构" })
                QtRow("文件大小", value = formatSize(artifact.bytes), last = true)
            }
            if (artifact.splitRequired) { QtGap(QtSpacing.Related); QtNotice("此 APK 需要分包集合，当前不会安装。", true) }
        }
        if (plan != null) {
            QtGap(QtSpacing.Related)
            QtGroup {
                QtRow("安装方式", value = if (plan.existing?.installed == true) "覆盖升级  保留现有数据" else "当前用户安装")
                QtRow("可用空间", value = formatSize(plan.freeBytes))
                QtRow("原默认桌面", detail = plan.originalHome ?: "此固件尚不能明确读取", last = true)
            }
            if (artifact?.origin?.startsWith("RECOVERY:") == true) { QtGap(QtSpacing.Related); QtNotice("APK 副本可重装应用，不能恢复账号、设置和进度。") }
            QtGap()
            QtButton("确认计划并开始", enabled = !state.busy && device?.uniqueIdentity == true) { model.installPrepared(); close() }
        } else {
            if (artifact != null) { QtGap(); QtButton("核对安装条件", enabled = !state.busy && device != null && !artifact.splitRequired, onClick = model::prepareInstall) }
            if (sheet == "home-plan") { QtGap(if (artifact != null) QtSpacing.Related else QtSpacing.Content); QtButton("获取官方适配包", enabled = !state.busy && device != null, onClick = model::prepareRecommended) }
        }
        QtGap(QtSpacing.Related)
        QtButton("选择本地 APK", secondary = true, enabled = !state.busy, onClick = pick)
        if (state.busy) Text(state.phase, color = c.muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 12.dp))
        state.error?.let { QtGap(QtSpacing.Related); QtNotice(it, true) }
        QtGap(QtSpacing.Related)
        QtButton("取消", secondary = true, onClick = close)
    }
    if (sheet == "home-configure") QtSheet("配置 QuietTV", "选择桌面与连接配置。", close) {
        QtGroup {
            QtRow("设为默认桌面", "保留原桌面与恢复记录", icon = Glyph.Home, trailing = { QtSwitch(defaultHome, "设为默认桌面", enabled = !state.busy, onChange = { defaultHome = it }) })
            QtRow("兼容接管", "此固件尚无可执行的适配规则", icon = Glyph.Lock, trailing = { QtSwitch(false, "兼容接管", enabled = false, onChange = {}) })
            QtRow("ADB 保持", "需要电视端已认证的配置接口", icon = Glyph.Link, last = true, trailing = { QtSwitch(false, "ADB 保持", enabled = false, onChange = {}) })
        }
        QtGap(QtSpacing.Related)
        QtNotice(if (state.homeSupported) "配置读回不代表实体 HOME、重启和待机已验证。" else "此固件默认桌面配置路线尚未适配，可在电视上设置后重新核对。")
        QtGap()
        QtButton("保存配置", enabled = !state.busy && state.setup != null && (!defaultHome || state.homeSupported)) { model.configureDesktop(defaultHome); close() }
        QtGap(QtSpacing.Related)
        QtButton("重新核对安装与桌面", secondary = true, enabled = !state.busy, onClick = model::readInstallation)
        QtGap(QtSpacing.Related)
        QtButton("稍后配置", secondary = true, onClick = close)
    }
    if (sheet == "home-verify") QtSheet(if (state.setup?.complete == true) "设置已完成" else "验证使用效果", "用实体遥控器和电视画面确认每一项。", close) {
        QtGroup { checkNames.forEachIndexed { index, name ->
            val check = state.setup?.checks?.get(index)
            QtRow(name, check?.takeIf { it.at > 0 }?.let { "用户观察  ${recordTime(it.at)}" }, value = checkLabel(check?.value),
                icon = if (check?.value == "PASS") Glyph.Success else Glyph.Tv, last = index == 3,
                enabled = state.setup?.configured == true && !state.busy, onClick = { checking = index })
        } }
        QtGap(QtSpacing.Related)
        QtNotice("请手动完成测试，此处仅记录结果，可稍后继续。")
        QtGap()
        QtButton(if (state.setup?.complete == true) "完成" else "返回首页", onClick = close)
    }
    checking?.let { index -> QtSheet(checkNames[index], "请根据此次配置后的实际观察记录结果。", { checking = null }) {
        QtButton("已通过") { model.recordUsageCheck(index, "PASS"); checking = null }
        QtGap(QtSpacing.Related)
        QtButton("未通过", secondary = true) { model.recordUsageCheck(index, "FAIL"); checking = null }
        QtGap(QtSpacing.Related)
        QtTextButton("稍后验证") { model.recordUsageCheck(index, "PENDING"); checking = null }
    } }
}
private fun checkLabel(value: String?) = when (value) { "PASS" -> "已通过"; "FAIL" -> "未通过"; else -> "待验证" }
