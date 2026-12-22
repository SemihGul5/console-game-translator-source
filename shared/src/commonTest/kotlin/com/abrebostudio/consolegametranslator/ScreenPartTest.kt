package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** A menu page of which only a part changed is read in that part alone ([ScreenPart], [ScreenScan]). */
class ScreenPartTest {
    private val w = ScreenScan.WIDTH
    private val h = ScreenScan.HEIGHT

    private fun text(luma: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, phase: Int = 0) {
        for (y in y0 until y1) for (x in x0 until x1) luma[y * w + x] = if (((x + phase) / 2) % 2 == 0) 230 else 30
    }

    private fun block(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextBlock {
        val box = OcrRect(left, top, right, bottom)
        return OcrTextBlock(text, box, listOf(OcrLine(text, box, arrayOf(OcrPoint(left, top), OcrPoint(right, top),
            OcrPoint(right, bottom), OcrPoint(left, bottom)), listOf(OcrElement(text, box, 1f)), 1f, 0f)))
    }

    /** A page with text all over: a list at the left, a card at the right. */
    private fun page(card: Int = 0) = IntArray(w * h) { 40 }.also {
        for (row in 0 until 6) text(it, 40, 40 + row * 50, 200, 60 + row * 50)
        text(it, 420, 120, 600, 180, phase = card)
        text(it, 420, 300, 600, 330)
    }

    private val blocks = listOf(floatArrayOf(0.06f, 0.1f, 0.32f, 0.9f), floatArrayOf(0.65f, 0.33f, 0.94f, 0.5f),
        floatArrayOf(0.65f, 0.83f, 0.94f, 0.92f))

    @Test fun aChangedCardIsReadAloneAndOnceMoreToConfirmIt() {
        val scan = ScreenScan()
        fun plan(luma: IntArray, now: Long) = ScreenScan.look(luma).let { it to scan.plan(it, null, now) }
        fun read(luma: IntArray, now: Long): ScreenScan.Plan.Read {
            val (look, plan) = plan(luma, now)
            return (plan as ScreenScan.Plan.Read).also { scan.ocrDone(look, it, now, blocks) }
        }
        assertNull(read(page(), 0).part)
        // The new page is looked at a second time at once, not only after FORCE_MILLIS; then it is reused.
        assertTrue(read(page(), 250).confirms)
        assertTrue(plan(page(), 500).second is ScreenScan.Plan.Reuse)
        // Another job's card: its box alone.
        val part = assertNotNull(read(page(card = 2), 750).part)
        assertTrue(part[0] > 0.5f && part[2] * part[3] < 0.3f, part.toList().toString())
        val again = read(page(card = 2), 900)
        assertTrue(again.confirms && again.part != null)
        assertTrue(plan(page(card = 2), 1_100).second is ScreenScan.Plan.Reuse)
        // Parts do not put off the read of the whole page.
        assertNull((plan(page(card = 2), 250 + ScreenScan.FORCE_MILLIS).second as ScreenScan.Plan.Read).part)
    }

    @Test fun inPlayNothingChanges() {
        val scan = ScreenScan()
        val owned = BooleanArray(ScreenScan.TILES)
        val look = ScreenScan.look(page())
        scan.ocrDone(look, scan.plan(look, owned, 0) as ScreenScan.Plan.Read, 0, blocks)
        assertTrue(scan.plan(ScreenScan.look(page()), owned, 250) is ScreenScan.Plan.Reuse)
        assertNull((scan.plan(ScreenScan.look(page(card = 2)), owned, 500) as ScreenScan.Plan.Read).part)
    }

    @Test fun thePartNeverCutsThroughAText() {
        val part = assertNotNull(ScreenPart.around(floatArrayOf(0.7f, 0.4f, 0.1f, 0.05f), blocks))
        assertTrue(part[0] < 0.65f && part[1] < 0.33f && part[0] + part[2] > 0.94f && part[1] + part[3] > 0.5f)
        assertTrue(part[0] > 0.32f)
        // Most of the page: read all of it.
        assertNull(ScreenPart.around(floatArrayOf(0.1f, 0.1f, 0.8f, 0.8f), blocks))
    }

    @Test fun theReadPartTakesItsPlaceAmongTheOldLines() {
        val last = OcrText("", listOf(block("RECENTER", 1100, 640, 1200, 660), block("Heists", 40, 40, 140, 60), block("No goods to sell", 700, 300, 900, 320)))
        val at = ScreenPart.pixels(floatArrayOf(0.5f, 0.375f, 0.25f, 0.125f), 1280, 720)
        assertEquals(listOf(640, 270, 320, 90), at.toList())
        val merged = ScreenPart.merged(last, OcrText("", listOf(block("Meet Brian", 60, 30, 200, 50))), at)
        assertEquals(listOf("Heists", "Meet Brian", "RECENTER"), merged.textBlocks.map { it.text })
        val line = merged.textBlocks[1].lines.single()
        assertEquals(OcrRect(700, 300, 840, 320), line.boundingBox)
        assertEquals(OcrRect(700, 300, 840, 320), line.elements.single().boundingBox)
        assertEquals(OcrPoint(840, 320), line.cornerPoints!![2])
    }
}
