package home.quiet.mobile

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.apps.AppChange
import home.quiet.mobile.data.*
import home.quiet.mobile.results.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** In-memory database and localhost ADB only; never targets any attached television. */
class AppOutcomeStoreTest {
    private fun database() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AssistantDatabase::class.java).build()
    private fun change(id: Long = 1, action: String = "DISABLE") = AppChange("fixture-$id", "outcome-fixture", 10, "fixture.app$id", 7,
        listOf("a".repeat(64)), action, 0, 3, true, action != "UNINSTALL", "fixture-rule", null, "APPLIED", id, id, "SYSTEM", "PACKAGE_STATE_AND_APK", "测试应用 $id")
    private fun save(dao: AssistantDao, c: AppChange) {
        dao.insertTask(TaskEntry().apply { id = c.taskId; kind = "PACKAGE_ACTION"; sent = true; writeOperation = true
            deviceKey = c.deviceKey; androidUser = c.user; target = c.pkg })
        dao.saveItem(SavedItem().apply { key = "app-change:${c.id}"; kind = "APP_CHANGE"; json = c.json(); updatedAt = c.createdAt })
    }

    @Test fun schemaTwoRoundTripsSourceAndOriginalIdentity() {
        val c = change(); assertEquals(c, AppChange.parse(c.json()))
        val j = JSONObject(c.json()); assertEquals(2, j.getInt("schema")); assertEquals("SYSTEM", j.getString("source"))
    }
    @Test fun legacyRecordsParseWithoutInventedSourceAndRawDataStaysUntouched() {
        val j = JSONObject(change().json()).put("schema", 1)
        j.remove("source"); j.remove("sourceEvidence"); j.remove("label")
        val raw = j.toString(); val parsed = AppChange.parse(raw)
        assertEquals("UNKNOWN", parsed.source); assertNull(parsed.label); assertEquals(7, parsed.version)
        assertEquals(raw, j.toString())
    }
    @Test fun dedicatedQueryReadsBeyondOneHundredAndReportsCorruption() {
        val db = database()
        try {
            val dao = db.assistantDao(); (1L..150L).forEach { save(dao, change(it)) }
            dao.saveItem(SavedItem().apply { key = "fixture-broken"; kind = "APP_CHANGE"; json = "{" })
            assertEquals(100, dao.items("APP_CHANGE").size)
            val all = AppOutcomeStore(dao).records()
            assertEquals(150, all.changes.size); assertEquals(1, all.incomplete); assertEquals(150L, all.changes.first().taskId)
        } finally { db.close() }
    }
    @Test fun cachePersistsForExactDeviceAndUserOnly() {
        val db = database()
        try {
            val store = AppOutcomeStore(db.assistantDao()); val c = change()
            val d = DeviceSnapshot(c.deviceKey, "qa", "fixture", 31, "12", "arm64-v8a", c.user, Endpoint("127.0.0.1", 5555), 1, true)
            val state = PackageState(c.pkg, true, true, 7, "1", 3, false, emptyList())
            val expected = store.observe(d, c, state, "SYSTEM")
            assertEquals(expected, AppOutcomeStore(db.assistantDao()).load(d.key, d.user))
            assertNull(store.load(d.key, 0)); assertNull(store.load("other-tv", d.user))
        } finally { db.close() }
    }
    @Test fun identityConflictPersistsUntilExplicitMatchAndLegacyCacheStaysUnknown() {
        val db=database()
        try {
            val store=AppOutcomeStore(db.assistantDao());val c=change()
            val d=DeviceSnapshot(c.deviceKey,"qa","fixture",31,"12","arm64-v8a",c.user,Endpoint("127.0.0.1",1),1,true)
            val state=PackageState(c.pkg,true,true,7,"1",3,false,emptyList())
            val conflict=store.observe(d,c,state,identity=AppOutcomeIdentity.MISMATCH)
            assertEquals(AppOutcomeIdentity.MISMATCH,store.load(d.key,d.user)!!.observations.single().identity)
            assertEquals(AppOutcomeIdentity.MISMATCH,store.observe(d,c,null).observations.single().identity)
            assertEquals(AppOutcomeIdentity.MATCH,store.observe(d,c,state,"SYSTEM",AppOutcomeIdentity.MATCH).observations.single().identity)
            val legacy=JSONObject(AppOutcomeStore.json(conflict)).put("schema",1)
            legacy.getJSONArray("observations").getJSONObject(0).remove("identity")
            assertEquals(AppOutcomeIdentity.UNKNOWN,AppOutcomeStore.parse(legacy.toString()).observations.single().identity)
        } finally { db.close() }
    }
    @Test fun refreshUsesOnlyFixedReadQueriesAndNeverUploadsHelperOrMutatesPackages() {
        val db = database(); val executor = Executors.newSingleThreadExecutor()
        try {
            val dao = db.assistantDao(); val removed = change(1, "UNINSTALL"); val disabled = change(2)
            save(dao, removed); save(dao, disabled)
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
                val requests = mutableListOf<String>()
                val future = executor.submit {
                    listener.accept().use { socket ->
                        socket.soTimeout = 5000; socket.tcpNoDelay = true
                        val input = socket.getInputStream(); val output = socket.getOutputStream()
                        assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                        AdbPacket(AdbPacket.CNXN, 0x01000000, 65536).writeTo(output)
                        while (true) {
                            val open = try { AdbPacket.readFrom(input) } catch (_: EOFException) { break }
                            if (open.command == AdbPacket.CLSE) continue
                            assertEquals(AdbPacket.OPEN, open.command)
                            val service = open.payload.toString(Charsets.UTF_8).trimEnd('\u0000'); requests.add(service)
                            val pkg = listOf(removed, disabled).firstOrNull { service.contains(it.pkg) }
                            val marker = Regex("QT[a-f0-9]{32}").find(service)?.value
                            val answer = when {
                                service == "shell:am get-current-user" -> "10"
                                pkg != null && service.startsWith("shell:( pm list packages -u --user 10 ${pkg.pkg} ") -> "package:${pkg.pkg}"
                                pkg != null && service.startsWith("shell:( pm path ${pkg.pkg} ") -> "package:/system/app/Fixture/base.apk"
                                pkg != null && service.startsWith("shell:( dumpsys package ${pkg.pkg} ") -> """
                                    Package [${pkg.pkg}] (fixture):
                                      versionCode=7
                                      versionName=1
                                      pkgFlags=[ SYSTEM HAS_CODE ]
                                      User 10: installed=${pkg.action != "UNINSTALL"} stopped=false enabled=3
                                """.trimIndent()
                                else -> throw AssertionError("Unexpected outcome request: $service")
                            }
                            AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                            AdbPacket(AdbPacket.WRTE, 99, open.arg0, (answer + if (marker == null) "\n" else "\n$marker:0\n").toByteArray()).writeTo(output)
                            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                        }
                    }
                }
                val endpoint = Endpoint("127.0.0.1", listener.localPort)
                val device = DeviceSnapshot(removed.deviceKey, "qa", "fixture", 31, "12", "arm64-v8a", 10, endpoint, 1, true)
                AdbClient().use { client ->
                    val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                    client.connect(endpoint, AdbIdentity(key)) {}
                    val store = AppOutcomeStore(dao)
                    store.observe(device,disabled,PackageState(disabled.pkg,true,true,7,"1",3,false,emptyList()),identity=AppOutcomeIdentity.MISMATCH)
                    val e = store.refresh(client, device) {}
                    val result = AppOutcomes.summarize(store.records().changes, dao.tasks(), device.key, 10, e)
                    assertEquals(listOf(removed.pkg), result.removedItems.map { it.pkg })
                    assertTrue(result.disabledItems.isEmpty());assertEquals(setOf(disabled.pkg),result.pendingPackages)
                    assertEquals(AppOutcomeIdentity.MISMATCH,e.observations.single { it.pkg==disabled.pkg }.identity)
                }
                future.get(5, TimeUnit.SECONDS)
                assertEquals(8, requests.size)
                assertTrue(requests.none { it.contains("sync:") || it.contains("package-query") || it.contains("uninstall") || it.contains("disable-user") })
            }
        } finally { executor.shutdownNow(); db.close() }
    }
}
