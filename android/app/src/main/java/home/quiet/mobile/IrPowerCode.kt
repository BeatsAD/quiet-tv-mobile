package home.quiet.mobile

/** Discrete ON commands only. Durations alternate between carrier-on and silence, in microseconds. */
internal enum class IrPowerCode(val label: String, val hz: Int) {
    Sony("索尼", 40000), Samsung("三星", 38000), LG("LG", 38000);

    fun pattern(): IntArray {
        val pulses = mutableListOf<Int>()
        fun bit(mark: Int, space: Int) { pulses.add(mark); pulses.add(space) }
        when (this) {
            Sony -> {
                val frame = (1 shl 7) or 46
                repeat(3) { index ->
                    val start = pulses.size
                    bit(2400, 600)
                    repeat(12) { bit(if (frame and (1 shl it) == 0) 600 else 1200, 600) }
                    if (index < 2) pulses[pulses.lastIndex] += 45000 - pulses.subList(start, pulses.size).sum()
                }
            }
            Samsung -> {
                bit(4480, 4480)
                for (i in 31 downTo 0) bit(560, if ((0xE0E09966L shr i) and 1L == 1L) 1680 else 560)
                pulses.add(560)
            }
            LG -> {
                bit(9000, 4500)
                for (byte in listOf(4, 251, 196, 59)) repeat(8) { bit(560, if (byte and (1 shl it) != 0) 1690 else 560) }
                pulses.add(560)
            }
        }
        return pulses.toIntArray()
    }
}
