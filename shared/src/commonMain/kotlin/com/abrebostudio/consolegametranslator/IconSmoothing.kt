package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A controller icon cut from the read is small (about 20 pixels tall at the
 * OCR's size) and the TV draws it at the subtitle's height (about 44 on a
 * 1080p screen): its pixels showed as steps (iPad, 21 Dec 2026). It is sent
 * enlarged with a smooth (Catmull-Rom) filter to about [ICON_TARGET_HEIGHT]
 * pixels, once per distinct icon (cached): the same few buttons come back
 * read after read, so the cost is a lookup.
 */
fun smoothIconPng(bitmap: OcrPixels, left: Int, top: Int, width: Int, height: Int): String? {
    if (width <= 0 || height <= 0 || height >= ICON_TARGET_HEIGHT) return null
    val source = IntArray(width * height)
    bitmap.getPixels(source, 0, width, left, top, width, height)
    val key = "${width}x$height:${source.contentHashCode()}"
    IconPngCache.get(key)?.let { return it }
    val scale = ceil(ICON_TARGET_HEIGHT.toDouble() / height).toInt().coerceIn(2, MAX_ICON_SCALE)
    val enlarged = enlargeSmooth(source, width, height, scale)
    val png = bitmap.pngBase64Of(enlarged, width * scale, height * scale) ?: return null
    IconPngCache.put(key, png)
    return png
}

/** [argb] ([width] × [height]) [scale] times larger, each channel by a Catmull-Rom bicubic filter; opaque. */
fun enlargeSmooth(argb: IntArray, width: Int, height: Int, scale: Int): IntArray {
    val outWidth = width * scale
    val outHeight = height * scale
    val out = IntArray(outWidth * outHeight)
    fun at(x: Int, y: Int) = argb[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
    for (oy in 0 until outHeight) {
        val sy = (oy + 0.5) / scale - 0.5
        val y0 = floor(sy).toInt()
        val wy = catmullRomWeights(sy - y0)
        for (ox in 0 until outWidth) {
            val sx = (ox + 0.5) / scale - 0.5
            val x0 = floor(sx).toInt()
            val wx = catmullRomWeights(sx - x0)
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (j in 0..3) for (i in 0..3) {
                val pixel = at(x0 - 1 + i, y0 - 1 + j)
                val w = wx[i] * wy[j]
                r += ((pixel shr 16) and 0xff) * w
                g += ((pixel shr 8) and 0xff) * w
                b += (pixel and 0xff) * w
            }
            out[oy * outWidth + ox] = OPAQUE or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        }
    }
    return out
}

private fun channel(value: Double) = (value + 0.5).toInt().coerceIn(0, 255)

/** Weights of the four neighbours at fraction [t] (0..1) of a Catmull-Rom spline. */
private fun catmullRomWeights(t: Double): DoubleArray {
    fun weight(x: Double): Double {
        val d = abs(x)
        return when {
            d < 1 -> 1.5 * d * d * d - 2.5 * d * d + 1
            d < 2 -> -0.5 * d * d * d + 2.5 * d * d - 4 * d + 2
            else -> 0.0
        }
    }
    return doubleArrayOf(weight(1 + t), weight(t), weight(1 - t), weight(2 - t))
}

/** Enlarged icons by their pixels (a few buttons per game). */
private object IconPngCache {
    private val pngs = boundedLinkedMap<String, String>(MAX_CACHED_ICONS, accessOrder = true)
    @Synchronized fun get(key: String): String? = pngs[key]
    @Synchronized fun put(key: String, png: String) { pngs[key] = png }
}

/** About three times the subtitle's height on a 1080p TV: drawn smaller, it stays sharp. */
const val ICON_TARGET_HEIGHT = 64
private const val MAX_ICON_SCALE = 4
private const val MAX_CACHED_ICONS = 32
private const val OPAQUE = 0xFF000000.toInt()
