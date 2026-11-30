package home.quiet.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import org.json.JSONObject

@Composable
internal fun TvAppFolderSettings(
    state: AssistantState, model: AssistantViewModel, packageName: String?, go: (String) -> Unit, back: () -> Unit,
) {
    val bridge = state.tvBridge
    val frame = bridge.frame
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    if (!bridge.connected || frame == null) {
        QtNotice(if (state.device == null) "连接电视后管理应用文件夹。" else bridge.message)
        QtGap()
        if (state.device == null) QtButton("连接电视") { go("connect") }
        else QtButton("读取电视设置", enabled = !bridge.syncing) { model.connectTvBridge() }
        return
    }
    if (!frame.hasDomain("appFolders")) {
        QtEmpty("当前电视版本未提供应用文件夹")
        return
    }
    val folders = frame.domain("appFolders")
    val list = folders.objectList("folders")
    val apps = frame.folderApps().associate { it.optString("id") to it.optString("name") }
    val enabled = folders.optBoolean("enabled")
    val writable = !bridge.syncing && !state.busy
    val revision = frame.domainRevision("appFolders")
    val confirmation = LocalConfirmation.current
    var selectedId by remember(bridge.session, packageName) { mutableStateOf("") }
    var member by remember(bridge.session, selectedId) { mutableStateOf("") }
    var picking by remember(bridge.session, selectedId, packageName) { mutableStateOf(false) }
    var editor by remember(bridge.session, packageName) { mutableStateOf("") }
    var editName by remember(bridge.session, packageName) { mutableStateOf("") }

    fun change(action: String, id: String, value: String = "", done: (() -> Unit)? = null) {
        model.bridgeApply("appFolders", action, JSONObject().put("id", id).put("value", value), fullRefresh = true) { done?.invoke() }
    }
    fun edit(action: String, value: String = "") {
        editName = value
        editor = action
    }

    val selected = list.firstOrNull { it.optString("id") == selectedId }
    if (packageName == null) {
        QtGroup {
            QtRow("启用应用文件夹", enabled = writable, last = true, trailing = {
                QtSwitch(enabled, "启用应用文件夹", writable) {
                    model.bridgeApply("appFolders", "enable", it, fullRefresh = true)
                }
            })
        }
        if (!enabled) return
        QtGap(QtSpacing.Related)
        QtGroup {
            QtRow("新建文件夹", icon = Glyph.Plus, last = list.isEmpty(), enabled = writable, onClick = { edit("create") })
            list.forEachIndexed { index, folder ->
                val id = folder.optString("id")
                QtRow(folder.optString("name"), value = "${folder.optJSONArray("apps")?.length() ?: 0} 个应用",
                    icon = Glyph.Files, last = index == list.lastIndex, enabled = writable, onClick = { selectedId = id })
            }
        }
    } else if (!enabled || packageName !in apps) {
        QtEmpty("当前应用无法移入文件夹")
        return
    }

    val moving = packageName ?: member
    val members = selected?.optJSONArray("apps")?.let { array -> (0 until array.length()).map(array::optString) }.orEmpty()
    if (packageName != null || picking && member.isNotBlank()) {
        val destinations = list.filter { item ->
            val values = item.optJSONArray("apps")
            (0 until (values?.length() ?: 0)).none { values?.optString(it) == moving }
        }
        val rows: @Composable () -> Unit = {
            QtGroup {
                destinations.forEach { item ->
                    QtRow(item.optString("name"), icon = Glyph.Files, enabled = writable, onClick = {
                        change("move", item.optString("id"), moving) {
                            if (packageName != null) back() else { picking = false; member = "" }
                        }
                    })
                }
                QtRow("新建文件夹并移入", icon = Glyph.Plus, enabled = writable, last = true, onClick = {
                    picking = false
                    edit("createMove")
                })
            }
        }
        if (packageName != null) rows()
        else QtSheet("移到文件夹", apps[moving] ?: moving, { picking = false }) { rows() }
    } else if (selected != null && editor.isEmpty()) {
        val name = selected.optString("name")
        QtSheet(name, "", { selectedId = "" }) {
            QtGroup {
                val pinned = frame.list("appFolders", "pinned").contains(selectedId)
                QtRow("显示在首页", enabled = writable, trailing = {
                    QtSwitch(pinned, "显示在首页", writable) { change(if (it) "pin" else "unpin", selectedId) }
                })
                QtRow("重命名", icon = Glyph.Pencil, enabled = writable, onClick = { edit("rename", name) })
                QtRow("删除文件夹", icon = Glyph.Trash, danger = true, enabled = writable, last = true, onClick = {
                    val id = selectedId
                    confirmation.ask(ConfirmationContent("删除「$name」？", confirmationDevice(state),
                        "文件夹中的应用将回到应用页，应用和数据会保留。", "删除", tone = ConfirmationTone.Danger),
                        { latest -> latest.matchesConfirmation(state) && latest.tvBridge.session == bridge.session &&
                            !latest.tvBridge.syncing && latest.tvBridge.frame?.domainRevision("appFolders") == revision }) {
                        change("delete", id) { selectedId = "" }
                    }
                })
            }
            QtGap()
            QtGroup {
                QtRow("添加应用", icon = Glyph.Plus, enabled = writable, last = members.isEmpty(), onClick = {
                    member = ""
                    picking = true
                })
                members.forEachIndexed { index, pkg ->
                    QtRow(apps[pkg] ?: pkg, last = index == members.lastIndex, enabled = writable,
                        onClick = { member = pkg })
                }
            }
            if (picking && member.isEmpty()) {
                QtGap()
                val available = apps.filterKeys { it !in members }
                if (available.isEmpty()) QtEmpty("暂无可添加的应用")
                else QtGroup {
                    available.entries.forEach { (pkg, label) ->
                        QtRow(label, enabled = writable, onClick = { change("move", selectedId, pkg) { picking = false } })
                    }
                }
            }
            if (member.isNotBlank() && member in members) {
                QtGap()
                QtSection(apps[member] ?: member); QtGap(QtSpacing.Text)
                QtGroup {
                    QtRow("移到其他文件夹", enabled = writable, onClick = { picking = true })
                    QtRow("移出文件夹", enabled = writable, onClick = { change("remove", selectedId, member) { member = "" } })
                    QtRow("前移", enabled = writable && members.indexOf(member) > 0, onClick = { change("earlier", selectedId, member) })
                    QtRow("后移", enabled = writable && members.indexOf(member) < members.lastIndex, last = true,
                        onClick = { change("later", selectedId, member) })
                }
            }
            state.error?.let { QtNotice(it, true) }
        }
    }

    if (editor.isNotBlank()) {
        val value = editName.trim()
        val allowed = value.isNotBlank() && value.codePointCount(0, value.length) <= 20
        val id = when (editor) {
            "rename" -> selectedId
            "createMove" -> moving
            else -> ""
        }
        QtSheet(if (editor == "rename") "重命名" else "新建文件夹", "", { editor = "" }) {
            QtField("文件夹名称", editName, { editName = it.take(80) }, "输入名称",
                enabled = writable, error = if (value.codePointCount(0, value.length) > 20) "最多输入 20 个字" else null)
            QtGap()
            QtButton("保存", enabled = writable && allowed && (editor != "rename" || selected != null)) {
                val action = editor
                change(action, id, value) {
                    editor = ""
                    if (action == "createMove") {
                        if (packageName != null) back() else member = ""
                    }
                }
            }
            state.error?.let { QtNotice(it, true) }
        }
    }
}
