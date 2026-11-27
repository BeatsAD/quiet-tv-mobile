package home.quiet.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import home.quiet.mobile.results.*

@Composable fun HomeAdObservations(context:AdContext?,observations:AdObservations?,busy:Boolean,open:(AdKind)->Unit) {
    val base=LocalPrototypeColors.current;val c=base
    QtGap(QtSpacing.Related)
    Text("本次观察",color=c.ink,fontSize = QtType.Headline.fontSize,lineHeight = QtType.Headline.lineHeight,fontWeight=FontWeight.SemiBold)
    if(context==null) {
        Text("核对当前电视配置后可记录广告观察",color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
        return
    }
    val saved=observations?.takeIf { it.matches(context) }
    val clear=saved?.bothClear(context)==true
    AdKind.entries.forEach { kind ->
        val o=saved?.item(kind) ?: AdObservation()
        val previous=o.at>0 && !o.current(context)
        val note=if(o.at>0)(if(previous)"上次观察  " else "本次观察  ")+recordTime(o.at) else ""
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).semantics(mergeDescendants=true) {
            contentDescription="${kind.title}  ${o.result.label}"+if(previous)"  上次观察，需重新确认" else ""
        }.clickable(enabled=!busy,role=Role.Button){open(kind)}.padding(vertical=QtSpacing.Text),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(QtSpacing.Text)) {
            if(clear)QtIcon(Glyph.Success,color=c.good,size=20.dp,modifier=Modifier.semantics { contentDescription="${kind.title}  本次观察未出现" })
            Column(Modifier.weight(1f)) {
                Text(kind.title,color=c.ink,fontSize = QtType.Subhead.fontSize,lineHeight = QtType.Subhead.lineHeight)
                if(note.isNotEmpty())Text(note,color=c.muted,fontSize = QtType.Caption.fontSize,lineHeight = QtType.Caption.lineHeight)
            }
            Text(o.result.label,color=when { previous->c.muted;clear->c.good;o.result==AdResult.SEEN->c.danger;else->c.muted },fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
            QtIcon(Glyph.Chevron,color=c.muted,size=16.dp)
        }
    }
}

@Composable fun AdObservationSheet(kind:AdKind,target:AdContext,current:AdContext?,targetName:String,observations:AdObservations?,
    busy:Boolean,error:String?,save:(AdResult)->Unit,close:()->Unit) {
    val base=LocalPrototypeColors.current;val c=base
    var choice by rememberSaveable(kind,target) { mutableStateOf<String?>(null) }
    val selected=AdResult.entries.firstOrNull { it.name==choice }
    val matches=current==target
    CompositionLocalProvider(LocalPrototypeColors provides c) {
        QtSheet(kind.title,"",{if(!busy)close()},footer={
            QtButton(if(busy)"正在保存" else "保存本次观察",enabled=!busy && matches && selected!=null) { selected?.let(save) }
            QtTextButton("取消",enabled=!busy,onClick=close)
        }) {
            QtRow(targetName,detail="当前用户 ${target.user}",icon=Glyph.Tv,last=true)
            Text(kind.guidance,color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
            observations?.takeIf { it.matches(target) }?.item(kind)?.takeIf { it.at>0 }?.let { o ->
                QtGap(QtSpacing.Related)
                Text("${if(o.current(target))"已记录" else "上次观察"}  ${o.result.label}  ${recordTime(o.at)}",color=c.muted,fontSize = QtType.Footnote.fontSize,lineHeight = QtType.Footnote.lineHeight)
            }
            QtGap()
            QtGroup { AdResult.entries.forEachIndexed { index,result ->
                QtRow(result.label,value=if(selected==result)"已选择" else null,last=index==AdResult.entries.lastIndex,enabled=!busy && matches,onClick={choice=result.name})
            } }
            if(!matches) { QtGap(QtSpacing.Related);QtNotice("连接或配置已有变化。请关闭浮窗，核对当前电视后重新记录。原观察保留。",true) }
            error?.let { QtGap(QtSpacing.Related);QtNotice(it,true) }
        }
    }
}
