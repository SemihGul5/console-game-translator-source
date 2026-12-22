package com.abrebostudio.consolegametranslator

import kotlin.test.*

class InlineIconsTest {
    private fun word(text: String, left: Int, top: Int = 100) = IconWord(left, top, left + text.length * 10, top + 20, text)

    @Test fun aSymbolInASentenceIsFoundWithTheWordsBeforeIt() {
        // GTA 6: "An advanced tracker [●] flashes when it's about to trigger."
        val row = listOf(word("An", 0), word("advanced", 25), word("tracker", 110), word("flashes", 216), word("when", 291))
        val gaps = inlineIconGaps(row, 1000, 500)
        assertEquals(listOf("advanced tracker"), gaps.map { it.second })
        assertTrue(gaps.single().first.left >= 180 && gaps.single().first.right <= 216)
        // The symbol at the start of a wrapped row: the anchor goes on from the row above.
        val wrapped = listOf(word("This", 0, 70), word("Zorrusso", 45, 70), word("has", 130, 70), word("an", 165, 70),
            word("advanced", 190, 70), word("tracker", 0), word("installed.", 106), word("It", 211))
        assertEquals(listOf("advanced tracker"), inlineIconGaps(wrapped, 1000, 500).map { it.second })
        // Words close together, a new sentence after the gap, a button's tip, a speaker's line: no symbol.
        assertTrue(inlineIconGaps(listOf(word("An", 0), word("advanced", 25), word("tracker", 110)), 1000, 500).isEmpty())
        assertTrue(inlineIconGaps(listOf(word("Go", 0), word("there.", 25), word("Then", 120)), 1000, 500).isEmpty())
        assertTrue(inlineIconGaps(listOf(word("Press", 0), word("to", 90), word("use", 115)), 1000, 500).isEmpty())
        assertTrue(inlineIconGaps(listOf(word("Cal:", 0), word("the", 45), word("tracker", 115)), 1000, 500).isEmpty())
    }

    @Test fun theSymbolGoesWhereThePackKeptItsCodeOrAfterTheAnchorsTranslation() {
        val never: (String) -> String? = { null }
        // The pack's Turkish kept the space of the game's symbol code before the comma.
        assertEquals("Gelişmiş takip cihazı $ICON_PLACEHOLDER, tetiklenmek üzereyken yanıp söner.",
            placeSymbols("Gelişmiş takip cihazı , tetiklenmek üzereyken yanıp söner.", listOf("advanced tracker"), never, waited = { 0 }))
        // No such space: after the anchor's own translation, found by its stems.
        assertEquals("Gelişmiş takip cihazı $ICON_PLACEHOLDER tetiklenmek üzereyken yanıp söner.",
            placeSymbols("Gelişmiş takip cihazı tetiklenmek üzereyken yanıp söner.", listOf("advanced tracker"),
                { "gelişmiş takip cihazı" }, waited = { 0 }))
        // The pack cut the line at the symbol ("…advanced tracker" | "installed. …"): right after that part's translation.
        assertEquals("Bu Zorrusso'da gelişmiş takip cihazı $ICON_PLACEHOLDER var. Çok yavaş sürerseniz konumunuzu polise bildirir.",
            placeSymbols("Bu Zorrusso'da gelişmiş takip cihazı var. Çok yavaş sürerseniz konumunuzu polise bildirir.",
                listOf("advanced tracker"), never, waited = { 0 }, packEnd = { "Bu Zorrusso'da gelişmiş takip cihazı" }))
        // Its translation not there yet: wait (no symbol for now), then at the start.
        assertNull(placeSymbols("Takip cihazı yanıp söner.", listOf("advanced tracker"), never, waited = { 0 }))
        assertEquals("$ICON_PLACEHOLDER Takip cihazı yanıp söner.",
            placeSymbols("Takip cihazı yanıp söner.", listOf("advanced tracker"), never, waited = { 99 }))
    }

    @Test fun thePackFindsThePartOfALineCutAtASymbol() {
        // GTA 6's pack: the whole line and its two parts around the tracker symbol, as rows of their own.
        val memory = GameTranslationMemory.parse("gta6", "en", "tr", """{"game":"gta6","source":"en","target":"tr","entries":[
            {"id":"afe0","english":"This Zorrusso has an advanced tracker installed. It will ping your location to the cops if you drive too slowly.",
             "turkish":"Bu Zorrusso'da gelişmiş takip cihazı var. Çok yavaş sürerseniz konumunuzu polise bildirir."},
            {"id":"afe1","english":"This Zorrusso has an advanced tracker","turkish":"Bu Zorrusso'da gelişmiş takip cihazı"},
            {"id":"afe2","english":"installed. It will ping your location to the cops if you drive too slowly.",
             "turkish":"var. Çok yavaş sürerseniz konumunuzu polise bildirir."}]}""")!!
        assertEquals("Bu Zorrusso'da gelişmiş takip cihazı", memory.findExact("This Zorrusso has an advanced tracker")?.target)
    }

    @Test fun aColouredIconIsNoButton() {
        // A red disc with a white ring in it (GTA 6's tracker) is not the circle button.
        val size = 24
        val icon = IntArray(size * size) { i ->
            val x = i % size - 11.5
            val y = i / size - 11.5
            val d = kotlin.math.hypot(x, y)
            when {
                d > 11 -> 0xFF181818.toInt()
                kotlin.math.abs(d - 5.5) < 1.2 -> 0xFFF0F0F0.toInt()
                else -> 0xFFD03030.toInt()
            }
        }
        assertNull(classifyButtonGlyph(icon, size, size))
    }
}
