package home.quiet.mobile.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import home.quiet.mobile.rules.RetainedFunction
import home.quiet.mobile.task.*

@Composable fun AppRecommendationsScreen(state: AssistantState,model: AssistantViewModel,open:(String)->Unit,connect:()->Unit) {
    var preferences by rememberSaveable { mutableStateOf(false) }
    QtHeading("停用建议","按用途和保留功能逐项评估，操作前重新核对应用。")
    QtTextButton(if(preferences)"收起保留功能" else "选择需要保留的功能"){preferences=!preferences}
    if(preferences) QtGroup { RetainedFunction.entries.forEachIndexed{i,f->
        QtRow(f.title,last=i==RetainedFunction.entries.lastIndex,trailing={QtSwitch(f in state.retainedFunctions,"保留${f.title}",enabled=state.device!=null && !state.busy,onChange={model.retainFunction(f,it)})})
    } }
    if(state.device==null) { QtNotice("连接电视后读取应用与适配依据。");QtButton("连接电视",enabled=!state.busy,onClick=connect);return }
    QtTextButton("读取应用列表",enabled=!state.busy,onClick=model::readApps)
    if(!state.appsRead)QtNotice("尚未读取此电视的应用，暂不提供推荐。")
    else {
        val recommendations=state.appRecommendations
        QtNotice("用途未知的系统包保持待调查。可停用资格与是否需要停用分别判断，AI 配置不是必选。")
        QtGap(QtSpacing.Related)
        QtGroup { recommendations.forEachIndexed{i,r->
            val app=state.apps.first{it.packageName==r.packageName}
            QtRow(app.label ?: r.packageName,detail=r.reason,value=r.kind.title,icon=Glyph.Apps,last=i==recommendations.lastIndex,enabled=!state.busy,onClick={open(r.packageName)})
        } }
    }
    state.error?.let{QtNotice(it,true)}
}
