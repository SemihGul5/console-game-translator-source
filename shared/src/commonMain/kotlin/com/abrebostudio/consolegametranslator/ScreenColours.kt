package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max

/** The game's own look of a piece of screen text: its panel's colour and its letters' colour (0xRRGGBB). */
data class TextColours(val background: Int, val text: Int)

/**
 * "Ekran yazıları" drawn in the game's own colours: a menu or help box's
 * translation takes the panel's colour behind the English and the colour of
 * its letters, so it looks like the game wrote it. Text standing over the
 * game world (no even panel behind it) or too faint keeps the area's look.
 */
object ScreenColours {
    /**
     * [box] (pixels: left, top, right, bottom) of an image [width] x [height]:
     * the panel is the median of a thin ring just outside the box, the letters
     * the points inside it that differ most from the panel. Null when the ring
     * is uneven (no panel), too few points fall inside the image, or the
     * letters hardly stand out from the panel.
     */
    fun read(width: Int, height: Int, box: IntArray, rgb: (Int, Int) -> Int): TextColours? {
        if (width <= 0 || height <= 0 || box.size < 4) return null
        val left = box[0].coerceIn(0, width - 1)
        val top = box[1].coerceIn(0, height - 1)
        val right = box[2].coerceIn(0, width - 1)
        val bottom = box[3].coerceIn(0, height - 1)
        if (right - left < 2 || bottom - top < 2) return null
        val ring = ArrayList<Int>()
        fun ringAt(x: Int, y: Int) {
            if (x in 0 until width && y in 0 until height) ring += rgb(x, y) and 0xffffff
        }
        val gap = max(2, (bottom - top) / 4)
        for (step in 0..RING_SAMPLES) {
            val x = left + (right - left) * step / RING_SAMPLES
            ringAt(x, top - gap)
            ringAt(x, bottom + gap)
        }
        for (step in 0..SIDE_SAMPLES) {
            val y = top + (bottom - top) * step / SIDE_SAMPLES
            ringAt(left - gap, y)
            ringAt(right + gap, y)
        }
        if (ring.size < MIN_RING_POINTS) return null
        val lumas = ring.map(::luma).sorted()
        if (lumas[lumas.size * 3 / 4] - lumas[lumas.size / 4] > MAX_RING_SPREAD) return null
        val ground = median(ring)
        // The letters: of a grid of points inside the box, the share farthest from the panel.
        val stepX = max(1, (right - left) / INSIDE_SAMPLES)
        val stepY = max(1, (bottom - top) / INSIDE_ROWS)
        val inside = ArrayList<Int>()
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                inside += rgb(x, y) and 0xffffff
                x += stepX
            }
            y += stepY
        }
        if (inside.size < MIN_INSIDE_POINTS) return null
        val farthest = inside.sortedByDescending { distance(it, ground) }.take(max(1, inside.size * INK_SHARE_PERCENT / 100))
        val ink = mean(farthest)
        if (abs(luma(ink) - luma(ground)) < MIN_CONTRAST) return null
        return TextColours(ground, ink)
    }

    private fun luma(color: Int) =
        (((color shr 16) and 0xff) * 299 + ((color shr 8) and 0xff) * 587 + (color and 0xff) * 114) / 1000

    private fun distance(a: Int, b: Int): Int {
        val r = ((a shr 16) and 0xff) - ((b shr 16) and 0xff)
        val g = ((a shr 8) and 0xff) - ((b shr 8) and 0xff)
        val bl = (a and 0xff) - (b and 0xff)
        return r * r + g * g + bl * bl
    }

    private fun median(colors: List<Int>): Int {
        fun channel(shift: Int) = colors.map { (it shr shift) and 0xff }.sorted()[colors.size / 2]
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun mean(colors: List<Int>): Int {
        fun channel(shift: Int) = colors.sumOf { (it shr shift) and 0xff } / colors.size
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private const val RING_SAMPLES = 24
    private const val SIDE_SAMPLES = 4
    private const val MIN_RING_POINTS = 16
    /** Luma spread (middle half of the ring) above which the text is not on a panel. */
    private const val MAX_RING_SPREAD = 36
    private const val INSIDE_SAMPLES = 40
    private const val INSIDE_ROWS = 8
    private const val MIN_INSIDE_POINTS = 12
    /** The letters are this share of the points inside the box (thin strokes). */
    private const val INK_SHARE_PERCENT = 12
    /** Letters must differ this much in brightness from their panel. */
    private const val MIN_CONTRAST = 70
}
