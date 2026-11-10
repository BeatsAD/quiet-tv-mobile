package home.quiet.mobile.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import home.quiet.mobile.desktop.*
import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.data.TaskState

enum class AgentPhase {
    PAUSED, RUNNING, WAITING_ACTION, WAITING_NATIVE, FINISHED, UNKNOWN;
    companion object { fun read(value:String)=entries.firstOrNull{it.name==value} ?: UNKNOWN }
}

enum class BuiltInSkill(val title:String,val goal:String,val instructions:String) {
    Installation("安装配置", "继续当前电视的QuietTV安装配置与验证", "先读取安装和HOME；已安装不重复安装。准备官方包后交给现有安装确认。配置后分别记录系统HOME与实际使用观察，保留原桌面。"),
    Desktop("桌面接管", "调查并配置当前电视的QuietTV接管路线", "读取固件和接管能力。优先标准HOME，再调查系统选择入口、厂商中转或守护。原桌面默认不卸载；专项停用需本机资格与恢复条件。未实现接口不得伪造支持。"),
    Application("应用评估", "评估用户当前选定应用是否需要停用", "读取选定应用的身份与资格。说明用途、依赖和停用影响，必要时联网调查。仅提出单项建议；未知系统包和关键组件不能凭网页或模型解除保护。"),
    Diagnosis("异常研究", "调查当前任务失败并尝试有依据的解决路线", "先核对上次发送与读回。缺少机型规则时检索资料，检查适用条件并组合已有工具尝试。未知结果先核对，不能直接换写入方案。不把参考资料当成已验证规则。"),
}

/** Private checkpoint; never contains model/search credentials or device addresses. */
data class AgentSession(val id:String=UUID.randomUUID().toString(), val deviceKey:String, val user:Int,
    val config:String, val skill:BuiltInSkill, val question:String, val context:String,
    val history:String, val appPackage:String?=null, val appVersion:Long?=null,
    val phase:String="PAUSED", val rounds:Int=0, val pending:InstallToolCall?=null,
    val nativeTaskId:Long=-1, val sources:List<String> = emptyList(), val attempts:List<String> = emptyList(), val waitRevision:Long=-1,
    val message:String="", val updatedAt:Long=System.currentTimeMillis()) {
    val stage get()=AgentPhase.read(phase)
    val nextAction get()=when(stage) {
        AgentPhase.WAITING_ACTION->"CONFIRM_NATIVE"
        AgentPhase.WAITING_NATIVE->"WAIT_FOR_NATIVE_RESULT"
        AgentPhase.PAUSED->if(nativeTaskId>=0)"READ_BACK_NATIVE" else "REVIEW_AND_RESUME"
        AgentPhase.RUNNING->"WAIT"
        AgentPhase.FINISHED->"REVIEW_RESULT"
        AgentPhase.UNKNOWN->"REVIEW_RECORD"
    }
    fun transition(next:AgentPhase,message:String=this.message):AgentSession {
        require(stage!=AgentPhase.UNKNOWN && next!=AgentPhase.UNKNOWN && (stage!=AgentPhase.FINISHED || next==AgentPhase.FINISHED)) { "研究阶段已结束或无法识别" }
        if(next==AgentPhase.WAITING_ACTION)require(pending!=null && nativeTaskId<0) { "没有待确认的原生步骤" }
        if(next==AgentPhase.WAITING_NATIVE)require(pending!=null && nativeTaskId>0) { "原生任务尚未关联" }
        return copy(phase=next.name,message=message)
    }
    /** A stopped Agent may retain the receipt, but claiming never resumes it. */
    fun claimNative(task:TaskEntry,callId:String,revision:Long):AgentSession? {
        if(pending?.id!=callId || waitRevision!=revision || task.id<=0 || nativeTaskId>=0
            || stage !in setOf(AgentPhase.WAITING_ACTION,AgentPhase.PAUSED)
            || task.deviceKey!=deviceKey || task.androidUser!=user || !acceptsNative(task.kind))return null
        return copy(nativeTaskId=task.id).transition(if(stage==AgentPhase.PAUSED)AgentPhase.PAUSED else AgentPhase.WAITING_NATIVE,
            if(stage==AgentPhase.PAUSED)"研究已暂停，已确认步骤的回执仍会保留" else "正在执行已确认步骤")
    }
    /** Call against the current checkpoint under the store lock: one task consumes one pending call. */
    fun completeNative(task:TaskEntry,result:JSONObject):AgentSession? {
        if(pending==null || nativeTaskId<=0 || nativeTaskId!=task.id || task.deviceKey!=deviceKey || task.androidUser!=user
            || stage !in setOf(AgentPhase.WAITING_NATIVE,AgentPhase.PAUSED) || !acceptsNative(task.kind)
            || !TaskState.read(task.state).resultAvailable())return null
        val messages=JSONArray(history).put(JSONObject().put("role","tool").put("tool_call_id",pending.id).put("content",result.toString()))
        return copy(history=messages.toString(),pending=null,nativeTaskId=-1).transition(AgentPhase.PAUSED,"操作结果已保存，可从当前现场继续研究")
    }
    fun json()=JSONObject().apply {
        put("schema",1);put("id",id);put("deviceKey",deviceKey);put("user",user);put("config",config);put("skill",skill.name)
        put("question",question);put("context",context);put("history",history);put("appPackage",appPackage);put("appVersion",appVersion)
        put("phase",phase);put("rounds",rounds);put("nativeTaskId",nativeTaskId);put("sources",JSONArray(sources));put("attempts",JSONArray(attempts));put("waitRevision",waitRevision)
        put("pending",pending?.let{JSONObject().put("id",it.id).put("name",it.tool.wireName).put("arguments",it.arguments)})
        put("message",message);put("updatedAt",updatedAt)
    }.toString()
    fun canResume(key:String?,androidUser:Int?,modelConfig:String?,selectedPackage:String?,version:Long?) =
        deviceKey==key && user==androidUser && config==modelConfig &&
            (appPackage==null || appPackage==selectedPackage && appVersion==version) && rounds<MAX_ROUNDS && stage !in setOf(AgentPhase.FINISHED,AgentPhase.UNKNOWN)
    fun admit(call:InstallToolCall,revision:Long):AgentSession {
        require(attempts.size<MAX_ROUNDS && attempts.none{it.startsWith(call.id+":")}){"工具标识重复或预算已达上限"}
        val fingerprint=call.id+":"+call.tool.wireName+":"+call.arguments+":"+revision
        require(attempts.none{it.substringAfter(':')==fingerprint.substringAfter(':')}){"同一现场的相同方案已尝试"}
        return copy(pending=call,attempts=attempts+fingerprint)
    }
    fun lastAnswer():String=runCatching{val messages=JSONArray(history);(messages.length()-1 downTo 0).firstNotNullOfOrNull { i->
        messages.getJSONObject(i).takeIf{it.optString("role")=="assistant" && !it.has("tool_calls")}?.optString("content")
    }.orEmpty()}.getOrDefault("")
    companion object {
        const val MAX_ROUNDS=12
        fun parse(raw:String):AgentSession {
            require(raw.length<=200000)
            val j=JSONObject(raw);require(j.getInt("schema")==1)
            fun strings(name:String)=j.getJSONArray(name).let { a->(0 until a.length()).map{a.getString(it)} }
            val pending=j.optJSONObject("pending")?.let{InstallTools.parse(it.getString("id"),it.getString("name"),it.getString("arguments"))}
            return AgentSession(j.getString("id"),j.getString("deviceKey"),j.getInt("user"),j.getString("config"),BuiltInSkill.valueOf(j.getString("skill")),
                j.getString("question"),j.getString("context"),j.getString("history"),j.optString("appPackage").takeIf{it.isNotEmpty()},
                if(j.isNull("appVersion"))null else j.getLong("appVersion"),j.getString("phase"),j.getInt("rounds"),pending,j.optLong("nativeTaskId",-1),strings("sources"),strings("attempts"),j.optLong("waitRevision",-1),j.optString("message"),j.getLong("updatedAt"))
                .also { require(it.rounds in 0..MAX_ROUNDS && it.sources.size<=60 && it.attempts.size<=MAX_ROUNDS && it.history.length<=160000) }
        }
    }
}

fun AgentSession.acceptsNative(kind:String):Boolean = when(pending?.tool) {
    InstallTool.Install -> kind=="INSTALL_APK"
    InstallTool.Configure -> kind=="CONFIGURE_HOME"
    InstallTool.Restore -> kind in setOf("RESTORE_HOME","RESTORE_TAKEOVER")
    InstallTool.ProposeApp -> kind=="PACKAGE_ACTION"
    InstallTool.ProposeDesktop -> when(JSONObject(pending.arguments).getString("route")) {
        "standard_home"->kind=="CONFIGURE_HOME";"system_settings"->kind=="OPEN_HOME_SETTINGS";"original_disable"->kind=="TAKEOVER_HOME";else->false
    }
    else->false
}

data class AgentProposal(val route:String,val reason:String,val sources:List<String>,val available:Boolean,val limitation:String)

/** A successful command is not evidence of physical HOME, reboot or cold-start acceptance. */
data class DesktopRoutes(val defaultHome:String?,val standard:Boolean,val settingsComponent:String?,val firmware:String="",val plans:List<DesktopPlan> = emptyList()) {
    fun proposal(route:String,reason:String,sources:List<String>):AgentProposal {
        plans.singleOrNull{it.route.wire==route}?.let { return AgentProposal(route,reason,sources,it.available,it.reason+"  "+it.recovery) }
        return AgentProposal(route,reason,sources,
        when(route){"standard_home"->standard;"system_settings"->settingsComponent!=null;else->false},
        when(route){"standard_home"->if(standard)"保留原桌面，设置后读回HOME" else "此固件尚未提供已核对的标准HOME路线"
            "system_settings"->if(settingsComponent!=null)"打开电视系统入口，需在电视选择后重新核对" else "没有已核对的系统桌面设置入口"
            "original_disable"->"需经过核实的原桌面依赖与恢复规则，当前不开放专项停用"
            "vendor_relay"->"需要已适配并验收的电视端厂商中转接口"
            "guard"->"需要已适配并验收的电视端守护接口"
            else->"尚未实现此路线"})
    }
    fun json()=JSONObject().put("defaultHome",defaultHome).put("standardHome",standard).put("systemSettings",settingsComponent!=null).put("firmwareBuild",firmware)
        .put("originalLauncherRetained",true).put("vendorRelayAvailable",false).put("guardAvailable",false)
        .put("originalDisableAvailable",plans.any{it.route==DesktopRoute.ORIGINAL_DISABLE && it.available})
        .put("plans",JSONArray(plans.map{it.json().put("steps",JSONArray(it.steps)).put("recovery",it.recovery)}))
}
