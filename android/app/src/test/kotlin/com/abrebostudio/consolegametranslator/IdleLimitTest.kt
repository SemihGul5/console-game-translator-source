package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleLimitTest {
    private val idle = IdleLimit(180_000)

    @Test
    fun `passes only after the whole time without a session`() {
        assertFalse(idle.passed(busy = false, now = 1_000))
        assertFalse(idle.passed(busy = false, now = 180_999))
        assertTrue(idle.passed(busy = false, now = 181_000))
    }

    @Test
    fun `every reconnect starts the time again`() {
        assertFalse(idle.passed(busy = false, now = 0))
        assertFalse(idle.passed(busy = true, now = 170_000))
        assertFalse(idle.passed(busy = false, now = 173_000))
        assertFalse(idle.passed(busy = false, now = 352_999))
        assertTrue(idle.passed(busy = false, now = 353_000))
    }

    @Test
    fun `a new translation does not take over the old time`() {
        assertFalse(idle.passed(busy = false, now = 0))
        idle.reset()
        assertFalse(idle.passed(busy = false, now = 200_000))
    }
}
