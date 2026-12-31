package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateInterruptionTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `an update right after the last mark interrupted a game`() {
        assertTrue(UpdateInterruption.interrupted(now, now))
        assertTrue(UpdateInterruption.interrupted(now - UpdateInterruption.WRITE_INTERVAL_MS - 10_000, now))
        assertTrue(UpdateInterruption.interrupted(now - UpdateInterruption.FRESH_MS, now))
    }

    @Test
    fun `an update without a running game stays silent`() {
        assertFalse(UpdateInterruption.interrupted(0L, now))
        assertFalse(UpdateInterruption.interrupted(now - UpdateInterruption.FRESH_MS - 1, now))
        assertFalse("clock set back", UpdateInterruption.interrupted(now + 1, now))
    }

    @Test
    fun `a session marks its time at once and then every half minute`() {
        assertTrue(UpdateInterruption.shouldWrite(0L, now))
        assertFalse(UpdateInterruption.shouldWrite(now, now + 3_000))
        assertTrue(UpdateInterruption.shouldWrite(now, now + UpdateInterruption.WRITE_INTERVAL_MS))
        assertTrue("clock set back", UpdateInterruption.shouldWrite(now, now - 1))
    }

    @Test
    fun `the notice exists in every interface language`() {
        val source = File("src/main/kotlin/com/abrebostudio/consolegametranslator/AppUiLanguage.kt").readText()
        // Turkish is the key itself; "system" is not a language.
        val translations = AppUiLanguage.preferences.size - 2
        for (text in listOf("Uygulama güncellemesi", "Uygulama güncellendi", "Oyuna dönmek için dokun.")) {
            assertEquals(text, translations, source.split("\"$text\" to \"").size - 1)
        }
    }
}
