package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where to cut a recording to play one part of a multi-sentence row ([VoiceClip.from]..[VoiceClip.to]): the
 * shares come from the translated text, so each end is moved to a pause between sentences. A recording is a whole
 * row read by one voice; the silence in it says nothing about the text, so shares are measured on its speech alone.
 * When the places of all the row's sentences are known ([VoiceClip.cuts]) they are fitted to the pauses together,
 * so a short sentence between long pauses is found too (26 Dec, a 31 s row of Silent Hill f: 14-20 letters a second
 * in every sentence, where cutting each end on its own gave 3-35). Shared by Android and iOS, which measure the
 * decoded audio in [WINDOW_MS] windows.
 */
object VoiceCut {
    /** One loudness value per this many milliseconds. */
    const val WINDOW_MS = 10

    /** Quieter than this share of the recording's loudest window is a pause. */
    private const val QUIET = 0.04f

    /** A pause between sentences lasts at least this many windows; shorter ones are gaps between words. */
    private const val MIN_PAUSE = 12

    /** A cut looks this far (windows of speech) around the text's share, or a quarter of the speech when longer. */
    private const val MIN_REACH = 40

    /** A pause longer than this many windows says no more than one this long. */
    private const val LONG_PAUSE = 100

    /** Up to this many sentences may follow each other without a pause between them. */
    private const val MAX_JOINED = 4
    private const val JOINED_COST = 1.5

    /** Windows added to both lengths compared, so a very short sentence's length matters less. */
    private const val SOFT = 20.0

    /** More fitting work than this (a transcript of a whole scene) is not done: each end is cut on its own. */
    private const val MAX_WORK = 4_000_000L

    /** The recording's pauses between sentences, and how much speech there is before each window. */
    private class Sound(val levels: FloatArray) {
        /** (first window, length) each. A pause at the very start or end is not between sentences. */
        val pauses = ArrayList<Pair<Int, Int>>()
        val spoken = IntArray(levels.size + 1)
        val speech get() = spoken[levels.size]

        init {
            val quiet = (levels.maxOrNull() ?: 0f) * QUIET
            val silent = BooleanArray(levels.size)
            var run = -1
            for (i in 0..levels.size) {
                val still = i < levels.size && levels[i] <= quiet
                if (still && run < 0) run = i
                if (!still && run >= 0) {
                    val edge = run == 0 || i == levels.size
                    if (edge || i - run >= MIN_PAUSE) silent.fill(true, run, i)
                    if (!edge && i - run >= MIN_PAUSE) pauses += run to i - run
                    run = -1
                }
            }
            for (i in levels.indices) spoken[i + 1] = spoken[i] + if (silent[i]) 0 else 1
        }

        /** The first window with [amount] windows of speech before it. */
        fun windowAt(amount: Double): Int {
            var low = 0
            var high = levels.size
            while (low < high) {
                val middle = (low + high) / 2
                if (spoken[middle] < amount) low = middle + 1 else high = middle
            }
            return low
        }

        /** The middle of the pause near [share], longer and nearer pauses first; without one the share itself. */
        fun cut(share: Double): Int {
            if (share <= 0.0) return 0
            if (share >= 1.0) return levels.size
            val target = share * speech
            val reach = max(MIN_REACH, speech / 4).toDouble()
            var best = -1
            var bestScore = 0.0
            for ((run, length) in pauses) {
                val distance = abs(spoken[run] - target)
                if (distance > reach) continue
                val score = sqrt(min(length, LONG_PAUSE).toDouble()) / (1.0 + 10.0 * distance / reach)
                if (score > bestScore) {
                    bestScore = score
                    best = run + length / 2
                }
            }
            return if (best >= 0) best else windowAt(target)
        }

        /**
         * Both ends of a short sentence fell in the same pause: the speech between two neighbouring pauses that is
         * nearest to the stretch, or the stretch itself without pauses. Never the whole recording.
         */
        fun between(from: Double, to: Double): Pair<Int, Int> {
            val first = windowAt(from * speech).coerceIn(0, levels.size - 1)
            val last = windowAt(to * speech).coerceIn(first + 1, levels.size)
            val marks = listOf(0) + pauses.map { it.first + it.second / 2 } + levels.size
            if (marks.size < 3) return first to last
            return marks.zipWithNext().minByOrNull { (a, b) -> abs(a + b - first - last) } ?: (first to last)
        }

        /**
         * Where each sentence ends, fitted together: [shares] are the row's places 0, …, 1. Each run of one or more
         * sentences gets the speech between two pauses; the best fit has lengths like the text's, long pauses at its
         * cuts and few sentences run together. Null when nothing fits.
         */
        fun fit(shares: List<Double>): IntArray? {
            val count = shares.size - 1
            val marks = listOf(0) + pauses.map { it.first + it.second / 2 } + levels.size
            val size = marks.size
            if (speech == 0 || count.toLong() * MAX_JOINED * size * size > MAX_WORK) return null
            val cost = Array(count + 1) { DoubleArray(size) { Double.MAX_VALUE } }
            val fromSentence = Array(count + 1) { IntArray(size) }
            val fromMark = Array(count + 1) { IntArray(size) }
            cost[0][0] = 0.0
            for (i in 1..count) for (j in 1 until size) {
                if ((j == size - 1) != (i == count)) continue
                val pause = if (j == size - 1) 0.0 else min(pauses[j - 1].second, LONG_PAUSE) / LONG_PAUSE.toDouble()
                for (a in max(0, i - MAX_JOINED) until i) {
                    val expected = (shares[i] - shares[a]) * speech
                    for (k in 0 until j) {
                        if (cost[a][k] == Double.MAX_VALUE) continue
                        val ratio = ln((spoken[marks[j]] - spoken[marks[k]] + SOFT) / (expected + SOFT))
                        val total = cost[a][k] + 4.0 * ratio * ratio * (1.0 + expected / 200.0) +
                            JOINED_COST * (i - a - 1) - pause
                        if (total < cost[i][j]) {
                            cost[i][j] = total
                            fromSentence[i][j] = a
                            fromMark[i][j] = k
                        }
                    }
                }
            }
            if (cost[count][size - 1] == Double.MAX_VALUE) return null
            val ends = IntArray(count + 1)
            ends[count] = levels.size
            var i = count
            var j = size - 1
            while (i > 0) {
                val a = fromSentence[i][j]
                val k = fromMark[i][j]
                ends[a] = marks[k]
                // Sentences run together: by their share of the speech.
                for (q in a + 1 until i) {
                    val part = (shares[q] - shares[a]) / (shares[i] - shares[a])
                    ends[q] = windowAt(spoken[marks[k]] + (spoken[marks[j]] - spoken[marks[k]]) * part)
                }
                i = a
                j = k
            }
            return ends
        }
    }

    /**
     * The windows to play, [first, last) of [levels] (each window's peak, any scale), for the stretch
     * [from]..[to] of the recording. [cuts]: where the row's sentences meet, when known.
     */
    fun windows(levels: FloatArray, from: Double, to: Double, cuts: List<Double> = emptyList()): Pair<Int, Int> {
        if (levels.isEmpty()) return 0 to 0
        val sound = Sound(levels)
        val shares = listOf(0.0) + cuts.filter { it > 0.0 && it < 1.0 } + 1.0
        val ends = if (shares.size > 2 && shares.zipWithNext().all { (a, b) -> b > a }) sound.fit(shares) else null
        // A share that is no sentence's place (a line that grew inside a sentence) is cut on its own.
        fun place(share: Double) = shares.indexOfFirst { abs(it - share) < SAME_PLACE }.takeIf { it >= 0 }
            ?.let { ends?.get(it) } ?: sound.cut(share)
        val start = place(from)
        val end = place(to)
        return if (end > start) start to end else sound.between(from, to)
    }

    /** Places travel as text rounded to six digits. */
    private const val SAME_PLACE = 1e-5

    /** The same in samples of a recording of [frames] samples. */
    fun frames(levels: FloatArray, frames: Int, from: Double, to: Double, cuts: List<Double> = emptyList()): Pair<Int, Int> {
        val (first, last) = windows(levels, from, to, cuts)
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

    /** The window to cut at for [share] alone. */
    fun cut(levels: FloatArray, share: Double): Int = Sound(levels).cut(share)
}
