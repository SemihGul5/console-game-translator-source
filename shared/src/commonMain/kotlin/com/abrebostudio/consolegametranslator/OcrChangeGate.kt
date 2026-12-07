package com.abrebostudio.consolegametranslator

/**
 * What an OCR crop looks like, cheaply: an exact pixel hash plus the mean brightness of small cells.
 * The cells let video compression noise pass as "same picture" while any real change of text
 * (a new line, a letter, a fade step) moves at least one cell well past [OcrChangeGate.cellThreshold].
 */
class OcrFrameSignature(
    val width: Int,
    val height: Int,
    val exact: Long,
    val columns: Int,
    val rows: Int,
    val cells: IntArray,
)

const val OCR_SIGNATURE_CELL = 12

/** One pass over the crop's pixels (ARGB): exact FNV hash and per-cell mean luma (0..255). */
fun ocrFrameSignature(width: Int, height: Int, pixels: IntArray, cell: Int = OCR_SIGNATURE_CELL): OcrFrameSignature {
    require(width > 0 && height > 0 && pixels.size >= width * height && cell > 0)
    val columns = (width + cell - 1) / cell
    val rows = (height + cell - 1) / cell
    val sums = IntArray(columns * rows)
    val counts = IntArray(columns * rows)
    var hash = -3750763034362895579L xor (width.toLong() shl 32) xor height.toLong()
    var index = 0
    for (y in 0 until height) {
        val rowBase = (y / cell) * columns
        var column = 0
        var inCell = 0
        for (x in 0 until width) {
            val value = pixels[index++]
            hash = (hash xor value.toLong()) * 1099511628211L
            val luma = (77 * ((value ushr 16) and 255) + 150 * ((value ushr 8) and 255) + 29 * (value and 255)) ushr 8
            sums[rowBase + column] += luma
            counts[rowBase + column]++
            if (++inCell == cell) { inCell = 0; column++ }
        }
    }
    for (i in sums.indices) sums[i] = if (counts[i] == 0) 0 else sums[i] / counts[i]
    return OcrFrameSignature(width, height, hash, columns, rows, sums)
}

/**
 * Decides per OCR area whether ML Kit must run again or the last read still describes the crop.
 *
 * - Same picture (exact, or every cell within [cellThreshold] of the crop that was last really read):
 *   the last read is reused for up to [maxReuseMillis]; then a real read refreshes it anyway.
 *   Comparing with the last *read* crop (not the previous frame) means a slow fade still adds up
 *   to a change and is read again.
 * - Empty area: once it has read nothing for [idleAfterMillis], it is read at most every
 *   [idleReadMillis] (0 = never slowed; OCR 1 uses that) even while the background moves (a moving scene behind an empty
 *   subtitle strip otherwise costs a full OCR on every tick).
 *
 * The old rule (exact hash only, 150 ms) is still counted, so PIPELINE_PERF shows both side by side.
 */
class OcrChangeGate<T>(
    private val maxReuseMillis: Long = 1_000L,
    private val idleAfterMillis: Long = 2_000L,
    private val idleReadMillis: Long = 200L,
    private val cellThreshold: Int = 8,
    private val legacyExactMillis: Long = 150L,
) {
    data class Stats(val reads: Int, val same: Int, val idle: Int, val legacyWouldSkip: Int)

    private var anchor: OcrFrameSignature? = null
    private var anchorAt = 0L
    private var result: T? = null
    private var emptySince: Long? = null
    private var reads = 0
    private var same = 0
    private var idle = 0
    private var legacy = 0

    @Synchronized fun reuse(signature: OcrFrameSignature, now: Long): T? {
        val last = result
        val previous = anchor
        if (last == null || previous == null || now < anchorAt) { reads++; return null }
        val age = now - anchorAt
        val exact = previous.width == signature.width && previous.height == signature.height &&
            previous.exact == signature.exact
        if (exact && age < legacyExactMillis) legacy++
        if (age < maxReuseMillis && (exact || similar(previous, signature))) { same++; return last }
        val quietSince = emptySince
        if (idleReadMillis > 0 && quietSince != null && now - quietSince >= idleAfterMillis && age < idleReadMillis) {
            idle++; return last
        }
        reads++
        return null
    }

    @Synchronized fun remember(signature: OcrFrameSignature, now: Long, value: T, empty: Boolean) {
        anchor = signature
        anchorAt = now
        result = value
        emptySince = if (empty) emptySince ?: now else null
    }

    @Synchronized fun clear() {
        anchor = null
        result = null
        emptySince = null
    }

    @Synchronized fun takeStats(): Stats = Stats(reads, same, idle, legacy).also {
        reads = 0; same = 0; idle = 0; legacy = 0
    }

    private fun similar(a: OcrFrameSignature, b: OcrFrameSignature): Boolean {
        if (a.width != b.width || a.height != b.height || a.cells.size != b.cells.size) return false
        for (i in a.cells.indices) if (kotlin.math.abs(a.cells[i] - b.cells[i]) >= cellThreshold) return false
        return true
    }
}

/**
 * The phone's heat sets the shortest gap between two OCR captures (PowerManager thermal status:
 * 0 none, 1 light, 2 moderate, 3 severe, 4 critical, 5 emergency, 6 shutdown). Below the first
 * step the area's own rate applies unchanged. [dialogue] (OCR 1) slows later and less: a late
 * subtitle is worse than a warm phone until the phone is really hot.
 */
fun ocrThermalFloorMillis(status: Int, dialogue: Boolean = false): Long = if (dialogue) when {
    status >= 4 -> 400L
    status == 3 -> 200L
    else -> 0L
} else when {
    status >= 4 -> 1_000L
    status == 3 -> 400L
    status == 2 -> 200L
    else -> 0L
}
