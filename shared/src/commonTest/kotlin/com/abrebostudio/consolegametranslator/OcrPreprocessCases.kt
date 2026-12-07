package com.abrebostudio.consolegametranslator

import kotlin.random.Random

/**
 * Crops for pinning the OCR image enhancement modes (OcrPreprocess.kt): seeded noise, light text on dark, dark text
 * on light, yellow text on blue, a glowing gradient, the default subtitle crop size and edge sizes. Each mode's
 * output is kept as an FNV-1a hash and its count of black pixels (golden/ocr-preprocess.json).
 */
internal object OcrPreprocessCases {
    class Crop(val name: String, val width: Int, val height: Int, val argb: IntArray)

    const val GOLDEN = "golden/ocr-preprocess.json"
    val MODES = 1..9

    fun crops(): List<Crop> {
        val crops = mutableListOf<Crop>()
        crops.add(Crop("noise", 37, 23, Random(1).let { r -> IntArray(37 * 23) { r.nextInt() or OPAQUE } }))
        crops.add(text("light_on_dark", 320, 60, seed = 2, background = 0x202428, ink = 0xF4F4F0, noise = 14))
        crops.add(text("dark_on_light", 280, 48, seed = 3, background = 0xE8E2D8, ink = 0x2A2A2A, noise = 10))
        crops.add(text("yellow_on_blue", 200, 50, seed = 4, background = 0x1F4FA8, ink = 0xF2D23A, noise = 18))
        crops.add(glow("glow_gradient", 400, 80, seed = 5))
        crops.add(text("subtitle_crop", 743, 159, seed = 6, background = 0x3A4A3C, ink = 0xFFFFFF, noise = 40))
        crops.add(Crop("one_pixel", 1, 1, intArrayOf(0xFF7F8081.toInt())))
        crops.add(Crop("column", 1, 13, IntArray(13) { (it * 19) or (it * 7 shl 8) or (255 - it * 11 shl 16) or OPAQUE }))
        crops.add(Crop("row", 13, 1, IntArray(13) { (it * 23) or (it * 17 shl 16) or OPAQUE }))
        crops.add(Crop("two_by_three", 2, 3, intArrayOf(OPAQUE, -1, 0xFF808080.toInt(), 0xFFFF0000.toInt(),
            0xFF00FF00.toInt(), 0xFF0000FF.toInt())))
        return crops
    }

    /** Per crop and mode: hash and black pixels of the output, computed from a fresh copy (modes reuse their input). */
    fun results(preprocess: (IntArray, Int, Int, Int) -> IntArray): Map<String, String> {
        val results = linkedMapOf<String, String>()
        for (crop in crops()) for (mode in MODES) {
            val output = preprocess(crop.argb.copyOf(), crop.width, crop.height, mode)
            val size = crop.width * crop.height
            var hash = -0x340d631b7bdddcdbL
            var black = 0
            for (i in 0 until size) {
                hash = (hash xor output[i].toLong()) * 0x100000001b3L
                if (output[i] == OPAQUE) black++
            }
            results["${crop.name}/$mode"] = "${hash.toULong().toString(16)} $black"
        }
        return results
    }

    private const val OPAQUE = 0xFF000000.toInt()

    private fun channel(color: Int, shift: Int) = (color shr shift) and 0xff

    private fun mix(a: Int, b: Int, t: Double): Int {
        fun part(shift: Int) = (channel(a, shift) + (channel(b, shift) - channel(a, shift)) * t).toInt().coerceIn(0, 255)
        return OPAQUE or (part(16) shl 16) or (part(8) shl 8) or part(0)
    }

    /** Glyph-like strokes (bars, dots, slants) over a noisy background, with a soft one-pixel edge. */
    private fun text(name: String, width: Int, height: Int, seed: Int, background: Int, ink: Int, noise: Int): Crop {
        val random = Random(seed)
        val pixels = IntArray(width * height) {
            val n = random.nextInt(-noise, noise + 1)
            fun c(shift: Int) = (channel(background, shift) + n).coerceIn(0, 255)
            OPAQUE or (c(16) shl 16) or (c(8) shl 8) or c(0)
        }
        val top = height / 4
        val bottom = height - height / 4
        var x = 4
        while (x < width - 6) {
            val glyph = random.nextInt(4)
            val w = 2 + random.nextInt(4)
            for (y in top until bottom) for (dx in 0 until w) {
                val px = when (glyph) {
                    0 -> x + dx
                    1 -> x + dx + (y - top) * w / (bottom - top)
                    2 -> if (y in top + (bottom - top) / 3 until top + (bottom - top) * 2 / 3) x + dx else -1
                    else -> if ((y - top) % 3 == 0) x + dx else -1
                }
                if (px in 0 until width) {
                    val edge = dx == 0 || dx == w - 1 || y == top || y == bottom - 1
                    pixels[y * width + px] = mix(pixels[y * width + px], ink, if (edge) 0.55 else 0.95)
                }
            }
            x += w + 2 + random.nextInt(5)
        }
        return Crop(name, width, height, pixels)
    }

    /** A left-to-right gradient with a bright glow in the middle and faint text across it. */
    private fun glow(name: String, width: Int, height: Int, seed: Int): Crop {
        val base = text(name, width, height, seed, background = 0x101010, ink = 0xC8C8C8, noise = 6)
        val pixels = base.argb
        for (y in 0 until height) for (x in 0 until width) {
            val dx = (x - width / 2).toDouble() / width
            val dy = (y - height / 2).toDouble() / height
            val glowShare = (1.0 - (dx * dx + dy * dy) * 6).coerceIn(0.0, 1.0) * 0.6
            val gradient = mix(0xFF102040.toInt(), 0xFF806020.toInt(), x.toDouble() / width)
            pixels[y * width + x] = mix(mix(pixels[y * width + x], gradient, 0.35), -1, glowShare)
        }
        return base
    }
}
