package home.quiet.mobile

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import home.quiet.mobile.adb.AdbClient
import home.quiet.mobile.adb.AdbIdentity
import home.quiet.mobile.adb.AdbPacket
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.personal.TvBridgeClient
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.TvBridgeState
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.ui.Personal211Hub
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.io.IOException
import java.security.KeyPairGenerator
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class DesktopScenePhoneTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun categoriesUseTheirOwnSceneAndConfirmedWritesDoNotWaitForFullReload() {
        SceneService().use { server ->
            val model = ViewModelProvider(ui.activity)[AssistantViewModel::class.java]
            val device = DeviceSnapshot("desktop-fixture", "test", "预览测试", 31, "12", "arm64-v8a", 0,
                Endpoint("127.0.0.1", server.port), 1, true)
            val session = TvBridgeSession(device.key, 0, "home.quiet.tv", 10001, 10489, "127.0.0.1",
                server.port, "a".repeat(64), "http://127.0.0.1:${server.port}", useAdbTunnel = true)
            val frame = server.frame()
            @Suppress("UNCHECKED_CAST")
            val state = AssistantViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
                .get(model) as MutableStateFlow<AssistantState>
            val client = AssistantViewModel::class.java.getDeclaredField("tvBridgeClient").apply { isAccessible = true }
            val before = state.value
            val page = mutableStateOf("personal")
            try {
                ui.activityRule.scenario.onActivity { activity ->
                    client.set(model, TvBridgeClient(session) { server.adb })
                    state.value = before.copy(device = device, tvBridge = TvBridgeState(status = "CONNECTED", session = session, frame = frame))
                    activity.setContent {
                        val current by model.state.collectAsState()
                        AssistantTheme(false) {
                            Personal211Hub(page.value, current, model, { page.value = it }, { page.value = "personal" }, {})
                        }
                    }
                }

                ui.onNodeWithContentDescription("首屏预览").assertIsDisplayed()
                ui.onNodeWithText("问候语与头像").assertExists()
                ui.onNodeWithContentDescription("显示秒数").assertIsNotEnabled()
                ui.onNodeWithText("顶部内容预览").assertDoesNotExist()
                ui.onNodeWithText("壁纸").performClick()
                ui.onNodeWithText("顶部内容预览").assertExists()
                ui.onNodeWithText("全局玻璃效果").assertExists()
                ui.onNodeWithText("第二屏").performClick()
                ui.onNodeWithContentDescription("第二屏预览").assertIsDisplayed()
                ui.onNodeWithContentDescription("首屏预览").assertDoesNotExist()
                ui.onAllNodesWithText("第二屏测试应用").assertCountEquals(2)
                ui.onNodeWithText("屏保").performClick()
                val saver = ui.onNodeWithContentDescription("屏保预览").assertIsDisplayed()
                ui.waitUntil(5000) { "/api/resources/movie-wall/synced-poster" in server.paths }
                ui.waitUntil(5000) {
                    val image = saver.captureToImage().asAndroidBitmap()
                    Color.red(image.getPixel(image.width / 2, image.height / 2)) > 170
                }
                assertTrue(server.writes.isEmpty())
                ui.onNodeWithText("首屏").performClick()
                ui.onNodeWithContentDescription("首屏预览").assertIsDisplayed()

                ui.runOnUiThread {
                    model.bridgeAdjust("appearance", "homeBrightness", 40)
                    model.bridgeAdjust("appearance", "homeBrightness", 55)
                    model.bridgeAdjust("appearance", "homeBrightness", 70)
                }
                ui.waitUntil(5000) {
                    val bridge = state.value.tvBridge
                    bridge.frame?.int("appearance", "homeBrightness") == 70 &&
                        !bridge.syncing && bridge.pendingAdjustments.isEmpty()
                }
                assertEquals(listOf(40, 70), server.writes.toList())
                assertTrue("ordinary adjustments should use the write receipt", "/api/bootstrap" !in server.paths)
                ui.onNodeWithText("屏保").performClick()
                ui.onNodeWithText("屏保声音").assertDoesNotExist()
                ui.onNodeWithText("电影海报来源").performScrollTo().performClick()
                ui.onNodeWithText("媒体服务器").assertIsDisplayed()
                ui.onNodeWithText("Plex").assertExists()
                ui.onNodeWithText("NAS 共享文件夹（SMB）").assertExists()
                ui.onNodeWithText("媒体服务器").performClick()
                ui.onNodeWithText("测试片库").performScrollTo().performClick()
                ui.waitUntil(5000) { "movieWall:syncLibrary:test-library" in server.settingsWrites }
                ui.waitUntil(5000) { !state.value.tvBridge.syncing }

                ui.runOnUiThread { page.value = "personal" }
                ui.onNodeWithText("屏保内容").performScrollTo().performClick()
                ui.onNodeWithText("自定义").performScrollTo().performClick()
                ui.waitUntil(5000) { state.value.tvBridge.frame?.str("screensaver", "saverContent") == "custom" }
                ui.onNodeWithText("电影海报来源").assertDoesNotExist()
                ui.onNodeWithText("屏保素材").performScrollTo().performClick()
                ui.onNodeWithText("已有静态素材").assertIsDisplayed().performClick()
                ui.waitUntil(5000) { state.value.tvBridge.frame?.str("screensaver", "saverMedia") == "existing-image" }
                assertTrue("screensaver:saverMedia:existing-image" in server.settingsWrites)
                assertTrue("screensaver asset selection should preserve the desktop wallpaper",
                    state.value.tvBridge.frame?.str("wallpaper", "wallpaper") == "saved-wall")

            } finally {
                ui.runOnUiThread { client.set(model, null); state.value = before }
            }
        }
    }

    private class SceneService : AutoCloseable {
        val paths = CopyOnWriteArrayList<String>()
        val writes = CopyOnWriteArrayList<Int>()
        val settingsWrites = CopyOnWriteArrayList<String>()
        private val listener = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = listener.localPort
        private val background = jpeg(Color.rgb(20, 55, 110))
        private val poster = jpeg(Color.rgb(224, 47, 32))
        private val worker = thread(name = "desktop-preview-fixture", isDaemon = true) {
            try {
                listener.accept().use(::serveTunnel)
            } catch (_: IOException) {
                // Closing the test client ends the tunnel.
            }
        }
        val adb = AdbClient().apply {
            val identity = AdbIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())
            connect(Endpoint("127.0.0.1", port), identity) {}
        }

        private fun serveTunnel(socket: Socket) {
            socket.tcpNoDelay = true
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            assertEquals(AdbPacket.CNXN, AdbPacket.readFrom(input).command)
            AdbPacket(AdbPacket.CNXN, 0x01000000, 4096).writeTo(output)
            while (!socket.isClosed) {
                val stream = AdbPacket.readFrom(input)
                if (stream.command == AdbPacket.CLSE) continue
                assertEquals(AdbPacket.OPEN, stream.command)
                assertEquals("tcp:$port", stream.payload.toString(Charsets.UTF_8).trimEnd('\u0000'))
                val local = stream.arg0
                val remote = 20
                AdbPacket(AdbPacket.OKAY, remote, local).writeTo(output)
                val packet = AdbPacket.readFrom(input)
                assertEquals(AdbPacket.WRTE, packet.command)
                AdbPacket(AdbPacket.OKAY, remote, local).writeTo(output)
                AdbPacket(AdbPacket.WRTE, remote, local, request(packet.payload)).writeTo(output)
                assertEquals(AdbPacket.OKAY, AdbPacket.readFrom(input).command)
                AdbPacket(AdbPacket.CLSE, remote, local).writeTo(output)
            }
        }

        private val appearance = JSONObject().put("homeApps", true).put("secondHideHomeApps", true)
            .put("secondNames", true).put("secondBlur", 0).put("secondBrightness", 80)
            .put("homeBrightness", 100).put("showTime", false).put("showSeconds", true).put("showDate", false)
            .put("topShelf", false)
        private val screensaver = JSONObject().put("saverContent", "movie-wall").put("saverClock", false).put("idle", 1)
        private val wall = JSONObject().put("provider", "feiniu").put("connected", true).put("revision", "poster-1")
            .put("ids", JSONArray(listOf("synced-poster"))).put("sources", JSONObject().put("feiniu", JSONObject()
                .put("address", "http://test-service").put("libraries", JSONArray().put(JSONObject()
                    .put("id", "test-library").put("name", "测试片库")))))
        private var sequence = 0L

        private fun rawFrame(): JSONObject {
            val domains = JSONObject().put("appearance", JSONObject(appearance.toString()))
                .put("wallpaper", JSONObject().put("wallpaper", "saved-wall").put("wallMode", "fixed"))
                .put("dock", JSONObject().put("dockApps", JSONArray(listOf("app.pinned")))
                    .put("gridOrder", JSONArray(listOf("app.second", "app.pinned"))).put("globalGlass", true))
                .put("screensaver", JSONObject(screensaver.toString()))
                .put("movieWall", JSONObject().put("movieWall", wall))
                .put("greeting", JSONObject().put("showGreeting", false))
            val apps = JSONArray().put(JSONObject().put("id", "app.pinned").put("name", "首屏测试应用"))
                .put(JSONObject().put("id", "app.second").put("name", "第二屏测试应用"))
            val fields = JSONObject().put("secondBlur", JSONObject()).put("idle", JSONObject())
                .put("showGreeting", JSONObject()).put("showTime", JSONObject()).put("showSeconds", JSONObject()).put("topShelf", JSONObject())
                .put("globalGlass", JSONObject())
                .put("saverSound", JSONObject().put("disabledReason", "选择视频屏保后可开启"))
                .put("saverContent", JSONObject().put("options", JSONArray()
                    .put(JSONObject().put("value", "movie-wall").put("title", "影视墙"))
                    .put(JSONObject().put("value", "custom").put("title", "自定义"))))
            val metadata = JSONObject().put("homeApps", apps).put("fields", fields).put("wallpapers", JSONArray()
                .put(JSONObject().put("id", "existing-image").put("name", "已有静态素材").put("kind", "image")))
            val revisions = JSONObject().put("appearance", "appearance-$sequence")
                .put("screensaver", "screensaver-$sequence").put("movieWall", "movieWall-$sequence")
            return JSONObject().put("protocolVersion", 2).put("generation", "fixture-generation")
                .put("lastSequence", sequence).put("revision", "cursor-$sequence").put("domains", domains)
                .put("revisions", revisions).put("metadata", metadata)
        }

        fun frame(): TvBridgeFrame = TvBridgeFrame.parse(rawFrame().toString())

        private fun request(payload: ByteArray): ByteArray {
            val reader = payload.inputStream().bufferedReader(Charsets.UTF_8)
            val start = reader.readLine().split(' ')
            val path = start[1].substringBefore('?')
            paths.add(path)
            var length = 0
            while (true) {
                val header = reader.readLine()?.takeIf(String::isNotEmpty) ?: break
                if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
            }
            return when (path) {
                "/wallpaper/saved-wall" -> reply("200 OK", "image/jpeg", background)
                "/api/resources/movie-wall/synced-poster" -> reply("200 OK", "image/jpeg", poster)
                "/api/state" -> reply("204 No Content", "application/json", ByteArray(0))
                "/api/bootstrap" -> reply("200 OK", "application/json", rawFrame().toString().toByteArray())
                "/api/settings" -> {
                    val chars = CharArray(length)
                    var used = 0
                    while (used < length) {
                        val size = reader.read(chars, used, length - used)
                        check(size >= 0)
                        used += size
                    }
                    val request = JSONObject(String(chars))
                    val domain = request.getString("domain")
                    val field = request.getString("field")
                    val value = request.get("value")
                    sequence = request.getLong("sequence")
                    settingsWrites.add("$domain:$field:$value")
                    val committed = when (domain) {
                        "appearance" -> appearance.put(field, (value as Int).also(writes::add))
                        "screensaver" -> screensaver.put(field, value)
                        "movieWall" -> JSONObject().put("movieWall", wall)
                        else -> error("Unexpected fixture write $domain")
                    }
                    val receipt = JSONObject().put("generation", "fixture-generation").put("requestStatus", "completed")
                        .put("sequence", sequence).put("lastSequence", sequence).put("committedDomain", domain)
                        .put("committedRevision", "$domain-$sequence").put("committedState", committed)
                    reply("200 OK", "application/json", receipt.toString().toByteArray())
                }
                else -> reply("404 Not Found", "text/plain", ByteArray(0))
            }
        }

        private fun reply(status: String, type: String, body: ByteArray): ByteArray =
            "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body

        override fun close() { adb.close(); listener.close(); worker.join(1000) }

        private fun jpeg(color: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
                bitmap.recycle()
                output.toByteArray()
            }
        }
    }
}
