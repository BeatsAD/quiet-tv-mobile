package home.quiet.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import home.quiet.components.ComponentRepository
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import org.json.JSONObject

internal fun tvComponentSnapshot(state:AssistantState):JSONObject? = state.device?.let { device ->
    if(state.tvComponentsTarget!="${device.key}:${device.user}")null else runCatching { JSONObject(state.tvComponents) }.getOrNull()
}
private fun componentLabel(value:JSONObject?):String {
    if(value==null)return "尚未读取"
    if(value.optString("state")=="removing")return "正在卸载"
    if(value.optString("state")=="remove_failed")return "卸载未完成"
    if(!value.optBoolean("supported"))return value.optString("reason","暂不支持")
    if(value.optBoolean("updatePending"))return "重启应用后生效"
    return when(value.optString("state")){"checking"->"正在读取";"downloading"->"正在下载";"verifying"->"正在校验";"ready"->"已下载";"failed"->"下载未完成";"cancelled"->"已取消";else->"未下载"}
}
@Composable private fun ComponentProgress(value:JSONObject?){
    if(value==null)return
    val total=value.optLong("totalBytes");val done=value.optLong("downloadedBytes")
    if(value.optString("state") in setOf("checking","downloading","verifying")){
        QtGap(QtSpacing.Related)
        if(total>0)LinearProgressIndicator(progress={ (done.toFloat()/total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth(),color=LocalPrototypeColors.current.accent,trackColor=LocalPrototypeColors.current.soft)
        else LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=LocalPrototypeColors.current.accent,trackColor=LocalPrototypeColors.current.soft)
        if(total>0){QtGap(QtSpacing.Text);QtNotice("${android.text.format.Formatter.formatShortFileSize(LocalContext.current,done)} / ${android.text.format.Formatter.formatShortFileSize(LocalContext.current,total)}")}
    }
    value.optString("message").takeIf { it.isNotBlank() }?.let { QtGap(QtSpacing.Related);QtNotice(it) }
}
@Composable internal fun ComponentScreens(route:String,state:AssistantState,model:AssistantViewModel,go:(String)->Unit){
    val context=LocalContext.current;val repository=remember { ComponentRepository.get(context) }
    var phone by remember { mutableStateOf(repository.state("tailscale")) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    val tv=tvComponentSnapshot(state);val weather=tv?.optJSONObject("weather");val remote=tv?.optJSONObject("tailscale")
    var uninstallConfirm by remember(state.device?.key,state.device?.user) { mutableStateOf(false) }
    var queried by remember(state.device?.key,state.device?.user) { mutableStateOf(false) }
    DisposableEffect(repository){val listener=ComponentRepository.Listener { phone=repository.state("tailscale") };repository.add(listener);onDispose { repository.remove(listener) }}
    DisposableEffect(state.device?.key,state.device?.user){model.observeComponents(true);onDispose { model.observeComponents(false) }}
    LaunchedEffect(state.ready,state.busy,state.device?.key){if(!queried&&state.ready&&!state.busy&&state.device!=null){queried=true;model.readTvComponents()}}
    CurrentTelevision(state){go(if(state.device==null)"connect" else "device")};QtGap()
    if(route=="general-components"){
        QtSection("动态天气");QtGap(QtSpacing.Text)
        QtGroup { QtRow("下载位置",value=state.targetName);QtRow("天气资源",value=componentLabel(weather));QtRow("下载大小",value=weather?.optLong("totalBytes")?.takeIf { it>0 }?.let { android.text.format.Formatter.formatShortFileSize(context,it) }?:"下载前读取",last=true) }
        ComponentProgress(weather);QtGap(QtSpacing.Related)
        val downloading=weather?.optString("state") in setOf("checking","downloading","verifying")
        val removing=weather?.optString("state")=="removing"
        val removeFailed=weather?.optString("state")=="remove_failed"
        QtButton(if(downloading)"取消下载" else if(weather?.optBoolean("ready")==true)"检查组件更新" else "下载天气资源",enabled=weather?.optBoolean("supported")==true&&state.ready&&!state.busy&&!removing&&!removeFailed){model.tvComponentAction("weather",if(downloading)"cancel" else "download")}
        QtGap(QtSpacing.Related)
        QtButton("卸载",secondary=true,enabled=weather?.optBoolean("canUninstall")==true&&state.ready&&!state.busy&&!downloading&&!removing){uninstallConfirm=true}
        if(uninstallConfirm)QtSheet("卸载天气资源？","移除当前电视已下载的动态天气资源。正在使用时将切回静态壁纸，天气设置保留。",{uninstallConfirm=false}){
            QtButton("卸载",enabled=state.ready&&!state.busy&&weather?.optBoolean("canUninstall")==true&&!downloading&&!removing){uninstallConfirm=false;model.tvComponentAction("weather","uninstall")};QtGap(QtSpacing.Related)
            QtButton("取消",secondary=true){uninstallConfirm=false}
        }
        QtGap(QtSpacing.Related);QtNotice("下载到电视后，在桌面显示中选择天气。")
        QtGap(QtSpacing.Section);QtSection("Tailscale 组网");QtGap(QtSpacing.Text)
        QtGroup { QtRow("组网组件",value=componentLabel(phone),icon=Glyph.Tailscale,last=true,onClick={go("general-remote")}) }
        QtGap(QtSpacing.Related);QtTextButton("准备组网组件"){go("general-remote")}
    }else{
        QtSection("手机组件");QtGap(QtSpacing.Text)
        QtGroup { QtRow("本机状态",value=componentLabel(phone));QtRow("下载大小",value=phone.optLong("totalBytes").takeIf { it>0 }?.let { android.text.format.Formatter.formatShortFileSize(context,it) }?:"下载前读取",last=true) }
        ComponentProgress(phone);QtGap(QtSpacing.Related)
        val downloading=phone.optString("state") in setOf("checking","downloading","verifying")
        QtButton(if(downloading)"取消下载" else if(phone.optBoolean("ready"))"检查组件更新" else "下载手机组件",enabled=phone.optBoolean("supported")){
            phoneError=null;try{if(downloading)repository.cancel("tailscale") else repository.start("tailscale")}catch(e:Exception){phoneError=e.message}
        }
        QtGap(QtSpacing.Section);QtSection("电视组件");QtGap(QtSpacing.Text)
        QtGroup { QtRow("目标设备",value=state.targetName);QtRow("当前状态",value=componentLabel(remote),last=true) }
        ComponentProgress(remote);QtGap(QtSpacing.Related)
        val tvDownloading=remote?.optString("state") in setOf("checking","downloading","verifying")
        QtButton(if(tvDownloading)"取消电视下载" else if(remote?.optBoolean("ready")==true)"检查电视组件更新" else "下载电视组件",enabled=remote?.optBoolean("supported")==true&&!state.busy){model.tvComponentAction("tailscale",if(tvDownloading)"cancel" else "download")}
        QtGap(QtSpacing.Related);QtNotice("组件就绪后继续登录与绑定。电视节点在电视通用设置中开启。")
        QtGap();QtButton("继续组网设置",enabled=phone.optBoolean("ready")&&!phone.optBoolean("updatePending")){go("remote")}
        phoneError?.let { QtGap(QtSpacing.Related);QtNotice(it,true) }
    }
    QtGap();if(state.device==null)QtButton("连接电视",secondary=true){go("connect")}else QtTextButton("重新读取电视组件",enabled=!state.busy){model.readTvComponents()}
}
@Composable internal fun WeatherBackgroundSetting(state:AssistantState,model:AssistantViewModel,go:(String)->Unit){
    val tv=tvComponentSnapshot(state);var choice by remember { mutableStateOf(false) };var missing by remember { mutableStateOf(false) }
    LaunchedEffect(state.device?.key){if(state.device!=null&&!state.busy)model.readTvComponents()}
    QtGroup { QtRow("切换方式",value=when(tv?.optString("wallMode")){"weather"->"天气";"fixed"->"固定一张";"rotation"->"自动轮换";"daily"->"每日更新";else->"尚未读取"},icon=Glyph.Sun,last=true,onClick={choice=true}) };QtGap()
    if(choice)QtSheet("切换方式","",{choice=false}){
        QtButton("固定一张",enabled=state.device!=null&&!state.busy){choice=false;model.setTvWeather(false)};QtGap(QtSpacing.Related)
        QtButton("天气",secondary=true,enabled=!state.busy){choice=false;if(tv?.optJSONObject("weather")?.optBoolean("ready")==true)model.setTvWeather(true)else missing=true}
    }
    if(missing)QtSheet("需要下载天气资源",if(tv==null)"尚未读取电视资源状态，请先在通用设置核对。" else "需要先下载天气资源才能使用。",{missing=false}){
        QtButton("前往通用设置"){missing=false;go("general-components")};QtGap(QtSpacing.Related);QtButton("取消",secondary=true){missing=false}
    }
}
