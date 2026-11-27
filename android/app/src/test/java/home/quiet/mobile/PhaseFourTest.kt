package home.quiet.mobile

import home.quiet.mobile.mirror.*
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.nio.ByteBuffer

class PhaseFourTest {
    @Test fun inputUsesDisplayedSizeAndReleasesPointerAtEdge() {
        val data = ByteBuffer.wrap(MirrorWire.touch(1,1f,0.5f,FrameSize(1280,720)))
        assertEquals(32, data.remaining())
        assertEquals(2, data.get().toInt())
        assertEquals(1, data.get().toInt())
        assertEquals(0L, data.long)
        assertEquals(1279, data.int)
        assertEquals(360, data.int)
        assertEquals(1280, data.short.toInt())
        assertEquals(720, data.short.toInt())
        assertEquals(0, data.short.toInt())
        assertEquals(0L, data.long)
    }
    @Test fun boundedPacketsPreserveFrameAndTimestampFlags() {
        fun frame(flags: Long, length: Int) = DataInputStream(ByteBuffer.allocate(13).putLong(flags).putInt(length).put(1).array().inputStream())
        val key = MirrorWire.packet(frame((1L shl 62) or 123,1))
        assertTrue(key.key)
        assertFalse(key.config)
        assertEquals(123L,key.pts)
        assertTrue(MirrorWire.packet(frame(Long.MIN_VALUE,1)).config)
        assertTrue(runCatching { MirrorWire.packet(frame(0,Int.MAX_VALUE)) }.isFailure)
        val (sps,pps) = MirrorWire.parameterSets(byteArrayOf(0,0,1,103,42,0,0,0,1,104,9))
        assertArrayEquals(byteArrayOf(0,0,0,1,103,42),sps)
        assertArrayEquals(byteArrayOf(0,0,0,1,104,9),pps)
    }
    @Test fun discretePowerSignalsMatchThreeProtocols() {
        val sony = IrPowerCode.Sony.pattern()
        assertEquals(78,sony.size)
        assertEquals(45000,sony.take(26).sum())
        assertEquals(45000,sony.drop(26).take(26).sum())
        var word = 0
        repeat(12) { if(sony[2+it*2]==1200) word = word or (1 shl it) }
        assertEquals((1 shl 7) or 46,word)
        val lg = IrPowerCode.LG.pattern()
        val bytes = (0..3).map { byte -> (0..7).sumOf { i: Int -> if(lg[3 + 2*(8*byte+i)]==1690) 1 shl i else 0 } }
        assertEquals(listOf(4,251,196,59),bytes)
        val samsung = IrPowerCode.Samsung.pattern()
        val bits = (0..31).fold(0L) { v,i -> (v shl 1) or (if(samsung[3+2*i]==1680) 1 else 0) }
        assertEquals(0xE0E09966L,bits)
    }
}
