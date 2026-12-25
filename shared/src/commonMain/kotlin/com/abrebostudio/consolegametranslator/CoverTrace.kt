package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Whether the English under a shown cover is still on screen, judged from the pixels instead of from OCR.
 *
 * A still menu or map read again and again: OCR now and then misses a line, reads it apart from its neighbour or
 * spells it another way, and the line's cover went after `missMillis` and came back with the next read — the
 * translation blinked every few seconds on a page that had not changed (GTA 6 menu and map, 13 Dec). Idea from
 * CouchSubs (AGPL; no code taken, docs/couchsubs-alinanlar.md): a translation only goes when its text is not read
 * and its place no longer looks as it did when the text was read.
 *
 * A trace is the box's mean brightness on a grid of cells about [CELL_WIDTH]×[CELL_HEIGHT] pixels (at least
 * [COLUMNS]×[ROWS], at most [MAX_COLUMNS]×[MAX_ROWS]; a coarse grid flattened the faint lines of a Lies of P
 * description into one grey). The same box gives the same grid. Two traces show the same text when their
 * brightness patterns correlate ([likeness] ≥ [STILL]); the sign is ignored, so a list row whose highlight inverted
 * its colours is still the same text. A flat trace (no ink: the text faded away) never counts as still.
 */
object CoverTrace {
    const val COLUMNS = 24
    const val ROWS = 6
    const val MAX_COLUMNS = 64
    const val MAX_ROWS = 32
    private const val CELL_WIDTH = 8
    private const val CELL_HEIGHT = 6
    /** Same text in the same place. */
    const val STILL = 0.8f
    /**
     * The very same pixels (video noise only): a different reading of the place is OCR's, not a new text, and does
     * not change the cover's translation. A word or two changed in the box falls below this.
     */
    const val UNCHANGED = 0.95f
    /** Below this it is surely another picture; between the two OCR has to tell. */
    const val GONE = 0.5f
    /** A trace whose brightness spreads less than this (standard deviation) holds no text. */
    const val FLAT = 6f
    /** A box may stand this much (share of its size) outside the image read and still be traced. */
    private const val OUTSIDE = 0.1f

    /**
     * The trace of frame box [box] in [pixels], the part [region] (left, top, width, height; frame shares) of the
     * frame; null when the box is mostly outside the image or too small.
     */
    fun of(box: CoverBox, pixels: OcrPixels, region: FloatArray): IntArray? {
        if (pixels.isRecycled || region.size < 4 || region[2] <= 0f || region[3] <= 0f) return null
        val width = pixels.width
        val height = pixels.height
        val left = (box.left - region[0]) / region[2] * width
        val top = (box.top - region[1]) / region[3] * height
        val right = (box.right - region[0]) / region[2] * width
        val bottom = (box.bottom - region[1]) / region[3] * height
        val slackX = (right - left) * OUTSIDE
        val slackY = (bottom - top) * OUTSIDE
        if (left < -slackX || top < -slackY || right > width + slackX || bottom > height + slackY) return null
        val x0 = left.toInt().coerceIn(0, width - 1)
        val y0 = top.toInt().coerceIn(0, height - 1)
        val w = (right.toInt() - x0).coerceAtMost(width - x0)
        val h = (bottom.toInt() - y0).coerceAtMost(height - y0)
        if (w < COLUMNS || h < ROWS) return null
        val argb = IntArray(w * h)
        try {
            pixels.getPixels(argb, 0, w, x0, y0, w, h)
        } catch (_: Exception) {
            return null
        }
        val columns = (w / CELL_WIDTH).coerceIn(COLUMNS, MAX_COLUMNS).coerceAtMost(w)
        val rows = (h / CELL_HEIGHT).coerceIn(ROWS, MAX_ROWS).coerceAtMost(h)
        val sums = IntArray(columns * rows)
        val counts = IntArray(columns * rows)
        for (y in 0 until h) {
            val row = minOf(rows - 1, y * rows / h)
            for (x in 0 until w) {
                val pixel = argb[y * w + x]
                val luma = (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
                val cell = row * columns + minOf(columns - 1, x * columns / w)
                sums[cell] += luma
                counts[cell]++
            }
        }
        return IntArray(sums.size) { if (counts[it] == 0) 0 else sums[it] / counts[it] }
    }

    /** How alike two traces are (0..1, the size of their correlation); null when either is flat or they differ in size. */
    fun likeness(a: IntArray, b: IntArray): Float? {
        if (a.size != b.size || a.isEmpty()) return null
        val n = a.size.toDouble()
        val meanA = a.sum() / n
        val meanB = b.sum() / n
        var ab = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            val x = a[i] - meanA
            val y = b[i] - meanB
            ab += x * y
            aa += x * x
            bb += y * y
        }
        if (sqrt(aa / n) < FLAT || sqrt(bb / n) < FLAT) return null
        return abs(ab / sqrt(aa * bb)).toFloat()
    }

    /** [now] shows the same text as [reference]. */
    fun still(reference: IntArray?, now: IntArray?): Boolean =
        reference != null && now != null && (likeness(reference, now) ?: 0f) >= STILL

    /** How much text [trace] holds: false for a place of one colour. */
    private fun hasInk(trace: IntArray): Boolean {
        val mean = trace.sum() / trace.size.toDouble()
        return sqrt(trace.sumOf { (it - mean) * (it - mean) } / trace.size) >= FLAT
    }

    /** The place held text and clearly holds it no more: another picture, or one colour (a list closed over the dark map). */
    fun gone(reference: IntArray?, now: IntArray?): Boolean {
        if (reference == null || now == null || reference.size != now.size || reference.isEmpty() || !hasInk(reference)) return false
        return (likeness(reference, now) ?: 0f) < GONE
    }

    /** [now] is [reference]'s very pixels ([UNCHANGED]). */
    fun unchanged(reference: IntArray?, now: IntArray?): Boolean =
        reference != null && now != null && (likeness(reference, now) ?: 0f) >= UNCHANGED
}

/** The traces of one read ([CoverTrace.of]), by frame box: the shown covers' boxes and the boxes read this time. */
class CoverTraces(private val byBox: Map<CoverBox, IntArray>) {
    fun at(box: CoverBox): IntArray? = byBox[box]

    companion object {
        /** Traces of [boxes] in [pixels] (the part [region] of the frame). */
        fun measure(boxes: Collection<CoverBox>, pixels: OcrPixels, region: FloatArray): CoverTraces {
            val traces = HashMap<CoverBox, IntArray>()
            for (box in boxes) if (box !in traces) CoverTrace.of(box, pixels, region)?.let { traces[box] = it }
            return CoverTraces(traces)
        }
    }
}
