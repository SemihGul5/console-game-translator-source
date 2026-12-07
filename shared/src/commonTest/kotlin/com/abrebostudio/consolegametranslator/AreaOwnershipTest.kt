package com.abrebostudio.consolegametranslator

import kotlin.test.*

class AreaOwnershipTest {
    // OCR 1 (subtitle strip), OCR 2 (bottom-right notices), the GTA 6 phone's own area.
    private val regions = listOf(
        floatArrayOf(0.20f, 0.78f, 0.60f, 0.22f),
        floatArrayOf(0.743f, 0.72f, 0.257f, 0.28f),
        floatArrayOf(0.54f, 0.08f, 0.35f, 0.90f),
    )
    private val owners: (Int) -> Boolean = { it == 1 }

    @Test fun theCardsFirstLettersBelongToTheNoticeArea() {
        // "th in" read by OCR 1 at its right end, over the notification card.
        assertTrue(ownedByOtherArea(CoverBox(0.765f, 0.90f, 0.798f, 0.925f), 0, regions, owners))
    }

    @Test fun aSubtitleCrossingIntoTheNoticeAreaStays() {
        assertFalse(ownedByOtherArea(CoverBox(0.38f, 0.86f, 0.78f, 0.90f), 0, regions, owners))
        assertFalse(ownedByOtherArea(CoverBox(0.45f, 0.86f, 0.55f, 0.90f), 0, regions, owners))
    }

    @Test fun onlyOwnerAreasCount() {
        // Inside the phone's area, which is no owner here (its own shield handles it).
        assertFalse(ownedByOtherArea(CoverBox(0.62f, 0.80f, 0.70f, 0.83f), 0, regions, owners))
        // An area never owns text against itself.
        assertFalse(ownedByOtherArea(CoverBox(0.80f, 0.80f, 0.90f, 0.85f), 1, regions, owners))
    }
}
