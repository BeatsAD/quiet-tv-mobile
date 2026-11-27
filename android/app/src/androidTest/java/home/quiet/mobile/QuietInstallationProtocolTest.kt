package home.quiet.mobile

import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.*
import home.quiet.mobile.data.*
import home.quiet.mobile.release.*
import home.quiet.mobile.task.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real signed archives, production executor, in-memory ledger and phone loopback only. */
class QuietInstallationProtocolTest {
    @get:Rule val activity=ActivityScenarioRule(MainActivity::class.java)
    private val app=ApplicationProvider.getApplicationContext<QuietApplication>()
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private fun fixture(name:String)=File(requireNotNull(app.getExternalFilesDir("fixtures")),name).also{check(it.isFile){"Required read-only APK fixture missing: $name"}}
    private val old by lazy{ApkInspector(app).inspect(fixture("QuietTV_1.3.3_Android5.0AndAbove_Test.apk"),31)}
    private val next by lazy{ApkInspector(app).inspect(fixture("QuietTV_1.3.4-274_Android5AndAbove_Test.apk"),31)}
    private fun await(predicate:()->Boolean) { val end=System.currentTimeMillis()+45000;while(!predicate()){check(System.currentTimeMillis()<end){"Controlled task did not settle"};Thread.sleep(20)} }
    private fun onMain(action:()->Unit)=instrumentation.runOnMainSync(action)
    private enum class Mode { NORMAL,CORRUPT_TRANSFER,CUT_UPLOAD,CUT_INSTALL,CUT_READBACK,WRONG_READBACK,OPEN_REJECTED }
    private inner class Harness(initial:ApkArtifact?=null,persistentId:String?=null,attachOnCreate:Boolean=true):AutoCloseable {
        val db=if(persistentId==null)Room.inMemoryDatabaseBuilder(app,AssistantDatabase::class.java).build()
            else Room.databaseBuilder(app,AssistantDatabase::class.java,"installation-recovery-$persistentId.db").build()
        val peer=Peer(initial)
        var store=ViewModelStore()
        lateinit var model:AssistantViewModel
        lateinit var flow:MutableStateFlow<AssistantState>
        val device=DeviceSnapshot("install-loopback-${persistentId ?: UUID.randomUUID()}","Loopback","受控安装",31,"12","armeabi-v7a",10,peer.endpoint,1,true,"f".repeat(64))
        init { recreate(attachOnCreate) }
        @Suppress("UNCHECKED_CAST") fun recreate(connect:Boolean=true) {
            if(::model.isInitialized){onMain{store.clear()};store=ViewModelStore()}
            // Swap only while constructing a separate model. Production DAO/files remain untouched.
            val field=QuietApplication::class.java.getDeclaredField("database\$delegate").apply{isAccessible=true}
            val original=field.get(app)
            onMain {
                try {field.set(app,lazyOf(db));model=AssistantViewModel(app);store.put("installation-test",model)}
                finally {field.set(app,original)}
            }
            await{model.state.value.ready}
            flow=AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as MutableStateFlow<AssistantState>}
            if(connect)attach()
        }
        fun attach() {
            val client=AdbClient()
            client.connect(peer.endpoint,AdbIdentity(KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair())){}
            val inspected=client.inspect(peer.endpoint);assertEquals(device.api,inspected.api);assertEquals(device.user,inspected.user)
            AssistantViewModel::class.java.getDeclaredField("client").apply{isAccessible=true}.set(model,client)
            onMain{flow.value=flow.value.copy(device=device,connectionStatus=ConnectionStatus.Connected,installRead=false,installation=null,installPlan=null,error=null)}
        }
        fun task(action:()->Unit) {
            onMain(action)
            val job=AssistantViewModel::class.java.getDeclaredField("operation").let{it.isAccessible=true;it.get(model) as? kotlinx.coroutines.Job}
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(45000){job?.join()} }
            assertFalse(model.state.value.busy)
            assertTrue(db.assistantDao().tasks().none{it.state in setOf("PREPARING","READING","RUNNING","SENT")})
        }
        fun prepare(apk:ApkArtifact=next) {
            onMain{flow.value=flow.value.copy(artifact=apk,artifactPurpose=InstallPurpose.QUIET_TV,installPlan=null)}
            task{model.prepareInstall()}
            assertNull(model.state.value.error);assertEquals(InstallPurpose.QUIET_TV,model.state.value.installPlan!!.purpose)
        }
        fun install(){task{model.installPrepared()}}
        fun read(){task{model.readInstallation()}}
        override fun close(){onMain{store.clear()};peer.close();db.close()}
    }
    @Test fun firstInstallUpgradeAndRecreatedModelKeepIndependentResultsWithoutHomeWrites() {
        Harness().use { h ->
            h.prepare(old);h.install()
            assertNull(h.model.state.value.error)
            assertEquals(257L,h.model.state.value.installation!!.versionCode)
            assertEquals(HomeStep.Configure,h.model.state.value.homeStep());assertFalse(h.model.state.value.setup!!.complete)
            assertEquals(LaunchStatus.VERIFIED,h.model.state.value.installation!!.launch)
            val first = h.model.state.value.installation!!
            assertEquals("COMPLETED",h.db.assistantDao().task(first.taskId)!!.state)
            assertEquals("COMPLETED",h.db.assistantDao().task(first.launchTaskId)!!.state)
            assertEquals(1,h.peer.opens.get())
            h.prepare();assertEquals(257L,h.model.state.value.installPlan!!.existing!!.versionCode);h.install()
            assertEquals(274L,h.model.state.value.installation!!.versionCode)
            val receipt=h.model.state.value.installation!!
            assertTrue(receipt.taskId>0);assertEquals("COMPLETED",h.db.assistantDao().task(receipt.taskId)!!.state)
            h.recreate();assertNull(h.model.state.value.installation);h.read()
            assertEquals(274L,h.model.state.value.installation!!.versionCode)
            assertEquals(2,h.peer.installs.get());assertEquals(1,h.peer.opens.get());assertEquals(0,h.peer.homeWrites.get())
            assertFalse(h.model.state.value.setup!!.configured)
        }
    }
    @Test fun localUpgradeRequiresConfirmationAndReconcilesWithoutResending() {
        Harness(old).use { h ->
            h.read()
            val initial = QuietTvUpdate(h.device, QuietTvUpdatePhase.CheckFailed, old.versionName)
            onMain { h.flow.value = h.flow.value.copy(quietTvUpdate = initial) }
            fun select(apk: ApkArtifact) {
                val source = File(app.filesDir, "mobile_updates").apply { mkdirs() }
                val copy = File(source, "qa-quiettv-update-${UUID.randomUUID()}.apk")
                File(apk.path).copyTo(copy)
                val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".apkfiles", copy)
                val selection = h.model.apkSelection(InstallPurpose.QUIET_TV)
                h.task { h.model.prepareQuietTvUpdateApk(uri, apk.name, selection) }
            }
            select(old)
            assertEquals(QuietTvUpdatePhase.InvalidApk, h.model.state.value.quietTvUpdate?.phase)
            assertEquals(0, h.peer.installs.get())
            select(next)
            assertEquals(h.model.state.value.error, QuietTvUpdatePhase.Ready, h.model.state.value.quietTvUpdate?.phase)
            assertEquals(0, h.peer.installs.get())
            h.peer.mode = Mode.CUT_READBACK
            h.task { h.model.installPrepared(updateOnly = true) }
            assertEquals(1, h.peer.installs.get())
            assertEquals(QuietTvUpdatePhase.Pending, h.model.state.value.quietTvUpdate?.phase)
            h.peer.mode = Mode.NORMAL
            h.attach()
            h.task { h.model.reconcileQuietTvUpdate() }
            assertEquals(QuietTvUpdatePhase.Complete, h.model.state.value.quietTvUpdate?.phase)
            assertEquals(next.versionName, h.model.state.value.quietTvUpdate?.version)
            assertEquals(next.versionName, h.model.state.value.installation?.versionName)
            assertEquals(1, h.peer.installs.get())
            assertEquals(0, h.peer.opens.get())
            assertEquals(0, h.peer.homeWrites.get())
        }
    }

    @Test fun damagedTransferNeverReachesPackageInstallerAndRecheckDoesNotRetry() {
        Harness(old).use{h ->
            h.prepare();h.peer.mode=Mode.CORRUPT_TRANSFER;h.install()
            assertEquals(0,h.peer.installs.get());assertTrue(h.model.state.value.records.any{it.kind=="INSTALL_APK" && it.state=="UNKNOWN"})
            h.peer.mode=Mode.NORMAL;h.attach();h.read()
            assertTrue(h.db.assistantDao().pendingDesktopWrites(h.device.key,10).isEmpty())
            assertEquals(257L,h.model.state.value.installation!!.versionCode);assertEquals(0,h.peer.installs.get())
        }
    }
    @Test fun uploadInstallAndReadbackInterruptionsReconcileFromLedgerWithoutReplay() {
        for(mode in listOf(Mode.CUT_UPLOAD,Mode.CUT_INSTALL,Mode.CUT_READBACK))Harness(old).use { h ->
            h.prepare();h.peer.mode=mode;h.install()
            val writes=h.peer.installs.get();assertEquals(if(mode==Mode.CUT_UPLOAD)0 else 1,writes)
            assertTrue(h.db.assistantDao().pendingDesktopWrites(h.device.key,10).isNotEmpty())
            h.peer.mode=Mode.NORMAL;h.recreate();h.read()
            assertNull(h.model.state.value.error)
            assertEquals(if(writes==0)257L else 274L,h.model.state.value.installation!!.versionCode)
            assertEquals(writes,h.peer.installs.get());assertTrue(h.db.assistantDao().pendingDesktopWrites(h.device.key,10).isEmpty())
        }
    }
    @Test fun installerSuccessWithWrongActualArchiveNeverCreatesRequestedSuccess() {
        Harness().use{h ->
            h.prepare();h.peer.mode=Mode.WRONG_READBACK;h.install()
            assertNull(h.model.state.value.installation)
            assertTrue(h.model.state.value.records.any{it.kind=="INSTALL_APK" && it.state=="UNKNOWN"})
            assertEquals(1,h.peer.installs.get())
        }
    }
    @Test fun openRejectionKeepsInstallationAndUnknownOpenCanBeReadWithoutReplay() {
        Harness().use{h ->
            h.prepare();h.peer.mode=Mode.OPEN_REJECTED;h.install()
            val receipt = h.model.state.value.installation!!
            assertEquals(LaunchStatus.REFUSED,receipt.launch)
            assertEquals("COMPLETED",h.db.assistantDao().task(receipt.taskId)!!.state)
            assertNotNull(h.model.state.value.device);assertEquals(1,h.peer.installs.get())
            h.peer.mode=Mode.NORMAL;h.peer.showForeground=false;h.task{h.model.openQuietTv()}
            assertNotNull(h.db.assistantDao().item("installation:${h.device.key}"))
            val count=h.peer.opens.get();assertEquals(2,count)
            h.recreate();h.peer.showForeground=true;h.read()
            assertEquals(LaunchStatus.VERIFIED,h.model.state.value.installation!!.launch)
            assertEquals(count,h.peer.opens.get());assertEquals(1,h.peer.installs.get())
            assertTrue(h.db.assistantDao().pendingDesktopWrites(h.device.key,10).isEmpty())
        }
    }
    @Test fun userChangeBeforeWriteAndWrongPublisherCannotInstall() {
        Harness().use { h ->
            h.prepare();h.peer.currentUser=0;h.install()
            assertEquals(0,h.peer.installs.get());assertEquals(0,h.peer.uploads.get())
            h.peer.currentUser=10;h.attach()
            val wrong=ApkInspector(app).inspect(File(app.applicationInfo.sourceDir),31)
            onMain{h.flow.value=h.flow.value.copy(artifact=wrong,artifactPurpose=InstallPurpose.QUIET_TV)}
            h.task{h.model.prepareInstall()}
            assertNull(h.model.state.value.installPlan);assertNotNull(h.model.state.value.device)
            assertEquals(0,h.peer.installs.get());assertEquals(0,h.peer.uploads.get())
        }
    }
    @Test fun externallyRemovedPackageRevokesOldOpenResultWithoutSendingStartOrInstall() {
        Harness(next).use { h ->
            h.read();assertNotNull(h.model.state.value.installation)
            h.peer.installed=null;h.task{h.model.openQuietTv()}
            assertNull(h.model.state.value.installation);assertNotNull(h.model.state.value.device)
            assertEquals(0,h.peer.opens.get());assertEquals(0,h.peer.installs.get())
        }
    }
    @Test fun userChangeDuringApkRecheckStopsOpeningBeforeAnyWriteIsMarked() {
        Harness(next).use { h ->
            h.read();h.peer.changeUserAfterPackageRead=true;h.task{h.model.openQuietTv()}
            assertEquals(0,h.peer.opens.get());assertEquals(0,h.peer.installs.get())
            assertTrue(h.db.assistantDao().tasks().filter{it.kind=="OPEN_QUIETTV"}.all{!it.sent && it.state=="FAILED"})
        }
    }
    @Test fun packageRecheckAfterReconnectDoesNotReuseOldForegroundClaim() {
        Harness(next).use { h ->
            h.read();h.task{h.model.openQuietTv()}
            assertEquals(LaunchStatus.VERIFIED,h.model.state.value.installation!!.launch)
            h.peer.showForeground=false;h.recreate();h.read()
            assertEquals("Reading an APK cannot prove its current foreground",LaunchStatus.NOT_REQUESTED,h.model.state.value.installation!!.launch)
            assertEquals(274L,h.model.state.value.installation!!.versionCode)
            assertEquals(1,h.peer.opens.get());assertEquals(0,h.peer.installs.get())
        }
    }
    @Test fun unconfirmedForegroundKeepsTransportForReadOnlyReconciliation() {
        Harness(next).use { h ->
            h.read();h.peer.showForeground=false;h.task{h.model.openQuietTv()}
            assertNotNull("Successful foreground reads must not close a healthy connection",h.model.state.value.device)
            assertEquals(LaunchStatus.UNCONFIRMED,h.model.state.value.installation!!.launch)
            assertEquals("UNKNOWN",h.db.assistantDao().pendingDesktopWrites(h.device.key,10).single().state)
            h.peer.showForeground=true;h.read()
            assertEquals(LaunchStatus.VERIFIED,h.model.state.value.installation!!.launch)
            assertTrue(h.db.assistantDao().pendingDesktopWrites(h.device.key,10).isEmpty())
            assertEquals(1,h.peer.opens.get());assertEquals(0,h.peer.installs.get())
        }
    }
    internal fun restartStage() {
        val args=InstrumentationRegistry.getArguments()
        val id=requireNotNull(args.getString("quietInstallRecoveryId")).also{require(it.matches(Regex("[a-f0-9-]{36}")))}
        val phase=requireNotNull(args.getString("quietInstallPhase"));require(phase in setOf("persist","verify"))
        Harness(if(phase=="persist")null else next,persistentId=id,attachOnCreate=false).use { h ->
            val dao=h.db.assistantDao()
            assertNull(h.model.state.value.device);assertNull(h.model.state.value.installation)
            assertEquals(0,h.peer.installs.get())
            if(phase=="persist") {
                assertTrue(dao.tasks().isEmpty());h.attach();h.prepare(old);h.install()
                assertEquals(257L,h.model.state.value.installation!!.versionCode)
                h.prepare();h.peer.mode=Mode.CUT_INSTALL;h.install()
                assertEquals(2,h.peer.installs.get());assertEquals(1,dao.pendingDesktopWrites(h.device.key,10).size)
                assertEquals(257L,InstallationReceipt.parse(dao.item("installation:${h.device.key}")!!.json).versionCode)
                dao.saveItem(SavedItem().apply{key="restart-test";kind="TEST";json=android.os.Process.myPid().toString()})
            } else {
                assertNotEquals(dao.item("restart-test")!!.json,android.os.Process.myPid().toString())
                assertEquals(1,dao.pendingDesktopWrites(h.device.key,10).size)
                assertEquals(257L,InstallationReceipt.parse(dao.item("installation:${h.device.key}")!!.json).versionCode)
                h.attach();h.read()
                assertEquals(274L,h.model.state.value.installation!!.versionCode)
                assertTrue(dao.pendingDesktopWrites(h.device.key,10).isEmpty());assertFalse(h.model.state.value.setup!!.complete)
                assertEquals(0,h.peer.installs.get());assertEquals(0,h.peer.uploads.get());assertEquals(0,h.peer.opens.get())
            }
        }
    }

    private inner class Peer(@Volatile var installed:ApkArtifact?):AutoCloseable {
        private val listener=ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
        val endpoint=Endpoint("127.0.0.1",listener.localPort)
        val installs=AtomicInteger();val opens=AtomicInteger();val homeWrites=AtomicInteger();val uploads=AtomicInteger()
        @Volatile var mode=Mode.NORMAL
        @Volatile var currentUser=10
        @Volatile var showForeground=true
        @Volatile var changeUserAfterPackageRead=false
        @Volatile private var socket:Socket?=null
        private var staged=byteArrayOf();private var cutNextPackage=false
        private val executor=Executors.newSingleThreadExecutor()
        private val server=executor.submit {
            try {while(!listener.isClosed)listener.accept().use { s ->
                socket=s;s.soTimeout=15000;s.tcpNoDelay=true
                val input=s.getInputStream();val output=s.getOutputStream()
                try {
                    assertEquals(AdbPacket.CNXN,AdbPacket.readFrom(input).command)
                    AdbPacket(AdbPacket.CNXN,0x01000000,65536).writeTo(output)
                    while(!s.isClosed) {
                        val open=AdbPacket.readFrom(input);if(open.command==AdbPacket.CLSE)continue
                        assertEquals(AdbPacket.OPEN,open.command)
                        val command=open.payload.toString(Charsets.UTF_8).trimEnd('\u0000')
                        AdbPacket(AdbPacket.OKAY,99,open.arg0).writeTo(output)
                        fun reply(bytes:ByteArray) {AdbPacket(AdbPacket.WRTE,99,open.arg0,bytes).writeTo(output);assertEquals(AdbPacket.OKAY,AdbPacket.readFrom(input).command)}
                        if(command=="sync:") {
                            val bytes=ByteArrayOutputStream()
                            var request="";var path="";var parsed=0
                            while(true) {
                                val packet=AdbPacket.readFrom(input);assertEquals(AdbPacket.WRTE,packet.command)
                                bytes.write(packet.payload)
                                if(mode==Mode.CUT_UPLOAD && bytes.size()>128){s.close();break}
                                AdbPacket(AdbPacket.OKAY,99,open.arg0).writeTo(output)
                                val all=bytes.toByteArray();var done=false
                                while(all.size-parsed>=8) {
                                    val id=all.copyOfRange(parsed,parsed+4).toString(Charsets.US_ASCII)
                                    val n=ByteBuffer.wrap(all,parsed+4,4).order(ByteOrder.LITTLE_ENDIAN).int
                                    if(id=="DONE"){parsed+=8;done=true;break}
                                    check(n in 0..65536);if(all.size-parsed<8+n)break
                                    if(request.isEmpty()){request=id;path=all.copyOfRange(parsed+8,parsed+8+n).toString(Charsets.UTF_8)}
                                    parsed+=8+n
                                }
                                if(request=="RECV" || done)break
                            }
                            if(s.isClosed)break
                            if(request=="SEND") {
                                uploads.incrementAndGet();val all=bytes.toByteArray();val data=ByteArrayOutputStream();var i=8+path.toByteArray().size
                                while(i+8<=all.size){val id=all.copyOfRange(i,i+4).toString(Charsets.US_ASCII);val n=ByteBuffer.wrap(all,i+4,4).order(ByteOrder.LITTLE_ENDIAN).int;i+=8;if(id=="DONE")break;assertEquals("DATA",id);data.write(all,i,n);i+=n}
                                staged=data.toByteArray();reply(header("OKAY",0))
                            } else {
                                assertEquals("RECV",request)
                                val payload=if(path.startsWith("/data/local/tmp/quiet-mobile-"))staged.copyOf().also{if(mode==Mode.CORRUPT_TRANSFER)it[128]=(it[128].toInt() xor 1).toByte()} else File(requireNotNull(installed).path).readBytes()
                                var i=0;while(i<payload.size){val n=minOf(49152,payload.size-i);reply(header("DATA",n)+payload.copyOfRange(i,i+n));i+=n};reply(header("DONE",0))
                            }
                            assertEquals(AdbPacket.CLSE,AdbPacket.readFrom(input).command);AdbPacket(AdbPacket.CLSE,99,open.arg0).writeTo(output);continue
                        }
                        val marker=Regex("QT[a-f0-9]{32}").find(command)?.value
                        if(cutNextPackage && command.contains("pm list packages")){cutNextPackage=false;s.close();break}
                        val answer=when {
                            command=="shell:am get-current-user" -> currentUser.toString()
                            command=="shell:getprop ro.product.cpu.abilist" -> "armeabi-v7a"
                            command.startsWith("shell:getprop ") -> when(command.substringAfter("shell:getprop ")) {
                                "ro.product.manufacturer"->"Loopback";"ro.product.model"->"Controlled install";"ro.build.version.sdk"->"31"
                                "ro.build.version.release"->"12";"ro.product.cpu.abi"->"armeabi-v7a";"ro.build.fingerprint"->"fixture/build/installation"
                                "ro.serialno"->"installation-fixture-serial";else->error("Unexpected fixture property")
                            }
                            command.contains("pm list packages -u --user 10") -> if(installed?.packageName==command.substringAfter("--user 10 ").substringBefore(' '))"package:home.quiet.tv" else ""
                            command.contains("dumpsys package home.quiet.tv") -> requireNotNull(installed).let{
                                if(changeUserAfterPackageRead)currentUser=0
                                "Package [home.quiet.tv] (fixture):\n versionCode=${it.versionCode}\n versionName=${it.versionName}\n pkgFlags=[ HAS_CODE ]\n User 10: installed=true stopped=false enabled=0"}
                            command.contains("pm path home.quiet.tv") -> "package:/data/app/quiet-fixture/base.apk"
                            command.contains("sha256sum ") -> "${installed!!.sha256}  /data/app/quiet-fixture/base.apk"
                            command.contains("df -k /data") -> "/dev/data 8388608 1048576 7340032 /data"
                            command.contains("resolve-activity") -> "No activity found"
                            command.contains("home.quiet.tv.CONFIGURE_HOME_GUARD --ei user 10 --ez inspect true") -> "Broadcast completed: result=0"
                            command.contains("set-home-activity") -> {homeWrites.incrementAndGet();error("No HOME writes permitted")}
                            command.contains("test -d /data/local/tmp") -> ""
                            command.contains("pm install -r --user 10") -> {
                                installs.incrementAndGet();check(staged.contentEquals(File(if(staged.size==old.bytes.toInt())old.path else next.path).readBytes()))
                                installed=if(mode==Mode.WRONG_READBACK)old else if(staged.size==old.bytes.toInt())old else next
                                if(mode==Mode.CUT_INSTALL){s.close();break}
                                cutNextPackage=mode==Mode.CUT_READBACK;"Success"
                            }
                            command.contains("am start -W --user 10") -> {opens.incrementAndGet();if(mode==Mode.OPEN_REJECTED)"Error: Activity class does not exist" else "Status: ok"}
                            command=="shell:dumpsys activity activities" -> if(showForeground)"topResumedActivity=ActivityRecord{x u10 home.quiet.tv/.HomeActivity}" else "mResumedActivity: null"
                            else -> error("Unexpected controlled request: $command")
                        }
                        reply((answer+(if(marker==null)"\n" else "\n$marker:0\n")).toByteArray());AdbPacket(AdbPacket.CLSE,99,open.arg0).writeTo(output)
                    }
                } catch(_:EOFException){} catch(_:SocketException) { /* client cancellation/reset ends this connection */ }
            }} catch(e:SocketException){if(!listener.isClosed)throw e}
        }
        override fun close(){socket?.close();listener.close();try{server.get(10,TimeUnit.SECONDS)}finally{executor.shutdownNow()}}
    }
    private fun header(id:String,n:Int)=id.toByteArray(Charsets.US_ASCII)+ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()
}
