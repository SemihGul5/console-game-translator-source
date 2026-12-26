package com.abrebostudio.consolegametranslator

import kotlin.math.roundToLong

/** Independent scan and expiry settings for one normalized OCR region. */
data class OcrRegionSettings(
    val sampleRateHz: Double = 10.0,
    val preprocessingMode: Int = 0,
    val dialogueFilter: Boolean = false,
    val captureScale: Float = 1f,
    val holdMillis: Long = 2500L,
    val autoHideMillis: Long = 2000L,
    /** Draw the translation over the English text this area read (each area's own switch). On by default. */
    val coverEnglish: Boolean = true,
    /** Those covers take the colour behind the English and of its letters instead of the area's own. On by default; never OCR 1's. */
    val gameColours: Boolean = true,
) {
    val sampleIntervalMillis: Long get() = (1000.0 / sampleRateHz).roundToLong().coerceIn(50L, 4000L)

    companion object {
        fun fromMap(value: Map<*, *>?, fallback: OcrRegionSettings = OcrRegionSettings()): OcrRegionSettings {
            fun number(key: String, default: Double): Double =
                (value?.get(key) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: default
            val scale = number("ocrCaptureScale", fallback.captureScale.toDouble())
            return OcrRegionSettings(
                sampleRateHz = number("sampleRateHz", fallback.sampleRateHz).coerceIn(0.25, 20.0),
                preprocessingMode = number("ocrPreprocessingMode", fallback.preprocessingMode.toDouble()).toInt().coerceIn(0, 9),
                dialogueFilter = value?.get("ocrDialogueFilter") as? Boolean ?: fallback.dialogueFilter,
                captureScale = when { scale < 1.25 -> 1f; scale < 1.75 -> 1.5f; else -> 2f },
                holdMillis = (number("holdSeconds", fallback.holdMillis / 1000.0).coerceIn(0.0, 10.0) * 1000).toLong(),
                autoHideMillis = (number("autoHideAfterSeconds", fallback.autoHideMillis / 1000.0).coerceIn(0.5, 30.0) * 1000).toLong(),
                coverEnglish = value?.get("ocrCoverEnglish") as? Boolean ?: fallback.coverEnglish,
                gameColours = value?.get("ocrGameColours") as? Boolean ?: fallback.gameColours,
            )
        }
    }
}

/**
 * Called only on its turn's capture thread, so slower regions skip the faster regions' ticks.
 * [include]: the areas of this turn. OCR 1 has a turn of its own (it never waits for the other
 * areas); the other areas share the second one, each turn with its own schedule.
 */
class OcrRegionSchedule(private val include: (Int) -> Boolean = { true }) {
    private val lastSamples = mutableMapOf<Int, Long>()

    /** [floorMillis]: a floor over each area's own interval (the phone's heat, [ocrThermalFloorMillis]). */
    fun dueIndices(now: Long, settings: List<OcrRegionSettings>, floorMillis: (Int) -> Long = { 0L }): List<Int> =
        settings.indices.filter { index ->
            if (!include(index)) return@filter false
            val last = lastSamples[index]
            last == null || now - last >= maxOf(settings[index].sampleIntervalMillis, floorMillis(index))
        }

    /** Of these [due] areas only the one that waited longest, its wait counted [weight] times ([OcrAreaRest]). */
    fun longestWaiting(due: List<Int>, now: Long, weight: (Int) -> Int = { 1 }): List<Int> =
        listOfNotNull(due.maxByOrNull { index -> lastSamples[index]?.let { (now - it) * weight(index) } ?: Long.MAX_VALUE })

    fun sampled(indices: List<Int>, now: Long) {
        indices.forEach { lastSamples[it] = now }
    }

    fun nextDelay(now: Long, settings: List<OcrRegionSettings>, floorMillis: (Int) -> Long = { 0L }): Long {
        var delay = -1L
        for (index in settings.indices) {
            if (!include(index)) continue
            val last = lastSamples[index]
            val wait = if (last == null) 0L
                else (last + maxOf(settings[index].sampleIntervalMillis, floorMillis(index)) - now).coerceAtLeast(0L)
            if (delay < 0L || wait < delay) delay = wait
        }
        return if (delay < 0L) 100L else delay
    }
}
