package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DubbingPaceTest {
    private fun close(expected: Double, actual: Double, message: String? = null) =
        assertTrue(abs(expected - actual) < 1e-6, "${message ?: ""} expected $expected, was $actual")

    @Test fun aRecordingThatFitsPlaysAtNormalSpeed() {
        val pace = DubbingPace { 0L }
        // 45 characters ≈ 3 s of English: a 2.5 s recording fits.
        close(1.0, pace.startRate(2_500.0, 45, 0L))
        // Nothing is known of the English line: no guess.
        close(1.0, pace.startRate(9_000.0, 0, 0L))
    }

    @Test fun aLongerRecordingIsSpedUpUpToTheStartLimit() {
        val pace = DubbingPace { 0L }
        // Budget 3,000 ms; a 3,600 ms recording plays 1.2× faster, all of it.
        close(1.2, pace.startRate(3_600.0, 45, 0L))
        close(DubbingPace.START_MAX, pace.startRate(9_000.0, 45, 0L))
    }

    @Test fun latenessShortensTheBudget() {
        var clock = 0L
        val pace = DubbingPace { clock }
        clock = 1_000
        // The line appeared 1 s ago (the last recording was still playing): 2,000 ms are left for 2,400 ms.
        close(1.2, pace.startRate(2_400.0, 45, 0L))
        clock = 10_000
        close(DubbingPace.LATE_START_MAX, pace.startRate(1_000.0, 45, 0L), "already past its budget, and late")
    }

    @Test fun catchingUpEndsTheRestInAboutASecondUpToTheLimit() {
        val pace = DubbingPace { 0L }
        close(1.2, pace.catchUpRate(1_440.0, 1.0))
        close(DubbingPace.CATCH_UP_MAX, pace.catchUpRate(4_000.0, 1.1))
        // Never slower than it already plays, nor a change when it is about to end.
        close(1.3, pace.catchUpRate(300.0, 1.3))
        close(1.0, pace.catchUpRate(0.0, 1.0))
    }

    @Test fun aLineWellBehindMayGoFasterStillAtOneSpeed() {
        var clock = 0L
        val pace = DubbingPace { clock }
        // On time: the natural limit.
        close(DubbingPace.START_MAX, pace.startRate(9_000.0, 45, 0L))
        // A second or more behind: up to the late limit, still one speed for the whole line.
        clock = DubbingPace.LATE_MS
        close(DubbingPace.LATE_START_MAX, pace.startRate(9_000.0, 45, 0L))
        // Late, but the recording fits what is left: no faster than it needs.
        close(1.0, pace.startRate(500.0, 45, 0L))
    }

    @Test fun aLineWaitingTooLongIsStale() {
        var clock = 10_000L
        val pace = DubbingPace { clock }
        assertFalse(pace.stale(clock - DubbingPace.MAX_WAIT_MS))
        clock += 1
        assertTrue(pace.stale(10_000L - DubbingPace.MAX_WAIT_MS))
    }

    @Test fun theSpeakingRateIsLearnedFromSubtitleTimes() {
        var clock = 0L
        val pace = DubbingPace { clock }
        // 60 characters on screen for 3 s: 20 characters a second; a quarter of the way from 15.
        pace.shown(60)
        clock = 3_000
        pace.cleared()
        close(16.25, pace.charsPerSecond)
        // The next subtitle also ends a measurement.
        pace.shown(60)
        clock = 6_000
        pace.shown(0)
        close(17.1875, pace.charsPerSecond)
        // Not measured: a part of a row (0), too short a text, a flash, or a subtitle left on screen.
        clock = 7_000
        pace.cleared()
        pace.shown(20); clock = 9_000; pace.cleared()
        pace.shown(60); clock = 9_300; pace.cleared()
        pace.shown(60); clock = 30_000; pace.cleared()
        close(17.1875, pace.charsPerSecond)
        // An extreme reading is held to the limits.
        pace.shown(600); clock = 31_000; pace.cleared()
        close(17.1875 + (DubbingPace.MAX_CHARS_PER_SECOND - 17.1875) * DubbingPace.LEARNING, pace.charsPerSecond)
        // A session reset drops the open measurement and keeps the rate.
        val learned = pace.charsPerSecond
        pace.shown(60); pace.reset(); clock = 33_000; pace.cleared()
        assertEquals(learned, pace.charsPerSecond)
    }

    @Test fun aLearnedRateIsReportedAndRestoredPerGame() {
        var clock = 0L
        val pace = DubbingPace { clock }
        val learned = mutableListOf<Double>()
        pace.onLearned = { learned += it }
        pace.shown(40)
        clock += 4_000
        pace.cleared()
        assertEquals(listOf(pace.charsPerSecond), learned)
        assertTrue(pace.charsPerSecond < DubbingPace.DEFAULT_CHARS_PER_SECOND)
        // The next session of the same game starts from it; another game from the default.
        pace.restore(11.0)
        assertEquals(11.0, pace.charsPerSecond)
        pace.restore(null)
        assertEquals(DubbingPace.DEFAULT_CHARS_PER_SECOND, pace.charsPerSecond)
        pace.restore(99.0)
        assertEquals(DubbingPace.DEFAULT_CHARS_PER_SECOND, pace.charsPerSecond, "out of range is not used")
    }
}
