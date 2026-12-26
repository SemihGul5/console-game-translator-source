package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrialEndingNoticeTest {
    private val minute = 60_000L

    @Test fun dueOnceInTheLastTenMinutes() {
        val notice = TrialEndingNotice()
        assertNull(notice.take(1L, 90 * minute))
        assertNull(notice.take(1L, 10 * minute + 1))
        assertEquals(10, notice.take(1L, 10 * minute))
        for (left in 9 downTo 0) assertNull(notice.take(1L, left * minute))
    }

    @Test fun aTranslationStartedLateTellsTheMinutesReallyLeft() {
        assertEquals(4, TrialEndingNotice().take(1L, 3 * minute + 1))
        assertEquals(1, TrialEndingNotice().take(1L, minute))
    }

    @Test fun theLastMinuteAndAnUnknownEndAreSilent() {
        val notice = TrialEndingNotice()
        assertNull(notice.take(1L, minute - 1))
        assertNull(notice.take(1L, 0))
        assertNull(notice.take(null, 5 * minute))
        assertEquals(5, notice.take(2L, 5 * minute))
    }
}
