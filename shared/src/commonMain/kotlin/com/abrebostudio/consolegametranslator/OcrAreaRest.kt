package com.abrebostudio.consolegametranslator

/**
 * Whether the other OCR areas give way to OCR 1 (the dialogue).
 *
 * With the phone's screen off everything the reads share gets slow (26 Dec log and measurement: one
 * OCR 1 read 40 ms with the screen on, 165 ms with it off, 320 ms with the other areas reading all the
 * time). Thread priority did not help, reading less at the same time did: when the areas rest as long
 * as their last read took, OCR 1 reads twice as often and the areas still get as many reads done.
 *
 * So once OCR 1's reads are slow, the areas read one at a time ([OcrRegionSchedule.longestWaiting])
 * with that rest in between, half of it while no dialogue is up; while OCR 1 is quick (screen on)
 * nothing changes. Written by OCR 1's results, read by the areas' turn.
 */
class OcrAreaRest(
    private val slowMillis: Long = 130L,
    private val quickMillis: Long = 90L,
    private val maxRestMillis: Long = 500L,
    private val dialogueStaysMillis: Long = 2_500L,
) {
    private var average = -1.0
    @kotlin.concurrent.Volatile private var textAt: Long? = null
    @kotlin.concurrent.Volatile var active = false
        private set

    /** A real OCR 1 read (not a reused result) took [millis]; [hasText]: something stood in the subtitle strip. */
    fun dialogueRead(millis: Long, now: Long, hasText: Boolean) {
        if (hasText) textAt = now
        // One stalled read must not hold the areas back for long.
        val value = millis.coerceIn(0L, 2 * slowMillis).toDouble()
        average = if (average < 0) value else average * 0.7 + value * 0.3
        if (average >= slowMillis) active = true
        else if (average <= quickMillis) active = false
    }

    /** The areas' wait after a read that took [readMillis]. */
    fun restAfter(readMillis: Long, now: Long): Long {
        if (!active) return 0L
        val rest = readMillis.coerceIn(0L, maxRestMillis)
        return if (dialogueUp(now)) rest else rest / 2
    }

    /** Something was read in the subtitle strip a moment ago. */
    fun dialogueUp(now: Long): Boolean = textAt?.let { now - it < dialogueStaysMillis } ?: false
}
