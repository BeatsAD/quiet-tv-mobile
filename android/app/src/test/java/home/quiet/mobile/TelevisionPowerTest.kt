package home.quiet.mobile

import home.quiet.mobile.adb.NetworkWake
import home.quiet.mobile.adb.ScreenPower
import home.quiet.mobile.personal.TvBridgeClient
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TelevisionPowerTest {
    @Test fun primaryWakefulnessTakesPriorityOverIndividualDisplays() {
        assertEquals(ScreenPower.Awake, ScreenPower.parse("  mWakefulness=Awake\nDisplay Power: state=OFF"))
        assertEquals(ScreenPower.Asleep, ScreenPower.parse("  mWakefulness=Dozing"))
        assertEquals(ScreenPower.Unknown, ScreenPower.parse("mWakefulness=Dreaming\nDisplay Power: state=ON"))
        assertEquals(ScreenPower.Asleep, ScreenPower.parse("Display Power: state=OFF"))
        assertEquals(ScreenPower.Unknown, ScreenPower.parse("Permission Denial"))
    }

    @Test fun wakePacketIsSixBroadcastBytesAndSixteenCopiesOfSelectedAddress() {
        val mac = "02:10:ab:00:ba:fe"
        val bytes = NetworkWake.packet(mac)
        assertEquals(102, bytes.size)
        assertTrue(bytes.take(6).all { it.toInt() == -1 })
        val address = byteArrayOf(2, 16, 0xab.toByte(), 0, 0xba.toByte(), 0xfe.toByte())
        repeat(16) { i -> assertArrayEquals(address, bytes.copyOfRange(6 + i * 6, 12 + i * 6)) }
        for (invalid in listOf("", "ff:ff:ff:ff:ff:ff", "00:00:00:00:00:00", "02:00:00:00:00:00")) {
            assertFalse(NetworkWake.validMac(invalid))
        }
    }

    @Test fun localReceiverGetsChineseTextAndIndependentSleepSettings() {
        val requests = CopyOnWriteArrayList<JSONObject>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/settings") { exchange ->
            exchange.use {
                requests.add(JSONObject(it.requestBody.bufferedReader(Charsets.UTF_8).readText()))
                val reply = """{"requestStatus":"committed","operation":{"message":"已保存"}}""".toByteArray()
                it.sendResponseHeaders(200, reply.size.toLong())
                it.responseBody.write(reply)
            }
        }
        server.start()
        try {
            val port = server.address.port
            val session = TvBridgeSession("fixture", 0, "home.quiet.tv", 10000, 1,
                "127.0.0.1", port, "test", "http://127.0.0.1:$port")
            val client = TvBridgeClient(session)
            val frame = TvBridgeFrame("", "generation", "overall", 7, JSONObject(),
                JSONObject().put("power", "power-revision"), JSONObject())
            val edits = listOf("clipboard" to "客厅 你好📺", "sleepMinutes" to 15,
                "dailySleepMinute" to 1320, "sleepMinutes" to 0, "dailySleepMinute" to -1)
            edits.forEach { (field, value) -> client.apply(frame, "power", field, value) }
            assertEquals(edits, requests.map { it.getString("field") to it.get("value") })
            assertEquals((8..12).toList(), requests.map { it.getInt("sequence") })
            assertTrue(requests.all { it.getString("revision") == "power-revision" && it.getString("domain") == "power" })
        } finally { server.stop(0) }
    }
}
