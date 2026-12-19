package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * Button glyphs and CJK brackets the OCR reads on one frame and not the next
 * (user report, December 2026): they decide neither "did the line change?"
 * (canonicalTranslationKey) nor where the cover goes (coverLine), in any
 * language. Real letters of every script are never touched.
 */
class OcrDecorationsTest {
    @Test fun decorationSignsAreRecognisedAndLettersOfEveryScriptAreNot() {
        for (sign in listOf("🔺", "▲", "△", "■", "□", "○", "●", "✕", "✖", "⬛", "⭕", "🎮", "🔴", "《", "》", "「", "」",
            "『", "』", "【", "】", "〈", "〉", "｢", "｣", "→", "♪", "★", "❤️")) {
            assertTrue(isOcrDecorationOnly(sign), sign)
        }
        for (word in listOf("Merhaba", "سلام", "مرحبا", "สวัสดี", "Helló", "日本語", "한국어", "Привет", "שלום", "हिन्दी",
            "1", "OK", "￼", "x", "×")) {
            assertFalse(isOcrDecorationOnly(word), word)
        }
        // Punctuation round a sign is still only a sign; a letter next to it is not.
        assertTrue(isOcrDecorationOnly("」:"))
        assertTrue(isOcrDecorationOnly("(▲)"))
        assertFalse(isOcrDecorationOnly("《Mission"))
        assertFalse(isOcrDecorationOnly(":"))
    }

    @Test fun withoutDecorationsKeepsTheTextAndOnlyReplacesTheSigns() {
        assertEquals("Merhaba", withoutOcrDecorations("Merhaba"))
        assertEquals(" Press   to jump", withoutOcrDecorations("🔺Press ▲ to jump"))
        assertEquals(" Ezio ", withoutOcrDecorations("《Ezio》"))
        assertEquals("سلام  ", withoutOcrDecorations("سلام 🔺"))
        // An emoji ZWJ sequence or a sign with its variation selector is one run.
        assertEquals("a b", withoutOcrDecorations("a\uD83D\uDC68\u200D\uD83D\uDC69b"))
        assertEquals("x ", withoutOcrDecorations("x❤️"))
        // A lone surrogate is kept as it is (no crash).
        assertEquals("a\uD83D", withoutOcrDecorations("a\uD83D"))
    }

    @Test fun aGlyphOrBracketDoesNotMakeTheSameLineANewLineInAnyLanguage() {
        val pairs = listOf(
            "Press to continue" to "🔺 Press to continue",
            "Press to continue" to "Press ▲ to continue",
            "Ezio Auditore" to "《Ezio Auditore》",
            "The Shogun's castle" to "「The Shogun's castle」",
            "Hold to view" to "Hold ✕ to view",
            "Lucia: Let's go" to "Lucia: Let's go 🎮",
            "Find the key" to "【Find the key】",
        )
        for ((plain, decorated) in pairs) {
            assertEquals(canonicalTranslationKey(plain), canonicalTranslationKey(decorated), decorated)
            assertTrue(isOcrNoiseVariant(plain, decorated), decorated)
        }
        // Any language's text: the key ignores the signs only.
        for (text in listOf("سلام دوست من", "สวัสดีครับ", "Szia barátom", "Merhaba dostum", "こんにちは")) {
            assertEquals(canonicalTranslationKey(text), canonicalTranslationKey("《$text》 🔺"), text)
        }
        // A real change of words is still a change.
        assertNotEquals(canonicalTranslationKey("Press to continue"), canonicalTranslationKey("🔺 Press to cancel"))
        assertFalse(isOcrNoiseVariant("I can do it", "🔺 I can't do it"))
    }

    private fun box(left: Float, right: Float, top: Float = .80f, bottom: Float = .84f) = CoverBox(left, top, right, bottom)

    @Test fun aGlyphAtTheEdgeOfALineDoesNotMoveTheCover() {
        // "🔺 Press to continue": the glyph right beside the words was kept and stretched the box to the left.
        val words = listOf("🔺", "Press", "to", "continue")
        val boxes = listOf(box(.30f, .32f), box(.33f, .40f), box(.41f, .44f), box(.45f, .56f))
        assertEquals(1..3, strayNumberEdges(words, boxes))
        // At the end too, and a bracket read as a word of its own.
        assertEquals(0..1, strayNumberEdges(listOf("Ezio", "Auditore", "》"),
            listOf(box(.30f, .36f), box(.37f, .48f), box(.48f, .50f))))
        assertEquals(1..1, strayNumberEdges(listOf("「", "ストーリー", "」"),
            listOf(box(.30f, .32f), box(.32f, .45f), box(.45f, .47f))))
        // A number beside its words still stays ("Call 911"), and a glyph inside the line stays in it.
        assertNull(strayNumberEdges(listOf("Call", "911"), listOf(box(.40f, .46f), box(.47f, .52f))))
        assertNull(strayNumberEdges(listOf("Press", "▲", "to", "jump"),
            listOf(box(.30f, .37f), box(.38f, .40f), box(.41f, .44f), box(.45f, .52f))))
    }

    private fun element(text: String, left: Int, right: Int) = OcrElement(text, OcrRect(left, 800, right, 840), .9f)

    @Test fun theCoverLineIsTheSameWithOrWithoutTheGlyph() {
        val region = floatArrayOf(0f, 0f, 1f, 1f)
        val plain = OcrLine("Press to continue", OcrRect(330, 800, 560, 840), null,
            listOf(element("Press", 330, 400), element("to", 410, 440), element("continue", 450, 560)), .9f, 0f)
        val decorated = OcrLine("🔺 Press to continue 《》", OcrRect(300, 800, 600, 840), null,
            listOf(element("🔺", 300, 320), element("Press", 330, 400), element("to", 410, 440),
                element("continue", 450, 560), element("《》", 565, 600)), .9f, 0f)
        val a = coverLine(plain, 1000, 1000, region)!!
        val b = coverLine(decorated, 1000, 1000, region)!!
        assertEquals(a.box, b.box)
        assertEquals("Press to continue", b.text)
        assertEquals(canonicalTranslationKey(a.text), canonicalTranslationKey(b.text))
        // Persian, Arabic, Thai and Hungarian lines alike.
        for (words in listOf(listOf("سلام", "دوست"), listOf("مرحبا", "صديقي"), listOf("สวัสดี", "ครับ"), listOf("Szia", "barátom"))) {
            val clean = OcrLine(words.joinToString(" "), OcrRect(330, 800, 560, 840), null,
                listOf(element(words[0], 330, 440), element(words[1], 450, 560)), .9f, 0f)
            val withGlyph = OcrLine("▲ " + words.joinToString(" "), OcrRect(300, 800, 560, 840), null,
                listOf(element("▲", 300, 322), element(words[0], 330, 440), element(words[1], 450, 560)), .9f, 0f)
            assertEquals(coverLine(clean, 1000, 1000, region)!!.box, coverLine(withGlyph, 1000, 1000, region)!!.box, words[0])
        }
    }
}
