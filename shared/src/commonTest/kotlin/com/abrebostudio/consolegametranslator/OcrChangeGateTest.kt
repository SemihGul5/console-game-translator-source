package com.abrebostudio.consolegametranslator

import kotlin.test.*

class OcrChangeGateTest {
    private val dark = 0xff202020.toInt()
    private val white = 0xffffffff.toInt()

    /** 96x24 dark strip with a white "word" block at [left]..[left]+[width]. */
    private fun strip(left: Int = 10, width: Int = 30, noise: Int = 0): IntArray = IntArray(96 * 24) { i ->
        val x = i % 96
        val y = i / 96
        val inText = x in left until left + width && y in 6 until 18 && (x + y) % 3 != 0
        val base = if (inText) 0xf0 else 0x20
        val v = (base + if (noise != 0 && (i * 7919) % 5 == 0) noise else 0).coerceIn(0, 255)
        (0xff shl 24) or (v shl 16) or (v shl 8) or v
    }

    private fun sig(pixels: IntArray) = ocrFrameSignature(96, 24, pixels)

    @Test fun compressionNoiseOnTheSameSubtitleIsReusedButNotForever() {
        val gate = OcrChangeGate<String>()
        gate.remember(sig(strip()), 1_000, "Hello there.", empty = false)
        assertEquals("Hello there.", gate.reuse(sig(strip(noise = 3)), 1_100))
        assertEquals("Hello there.", gate.reuse(sig(strip(noise = -3)), 1_900))
        assertNull(gate.reuse(sig(strip(noise = 3)), 2_000))
    }

    @Test fun aNewOrShiftedLineIsAlwaysReadAgain() {
        val gate = OcrChangeGate<String>()
        gate.remember(sig(strip()), 1_000, "old", empty = false)
        assertNull(gate.reuse(sig(strip(left = 40)), 1_050))
        assertNull(gate.reuse(sig(strip(width = 42)), 1_050))
    }

    @Test fun oneChangedLetterSizedBlockIsAChange() {
        val gate = OcrChangeGate<String>()
        val pixels = strip()
        gate.remember(sig(pixels), 1_000, "old", empty = false)
        for (y in 8 until 14) for (x in 60 until 64) pixels[y * 96 + x] = white
        assertNull(gate.reuse(sig(pixels), 1_050))
    }

    @Test fun aSlowFadeAddsUpAgainstTheLastReadCrop() {
        val gate = OcrChangeGate<String>()
        fun faded(level: Int) = IntArray(96 * 24) { i ->
            val x = i % 96
            val v = if (x in 12 until 36) 0x20 + level else 0x20
            (0xff shl 24) or (v shl 16) or (v shl 8) or v
        }
        gate.remember(sig(faded(0)), 1_000, "", empty = true)
        // Each step alone is below the threshold, the sum is not.
        assertEquals("", gate.reuse(sig(faded(5)), 1_033))
        assertNull(gate.reuse(sig(faded(10)), 1_066))
    }

    @Test fun anEmptyAreaOverAMovingSceneIsReadAtMostFiveTimesASecond() {
        val gate = OcrChangeGate<String>()
        var t = 0L
        var frame = 0
        fun moving() = IntArray(96 * 24) { i -> val v = ((i + frame * 37) * 13) and 0xff; (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        var reads = 0
        while (t < 5_000) {
            frame++
            val s = sig(moving())
            if (gate.reuse(s, t) == null) { reads++; gate.remember(s, t, "", empty = true) }
            t += 100
        }
        // 2 s at the area's own 10 Hz, then 5 Hz.
        assertTrue(reads in 33..37, "reads=$reads")
        val stats = gate.takeStats()
        assertEquals(reads, stats.reads)
        assertTrue(stats.idle > 0)
    }

    @Test fun legacyExactRuleIsCountedForComparison() {
        val gate = OcrChangeGate<String>()
        val s = sig(strip())
        gate.remember(s, 1_000, "x", empty = false)
        gate.reuse(s, 1_100)
        gate.reuse(sig(strip(noise = 3)), 1_120)
        gate.reuse(s, 1_400)
        val stats = gate.takeStats()
        assertEquals(1, stats.legacyWouldSkip)
        assertEquals(3, stats.same)
    }

    @Test fun differentCropSizeIsNeverTheSamePicture() {
        val gate = OcrChangeGate<String>()
        gate.remember(ocrFrameSignature(96, 24, strip()), 1_000, "x", empty = false)
        assertNull(gate.reuse(ocrFrameSignature(48, 48, strip()), 1_010))
    }

    @Test fun heatOnlySlowsReadingFromModerateUp() {
        assertEquals(0L, ocrThermalFloorMillis(0))
        assertEquals(0L, ocrThermalFloorMillis(1))
        assertEquals(200L, ocrThermalFloorMillis(2))
        assertEquals(400L, ocrThermalFloorMillis(3))
        assertEquals(1_000L, ocrThermalFloorMillis(4))
        assertEquals(1_000L, ocrThermalFloorMillis(6))
    }

    @Test fun dialogueAreaSlowsOnlyWhenThePhoneIsReallyHot() {
        assertEquals(0L, ocrThermalFloorMillis(2, dialogue = true))
        assertEquals(200L, ocrThermalFloorMillis(3, dialogue = true))
        assertEquals(400L, ocrThermalFloorMillis(4, dialogue = true))
    }

    @Test fun dialogueGateIsNeverSlowedForBeingEmpty() {
        val gate = OcrChangeGate<String>(idleReadMillis = 0L)
        var frame = 0
        fun moving() = IntArray(96 * 24) { i -> val v = ((i + frame * 37) * 13) and 0xff; (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        var reads = 0
        var t = 0L
        while (t < 5_000) {
            frame++
            val s = sig(moving())
            if (gate.reuse(s, t) == null) { reads++; gate.remember(s, t, "", empty = true) }
            t += 100
        }
        // The idle gate above reads ~35 times here; the dialogue gate reads every changed frame.
        assertTrue(reads >= 45, "reads=$reads")
        assertEquals(0, gate.takeStats().idle)
    }

    @Test fun scheduleRespectsTheHeatFloor() {
        val schedule = OcrRegionSchedule()
        val settings = listOf(OcrRegionSettings(sampleRateHz = 10.0))
        schedule.sampled(listOf(0), 1_000)
        assertEquals(listOf(0), schedule.dueIndices(1_100, settings))
        assertEquals(emptyList<Int>(), schedule.dueIndices(1_100, settings) { 400L })
        assertEquals(300L, schedule.nextDelay(1_100, settings) { 400L })
        assertEquals(listOf(0), schedule.dueIndices(1_400, settings) { 400L })
    }

    @Test fun hotPhoneSlowsOtherAreasBeforeTheDialogue() {
        val schedule = OcrRegionSchedule()
        val settings = listOf(OcrRegionSettings(sampleRateHz = 10.0), OcrRegionSettings(sampleRateHz = 10.0))
        schedule.sampled(listOf(0, 1), 1_000)
        // Moderate heat: OCR 1 keeps 10 Hz, OCR 2 drops to 5 Hz.
        val floor = { index: Int -> ocrThermalFloorMillis(2, dialogue = index == 0) }
        assertEquals(listOf(0), schedule.dueIndices(1_100, settings, floor))
        assertEquals(listOf(0, 1), schedule.dueIndices(1_200, settings, floor))
    }
}
