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

    @Test
    fun theXboxHasTheSameThreeClaimsAsThePs5() {
        val claims = TrialClaims.forXbox("2533274812345678", "F4001ABC", "phone")
        assertTrue(claims.canStart)
        assertEquals(3, claims.all.size)
        // The phone's claim is the PS5's too: another account on the same phone is refused on either console.
        assertEquals("phone", claims.device)
        assertTrue(claims.psn!!.matches(Regex("^[0-9a-f]{64}$")))
        assertTrue(claims.console!!.matches(Regex("^[0-9a-f]{64}$")))
        val bytes = "2533274812345678".toByteArray()
        assertNotEquals(TrialClaims.digest("psn", bytes), claims.psn)
        assertNotEquals(TrialClaims.digest("ps5", "F4001ABC".toByteArray()), claims.console)
        // Another Microsoft account on the same Xbox still meets the console's claim, and the other way round.
        val otherAccount = TrialClaims.forXbox("2533274800000000", "F4001ABC", "other phone")
        assertNotEquals(claims.psn, otherAccount.psn)
        assertEquals(claims.console, otherAccount.console)
        assertEquals(claims.psn, TrialClaims.forXbox("2533274812345678", "OTHER", "other phone").psn)
    }

    @Test
    fun withoutAnXboxAccountNoTrialStarts() {
        assertFalse(TrialClaims.forXbox(null, "F4001ABC", "phone").canStart)
    }
}
