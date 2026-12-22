package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.test.*

class ButtonGlyphsTest {
    /**
     * An icon as games draw it (Lies of P, GTA 6): a dark disc with a grey ring, the symbol in white,
     * [size] pixels, its edges smoothed (four samples a side).
     */
    private fun icon(size: Int, symbol: (Double, Double) -> Boolean): IntArray {
        val out = IntArray(size * size)
        val r = size / 2.0
        for (y in 0 until size) for (x in 0 until size) {
            var sum = 0.0
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val px = (x + (sx + .5) / 4) / size * 2 - 1
                val py = (y + (sy + .5) / 4) / size * 2 - 1
                val d = hypot(px, py)
                sum += when {
                    d > 1 -> 25.0
                    d > 0.86 -> 140.0
                    symbol(px, py) -> 215.0
                    else -> 40.0
                }
            }
            val v = (sum / 16).toInt()
            out[y * size + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return out
    }

    private fun segment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val t = (((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    private val stroke = 0.07
    private val shapes = mapOf<String, (Double, Double) -> Boolean>(
        ButtonGlyph.CROSS to { x, y -> min(segment(x, y, -.42, -.42, .42, .42), segment(x, y, .42, -.42, -.42, .42)) < stroke },
        ButtonGlyph.CIRCLE to { x, y -> abs(hypot(x, y) - .45) < stroke },
        ButtonGlyph.TRIANGLE to { x, y ->
            min(min(segment(x, y, 0.0, -.5, .52, .38), segment(x, y, .52, .38, -.52, .38)), segment(x, y, -.52, .38, 0.0, -.5)) < stroke
        },
        ButtonGlyph.SQUARE to { x, y -> abs(maxOf(abs(x), abs(y)) - .4) < stroke },
    )

    @Test fun theFourFaceButtonsAreRecognisedAtTheSizesTheAppCuts() {
        for ((glyph, shape) in shapes) for (size in listOf(22, 28, 40, 64)) {
            val r = glyphReading(icon(size, shape), size, size)
            assertEquals(glyph, r.glyph, "$glyph at $size: ${r.reason} a=${r.aspect} ${r.scores}\n${r.grid}")
        }
    }

    @Test fun anythingElseIsLeftAsAPicture() {
        val others = mapOf<String, (Double, Double) -> Boolean>(
            // Elden Ring's options button: two boxes side by side.
            "two boxes" to { x, y -> (abs(abs(x + .22) - .17) < .06 || abs(abs(x - .22) - .17) < .06) && abs(y) < .2 ||
                (abs(abs(y) - .2) < .06 && (abs(x + .22) < .17 || abs(x - .22) < .17)) },
            // A labelled button ("L"), an empty disc, a filled disc.
            "L" to { x, y -> (abs(x + .2) < .07 && abs(y) < .4) || (abs(y - .35) < .07 && x > -.27 && x < .3) },
            "empty" to { _, _ -> false },
            "filled" to { x, y -> hypot(x, y) < .6 },
        )
        for ((name, shape) in others) for (size in listOf(22, 40)) {
            assertNull(classifyButtonGlyph(icon(size, shape), size, size), "$name at $size")
        }
        assertNull(classifyButtonGlyph(IntArray(4), 2, 2))
    }

    /**
     * A d-pad as GTA 6 draws it: four arms around a dark middle, the lit one white, the others grey;
     * [ring]: inside a ring (the tip) or not (other games). [lit]: 0 up, 1 right, 2 down, 3 left, -1 none.
     */
    private fun dpad(size: Int, lit: Int, ring: Boolean): IntArray {
        val out = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            var sum = 0.0
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val px = (x + (sx + .5) / 4) / size * 2 - 1
                val py = (y + (sy + .5) / 4) / size * 2 - 1
                val d = hypot(px, py)
                // Arm k along its axis: from 0.28 to 0.8 out, 0.22 wide.
                val arm = listOf(-py, px, py, -px).indexOfFirst { along ->
                    val across = if (along == -py || along == py) px else py
                    along in .28..(if (ring) .8 else .98) && abs(across) < .11
                }
                sum += when {
                    ring && d > 1 -> 25.0
                    ring && d > .88 -> 200.0
                    arm >= 0 -> if (arm == lit) 235.0 else 120.0
                    else -> 35.0
                }
            }
            val v = (sum / 16).toInt()
            out[y * size + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return out
    }

    @Test fun aDpadAndItsLitArmAreRecognisedInARingOrNot() {
        val names = listOf(ButtonGlyph.DPAD_UP, ButtonGlyph.DPAD_RIGHT, ButtonGlyph.DPAD_DOWN, ButtonGlyph.DPAD_LEFT)
        for (ring in listOf(true, false)) for (size in listOf(18, 24, 40)) {
            for (lit in 0..3) assertEquals(names[lit], classifyButtonGlyph(dpad(size, lit, ring), size, size), "lit $lit ring $ring at $size")
            assertEquals(ButtonGlyph.DPAD, classifyButtonGlyph(dpad(size, -1, ring), size, size), "none lit, ring $ring at $size")
        }
        // A face button is never taken for a d-pad.
        for ((glyph, shape) in shapes) assertEquals(glyph, classifyButtonGlyph(icon(32, shape), 32, 32))
    }

    @Test fun eventsNameTheGlyphOfEachIconByItsPicture() {
        ButtonGlyphs.remember("png-cross", ButtonGlyph.CROSS)
        assertEquals(listOf(ButtonGlyph.CROSS, null), iconGlyphs(listOf("png-cross", "png-unknown")))
        assertNull(iconGlyphs(listOf("png-unknown")))
    }
}
