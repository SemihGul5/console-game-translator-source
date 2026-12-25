package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** Lies of P on the iPad (15 Dec log): the rune counter and the speaker's name over the line. */
class SubtitleHeaderTest {
    private val region = floatArrayOf(0.2f, 0.75f, 0.6f, 0.25f)
    private val w = 1152
    private val h = 270

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrLine {
        val box = OcrRect(left, top, right, bottom)
        val words = text.split(' ')
        var x = left
        val step = (right - left) / words.size
        val elements = words.map { word -> OcrElement(word, OcrRect(x, top, x + step - 4, bottom), 0.9f).also { x += step } }
        return OcrLine(text, box, null, elements, 0.9f, 0f)
    }

    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        OcrRect(lines.minOf { it.boundingBox!!.left }, lines.minOf { it.boundingBox!!.top },
            lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())

    private fun text(read: SubtitleHeadedRead) = readingOrderLines(read.blocks).joinToString(" ") { it.text }

    @Test fun aNameOverTheLineIsTheSpeakerAndTheCounterGoes() {
        // "Nameless Puppet" (27 px tall), a gap of about two lines, then the line; the rune counter at the right.
        val read = subtitleHeadedRead(listOf(
            block(line("Nameless Puppet", 480, 20, 680, 47)),
            block(line("1,320", 1050, 22, 1120, 45)),
            block(line("You can become a real human. Come to me, my son.", 330, 100, 830, 127)),
        ), w, h, region)
        assertEquals("Nameless Puppet", read.speaker)
        assertEquals("You can become a real human. Come to me, my son.", text(read))
    }

    @Test fun aNameInCapitalsRightOverTheLineIsTheSpeaker() {
        // AC Valhalla: "EIVOR" close above the line, centred.
        fun read(name: String, said: String, left: Int = 540) = subtitleHeadedRead(listOf(block(
            line(name, left, 100, left + 70, 127), line(said, 420, 133, 730, 160))), w, h, region)
        val eivor = read("EIVOR", "Ah, I feel better. Stronger.")
        assertEquals("EIVOR", eivor.speaker)
        assertEquals("Ah, I feel better. Stronger.", text(eivor))
        // A shout before more of the same subtitle, a line in capitals, a word at the left, an interface word.
        assertNull(read("STOP!", "You can't go in there, sir.").speaker)
        assertNull(read("LUCIA", "WE GOTTA GO RIGHT NOW").speaker)
        assertNull(read("EIVOR", "Ah, I feel better. Stronger.", left = 425).speaker)
        assertNull(read("PAUSED", "Ah, I feel better. Stronger.").speaker)
    }

    @Test fun atAFixedPlaceTheNameJoinsItsLine() {
        val blocks = listOf(block(line("EIVOR", 540, 100, 610, 127), line("Ah, I feel better. Stronger.", 420, 133, 730, 160)))
        val joined = withNameInLine(subtitleHeadedRead(blocks, w, h, region), blocks)
        assertNull(joined.speaker)
        assertEquals("EIVOR: Ah, I feel better. Stronger.", text(joined))
        // GTA 6's own form is not touched.
        val gta = listOf(block(line("Jason: What now?", 400, 100, 700, 127)))
        assertEquals("Jason: What now?", text(withNameInLine(subtitleHeadedRead(gta, w, h, region), gta)))
    }

    @Test fun aCounterGoesEvenWithoutAName() {
        val read = subtitleHeadedRead(listOf(
            block(line("You can become a real human.", 330, 100, 830, 127)),
            block(line("1,320", 1050, 98, 1120, 125)),
        ), w, h, region)
        assertNull(read.speaker)
        assertEquals("You can become a real human.", text(read))
        // A read of only a number stays as it is.
        assertEquals("1987", text(subtitleHeadedRead(listOf(block(line("1987", 500, 100, 560, 127))), w, h, region)))
    }

    @Test fun inlineSpeakersAndCloseTwoLineSubtitlesStay() {
        // GTA: "Lucia: …" on the line itself.
        val inline = subtitleHeadedRead(listOf(block(line("Lucia: We gotta go.", 400, 100, 700, 127))), w, h, region)
        assertNull(inline.speaker)
        // Two lines of one subtitle stand close: the first is no name even when it reads like one.
        val close = subtitleHeadedRead(listOf(block(
            line("Jason Duval", 450, 100, 650, 127),
            line("is the one we want, believe me.", 380, 132, 760, 159),
        )), w, h, region)
        assertNull(close.speaker)
        assertEquals("Jason Duval is the one we want, believe me.", text(close))
        // A sentence on top is no name.
        val sentence = subtitleHeadedRead(listOf(
            block(line("Come on.", 480, 20, 580, 47)),
            block(line("We have to leave before they find us.", 330, 100, 830, 127)),
        ), w, h, region)
        assertNull(sentence.speaker)
    }
}

/** Lies of P on the iPad (15 Dec log): OCR's misreadings of a line already translated reuse its translation. */
class SimilarCachedTranslationTest {
    private fun cache(vararg lines: Pair<String, String>) =
        LinkedHashMap<String, String>().apply { lines.forEach { (en, tr) -> put(canonicalTranslationKey(en), tr) } }

    private fun reuse(cache: Map<String, String>, read: String) = similarCachedTranslation(cache, canonicalTranslationKey(read))?.second

    @Test fun misreadLettersReuseTheTranslation() {
        val known = cache("Nameless Puppet" to "İsimsiz Kukla",
            "You can become a real human. Come to me, my son." to "Gerçek bir insan olabilirsin. Bana gel oğlum.")
        assertEquals("İsimsiz Kukla", reuse(known, "Nameless Pupps"))
        assertEquals("İsimsiz Kukla", reuse(known, "lameless Purgpet"))
        assertEquals("İsimsiz Kukla", reuse(known, "ameless Puppet"))
        assertEquals("Gerçek bir insan olabilirsin. Bana gel oğlum.", reuse(known, "You ean become a real human. Come to me, my son."))
        assertEquals("Gerçek bir insan olabilirsin. Bana gel oğlum.", reuse(known, "You can become aireal human. Come to me, my son."))
    }

    @Test fun meaningChangesAreNoMisreadings() {
        val known = cache("Thank you, sir." to "Teşekkürler efendim.", "Wait for 5 minutes here." to "Burada 5 dakika bekle.",
            "I can help you with the Grand Covenant." to "Büyük Ahit konusunda sana yardım edebilirim.",
            "Go to the bridge" to "Köprüye git")
        assertNull(reuse(known, "Thank you, son."))
        assertNull(reuse(known, "Wait for 6 minutes here."))
        assertNull(reuse(known, "I can't help you with the Grand Covenant."))
        assertNull(reuse(known, "Go to the ridge now"))
        assertNull(reuse(known, "Namd"))
        assertNull(reuse(cache("Yes sir" to "Evet efendim"), "Yes sire"))
    }
}

/** GTA 6 on the iPad (15 Dec log): a plate read alone and echoed by the engine is no translation. */
class EchoTest {
    @Test fun aTurkishDottedEchoIsNoTranslation() {
        assertTrue(isUntranslatedEcho("UAPID", "UAPİD"))
        assertTrue(isUntranslatedEcho("Iris", "İris"))
        assertFalse(isUntranslatedEcho("STOP!", "DUR!"))
    }

    @Test fun aWaypointDistanceUnderTheLineIsNoPartOfIt() {
        val region = floatArrayOf(0.2f, 0.75f, 0.6f, 0.25f)
        fun line(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrLine {
            val words = text.split(' ')
            var x = left
            val step = (right - left) / words.size
            val elements = words.map { w -> OcrElement(w, OcrRect(x, top, x + step - 4, bottom), 0.9f).also { x += step } }
            return OcrLine(text, OcrRect(left, top, right, bottom), null, elements, 0.9f, 0f)
        }
        fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text }, OcrRect(lines.minOf { it.boundingBox!!.left },
            lines.minOf { it.boundingBox!!.top }, lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())
        fun text(read: SubtitleHeadedRead) = readingOrderLines(read.blocks).joinToString(" ") { it.text }
        // On a line of its own, with its icon read as a sign.
        assertEquals("Final Chapter: Uh-huh... hang on...", text(subtitleHeadedRead(listOf(block(
            line("Final Chapter: Uh-huh... hang on...", 400, 100, 760, 127), line("* 11M", 560, 135, 610, 160))), 1152, 270, region)))
        // Glued after the sentence.
        assertEquals("Jason: I'm Jason, Kyle's taking a sick day.", text(subtitleHeadedRead(listOf(block(
            line("Jason: I'm Jason, Kyle's taking a sick day. ≥ 11M", 300, 100, 860, 127))), 1152, 270, region)))
        // A number inside a sentence stays.
        assertEquals("Meet me at 5 pm", text(subtitleHeadedRead(listOf(block(line("Meet me at 5 pm", 400, 100, 700, 127))), 1152, 270, region)))
    }
}
