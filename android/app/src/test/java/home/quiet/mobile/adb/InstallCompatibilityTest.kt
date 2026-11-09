package home.quiet.mobile.adb

import java.io.EOFException
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class InstallCompatibilityTest {
    private val component="home.quiet.tv/.HomeActivity"
    private val path="/data/local/tmp/quiet-mobile-00000000-0000-0000-0000-000000000000.apk"
    @Test fun foregroundRequiresCurrentUserAndOneUnambiguousPackage() {
        for(field in listOf("mResumedActivity:","mFocusedActivity:","topResumedActivity=")) {
            val row="$field ActivityRecord{abc u10 home.quiet.tv/home.quiet.tv.SettingsActivity t3}"
            assertTrue(foregroundMatches(row,component,10,34))
            assertFalse(foregroundMatches(row,component,0,34))
            assertEquals(10,parseForegroundUser(row))
        }
        assertFalse(foregroundMatches("mResumedActivity: ActivityRecord{x u10 home.quiet.tv.evil/.Home}",component,10,34))
        assertFalse(foregroundMatches("mResumedActivity: ActivityRecord{x u10 home.quiet.tv/.Home}\nmFocusedActivity: ActivityRecord{y u10 vendor/.Home}",component,10,34))
        assertFalse(foregroundMatches("Hist #0: ActivityRecord{x u10 home.quiet.tv/.Home}",component,10,34))
    }
    @Test fun legacyForegroundWithoutUserIsAcceptedOnlyOnLegacySystem() {
        val row="mResumedActivity: ActivityRecord{abc home.quiet.tv/.HomeActivity}"
        assertTrue(foregroundMatches(row,component,0,14))
        assertFalse(foregroundMatches(row,component,0,17))
        assertFalse(foregroundMatches("mResumedActivity: null",component,0,14))
    }
    @Test fun legacyInstallRequiresExplicitSingleOwnerAndNeverUsesUnsupportedUserOption() {
        assertEquals(0,legacyOwner(14,""));assertEquals(0,legacyOwner(15,""))
        val users="Users:\n\tUserInfo{0:Owner:13}"
        assertEquals(0,legacyOwner(16,users))
        for(api in 16..20) {
            assertEquals("",installUserArguments(api,0,users))
            assertThrows(InstallUserUnavailableException::class.java){installUserArguments(api,10,users)}
            for(output in listOf("", "Error: list-users must be run as root", "$users\nUserInfo{10:Guest:0}","Users:\nUserInfo{10:Owner:0}"))
                assertThrows(InstallUserUnavailableException::class.java){installUserArguments(api,0,output)}
        }
        assertEquals("--user 10 ",installUserArguments(21,10))
    }
    @Test fun definiteInstallRejectionKeepsSpecificReason() {
        for(code in listOf("INSTALL_FAILED_INSUFFICIENT_STORAGE","INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES")) {
            peer(listOf({ command -> assertTrue(command.contains("pm install -r --user 10"));"Failure [$code]" })) { client ->
                val e=assertThrows(InstallRejectedException::class.java){client.installStagedApk(path,31,10)}
                assertEquals(code,e.code)
                assertTrue(e.message!!.contains(if(code.contains("STORAGE"))"空间不足" else "签名"))
            }
        }
    }
    @Test fun delayedForegroundUsesOneLaunchAndOnlyReadObservations() {
        var launches=0;var reads=0
        peer(listOf(
            { command -> assertTrue(command.contains("am start -W --user 10"));launches++;"Status: ok" },
            { command -> assertEquals("shell:dumpsys activity activities",command);reads++;"mResumedActivity: null" },
            { command -> assertEquals("shell:dumpsys activity activities",command);reads++;"topResumedActivity=ActivityRecord{x u10 home.quiet.tv/.HomeActivity}" }
        )) { it.startApplication(component,10,34) }
        assertEquals(1,launches);assertEquals(2,reads)
    }
    @Test fun unconfirmedForegroundNeverRepeatsLaunch() {
        val answers=mutableListOf<(String)->String>({ command -> assertTrue(command.contains("am start -W"));"Status: ok" })
        repeat(5){answers.add{command->assertEquals("shell:dumpsys activity activities",command);"mResumedActivity: ActivityRecord{x u0 vendor/.Home}"}}
        peer(answers){assertThrows(ForegroundUnconfirmedException::class.java){it.startApplication(component,0,31)}}
    }
    @Test fun rejectedOpenDoesNotPollOrBecomeInstallationFailure() {
        peer(listOf({ command -> assertTrue(command.contains("am start -W"));"Error: Activity class does not exist" })) {
            assertThrows(OpenRejectedException::class.java){it.startApplication(component,0,31)}
        }
    }
    @Test fun legacyFreeSpaceUsesKnownUnitsAndConservativeRoundedLowerBound() {
        val header="Filesystem Size Used Free Blksize\n"
        assertEquals(128L*1024*1024,legacyInstallSpace(header+"/data 1G 512M 128M 4096"))
        assertEquals(11L*1024*1024*1024/10,legacyInstallSpace(header+"/data 2.0G 0.8G 1.2G 4096"))
        assertEquals(0L,legacyInstallSpace(header+"/data 1.0G 1.0G 0.0M 4096"))
        for(row in listOf("/data 1G 512M 100Z 4096","/data 1G 512M 100 4096","/data 1G 512M 128M 0","/other 1G 512M 128M 4096","/data 1G 512M 128M 4096\n/data 1G 512M 128M 4096"))
            assertTrue(runCatching{legacyInstallSpace(header+row)}.isFailure)
    }
    @Test fun newerApiWithToolboxDfFallsBackToVerifiedLegacyOutput() {
        peer(listOf<(String)->String>({"Vendor"},{"ToolboxTV"},{"21"},{"5.0"},{"armeabi-v7a"},{"vendor/device/build"},{"serial"},{"10"},
            {command->assertTrue(command.contains("df -k /data"));"df: Unknown option -k"},
            {command->assertTrue(command.contains("df /data"));"Filesystem Size Used Free Blksize\n/data 2.0G 0.8G 1.2G 4096"})) {
            assertEquals(21,it.inspect(Endpoint("127.0.0.1",5555)).api)
            assertEquals(11L*1024*1024*1024/10,it.installSpace())
        }
    }
    @Test fun api14CanInspectInstallAndOpenWithoutAnyUserOptionOrHomeLookup() {
        val answers=listOf<(String)->String>(
            {"Vendor"},{"LegacyTV"},{"14"},{"4.0"},{"armeabi-v7a"},{"vendor/legacy/build"},{"legacy-serial"},
            {command->assertTrue(command.contains("pm list packages -u home.quiet.tv"));"package:home.quiet.tv"},
            {command->assertTrue(command.contains("dumpsys package home.quiet.tv"));"""
                Package [home.quiet.tv] (old):
                  versionCode=297
                  versionName=1.3.6
                  flags=[ HAS_CODE ]
                  stopped=false enabled=0
            """.trimIndent()},
            {command->assertTrue(command.contains("pm path home.quiet.tv"));"package:/data/app/home.quiet.tv-1.apk"},
            {command->assertTrue(command.contains("df /data"));assertFalse(command.contains("df -k"));"Filesystem Size Used Free Blksize\n/data 1G 512M 128M 4096"},
            {command->assertTrue(command.contains("pm install -r '"));assertFalse(command.contains("--user"));"Success"},
            {command->assertTrue(command.contains("am start -W -n"));assertFalse(command.contains("--user"));"Status: ok"},
            {"mResumedActivity: ActivityRecord{x home.quiet.tv/.HomeActivity}"}
        )
        peer(answers) { client ->
            val d=client.inspect(Endpoint("127.0.0.1",5555));assertEquals(14,d.api);assertEquals(0,d.user)
            assertTrue(client.packageState("home.quiet.tv",0)!!.installed)
            assertEquals(128L*1024*1024,client.installSpace())
            client.installStagedApk(path,14,0);client.startApplication(component,0,14)
        }
    }
    private fun peer(answers:List<(String)->String>,work:(AdbClient)->Unit) {
        ServerSocket(0).use { listener ->
            val executor=Executors.newSingleThreadExecutor()
            try {
                val server=executor.submit { listener.accept().use { socket ->
                    socket.soTimeout=5000
                    val input=socket.getInputStream();val output=socket.getOutputStream()
                    AdbPacket.readFrom(input);AdbPacket(AdbPacket.CNXN,0x01000000,4096).writeTo(output)
                    for(answer in answers) {
                        var open=AdbPacket.readFrom(input)
                        while(open.command==AdbPacket.CLSE)open=AdbPacket.readFrom(input)
                        assertEquals(AdbPacket.OPEN,open.command)
                        val command=open.payload.toString(Charsets.UTF_8).trimEnd('\u0000')
                        val marker=Regex("QT[a-f0-9]{32}").find(command)?.value
                        val text=answer(command)+(if(marker==null)"\n" else "\n$marker:0\n")
                        AdbPacket(AdbPacket.OKAY,99,open.arg0).writeTo(output)
                        AdbPacket(AdbPacket.WRTE,99,open.arg0,text.toByteArray()).writeTo(output)
                        assertEquals(AdbPacket.OKAY,AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CLSE,99,open.arg0).writeTo(output)
                    }
                    while(true)try { assertEquals(AdbPacket.CLSE,AdbPacket.readFrom(input).command) } catch(_:EOFException){break}
                } }
                AdbClient().use { client ->
                    client.connect(Endpoint("127.0.0.1",listener.localPort),AdbIdentity(KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair())){}
                    work(client)
                }
                server.get(10,TimeUnit.SECONDS)
            } finally {executor.shutdownNow()}
        }
    }
}
