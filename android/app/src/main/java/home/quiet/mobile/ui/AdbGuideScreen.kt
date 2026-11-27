package home.quiet.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class AdbGuideSource(val name: String, val url: String)
private data class AdbBrandGuide(
    val id: String, val brand: String, val scope: String,
    val steps: List<Pair<String, String>>, val note: String, val sources: List<AdbGuideSource>,
)
// Curated GitHub documentation, reviewed 2026-11-03. See docs/ADB_GUIDE_SOURCES.zh-CN.md.
private val adbBrandGuides = listOf(
    AdbBrandGuide("generic", "通用", "原生 Android TV / Google TV",
        listOf(
            "进入关于页面" to "打开「设置 → 系统 → 关于」；部分电视为「设置 → 设备偏好设置 → 关于」。",
            "解锁开发者选项" to "选中「内部版本号 / Android TV OS build」，连续按确认键 7 次，直到提示已成为开发者。不要点击「Android 版本」。",
            "开启调试" to "返回上一级，进入「开发者选项」，开启电视提供的「ADB 调试」「网络调试」或「USB 调试」。仅有无线调试时，按下方配对说明操作。",
        ), "仅适用于安卓系统。三星 Tizen、LG webOS、Roku 和海外 VIDAA Linux 不能使用这套 ADB 方法。",
        listOf(AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"))),
    AdbBrandGuide("sony", "索尼", "BRAVIA 安卓电视及 Google TV",
        listOf(
            "找到内部版本号" to "打开「设置 → 系统 → 关于」；较早系统为「设备偏好设置 → 关于」。选中「内部版本号 / Android TV OS build」。",
            "开启开发者选项" to "连续按确认键 7 次，出现开发者提示后，返回「系统」或「设备偏好设置」。",
            "选择调试方式" to "进入「开发者选项」，开启「ADB 调试」或「网络调试」；有些固件显示「USB 调试」。若只有「无线调试」，打开后使用配对码连接。",
        ), "部分升级至 Android 14 的 BRAVIA 仅提供无线配对。以实际开关为准，不能沿用旧系统的 5555 直连方式。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/sony.json"), AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"))),
    AdbBrandGuide("xiaomi", "小米 / Redmi", "国行 MIUI TV、澎湃 OS 电视与小米盒子",
        listOf(
            "解锁开发者模式" to "打开「设置 → 关于 / 关于电视」，选中「产品型号」或「版本号」，连续按确认键，直到出现开发者模式提示。",
            "允许 ADB 调试" to "返回「设置 → 账号与安全」，将「ADB 调试」设为允许。",
            "找不到开关时" to "先确认已解锁开发者模式，再查看「设置 → 更多设置 → 开发者选项」中的「USB 调试」和「网络调试 / ADB 调试」。",
        ), "海外 Android TV / Google TV 机型可查看「通用」Tab。允许安装未知来源应用与开启 ADB 是不同设置，本页只需处理调试。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/xiaomi.json"), AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"))),
    AdbBrandGuide("tcl", "TCL / 雷鸟", "国行 TCL、雷鸟及部分灵控系统",
        listOf(
            "进入本机信息" to "打开「设置 → 系统 → 关于本机 → 本机信息」；部分固件为「设置 → 关于 → 本机信息」。",
            "显示隐藏入口" to "停留在本机信息页面，快速依次按遥控器「上、下、左、右」，查看页面底部出现的「更多」或调试选项。",
            "打开 ADB" to "在「更多」或新增选项中打开「ADB」。部分灵控固件需先开启「商场模式」才能看到开关；先记录原状态，用后恢复并核对。",
        ), "海外 Google TV 可按「通用」步骤。Q10M、Q10L、鹤 6 Ultra 等部分固件可能没有配对码入口，不能套用 5555；这类有线前置流程需另按具体型号核对。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/tcl.json"), AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"))),
    AdbBrandGuide("hisense", "海信 / Vidda", "国行安卓 VIDAA 的部分老款机型",
        listOf(
            "打开声音平衡" to "进入「设置 → 声音 → 声音平衡」。若该项因杜比音效而置灰，先记录音效原状态，再临时关闭对应音效。",
            "进入工厂菜单" to "带数字键的遥控器：焦点停在「声音平衡」，输入 1969。无数字键的部分机型：交替按「确认」与「菜单」数轮，再按菜单键。",
            "显示安卓设置" to "仅在菜单与机型匹配时，记录「选项 → To Fac」原值，再由 U 改为 M。按该机型要求重启后，到「关于 → 本机信息」连按菜单键 3～5 次，进入安卓设置。",
            "开启 USB 调试" to "在安卓设置的「关于」中连按「版本号」7 次，返回「开发者选项」开启「USB 调试」。调试完成后核对先前记录的设置。",
        ), "此路径涉及工厂设置，仅供相符机型参考；菜单不同就停止。海外 Android TV / Google TV 使用「通用」步骤；海外 VIDAA Linux 不支持 Android ADB。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/hisense.json"))),
    AdbBrandGuide("skyworth", "创维 / 酷开", "酷开 5.x、6.x、8.x 的部分安卓机型",
        listOf(
            "停在本机信息页" to "进入「设置 → 关于本机 / 版本信息 → 本机信息」，保持在这一页。",
            "进入工程菜单" to "依次按遥控器「上、上、下、下、左、右、左、右」。注意后半段是「左右左右」。",
            "打开 ADB 开关" to "在「通用设置」「常用开关」或「高级设置」中查找「ADB / Adbd Enable」，开启后用返回键退出。",
        ), "不修改工程菜单中的其他项目。酷开 7.x 的独立证据较少，AIOS / Coolita 不能按品牌套用；找不到相同菜单时先核对型号与系统。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/skyworth.json"))),
    AdbBrandGuide("haier", "海尔 / 模卡", "部分非 YunOS 的安卓电视",
        listOf(
            "打开信号源菜单" to "按电视机身上的「信号源」键，停留在信号源选择界面。",
            "进入隐藏菜单" to "用遥控器依次按「左、左、上、右」。出现工厂菜单后继续。",
            "只开启 ADB" to "找到「ADB 调试开关」并开启；部分机型位于第二页「Other Option → adb debug」。随后按返回键退出。",
        ), "只修改 ADB 开关，不选择工厂复位。不同机型可能使用遥控器信源键；阿里 YunOS 版本不套用本流程。",
        listOf(AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"), AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/haier.json"))),
    AdbBrandGuide("changhong", "长虹 / CHiQ", "部分带 0816 工程入口的安卓机型",
        listOf(
            "带数字键的遥控器" to "切到一个信号源，按「菜单」，在菜单仍显示时输入 0816，查看是否出现工厂菜单。",
            "无数字键的部分机型" to "若菜单里有「情景模式 → 标准模式」，把焦点停在标准模式上，依次按「上、右、右」，在出现的软键盘中输入 0816。此步骤与上一步二选一。",
            "打开调试" to "只查找并开启「ADB / USB 调试」，随后退出工厂菜单。若机型已有正常的开发者选项，优先使用「通用」步骤。",
        ), "软键盘路径仅适用于具有相同菜单的 CHiQ 机型。不要改动工程菜单中的面板、校准或复位项目。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/changhong.json"))),
    AdbBrandGuide("konka", "康佳 / KKTV", "部分易柚 YIUI 安卓电视",
        listOf(
            "进入模拟电视信源" to "将信号源切到「模拟电视 / TV」，按遥控器菜单键。",
            "打开工厂菜单" to "在普通菜单显示时，用遥控器数字键输入 2008。",
            "查找调试开关" to "早期易柚在工厂菜单中查找「ADB」；部分 YIUI 7 / 8 机型进入「远程调试」，开启「ADB 调试」和「ADBD 调试」。",
        ), "菜单位置依机型而异。易 AI 等系统没有可靠的统一入口；无数字键且无法输入时，不反复试码，也不额外开启 root 调试。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/konka.json"))),
    AdbBrandGuide("letv", "乐视", "仅 Q85 / CV560 同代板卡的已记录路径",
        listOf(
            "保留信号源浮层" to "按「信号源」键，停在浮动选择菜单，不切入全屏信号源。",
            "输入工程入口" to "在浮层仍显示时，用数字键依次输入 2580，进入工厂菜单。",
            "开启 ADB" to "进入「其他选项」或「常用选项」，将「ADB / ADB 调试」设为开启，然后退出。来源记录的该板卡还需关机断电后重新开机生效。",
        ), "这条记录不代表老款 EUI 或其他乐视电视均可用。型号、板卡或菜单不符时停止，先查找对应固件资料。",
        listOf(AdbGuideSource("sansheng-tv-adb", "https://github.com/sanshengai/sansheng-tv-adb/blob/f2058714d1cd3beb9b0a99e851836d09c392c509/data/brands/letv.json"))),
    AdbBrandGuide("oppo", "OPPO", "ColorOS TV 的部分机型，含 S1",
        listOf(
            "选中设备型号" to "打开「设置 → 系统 → 关于本机 → 设备型号」。",
            "解锁开发者选项" to "依次按遥控器「上、上、右、右」，再按确认，观察页面的剩余步骤提示。",
            "开启调试" to "返回「设置 → 系统 → 开发者选项」，打开「USB 调试」或该机显示的「ADB 调试」。",
        ), "IP 地址可在「设置 → 网络 → 已连接的网络」底部查看。仅有 USB 调试开关并不保证网络端口已经开放。",
        listOf(AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"))),
    AdbBrandGuide("xgimi", "极米", "仅 H3、Z7X 有所引来源的用户记录",
        listOf(
            "核对具体型号" to "先确认是 H3 或 Z7X；不能用这两款的记录推断其他极米或当贝投影的开启方法。",
            "查看对应工具说明" to "Aerial 的机型记录使用开源工具 z7x-adb。H3 通过极米手机 App 传入并安装，Z7X 通过 U 盘安装；由用户在投影端打开工具。",
            "再核对连接" to "工具运行后回到手机尝试连接。若没有可用调试端口，保留失败状态，继续查找该型号资料。",
        ), "系统设置中连按版本号可能无效。第三方工具需自行核对源码与安装来源，本助手不自动下载或安装。",
        listOf(AdbGuideSource("Aerial 分品牌指引", "https://github.com/pengchujin/aerial-tv/blob/d8c8ef57a1ef4fe80f536156122d46358b99ef35/docs/devices/adb-by-brand.md"), AdbGuideSource("z7x-adb 开源工具", "https://github.com/code-ant/z7x-adb"))),
)
private val adbConnectionSteps = listOf(
    "找到电视 IP" to "手机和电视接入同一可互通网络。在「设置 → 网络 → 已连接网络」查找电视的 IPv4 地址。",
    "按实际调试方式连接" to "网络 ADB 常见端口为 5555，以电视实际设置为准。若仅有 USB 调试且无法通过 IP 连接，可能需要机型专用的有线前置步骤。",
    "需要配对码时" to "打开「无线调试 → 使用配对码配对设备」，填写配对地址、配对端口和六位码。成功后再用无线调试主页面的连接端口；两个端口分别读取。",
    "确认本手机授权" to "回到手机连接；电视若出现调试授权提示，核对后允许本手机。已有电脑授权不能代替本手机授权。",
)

@Composable fun AdbGuideScreen(compact: Boolean = false, connect: () -> Unit) {
    val c = LocalPrototypeColors.current
    var brand by rememberSaveable { mutableStateOf("generic") }
    var connectionOpen by rememberSaveable { mutableStateOf(false) }
    val guide = adbBrandGuides.first { it.id == brand }
    if (!compact) { QtHeading("在电视上开启 ADB", "选择电视品牌，使用实体遥控器操作。入口以型号和固件为准。"); QtGap() }
    else Text("选择电视品牌，使用实体遥控器操作。", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(vertical = QtSpacing.Content))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        adbBrandGuides.forEach { item ->
            val selected = item.id == brand
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(if (selected) c.accent else c.soft)
                .border(1.dp, if (selected) c.accent else c.line, RoundedCornerShape(10.dp))
                .selectable(selected, role = Role.Tab, onClick = { brand = item.id })
                .padding(horizontal = QtSpacing.Related, vertical = QtSpacing.Related)) {
                Text(item.brand, color = if (selected) Color.White else c.ink, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Text(guide.scope, color = c.ink, fontSize = QtType.Headline.fontSize, lineHeight = QtType.Headline.lineHeight, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(16.dp))
    AdbGuideSteps(guide.steps)
    Spacer(Modifier.height(16.dp))
    AdbGuideNotice(guide.note)
    Row(Modifier.padding(top = QtSpacing.Content).fillMaxWidth().heightIn(min = 48.dp)
        .clip(RoundedCornerShape(12.dp)).background(c.surface)
        .clickable(role = Role.Button, onClick = { connectionOpen = !connectionOpen })
        .padding(horizontal = QtSpacing.Content, vertical = QtSpacing.Related), verticalAlignment = Alignment.CenterVertically) {
        Text("连接与授权", color = c.accent, fontSize = QtType.Callout.fontSize, lineHeight = QtType.Callout.lineHeight, modifier = Modifier.weight(1f))
        QtIcon(Glyph.Chevron, color = c.accent, size = 16.dp, modifier = Modifier.rotate(if (connectionOpen) -90f else 90f))
    }
    if (connectionOpen) {
        QtGap(QtSpacing.Related)
        AdbGuideSteps(adbConnectionSteps)
        Spacer(Modifier.height(16.dp))
        AdbGuideNotice("首次开启需在电视端操作，手机不能仅凭 IP 远程打开 ADB。")
    }
    QtGap()
    QtButton("已在电视开启，去连接", onClick = connect)
}

@Composable private fun AdbGuideNotice(text: String) {
    val c = LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = QtSpacing.Content), horizontalArrangement = Arrangement.spacedBy(QtSpacing.Text)) {
        QtIcon(Glyph.Info, color = c.accent, size = 17.dp, modifier = Modifier.padding(top = QtSpacing.Inline))
        Text(text, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.weight(1f))
    }
}

@Composable private fun AdbGuideSteps(steps: List<Pair<String, String>>) {
    val c = LocalPrototypeColors.current
    Column(verticalArrangement = Arrangement.spacedBy(QtSpacing.Content)) {
        steps.forEachIndexed { i, (title, detail) ->
            Row(horizontalArrangement = Arrangement.spacedBy(QtSpacing.Related)) {
                Box(Modifier.size(30.dp).border(1.dp, c.line, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = c.ink, fontSize = QtType.Subhead.fontSize, lineHeight = QtType.Subhead.lineHeight, fontWeight = FontWeight.Medium)
                    Text(detail, color = c.muted, fontSize = QtType.Footnote.fontSize, lineHeight = QtType.Footnote.lineHeight, modifier = Modifier.padding(top = QtSpacing.Text))
                }
            }
        }
    }
}
