package com.abrebostudio.consolegametranslator

import kotlin.test.*
import kotlin.random.Random

class ScreenScanTest {
    private val w = ScreenScan.WIDTH
    private val h = ScreenScan.HEIGHT

    private fun frame(fill: Int = 40) = IntArray(w * h) { fill }

    /** Light letters on a dark panel: 2-pixel strokes in [x0, x1) × [y0, y1). */
    private fun text(luma: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, phase: Int = 0) {
        for (y in y0 until y1) for (x in x0 until x1) luma[y * w + x] = if (((x + phase) / 2) % 2 == 0) 230 else 30
    }

    @Test
    fun aDarkEmptyScreenNeedsNoOcr() {
        val scan = ScreenScan()
        assertTrue(scan.plan(ScreenScan.look(frame()), null, 0) is ScreenScan.Plan.NoText)
    }

    @Test
    fun textIsReadInItsBoxAndAStillFrameIsReused() {
        val scan = ScreenScan()
        val luma = frame()
        text(luma, 520, 280, 600, 340) // bottom right, like a map legend
        val first = scan.plan(ScreenScan.look(luma), null, 0)
        assertTrue(first is ScreenScan.Plan.Read)
        val region = (first as ScreenScan.Plan.Read).region
        assertTrue(region[0] > 0.7f && region[1] > 0.6f && region[2] * region[3] < 0.1f)
        scan.ocrDone(ScreenScan.look(luma), first, 0)
        // Same frame: the result is used again.
        assertTrue(scan.plan(ScreenScan.look(luma), null, 500) is ScreenScan.Plan.Reuse)
        // Still the same, but a real OCR every FORCE_MILLIS.
        assertTrue(scan.plan(ScreenScan.look(luma), null, 500 + ScreenScan.FORCE_MILLIS) is ScreenScan.Plan.Read)
        // The text changed: OCR again, over the same box.
        val changed = luma.copyOf().also { text(it, 520, 280, 600, 340, phase = 2) }
        scan.ocrDone(ScreenScan.look(luma), first, 4_000)
        val again = scan.plan(ScreenScan.look(changed), null, 4_200)
        assertTrue(again is ScreenScan.Plan.Read)
        assertEquals(region.toList(), (again as ScreenScan.Plan.Read).region.toList())
    }

    @Test
    fun textInsideTheUsersAreasIsTheirs() {
        val scan = ScreenScan()
        val luma = frame()
        text(luma, 520, 280, 600, 340)
        val owned = ScreenScan.owned(listOf(floatArrayOf(0.79f, 0.72f, 0.21f, 0.28f)))
        assertTrue(scan.plan(ScreenScan.look(luma), owned, 0) is ScreenScan.Plan.NoText)
    }

    @Test
    fun movingSceneryIsNoText() {
        val scan = ScreenScan()
        val random = Random(7)
        fun noise() = IntArray(w * h) { if (random.nextBoolean()) 220 else 20 }
        // The first look cannot tell: it reads.
        assertTrue(scan.plan(ScreenScan.look(noise()), null, 0) is ScreenScan.Plan.Read)
        // It moved once (text that changed moves once too); moving on, it is no text.
        assertTrue(scan.plan(ScreenScan.look(noise()), null, 700) is ScreenScan.Plan.Read)
        val later = (2..3).map { scan.plan(ScreenScan.look(noise()), null, it * 700L) }
        assertTrue(later.any { it is ScreenScan.Plan.NoText })
        // Still text on a moving background stays text.
        val withText = noise().also { text(it, 100, 100, 200, 140) }
        scan.plan(ScreenScan.look(withText), null, 2_800)
        val next = noise().also { text(it, 100, 100, 200, 140) }
        val plan = scan.plan(ScreenScan.look(next), null, 3_500)
        assertTrue(plan is ScreenScan.Plan.Read)
        val region = (plan as ScreenScan.Plan.Read).region
        assertTrue(region[0] < 0.17f && region[0] + region[2] > 0.3f)
    }

    @Test
    fun theCropStaysWhileTheTextStaysInside() {
        val scan = ScreenScan()
        val big = frame().also { text(it, 400, 200, 600, 340) }
        val first = scan.plan(ScreenScan.look(big), null, 0) as ScreenScan.Plan.Read
        val small = frame().also { text(it, 520, 280, 600, 340) }
        val second = scan.plan(ScreenScan.look(small), null, 700) as ScreenScan.Plan.Read
        assertEquals(first.region.toList(), second.region.toList())
    }

    @Test
    fun aBlinkingMarkerAwayFromTheTextIsStillTheSameFrame() {
        val scan = ScreenScan()
        val luma = frame().also { text(it, 520, 280, 600, 340) }
        val first = scan.plan(ScreenScan.look(luma), null, 0) as ScreenScan.Plan.Read
        scan.ocrDone(ScreenScan.look(luma), first, 0)
        val blink = luma.copyOf().also { for (y in 40 until 60) for (x in 40 until 60) it[y * w + x] = 200 }
        assertTrue(scan.plan(ScreenScan.look(blink), null, 400) is ScreenScan.Plan.Reuse)
    }
}
