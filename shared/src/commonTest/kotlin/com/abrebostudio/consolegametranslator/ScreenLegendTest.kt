package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** Elden Ring's menus on the test bench (tool/screen_text_lab, 15 Dec): legends, lists, heading icons and menu looks. */
class ScreenLegendTest {
    /** A line of [words], each 0.05 wide with a 0.01 gap, at [top]. */
    private fun line(vararg words: String, left: Float = 0.1f, top: Float = 0.9f): CoverWordLine {
        var x = left
        val boxes = words.map { word ->
            val width = 0.01f * word.length
            CoverWord(word, CoverBox(x, top, x + width, top + 0.03f)).also { x += width + 0.01f }
        }
        return CoverWordLine(CoverLine(words.joinToString(" "), boxes.map { it.box }.reduce(CoverBox::union)), boxes)
    }

    @Test fun aLegendRowGivesOneLabelPerButtonWithoutTheButtons() {
        // "Ⓐ:OK Ⓑ:Back Ⓧ:Remove Ⓨ:Switch view (right) ⌗:Simple view" as Vision read it.
        val units = legendUnits(line("A:OK", ":Back", "x", ":Remove", ":Switch", "view", "(right)", "TF", ":Simple", "view"))!!
        assertEquals(listOf("OK", "Back", "Remove", "Switch view (right)", "Simple view"), units.map { it.text })
        assertTrue(units.all { it.prompt })
        // The cover starts after the button: "OK" is the right half of "A:OK".
        val ok = units.first().box
        assertTrue(ok.left > 0.1f + 0.04f * 0.4f, "$ok")
    }

    @Test fun aSignBeforeAColonIsAButtonToo() {
        assertEquals(listOf("Map"), legendUnits(line("•:", "Map"))!!.map { it.text })
        assertEquals(listOf("Back"), legendUnits(line("®", ":Back"))!!.map { it.text })
    }

    @Test fun speakersTimesAndSentencesAreNoLegend() {
        assertNull(legendUnits(line("Cal:", "Go", "now")))
        assertNull(legendUnits(line("Lucia:", "Hey")))
        assertNull(legendUnits(line("12:30")))
        assertNull(legendUnits(line("Objective:", "Reach", "the", "dock")))
        // A GTA prompt with its button between the words keeps the old path (icons from the gap).
        assertNull(legendUnits(line("Press", "to", "open", "the", "door")))
        assertEquals(0, legendLabelCount("Hold L2 to aim"))
    }

    @Test fun aHintSentenceAfterAButtonIsNoLegend() {
        // Lies of P: "•: Select upper belt / Press and hold to select the" / "first slot".
        assertNull(legendUnits(line("•:", "Select", "upper", "belt", "/", "Press", "and", "hold", "to", "select", "the")))
        assertEquals("Select upper belt", withoutLeadingIcon(line("•:", "Select", "upper", "belt")).line.text)
    }

    @Test fun legendLabelsAreCounted() {
        assertEquals(1, legendLabelCount("Select slot to equip A:OК"))
        assertEquals(2, legendLabelCount(":Switch view (right) TF :Simple view"))
        assertEquals(1, legendLabelCount(":Help"))
        assertEquals(0, legendLabelCount("Equipment"))
    }

    @Test fun aStackOfShortLabelsIsAList() {
        val rows = listOf("Vigor", "Mind", "Endurance", "Strength").mapIndexed { i, w -> line(w, top = 0.2f + i * 0.04f) }
        // Their values ("15", "10", …) stand right of them on the same rows.
        val values = rows.map { CoverBox(0.8f, it.line.box.top, 0.82f, it.line.box.bottom) }
        assertEquals(listOf("Vigor", "Mind", "Endurance", "Strength"), listRowUnits(rows, values)!!.map { it.text })
        // Not prompt labels: a pack line still gets its icons back.
        assertTrue(listRowUnits(rows, values)!!.none { it.prompt })
        val level = listOf(line("Level", top = 0.1f), line("Runes", "Held", top = 0.14f))
        assertNotNull(listRowUnits(level, level.map { CoverBox(0.8f, it.line.box.top, 0.82f, it.line.box.bottom) }))
        // Without values the stack is a sign's or a tile's lines ("RACE FANS / WELCOME"): one text.
        assertNull(listRowUnits(rows))
        assertNull(listRowUnits(listOf(line("RACE", "FANS", top = 0.1f), line("WELCOME", top = 0.14f))))
    }

    @Test fun sentencesAndInstructionsAreNoList() {
        assertNull(listRowUnits(listOf(line("Follow", "the", "plane", top = 0.1f), line("to", "the", "airport.", top = 0.14f))))
        assertNull(listRowUnits(listOf(line("Hold", "L2", "to", "aim", top = 0.1f), line("Press", "R2", "to", "shoot", top = 0.14f))))
        assertNull(listRowUnits(listOf(line("You", "can", "change", "the", "radio", top = 0.1f), line("station", "now.", top = 0.14f))))
        assertNull(listRowUnits(listOf(line("Vigor", top = 0.1f))))
        // A product's label in the world (CouchSubs gta6-n2-boya): mixed sizes, centred.
        val big = CoverWordLine(CoverLine("RIMM", CoverBox(0.305f, 0.78f, 0.368f, 0.817f)), emptyList())
        val small = CoverWordLine(CoverLine("PAINT", CoverBox(0.305f, 0.814f, 0.362f, 0.84f)), emptyList())
        val tiny = CoverWordLine(CoverLine("READY TO USE", CoverBox(0.311f, 0.961f, 0.371f, 0.98f)), emptyList())
        assertNull(listRowUnits(listOf(big, small, tiny), listOf(CoverBox(0.5f, 0.78f, 0.6f, 0.817f))))
    }

    @Test fun anIconReadBeforeAHeadingIsDropped() {
        assertEquals("Character Status", withoutLeadingIcon(line("R", "Character", "Status")).line.text)
        assertEquals("Base Stats", withoutLeadingIcon(line("mn", "Base", "Stats")).line.text)
        assertEquals("Defense Power", withoutLeadingIcon(line("?", "Defense", "Power")).line.text)
        val dropped = withoutLeadingIcon(line("R", "Character", "Status"))
        assertTrue(dropped.line.box.left > 0.1f + 0.01f)
        // Real words stay.
        assertEquals("A New Hope", withoutLeadingIcon(line("A", "New", "Hope")).line.text)
        assertEquals("VS Strike", withoutLeadingIcon(line("VS", "Strike")).line.text)
        assertEquals("1 Passive Effects", withoutLeadingIcon(line("1", "Passive", "Effects")).line.text)
        assertEquals("Go to the dock", withoutLeadingIcon(line("Go", "to", "the", "dock")).line.text)
        // CouchSubs gta6-telefon-araba: "Ha" is a word.
        assertEquals("Ha I'll try not to", withoutLeadingIcon(line("Ha", "I'll", "try", "not", "to")).line.text)
        assertEquals("Jason only", withoutLeadingIcon(line("J", "Jason", "only")).line.text)
    }

    @Test fun aCounterBesideALabelStaysOutOfItsCover() {
        // GTA 6 on the iPad: "SCORE" read with its live counter now and then.
        assertEquals("SCORE", withoutEdgeNumbers(line("SCORE", "51")).line.text)
        assertEquals("SCORE", withoutEdgeNumbers(line("SCORE", "53/", "100")).line.text)
        assertEquals("Accuracy", withoutEdgeNumbers(line("68%", "Accuracy")).line.text)
        val score = withoutEdgeNumbers(line("SCORE", "51"))
        assertTrue(score.line.box.right < line("SCORE", "51").line.box.right)
        // Numbers inside a label, a lone number and labels with letters in their number stay.
        assertEquals("Wait 5 minutes", withoutEdgeNumbers(line("Wait", "5", "minutes")).line.text)
        assertEquals("67 / 100", withoutEdgeNumbers(line("67", "/", "100")).line.text)
        assertEquals("Foot Soldier Cap x1", withoutEdgeNumbers(line("Foot", "Soldier", "Cap", "x1")).line.text)
        // A measure stays whole: its unit never stays alone (GPS "Turn Right" over "251 ft").
        assertEquals("251 ft", withoutEdgeNumbers(line("251", "ft")).line.text)
        assertEquals("12:00 pm", withoutEdgeNumbers(line("12:00", "pm")).line.text)
    }

    @Test fun aCounterReadAsItsOwnLineBesideALabelStaysOutToo() {
        // GTA 6 on the iPad, OCR 2 at the right: "SCORE" and "63/ 100" read as two lines of one row.
        fun ocrLine(text: String, left: Int, right: Int): OcrLine {
            val words = text.split(' ')
            var x = left
            val step = (right - left) / words.size
            val elements = words.map { w -> OcrElement(w, OcrRect(x, 100, x + step - 6, 128), 0.9f).also { x += step } }
            return OcrLine(text, OcrRect(left, 100, right, 128), null, elements, 0.9f, 0f)
        }
        val blocks = listOf(OcrTextBlock("SCORE", OcrRect(20, 100, 110, 128), listOf(ocrLine("SCORE", 20, 110))),
            OcrTextBlock("63/ 100", OcrRect(125, 100, 230, 128), listOf(ocrLine("63/ 100", 125, 230))))
        val units = areaCoverUnits(blocks, blocks, 400, 300, floatArrayOf(0.75f, 0.7f, 0.22f, 0.2f), subtitleRegion = false).units
        assertEquals(listOf("SCORE"), units.map { it.text })
    }

    @Test fun aMenuNeedsItsLayout() {
        val page = listOf("Equipment", "Vigor", "Mind", "Endurance", "Strength", "Dexterity", "Intelligence", "Faith",
            "Arcane", "Poise", "Discovery")
        // A page of short lines alone is no menu (a phone chat's bubbles are short lines too).
        assertFalse(menuLayoutHits(page))
        assertTrue(menuLayoutHits(listOf("Select slot to equip A:OK", ":Back")))
        // A few HUD lines and a subtitle are no menu page.
        assertFalse(menuLayoutHits(listOf("Lucia: We gotta go.", "Follow the plane", "$1,250", "12:30")))
    }

    @Test fun aBlurredBackdropWithSeveralTextGroupsLooksLikeAMenu() {
        val w = ScreenScan.WIDTH
        val h = ScreenScan.HEIGHT
        // Flat dark frame with three blocks of stripes (text-like tiles) far apart.
        val luma = IntArray(w * h) { 30 }
        for ((bx, by) in listOf(40 to 40, 300 to 160, 520 to 300)) for (y in by until by + 20) for (x in bx until bx + 60)
            luma[y * w + x] = if ((x / 2) % 2 == 0) 230 else 20
        val look = ScreenScan.look(luma)
        assertTrue(look.textGroups >= 3, "groups ${look.textGroups}")
        assertTrue(look.menuBackdrop, "calm ${look.calmShare}")
        // The same text over a busy scene (noise everywhere) is no menu backdrop.
        val busy = IntArray(w * h) { i -> if (((i % w) / 3 + (i / w) / 3) % 2 == 0) 200 else 40 }
        assertFalse(ScreenScan.look(busy).menuBackdrop)
    }
}
