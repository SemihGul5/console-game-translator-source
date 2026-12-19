package com.abrebostudio.consolegametranslator

/**
 * Keeps a voice pack's Turkish recordings up with the game's English voice (docs/seslendirme/
 * uygulama-entegrasyonu.tr.md, "Hız"). A Turkish recording is often longer than the line it dubs and it is
 * never cut, so it plays faster, pitch kept, when it would not fit:
 *
 * - A line's budget is the English line's spoken time, estimated from its source text: characters ÷ the game's
 *   speaking rate ([charsPerSecond]). The rate is learned while playing from how long subtitles stay on screen
 *   ([shown] … [cleared] or the next [shown]).
 * - A recording starts at its length ÷ (budget − how late it already is), between 1.0 and [START_MAX]
 *   ([startRate]): the whole line is said at one speed.
 * - When the next line comes while one still plays, the rest of it is hurried a little, to end in
 *   [CATCH_UP_MS], up to [CATCH_UP_MAX] ([catchUpRate]); the next one then starts that much late and its budget
 *   is shorter. A sharp rush on the last words sounded unnatural (iPad, 9 Dec): the budget is now close to the
 *   game's real time, so the start speed does most of the work.
 *
 * [now] in milliseconds. Main thread only.
 */
class DubbingPace(private val now: () -> Long) {
    /** The game's English speaking rate, learned from subtitle times. */
    var charsPerSecond: Double = DEFAULT_CHARS_PER_SECOND
        private set

    private var openChars = 0
    private var openedAt = 0L

    /** Told each newly learned rate, so the platform keeps it for the game (its next session starts from it). */
    var onLearned: ((Double) -> Unit)? = null

    /**
     * The game changed: its rate learned in an earlier session, or the default when none was kept (or it is out of
     * range).
     */
    fun restore(rate: Double?) {
        charsPerSecond = rate?.takeIf { it in MIN_CHARS_PER_SECOND..MAX_CHARS_PER_SECOND } ?: DEFAULT_CHARS_PER_SECOND
        openChars = 0
    }

    /**
     * A subtitle with new lines appeared: the last one's time on screen is measured and this one's starts.
     * [sourceChars] is its English source length; 0 when it should not be measured (no source, or one part of a
     * row shown in parts, whose source is the whole row).
     */
    fun shown(sourceChars: Int) {
        close()
        openChars = sourceChars
        openedAt = now()
    }

    /** The subtitle left the screen. */
    fun cleared() = close()

    /** The session ended: an open measurement is dropped; the learned rate stays (same game). */
    fun reset() {
        openChars = 0
    }

    private fun close() {
        val chars = openChars
        openChars = 0
        if (chars < MIN_MEASURED_CHARS) return
        val ms = now() - openedAt
        if (ms < MIN_MEASURED_MS || ms > MAX_MEASURED_MS) return
        val rate = (chars * 1000.0 / ms).coerceIn(MIN_CHARS_PER_SECOND, MAX_CHARS_PER_SECOND)
        charsPerSecond += (rate - charsPerSecond) * LEARNING
        onLearned?.invoke(charsPerSecond)
    }

    /** The English line's estimated spoken time ([SLACK] times the estimate). */
    fun budgetMs(sourceChars: Int): Double = sourceChars * 1000.0 / charsPerSecond * SLACK

    /**
     * The rate a recording of [clipMs] starts at, for a line of [sourceChars] English characters that appeared at
     * [shownAtMs]. 1.0 when it fits or nothing is known of the English line.
     */
    fun startRate(clipMs: Double, sourceChars: Int, shownAtMs: Long): Double {
        if (sourceChars <= 0 || clipMs <= 0.0) return 1.0
        val late = now() - shownAtMs
        // As natural as can be; only a line already well behind may go faster (still the whole line at one speed).
        val limit = if (late >= LATE_MS) LATE_START_MAX else START_MAX
        val available = budgetMs(sourceChars) - late
        if (available <= 0.0) return limit
        return (clipMs / available).coerceIn(1.0, limit)
    }

    /**
     * The rate that ends a playing recording's [remainingMs] (at 1.0) in [CATCH_UP_MS] now that the next line is
     * waiting; never slower than [currentRate].
     */
    fun catchUpRate(remainingMs: Double, currentRate: Double): Double {
        if (remainingMs <= 0.0) return currentRate
        return (remainingMs / CATCH_UP_MS).coerceIn(currentRate, maxOf(currentRate, CATCH_UP_MAX))
    }

    /**
     * A waiting line shown more than [MAX_WAIT_MS] ago is too far behind the game to say: the scene has moved
     * on. Lines waiting less are said, hurried ([startRate], [catchUpRate]), not dropped.
     */
    fun stale(shownAtMs: Long): Boolean = now() - shownAtMs > MAX_WAIT_MS

    companion object {
        /** English game dialogue: about 150 words a minute. */
        const val DEFAULT_CHARS_PER_SECOND = 15.0
        const val MIN_CHARS_PER_SECOND = 10.0
        const val MAX_CHARS_PER_SECOND = 25.0
        /** How much one measured subtitle moves the learned rate. */
        const val LEARNING = 0.25
        /**
         * The budget is the estimate itself: with 1.1 long lines started at 1.0 and rushed at the end (a 6.7 s
         * line had 7.1 s, the game took 5.3 s).
         */
        const val SLACK = 1.0
        /** Up to here a faster voice still sounds natural. */
        const val START_MAX = 1.35
        /**
         * A line that starts [LATE_MS] or more late may go up to this: in a quick exchange the Turkish lines are
         * two or three times the English and 1.35 left the voice 1-2 s behind (13 Dec TV test).
         */
        const val LATE_START_MAX = 1.5
        const val LATE_MS = 1_000L
        /** Catching up stays as natural as the start: no faster than [START_MAX], over about a second. */
        const val CATCH_UP_MAX = 1.35
        const val CATCH_UP_MS = 1_200.0
        /**
         * Short lines stay on screen longer than they are spoken (a minimum time to read), which made the learned
         * rate far too slow (9 characters a second) and long lines' budgets too long: only longer ones teach it.
         */
        const val MIN_MEASURED_CHARS = 30
        const val MIN_MEASURED_MS = 700L
        const val MAX_MEASURED_MS = 12_000L
        const val MAX_WAIT_MS = 8_000L
        /** Lines waiting at most; a longer queue drops its oldest. */
        const val BACKLOG = 4
    }
}
