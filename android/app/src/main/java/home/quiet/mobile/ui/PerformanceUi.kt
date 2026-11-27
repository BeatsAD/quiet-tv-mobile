package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.results.*
import home.quiet.mobile.task.*

@Composable fun HomePerformance(state:AssistantState,open:()->Unit) {
    val report=state.performance
    PerformanceTable(report)
    QtTextButton(when { report?.after!=null -> "重新测量"; report?.baseline!=null -> "测量处理后数据"; else -> "采集处理前数据" },enabled=!state.busy,onClick=open)
    if(report?.stale(state.records,state.setup?.revision)==true) PerformanceNote("上次测量后配置有变化，请重新测量")
    else report?.after?.let { PerformanceNote("上次测量  ${recordTime(it.endedAt)}") }
}
@Composable private fun PerformanceNote(text:String) {
    val c=LocalPrototypeColors.current
    Text(text,color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
}
@Composable fun PerformanceTable(report:PerformanceReport?) {
    val base=LocalPrototypeColors.current;val c=base
    QtGap(QtSpacing.Related)
    Text("性能前后对比",color=c.ink,fontSize = QtType.Headline.fontSize,lineHeight = QtType.Headline.lineHeight,fontWeight=FontWeight.SemiBold)
    QtGap(QtSpacing.Related)
    Row(Modifier.fillMaxWidth()) {
        Text("",Modifier.weight(1f))
        Text("处理前",Modifier.weight(1f),color=c.muted,fontSize = QtType.Footnote.fontSize)
        Text("处理后",Modifier.weight(1f),color=c.muted,fontSize = QtType.Footnote.fontSize)
    }
    val before=report?.baseline;val after=report?.after
    listOf(Triple("CPU 占用率",before?.cpu,after?.cpu),Triple("可用内存",before?.available,after?.available),Triple("桌面内存",before?.pss,after?.pss)).forEachIndexed { i,(label,a,b) ->
        QtGap(QtSpacing.Related)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(QtSpacing.Text)) {
            Text(label,Modifier.weight(1f),color=c.ink,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
            Text(PerformanceDisplay.value(a,i==0),Modifier.weight(1f),color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
            Text(PerformanceDisplay.value(b,i==0),Modifier.weight(1f),color=c.ink,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        }
        if(report?.comparable==true)PerformanceDisplay.delta(a,b,i==0)?.let { delta ->
            val improved=if(i==1)b!!.value!!>a!!.value!! else b!!.value!!<a!!.value!!
            Text(delta,color=if(a!!.value==b!!.value)c.muted else if(improved)c.good else c.danger,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight,modifier=Modifier.padding(top=QtSpacing.Inline))
        }
    }
    QtGap(QtSpacing.Related)
    PerformanceNote(when { before==null -> "未采集处理前数据，不计算变化"; after==null -> "处理前基线已保存，完成调整后再测量"; !report.comparable -> "条件不同，无法直接比较"; else -> "变化表示本次测量差异，不代表单项操作的效果" })
}
@Composable fun PerformanceBaselinePrompt(state:AssistantState,open:()->Unit) {
    var skipped by rememberSaveable(state.outcomeDeviceKey,state.outcomeUser) { mutableStateOf(false) }
    if(state.performance?.baseline==null && state.performance?.after==null && !skipped) {
        QtGap(QtSpacing.Related)
        PerformanceNote("处理前可先采集性能，跳过后无法补采过去的数据。当前配置将作为新基线。")
        QtTextButton("采集处理前数据",enabled=!state.busy && state.device?.uniqueIdentity==true,onClick=open)
        QtTextButton("跳过测量",enabled=!state.busy) { skipped=true }
    }
}
@Composable fun PerformanceSheet(state:AssistantState,model:AssistantViewModel,close:()->Unit,connect:()->Unit) {
    val report=state.performance
    var mode by rememberSaveable(state.outcomeDeviceKey,state.outcomeUser) { mutableStateOf(report?.baseline?.scene?.mode ?: "CLASSIC") }
    var wallpaper by rememberSaveable(state.outcomeDeviceKey,state.outcomeUser) { mutableStateOf(report?.baseline?.scene?.wallpaper ?: "STATIC") }
    var confirmed by rememberSaveable(state.outcomeDeviceKey,state.outcomeUser) { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    var newComparison by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.device?.readAt) { confirmed=false }
    val measuring=state.activeTask=="MEASURE_PERFORMANCE"
    fun dismiss() { if(measuring)model.cancelPerformance();close() }
    QtSheet("性能采集与对比","",::dismiss,footer={
        if(measuring)QtButton("取消测量") { model.cancelPerformance() }
        else QtTextButton("返回",onClick=close)
    }) {
        QtRow(state.targetName,detail="当前用户 ${state.outcomeUser ?: "未核对"}",icon=Glyph.Tv,last=true)
        if(measuring) {
            Text(state.performanceProgress?.stage ?: state.phase,color=LocalPrototypeColors.current.ink,fontSize = QtType.Body.fontSize,lineHeight = QtType.Body.lineHeight)
            QtGap();PerformanceNote("请保持电视停在桌面，不操作、不播放视频。预计30～45秒，最多60秒。")
        } else {
            PerformanceTable(report)
            report?.after?.let { PerformanceNote("上次测量  ${recordTime(it.endedAt)}") }
            if(report?.stale(state.records,state.setup?.revision)==true)QtNotice("上次测量后配置有变化，请重新测量")
            if(report?.phase=="INTERRUPTED") { QtGap(QtSpacing.Related);QtNotice(report.message,true) }
            QtTextButton(if(details)"收起测量说明" else "测量说明") { details=!details }
            if(details) {
                report?.baseline?.let { QtRow("处理前",detail="${it.desktop}  版本 ${it.desktopVersion}\n${it.scene.label}\n${recordTime(it.endedAt)}",last=true) }
                report?.after?.let { QtRow("处理后",detail="${it.desktop}  版本 ${it.desktopVersion}\n${it.scene.label}\n${recordTime(it.endedAt)}",last=true) }
                PerformanceNote(if(report?.baseline?.desktop!=null && report.after?.desktop!=null && report.baseline.desktop==report.after.desktop)"同一桌面前后" else "两侧分别记录桌面身份，原桌面 → QuietTV 需确认场景一致")
                PerformanceNote("静置15秒后采集10个CPU区间，内存采集3次取中位数。MB按1,000,000字节；桌面内存为完整进程PSS，不含全部系统服务。")
                report?.baseline?.let { PerformanceNote("处理前可用内存 ${PerformanceDisplay.value(it.available,decimal=true)}  桌面内存 ${PerformanceDisplay.value(it.pss,decimal=true)}") }
                report?.after?.let { PerformanceNote("处理后可用内存 ${PerformanceDisplay.value(it.available,decimal=true)}  桌面内存 ${PerformanceDisplay.value(it.pss,decimal=true)}") }
            }
            QtGap()
            if(state.device==null)QtButton("连接电视后测量",enabled=!state.busy,onClick=connect)
            else {
                QtSegments(listOf("经典桌面","艺术画廊","其他桌面"),when(mode){"CLASSIC"->"经典桌面";"GALLERY"->"艺术画廊";else->"其他桌面"}) { mode=when(it){"经典桌面"->"CLASSIC";"艺术画廊"->"GALLERY";else->"OTHER"};confirmed=false }
                QtSegments(listOf("静态壁纸","动态壁纸","无壁纸"),when(wallpaper){"STATIC"->"静态壁纸";"DYNAMIC"->"动态壁纸";else->"无壁纸"}) { wallpaper=when(it){"静态壁纸"->"STATIC";"动态壁纸"->"DYNAMIC";else->"NONE"};confirmed=false }
                QtRow("确认测量场景",detail="电视停在桌面且未播放视频",last=true) {
                    QtSwitch(confirmed,"已确认场景，电视停在桌面且未播放视频",enabled=!state.busy) { confirmed=it }
                }
                val baseline=report?.baseline==null && report?.after==null
                if(baseline)PerformanceNote("新基线采集于当前配置，不能还原此前的状态。")
                QtGap()
                QtButton(if(baseline)"采集处理前数据" else if(report?.after!=null)"重新测量处理后数据" else "测量处理后数据",enabled=confirmed && !state.busy && state.device.uniqueIdentity) {
                    model.collectPerformance(baseline,PerformanceScene(mode,wallpaper));confirmed=false
                }
                if(baseline)QtTextButton("仅测量当前数据",enabled=confirmed && !state.busy) { model.collectPerformance(false,PerformanceScene(mode,wallpaper));confirmed=false }
            }
            if(report?.baseline!=null || report?.after!=null) {
                QtTextButton("开始新的对比",enabled=!state.busy && state.device!=null) { newComparison=true }
                if(newComparison) {
                    QtNotice("将以当前配置建立新基线，旧报告保留。电视上的配置不会改变。")
                    QtButton("建立新对比",enabled=!state.busy) { model.newPerformanceComparison();confirmed=false;newComparison=false }
                    QtTextButton("保留本次对比") { newComparison=false }
                }
            }
            state.error?.let { QtGap(QtSpacing.Related);QtNotice(it,true) }
        }
    }
}
