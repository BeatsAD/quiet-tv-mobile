package home.quiet.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.*
import home.quiet.mobile.apps.*
import home.quiet.mobile.rules.AppAction
import home.quiet.mobile.task.TaskExecution
import java.io.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.*
import org.junit.Test

/** Real archive verification over a fake ADB peer bound only to the phone's loopback. */
class AppManagementTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun disableAndRestorePreserveUserTenAndOriginalDefaultState() {
        val pkg = context.packageName
        val archiveHash = home.quiet.mobile.release.ApkInspector.sha256(File(context.applicationInfo.sourceDir))
        val remoteHash = AtomicReference(archiveHash)
        val enabled = AtomicInteger(0); val installed = AtomicBoolean(true); val savedBeforeSend = AtomicBoolean(false); val taskMarked = AtomicBoolean(false)
        val sent = mutableListOf<String>(); val changes = mutableListOf<AppChange>()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val executor = Executors.newSingleThreadExecutor()
            val future = executor.submit {
                listener.accept().use { socket ->
                    socket.soTimeout = 15000; socket.tcpNoDelay = true
                    val input = socket.getInputStream(); val output = socket.getOutputStream()
                    assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                    AdbPacket(AdbPacket.CNXN, 0x01000000, 65536).writeTo(output)
                    while (true) {
                        val open = try { AdbPacket.readFrom(input) } catch (_: EOFException) { break }
                        if (open.command == AdbPacket.CLSE) continue
                        assertEquals(AdbPacket.OPEN, open.command)
                        val service = open.payload.toString(Charsets.UTF_8).trimEnd('\u0000')
                        AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                        fun reply(bytes: ByteArray) {
                            AdbPacket(AdbPacket.WRTE, 99, open.arg0, bytes).writeTo(output)
                            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                        }
                        if (service == "sync:") {
                            val request = ByteArrayOutputStream()
                            while (true) {
                                val p = AdbPacket.readFrom(input); assertEquals(AdbPacket.WRTE, p.command)
                                request.write(p.payload); AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                                val b = request.toByteArray()
                                if (b.size >= 8 && b.size == 8 + ByteBuffer.wrap(b, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int) {
                                    assertEquals("RECV", b.copyOfRange(0, 4).toString(Charsets.US_ASCII))
                                    assertEquals("/data/app/qt-fixture/base.apk", b.copyOfRange(8, b.size).toString(Charsets.UTF_8)); break
                                }
                            }
                            File(context.applicationInfo.sourceDir).inputStream().use { file ->
                                val b = ByteArray(49152); while (true) { val n = file.read(b); if (n == -1) break; reply(header("DATA", n) + b.copyOf(n)) }
                            }
                            reply(header("DONE", 0))
                            assertEquals(AdbPacket.CLSE, AdbPacket.readFrom(input).command)
                            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                            continue
                        }
                        val marker = Regex("QT[a-f0-9]{32}").find(service)?.value
                        val answer = when {
                            service.startsWith("shell:( sha256sum ") -> "${remoteHash.get()}  /data/app/qt-fixture/base.apk"
                            service.startsWith("shell:( pm list packages -u --user 10 $pkg ") -> "package:$pkg"
                            service.startsWith("shell:( pm path $pkg ") -> "package:/data/app/qt-fixture/base.apk"
                            service.startsWith("shell:( dumpsys package $pkg ") -> """
                                Packages:
                                  Package [$pkg] (fixture):
                                    versionCode=${BuildConfig.VERSION_CODE} minSdk=26 targetSdk=37
                                    versionName=0.1.0
                                    pkgFlags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]
                                    User 10: installed=${installed.get()} stopped=false enabled=${enabled.get()}
                            """.trimIndent()
                            service.startsWith("shell:( settings --user 10 get secure ") -> "null"
                            service.startsWith("shell:( dumpsys device_policy ") -> "Current Device Policy Manager state:"
                            service == "shell:pm help" -> "enable --user USER\ndefault-state --user USER\ndisable-user --user USER\nuninstall --user USER\ninstall-existing --user USER"
                            service.startsWith("shell:( pm disable-user --user 10 $pkg ") -> {
                                assertTrue(savedBeforeSend.get()); assertTrue(taskMarked.get()); sent.add("disable-user:10"); enabled.set(3); "Package $pkg new state: disabled-user"
                            }
                            service.startsWith("shell:( pm default-state --user 10 $pkg ") -> {
                                assertTrue(taskMarked.get()); sent.add("default-state:10"); enabled.set(0); "Package $pkg new state: default"
                            }
                            service.startsWith("shell:( pm uninstall --user 10 $pkg ") -> {
                                assertTrue(taskMarked.get()); assertTrue(savedBeforeSend.get()); sent.add("uninstall:10"); installed.set(false); "Success"
                            }
                            else -> throw AssertionError("Unexpected loopback request: $service")
                        }
                        reply((answer + if (marker == null) "\n" else "\n$marker:0\n").toByteArray())
                        AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                    }
                }
            }
            try {
                val endpoint = Endpoint("127.0.0.1", listener.localPort)
                val device = DeviceSnapshot("phone-loopback-${java.util.UUID.randomUUID()}-user10", "Loopback", "Phone-only test", 34, "14", "arm64-v8a", 10, endpoint, System.currentTimeMillis(), true)
                AdbClient().use { client ->
                    val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                    client.connect(endpoint, AdbIdentity(key)) {}
                    val archives = home.quiet.mobile.release.InstalledApkReader(context)
                    val manager = ApplicationManager(context, archives = archives)
                    val initial = requireNotNull(manager.read(client, device, pkg) {})
                    manager.read(client, device, pkg) {}
                    assertEquals("Unchanged remote and local bytes reuse verified archive", 1, archives.pullCount)
                    val restarted = home.quiet.mobile.release.InstalledApkReader(context)
                    assertEquals(archiveHash, restarted.read(client, device, initial.state, {}).sha256)
                    assertEquals("A new reader re-verifies disk bytes without downloading again", 0, restarted.pullCount)
                    remoteHash.set("0".repeat(64))
                    try { manager.read(client, device, pkg) {}; fail("A changed TV hash cannot use cached identity") }
                    catch (_: IllegalArgumentException) { }
                    remoteHash.set(archiveHash)
                    FileOutputStream(requireNotNull(initial.archive).path, true).use { it.write(0) }
                    val refreshed = requireNotNull(manager.read(client, device, pkg) {})
                    assertEquals(3, archives.pullCount)
                    assertEquals(archiveHash, refreshed.archive?.sha256)
                    assertNotEquals(requireNotNull(initial.archive).path, refreshed.archive?.path)
                    assertEquals(0, initial.state.enabled); assertTrue(AppAction.DISABLE in initial.eligibility.allowed)
                    val controls = TaskExecution(EmptyCoroutineContext, 77) { _, _, _ -> taskMarked.set(true) }
                    val disabled = requireNotNull(manager.perform(client, device, initial, AppAction.DISABLE, null, controls) { change -> changes.add(change); if (change.status == "PLANNED") savedBeforeSend.set(true) })
                    assertEquals(3, disabled.state.enabled); assertEquals("APPLIED", changes.last().status)
                    val change = AppChange.parse(changes.last().json())
                    assertEquals(0, change.beforeEnabled); assertEquals(10, change.user)
                    taskMarked.set(false)
                    try {
                        manager.perform(client, device, disabled, AppAction.RESTORE_ENABLED, change.copy(user = 0), controls, changes::add)
                        fail("A different user's record cannot restore this package")
                    } catch (_: IllegalArgumentException) { }
                    assertFalse(taskMarked.get())
                    val restored = requireNotNull(manager.perform(client, device, disabled, AppAction.RESTORE_ENABLED, change, controls, changes::add))
                    assertEquals(0, restored.state.enabled); assertEquals("RESTORED", changes.last().status)
                    taskMarked.set(false); savedBeforeSend.set(false)
                    val removed = requireNotNull(manager.perform(client, device, restored, AppAction.UNINSTALL, null, controls) { saved ->
                        changes.add(saved)
                        if (saved.status == "PLANNED") {
                            val backup = requireNotNull(saved.backup)
                            assertTrue(File(backup.path).isFile)
                            assertEquals(home.quiet.mobile.release.ApkInspector.sha256(File(context.applicationInfo.sourceDir)), backup.sha256)
                            savedBeforeSend.set(true)
                        }
                    })
                    assertFalse(removed.state.installed); assertEquals("APPLIED", changes.last().status)
                    assertFalse(changes.last().expectedInstalled); assertNotNull(changes.last().backup)
                }
                future.get(10, TimeUnit.SECONDS)
                assertEquals(listOf("disable-user:10", "default-state:10", "uninstall:10"), sent)
            } finally { executor.shutdownNow() }
        }
    }
    private fun header(id: String, size: Int) = id.toByteArray(Charsets.US_ASCII) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(size).array()
}
