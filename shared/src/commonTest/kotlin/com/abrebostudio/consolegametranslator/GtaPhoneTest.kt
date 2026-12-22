package com.abrebostudio.consolegametranslator

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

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
        for (id in listOf("gta6", "GTA6", "gta6-en-tr", "gta6.en-tr")) assertTrue(GtaPhone.isGta6(id), id)
        for (id in listOf(null, "", "gta5", "gta-san-andreas", "rdr2", "gta60")) assertFalse(GtaPhone.isGta6(id), "$id")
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

    @Test fun overTheEnglishTheTextKeepsItsLetterSizeAndALongOneTakesThePadding() {
        val placed = GtaPhoneLayout.over(chat)
        placed.forEach { assertEquals(lineHeight * 1.15f, it.bubble.lineHeight, 1e-5f) }
        // "Yeni mesaj" fits: its box is the English one.
        assertEquals(chat[2].box.left to chat[2].box.right, placed[2].box.left to placed[2].box.right)
        assertEquals(lineHeight * 1.15f, placed[2].box.height, 1e-4f)
        // A tilted line's high box does not become one line as high as the box.
        val tilted = chat[2].copy(box = chat[2].box.copy(bottom = chat[2].box.top + lineHeight * 1.7f))
        assertTrue(GtaPhoneLayout.over(listOf(tilted)).single().let { it.box.height >= it.bubble.lineHeight * 1.6f - 1e-5f })
        val tight = listOf(chat[0], PhoneBubble(9, "Bu çok uzun bir mesaj, telefonda birkaç satır tutuyor ve yanda da yer kaplıyor",
            CoverBox(.62f, .36f, .75f, .43f), lineHeight, outgoing = false),
            chat[1].copy(box = CoverBox(.63f, .44f, .78f, .50f)))
        val (first, long, next) = GtaPhoneLayout.over(tight, CoverBox(.615f, .2f, .752f, .9f))
        assertEquals(tight[0].box.top, first.box.top) // never over the chat's header
        assertEquals(.752f, long.box.right, 1e-4f) // not past the phone's screen
        assertTrue(long.box.height > tight[1].box.height && long.box.width > tight[1].box.width)
        assertEquals(.62f, long.box.left, 1e-4f) // an icon may stand there
        assertTrue(long.box.bottom <= next.box.top + 1e-4f && long.box.top >= first.box.bottom - 1e-4f)
    }

    @Test fun aChatIsWrittenInOneLetterSizeAndItsEdgeStaysPut() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        // The heights of one chat (22 Dec log), and a heading.
        val chat = listOf(.0240f, .0225f, .0242f, .0210f, .0193f, .0400f).mapIndexed { i, line ->
            PhoneBubble(i, "x", CoverBox(.5f, .2f + i * .1f, .6f, .25f + i * .1f), line, outgoing = false) }
        val even = phone.evenBubbles(chat).map { it.lineHeight }
        assertEquals(1, even.take(5).distinct().size)
        assertEquals(.0400f, even.last())
        // The next read's jitter does not change it.
        assertEquals(even.first(), phone.evenBubbles(chat.map { it.copy(lineHeight = it.lineHeight * .95f) }).first().lineHeight)
        phone.phoneScreen = CoverBox(.48f, .1f, .680f, .9f)
        phone.steadyScreen()
        phone.phoneScreen = CoverBox(.48f, .1f, .683f, .9f)
        assertEquals(.680f, phone.steadyScreen()!!.right)
        phone.phoneScreen = CoverBox(.48f, .1f, .720f, .9f)
        assertEquals(.720f, phone.steadyScreen()!!.right)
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

    /** A bubble and its line tilted by [degrees] around (300, 150): text 24 px tall, the bubble 18 px wider each side. */
    private fun tiltedBubble(degrees: Double): Pair<(Int, Int) -> Int, IntArray> {
        val a = degrees * (PI / 180)
        val cos = cos(a); val sin = sin(a)
        fun local(x: Int, y: Int): Pair<Double, Double> {
            val dx = x - 300.0; val dy = y - 150.0
            return (dx * cos + dy * sin) to (-dx * sin + dy * cos)
        }
        val luma = { x: Int, y: Int ->
            val (u, v) = local(x, y)
            when {
                kotlin.math.abs(u) <= 180 && kotlin.math.abs(v) <= 12 -> if (((u + 180).toInt() / 3) % 2 == 0) 40 else 235
                kotlin.math.abs(u) <= 200 && kotlin.math.abs(v) <= 30 -> 235
                else -> 50
            }
        }
        fun corner(u: Double, v: Double) = intArrayOf((300 + u * cos - v * sin).toInt(), (150 + u * sin + v * cos).toInt())
        val quad = corner(-180.0, -12.0) + corner(180.0, -12.0) + corner(180.0, 12.0) + corner(-180.0, 12.0)
        return luma to quad
    }

    @Test fun aPhoneTiltedWhileWalkingStillShowsItsBubble() {
        val (luma, quad) = tiltedBubble(12.0)
        val xs = intArrayOf(quad[0], quad[2], quad[4], quad[6]); val ys = intArrayOf(quad[1], quad[3], quad[5], quad[7])
        val axis = intArrayOf(xs.minOrNull()!!, ys.minOrNull()!!, xs.maxOrNull()!!, ys.maxOrNull()!!)
        // The line's own edges find the bubble…
        assertTrue(GtaPhone.isPhoneText(GtaPhone.measureQuads(600, 300, listOf(quad), luma)))
        // …the upright box around the tilted line reaches past it (why walking lost the phone).
        assertFalse(GtaPhone.isPhoneText(GtaPhone.measure(600, 300, listOf(axis), luma)))
        // Upright, both agree.
        val (flat, flatQuad) = tiltedBubble(0.0)
        assertTrue(GtaPhone.isPhoneText(GtaPhone.measureQuads(600, 300, listOf(flatQuad), flat)))
    }

    @Test fun aDimmedPhoneInTheDarkIsStillFound() {
        val capture = GtaPhone.CAPTURE
        // Night street (measured: screen about 105, text 40, street 40-60), the phone held in the middle.
        val night = GtaPhone.locate(captureWithPhone(0.39f, 0.59f, screen = 105, ink = 40, scene = 50), 168, 90, capture)!!
        assertTrue(night[0] <= 0.39f && night[0] + night[2] >= 0.59f, night.toList().toString())
        // A lit phone is found by the lit screen as before, even in a lighter scene.
        val day = GtaPhone.locate(captureWithPhone(0.60f, 0.81f, scene = 110), 168, 90, capture)!!
        assertTrue(day[0] <= 0.60f && day[0] + day[2] >= 0.81f)
        // A dark scene without a phone has no screen.
        assertNull(GtaPhone.locate(captureWithPhone(null, null, scene = 50), 168, 90, capture))
    }

    @Test fun theDimPanelAndTheSelectedReplyAreThePhonesToo() {
        // Night street frame, measured: bubbles 81-116, spread 3-17, text 43-79 darker.
        assertTrue(GtaPhone.isDimPhoneText(PhoneInk(ground = 109, spread = 3, dark = 72))) // Couple mins!
        assertTrue(GtaPhone.isDimPhoneText(PhoneInk(ground = 105, spread = 17, dark = 43))) // something. Let's split up.
        assertTrue(GtaPhone.isDimPhoneText(PhoneInk(ground = 86, spread = 7, dark = 53))) // a little weight out here.
        assertFalse(GtaPhone.isPhoneText(PhoneInk(ground = 109, spread = 3, dark = 72)))
        // The lit panel is not the dim one; subtitles, prompts and a busy scene are neither.
        assertFalse(GtaPhone.isDimPhoneText(PhoneInk(ground = 187, spread = 5, dark = 73)))
        assertFalse(GtaPhone.isDimPhoneText(PhoneInk(ground = 15, spread = 1, dark = 10))) // SCROLL prompt
        assertFalse(GtaPhone.isDimPhoneText(PhoneInk(ground = 22, spread = 43, dark = 2))) // street
        assertFalse(GtaPhone.isDimPhoneText(PhoneInk(ground = 100, spread = 40, dark = 60))) // busy wall
        // The selected reply: saturated blue, white text.
        val option = PhoneInk(ground = 90, spread = 2, dark = 5, light = 150)
        assertTrue(GtaPhone.isReplyOption(option, 0x3058D0))
        assertFalse(GtaPhone.isPhoneText(option))
        // The player's light blue bubble, a dark grey box, dark text on blue, no colour: no reply option.
        assertFalse(GtaPhone.isReplyOption(PhoneInk(ground = 218, spread = 2, dark = 100, light = 3), 0xD3DCF4))
        assertFalse(GtaPhone.isReplyOption(PhoneInk(ground = 40, spread = 2, dark = 5, light = 180), 0x282828))
        assertFalse(GtaPhone.isReplyOption(PhoneInk(ground = 90, spread = 2, dark = 60, light = 10), 0x3058D0))
        assertFalse(GtaPhone.isReplyOption(option, null))
    }

    @Test fun measureFindsWhiteTextOnABlueReply() {
        val text = intArrayOf(40, 30, 160, 50)
        val ink = GtaPhone.measure(200, 80, listOf(text)) { x, y ->
            if (x in text[0]..text[2] && y in text[1]..text[3] && (x + y) % 3 == 0) 250 else 90
        }!!
        assertEquals(90, ink.ground)
        assertEquals(160, ink.light)
    }

    /**
     * The capture area shrunk to 168×90: a [scene], a phone screen of brightness [screen] with [ink] text from frame x
     * [from] to [to].
     */
    private fun captureWithPhone(from: Float?, to: Float?, screen: Int = 225, ink: Int = 40, scene: Int = 60): IntArray {
        val capture = GtaPhone.CAPTURE
        return IntArray(168 * 90) { i ->
            val x = i % 168; val y = i / 168
            val frameX = capture[0] + capture[2] * (x + 0.5f) / 168
            if (from != null && to != null && frameX in from..to && y in 15..80) {
                if (y % 6 == 0 && x % 3 != 0) ink else screen
            } else scene
        }
    }

    @Test fun thePhoneIsFoundInEitherHand() {
        val capture = GtaPhone.CAPTURE
        // Right hand (screen about x 0.60-0.81).
        val right = GtaPhone.locate(captureWithPhone(0.60f, 0.81f), 168, 90, capture)!!
        assertTrue(right[0] <= 0.60f && right[0] + right[2] >= 0.81f)
        // Left hand: left of the middle, outside the old right-hand area.
        val left = GtaPhone.locate(captureWithPhone(0.22f, 0.43f), 168, 90, capture)!!
        assertTrue(left[0] <= 0.22f && left[0] + left[2] >= 0.43f && left[0] + left[2] < 0.54f)
        // No phone: the right-hand area is read as before.
        assertNull(GtaPhone.locate(captureWithPhone(null, null), 168, 90, capture))
    }

    @Test fun besideALeftHandPhoneTheChatStandsRightOfIt() {
        val bubbles = listOf(
            PhoneBubble(1, "Nerdesin?", CoverBox(0.25f, 0.30f, 0.36f, 0.34f), lineHeight, outgoing = false),
            PhoneBubble(2, "Geliyorum", CoverBox(0.30f, 0.40f, 0.40f, 0.44f), lineHeight, outgoing = true),
        )
        val placed = GtaPhoneLayout.besideRight(bubbles, 0.45f)
        assertEquals(2, placed.size)
        assertTrue(placed.all { it.box.left >= 0.45f && it.box.right <= 1f })
        val incoming = placed.first { !it.bubble.outgoing }.box
        val outgoing = placed.first { it.bubble.outgoing }.box
        // The player still on the right.
        assertTrue(outgoing.right > incoming.right)
    }

    @Test fun besideANoteStandsInTheMiddleOfTheChat() {
        val bubbles = listOf(
            PhoneBubble(1, "Selam", CoverBox(0.62f, 0.30f, 0.70f, 0.34f), lineHeight, outgoing = false),
            PhoneBubble(2, "Yeni mesajlar", CoverBox(0.66f, 0.38f, 0.74f, 0.41f), lineHeight, outgoing = false, note = true),
            PhoneBubble(3, "Geldim", CoverBox(0.70f, 0.45f, 0.78f, 0.49f), lineHeight, outgoing = true),
        )
        for (placed in listOf(GtaPhoneLayout.beside(bubbles, 0.59f), GtaPhoneLayout.besideRight(bubbles, 0.45f))) {
            assertEquals(listOf(1, 2, 3), placed.map { it.bubble.id })
            val left = placed.single { it.bubble.id == 1 }.box.left
            val right = placed.single { it.bubble.id == 3 }.box.right
            val note = placed.single { it.bubble.note }.box
            assertEquals((left + right) / 2f, (note.left + note.right) / 2f, 1e-4f)
            placed.zipWithNext().forEach { (upper, lower) -> assertTrue(lower.box.top >= upper.box.bottom) }
        }
    }

    @Test fun aBubblesSideIsTheEdgeItKeepsTo() {
        // A chat on a light screen (x 40-259 of 300) between the phone's dark edges.
        val texts = listOf(intArrayOf(55, 60, 160, 80), intArrayOf(150, 120, 245, 140), intArrayOf(55, 180, 245, 200))
        val luma = { x: Int, y: Int ->
            when {
                x < 40 || x >= 260 -> 20
                texts.any { x in it[0]..it[2] && y in it[1]..it[3] } && x % 4 == 0 -> 40
                else -> 230
            }
        }
        val span = GtaPhone.screenSpan(300, 500, texts, luma)!!
        assertTrue(span[0] in 38..44 && span[1] in 255..261)
        fun box(t: IntArray) = CoverBox(t[0].toFloat(), t[1].toFloat(), t[2].toFloat(), t[3].toFloat())
        val left = span[0].toFloat(); val right = span[1].toFloat()
        assertEquals(false, GtaPhone.sideOf(box(texts[0]), left, right)) // the other side's, on the left
        assertEquals(true, GtaPhone.sideOf(box(texts[1]), left, right)) // the player's, on the right
        assertNull(GtaPhone.sideOf(box(texts[2]), left, right)) // fills the screen: its colour decides
    }
}
