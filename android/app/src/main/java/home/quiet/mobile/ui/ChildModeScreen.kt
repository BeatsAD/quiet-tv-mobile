package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

private val childSubjects = listOf("语文", "数学", "英语", "科学", "文化常识", "益智问答", "自定义出题")
private val childGrades = listOf("一年级", "二年级", "三年级", "四年级", "五年级", "六年级")
private fun JSONArray.strings() = (0 until length()).map { getString(it) }
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun art(subject: String) = when (subject) {
    "语文" -> R.drawable.quiz_zh
    "英语" -> R.drawable.quiz_en
    "科学" -> R.drawable.quiz_science
    "文化常识" -> R.drawable.quiz_culture
    "益智问答" -> R.drawable.quiz_logic
    "自定义出题" -> R.drawable.quiz_custom
    else -> R.drawable.quiz_math
}

@Composable
fun ChildModeScreen(state: AssistantState, model: AssistantViewModel, go: (String) -> Unit, manage: () -> Unit) {
    val bridge = state.tvBridge
    val bridgeFrame = bridge.frame
    val useBridge = bridge.connected && bridgeFrame != null
    val link = state.childLink
    val key = state.device?.let { "${it.key}:${it.user}" }
    val connected = useBridge || (key != null && link.frame != null && link.binding?.peer?.let { it.deviceKey == state.device?.key && it.androidUser == state.device?.user } == true)

    val child = if (useBridge) bridgeFrame!!.domain("child") else link.domain("child")
    val quiz = if (useBridge) bridgeFrame!!.domain("quiz") else link.domain("quiz")
    val usage = if (useBridge) bridgeFrame!!.domain("childUsage") else link.domain("childUsage")
    val parent = if (useBridge) bridgeFrame!!.domain("parent") else link.domain("parent")
    val busyNow = if (useBridge) bridge.syncing else state.busy
    val allowed = connected && !busyNow && (useBridge || link.pending == null) && parent.optBoolean("authorized")
    val apps = if (useBridge) bridgeFrame!!.childApps()
    else link.frame?.let { JSONObject(it).getJSONObject("metadata").optJSONArray("childApps")?.objects() }.orEmpty()
    val recoveryCode = if (useBridge) bridge.parentRecovery else link.recovery

    var page by rememberSaveable(key) { mutableStateOf("root") }
    var appQuery by rememberSaveable(key) { mutableStateOf("") }
    var auth by rememberSaveable(key) { mutableStateOf(false) }
    var pin by rememberSaveable(key) { mutableStateOf("") }
    var newPin by rememberSaveable(key) { mutableStateOf("") }
    var grant by rememberSaveable(key) { mutableStateOf(false) }
    var extra by rememberSaveable(key) { mutableStateOf("15") }
    var parentAction by rememberSaveable(key) { mutableStateOf("verify") }
    var pkg by rememberSaveable(key) { mutableStateOf("") }
    var base by rememberSaveable(key) { mutableStateOf("") }
    var settings by rememberSaveable(key) { mutableStateOf("{}") }
    var selected by rememberSaveable(key) { mutableStateOf(listOf<String>()) }
    var edit by rememberSaveable(key) { mutableStateOf("{}") }
    var editOrigin by rememberSaveable(key) { mutableStateOf("{}") }
    var settingsOrigin by rememberSaveable(key) { mutableStateOf("{}") }
    var leave by remember { mutableStateOf(false) }
    var deleting by rememberSaveable(key) { mutableStateOf<String?>(null) }

    val dirty = when (page) {
        "editor" -> edit != editOrigin
        "quiz" -> settings != settingsOrigin
        "questions" -> selected != quiz.optJSONArray("selectedCustomIds")?.strings().orEmpty()
        else -> false
    }
    val exit = LocalEditorExit.current
    DisposableEffect(page, dirty) {
        val guard = EditorExit("儿童模式编辑") { dirty }
        exit.editor = guard
        onDispose { exit.clear(guard) }
    }
    fun back() {
        if (dirty) leave = true else page = if (page == "editor") "questions" else "root"
    }
    fun save(domain: String, field: String, value: Any, to: String = page) {
        if (useBridge) {
            model.bridgeApply(domain, field, value, fullRefresh = true) { page = to }
        } else {
            val source = if (page in listOf("quiz", "questions", "editor", "time")) base else link.frame ?: return
            model.writeChild(domain, field, value, source)
            if (to != page) page = to
        }
    }
    fun open(next: String) {
        base = link.frame ?: ""
        page = next
    }

    BackHandler(page != "root") { back() }
    LaunchedEffect(state.device?.key, bridge.status) {
        if (state.device != null && bridge.status == "IDLE") model.connectTvBridge(silent = true)
    }
    LaunchedEffect(parent.optBoolean("authorized"), busyNow) {
        if (!busyNow && parent.optBoolean("authorized")) {
            auth = false; pin = ""; newPin = ""
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(key, page, connected, foreground, useBridge) {
        if (page == "root" && connected && foreground) {
            while (true) {
                delay(3000)
                if (useBridge) { if (!model.state.value.tvBridge.syncing) model.refreshTvBridge(false) }
                else if (!model.state.value.busy) model.readChild()?.join()
            }
        }
    }
    LaunchedEffect(apps.map { it.optString("id") }) {
        if (apps.none { it.optString("id") == pkg }) pkg = apps.firstOrNull()?.optString("id") ?: ""
    }
    LaunchedEffect(quiz.optJSONArray("quizQuestions")?.toString()) {
        val ids = quiz.optJSONArray("quizQuestions")?.objects().orEmpty().map { it.getString("id") }
        selected = selected.filter { it in ids }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(QtSpacing.Content), verticalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        CurrentTelevision(state, manage = manage)
        QtHeading(
            when (page) {
                "quiz" -> "答题设置"
                "questions" -> "自定义题目"
                "editor" -> "编辑题目"
                "time" -> "使用时长"
                "rest" -> "休息屏保"
                else -> "儿童模式"
            },
            if (page == "root" && useBridge) "已通过 ADB 免扫码直连  修改需验证家长密码" else null,
        )
        if (page != "root") QtTextButton("返回上一级", icon = Glyph.Back) { back() }
        state.error?.let { QtNotice(it, true) }

        if (!connected) {
            QtNotice(if (state.device == null) "请先通过 ADB 连接电视，即可直接管理儿童模式，无需扫码。" else bridge.message, warning = bridge.status in setOf("UNSUPPORTED", "ERROR"))
            if (state.device == null) QtButton("连接电视", enabled = state.ready && !state.busy) { go("connect") }
            else QtButton(if (bridge.status == "CONNECTING") "正在通过 ADB 读取…" else "通过 ADB 连接儿童模式", enabled = bridge.status != "CONNECTING") {
                model.connectTvBridge(silent = false)
            }
            return@Column
        }

        if (page != "root" && !parent.optBoolean("authorized")) {
            QtButton("家长验证", enabled = !busyNow) {
                parentAction = if (parent.optBoolean("configured")) "verify" else "setup"
                auth = true
            }
        }
        if (page == "root") {
            QtGroup {
                QtRow("儿童模式", detail = "统一控制时长限制、应用锁定与答题", last = true, trailing = {
                    QtSwitch(child.optBoolean("childEnabled"), "儿童模式", allowed) { save("child", "childEnabled", it) }
                })
            }
            if (!parent.optBoolean("authorized")) {
                QtButton(if (parent.optBoolean("configured")) "家长验证后修改" else "设置 6 位家长密码", enabled = !busyNow) {
                    parentAction = if (parent.optBoolean("configured")) "verify" else "setup"
                    auth = true
                }
            }
            val current = usage.optString("currentApp")
            QtGroup {
                QtRow("正在观看", value = apps.firstOrNull { it.optString("id") == current }?.optString("name") ?: current.ifBlank { "未检测到可答题应用" })
                QtRow("答题状态", value = when (usage.optJSONObject("quizStatus")?.optString("state")) {
                    "accepted" -> "已接收，等待电视显示"
                    "displayed" -> "电视正在答题"
                    "passed" -> "已答对"
                    "parentSkipped" -> "家长已放行"
                    else -> "尚未开始"
                }, last = true)
            }
            QtButton("立即在电视发起答题", enabled = allowed && child.optBoolean("childEnabled") && current.isNotBlank()) {
                save("child", "quizNow", JSONObject().put("requestId", UUID.randomUUID().toString()))
            }

            QtSection("应用使用规则")
            if (apps.isEmpty()) QtNotice("暂无可管理应用")
            else {
                if (apps.size > 6) {
                    QtField("筛选应用", appQuery, { appQuery = it.take(30) }, "输入应用名称快速定位", framed = true)
                }
                val filtered = apps.filter { appQuery.isBlank() || it.optString("name").contains(appQuery.trim(), ignoreCase = true) }
                if (filtered.isEmpty()) QtNotice("没有匹配的应用")
                else {
                    val selectedName = filtered.firstOrNull { it.optString("id") == pkg }?.optString("name")
                        ?: filtered.first().optString("name").also { pkg = filtered.first().optString("id") }
                    QtChoices(filtered.take(24).map { it.optString("name") }, selectedName) { name ->
                        pkg = filtered.first { it.optString("name") == name }.optString("id")
                    }
                    val rule = child.optJSONObject("rules")?.optJSONObject(pkg) ?: JSONObject()
                    fun setRule(field: String, value: Any) = save("child", "rule", JSONObject().put("package", pkg).put("field", field).put("value", value))
                    QtGroup {
                        QtRow("隐藏应用", trailing = { QtSwitch(rule.optBoolean("hidden"), "隐藏应用", allowed) { setRule("hidden", it) } })
                        QtRow("锁定应用", trailing = { QtSwitch(rule.optBoolean("locked"), "锁定应用", allowed) { setRule("locked", it) } })
                        QtRow("使用时长", value = listOf("不限制", "单次限时", "循环限时").getOrElse(rule.optInt("mode")) { "不限制" }, onClick = { open("time") })
                        QtRow("定时答题", last = true, trailing = {
                            QtSwitch(quiz.optJSONObject("quizApps")?.optBoolean(pkg) == true, "定时答题", allowed) {
                                save("quiz", "quizApp", JSONObject().put("package", pkg).put("enabled", it))
                            }
                        })
                    }
                    val remaining = usage.optJSONObject("usage")?.optJSONObject(pkg)?.optLong("remaining", -1) ?: -1
                    if (remaining >= 0) QtNotice("当前应用今日剩余 ${((remaining + 59999) / 60000)} 分钟")
                    if (rule.optInt("mode") != 0) QtTextButton("为当前应用追加时间", enabled = allowed) { grant = true }
                }
            }

            QtSection("统一设置")
            QtGroup {
                QtRow("答题设置", value = "每 ${quiz.optInt("quizInterval", 15)} 分钟", onClick = {
                    settings = (quiz.optJSONObject("quizSettings") ?: JSONObject()).toString()
                    settingsOrigin = settings
                    open("quiz")
                })
                QtRow("休息屏保", value = listOf("森林", "云朵", "星空").getOrElse(child.optInt("restTheme")) { "森林" }, onClick = {
                    open("rest")
                    if (!useBridge && link.thumbnails.isEmpty()) model.loadChildThumbnails()
                })
                QtRow("家长密码", value = if (parent.optBoolean("configured")) "已设置" else "未设置", last = true, onClick = {
                    parentAction = if (parent.optBoolean("authorized")) "change" else if (parent.optBoolean("configured")) "verify" else "setup"
                    auth = true
                })
            }
            val timerMsg = usage.optString("timerMessage")
            if (timerMsg.isNotBlank()) QtNotice(timerMsg)
            if (usage.optString("timerState") != "READY") {
                QtTextButton("在电视开启计时服务", enabled = connected && !busyNow) { save("child", "permission", true) }
            }
            if (recoveryCode != null) QtNotice("家长密码恢复码：$recoveryCode\n请妥善保存，用于忘记密码时重设。")
        } else if (page == "quiz") {
            val draft = JSONObject(settings)
            fun change(name: String, value: Any) { draft.put(name, value); settings = draft.toString() }
            QtSection("答题间隔")
            QtChoices(listOf("10 分钟", "15 分钟", "20 分钟"), "${draft.optInt("interval", 15)} 分钟") { change("interval", it.substringBefore(' ').toInt()) }
            QtSection("科目")
            val subjects = draft.optJSONArray("subjects")?.strings() ?: listOf("数学")
            ChildSubjectGrid(subjects) { subject ->
                val next = if (subject in subjects) subjects - subject else subjects + subject
                if (next.isNotEmpty()) change("subjects", JSONArray(next))
                change("topic", "全部知识点")
            }
            if (subjects.any { it != "自定义出题" }) {
                QtSection("年级")
                val grade = draft.optString("grade", "一年级")
                QtChoices(childGrades, grade) { change("grade", it); change("topic", "全部知识点") }
                val catalog = quiz.optJSONObject("quizTopicCatalog")?.optJSONObject(grade)
                val topics = listOf("全部知识点") + subjects.flatMap { catalog?.optJSONArray(it)?.strings().orEmpty() }.filter { it != "全部知识点" }.distinct()
                QtSection("知识点（可选）")
                QtChoices(topics, draft.optString("topic", "全部知识点")) { change("topic", it) }
            }
            if ("自定义出题" in subjects) {
                QtGroup {
                    QtRow("自定义题目", value = "已选 ${quiz.optJSONArray("selectedCustomIds")?.length() ?: 0} 题", last = true, onClick = {
                        selected = quiz.optJSONArray("selectedCustomIds")?.strings().orEmpty()
                        page = "questions"
                    })
                }
            }
            QtSection("电视插画")
            val theme = draft.optString("theme", "auto")
            QtChoices(listOf("跟随科目") + childSubjects, if (theme == "auto") "跟随科目" else theme) { change("theme", if (it == "跟随科目") "auto" else it) }
            Image(painterResource(art(if (theme == "auto") subjects.first() else theme)), "电视答题矢量插画", Modifier.fillMaxWidth().height(150.dp))
            QtButton("保存答题设置", enabled = allowed) { save("quiz", "quizSettings", draft, "root") }
        } else if (page == "questions") {
            QtButton("新增题目", enabled = allowed) { edit = "{}"; editOrigin = edit; page = "editor" }
            val questions = quiz.optJSONArray("quizQuestions")?.objects().orEmpty()
            if (questions.isEmpty()) QtNotice("添加题目后，勾选需要使用的题目。")
            questions.forEach { q ->
                val id = q.getString("id")
                QtGroup {
                    ChildSelection(q.getString("prompt"), id in selected, !busyNow, false) {
                        selected = if (id in selected) selected - id else selected + id
                    }
                    Row {
                        Box(Modifier.weight(1f)) { QtTextButton("编辑", enabled = allowed) { edit = q.toString(); editOrigin = edit; page = "editor" } }
                        Box(Modifier.weight(1f)) { QtTextButton("删除", enabled = allowed, danger = true) { deleting = q.toString() } }
                    }
                }
            }
            QtButton("使用所选题目", enabled = allowed) { save("quiz", "selectedCustomIds", JSONArray(selected), "quiz") }
        } else if (page == "editor") {
            val q = JSONObject(edit)
            val choices = q.optJSONArray("choices") ?: JSONArray(listOf("", "", "", ""))
            val answer = q.optInt("answer", 0)
            QtField("题目", q.optString("prompt"), { q.put("prompt", it.take(160)); edit = q.toString() }, multiline = true, framed = true)
            QtSection("单选项（勾选正确答案）")
            (0..3).forEach { i ->
                QtField("${('A' + i)} 选项", choices.getString(i), { choices.put(i, it.take(64)); q.put("choices", choices); edit = q.toString() }, framed = true)
                ChildSelection("${('A' + i)} 为正确答案", answer == i, !busyNow, true) { q.put("answer", i); edit = q.toString() }
            }
            QtButton("保存题目", enabled = allowed && q.optString("prompt").isNotBlank() && choices.strings().all { it.isNotBlank() } && choices.strings().map { it.trim() }.distinct().size == 4) {
                q.put("choices", choices).put("answer", answer)
                save("quiz", "question", q, "questions")
            }
        } else if (page == "time") {
            val rule = child.optJSONObject("rules")?.optJSONObject(pkg) ?: JSONObject()
            var mode by rememberSaveable(key, pkg) { mutableStateOf(rule.optInt("mode")) }
            var minutes by rememberSaveable(key, pkg) { mutableStateOf(rule.optInt("minutes", 30).toString()) }
            var days by rememberSaveable(key, pkg) { mutableStateOf(rule.optInt("repeatDays", 127)) }
            QtChoices(listOf("不限制", "单次限时", "循环限时"), listOf("不限制", "单次限时", "循环限时")[mode]) {
                mode = listOf("不限制", "单次限时", "循环限时").indexOf(it)
            }
            QtField("使用分钟", minutes, { minutes = it.filter(Char::isDigit).take(4) }, numeric = true, framed = true)
            if (mode == 2) {
                QtSection("循环日期")
                QtChoices(listOf("每天", "工作日", "周末", "自定义"), when (days) { 127 -> "每天"; 31 -> "工作日"; 96 -> "周末"; else -> "自定义" }) {
                    days = when (it) { "每天" -> 127; "工作日" -> 31; "周末" -> 96; else -> days }
                }
                QtGroup {
                    listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").forEachIndexed { i, day ->
                        QtRow(day, last = i == 6, trailing = {
                            QtSwitch(days and (1 shl i) != 0, day, !busyNow) { checked ->
                                days = if (checked) days or (1 shl i) else days and (1 shl i).inv()
                            }
                        })
                    }
                }
            }
            QtButton("保存时长规则", enabled = allowed && days != 0 && (minutes.toIntOrNull() ?: 0) in 1..1440) {
                save("child", "rule", JSONObject().put("package", pkg).put("field", "settings").put("value", JSONObject().put("mode", mode).put("minutes", minutes.toInt()).put("repeatDays", days)), "root")
            }
        } else if (page == "rest") {
            listOf("forest" to "森林", "cloud" to "云朵", "space" to "星空").forEachIndexed { i, (slug, name) ->
                QtGroup {
                    if (useBridge) {
                        BridgeImage("/api/resources/child-rest/$slug", model, Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)))
                    } else {
                        val bitmap = remember(link.thumbnails[slug]) {
                            link.thumbnails[slug]?.let { Base64.getDecoder().decode(it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), name, Modifier.fillMaxWidth().height(130.dp))
                    }
                    QtRow(name, value = if (child.optInt("restTheme") == i) "已选择" else null, last = true, enabled = allowed, onClick = {
                        save("child", "restTheme", i, "root")
                    })
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (auth) QtSheet(if (parentAction == "setup") "设置家长密码" else if (parentAction == "recover") "恢复家长密码" else "家长验证", "", { auth = false; pin = ""; newPin = "" }) {
        state.error?.let { QtNotice(it, true) }
        if (parentAction in listOf("verify", "recover")) {
            QtField(if (parentAction == "recover") "恢复码" else "家长密码", pin, { pin = it }, numeric = parentAction == "verify", transformation = PasswordVisualTransformation(), framed = true)
            QtGap(QtSpacing.Related)
        }
        if (parentAction != "verify") {
            QtField("新的 6 位数字密码", newPin, { newPin = it.filter(Char::isDigit).take(6) }, numeric = true, transformation = PasswordVisualTransformation(), framed = true)
            QtGap(QtSpacing.Related)
        }
        QtButton("确认", enabled = !busyNow && (if (parentAction == "verify") pin.length == 6 else newPin.length == 6)) {
            if (useBridge) model.bridgeParent(parentAction, pin, newPin) { auth = false; pin = ""; newPin = "" }
            else model.childParent(parentAction, pin, newPin)
        }
        if (parentAction == "verify") QtTextButton("使用恢复码重设") { parentAction = "recover"; pin = "" }
    }
    deleting?.let { raw ->
        val q = JSONObject(raw)
        QtSheet("删除这道题目？", q.getString("prompt"), { deleting = null }) {
            QtButton("删除题目", enabled = allowed, danger = true) {
                save("quiz", "deleteQuestion", JSONObject().put("id", q.getString("id")).put("revision", q.getLong("revision")), "questions")
                deleting = null
            }
        }
    }
    if (leave) QtSheet("放弃本次编辑？", "未保存的修改将丢失。", { leave = false }) {
        QtButton("放弃修改", danger = true) { leave = false; page = if (page == "editor") "questions" else "root" }
        QtTextButton("继续编辑") { leave = false }
    }
    if (grant) QtSheet("追加时间", "追加额度按当前应用的限时规则生效。", { grant = false }) {
        QtField("追加分钟", extra, { extra = it.filter(Char::isDigit).take(4) }, numeric = true, framed = true)
        QtGap()
        QtButton("确认追加", enabled = allowed && (extra.toIntOrNull() ?: 0) in 1..1440) {
            save("child", "grant", JSONObject().put("package", pkg).put("minutes", extra.toInt()))
            grant = false
        }
    }
}

@Composable
private fun ChildSelection(title: String, selected: Boolean, enabled: Boolean, radio: Boolean, onSelect: () -> Unit) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, enabled, role = if (radio) Role.RadioButton else Role.Checkbox, onClick = onSelect).padding(QtSpacing.Related), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
        Canvas(Modifier.size(24.dp)) {
            val edge = if (selected) c.accent else c.muted
            if (radio) {
                drawCircle(edge, style = Stroke(2.dp.toPx()))
                if (selected) drawCircle(edge, radius = 6.dp.toPx())
            } else {
                drawRect(edge, style = Stroke(2.dp.toPx()))
                if (selected) drawRect(edge, topLeft = androidx.compose.ui.geometry.Offset(5.dp.toPx(), 5.dp.toPx()), size = androidx.compose.ui.geometry.Size(14.dp.toPx(), 14.dp.toPx()))
            }
        }
        Text(title, color = if (enabled) c.ink else c.muted)
    }
}

@Composable
private fun ChildSubjectGrid(selected: List<String>, onSelect: (String) -> Unit) {
    childSubjects.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            row.forEach { subject -> Box(Modifier.weight(1f)) { QtButton(subject, secondary = subject !in selected) { onSelect(subject) } } }
            repeat(if (row.size == 1) 1 else 3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
