package home.quiet.mobile.adb

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class AdbMultiplexerTest {
    @Test fun waitingVideoLeavesControlResponsiveAndClosingWakesReaders() {
        val inbound = LinkedBlockingQueue<AdbPacket>()
        val wrote = CountDownLatch(1)
        val mux = AdbMultiplexer(5, 4096, { packet ->
            when (packet.command) {
                AdbPacket.OPEN -> inbound.put(AdbPacket(AdbPacket.OKAY, packet.arg0 + 10, packet.arg0))
                AdbPacket.WRTE -> {
                    assertEquals(7, packet.arg0)
                    inbound.put(AdbPacket(AdbPacket.OKAY, packet.arg1, packet.arg0))
                    wrote.countDown()
                }
            }
        }, {
            val next = inbound.take()
            if (next.command == 0) throw IOException("closed")
            next
        })
        val workers = Executors.newFixedThreadPool(2)
        try {
            val process = mux.open("process")
            val video = mux.open("video")
            val controls = mux.open("controls")
            val processEnd = workers.submit<Boolean> { runCatching { process.input.read() }.isFailure }
            inbound.put(AdbPacket(AdbPacket.WRTE, 16, 6, byteArrayOf(42)))
            controls.output.write(9)
            assertTrue(wrote.await(1, TimeUnit.SECONDS))
            assertEquals(42, video.input.read())
            val videoEnd = workers.submit<Boolean> { runCatching { video.input.read() }.isFailure }
            mux.finish()
            assertTrue(processEnd.get(1, TimeUnit.SECONDS))
            assertTrue(videoEnd.get(1, TimeUnit.SECONDS))
            assertTrue(runCatching { mux.open("after-close") }.isFailure)
        } finally {
            mux.finish()
            inbound.offer(AdbPacket(0,0,0))
            workers.shutdownNow()
        }
    }
}
