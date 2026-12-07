package com.abrebostudio.consolegametranslator

import kotlin.test.*

class FreeTrialPolicyTest {
    @Test fun acceptsRemoteDurationsIncludingOffersLongerThanAnHour() {
        for (minutes in listOf(1L, 15L, 60L, 90L, 120L, 1440L)) {
            assertEquals(minutes.toInt(), FreeTrialPolicy.minutes(minutes))
        }
    }

    @Test fun rejectsMissingMalformedOrUnboundedOffers() {
        for (value in listOf(null, 0L, -1L, 1441L, 60.5, "60", true)) {
            assertFailsWith<IllegalArgumentException> { FreeTrialPolicy.minutes(value) }
        }
    }
}
