package home.quiet.mobile

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.*
import home.quiet.mobile.data.*
import home.quiet.mobile.results.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PerformanceStoreTest {
    private inline fun <T> AssistantDatabase.use(block:(AssistantDatabase)->T):T = try { block(this) } finally { close() }
    private fun database()=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,AssistantDatabase::class.java).allowMainThreadQueries().build()
    private val d=DeviceSnapshot("fixture-performance","qa","fixture",31,"12","arm64-v8a",0,Endpoint("127.0.0.1",1),1,true,"a".repeat(64))
    private fun sample(value:Double=10.0)=PerformanceSample(1,29001,"00000000-0000-0000-0000-000000000000",PerformanceScene("CLASSIC","STATIC"),"fixture.home",7,listOf(DesktopProcess(42,10001,"fixture.home",123)),"r",PerformanceMetric(value,""),PerformanceMetric(500_000_000.0,""),PerformanceMetric(25_000_000.0,""),0)
    @Test fun completeReportRoundTripsWithoutRawSystemDumps() { database().use { db -> val store=PerformanceStore(db.assistantDao());val r=store.begin(store.create(d),true);val done=store.finish(r,sample());assertEquals(done,store.load(d.key,0));val raw=PerformanceStore.json(done);assertEquals(done,PerformanceStore.parse(raw));assertFalse(raw.contains("serial"));assertFalse(raw.contains("127.0.0.1")) } }
    @Test fun remeasurementNeverReplacesBaselineAndNewReportRetainsOld() { database().use { db -> val dao=db.assistantDao();val s=PerformanceStore(dao);val first=s.finish(s.begin(s.create(d),true),sample(40.0));val after=s.finish(s.begin(first,false),sample(12.0));val latest=s.finish(s.begin(after,false),sample(15.0));assertEquals(40.0,latest.baseline!!.cpu.value!!,0.0);assertEquals(15.0,latest.after!!.cpu.value!!,0.0);val next=s.create(d);assertNotEquals(next.id,latest.id);assertNotNull(dao.item(PerformanceStore.reportKey(latest.id)));assertEquals(next,s.load(d.key,0)) } }
    @Test fun cannotRetroactivelyAddBaselineAfterCurrentOnlyMeasurement() { database().use { db -> val s=PerformanceStore(db.assistantDao());val r=s.finish(s.begin(s.create(d),false),sample());try{s.begin(r,true);fail()}catch(_:IllegalArgumentException){};assertNull(s.load(d.key,0)!!.baseline) } }
    @Test fun interruptedRoundKeepsOldResultsAndRecoversWithoutNetwork() { database().use { db ->val s=PerformanceStore(db.assistantDao());val r=s.finish(s.begin(s.create(d),true),sample());s.begin(r,false);val recovered=s.recovered(d.key,0)!!;assertEquals("INTERRUPTED",recovered.phase);assertEquals(r.baseline,recovered.baseline);assertNull(recovered.after) } }
    @Test fun wrongTargetCorruptPointerAndOldReceiptsCannotOverwrite() { database().use { db ->val dao=db.assistantDao();val s=PerformanceStore(dao);val old=s.begin(s.create(d),true);val newer=s.create(d);try{s.finish(old,sample());fail()}catch(_:IllegalArgumentException){};assertEquals(newer,s.load(d.key,0));assertNull(s.load(d.key,10));assertNull(s.load("other",0));dao.saveItem(SavedItem().apply{key=PerformanceStore.currentKey(d.key,0);kind="PERFORMANCE_CURRENT";json="{"});assertNull(s.load(d.key,0)) } }
    @Test fun newWritesDuringSamplingRejectResultAndDoNotEraseBaseline() { database().use { db ->val dao=db.assistantDao();val s=PerformanceStore(dao);val baseline=s.finish(s.begin(s.create(d),true),sample());val running=s.begin(baseline,false);dao.insertTask(TaskEntry().apply{deviceKey=d.key;androidUser=0;sent=true;writeOperation=true});try{s.finish(running,sample());fail()}catch(_:IllegalArgumentException){};s.interrupt(d.key,0,running.id,"测量中断");assertEquals(baseline.baseline,s.load(d.key,0)!!.baseline);assertNull(s.load(d.key,0)!!.after) } }
    @Test fun exactReferenceSurvivesMoreThanOneHundredOtherItemsAndProfileRemoval() { database().use { db ->val dao=db.assistantDao();val s=PerformanceStore(dao);val r=s.create(d);repeat(150){n->dao.saveItem(SavedItem().apply{key="fixture-$n";kind="OTHER";updatedAt=Long.MAX_VALUE-n})};dao.saveDevice(DeviceEntry().apply{identityKey=d.key});dao.forgetDevice(d.key);assertEquals(r,s.load(d.key,0)) } }
    @Test fun unsupportedMetricsRemainNullInJsonAndNeverBecomeZero() { database().use { db ->val s=PerformanceStore(db.assistantDao());val r=s.finish(s.begin(s.create(d),true),sample().copy(cpu=PerformanceMetric(reason="不支持"),pss=PerformanceMetric(reason="未运行")));assertNull(s.load(d.key,0)!!.baseline!!.cpu.value);assertEquals("未运行",r.baseline!!.pss.reason);assertEquals("不支持",PerformanceDisplay.value(r.baseline.cpu,true)) } }
    @Test fun oldReportsWithoutStartIdentityRemainReadableWithoutInventingEvidence() { database().use { db ->
        val s=PerformanceStore(db.assistantDao());val r=s.finish(s.begin(s.create(d),true),sample())
        val json=JSONObject(PerformanceStore.json(r));json.getJSONObject("baseline").getJSONArray("processes").getJSONObject(0).remove("startTicks")
        val restored=PerformanceStore.parse(json.toString());assertNull(restored.baseline!!.processes.single().startTicks)
        assertEquals(r.baseline!!.pss,restored.baseline.pss)
    } }

    private fun server(answer:(String)->String?,work:(AdbClient,MutableList<String>)->Unit) {
        val requests=java.util.Collections.synchronizedList(mutableListOf<String>())
        val pool=Executors.newSingleThreadExecutor()
        ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use { listener ->
            val future=pool.submit {
                listener.accept().use { socket ->
                    socket.soTimeout=5000;val input=socket.getInputStream();val output=socket.getOutputStream()
                    val hello=AdbPacket.readFrom(input);check(hello.command==AdbPacket.CNXN)
                    AdbPacket(AdbPacket.CNXN,0x01000000,4096,"device::\u0000".toByteArray()).writeTo(output)
                    while(true) {
                        val open=try {AdbPacket.readFrom(input)}catch(_:java.io.EOFException){break}
                        if(open.command==AdbPacket.CLSE)continue
                        check(open.command==AdbPacket.OPEN)
                        val service=open.payload.toString(Charsets.UTF_8).trimEnd('\u0000');requests+=service
                        AdbPacket(AdbPacket.OKAY,99,open.arg0).writeTo(output)
                        val text=answer(service)
                        if(text==null) { try {while(input.read()!=-1){}}catch(_:java.io.IOException){};break }
                        val marker=Regex("QT[a-f0-9]{32}").find(service)!!.value
                        (text+"\n$marker:0\n").toByteArray().toList().chunked(4000).forEach { chunk ->
                            AdbPacket(AdbPacket.WRTE,99,open.arg0,chunk.toByteArray()).writeTo(output)
                            if(AdbPacket.readFrom(input).command!=AdbPacket.OKAY)return@submit
                        }
                        AdbPacket(AdbPacket.CLSE,99,open.arg0).writeTo(output)
                    }
                }
            }
            try { AdbClient().use { client -> val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair();client.connect(Endpoint("127.0.0.1",listener.localPort),AdbIdentity(pair)){};work(client,requests) };future.get(6,TimeUnit.SECONDS) }
            finally {pool.shutdownNow()}
        }
    }
    @Test fun protocolOnlyUsesWhitelistedReadQueriesAndChecksExitStatus() {
        server({ "fixture" }) { c,requests ->
            PerformanceQuery.entries.forEach { q -> assertEquals("fixture",c.performanceQuery(q,10,"fixture.home",42)) }
            assertEquals(10,requests.size)
            val commands=requests.map { it.substringAfter("shell:( ").substringBefore(" ); __qt_rc=") }
            assertEquals(listOf("cat /proc/stat","cat /proc/meminfo","cat /proc/sys/kernel/random/boot_id","dumpsys activity activities","cmd package resolve-activity --brief --user 10 -a android.intent.action.MAIN -c android.intent.category.HOME","pm list packages -U --user 10","ps -A -o UID,PID,NAME","dumpsys meminfo 42","dumpsys package fixture.home","cat /proc/42/stat"),commands)
            try{c.performanceQuery(PerformanceQuery.PSS,pid=-1);fail()}catch(_:IllegalArgumentException){}
            try{c.performanceQuery(PerformanceQuery.PACKAGE,pkg="a;reboot");fail()}catch(_:IllegalArgumentException){}
            try{c.performanceQuery(PerformanceQuery.PROCESS_STAT,pid=0);fail()}catch(_:IllegalArgumentException){}
            assertEquals(10,requests.size)
        }
    }
    @Test fun deadlineClosesAnActuallyBlockedSocketRead() { server({null}) { c,_ -> val start=System.nanoTime();try{c.performanceDeadline(100){c.performanceQuery(PerformanceQuery.CPU)};fail()}catch(_:java.io.IOException){};assertTrue((System.nanoTime()-start)/1_000_000<3000) } }
    @Test fun outputBeyondBoundCannotReturnPartialData() {
        // Server sends exactly one oversized response; stream closure may stop its remaining frames.
        try { server({"x".repeat(PerformanceQuery.CPU.limit+1)}) { c,_ ->try{c.performanceQuery(PerformanceQuery.CPU);fail()}catch(_:PerformanceQueryUnavailable){} } }
        catch(e:java.util.concurrent.ExecutionException) { assertTrue(e.cause is java.io.IOException) }
    }
}
