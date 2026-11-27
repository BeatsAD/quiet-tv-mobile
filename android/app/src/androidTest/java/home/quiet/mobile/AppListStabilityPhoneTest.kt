package home.quiet.mobile

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.AdbClient
import home.quiet.mobile.adb.AdbIdentity
import home.quiet.mobile.adb.AdbPacket
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.data.AssistantDatabase
import home.quiet.mobile.task.AppListSnapshot
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.ConnectionStatus
import home.quiet.mobile.task.ListedApp
import home.quiet.mobile.ui.AppListScreen
import home.quiet.mobile.ui.AssistantTheme
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Production app list and error handling with a read-only loopback peer. */
class AppListStabilityPhoneTest {
    @get:Rule val ui = createComposeRule()

    @Test fun appReadFailureKeepsCachedRowsAndAllowsRefreshOnTheSameConnection() {
        val app = ApplicationProvider.getApplicationContext<QuietApplication>()
        val database = Room.inMemoryDatabaseBuilder(app, AssistantDatabase::class.java).build()
        val store = ViewModelStore()
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val endpoint = Endpoint("127.0.0.1", listener.localPort)
            val remote = executor.submit {
                listener.accept().use { socket ->
                    socket.soTimeout = 15_000
                    val input = socket.getInputStream()
                    val output = socket.getOutputStream()
                    assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
                    AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(output)
                    var packageReads = 0
                    try {
                        while (true) {
                            val open = AdbPacket.readFrom(input)
                            if (open.command == AdbPacket.CLSE) continue
                            assertEquals(AdbPacket.OPEN, open.command)
                            val command = open.payload.toString(Charsets.UTF_8).trimEnd('\u0000')
                            val reply = when {
                                command == "shell:am get-current-user" -> "0"
                                command == "shell:pm list packages -3 --user 0" ->
                                    if (packageReads++ == 0) "invalid response" else "package:test.reloaded"
                                command == "shell:pm list packages -s --user 0" -> ""
                                command.startsWith("shell:( if test -e ") ->
                                    requireNotNull(Regex("QT[a-f0-9]{32}").find(command)).value + ":1"
                                else -> error("Unexpected loopback command")
                            }
                            AdbPacket(AdbPacket.OKAY, 99, open.arg0).writeTo(output)
                            AdbPacket(AdbPacket.WRTE, 99, open.arg0, "$reply\n".toByteArray()).writeTo(output)
                            assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                            AdbPacket(AdbPacket.CLSE, 99, open.arg0).writeTo(output)
                        }
                    } catch (_: EOFException) {
                        assertEquals(2, packageReads)
                    }
                }
            }
            val adb = AdbClient()
            try {
                val identity = AdbIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())
                adb.connect(endpoint, identity) { error("No authorization expected") }
                lateinit var model: AssistantViewModel
                val delegate = QuietApplication::class.java.getDeclaredField("database\$delegate").apply { isAccessible = true }
                ui.runOnUiThread {
                    val original = delegate.get(app)
                    try {
                        delegate.set(app, lazyOf(database))
                        model = AssistantViewModel(app)
                        store.put("app-list-stability", model)
                    } finally {
                        delegate.set(app, original)
                    }
                }
                ui.waitUntil(10_000) { model.state.value.ready }
                val device = DeviceSnapshot("fixture-app-list", "Fixture", "受控电视", 31, "12", "arm64-v8a", 0, endpoint, 1, true)
                val previous = AppListSnapshot(device.key, device.user, 100, listOf(ListedApp("test.cached", false, "上次读取的应用")))
                @Suppress("UNCHECKED_CAST")
                val flow = AssistantViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                    .get(model) as MutableStateFlow<AssistantState>
                ui.runOnUiThread {
                    AssistantViewModel::class.java.getDeclaredField("client").apply { isAccessible = true }.set(model, adb)
                    flow.value = flow.value.copy(device = device, connectionStatus = ConnectionStatus.Connected, appListSnapshot = previous)
                }
                ui.setContent {
                    val state by model.state.collectAsState()
                    AssistantTheme(false) { AppListScreen(state, { model.readApps(refreshOutcomes = false) }, {}, {}, {}) }
                }
                ui.onNodeWithText("上次读取的应用").assertIsDisplayed()
                ui.onNodeWithContentDescription("读取应用列表").performClick()
                ui.waitUntil(10_000) { model.state.value.let { !it.busy && it.error != null } }
                assertSame(device, model.state.value.device)
                assertEquals(ConnectionStatus.Connected, model.state.value.connectionStatus)
                ui.onNodeWithText("上次读取的应用").assertIsDisplayed()
                ui.onNodeWithContentDescription("读取应用列表").performClick()
                ui.waitUntil(10_000) { model.state.value.let { !it.busy && it.appsRead } }
                assertSame(device, model.state.value.device)
                ui.onNodeWithText("test.reloaded").assertIsDisplayed()
                ui.onNodeWithText("上次读取的应用").assertDoesNotExist()
                val operation = AssistantViewModel::class.java.getDeclaredField("operation").apply { isAccessible = true }.get(model) as Job
                runBlocking { withTimeout(5_000) { operation.join() } }
            } finally {
                ui.runOnUiThread { store.clear() }
                adb.close()
                executor.shutdown()
                database.close()
            }
            remote.get(5, TimeUnit.SECONDS)
        }
    }
}
