package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurkishDubbingTest {
    private var clock = 0L
    private val tracker = DubbingLineTracker({ clock })

    @Test fun sameSubtitleIsSpokenOnce() {
        assertEquals(listOf(SpokenLine("Buraya gel, hemen!", "Lucia")),
            tracker.newLines(0, "Lucia: Buraya gel, hemen!", "Lucia"))
        clock += 500
        assertTrue(tracker.newLines(0, "Lucia: Buraya gel, hemen!", "Lucia").isEmpty())
        // OCR'nin bir harf oynatması yeni satır sayılmaz.
        assertTrue(tracker.newLines(0, "Lucia: Buraya gel hemen!", "Lucia").isEmpty())
    }

    @Test fun growingLineSpeaksOnlyTheNewPart() {
        tracker.newLines(0, "Jason: Bunu yapmak zorunda değiliz")
        clock += 300
        assertEquals(listOf(SpokenLine("ama başka yolumuz da yok.", "Jason")),
            tracker.newLines(0, "Jason: Bunu yapmak zorunda değiliz, ama başka yolumuz da yok."))
        // Yarım okunan eski hali okunmaz.
        assertTrue(tracker.newLines(0, "Jason: Bunu yapmak zorunda").isEmpty())
    }

    @Test fun repeatedLineIsSpokenAgainAfterAPause() {
        tracker.newLines(0, "Hadi gidelim.")
        clock += 25_000
        assertEquals(listOf(SpokenLine("Hadi gidelim.")), tracker.newLines(0, "Hadi gidelim."))
    }

    @Test fun twoSpeakersAndDashTurns() {
        assertEquals(listOf(SpokenLine("Neredesin?", "Lucia"), SpokenLine("Yoldayım.", "Jason")),
            tracker.newLines(0, "Lucia: Neredesin?\nJason: Yoldayım."))
        assertEquals(listOf(SpokenLine("Gidelim.", null, true), SpokenLine("Bekle!", null, true)),
            tracker.newLines(1, "- Gidelim.\n- Bekle!"))
    }

    @Test fun areasAreTrackedSeparately() {
        tracker.newLines(0, "Kapıyı aç.")
        assertEquals(1, tracker.newLines(1, "Kapıyı aç.").size)
    }

    @Test fun castGivesNamesAGenderedVoiceAndKeepsIt() {
        val cast = VoiceCast()
        val lucia = cast.voiceFor(SpokenLine("x", "LUCIA"))
        val jason = cast.voiceFor(SpokenLine("x", "Jason"))
        assertTrue(lucia.female)
        assertFalse(jason.female)
        assertEquals(lucia, cast.voiceFor(SpokenLine("y", "Lucia")))
        // Adı bilinmeyen karakter varsayılan olarak erkek sesiyle konuşur.
        assertFalse(cast.voiceFor(SpokenLine("x", "Boomer Xyz")).female)
        val restored = VoiceCast.fromJson(cast.toJson(), false)
        assertEquals(lucia, restored.voiceFor(SpokenLine("z", "Lucia")))
    }

    @Test fun unknownGenderSettingMovesUnknownNamesAndNarrator() {
        val cast = VoiceCast()
        cast.voiceFor(SpokenLine("x", "Zork"))
        cast.voiceFor(SpokenLine("x", "Jason"))
        cast.setUnknownGender(true)
        assertTrue(cast.voiceFor(SpokenLine("x", "Zork")).female)
        assertFalse(cast.voiceFor(SpokenLine("x", "Jason")).female)
        assertTrue(cast.voiceFor(SpokenLine("x")).female)
        assertTrue(VoiceCast.fromJson(null, true).narrator.female)
    }

    @Test fun nameGenderFoldsTurkishLetters() {
        assertEquals(true, NameGender.guess("AYŞE"))
        assertEquals(false, NameGender.guess("Dre'Quan"))
        assertEquals(null, NameGender.guess("Final Chapter"))
    }
}
