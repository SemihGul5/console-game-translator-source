package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialClaimsTest {
    @Test
    fun digestsMatchFirestoreClaimIdsAndSeparateKinds() {
        val psn = TrialClaims.digest("psn", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        assertTrue(psn.matches(Regex("^[0-9a-f]{64}$")))
        assertEquals(psn, TrialClaims.digest("psn", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        // The same bytes as a PS5 MAC or phone ID must never collide with a PSN claim.
        assertNotEquals(psn, TrialClaims.digest("ps5", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        assertNotEquals(psn, TrialClaims.digest("android", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
    }

    @Test
    fun aTrialNeedsThePsnClaimAndSendsEachDigestOnce() {
        assertFalse(TrialClaims(null, "d", "c").canStart)
        assertTrue(TrialClaims("p", null, null).canStart)
        assertEquals(listOf("p", "d"), TrialClaims("p", "d", null).all)
        assertTrue(TrialClaims.NONE.all.isEmpty())
    }
}
