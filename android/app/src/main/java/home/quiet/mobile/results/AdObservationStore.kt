package home.quiet.mobile.results

import home.quiet.mobile.data.AssistantDao
import home.quiet.mobile.data.SavedItem
import org.json.JSONObject

/** Phone-local user observations. No ADB client or television action is available here. */
class AdObservationStore(private val dao:AssistantDao) {
    fun load(key:String,user:Int):AdObservations?=dao.item(AdObservationStore.key(key,user))?.let { item ->
        runCatching { require(item.kind=="AD_OBSERVATIONS");parse(item.json).also { require(it.deviceKey==key && it.user==user) } }.getOrNull()
    }
    @Synchronized fun record(context:AdContext,kind:AdKind,result:AdResult,at:Long=System.currentTimeMillis()):AdObservations {
        require(context.deviceKey.isNotBlank() && context.fingerprintHash.matches(Regex("[a-f0-9]{64}")) && context.user>=0 && context.setupRevision.isNotBlank() && context.changeTaskId>=0 && at>0)
        val item=dao.item(key(context.deviceKey,context.user))
        val old=if(item==null)AdObservations(context.deviceKey,context.fingerprintHash,context.user) else {
            require(item.kind=="AD_OBSERVATIONS") { "观察记录暂不可读，原资料保留" }
            val parsed=try { parse(item.json) } catch(e:Exception) { throw IllegalStateException("观察记录暂不可读，原资料保留，请重试",e) }
            parsed.also { require(it.matches(context)) { "观察记录的设备身份不匹配，原资料保留" } }
        }
        val next=old.with(kind,AdObservation(result,if(result==AdResult.PENDING)0 else at,context.setupRevision,context.changeTaskId))
        dao.saveAdObservation(SavedItem().apply { key=AdObservationStore.key(context.deviceKey,context.user);this.kind="AD_OBSERVATIONS";json=json(next);updatedAt=at },context.deviceKey,context.user,context.changeTaskId)
        return next
    }
    companion object {
        fun key(deviceKey:String,user:Int)="ad-observations:$deviceKey:$user"
        private fun observation(o:AdObservation)=JSONObject().put("result",o.result.name).put("at",o.at).put("setupRevision",o.setupRevision).put("changeTaskId",o.changeTaskId).put("source","USER_OBSERVATION")
        fun json(o:AdObservations)=JSONObject().put("schema",1).put("deviceKey",o.deviceKey).put("fingerprintHash",o.fingerprintHash).put("user",o.user)
            .put("boot",observation(o.boot)).put("menu",observation(o.menu)).toString()
        private fun observation(j:JSONObject):AdObservation {
            require(j.getString("source")=="USER_OBSERVATION")
            val result=AdResult.valueOf(j.getString("result"));val at=j.getLong("at");require(at>=0 && (result==AdResult.PENDING || at>0))
            return AdObservation(result,at,j.getString("setupRevision").also { require(it.length<=256) },j.getLong("changeTaskId").also { require(it>=0) })
        }
        fun parse(raw:String):AdObservations {
            val j=JSONObject(raw);require(j.getInt("schema")==1)
            return AdObservations(j.getString("deviceKey").also { require(it.isNotBlank()) },j.getString("fingerprintHash").also { require(it.matches(Regex("[a-f0-9]{64}"))) },
                j.getInt("user").also { require(it>=0) },observation(j.getJSONObject("boot")),observation(j.getJSONObject("menu")))
        }
    }
}
