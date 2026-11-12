package home.quiet.mobile.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import home.quiet.mobile.R
import home.quiet.mobile.task.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.delay

private val childSubjects=listOf("语文","数学","英语","科学","文化常识","益智问答","自定义出题")
private val childGrades=listOf("一年级","二年级","三年级","四年级","五年级","六年级")
private fun JSONArray.strings()=(0 until length()).map{getString(it)}
private fun JSONArray.objects()=(0 until length()).map{getJSONObject(it)}
private fun art(subject:String)=when(subject){"语文"->R.drawable.quiz_zh;"英语"->R.drawable.quiz_en;"科学"->R.drawable.quiz_science;"文化常识"->R.drawable.quiz_culture;"益智问答"->R.drawable.quiz_logic;"自定义出题"->R.drawable.quiz_custom;else->R.drawable.quiz_math}

@Composable fun ChildModeScreen(state:AssistantState,model:AssistantViewModel,go:(String)->Unit,manage:()->Unit) {
    val link=state.childLink
    val key=state.device?.let{"${it.key}:${it.user}"}
    val frame=link.frame
    val connected=key!=null && frame!=null && link.binding?.peer?.let{it.deviceKey==state.device?.key&&it.androidUser==state.device?.user}==true
    val child=link.domain("child");val quiz=link.domain("quiz");val usage=link.domain("childUsage");val parent=link.domain("parent")
    val allowed=connected&&!state.busy&&link.pending==null&&parent.optBoolean("authorized")
    var page by rememberSaveable(key){mutableStateOf("root")}
    var connection by rememberSaveable(key){mutableStateOf(false)}
    var auth by rememberSaveable(key){mutableStateOf(false)}
    var pin by rememberSaveable(key){mutableStateOf("")}
    var newPin by rememberSaveable(key){mutableStateOf("")}
    var grant by rememberSaveable(key){mutableStateOf(false)}
    var extra by rememberSaveable(key){mutableStateOf("15")}
    var parentAction by rememberSaveable(key){mutableStateOf("verify")}
    var pkg by rememberSaveable(key){mutableStateOf("")}
    var base by rememberSaveable(key){mutableStateOf("")}
    var settings by rememberSaveable(key){mutableStateOf("{}")}
    var selected by rememberSaveable(key){mutableStateOf(listOf<String>())}
    var edit by rememberSaveable(key){mutableStateOf("{}")}
    var editOrigin by rememberSaveable(key){mutableStateOf("{}")}
    var settingsOrigin by rememberSaveable(key){mutableStateOf("{}")}
    var leave by remember {mutableStateOf(false)}
    var deleting by rememberSaveable(key){mutableStateOf<String?>(null)}
    var destination by rememberSaveable(key){mutableStateOf<String?>(null)}
    var savedFrom by rememberSaveable(key){mutableStateOf<String?>(null)}
    var notice by rememberSaveable(key){mutableStateOf<String?>(null)}
    val dirty=when(page){"editor"->edit!=editOrigin;"quiz"->settings!=settingsOrigin;"questions"->selected!=quiz.optJSONArray("selectedCustomIds")?.strings().orEmpty();else->false}
    val exit=LocalEditorExit.current
    DisposableEffect(page,dirty){val guard=EditorExit("儿童模式编辑"){dirty};exit.editor=guard;onDispose{exit.clear(guard)}}
    fun back(){if(dirty)leave=true else page=if(page=="editor")"questions" else "root"}
    fun save(domain:String,field:String,value:Any,to:String=page) {
        val source=if(page in listOf("quiz","questions","editor","time"))base else frame ?: return
        destination=to;savedFrom=frame
        model.writeChild(domain,field,value,source)
    }
    fun open(next:String){base=frame ?: "";notice=null;page=next}
    BackHandler(page!="root"){back()}
    LaunchedEffect(frame,state.busy,link.pending) {
        if(!state.busy&&link.pending==null&&destination!=null&&frame!=savedFrom){page=destination!!;destination=null;base=frame?:""}
        if(!state.busy&&parent.optBoolean("authorized")){auth=false;pin="";newPin=""}
    }
    // Only the visible overview polls. Editors retain the revision captured on opening.
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var foreground by remember{mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver{_,_->foreground=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)};lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}}
    LaunchedEffect(key,page,connected,foreground) {
        if(page=="root"&&connected&&foreground)while(true){delay(3000);if(!model.state.value.busy)model.readChild()?.join()}
    }
    val apps=frame?.let{JSONObject(it).getJSONObject("metadata").optJSONArray("childApps")?.objects()}.orEmpty()
    LaunchedEffect(apps.map{it.optString("id")}){if(apps.none{it.optString("id")==pkg})pkg=apps.firstOrNull()?.optString("id")?:""}
    LaunchedEffect(quiz.optJSONArray("quizQuestions")?.toString()){val ids=quiz.optJSONArray("quizQuestions")?.objects().orEmpty().map{it.getString("id")};selected=selected.filter{it in ids}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        CurrentTelevision(state,manage)
        QtHeading(when(page){"quiz"->"答题设置";"questions"->"自定义题目";"editor"->"编辑题目";"time"->"使用时长";"rest"->"休息屏保";else->"儿童模式"})
        if(page!="root") QtTextButton("返回",icon=Glyph.Back){back()}
        if(state.error!=null)QtNotice(state.error)
        notice?.let{QtNotice(it)}
        QtNotice(link.message)
        if(connected&&page!="root"&&!parent.optBoolean("authorized"))QtButton("家长验证",enabled=!state.busy){parentAction=if(parent.optBoolean("configured"))"verify" else "setup";auth=true}
        if(link.pending!=null){
            QtNotice("请求结果待核对，操作不会自动重发。")
            QtButton("核对原请求",enabled=connected&&!state.busy,onClick={model.readChild()})
            QtTextButton("结束核对，读取当前状态",enabled=connected&&!state.busy){model.endChildCheck()}
        }
        if(page=="root") {
            QtButton(if(connected)"连接与授权" else "连接儿童模式",enabled=!state.busy,secondary=connected){if(state.device==null)go("connect") else connection=true}
            if(connected) {
                QtGroup{QtRow("儿童模式",detail="统一控制以下规则",last=true,trailing={QtSwitch(child.optBoolean("childEnabled"),"儿童模式",allowed){save("child","childEnabled",it)}})}
                if(!parent.optBoolean("authorized"))QtButton(if(parent.optBoolean("configured"))"家长验证" else "设置家长密码",enabled=!state.busy){parentAction=if(parent.optBoolean("configured"))"verify" else "setup";auth=true}
                val current=usage.optString("currentApp")
                QtGroup {
                    QtRow("正在观看",value=apps.firstOrNull{it.optString("id")==current}?.optString("name")?:current.ifBlank{"未检测到可答题应用"})
                    QtRow("答题状态",value=when(usage.optJSONObject("quizStatus")?.optString("state")){"accepted"->"已接收，等待电视显示";"displayed"->"电视正在答题";"passed"->"已答对";"parentSkipped"->"家长已放行";else->"尚未开始"},last=true)
                }
                QtButton("立即答题",enabled=allowed&&child.optBoolean("childEnabled")&&current.isNotBlank()){save("child","quizNow",JSONObject().put("requestId",UUID.randomUUID().toString()))}
                QtSection("应用使用规则")
                if(apps.isEmpty())QtNotice("暂无可管理应用") else {
                    QtChoices(apps.map{it.getString("name")},apps.firstOrNull{it.getString("id")==pkg}?.getString("name")?:""){name->pkg=apps.first{it.getString("name")==name}.getString("id")}
                    val rule=child.optJSONObject("rules")?.optJSONObject(pkg)?:JSONObject()
                    fun rule(field:String,value:Any)=save("child","rule",JSONObject().put("package",pkg).put("field",field).put("value",value))
                    QtGroup {
                        QtRow("隐藏应用",trailing={QtSwitch(rule.optBoolean("hidden"),"隐藏应用",allowed){rule("hidden",it)}})
                        QtRow("锁定应用",trailing={QtSwitch(rule.optBoolean("locked"),"锁定应用",allowed){rule("locked",it)}})
                        QtRow("使用时长",value=listOf("不限制","单次限时","循环限时").getOrElse(rule.optInt("mode")){"不限制"},onClick={open("time")})
                        QtRow("定时答题",last=true,trailing={QtSwitch(quiz.optJSONObject("quizApps")?.optBoolean(pkg)==true,"定时答题",allowed){save("quiz","quizApp",JSONObject().put("package",pkg).put("enabled",it))}})
                    }
                    val remaining=usage.optJSONObject("usage")?.optJSONObject(pkg)?.optLong("remaining",-1)?:-1
                    if(remaining>=0)QtNotice("剩余 ${((remaining+59999)/60000)} 分钟")
                    if(rule.optInt("mode")!=0)QtTextButton("追加时间",enabled=allowed){grant=true}
                }
                QtSection("统一设置")
                QtGroup {
                    QtRow("答题设置",value="每 ${quiz.optInt("quizInterval",15)} 分钟",onClick={settings=quiz.getJSONObject("quizSettings").toString();settingsOrigin=settings;open("quiz")})
                    QtRow("休息屏保",value=listOf("森林","云朵","星空").getOrElse(child.optInt("restTheme")){"森林"},onClick={open("rest");if(link.thumbnails.isEmpty())model.loadChildThumbnails()})
                    QtRow("家长密码",value=if(parent.optBoolean("configured"))"已设置" else "未设置",last=true,onClick={parentAction=if(parent.optBoolean("authorized"))"change" else if(parent.optBoolean("configured"))"verify" else "setup";auth=true})
                }
                QtNotice(usage.optString("timerMessage"))
                if(usage.optString("timerState")!="READY")QtTextButton("在电视开启计时服务",enabled=connected&&!state.busy){save("child","permission",true)}
                if(link.recovery!=null)QtNotice("恢复码：${link.recovery}\n请妥善保存，用于忘记家长密码时恢复。")
            }
        } else if(page=="quiz") {
            val draft=JSONObject(settings)
            fun change(name:String,value:Any){draft.put(name,value);settings=draft.toString()}
            QtSection("答题间隔")
            QtChoices(listOf("10 分钟","15 分钟","20 分钟"),"${draft.optInt("interval",15)} 分钟"){change("interval",it.substringBefore(' ').toInt())}
            QtSection("科目")
            val subjects=draft.getJSONArray("subjects").strings()
            ChildSubjectGrid(subjects){subject->val next=if(subject in subjects)subjects-subject else subjects+subject;if(next.isNotEmpty())change("subjects",JSONArray(next));change("topic","全部知识点")}
            if(subjects.any{it!="自定义出题"}) {
                QtSection("年级")
                QtChoices(childGrades,draft.getString("grade")){change("grade",it);change("topic","全部知识点")}
                val catalog=quiz.getJSONObject("quizTopicCatalog").getJSONObject(draft.getString("grade"))
                val topics=listOf("全部知识点")+subjects.flatMap{catalog.optJSONArray(it)?.strings().orEmpty()}.filter{it!="全部知识点"}.distinct()
                QtSection("知识点（可选）")
                QtChoices(topics,draft.getString("topic")){change("topic",it)}
            }
            if("自定义出题" in subjects)QtGroup{QtRow("自定义题目",value="已选 ${quiz.getJSONArray("selectedCustomIds").length()} 题",last=true,onClick={selected=quiz.getJSONArray("selectedCustomIds").strings();page="questions"})}
            QtSection("电视插画")
            val theme=draft.optString("theme","auto")
            QtChoices(listOf("跟随科目")+childSubjects,if(theme=="auto")"跟随科目" else theme){change("theme",if(it=="跟随科目")"auto" else it)}
            Image(painterResource(art(if(theme=="auto")subjects.first() else theme)),"电视答题矢量插画",Modifier.fillMaxWidth().height(160.dp))
            QtButton("保存",enabled=allowed){save("quiz","quizSettings",draft,"root")}
        } else if(page=="questions") {
            QtButton("新增题目",enabled=allowed){edit="{}";editOrigin=edit;page="editor"}
            val questions=quiz.optJSONArray("quizQuestions")?.objects().orEmpty()
            if(questions.isEmpty())QtNotice("添加题目后，勾选需要使用的题目。")
            questions.forEach{q->val id=q.getString("id")
                QtGroup {
                    ChildSelection(q.getString("prompt"),id in selected,!state.busy,false){selected=if(id in selected)selected-id else selected+id}
                    Row{Box(Modifier.weight(1f)){QtTextButton("编辑",enabled=allowed){edit=q.toString();editOrigin=edit;page="editor"}};Box(Modifier.weight(1f)){QtTextButton("删除",enabled=allowed,danger=true){deleting=q.toString()}}}
                }
            }
            QtButton("使用所选题目",enabled=allowed){save("quiz","selectedCustomIds",JSONArray(selected),"quiz")}
        } else if(page=="editor") {
            val q=JSONObject(edit);val choices=q.optJSONArray("choices")?:JSONArray(listOf("","","",""));val answer=q.optInt("answer",0)
            QtField("题目",q.optString("prompt"),{q.put("prompt",it.take(160));edit=q.toString()},multiline=true,framed=true)
            QtSection("单选项")
            QtNotice("选中一项作为正确答案。")
            (0..3).forEach{i->
                QtField("${('A'+i)} 选项",choices.getString(i),{choices.put(i,it.take(64));q.put("choices",choices);edit=q.toString()},framed=true)
                ChildSelection("${('A'+i)} 为正确答案",answer==i,!state.busy,true){q.put("answer",i);edit=q.toString()}
            }
            QtButton("保存题目",enabled=allowed&&q.optString("prompt").isNotBlank()&&choices.strings().all{it.isNotBlank()}&&choices.strings().map{it.trim()}.distinct().size==4){q.put("choices",choices).put("answer",answer);save("quiz","question",q,"questions")}
        } else if(page=="time") {
            val rule=child.optJSONObject("rules")?.optJSONObject(pkg)?:JSONObject()
            var mode by rememberSaveable(key,pkg){mutableStateOf(rule.optInt("mode"))}
            var minutes by rememberSaveable(key,pkg){mutableStateOf(rule.optInt("minutes",30).toString())}
            var days by rememberSaveable(key,pkg){mutableStateOf(rule.optInt("repeatDays",127))}
            // Each field uses its own fresh revision and an explicit save, preserving allowance counters.
            fun rule(field:String,value:Any){save("child","rule",JSONObject().put("package",pkg).put("field",field).put("value",value),"root")}
            QtChoices(listOf("不限制","单次限时","循环限时"),listOf("不限制","单次限时","循环限时")[mode]){mode=listOf("不限制","单次限时","循环限时").indexOf(it)}
            QtField("使用分钟",minutes,{minutes=it.filter(Char::isDigit).take(4)},numeric=true)
            if(mode==2){
                QtSection("循环日期")
                QtChoices(listOf("每天","工作日","周末","自定义"),when(days){127->"每天";31->"工作日";96->"周末";else->"自定义"}){days=when(it){"每天"->127;"工作日"->31;"周末"->96;else->days}}
                listOf("周一","周二","周三","周四","周五","周六","周日").forEachIndexed{i,day->QtRow(day,last=true,trailing={QtSwitch(days and (1 shl i)!=0,day,!state.busy){checked->days=if(checked)days or (1 shl i) else days and (1 shl i).inv()}})}
                QtNotice("所选日期每天重新计算可用时长。")
            }
            QtButton("保存",enabled=allowed&&days!=0&&(minutes.toIntOrNull()?:0) in 1..1440){rule("settings",JSONObject().put("mode",mode).put("minutes",minutes.toInt()).put("repeatDays",days))}
        } else if(page=="rest") {
            listOf("forest" to "森林","cloud" to "云朵","space" to "星空").forEachIndexed{i,(slug,name)->
                val bitmap=remember(link.thumbnails[slug]){link.thumbnails[slug]?.let{Base64.getDecoder().decode(it)}?.let{BitmapFactory.decodeByteArray(it,0,it.size)}}
                QtGroup{
                    if(bitmap!=null)Image(bitmap.asImageBitmap(),name,Modifier.fillMaxWidth().height(130.dp))
                    QtRow(name,value=if(child.optInt("restTheme")==i)"已选择" else null,last=true,enabled=allowed,onClick={save("child","restTheme",i,"root")})
                }
            }
            if(link.thumbnails.isEmpty())QtButton("重新读取预览",enabled=connected&&!state.busy){model.loadChildThumbnails()}
        }
        Spacer(Modifier.height(24.dp))
    }
    if(connection)QtSheet("连接儿童模式","在电视儿童模式中打开手机助手连接码，并在电视确认此手机。",{connection=false}){
        state.error?.let{QtNotice(it)}
        QrCapture(state.device?.uniqueIdentity==true&&!state.busy){model.bindChild(it)}
        QtButton("使用已保存授权",enabled=state.device!=null&&!state.busy){model.connectChild()}
        if(connected)QtTextButton("完成"){connection=false}
    }
    if(auth)QtSheet(if(parentAction=="setup")"设置家长密码" else if(parentAction=="recover")"恢复家长密码" else "家长验证","",{auth=false;pin="";newPin=""}){
        state.error?.let{QtNotice(it)}
        if(parentAction in listOf("verify","recover"))QtField(if(parentAction=="recover")"恢复码" else "家长密码",pin,{pin=it},numeric=parentAction=="verify",transformation=PasswordVisualTransformation())
        if(parentAction!="verify")QtField("新的 6 位数字密码",newPin,{newPin=it.filter(Char::isDigit).take(6)},numeric=true,transformation=PasswordVisualTransformation())
        QtButton("确认",enabled=!state.busy&&(if(parentAction=="verify")pin.length==6 else newPin.length==6)){model.childParent(parentAction,pin,newPin)}
        if(parentAction=="verify")QtTextButton("使用恢复码重设"){parentAction="recover";pin=""}
    }
    deleting?.let{raw->val q=JSONObject(raw);QtSheet("删除这道题目？",q.getString("prompt"),{deleting=null}){
        QtButton("删除题目",enabled=allowed,danger=true){save("quiz","deleteQuestion",JSONObject().put("id",q.getString("id")).put("revision",q.getLong("revision")),"questions");deleting=null}
    }}
    if(leave)QtSheet("放弃本次编辑？","未保存的修改将丢失。",{leave=false}){QtButton("放弃修改",danger=true){leave=false;page=if(page=="editor")"questions" else "root"};QtTextButton("继续编辑"){leave=false}}
    if(grant)QtSheet("追加时间","追加额度按当前应用的限时规则生效。",{grant=false}){QtField("追加分钟",extra,{extra=it.filter(Char::isDigit).take(4)},numeric=true);QtButton("确认追加",enabled=allowed&&(extra.toIntOrNull()?:0) in 1..1440){save("child","grant",JSONObject().put("package",pkg).put("minutes",extra.toInt()));grant=false}}
}

@Composable private fun ChildSelection(title:String,selected:Boolean,enabled:Boolean,radio:Boolean,onSelect:()->Unit){
    val c=LocalPrototypeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(selected,enabled,role=if(radio)Role.RadioButton else Role.Checkbox,onClick=onSelect).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Canvas(Modifier.size(24.dp)){
            val edge=if(selected)c.accent else c.muted
            if(radio){drawCircle(edge,style=Stroke(2.dp.toPx()));if(selected)drawCircle(edge,radius=6.dp.toPx())}
            else{drawRect(edge,style=Stroke(2.dp.toPx()));if(selected)drawRect(edge,topLeft=androidx.compose.ui.geometry.Offset(5.dp.toPx(),5.dp.toPx()),size=androidx.compose.ui.geometry.Size(14.dp.toPx(),14.dp.toPx()))}
        }
        Text(title,color=if(enabled)c.ink else c.muted)
    }
}

@Composable private fun ChildSubjectGrid(selected:List<String>,onSelect:(String)->Unit){
    childSubjects.chunked(3).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){row.forEach{subject->Box(Modifier.weight(1f)){QtButton(subject,secondary=subject !in selected){onSelect(subject)}}};repeat(if(row.size==1)1 else 3-row.size){Spacer(Modifier.weight(1f))}}}
}
