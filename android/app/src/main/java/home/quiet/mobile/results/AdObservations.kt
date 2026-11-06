package home.quiet.mobile.results

import home.quiet.mobile.data.TaskEntry

enum class AdKind(val title:String,val guidance:String) {
    BOOT("开机广告","请根据自己实际看到的开机过程记录。手机不会发送重启或电源指令。"),
    MENU("菜单广告","请根据自己实际进入电视菜单后的观察记录。连接、截图或卸载应用不能代替观察。")
}
enum class AdResult(val label:String) { PENDING("待确认"), NOT_SEEN("未出现"), SEEN("出现过"), UNOBSERVABLE("无法观察") }
data class AdContext(val deviceKey:String,val fingerprintHash:String,val user:Int,val setupRevision:String,val changeTaskId:Long)
data class AdObservation(val result:AdResult=AdResult.PENDING,val at:Long=0,val setupRevision:String="",val changeTaskId:Long=0) {
    fun current(context:AdContext)=at>0 && setupRevision==context.setupRevision && changeTaskId==context.changeTaskId
}
data class AdObservations(val deviceKey:String,val fingerprintHash:String,val user:Int,
    val boot:AdObservation=AdObservation(),val menu:AdObservation=AdObservation()) {
    fun matches(context:AdContext)=deviceKey==context.deviceKey && fingerprintHash==context.fingerprintHash && user==context.user
    fun item(kind:AdKind)=if(kind==AdKind.BOOT)boot else menu
    fun bothClear(context:AdContext)=matches(context) && listOf(boot,menu).all { it.current(context) && it.result==AdResult.NOT_SEEN }
    fun with(kind:AdKind,observation:AdObservation)=if(kind==AdKind.BOOT)copy(boot=observation) else copy(menu=observation)
}
/** Read-only projection. Opening a page or taking a screenshot never creates an observation. */
fun latestAdChange(tasks:List<TaskEntry>,key:String,user:Int)=tasks.asSequence().filter {
    it.deviceKey==key && it.androidUser==user && it.sent && it.writeOperation && it.kind in setOf(
        "INSTALL_APK","CONFIGURE_HOME","RESTORE_HOME","TAKEOVER_HOME","RESTORE_TAKEOVER","PACKAGE_ACTION","APPLY_PERSONAL")
}.maxOfOrNull { it.id } ?: 0L
