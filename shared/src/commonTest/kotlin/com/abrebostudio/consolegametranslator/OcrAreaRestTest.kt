package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OcrAreaRestTest {
    @Test fun quickReadsChangeNothing() {
        val rest = OcrAreaRest()
        repeat(20) { rest.dialogueRead(70, 0L, true) }
        assertFalse(rest.active)
        assertEquals(0L, rest.restAfter(400, 1_000))
    }

    @Test fun slowReadsMakeTheAreasRestAsLongAsTheyRead() {
        val rest = OcrAreaRest()
        repeat(5) { rest.dialogueRead(60, 0L, true) }
        repeat(4) { rest.dialogueRead(300, 0L, true) }
        assertTrue(rest.active)
        assertEquals(180L, rest.restAfter(180, 1_000))
        assertEquals(500L, rest.restAfter(1_400, 1_000))
        // No dialogue for a while: the areas wait half as long.
        assertEquals(90L, rest.restAfter(180, 3_000))
    }

    @Test fun oneStalledReadIsNotEnough() {
        val rest = OcrAreaRest()
        repeat(5) { rest.dialogueRead(50, 0L, true) }
        rest.dialogueRead(5_000, 0L, true)
        assertFalse(rest.active)
    }

    @Test fun staysOnBetweenTheTwoLimitsAndEndsWhenQuickAgain() {
        val rest = OcrAreaRest()
        repeat(6) { rest.dialogueRead(300, 0L, true) }
        repeat(20) { rest.dialogueRead(110, 0L, true) }
        assertTrue(rest.active)
        repeat(12) { rest.dialogueRead(60, 0L, true) }
        assertFalse(rest.active)
    }

    @Test fun theLongestWaitingAreaGoesFirst() {
        val schedule = OcrRegionSchedule { it != 0 }
        val settings = List(4) { OcrRegionSettings(sampleRateHz = 10.0) }
        val read = mutableListOf<Int>()
        var now = 0L
        repeat(6) {
            val due = schedule.longestWaiting(schedule.dueIndices(now, settings), now)
            assertEquals(1, due.size)
            read += due
            schedule.sampled(due, now)
            now += 300
        }
        assertEquals(listOf(1, 2, 3, 1, 2, 3), read)
        assertEquals(emptyList(), schedule.longestWaiting(emptyList(), now))
    }

    @Test fun anOpenPhoneIsReadMostAndNoAreaIsForgotten() {
        val schedule = OcrRegionSchedule { it != 0 }
        val settings = List(5) { OcrRegionSettings(sampleRateHz = 10.0) }
        val weights = listOf(0, 2, 2, 4, 1)
        val reads = IntArray(5)
        var now = 0L
        repeat(60) {
            val due = schedule.longestWaiting(schedule.dueIndices(now, settings), now) { weights[it] }
            reads[due.single()]++
            schedule.sampled(due, now)
            now += 300
        }
        assertTrue(reads[3] > reads[1] && reads[3] >= 18, reads.joinToString())
        assertTrue(reads[4] >= 6 && reads[1] >= 12 && reads[2] >= 12, reads.joinToString())
    }
}
