package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where to cut a recording to play one part of a multi-sentence row ([VoiceClip.from]..[VoiceClip.to]): the
 * shares come from the translated text, so each end is moved to the pause between sentences nearest to it. A
 * recording is a whole row read by one voice; its sentences are parted by pauses longer than the gaps between
 * words. Shared by Android and iOS, which measure the decoded audio in [WINDOW_MS] windows.
 */
object VoiceCut {
    /** One loudness value per this many milliseconds. */
    const val WINDOW_MS = 10

    /** Quieter than this share of the recording's loudest window is a pause. */
    private const val QUIET = 0.04f

    /** A pause between sentences lasts at least this many windows; shorter ones are gaps between words. */
    private const val MIN_PAUSE = 12

    /** A cut looks this far (windows) around the text's share, or a fifth of the recording when longer. */
    private const val MIN_REACH = 50

    /**
     * The windows to play, [first, last) of [levels] (each window's peak, any scale), for the stretch
     * [from]..[to] of the recording.
     */
    fun windows(levels: FloatArray, from: Double, to: Double): Pair<Int, Int> {
        if (levels.isEmpty()) return 0 to 0
        val start = cut(levels, from)
        val end = cut(levels, to)
        return if (end > start) start to end else 0 to levels.size
    }

    /** The same in samples of a recording of [frames] samples. */
    fun frames(levels: FloatArray, frames: Int, from: Double, to: Double): Pair<Int, Int> {
        val (first, last) = windows(levels, from, to)
        if (levels.isEmpty()) return 0 to frames
        val perWindow = frames.toDouble() / levels.size
        return (first * perWindow).roundToInt().coerceIn(0, frames) to
            (last * perWindow).roundToInt().coerceIn(0, frames)
    }

    /** Peak of each [WINDOW_MS] window of mono samples at [sampleRate]. */
    fun levels(samples: FloatArray, sampleRate: Int): FloatArray {
        val size = max(1, sampleRate * WINDOW_MS / 1000)
        val count = (samples.size + size - 1) / size
        return FloatArray(count) { window ->
            var peak = 0f
            val end = minOf(samples.size, (window + 1) * size)
            for (i in window * size until end) peak = max(peak, abs(samples[i]))
            peak
        }
    }

    /**
     * The window to cut at for [share]: the middle of the pause near it, longer and nearer pauses first. Without
     * a pause the share itself.
     */
    fun cut(levels: FloatArray, share: Double): Int {
        if (share <= 0.0) return 0
        if (share >= 1.0) return levels.size
        val target = (share * levels.size).roundToInt().coerceIn(0, levels.size)
        val loudest = levels.maxOrNull() ?: return target
        if (loudest <= 0f) return target
        val quiet = loudest * QUIET
        val reach = max(MIN_REACH, levels.size / 5)
        var best = -1
        var bestScore = 0.0
        var run = -1
        for (i in 0..levels.size) {
            val still = i < levels.size && levels[i] <= quiet
            if (still && run < 0) run = i
            if (!still && run >= 0) {
                val length = i - run
                val middle = run + length / 2
                val distance = abs(middle - target)
                // A pause at the very start or end of the recording is not between sentences.
                if (length >= MIN_PAUSE && run > 0 && i < levels.size && distance <= reach) {
                    val score = length / (1.0 + 2.0 * distance / reach)
                    if (score > bestScore) {
                        bestScore = score
                        best = middle
                    }
                }
                run = -1
            }
        }
        return if (best >= 0) best else target
    }
}
