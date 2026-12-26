package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Test

class FreshInstallTest {
    @Test fun aNewInstallStartsWithBothOn() =
        assertEquals(listOf("screen_text", "speaker_colors"), FreshInstall.switchOn(emptySet(), 5, 5))

    @Test fun anUpdateChangesNothing() =
        assertEquals(emptyList<String>(), FreshInstall.switchOn(emptySet(), 5, 9))

    @Test fun aSavedChoiceStays() =
        assertEquals(listOf("speaker_colors"), FreshInstall.switchOn(setOf("screen_text", "font_size"), 5, 5))
}
