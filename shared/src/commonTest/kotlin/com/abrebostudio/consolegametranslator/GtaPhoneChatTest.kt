package com.abrebostudio.consolegametranslator

import kotlin.test.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GtaPhoneChatTest {
    private val h = 0.034f
    private fun line(text: String, left: Float, top: Float, right: Float, bottom: Float = top + h) =
        PhoneLine(text, CoverBox(left, top, right, bottom))

    // A real GTA 6 chat frame (1080p): screen x 0.60-0.81.
    private val chat = listOf(
        line("TO MY TRAILER! Got it?", 0.623f, 0.266f, 0.749f),
        line("I left those things for you", 0.638f, 0.442f, 0.782f),
        line("New message", 0.648f, 0.591f, 0.758f),
        line("Thanks man! If you find anything else,", 0.620f, 0.656f, 0.772f),
        line("AND I MEAN ANYTHING, bring it to me", 0.620f, 0.695f, 0.770f),
    )

    private fun sides(messages: List<PhoneMessage>) =
        messages.map { if (it.note) "note" else when (it.outgoing) { true -> "out"; false -> "in"; null -> "-" } }

    @Test fun bubblesLineUpWithTheirSide() {
        val read = GtaPhoneChat.messages(chat, 0.60f, 0.81f, 0.50f, 0.90f)
        assertTrue(sides(read) == listOf("in", "out", "note", "in"), sides(read).toString())
        assertTrue(read[3].unit.text == "Thanks man! If you find anything else, AND I MEAN ANYTHING, bring it to me", read[3].unit.text)
        assertTrue(read.filterNot { it.note }.all { it.sure })
    }

    @Test fun aSwayingScreenEdgeChangesNoSide() {
        for (shift in listOf(-0.017f, -0.008f, 0.008f, 0.017f)) {
            val read = GtaPhoneChat.messages(chat, 0.60f + shift, 0.81f + shift, 0.50f, 0.90f)
            assertTrue(sides(read) == listOf("in", "out", "note", "in"), "$shift ${sides(read)}")
        }
        // No screen measured: the bubbles' own column.
        val read = GtaPhoneChat.messages(chat, null, null, 0.50f, 0.90f)
        assertTrue(sides(read) == listOf("in", "out", "note", "in"), sides(read).toString())
    }

    @Test fun aTiltedPhoneIsTurnedBackFirst() {
        val angle = 9.0 * (PI / 180)
        val px = 0.7f
        val py = 0.5f
        fun turn(x: Float, y: Float): Pair<Float, Float> {
            val dx = (x - px) * 16f
            val dy = (y - py) * 9f
            return (px + ((dx * cos(angle) - dy * sin(angle)) / 16f).toFloat()) to (py + ((dx * sin(angle) + dy * cos(angle)) / 9f).toFloat())
        }
        val tilted = chat.map { line ->
            val b = line.box
            val corners = listOf(b.left to b.top, b.right to b.top, b.right to b.bottom, b.left to b.bottom).map { turn(it.first, it.second) }
            val upright = CoverBox(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second })
            PhoneLine(line.text, upright, corners.flatMap { listOf(it.first, it.second) }.toFloatArray())
        }
        val read = GtaPhoneChat.messages(tilted, 0.60f, 0.81f, 0.40f, 0.95f)
        assertTrue(sides(read) == listOf("in", "out", "note", "in"), sides(read).toString())
    }

    @Test fun onlyThePlayersBubbles() {
        val read = GtaPhoneChat.messages(listOf(
            line("Dropped a little more into our", 0.630f, 0.20f, 0.784f),
            line("savings.", 0.630f, 0.238f, 0.680f),
            line("How you feelin babe?", 0.690f, 0.34f, 0.785f),
        ), 0.60f, 0.81f, 0.50f, 0.90f)
        // The wrapped bubble nears both edges and no bubble keeps to the left: its place cannot tell.
        assertTrue(sides(read) == listOf("-", "out"), sides(read).toString())
        assertTrue(read[0].unit.text == "Dropped a little more into our savings.", read[0].unit.text)
    }

    @Test fun theChatsHeaderNameIsNoMessage() {
        val read = GtaPhoneChat.messages(listOf(line("Jason", 0.685f, 0.12f, 0.725f)) + chat, 0.60f, 0.81f, 0.50f, 0.90f)
        assertTrue(read.none { it.unit.text == "Jason" }, read.map { it.unit.text }.toString())
    }

    @Test fun aListRowsSenderStaysAsTheGameShowsIt() {
        val read = GtaPhoneChat.messages(listOf(
            line("Messages", 0.64f, 0.10f, 0.70f),
            line("Burned Man", 0.66f, 0.20f, 0.72f),
            line("Yeah, we're good.", 0.66f, 0.236f, 0.75f),
            line("Kyle, Jason, Lucia", 0.66f, 0.30f, 0.75f),
            line("Forgot about that. Yeah, I..", 0.66f, 0.336f, 0.79f),
            // A name a little further from its message: read on its own.
            line("Vicki", 0.66f, 0.40f, 0.69f),
            line("Fuckin Dunk. that dumbass", 0.66f, 0.462f, 0.78f),
        ), 0.60f, 0.81f, 0.50f, 0.90f)
        val texts = read.filterNot { it.note }.map { it.unit.text }
        assertTrue(texts == listOf("Yeah, we're good.", "Forgot about that. Yeah, I..", "Fuckin Dunk. that dumbass"), texts.toString())
        assertTrue(read.first().note)
        assertTrue(read.filterNot { it.note }.take(2).all { it.outgoing == false && it.sure })
    }

    @Test fun aBubbleTheCutRunsThroughIsDropped() {
        val read = GtaPhoneChat.messages(listOf(
            line("ate. Hold back a little.", 0.4952f, 0.30f, 0.60f),
            line("Not great.", 0.62f, 0.50f, 0.67f),
        ), null, null, 0.495f, 0.795f)
        assertTrue(read.map { it.unit.text } == listOf("Not great."), read.map { it.unit.text }.toString())
    }

    @Test fun aSingleMessageAloneIsNoName() {
        val read = GtaPhoneChat.messages(listOf(line("Thanks", 0.62f, 0.5f, 0.66f)), 0.60f, 0.81f, 0.50f, 0.90f)
        assertTrue(sides(read) == listOf("in"), sides(read).toString())
    }

    @Test fun aShownSideChangesOnlyAfterReadsAgree() {
        var kind = GtaPhoneChat.vote(null, true, sure = true)
        kind = GtaPhoneChat.vote(kind, false, sure = true)
        assertTrue(kind!!.outgoing, "$kind")
        kind = GtaPhoneChat.vote(kind, true, sure = true)
        kind = GtaPhoneChat.vote(kind, false, sure = true)
        assertTrue(kind!!.outgoing, "one disagreeing read between agreeing ones: $kind")
        kind = GtaPhoneChat.vote(kind, false, sure = true)
        assertFalse(kind!!.outgoing, "$kind")
        // Colour never overrides a side told by place; it does a colour guess.
        assertFalse(GtaPhoneChat.vote(kind, true, sure = false)!!.outgoing)
        assertTrue(GtaPhoneChat.vote(PhoneKind(false, false), true, sure = false)!!.outgoing)
        assertTrue(GtaPhoneChat.vote(PhoneKind(false, false), true, sure = true)!!.outgoing)
        assertTrue(GtaPhoneChat.vote(null, null, sure = false) == null)
    }

    @Test fun colourTellsWhatPlaceCouldNot() {
        // Next to a known player's bubble: as blue, the player's; as cream, the other side's.
        assertTrue(GtaPhoneChat.byColour(listOf(30, 31, -14), listOf(null, true, null)) == listOf(true, true, false))
        // Next to both kinds: the nearer colour.
        assertTrue(GtaPhoneChat.byColour(listOf(-20, 8, -2, 6), listOf(false, true, null, null)) == listOf(false, true, true, true))
        // Nothing known beside it: no guess.
        assertTrue(GtaPhoneChat.byColour(listOf(-14, 30), listOf(null, null)) == listOf(null, null))
    }

    @Test fun contactNames() {
        for (name in listOf("Burned Man", "Kyle, Jason, Lucia", "Moses Watkins, Jason,", "Cal. Jason Lucia", "Vicki", "O'Neil"))
            assertTrue(GtaPhoneChat.isContactName(name), name)
        for (text in listOf("Not great.", "Lol.", "Hope it's worth it", "FOR SALE", "New messages", "Smart move. Gonna try match", "K", "10:42"))
            assertFalse(GtaPhoneChat.isContactName(text), text)
    }

    @Test fun aCentredSentenceIsAReplyToPickNotANote() {
        // A chat with two replies under it (GTA 6, X's report to CouchSubs, our own frame shares): the first is a
        // centred sentence, the second keeps to the player's edge; "New messages" stays a note.
        val read = GtaPhoneChat.messages(listOf(
            line("Linda", 0.690f, 0.150f, 0.720f),
            line("New messages", 0.665f, 0.280f, 0.745f),
            line("I saw you with our guest from", 0.623f, 0.330f, 0.770f),
            line("room 10. Just so you understand.", 0.623f, 0.364f, 0.775f),
            line("Thanks for the heads up.", 0.645f, 0.600f, 0.765f),
            line("Yeah I don't need your", 0.668f, 0.680f, 0.800f),
            line("opinion thanks.", 0.668f, 0.714f, 0.745f),
        ), 0.60f, 0.81f, 0.50f, 0.90f)
        assertEquals(listOf("note", "in", "out", "out"), sides(read.filterNot { it.unit.text == "Linda" }))
        assertEquals("Thanks for the heads up.", read.first { it.unit.text.startsWith("Thanks") }.unit.text)
        assertTrue(GtaPhoneChat.isNoteLabel("Today 9:41 PM"))
        assertTrue(GtaPhoneChat.isNoteLabel("Delivered"))
        assertFalse(GtaPhoneChat.isNoteLabel("Thanks for the heads up."))
        assertFalse(GtaPhoneChat.isNoteLabel("On my way, almost there now"))
    }

    // 22 Dec log (1280x720 stream, the phone held a little askew): the same bubble in several reads.
    @Test fun aRowReadInPiecesIsOneLine() {
        val whole = "Bro, just checking in about getting a place to stay. Wanted to know if anything came up. " +
            "Don't really have any options. No pressure."
        fun read(vararg rows: PhoneLine) = GtaPhoneChat.messages(rows.toList() + line("Yo might have something.", 0.402f, 0.50f, 0.547f),
            0.392f, 0.575f, 0.32f, 0.63f).map { it.unit.text }
        val first = line("Bro, just checking in about", 0.424f, 0.222f, 0.560f, 0.247f)
        val last = line("pressure.", 0.424f, 0.342f, 0.470f, 0.367f)
        assertEquals(listOf(whole, "Yo might have something."), read(first,
            line("getting a p", 0.424f, 0.252f, 0.473f, 0.277f), line("a place to stay. Wanted", 0.463f, 0.253f, 0.568f, 0.278f),
            line("to know if", 0.424f, 0.282f, 0.468f, 0.307f), line("ow if anything came up.", 0.453f, 0.283f, 0.553f, 0.308f),
            line("Don't re", 0.424f, 0.312f, 0.459f, 0.337f), line("nt really have any options. No", 0.442f, 0.313f, 0.570f, 0.338f), last))
        // Pieces that only follow each other.
        assertEquals(listOf(whole, "Yo might have something."), read(first,
            line("getting a place", 0.424f, 0.252f, 0.490f, 0.277f), line("to stay. Wanted", 0.494f, 0.253f, 0.568f, 0.278f),
            line("to know if anything came up.", 0.424f, 0.282f, 0.553f, 0.307f),
            line("Don't really have any options. No", 0.424f, 0.312f, 0.570f, 0.337f), last))
    }

    @Test fun sharedLettersStandOnce() {
        assertEquals("to know if anything came up.", GtaPhoneChat.stitched("to know if", "ow if anything came up."))
        assertEquals("Don't really have any", GtaPhoneChat.stitched("Don't re", "nt really have any"))
        assertEquals("getting a place to stay", GtaPhoneChat.stitched("getting ap", "a place to stay"))
        assertEquals("getting a place to stay", GtaPhoneChat.stitched("getting a", "a place to stay"))
        assertEquals("Hold tight ok", GtaPhoneChat.stitched("Hold", "tight ok"))
    }

    @Test fun labelsBesideEachOtherStayApart() {
        val read = GtaPhoneChat.messages(listOf(line("Contacts", 0.62f, 0.5f, 0.67f), line("Gallery", 0.70f, 0.5f, 0.74f)),
            0.60f, 0.81f, 0.50f, 0.90f)
        assertEquals(2, read.size)
    }
}
