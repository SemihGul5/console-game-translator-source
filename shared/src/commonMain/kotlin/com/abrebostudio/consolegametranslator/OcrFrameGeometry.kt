package com.abrebostudio.consolegametranslator

data class OcrFrameBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

fun ocrFrameBounds(width: Int, height: Int, value: FloatArray): OcrFrameBounds {
    val left = (value[0].coerceIn(0f, 0.98f) * width).toInt().coerceIn(0, width - 1)
    val top = (value[1].coerceIn(0f, 0.98f) * height).toInt().coerceIn(0, height - 1)
    return OcrFrameBounds(left, top,
        ((value[0] + value[2]).coerceIn(0.02f, 1f) * width).toInt().coerceIn(left + 1, width),
        ((value[1] + value[3]).coerceIn(0.02f, 1f) * height).toInt().coerceIn(top + 1, height))
}

fun ocrUnionBounds(width: Int, height: Int, regions: List<FloatArray>): OcrFrameBounds {
    require(width > 0 && height > 0 && regions.isNotEmpty())
    val bounds = regions.map { ocrFrameBounds(width, height, it) }
    return OcrFrameBounds(bounds.minOf { it.left }, bounds.minOf { it.top },
        bounds.maxOf { it.right }, bounds.maxOf { it.bottom })
}

/** Cadence is measured from capture start, with no extra polling delay after OCR. */
fun nextOcrSampleDelay(startedAt: Long, finishedAt: Long, interval: Long): Long =
    (interval - (finishedAt - startedAt)).coerceAtLeast(0L)

/**
 * Rows added under an OCR crop before it is read. Text whose letters touch the
 * image's bottom edge is misread: GTA V's objective line ends on the frame's
 * last row, and Vision read "Beverly's motorcycle" there as "Beverlv's
 * motorcvcle" (1.5×, 16 Dec 2026); with a few rows below it read it right.
 * The rows go below the picture, so word boxes keep their pixel coordinates.
 */
fun ocrBottomPadding(height: Int): Int = (height / 16).coerceIn(8, 24)

/** The area reaches the frame's bottom edge: its last rows are the picture's own. */
fun reachesFrameBottom(region: FloatArray?): Boolean =
    region != null && region.size >= 4 && region[1] + region[3] >= FRAME_BOTTOM

/**
 * Whether area [index] is read with [ocrBottomPadding] rows below it: a user's
 * area down to the frame's bottom edge (OCR 1, the subtitle strip). The whole
 * screen's and the phone's reads stay as they were: a script street name in
 * the corner read worse with the rows ("Boulevand Del Perno").
 */
fun ocrPadsBelow(index: Int, screenIndex: Int, phoneIndex: Int, region: FloatArray?): Boolean =
    index >= 0 && index != screenIndex && index != phoneIndex && reachesFrameBottom(region)

/**
 * The colour of the added rows (ARGB): each channel's median along [pixels]'
 * last row, so a dark scene gets dark rows and an enhanced (black on white)
 * crop white ones, never a band that reads as a letter.
 */
fun ocrPaddingColor(pixels: OcrPixels): Int {
    if (pixels.width <= 0 || pixels.height <= 0 || pixels.isRecycled) return OPAQUE_BLACK
    val row = IntArray(pixels.width)
    try { pixels.getPixels(row, 0, pixels.width, 0, pixels.height - 1, pixels.width, 1) }
    catch (_: RuntimeException) { return OPAQUE_BLACK }
    fun channel(shift: Int) = row.map { (it shr shift) and 0xff }.sorted()[row.size / 2]
    return OPAQUE_BLACK or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private const val FRAME_BOTTOM = 0.985f
private const val OPAQUE_BLACK = 0xFF000000.toInt()
