package home.quiet.mobile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.BuildConfig
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import home.quiet.mobile.results.AppOutcomeFilter
import kotlin.math.roundToInt

@Composable fun AppListScreen(
    state: AssistantState,
    refresh: () -> Unit,
    open: (String) -> Unit,
    add: () -> Unit,
    connect: () -> Unit,
    recommendations: () -> Unit = {},
    filter: String = "全部",
    selectFilter: (String) -> Unit = {},
    outcomeFilter: AppOutcomeFilter? = null,
    showAllOutcomes: () -> Unit = {},
    returnHome: (() -> Unit)? = null,
    openIcons: () -> Unit = {},
    more: (String) -> Unit = {},
    manage: () -> Unit = connect,
    reorder: (List<String>, String) -> Unit = { _, _ -> },
    fetchCover: (@Composable (String, String?) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val c = LocalPrototypeColors.current
    val frame = state.tvBridge.frame?.takeIf { state.tvBridge.connected }
    val orderSupported = frame?.fieldMeta("gridOrder")?.optString("domain") == "dock"
    val sortOptions = if (orderSupported) listOf("自定义顺序", "名称", "大小", "包名") else listOf("名称", "大小", "包名")
    var savedSort by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("") }
    val sort = savedSort.takeIf { it in sortOptions } ?: sortOptions.first()
    var search by rememberSaveable(state.device?.key, state.device?.user) { mutableStateOf("") }
    var sortSheet by rememberSaveable { mutableStateOf(false) }
    val canRefresh = state.device != null && !state.busy
    val visible = state.visibleApps
    val showList = state.device != null || state.cachedAppList != null || filter in setOf("已处理", "可恢复")
    val header: @Composable () -> Unit = header@{
        returnHome?.let { QtTextButton("返回电视", onClick = it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            CurrentTelevision(state, Modifier.weight(1f), showStatus = state.device == null, manage = manage)
            Box(
                Modifier.size(48.dp).alpha(if (canRefresh) 1f else .42f)
                    .semantics { contentDescription = if (outcomeFilter != null) "核对处理名单" else "读取应用列表" }
                    .clickable(enabled = canRefresh, role = Role.Button, onClick = refresh),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(c.soft), contentAlignment = Alignment.Center) {
                    QtIcon(Glyph.Refresh, color = c.accent, size = 16.dp)
                }
            }
            val canAdd = !state.busy && !state.deviceListBusy
            Box(Modifier.heightIn(min = 48.dp).alpha(if (canAdd) 1f else .42f)
                .clickable(enabled = canAdd, role = Role.Button, onClick = add), contentAlignment = Alignment.Center) {
                Row(Modifier.heightIn(min = 34.dp).clip(CircleShape).background(c.accent).padding(horizontal = QtSpacing.Related),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
                    QtIcon(Glyph.Plus, color = Color.White, size = 15.dp)
                    Text("安装到电视", color = Color.White, style = QtType.Footnote, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        QtGap(QtSpacing.Text)
        if (outcomeFilter == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(11.dp)).background(c.soft).padding(horizontal = QtSpacing.Related),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
                ) {
                    QtIcon(Glyph.Search, color = c.muted, size = 16.dp)
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it.take(40) },
                        enabled = showList,
                        modifier = Modifier.weight(1f).semantics { contentDescription = "搜索应用" },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = QtType.Subhead.fontSize, color = c.ink, lineHeight = QtType.Subhead.lineHeight),
                        cursorBrush = SolidColor(c.accent),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (search.isEmpty()) Text(if (state.appsRead) "搜索 ${visible.size} 个应用或包名" else "搜索应用或包名",
                                    color = c.muted, style = QtType.Footnote, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                inner()
                            }
                        },
                    )
                    if (search.isNotEmpty()) {
                        Box(Modifier.size(24.dp).clickable(role = Role.Button) { search = "" }, contentAlignment = Alignment.Center) {
                            QtIcon(Glyph.Close, color = c.muted, size = 14.dp)
                        }
                    }
                }
                Row(
                    Modifier.height(40.dp).clip(RoundedCornerShape(11.dp)).background(c.surface)
                        .clickable(role = Role.Button) { sortSheet = true }
                        .padding(horizontal = QtSpacing.Related),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
                ) {
                    QtIcon(Glyph.Tools, color = c.accent, size = 14.dp)
                    Text("排序", color = c.accent, style = QtType.Footnote, fontWeight = FontWeight.Medium)
                }
            }
            QtGap(QtSpacing.Text)
        }
        if (outcomeFilter != null) {
            CompositionLocalProvider(LocalPrototypeColors provides c) {
            val summary = state.appOutcomes
            QtGap(QtSpacing.Related)
            Text("${outcomeFilter.title}  ${summary?.items(outcomeFilter)?.size ?: 0} 个${if (state.device == null) "  上次核对" else ""}", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
            QtTextButton("查看全部已处理", onClick = showAllOutcomes)
            if (summary?.incomplete == true || (summary?.pendingCount ?: 0) > 0) QtNotice("部分记录待核对，名单仅展示已核实结果。")
            val items = summary?.items(outcomeFilter).orEmpty()
            if (state.device == null) { QtNotice("当前显示缓存名单，连接后核对应用状态。"); QtTextButton("连接电视", enabled = state.ready && !state.busy, onClick = connect) }
            if (items.isEmpty()) { QtGap(); QtEmpty("暂无${outcomeFilter.title}应用", "仅统计本助手处理且仍生效的结果。", illustration = EmptyIllustration.Apps) }
            else QtGroup { items.forEachIndexed { index, item ->
                QtRow(item.label ?: item.pkg, metadata = "${if (item.source == "SYSTEM") "预装应用" else if (item.source == "USER") "用户应用" else "来源待确认"}  构建 ${item.version}",
                    value = if (outcomeFilter == AppOutcomeFilter.REMOVED) "已移除" else "已停用", icon = Glyph.Apps,
                    minHeight = 68.dp, last = index == items.lastIndex, enabled = !state.busy, onClick = { open(item.pkg) })
            } }
            }
            return@header
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.tvBridge.connected) {
                Row(
                    Modifier.height(34.dp).clip(CircleShape).background(QtTint.Purple.copy(alpha = 0.14f))
                        .clickable(enabled = !state.busy, role = Role.Button, onClick = openIcons)
                        .padding(horizontal = QtSpacing.Related),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QtSpacing.Inline),
                ) {
                    QtIcon(Glyph.Wand, color = QtTint.Purple, size = 14.dp)
                    Text("一键换图标", color = QtTint.Purple, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.SemiBold)
                }
            }
            listOf("全部", "用户", "预装", "已隐藏", "已停用", "可恢复").forEach { item ->
                val selected = filter == item
                Box(
                    Modifier.height(34.dp).clip(CircleShape).background(if (selected) c.accent else c.surface)
                        .clickable(role = Role.Button) { selectFilter(item) }
                        .padding(horizontal = QtSpacing.Related),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(item, color = if (selected) Color.White else c.ink, fontSize = QtType.Footnote.fontSize, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Box(
                Modifier.height(34.dp).clip(CircleShape).background(c.soft)
                    .clickable(enabled = !state.busy, role = Role.Button, onClick = recommendations)
                    .padding(horizontal = QtSpacing.Related),
                contentAlignment = Alignment.Center,
            ) {
                Text("停用建议", color = c.accent, fontSize = QtType.Footnote.fontSize, fontWeight = FontWeight.Medium)
            }
        }
    }
    if (sortSheet) {
        QtSheet("排序方式", "", { sortSheet = false }) {
            QtGroup {
                sortOptions.forEachIndexed { idx, option ->
                    QtRow(option, value = if (sort == option) "已选" else null, last = idx == sortOptions.lastIndex,
                        onClick = { savedSort = option; sortSheet = false })
                }
            }
            QtTextButton("查看已处理记录", onClick = { selectFilter("已处理"); sortSheet = false })
        }
    }
    val changes = state.appChanges.filter { it.deviceKey == state.outcomeDeviceKey && it.user == state.outcomeUser }.distinctBy { it.pkg }
    val managed = remember(frame?.raw) { frame?.managedApps().orEmpty().associateBy { it.optString("id") } }
    val covers = remember(frame?.raw) { frame?.homeApps().orEmpty().associateBy { it.optString("id") } }
    val available = covers.keys.filter(String::isNotBlank)
    val saved = frame?.list("dock", "gridOrder").orEmpty().filter { it in covers }.distinct()
    val fullOrder = saved + available.filterNot { it in saved }
    val localRecoverable = changes.filter { change ->
        change.status == "APPLIED" && change.beforeInstalled && !change.expectedInstalled &&
            (change.backup != null || change.source == "SYSTEM" && managed[change.pkg]?.optBoolean("recoverable") == true)
    }
    val sources = when (filter) {
        "已处理" -> changes.map { change -> visible.firstOrNull { it.packageName == change.pkg }
            ?: ListedApp(change.pkg, change.source == "SYSTEM", change.label ?: change.backup?.label) }
        "可恢复" -> localRecoverable
            .filterNot { change -> visible.any { it.packageName == change.pkg } }
            .map { ListedApp(it.pkg, it.source == "SYSTEM", it.label ?: it.backup?.label) }
        else -> visible.filter { item ->
            when (filter) {
                "用户" -> !item.system
                "预装" -> item.system
                "已隐藏" -> managed[item.packageName]?.let { it.optBoolean("hidden") && !it.optBoolean("childHidden") } == true
                "已停用" -> item.enabled in 2..4
                else -> true
            }
        }
    }
    fun display(app: ListedApp) = managed[app.packageName]?.optString("name")?.takeIf(String::isNotBlank) ?: app.label ?: app.packageName
    val query = search.trim()
    val filtered = sources.filter { display(it).contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    val ranks = fullOrder.withIndex().associate { it.value to it.index }
    val apps = when (sort) {
        "自定义顺序" -> filtered.sortedWith(compareBy<ListedApp> { ranks[it.packageName] ?: Int.MAX_VALUE }.thenBy { display(it).lowercase() })
        "大小" -> filtered.sortedWith(compareByDescending<ListedApp> { it.bytes ?: -1 }.thenBy { it.packageName })
        "包名" -> filtered.sortedBy { it.packageName }
        else -> filtered.sortedBy { display(it).lowercase() }
    }
    val revision = frame?.domainRevision("dock").orEmpty()
    val visibleOrder = apps.map(ListedApp::packageName).filter { it in ranks }
    val allowSort = sort == "自定义顺序" && visibleOrder.size > 1 && revision.isNotBlank() && canRefresh &&
        state.device?.uniqueIdentity == true && !state.tvBridge.syncing && state.appsRead
    LazyColumn(modifier.fillMaxWidth(), state = listState) {
        item(key = "apps-header") {
            Column {
                header()
                if (outcomeFilter != null) return@Column
                QtGap(QtSpacing.Related)
                if (state.device == null) {
                    if (showList) QtTextButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
                    else QtButton("连接电视", enabled = state.ready && !state.busy, onClick = connect)
                }
                if (filter == "已处理") QtSection("已处理记录")
                if (state.showingCachedApps) {
                    QtNotice("上次读取  ${recordTime(requireNotNull(state.cachedAppList).readAt)}")
                    QtGap(QtSpacing.Related)
                }
                if (state.activeTask == "LIST_APPS" && state.appsMessage == null) {
                    QtNotice("正在刷新应用列表")
                    QtGap(QtSpacing.Related)
                }
                state.appsMessage?.let { QtNotice(it); QtGap(QtSpacing.Related) }
                if (showList && apps.isEmpty() && state.activeTask != "LIST_APPS") {
                    val message = when {
                        filter == "已隐藏" && frame == null -> "连接 QuietTV 后读取隐藏应用"
                        filter == "可恢复" -> "暂无可恢复应用"
                        filter == "已处理" -> "暂无已处理应用"
                        !state.appsRead && !state.showingCachedApps -> "尚未读取应用列表"
                        else -> "此分类暂无应用"
                    }
                    QtEmpty(message, illustration = EmptyIllustration.Apps)
                    if (filter != "全部") {
                        QtGap(QtSpacing.Section)
                        QtTextButton("查看全部应用") { selectFilter("全部") }
                    }
                }
            }
        }
        if (showList && outcomeFilter == null) itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
            val id = app.packageName
            val change = changes.firstOrNull { it.pkg == id }
            val status = when {
                filter == "可恢复" -> "可恢复"
                filter == "已处理" -> when (change?.status) {
                    "APPLIED" -> if (change.expectedInstalled) "已处理" else "已卸载"
                    "RESTORED" -> "已恢复"
                    else -> "待核对"
                }
                app.enabled in 2..4 -> "已停用"
                managed[id]?.optBoolean("hidden") == true -> "已隐藏"
                else -> null
            }
            val art = covers[id]?.let { it.optString("cover").ifBlank { it.optString("icon") } }.orEmpty()
            var drag by remember { mutableFloatStateOf(0f) }
            var rowHeight by remember { mutableIntStateOf(1) }
            val position = visibleOrder.indexOf(id)
            Box(Modifier.onSizeChanged { rowHeight = it.height }
                .zIndex(if (drag != 0f) 1f else 0f).graphicsLayer { translationY = drag }
                .clip(RoundedCornerShape(
                    topStart = if (index == 0) 12.dp else 0.dp,
                    topEnd = if (index == 0) 12.dp else 0.dp,
                    bottomStart = if (index == apps.lastIndex) 12.dp else 0.dp,
                    bottomEnd = if (index == apps.lastIndex) 12.dp else 0.dp,
                )).background(c.surface)) {
                QtRow(display(app),
                    metadata = listOfNotNull(app.versionName?.takeIf(String::isNotBlank)?.let { "v$it" } ?: app.versionCode?.let { "构建 $it" },
                        app.bytes?.let(::formatSize)).joinToString("  "),
                    leading = {
                        if (art.isNotBlank() && fetchCover != null) fetchCover(art, app.icon) else ListedAppIcon(app.icon)
                    },
                    trailing = {
                        if (status != null) Text(status, style = QtType.Caption,
                            color = if (status == "已停用") c.danger else c.warning)
                        if (allowSort && position >= 0) Box(
                            Modifier.size(48.dp).semantics { contentDescription = "拖动排序 ${display(app)}" }
                                .pointerInput(revision, visibleOrder, fullOrder) {
                                    detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragCancel = { drag = 0f },
                                        onDragEnd = {
                                            val target = (position + (drag / rowHeight.coerceAtLeast(1)).roundToInt())
                                                .coerceIn(0, visibleOrder.lastIndex)
                                            drag = 0f
                                            if (target != position) {
                                                val moved = visibleOrder.toMutableList()
                                                moved.add(target, moved.removeAt(position))
                                                val ordered = moved.iterator()
                                                reorder(fullOrder.map { if (it in visibleOrder) ordered.next() else it }, revision)
                                            }
                                        },
                                        onVerticalDrag = { change, amount -> change.consume(); drag += amount })
                                }, contentAlignment = Alignment.Center,
                            ) { QtIcon(Glyph.Grip, color = c.muted, size = 16.dp) }
                        if (state.device != null && filter != "可恢复") Box(
                            Modifier.size(48.dp).semantics { contentDescription = "${display(app)}的更多操作" }
                                .clickable(enabled = !state.busy, role = Role.Button) { more(id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(26.dp).clip(CircleShape).background(c.soft), contentAlignment = Alignment.Center) {
                                QtIcon(Glyph.Dots, color = c.muted, size = 15.dp)
                            }
                        }
                    },
                    icon = Glyph.Apps, minHeight = 64.dp, last = index == apps.lastIndex,
                    enabled = !state.busy, onClick = { open(id) })
            }
        }
    }
}
@Composable internal fun ListedAppIcon(encoded: String?) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, encoded) {
        value = withContext(Dispatchers.IO) { runCatching {
            encoded?.let { Base64.decode(it, Base64.NO_WRAP) }?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth in 1..36 && bounds.outHeight in 1..36) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
            }
        }.getOrNull() }
    }
    val image = bitmap
    if (image == null) QtIconBox(Glyph.Apps)
    else Image(image.asImageBitmap(), null, Modifier.size(29.dp).clip(RoundedCornerShape(7.dp)))
}
@Composable fun DeviceScreen(state: AssistantState, model: AssistantViewModel? = null, action: () -> Unit) {
    val c = LocalPrototypeColors.current
    val d = state.device
    var details by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.tvBridge.connected) {
        if (state.tvBridge.connected && model != null) {
            model.bridgeLoadAbout(false)
            model.bridgeLoadAbout(true)
        }
    }

    // 顶部紧凑设备摘要白卡
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface).padding(QtSpacing.Content),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related),
    ) {
        QtIconBox(Glyph.Tv, color = QtTint.Blue, size = 46.dp, iconSize = 23.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(QtSpacing.Inline)) {
            Text(d?.model ?: "尚未连接电视", color = c.ink, fontSize = QtType.Headline.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = if (d != null) "Android ${d.release} (API ${d.api})  ${state.connectionMethod?.label ?: state.connectionStatus.label}" else "连接后读取设备信息"
            Text(sub, color = c.muted, fontSize = QtType.Footnote.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    QtGap(QtSpacing.Related)

    val info = state.deviceInfo
    val aboutDev = state.tvBridge.aboutDevice
    val aboutRun = state.tvBridge.aboutRuntime
    val mem = aboutDev?.optJSONObject("memory")
    val quiet = info?.quietPackages

    val storageMain = info?.storage?.let { capacity(it.free) } ?: if (state.activeTask == "READ_DEVICE_INFO") "读取中" else "未读取"
    val storageSub = info?.storage?.let { "共 ${capacity(it.total)}" } ?: "剩余存储"
    val memUsed = mem?.optLong("used", 0L) ?: 0L
    val memTotal = mem?.optLong("total", 0L) ?: 0L
    val memMain = if (memTotal > 0L) "${formatSize(memUsed)} / ${formatSize(memTotal)}" else "未读取"
    val memSub = if (memTotal > 0L) "${((memUsed * 100L) / memTotal).toInt()}% 已用" else "运行内存"
    val screenMain = info?.display?.getOrNull(0) ?: aboutDev?.optString("screen")?.takeIf(String::isNotBlank) ?: "未读取"
    val screenSub = info?.display?.getOrNull(1)?.let { "$it DPI" } ?: "屏幕显示"
    val quietMain = when {
        quiet != null && quiet.isNotEmpty() -> quiet.first().versionName
        state.setup != null -> "已安装"
        state.installRead -> "未安装"
        else -> "未核对"
    }
    val quietSub = when {
        quiet != null && quiet.isNotEmpty() -> "构建 ${quiet.first().versionCode}"
        state.setup != null -> "构建 ${state.setup.versionCode}"
        else -> "QuietTV"
    }

    // 2×2 严格等高核心硬件指标卡
    val metrics = listOf(
        Triple("剩余存储", storageMain, storageSub),
        Triple("运行内存", memMain, memSub),
        Triple("屏幕显示", screenMain, screenSub),
        Triple("QuietTV", quietMain, quietSub),
    )
    metrics.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
            pair.forEach { (k, v, s) ->
                Column(
                    Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(14.dp)).background(c.surface)
                        .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Related),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(k, color = c.muted, fontSize = QtType.Caption.fontSize, maxLines = 1)
                    Text(v, color = c.ink, fontSize = QtType.Callout.fontSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s, color = c.tertiary, fontSize = QtType.Caption.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        QtGap(QtSpacing.Text)
    }

    // 运行中应用内存 + 右上角一键清理后台（移除了原先突兀的 4 枚电视系统设置按钮）
    if (d != null && model != null) {
        QtGap(QtSpacing.Inline)
        Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Inline), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            QtSection("运行中应用内存")
            Text(
                "一键清理后台",
                color = if (!state.busy && d.uniqueIdentity) c.accent else c.muted,
                fontSize = QtType.Footnote.fontSize,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !state.busy && d.uniqueIdentity, role = Role.Button) { model.cleanBackground() }
                    .padding(horizontal = QtSpacing.Text, vertical = QtSpacing.Inline),
            )
        }
        QtGap(QtSpacing.Text)
        val runningApps = aboutRun?.optJSONArray("apps")
        if (runningApps != null && runningApps.length() > 0) {
            val count = minOf(runningApps.length(), 6)
            val maxBytes = (0 until count).maxOfOrNull { runningApps.getJSONObject(it).optLong("bytes", 1L) }?.coerceAtLeast(1L) ?: 1L
            QtGroup {
                for (i in 0 until count) {
                    val item = runningApps.getJSONObject(i)
                    val bytes = item.optLong("bytes", 0L)
                    val fraction = (bytes.toFloat() / maxBytes.toFloat()).coerceIn(0.06f, 1f)
                    Column(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(item.optString("name"), color = c.ink, fontSize = QtType.Subhead.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(formatSize(bytes), color = c.muted, fontSize = QtType.Footnote.fontSize)
                        }
                        QtGap(QtSpacing.Inline)
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.soft)) {
                            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(if (i == 0) c.accent else c.accent.copy(alpha = 0.55f)))
                        }
                    }
                    if (i < count - 1) Box(Modifier.fillMaxWidth().padding(start = QtSpacing.Content).height(0.5.dp).background(c.line))
                }
            }
        } else {
            QtGroup {
                QtRow("释放后台占用", value = "可执行", last = true, enabled = !state.busy && d.uniqueIdentity, onClick = { model.cleanBackground() })
            }
        }
    }

    QtGap(QtSpacing.Section); QtSection("详细信息"); QtGap(QtSpacing.Text)
    QtGroup {
        QtRow("连接地址", value = d?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: "未连接")
        QtRow("网络 MAC", value = info?.mac ?: "未读取")
        aboutDev?.optString("gpu")?.takeIf(String::isNotBlank)?.let { QtRow("图形处理器", value = it) }
        QtRow("系统架构", value = d?.let { "用户 ${it.user}  ${it.abi}" } ?: "未读取", last = true)
    }
    QtGap(QtSpacing.Related)
    QtDisclosure("更多设备信息", details, { details = !details }) {
        QtGroup {
            QtRow("制造商", value = d?.manufacturer ?: "未读取")
            QtRow("读取时间", value = d?.let { recordTime(it.readAt) } ?: "未读取")
            QtRow("设备绑定", value = if (d == null) "未核对" else if (d.uniqueIdentity) "已读取稳定标识" else "唯一标识缺失", last = true)
        }
    }
    QtGap()
    QtButton(if (d == null) "连接电视" else "查看安装与配置", onClick = action)
}
private fun capacity(bytes: Long) = if (bytes >= 1073741824L) String.format(java.util.Locale.CHINA, "%.1f GB", bytes / 1073741824.0) else formatSize(bytes)
@Composable fun AdbScreens(route: String, state: AssistantState, model: AssistantViewModel, go: (String) -> Unit) {
    val confirmation = LocalConfirmation.current
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var maintenance by rememberSaveable { mutableStateOf(false) }
    when (route) {
        "adb" -> {
            QtHeading(detail = "管理手机连接与电视调试通道。")
            QtGap()
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Content))
            QtRow(if (state.device == null) "上次连接地址" else "连接地址", value = state.device?.let { "${it.endpoint.host}:${it.endpoint.port}" } ?: state.cached?.let { "${it.host}:${it.port}" } ?: "无记录")
            QtRow("网络 ADB 状态", value = if (state.device != null) "当前通道可用" else "未核实", last = true)
            Spacer(Modifier.height(24.dp))
            QtGroup {
                QtRow("开启电视 ADB", "首次开启需在电视端操作", icon = Glyph.Play, onClick = { go("adb-guide") })
                QtRow(if (state.device == null) "连接电视" else "重新连接或配对", icon = Glyph.Link, last = true, onClick = { go("connect") })
            }
            QtGap()
            QtDisclosure("连接诊断", diagnostics, { diagnostics = !diagnostics }) {
                QtRow("网络通道", value = if (state.device == null) "未连接" else "可达")
                QtRow("设备身份", detail = state.device?.let { "${it.model}  Android ${it.release}  用户 ${it.user}" }, value = if (state.device == null) "未核对" else "已核对")
                QtRow("ADB 授权", value = if (state.device == null) "待确认" else "可用", last = true)
                QtGap()
                QtButton(if (state.busy) "正在检查" else "检查连接", secondary = true, enabled = !state.busy) { if (state.device == null) go("connect") else model.checkConnection() }
                if (state.device == null) { QtGap(QtSpacing.Related); QtNotice("连接失败不能单独判断电视已关机或 ADB 已关闭。") }
                QtGap(QtSpacing.Related)
                QtRow("让 AI 分析", icon = Glyph.Ai, last = true, onClick = { go("ai") })
            }
            QtGap(QtSpacing.Related)
            QtDisclosure("桌面维护检查",maintenance,{maintenance=!maintenance}) { DesktopMaintenancePanel(state,model) }
            QtGap(QtSpacing.Section); QtSection("通道管理"); QtGap(QtSpacing.Text)
            QtGroup {
                if (state.device != null) QtRow("断开手机连接", "只结束会话，不关闭电视 ADB", icon = Glyph.Stop, onClick = { confirmation.disconnect(state, model) })
                QtRow("关闭电视网络 ADB", "按机型能力选择远程或电视端关闭", icon = Glyph.Lock, last = true, onClick = { go("adb-close") })
            }
        }
        "adb-close" -> {
            QtHeading(detail = "关闭后，手机将失去这条管理通道。")
            QtGap()
            ConnectionSummary(state.connectionStatus, state.connectionMethod, Modifier.padding(bottom = QtSpacing.Content))
            QtRow("远程关闭能力", value = "尚未核实", last = true)
            QtGap(QtSpacing.Related)
            QtNotice("当前没有可用的远程关闭适配，请使用电视端的网络调试或无线调试开关。", true)
            QtGap()
            QtButton("请求关闭网络 ADB", danger = true, enabled = false) {}
            QtGap(QtSpacing.Related)
            QtButton("在电视上手动关闭", secondary = true) { go("adb-guide") }
        }
        "adb-guide" -> AdbGuideScreen { go("connect") }
    }
}
@Composable fun RecoveryScreen(route: String, state: AssistantState, go: (String) -> Unit, restore: () -> Unit, openApp: (String) -> Unit) {
    val confirmation = LocalConfirmation.current
    if (route == "recovery") {
        QtHeading("每次改变，都有来路", "只恢复有记录、且与当前设备匹配的状态。")
        QtGap()
        QtRow("恢复原桌面", if (state.setup?.configured == true) "按此设备的原状态记录恢复" else "尚无已应用的桌面配置", icon = Glyph.Home, last = true, onClick = { go("restore") })
        QtGap(QtSpacing.Section); QtSection("应用恢复"); QtGap(QtSpacing.Text)
        val changes = state.appChanges.filter { it.deviceKey == state.device?.key && it.user == state.device?.user && it.status in setOf("APPLIED", "PLANNED") }.distinctBy { it.pkg }
        if (state.device == null) {
            QtEmpty("连接后查看可恢复项", "核对原电视与当前用户后继续。", illustration = EmptyIllustration.Connection)
            QtGap(QtSpacing.Section)
            QtButton("连接电视", enabled = state.ready && !state.busy) { go("connect") }
        } else if (changes.isEmpty()) QtEmpty("暂无可恢复应用", "当前电视没有待恢复的应用。", illustration = EmptyIllustration.Apps)
        else QtGroup { changes.forEachIndexed { i, change ->
            QtRow(change.backup?.label ?: change.pkg, if (change.action == "UNINSTALL") "重新安装与私有数据恢复分别处理" else "按原启用状态与现场匹配恢复", value = if (change.status == "PLANNED") "待核对" else "可核对", icon = Glyph.Restore,
                last = i == changes.lastIndex, enabled = !state.busy, onClick = { openApp(change.pkg) })
        } }
        QtGap(QtSpacing.Section)
        QtRow("查看完整操作记录", value = "${state.records.size} 条", icon = Glyph.Record, last = true, onClick = { go("records") })
        QtGap(QtSpacing.Related)
        QtNotice("APK 副本、配置记录与应用私有数据备份各不相同。")
    } else {
        QtHeading("回到熟悉的桌面", state.device?.let { "${it.model}  当前用户 ${it.user}" } ?: "连接后核对当前设备")
        QtGap()
        QtRow("恢复目标", detail = state.setup?.originalHome ?: "尚无可恢复记录"); QtRow("原状态记录", value = if (state.setup?.originalHome != null) "现场匹配后可恢复" else "尚无记录"); QtRow("QuietTV 安装", value = "保留", last = true)
        QtGap(QtSpacing.Related)
        QtNotice("仅恢复原默认桌面，保留应用和数据。", true)
        QtGap()
        QtButton("恢复原桌面", enabled = state.device?.uniqueIdentity == true && !state.busy && state.setup?.let { it.originalHome != null && it.originalHome != it.desiredHome && it.observedHome == it.desiredHome } == true) {
            confirmation.ask(ConfirmationContent("恢复原默认桌面？", confirmationDevice(state) + ("恢复目标" to state.setup?.originalHome.orEmpty()),
                "QuietTV 与其他应用保留。", "恢复桌面", "暂不更改", icon = Glyph.Home),
                { it.matchesConfirmation(state) && it.setup == state.setup }, restore)
        }
    }
}
@Composable fun AboutScreen() {
    val c = LocalPrototypeColors.current
    Column(Modifier.fillMaxWidth().padding(bottom = QtSpacing.Content), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.quiettv_launcher_glass), null, Modifier.size(80.dp))
        Text("QuietTV 助手", color = c.ink, fontSize = QtType.Title2.fontSize, lineHeight = QtType.Title2.lineHeight, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = QtSpacing.Content))
        Text("用手机安装、配置和管理 QuietTV。", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    }
    QtGroup { QtRow("版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"); QtRow("更新通道", value = if (BuildConfig.DEBUG) "开发版" else "正式版"); QtRow("支持平台", value = "Android 8 及以上", last = true) }
}
@Composable fun HelpScreen(state: AssistantState, preview: (String) -> Unit) {
    val c = LocalPrototypeColors.current
    var answer by rememberSaveable { mutableStateOf(-1) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var include by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    QtHeading("遇到问题，先看这里")
    val faq = listOf("手机找不到电视？" to "请检查手机与电视在同一可互通网络，电视已经开启实际支持的 ADB 服务。未广播的设备可通过 IP 连接。", "为什么需要电视授权？" to "手机需要自己的 ADB 授权。电脑已授权或组网节点在线，都不能代替此授权。", "能恢复卸载前的数据吗？" to "APK 副本仅保存安装包。卸载后的账号、进度和私有数据无法凭 APK 恢复。", "为什么有些画面无法截图？" to "部分受保护内容不支持截图。其他截图失败请根据当前连接和错误信息排查。")
    QtGap()
    QtGroup { faq.forEachIndexed { i, item -> QtRow(item.first, detail = if (answer == i) item.second else null, last = i == faq.lastIndex, onClick = { answer = if (answer == i) -1 else i }) } }
    QtGap(QtSpacing.Section); QtSection("问题反馈"); QtGap(QtSpacing.Text)
    QtField("描述问题与发生步骤", feedback, { feedback = it.take(1200); error = false }, "例如：在哪一步发生，电视出现什么提示", multiline = true)
    if (error) Text("请至少填写 5 个字，描述问题和发生步骤。", color = c.danger, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
    QtGap()
    QtGroup { QtRow("附上设备与系统信息", "不包含地址、密钥、配对码或私有数据", last = true, trailing = { QtSwitch(include, "附上设备与系统信息", onChange = { include = it }) }) }
    QtGap()
    QtButton("预览反馈内容") {
        if (feedback.trim().length < 5) error = true else preview(buildString {
            appendLine("QuietTV 助手  ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine(); appendLine("问题描述"); appendLine(feedback.trim())
            if (include) { appendLine(); appendLine("设备信息")
                state.device?.let { appendLine("${it.manufacturer}  ${it.model}\nAndroid ${it.release}  API ${it.api}\n当前用户 ${it.user}") } ?: appendLine("当前未连接电视  无现场信息") }
        })
    }
    QtGap(QtSpacing.Related)
    QtNotice("反馈文件先保存在手机。核对后，可通过你选择的方式自行分享。")
}
