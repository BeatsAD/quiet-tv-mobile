package home.quiet.mobile.results

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.PackageState
import home.quiet.mobile.data.AssistantDao
import home.quiet.mobile.data.SavedItem
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PerformanceStore(private val dao: AssistantDao) {
    fun load(key: String, user: Int): PerformanceReport? {
        val pointer = dao.item(currentKey(key,user)) ?: return null
        return runCatching {
            require(pointer.kind=="PERFORMANCE_CURRENT")
            val ref=JSONObject(pointer.json);require(ref.getInt("schema")==1);val id = ref.getString("id")
            val item = requireNotNull(dao.item(reportKey(id))); require(item.kind == "PERFORMANCE_REPORT")
            val report = parse(item.json); require(report.id==id && report.deviceKey == key && report.user == user)
            report
        }.getOrNull()
    }
    fun recovered(key: String, user: Int): PerformanceReport? = load(key,user)?.let { r ->
        if (r.phase in setOf("BASELINE", "AFTER")) r.copy(phase="INTERRUPTED",message="上次测量已中断，原数据保留，请重新发起",updatedAt=System.currentTimeMillis()).also(::save) else r
    }
    fun create(d: DeviceSnapshot): PerformanceReport {
        require(d.uniqueIdentity && d.fingerprintHash.matches(Regex("[a-f0-9]{64}"))) { "缺少稳定设备身份，暂不能建立对比" }
        return PerformanceReport(UUID.randomUUID().toString(),d.key,d.fingerprintHash,d.user,System.currentTimeMillis()).also(::save)
    }
    fun begin(report: PerformanceReport, baseline: Boolean): PerformanceReport {
        require(report.phase !in setOf("BASELINE","AFTER")) { "已有测量正在进行" }
        require(!baseline || report.baseline == null && report.after == null) { "基线已固定，开始新的对比后再采集" }
        return report.copy(phase=if(baseline)"BASELINE" else "AFTER",message="正在采集",updatedAt=System.currentTimeMillis()).also(::save)
    }
    fun finish(report: PerformanceReport, sample: PerformanceSample): PerformanceReport {
        val current = requireNotNull(load(report.deviceKey,report.user))
        require(current.id == report.id && current.phase == report.phase && current.phase in setOf("BASELINE","AFTER")) { "测量目标已过期，本轮未保存" }
        require(listOf(sample.cpu,sample.available,sample.pss).any { it.value != null }) { "此系统未提供可用指标，原数据保留" }
        require(dao.tasks().none { it.deviceKey == report.deviceKey && it.androidUser == report.user && it.sent && it.writeOperation && it.id > sample.writeTaskId }) { "测量期间有新的操作，本轮未保存" }
        val result = if (current.phase == "BASELINE") current.copy(baseline=sample) else current.copy(after=sample)
        return result.copy(phase="IDLE",message="采集完成",updatedAt=System.currentTimeMillis()).also(::save)
    }
    fun interrupt(key: String,user: Int,id: String,message: String): PerformanceReport? = load(key,user)?.let { r ->
        if (r.id == id && r.phase in setOf("BASELINE","AFTER")) r.copy(phase="INTERRUPTED",message=message.take(160),updatedAt=System.currentTimeMillis()).also(::save) else r
    }
    private fun save(r: PerformanceReport) {
        dao.savePerformanceReport(SavedItem().apply { key=reportKey(r.id);kind="PERFORMANCE_REPORT";json=json(r);updatedAt=r.updatedAt },
            SavedItem().apply { key=currentKey(r.deviceKey,r.user);kind="PERFORMANCE_CURRENT";json=JSONObject().put("schema",1).put("id",r.id).toString();updatedAt=r.updatedAt })
    }
    companion object {
        fun currentKey(key:String,user:Int)="optimization-current:$key:$user"
        fun reportKey(id:String)="optimization-report:$id"
        private fun metric(m:PerformanceMetric)=JSONObject().put("value",m.value ?: JSONObject.NULL).put("reason",m.reason)
        private fun sample(s:PerformanceSample)=JSONObject().put("startedAt",s.startedAt).put("endedAt",s.endedAt).put("boot",s.boot)
            .put("scene",JSONObject().put("mode",s.scene.mode).put("wallpaper",s.scene.wallpaper)).put("desktop",s.desktop).put("desktopVersion",s.desktopVersion)
            .put("processes",JSONArray(s.processes.map { JSONObject().put("pid",it.pid).put("uid",it.uid).put("name",it.name).put("startTicks",it.startTicks ?: JSONObject.NULL) })).put("setupRevision",s.setupRevision)
            .put("cpu",metric(s.cpu)).put("available",metric(s.available)).put("pss",metric(s.pss)).put("writeTaskId",s.writeTaskId).put("method",s.method)
        fun json(r:PerformanceReport)=JSONObject().put("schema",1).put("id",r.id).put("deviceKey",r.deviceKey).put("fingerprintHash",r.fingerprintHash).put("user",r.user)
            .put("createdAt",r.createdAt).put("baseline",r.baseline?.let(::sample) ?: JSONObject.NULL).put("after",r.after?.let(::sample) ?: JSONObject.NULL)
            .put("phase",r.phase).put("message",r.message).put("updatedAt",r.updatedAt).toString()
        private fun metric(j:JSONObject,cpu:Boolean=false):PerformanceMetric {
            val value=if(j.isNull("value"))null else j.getDouble("value")
            require(value==null || !cpu || value<=100)
            return PerformanceMetric(value,j.getString("reason").also { require(it.length<=160) })
        }
        private fun sample(j:JSONObject):PerformanceSample {
            val scene=j.getJSONObject("scene");val processes=j.getJSONArray("processes");require(processes.length()<=32)
            val start=j.getLong("startedAt");val end=j.getLong("endedAt");require(start>=0 && end>=start)
            return PerformanceSample(start,end,j.getString("boot").also { require(it.length<=64) },PerformanceScene(scene.getString("mode"),scene.getString("wallpaper")),
                PackageState.packageName(j.getString("desktop")),j.getLong("desktopVersion"),
                (0 until processes.length()).map { i -> processes.getJSONObject(i).let { p -> DesktopProcess(p.getInt("pid").also { require(it>0) },p.getInt("uid").also { require(it>=0) },p.getString("name").also { require(it.length<=256) },if(p.isNull("startTicks"))null else p.getLong("startTicks").also { require(it>0) }) } },
                j.getString("setupRevision"),metric(j.getJSONObject("cpu"),true),metric(j.getJSONObject("available")),metric(j.getJSONObject("pss")),j.getLong("writeTaskId"),j.getString("method"))
        }
        fun parse(raw:String):PerformanceReport {
            val j=JSONObject(raw);require(j.getInt("schema")==1)
            return PerformanceReport(j.getString("id").also { require(it.matches(Regex("[a-f0-9-]{36}"))) },j.getString("deviceKey"),
                j.getString("fingerprintHash").also { require(it.matches(Regex("[a-f0-9]{64}"))) },j.getInt("user").also { require(it>=0) },j.getLong("createdAt"),
                j.optJSONObject("baseline")?.let(::sample),j.optJSONObject("after")?.let(::sample),
                j.getString("phase").also { require(it in setOf("IDLE","BASELINE","AFTER","INTERRUPTED")) },j.getString("message"),j.getLong("updatedAt"))
        }
    }
}
