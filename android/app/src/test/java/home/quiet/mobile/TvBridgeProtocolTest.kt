package home.quiet.mobile

import home.quiet.mobile.adb.AdbPacket
import home.quiet.mobile.adb.AdbStream
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import home.quiet.mobile.ui.DesktopPreviewScene
import home.quiet.mobile.ui.desktopPreviewScene
import home.quiet.mobile.ui.previewApps
import home.quiet.mobile.ui.previewWall
import home.quiet.mobile.ui.selectableDesktopMedia
import home.quiet.mobile.ui.desktopCategoriesFor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TvBridgeProtocolTest {
    @Test fun sessionParsesAdbProviderReplyAndDetectsTunnelFallback() {
        val token = "a1b2c3d4".repeat(8)
        val reply = JSONObject()
            .put("protocol", 1)
            .put("packageName", "home.quiet.tv")
            .put("uid", 10123)
            .put("versionCode", 10481L)
            .put("host", "192.168.0.50")
            .put("port", 8766)
            .put("token", token)
            .put("origin", "http://192.168.0.50:8766")

        val lan = TvBridgeSession.fromProviderReply("dev1", 0, reply, directHost = "192.168.0.50", remoteConnected = false)
        assertFalse(lan.useAdbTunnel)
        assertEquals("192.168.0.50:8766", lan.authority)
        assertEquals(token, lan.token)

        val natOrEmulator = TvBridgeSession.fromProviderReply("dev1", 0, reply, directHost = "192.168.0.103", remoteConnected = false)
        assertTrue(natOrEmulator.useAdbTunnel)

        val remote = TvBridgeSession.fromProviderReply("dev1", 0, reply, directHost = "192.168.0.50", remoteConnected = true)
        assertTrue(remote.useAdbTunnel)
    }

    @Test fun frameParses34DomainSnapshotAndMergesIncrementalDelta() {
        val initial = JSONObject()
            .put("protocolVersion", 2)
            .put("generation", "gen-1")
            .put("revision", "rev-1")
            .put("lastSequence", 3)
            .put("complete", true)
            .put("domains", JSONObject()
                .put("appearance", JSONObject().put("layout", "gallery").put("homeBlur", 20))
                .put("dock", JSONObject().put("dockApps", JSONArray(listOf("app.a", "app.b"))))
                .put("child", JSONObject().put("childEnabled", true)))
            .put("revisions", JSONObject().put("appearance", "r-a1").put("dock", "r-d1").put("child", "r-c1"))
            .put("metadata", JSONObject().put("wallpapers", JSONArray().put(JSONObject().put("id", "coast").put("name", "大苏尔海岸"))))

        val frame = TvBridgeFrame.parse(initial.toString())
        assertEquals("gallery", frame.str("appearance", "layout"))
        assertEquals(20, frame.int("appearance", "homeBlur"))
        assertEquals(listOf("app.a", "app.b"), frame.list("dock", "dockApps"))
        assertTrue(frame.bool("child", "childEnabled"))
        assertEquals(1, frame.wallpapers().size)

        val delta = JSONObject()
            .put("protocolVersion", 2)
            .put("generation", "gen-1")
            .put("revision", "rev-2")
            .put("lastSequence", 4)
            .put("complete", false)
            .put("domains", JSONObject().put("appearance", JSONObject().put("layout", "classic").put("homeBlur", 35)))
            .put("revisions", JSONObject().put("appearance", "r-a2").put("dock", "r-d1").put("child", "r-c1"))

        val merged = frame.mergeDelta(delta)
        assertEquals("rev-2", merged.revision)
        assertEquals("classic", merged.str("appearance", "layout"))
        assertEquals(35, merged.int("appearance", "homeBlur"))
        assertEquals(listOf("app.a", "app.b"), merged.list("dock", "dockApps"))
        assertTrue(merged.bool("child", "childEnabled"))
    }

    @Test fun receivedAndSourceFilesUseTelevisionKeysAndKeepFoldersFirst() {
        fun item(name: String, size: Int, time: Int, folder: Boolean = false) =
            JSONObject().put("name", name).put("bytes", size).put("created", time).put("directory", folder)
        val entries = JSONArray(listOf(item("B", 1, 30), item("A", 90, 2), item("Z", 0, 0, true)))
        val files = JSONObject().put("sourceFiles", entries).put("receivedFiles", entries)
        val frame = TvBridgeFrame("", "", "", 0, JSONObject().put("files", files), JSONObject(), JSONObject())
        fun names(key: String, order: String) = home.quiet.mobile.ui.sortedBridgeFiles(frame, key, order)
            .map { it.getString("name") }
        assertEquals(listOf("Z", "A", "B"), names("sourceFiles", "大小"))
        assertEquals(listOf("Z", "B", "A"), names("receivedFiles", "时间"))
        assertTrue(names("missing", "名称").isEmpty())
    }

    @Test fun wallpaperRotationWritesSecondsWithExpectedIntervalAndMediaType() {
        val wallpaper = JSONObject().put("wallMode", "rotation").put("rotationSeconds", 300)
            .put("wallVideo", true)
        val options = JSONArray().put(JSONObject().put("value", 10).put("title", "10 秒"))
        val fields = JSONObject().put("rotationSeconds", JSONObject().put("options", options))
        val frame = TvBridgeFrame("", "", "", 0, JSONObject().put("wallpaper", wallpaper),
            JSONObject(), JSONObject().put("fields", fields))

        val request = frame.wallpaperIntervalValue("rotationSeconds", 10) as JSONObject
        assertEquals(10, request.getInt("seconds"))
        assertEquals(300, request.getInt("expectedSeconds"))
        assertTrue(request.getBoolean("video"))
        assertEquals(11, (frame.wallpaperIntervalValue("rotationSeconds", 11) as JSONObject).getInt("seconds"))
        assertNull(frame.wallpaperIntervalValue("rotationSeconds", 2))

        fields.getJSONObject("rotationSeconds").put("disabledReason", "不可调整")
        assertEquals("不可调整", frame.fieldDisabledReason("rotationSeconds"))
        assertNull(frame.wallpaperIntervalValue("rotationSeconds", 10))

        fields.put("rotation", JSONObject().put("options", options))
        assertEquals(10, frame.wallpaperIntervalValue("rotation", 10))
        wallpaper.put("wallMode", "fixed")
        assertNull(frame.wallpaperIntervalValue("rotation", 10))
    }

    @Test fun confirmedWriteUpdatesOnlyItsDomainAndPreservesThePollingCursor() {
        val domains = JSONObject().put("appearance", JSONObject().put("homeBlur", 5))
            .put("audio", JSONObject().put("volume", 12))
        val revisions = JSONObject().put("appearance", "app-1").put("audio", "audio-1")
        val frame = TvBridgeFrame("", "generation", "cursor", 3, domains, revisions, JSONObject())
        val receipt = JSONObject().put("generation", frame.generation).put("requestStatus", "completed")
            .put("sequence", 4).put("lastSequence", 4).put("committedDomain", "appearance")
            .put("committedRevision", "app-2").put("committedState", JSONObject().put("homeBlur", 35))
        val next = requireNotNull(frame.mergeCommit("appearance", receipt))
        assertEquals("cursor", next.revision)
        assertEquals(4L, next.lastSequence)
        assertEquals("app-2", next.domainRevision("appearance"))
        assertEquals(35, next.int("appearance", "homeBlur"))
        assertEquals(12, next.int("audio", "volume"))
        assertEquals(5, frame.int("appearance", "homeBlur"))
        assertNull(next.mergeCommit("appearance", receipt))
        assertNull(frame.mergeCommit("audio", receipt))
        assertNull(frame.mergeCommit("appearance", receipt.put("generation", "different")))
    }

    @Test fun sceneChoiceKeepsDockGridAndTelevisionPosterCatalogSeparate() {
        val domains = JSONObject()
            .put("appearance", JSONObject().put("homeApps", true).put("secondHideHomeApps", true))
            .put("dock", JSONObject().put("dockApps", JSONArray(listOf("pinned")))
                .put("gridOrder", JSONArray(listOf("third", "second", "pinned", "missing"))))
            .put("movieWall", JSONObject().put("movieWall", JSONObject().put("revision", "poster-rev")
                .put("ids", JSONArray((1..25).map { "poster-$it" }))))
        val metadata = JSONObject().put("homeApps", JSONArray(listOf("pinned", "second", "third").map {
            JSONObject().put("id", it)
        }))
        val frame = TvBridgeFrame("", "generation", "cursor", 0, domains, JSONObject(), metadata)
        assertEquals(DesktopPreviewScene.Home, desktopPreviewScene("home"))
        assertEquals(DesktopPreviewScene.Second, desktopPreviewScene("second"))
        assertEquals(DesktopPreviewScene.Saver, desktopPreviewScene("saver"))
        assertEquals(listOf("pinned"), frame.previewApps(false).map { it.optString("id") })
        assertEquals(listOf("third", "second"), frame.previewApps(true).map { it.optString("id") })
        assertEquals(8 to 3, frame.previewWall(true).grid())
        assertEquals("poster-25", frame.previewWall(true).ids.last())
        assertEquals("poster-rev", frame.previewWall(true).revision)
    }

    @Test fun desktopTabsAndMaterialLibrariesRespectTelevisionCapabilities() {
        val pictures = JSONArray()
        listOf("default" to "color", "daily" to "daily", "yosemite-valley" to "image",
            "user-picture" to "image", "user-video" to "video").forEach { (id, kind) ->
            pictures.put(JSONObject().put("id", id).put("kind", kind))
        }
        val frame = TvBridgeFrame("", "g", "r", 0,
            JSONObject().put("screensaver", JSONObject().put("saverBuiltinHidden", true)),
            JSONObject(), JSONObject().put("wallpapers", pictures)
                .put("fields", JSONObject().put("idle", JSONObject()).put("keySoundTheme", JSONObject())))
        fun ids(items: List<JSONObject>) = items.map { it.getString("id") }
        assertEquals(listOf("yosemite-valley", "user-picture"), ids(frame.selectableDesktopMedia(false, false)))
        assertEquals(listOf("user-picture"), ids(frame.selectableDesktopMedia(true, false)))
        assertEquals(listOf("user-video"), ids(frame.selectableDesktopMedia(true, true)))
        assertEquals(listOf("首屏", "壁纸", "菜单栏", "屏保", "操作反馈"), desktopCategoriesFor(frame).map { it.second })
    }

    @Test fun adbStreamIgnoresLargeBurstOfStaleCloseEchoesFromPreviousLargeStream() {
        val incoming = ArrayDeque<AdbPacket>().apply {
            repeat(90) { addLast(AdbPacket(AdbPacket.CLSE, 0, 1)) }
            addLast(AdbPacket(AdbPacket.WRTE, 7, 2, "ok".toByteArray()))
            addLast(AdbPacket(AdbPacket.CLSE, 7, 2))
        }
        val sent = mutableListOf<AdbPacket>()
        val stream = AdbStream(local = 2, remote = 7, maxPayload = 4096, send = { sent.add(it) }, receive = { incoming.removeFirst() })
        val text = stream.input.readBytes().toString(Charsets.UTF_8)
        assertEquals("ok", text)
        assertEquals(1, sent.count { it.command == AdbPacket.OKAY })
    }
}
