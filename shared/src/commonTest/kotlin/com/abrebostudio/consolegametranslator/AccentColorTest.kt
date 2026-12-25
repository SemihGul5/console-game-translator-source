package com.abrebostudio.consolegametranslator

import kotlin.test.*

class AccentColorTest {
    private fun argb(red: Int, green: Int, blue: Int) = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
    private val ground = argb(25, 39, 58)
    private val white = argb(225, 228, 230)
    private val blue = argb(102, 161, 196)
    private val red = argb(185, 59, 56)

    /** A word's box: three of every ten pixels its [ink], the rest the picture behind. */
    private fun word(text: String, ink: Int, back: Int = ground) = text to IntArray(400) { if (it % 10 < 3) ink else back }

    @Test fun colouredWordsInAWhiteLineAreOneRun() {
        // GTA V: "Get on Beverly's motorcycle." with the last two words in blue.
        val runs = readAccentRuns(listOf(word("Get", white), word("on", white), word("Beverly's", blue), word("motorcycle.", blue)))
        assertEquals(1, runs.size)
        assertEquals("Beverly's motorcycle", runs[0].phrase)
        assertTrue(colorDistance(runs[0].color, blue and 0xffffff) < 80)
        assertTrue(runs[0].color and 0xff > (runs[0].color shr 16) and 0xff)
        // Two colours: two runs.
        val two = readAccentRuns(listOf(word("Take", white), word("Lamar", blue), word("to", white), word("the", white),
            word("car.", red)))
        assertEquals(listOf("Lamar", "car"), two.map { it.phrase })
    }

    @Test fun aPaleNameInAnObjectiveIsColoured() {
        // GTA 6: "Follow Moses", the name in pale pink.
        val runs = readAccentRuns(listOf(word("Follow", white), word("Moses", argb(226, 190, 210))), pale = true)
        assertEquals(listOf("Moses"), runs.map { it.phrase })
        // White over the blue map (#c6cde6) is the video's tint.
        assertTrue(readAccentRuns(listOf(word("BRIEF", argb(198, 205, 232)), word("R1", white)), pale = true).isEmpty())
        // Off-white from the picture is no colour, nor is a pale word beside others as tinted.
        assertTrue(readAccentRuns(listOf(word("Follow", white), word("Moses", argb(225, 205, 212))), pale = true).isEmpty())
        assertTrue(readAccentRuns(listOf(word("Follow", argb(225, 205, 212)), word("Moses", argb(226, 190, 210))), pale = true).isEmpty())
    }

    @Test fun lineWithoutWhiteOrAllOneColourHasNoRuns() {
        assertTrue(readAccentRuns(listOf(word("Stop", white), word("the", white), word("car.", white))).isEmpty())
        // A yellow title: every word coloured, nothing to tell apart.
        val yellow = argb(240, 200, 60)
        assertTrue(readAccentRuns(listOf(word("MISSION", yellow), word("PASSED", yellow))).isEmpty())
        // Over a coloured picture no word is white: nothing is sure.
        val sky = argb(90, 160, 230)
        assertTrue(readAccentRuns(listOf(word("Go", sky, sky), word("home.", red))).isEmpty())
        assertTrue(readAccentRuns(listOf(word("Home.", red))).isEmpty())
    }

    @Test fun runsSettleOnceTwoReadsAgreeAndAreFoundByTheirLine() {
        val book = AccentBook()
        val line = "Stop the rival paparazzo."
        val runs = listOf(AccentRun("rival paparazzo", 0xe6423d))
        book.offer(line, runs)
        assertTrue(book.runsFor(line).isEmpty())
        book.offer("Stop the rival paparazzo", runs)
        assertTrue(book.isSettled(line))
        assertEquals(runs, book.runsFor(line))
        // A cover joining it with another line still finds it; a line that only shares a word does not.
        assertEquals(runs, book.runsFor("Lamar: Hurry up! Stop the rival paparazzo."))
        assertTrue(book.runsFor("The rival paparazzo is gone.").isEmpty())
        // Reads that disagree (a sign behind a word) settle nothing.
        val other = AccentBook()
        other.offer(line, runs)
        other.offer(line, listOf(AccentRun("rival paparazzo", 0x30d0f0)))
        other.offer(line, emptyList())
        other.offer(line, emptyList())
        assertFalse(other.isSettled(line))
        // A pale colour that wavers from read to read still settles (GTA 6's "dockyard").
        val dock = AccentBook()
        val search = "Search the dockyard for the Scoop containers"
        listOf(0xe697ae, 0xf9bed9, 0xf2a3bf).forEach { dock.offer(search, listOf(AccentRun("dockyard", it))) }
        assertTrue(dock.isSettled(search))
        // The clearest of the agreeing reads is kept, not the last ("Moses" in pink, then washed out to cream).
        val moses = AccentBook()
        listOf(0xe6a6b6, 0xfbe5c9).forEach { moses.offer("Follow Moses", listOf(AccentRun("Moses", it))) }
        assertEquals(0xe6a6b6, moses.runsFor("Follow Moses").single().color)
        book.clear()
        assertTrue(book.runsFor(line).isEmpty())
    }

    private fun coloured(text: String, spans: List<Map<String, Int>>) =
        spans.map { text.substring(it.getValue("start"), it.getValue("end")) }

    @Test fun thePhraseIsFoundInTheTranslationByItsStems() {
        val beverly = listOf(AccentRun("Beverly's motorcycle", 0x5db6e5))
        val text = "Beverly'nin motosikletine bin."
        val spans = accentSpans(text, beverly) { "Beverly'nin motosikleti" }
        assertEquals(listOf("Beverly'nin motosikletine"), coloured(text, spans))
        assertEquals(0x5db6e5, spans[0]["color"])
        // Another word order and case ending.
        val stop = "Rakip paparazziyi durdur."
        assertEquals(listOf("Rakip paparazziyi"),
            coloured(stop, accentSpans(stop, listOf(AccentRun("rival paparazzo", 0xe6423d))) { "rakip paparazzi" }))
        // While the phrase's translation is not ready, a name the translation keeps is found alone.
        assertEquals(listOf("Beverly'nin"), coloured(text, accentSpans(text, beverly) { null }))
        // Dotted and dotless i alike ("İstasyon" / "istasyona").
        val station = "Arabayı istasyona götür."
        assertEquals(listOf("istasyona"),
            coloured(station, accentSpans(station, listOf(AccentRun("station", 0xe6423d))) { "İstasyon" }))
    }

    @Test fun aTermColouredInCapitalsIsNotColouredWhereItIsWrittenPlainly() {
        val runs = listOf(AccentRun("MEDALLIONS", 0xf0e080))
        val tip = "MADALYONLAR ve BONCUKLAR. Madalyonlar daha nadirdir."
        assertEquals(listOf("MADALYONLAR"), coloured(tip, accentSpans(tip, runs) { "MADALYONLAR" }))
        // The translation has it in small letters only: there it is.
        val plain = "Madalyonlar ve boncuklar."
        assertEquals(listOf("Madalyonlar"), coloured(plain, accentSpans(plain, runs) { "MADALYONLAR" }))
    }

    @Test fun nothingIsColouredWithoutASureMatch() {
        val runs = listOf(AccentRun("the car", 0xe6423d))
        // Only a short word in common ("bir"): no colour rather than a wrong one.
        assertTrue(accentSpans("Bir dakika bekle.", runs) { "bir araba" }.isEmpty())
        // Stems that only share a beginning ("motorcycle" / "motosiklet") are no match.
        assertTrue(accentSpans("Motosiklete bin.", listOf(AccentRun("motorcycle", 0x5db6e5))) { null }.isEmpty())
        assertTrue(accentSpans("", runs) { "araba" }.isEmpty())
    }

    @Test fun spansOfBothKindsMergeInOrderWithoutOverlap() {
        val speaker = listOf(mapOf("start" to 0, "end" to 6, "color" to 1))
        val accents = listOf(mapOf("start" to 20, "end" to 25, "color" to 2), mapOf("start" to 3, "end" to 9, "color" to 3))
        assertEquals(listOf(0 to 6, 20 to 25), mergeColorSpans(speaker, accents).map { it["start"] to it["end"] })
    }
}
