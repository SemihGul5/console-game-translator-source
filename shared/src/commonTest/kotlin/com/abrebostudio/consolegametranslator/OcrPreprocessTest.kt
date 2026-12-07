package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * Pins the OCR image enhancement modes (OcrPreprocess.kt) moved from SubtitleOcrController (3e-3b): every mode on
 * every crop of [OcrPreprocessCases] must equal golden/ocr-preprocess.json, written by the app's code before the move
 * (android.graphics.Color's AOSP arithmetic in a JVM unit test).
 */
class OcrPreprocessTest {
    @Test fun rawModeKeepsThePixels() {
        val input = intArrayOf(0xFF123456.toInt(), 0xFF654321.toInt())
        assertSame(input, ocrPreprocessPixels(input, 2, 1, 0))
    }

    @Test fun contrastModeStretchesGrayAroundTheMiddle() {
        // Gray of 0xFF808080 is 128: unchanged. Gray 200 → (200 - 128) × 1.65 + 128 = 246.
        val output = ocrPreprocessPixels(intArrayOf(0xFF808080.toInt(), 0xFFC8C8C8.toInt()), 2, 1, 1)
        assertEquals(listOf(0xFF808080.toInt(), 0xFFF6F6F6.toInt()), output.toList())
    }

    @Test fun yellowModeKeepsOnlyYellowGlyphsAsBlack() {
        val output = ocrPreprocessPixels(intArrayOf(0xFFF2D23A.toInt(), 0xFF1F4FA8.toInt(), -1), 3, 1, 8)
        assertEquals(listOf(0xFF000000.toInt(), -1, -1), output.toList())
    }

    @Test fun everyModeGivesTheSameOutputAsBeforeTheMove() {
        val expected = parseJsonObject(readTestResource(OcrPreprocessCases.GOLDEN))
        val actual = OcrPreprocessCases.results(::ocrPreprocessPixels)
        assertEquals(expected.size, actual.size)
        for ((name, value) in actual) assertEquals(expected[name], value, name)
    }
}
