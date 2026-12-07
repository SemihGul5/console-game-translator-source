package com.abrebostudio.consolegametranslator

import kotlin.test.*

class SpeakerColorTest {
    private fun argb(red: Int, green: Int, blue: Int) = (0xff shl 24) or (red shl 16) or (green shl 8) or blue

    /** A name's box: [glyphs] of every ten pixels in [ink], the rest the picture behind. */
    private fun box(ink: Int, ground: Int, glyphs: Int = 3, size: Int = 400) =
        IntArray(size) { if (it % 10 < glyphs) ink else ground }

    @Test fun aColouredNameOverTheGameIsReadInItsColour() {
        val pink = argb(250, 120, 180)
        val color = labelInkColor(box(pink, argb(30, 28, 35)), box(argb(235, 235, 235), argb(30, 28, 35)))
        assertNotNull(color)
        assertTrue(colorDistance(color!!, pink and 0xffffff) < 30)
        // Dimmed by the video, it comes back at the game's brightness.
        val dim = labelInkColor(box(argb(150, 70, 110), argb(20, 20, 20)), null)!!
        assertTrue(maxOf((dim shr 16) and 0xff, (dim shr 8) and 0xff, dim and 0xff) >= 220)
    }

    @Test fun whiteNamesAndThePictureBehindGetNoColour() {
        // A white name (another game): no colour, the line is drawn as before.
        assertNull(labelInkColor(box(argb(240, 240, 240), argb(25, 25, 25)), null))
        // A white name over blue sky: the blue is the sky's, the words after it are as blue.
        val sky = argb(90, 160, 230)
        assertNull(labelInkColor(box(argb(245, 245, 245), sky, glyphs = 2), box(argb(245, 245, 245), sky, glyphs = 2)))
        // Too little to read.
        assertNull(labelInkColor(IntArray(4) { argb(250, 120, 180) }, null))
    }

    @Test fun aColourCountsOnceTwoReadsAgree() {
        val book = SpeakerColorBook()
        book.offer("Lucia", 0xf078b4)
        assertNull(book.colorOf("Lucia"))
        // An odd read (a sign behind the name) does not settle it.
        book.offer("Lucia", 0x30d0f0)
        assertNull(book.colorOf("lucia"))
        book.offer("LUCIA ", 0xf47cb0)
        val settled = book.colorOf("Lucia")!!
        assertTrue(colorDistance(settled, 0xf078b4) < 10)
        assertTrue(book.isSettled("lucia"))
        // Settled colours stay for the session.
        book.offer("Lucia", 0x30d0f0)
        book.offer("Lucia", 0x30d0f0)
        assertEquals(settled, book.colorOf("Lucia"))
        book.clear()
        assertNull(book.colorOf("Lucia"))
    }

    @Test fun spansMarkEachKnownSpeakerAtTheStartOfALine() {
        val colors = mapOf("lucia" to 0xf078b4, "devil's dozen contact" to 0x40c0ff)
        val colorOf = { name: String -> colors[name.lowercase()] }
        assertEquals(listOf(mapOf("start" to 0, "end" to 6, "color" to 0xf078b4)),
            speakerColorSpans("Lucia: Evet.", colorOf))
        val two = "Lucia: Evet.\nJason: Tamam.\nDevil's Dozen Contact: Dinle."
        val spans = speakerColorSpans(two, colorOf)
        assertEquals(2, spans.size)
        assertEquals("Devil's Dozen Contact:", two.substring(spans[1]["start"]!!, spans[1]["end"]!!))
        // Not inside a line, and nothing for unknown names.
        assertTrue(speakerColorSpans("Bunu Lucia: dedi.", colorOf).isEmpty())
        assertTrue(speakerColorSpans("Jason: Tamam.", colorOf).isEmpty())
    }

    @Test fun aPaleNameBesideWhiteWordsKeepsItsTint() {
        val ground = argb(28, 30, 34)
        val white = box(argb(238, 238, 238), ground)
        // Light blue and cream, hardly saturated, beside white words.
        for (pale in listOf(argb(175, 205, 235), argb(235, 222, 180), argb(200, 215, 235))) {
            val read = readLabelInk(box(pale, ground), white)
            assertEquals("color", read.reason)
            assertTrue(colorDistance(read.color!!, pale and 0xffffff) < 25)
        }
        // A white name beside white words stays white; video noise is no tint.
        assertEquals("white", readLabelInk(box(argb(236, 240, 238), ground), white).reason)
        assertEquals("white", readLabelInk(box(argb(230, 238, 232), ground), white).reason)
        // A faint tint (chroma 19, a pale name in a dark frame) is no verdict either way.
        assertEquals("pale", readLabelInk(box(argb(214, 226, 207), ground), white).reason)
        // A pale tint beside coloured words is not trusted.
        val neon = argb(60, 220, 120)
        assertEquals("pale", readLabelInk(box(argb(200, 215, 235), ground), box(neon, ground)).reason)
    }

    @Test fun aNameTheGameWritesWhiteIsKnownAfterTwoReads() {
        val book = SpeakerColorBook()
        val before = book.version
        book.offerColourless("Stranger")
        assertFalse(book.isColourless("Stranger"))
        book.offerColourless("STRANGER")
        assertTrue(book.isColourless("stranger"))
        assertTrue(book.version > before)
        assertNull(book.colorOf("Stranger"))
        // Still sampled for a while: it stops once it is plainly white again and again.
        assertFalse(book.isSettled("Stranger"))
        repeat(4) { book.offerColourless("Stranger") }
        assertTrue(book.isSettled("Stranger"))
        // Two grey frames of a pale name (Jason, dark scene) give way to its colour.
        book.offerColourless("Jason")
        book.offerColourless("Jason")
        assertTrue(book.isColourless("Jason"))
        book.offer("Jason", 0xe3e6c8)
        book.offer("Jason", 0xe0e4c4)
        assertFalse(book.isColourless("Jason"))
        assertTrue(colorDistance(book.colorOf("Jason")!!, 0xe3e6c8) < 10)
        // A coloured name never turns colourless.
        book.offer("Lucia", 0xf078b4)
        book.offer("Lucia", 0xf078b4)
        book.offerColourless("Lucia")
        book.offerColourless("Lucia")
        assertFalse(book.isColourless("Lucia"))
        book.clear()
        assertFalse(book.isColourless("Stranger"))
    }
}

