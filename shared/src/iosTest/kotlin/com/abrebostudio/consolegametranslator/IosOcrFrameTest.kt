package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Foundation.dataWithBytes
import kotlin.test.*

/** The iOS OCR layer's crop sizes, pixels and Vision-to-model conversion (IosOcrFrame.ios.kt). */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
class IosOcrFrameTest {
    @Test fun aCropHasAndroidsSizesOnAnyDecodedFrame() {
        // Android: ocrFrameBounds on 1280×720 = 268,561 – 1011,720 (743×159); scale 1 keeps it.
        val hd = iosOcrCrop(1280, 720, 0.21f, 0.78f, 0.58f, 0.22f, 1f)
        assertEquals(743, hd.width)
        assertEquals(159, hd.height)
        assertEquals(268.0, hd.sourceLeft)
        assertEquals(561.0, hd.sourceTop)
        // A 1080p stream: the same output size, the source rectangle 1.5× larger.
        val fullHd = iosOcrCrop(1920, 1080, 0.21f, 0.78f, 0.58f, 0.22f, 1f)
        assertEquals(743, fullHd.width)
        assertEquals(159, fullHd.height)
        assertEquals(402.0, fullHd.sourceLeft)
        assertEquals(1114.5, fullHd.sourceWidth)
        // 1.5× and 2× both reach Android's 1600-pixel cap for the whole width (×1.25).
        assertEquals(929, iosOcrCrop(1280, 720, 0.21f, 0.78f, 0.58f, 0.22f, 1.5f).width)
        assertEquals(929, iosOcrCrop(1280, 720, 0.21f, 0.78f, 0.58f, 0.22f, 2f).width)
    }

    @Test fun anAreaTakesItsOwnScaleElseTheGlobalOne() {
        val saved = listOf<Map<Any?, *>>(mapOf("ocrCaptureScale" to 2.0), emptyMap<Any?, Any?>())
        assertEquals(2f, iosAreaCaptureScale(saved, 0, 1.0))
        assertEquals(1f, iosAreaCaptureScale(saved, 1, 1.5)) // Saved without a scale: 1× (fromMap's default).
        assertEquals(1.5f, iosAreaCaptureScale(saved, 2, 1.4))
    }

    @Test fun bgraBytesReadAsArgbPixels() {
        // Two rows of two pixels, 12 bytes per row (4 bytes of padding): B, G, R, A.
        val bytes = byteArrayOf(
            0x10, 0x20, 0x30, 0xFF.toByte(), 0x01, 0x02, 0x03, 0xFF.toByte(), 9, 9, 9, 9,
            0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 9, 9, 9, 9,
        )
        val data = bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.toULong()) }
        val pixels = BgraOcrPixels.fromBgra(data, 2, 2, 12)
        assertEquals(0xFF302010.toInt(), pixels.getPixel(0, 0))
        assertEquals(0xFF030201.toInt(), pixels.getPixel(1, 0))
        assertEquals(0xFFFF0000.toInt(), pixels.getPixel(0, 1))
        val row = IntArray(5)
        pixels.getPixels(row, 1, 2, 0, 1, 2, 1)
        assertEquals(listOf(0, 0xFFFF0000.toInt(), -1, 0, 0), row.toList())
        val png = pixels.pngBase64(0, 0, 2, 2)
        assertTrue(png.startsWith("iVBORw0KGgo"), png)
        val decoded = NSData.create(base64EncodedString = png, options = 0u)
        assertNotNull(decoded)
    }

    @Test fun aCropShareHasAndroidsRoundingAndTheWholeCropIsNoPart() {
        // SubtitleOcrController.cropShare on a 743×159 crop: (0.25·743).toInt() = 185, width (0.5·743).toInt() = 371.
        assertContentEquals(intArrayOf(185, 39, 371, 79), iosCropShare(743, 159, floatArrayOf(0.25f, 0.25f, 0.5f, 0.5f)))
        // Clamped inside the crop, at least one pixel.
        assertContentEquals(intArrayOf(742, 0, 1, 159), iosCropShare(743, 159, floatArrayOf(1.2f, -0.1f, 0.5f, 2f)))
        assertNull(iosCropShare(743, 159, floatArrayOf(0f, 0f, 1f, 1f)))
    }

    @Test fun partsShrunkBrightnessAndBytesComeFromTheSamePixels() {
        val pixels = BgraOcrPixels(4, 2, intArrayOf(
            0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(),
            0xFF0000FF.toInt(), 0xFF808080.toInt(), 0xFF102030.toInt(), 0xFF000000.toInt(),
        ))
        val part = pixels.part(1, 0, 2, 2)
        assertEquals(listOf(-1, 0xFFFF0000.toInt(), 0xFF808080.toInt(), 0xFF102030.toInt()),
            List(4) { part.getPixel(it % 2, it / 2) })
        // 4×2 → 2×1, nearest pixel centre: source x = 1 and 3, y = 1 (Bitmap.createScaledBitmap without filter).
        val luma = IntArray(2)
        pixels.nearestLuma(2, 1, luma)
        assertEquals(listOf(128, 0), luma.toList())
        // Enlarging repeats pixels: 4×2 → 8×4.
        val large = IntArray(32)
        pixels.nearestLuma(8, 4, large)
        assertEquals(listOf(0, 0, 255, 255, 76, 76, 149, 149), large.take(8))
        assertEquals(29, large[16])
        val bytes = part.bgraData()
        assertEquals(16uL, bytes.length)
        assertEquals(part.getPixel(1, 1), BgraOcrPixels.fromBgra(bytes, 2, 2, 8).getPixel(1, 1))
        assertContentEquals(IntArray(8) { pixels.getPixel(it % 4, it / 4) }, pixels.argbCopy())
    }

    @Test fun aLineAngleComesFromItsCorners() {
        assertEquals(0f, ocrLineAngle(listOf(OcrPoint(0, 0), OcrPoint(100, 0), OcrPoint(100, 20), OcrPoint(0, 20))))
        assertEquals(45f, ocrLineAngle(listOf(OcrPoint(0, 0), OcrPoint(10, 10))), 0.001f)
        assertEquals(-45f, ocrLineAngle(listOf(OcrPoint(0, 10), OcrPoint(10, 0))), 0.001f)
        assertEquals(0f, ocrLineAngle(null))
    }

    @Test fun visionLinesGroupIntoParagraphsLikeMlKit() {
        fun line(text: String, left: Int, top: Int, right: Int, bottom: Int) =
            visionOcrLine(text, OcrRect(left, top, right, bottom),
                listOf(OcrPoint(left, top), OcrPoint(right, top), OcrPoint(right, bottom), OcrPoint(left, bottom)),
                listOf(OcrElement(text, OcrRect(left, top, right, bottom), 0.9f)), 0.9f)
        val text = visionOcrText(listOf(
            line("I'm putting you on my vision board.", 120, 140, 600, 170),
            line("Lucia: Living the life. Must be nice.", 100, 100, 620, 130),
            line("SCROLL", 900, 20, 980, 40),
            line("   ", 0, 0, 10, 10),
            // Far below the subtitle: its own block.
            line("Follow Moses", 300, 260, 460, 290),
        ))
        assertEquals(listOf("SCROLL", "Lucia: Living the life. Must be nice.\nI'm putting you on my vision board.", "Follow Moses"),
            text.textBlocks.map { it.text })
        assertEquals(OcrRect(100, 100, 620, 170), text.textBlocks[1].boundingBox)
        assertEquals("SCROLL\nLucia: Living the life. Must be nice.\nI'm putting you on my vision board.\nFollow Moses", text.text)
        // A much taller line right below (a title over small print) starts a block of its own.
        val title = visionOcrText(listOf(line("WANTED", 100, 100, 400, 180), line("small print", 100, 190, 300, 210)))
        assertEquals(2, title.textBlocks.size)
        assertEquals(0f, text.textBlocks[1].lines[0].angle)
        assertEquals(4, text.textBlocks[1].lines[0].cornerPoints!!.size)
    }
}
