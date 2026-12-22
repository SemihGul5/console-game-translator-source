package com.abrebostudio.consolegametranslator

import kotlin.test.*

class IconSmoothingTest {
    @Test fun anEnlargedIconHasSmoothEdgesNotSteps() {
        // A white bar on black, 4 × 2: three times larger, the edge between them is a ramp.
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val icon = intArrayOf(black, black, white, white, black, black, white, white)
        val big = enlargeSmooth(icon, 4, 2, 3)
        assertEquals(12 * 6, big.size)
        val row = (0 until 12).map { big[2 * 12 + it] and 0xff }
        assertEquals(0, row.first())
        assertEquals(255, row.last())
        // Between the two colours there are greys, not a jump from black to white.
        assertTrue(row.any { it in 40..215 }, row.toString())
        assertTrue(row.zipWithNext().all { (a, b) -> b >= a - 20 }, row.toString())
        assertTrue(big.all { (it ushr 24) == 0xFF })
    }
}
