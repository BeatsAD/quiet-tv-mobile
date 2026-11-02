package home.quiet.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.task.*

@Composable fun UpdateScreen(state: AssistantState, model: AssistantViewModel) {
    val update = state.mobileUpdate
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.finishMobileUpdate(true) }
    LaunchedEffect(Unit) { if (state.preferences.autoUpdate && update.status == "IDLE") model.checkMobileUpdate() }
    QtHeading("版本更新", "保持手机助手为最新版本。")
    QtGroup {
        QtRow("当前版本", value = "${BuildConfig.VERSION_NAME}  构建 ${BuildConfig.VERSION_CODE}")
        QtRow("自动检查更新", last = true, trailing = { QtSwitch(state.preferences.autoUpdate, "自动检查更新", onChange = model::setAutoUpdate) })
    }
    QtNotice(update.message ?: "检查助手自己的受信发布通道，电视版本单独管理。")
    update.release?.let { release ->
        QtGroup {
            QtRow("适配版本", value = "${release.name}  构建 ${release.code}")
            QtRow("安装包大小", value = formatSize(release.bytes))
            QtRow("清单修订", value = release.revision.toString(), last = true)
        }
        if (release.notes.isNotBlank()) QtNotice(release.notes)
        if (update.status == "DOWNLOADING") QtNotice("已下载 ${update.received} / ${release.bytes} 字节")
        if (update.path != null) QtButton(if (update.status == "INSTALLER_PENDING") "查看安装指引" else "安装新版", enabled = !state.busy) { model.installMobileUpdate(installer::launch) }
        else QtButton("下载并核验", enabled = !state.busy, onClick = model::downloadMobileUpdate)
    }
    QtButton(if (state.busy && state.activeTask == "CHECK_MOBILE_UPDATE") "正在检查" else "检查更新", secondary = true, enabled = !state.busy, onClick = model::checkMobileUpdate)
}
