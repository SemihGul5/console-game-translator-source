package com.abrebostudio.consolegametranslator

import org.junit.Assert.*
import org.junit.Test

class GtaPhoneTest {
    // Bubbles of a real GTA 6 chat frame (1080p), with their Turkish translations.
    private val lineHeight = 0.034f
    private val chat = listOf(
        PhoneBubble(1, "KARAVANIMA! Anladın mı?", CoverBox(0.623f, 0.266f, 0.749f, 0.331f), lineHeight, outgoing = false),
        PhoneBubble(2, "O şeyleri senin için bıraktım", CoverBox(0.638f, 0.442f, 0.782f, 0.509f), lineHeight, outgoing = true),
        PhoneBubble(3, "Yeni mesaj", CoverBox(0.648f, 0.591f, 0.758f, 0.625f), lineHeight, outgoing = false),
        PhoneBubble(4, "Sağ ol dostum! Başka bir şey bulursan, VE HERHANGİ BİR ŞEY DİYORUM, bana getir",
            CoverBox(0.620f, 0.656f, 0.772f, 0.807f), lineHeight, outgoing = false),
    )

    @Test fun onlyGta6TurnsThePhoneOn() {
        for (id in listOf("gta6", "GTA6", "gta6-en-tr", "gta6.en-tr")) assertTrue(id, GtaPhone.isGta6(id))
        for (id in listOf(null, "", "gta5", "gta-san-andreas", "rdr2", "gta60")) assertFalse("$id", GtaPhone.isGta6(id))
    }

    @Test fun phonePanelIsLightWithDarkText() {
        // Measured on real GTA 6 frames (ground, spread, darkness of the text).
        assertTrue(GtaPhone.isPhoneText(PhoneInk(ground = 187, spread = 5, dark = 73))) // TO MY TRAILER!
        assertTrue(GtaPhone.isPhoneText(PhoneInk(ground = 185, spread = 6, dark = 53))) // blue "New message"
        assertTrue(GtaPhone.isPhoneText(PhoneInk(ground = 219, spread = 8, dark = 116))) // a long message
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 134, spread = 7, dark = 42))) // "No Worries" sign
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 13, spread = 45, dark = 11))) // white subtitle
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 61, spread = 12, dark = 48))) // SCROLL prompt
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 190, spread = 88, dark = 29))) // paint can, busy
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 209, spread = 25, dark = 133))) // "BORN TO FISH" shirt
        assertTrue(GtaPhone.isPhoneText(PhoneInk(ground = 154, spread = 1, dark = 131))) // a notification card
        assertFalse(GtaPhone.isPhoneText(null))
    }

    @Test fun playersBubblesAreBluerThanTheRest() {
        // Sunset frame: the cream chat reads pink (blue - red about -25), the player's bubble +6.
        assertEquals(listOf(false, false, true, true, false, false), GtaPhone.outgoingFlags(listOf(-24, -26, 6, -6, -25, -25)))
        // Only the other side's bubbles: none counts as the player's.
        assertEquals(listOf(false, false, false, false), GtaPhone.outgoingFlags(listOf(-28, -29, -36, -39)))
        assertTrue(GtaPhone.outgoingFlags(emptyList()).isEmpty())
        assertEquals(33, GtaPhone.blueness(0xD3DCF4))
    }

    @Test fun measureFindsDarkTextOnALightPanel() {
        val text = intArrayOf(40, 30, 160, 50)
        val ink = GtaPhone.measure(200, 80, listOf(text)) { x, y ->
            if (x in text[0]..text[2] && y in text[1]..text[3] && (x + y) % 3 == 0) 40 else 210
        }!!
        assertEquals(210, ink.ground)
        assertEquals(0, ink.spread)
        assertEquals(170, ink.dark)
        assertTrue(GtaPhone.isPhoneText(ink))
        // Light text on a dark box is not the phone.
        val hud = GtaPhone.measure(200, 80, listOf(text)) { x, y ->
            if (x in text[0]..text[2] && y in text[1]..text[3] && (x + y) % 3 == 0) 240 else 40
        }
        assertFalse(GtaPhone.isPhoneText(hud))
    }

    @Test fun theNotificationCardIsNotThePhone() {
        val region = GtaPhone.REGION // x 0.54 .. 0.89
        // Phone held up: header and bubbles start left of 0.74.
        val phone = listOf(CoverBox(0.67f, 0.23f, 0.73f, 0.26f), CoverBox(0.62f, 0.27f, 0.75f, 0.33f),
            CoverBox(0.64f, 0.44f, 0.78f, 0.51f))
        assertEquals(listOf(true, true, true), GtaPhone.phoneText(phone, region))
        // Phone down, the bottom-right card: sender inside the area, message cut at its edge.
        val card = listOf(CoverBox(0.826f, 0.824f, 0.843f, 0.84f), CoverBox(0.799f, 0.859f, 0.8885f, 0.877f))
        assertEquals(listOf(false, false), GtaPhone.phoneText(card, region))
        // A block cut by the right edge is dropped even with the phone up.
        assertEquals(listOf(true, false), GtaPhone.phoneText(listOf(phone[0], card[1]), region))
        assertEquals(listOf(false), GtaPhone.phoneText(listOf(null), region))
    }

    @Test fun groundColorIsTheBubbleBehindTheText() {
        val width = 200
        val height = 80
        val text = intArrayOf(40, 30, 160, 50)
        val color = GtaPhone.groundColor(width, height, listOf(text)) { x, y ->
            when {
                x in text[0]..text[2] && y in text[1]..text[3] -> if ((x + y) % 3 == 0) 0x2A2A2A else 0xD3DCF4
                x in 20..180 && y in 15..65 -> 0xD3DCF4 // the bubble
                else -> 0xFAF3E9 // the chat around it
            }
        }
        assertEquals(0xD3DCF4, color)
        assertNull(GtaPhone.groundColor(width, height, emptyList()) { _, _ -> 0 })
    }

    @Test fun besideChatStandsLeftOfThePhoneInOrder() {
        val phoneLeft = 0.59f
        val placed = GtaPhoneLayout.beside(chat, phoneLeft, maxBottom = 0.77f)
        assertEquals(listOf(1, 2, 3, 4), placed.map { it.bubble.id })
        val panelRight = placed.maxOf { it.box.right }
        val panelLeft = placed.minOf { it.box.left }
        assertTrue(panelRight <= phoneLeft)
        assertTrue(panelLeft >= 0f)
        placed.forEach { assertTrue(it.box.bottom <= 0.77f + 1e-4f) }
        placed.zipWithNext().forEach { (upper, lower) -> assertTrue(lower.box.top >= upper.box.bottom) }
        // The player on the right, the other side on the left.
        val mine = placed.single { it.bubble.outgoing }
        assertEquals(panelRight, mine.box.right, 1e-4f)
        placed.filterNot { it.bubble.outgoing }.forEach { assertEquals(panelLeft, it.box.left, 1e-4f) }
        // A short message stays one line (the receiver writes it at the line height),
        // the long one wraps into a block the receiver fills line by line.
        val short = placed.single { it.bubble.id == 3 }
        assertTrue(short.box.height < lineHeight * 1.6f)
        val long = placed.single { it.bubble.id == 4 }
        assertTrue(long.box.height >= lineHeight * 1.6f)
        assertTrue(long.box.width <= 0.26f)
    }

    @Test fun besideChatKeepsItsHeightWhenThereIsRoom() {
        val placed = GtaPhoneLayout.beside(chat.take(2), 0.59f)
        assertEquals(0.266f, placed[0].box.top, 1e-4f)
        assertEquals(0.442f, placed[1].box.top, 1e-4f)
    }

    @Test fun tooLongAChatDropsTheOldestBubbles() {
        val many = (0 until 14).map { index ->
            PhoneBubble(index, "Bu çok uzun bir mesaj, telefonda birkaç satır tutuyor ve yanda da yer kaplıyor",
                CoverBox(0.62f, 0.20f + index * 0.05f, 0.78f, 0.24f + index * 0.05f), lineHeight, outgoing = index % 2 == 1)
        }
        val placed = GtaPhoneLayout.beside(many, 0.59f, maxBottom = 0.77f)
        assertTrue(placed.size < many.size)
        assertEquals(13, placed.last().bubble.id) // the newest stays
        placed.forEach { assertTrue(it.box.top >= 0.02f - 1e-4f && it.box.bottom <= 0.77f + 1e-4f) }
    }

    @Test fun wrapCountsLines() {
        val (one, _) = GtaPhoneLayout.wrap("Yeni mesaj", 0.2f, lineHeight, 16f / 9f)
        assertEquals(1, one)
        val (many, widest) = GtaPhoneLayout.wrap(chat[3].text, 0.2f, lineHeight, 16f / 9f)
        assertTrue(many >= 3)
        assertTrue(widest <= 0.2f)
    }
}
