package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's GTA 6 phone reads and cover-line helpers (3d-2, piece 6) before they move: drawn phone
 * frames (a light screen swaying in the hand, cream and blue bubbles, a sender's header, "New messages" notes, tilted
 * lines, the notification card, frames without the phone) go through the phone's blocks, messages, line heights and
 * side votes, and every frame's results and the phone's state must equal golden/gta-phone-reads.json, made by this
 * test in the app before the move (RECORD_GOLDEN=1).
 */
class GtaPhoneReadsTest {
    private class Pixels(override val width: Int, override val height: Int) : OcrPixels {
        val data = IntArray(width * height)
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int): Int {
            require(x in 0 until width && y in 0 until height) { "outside" }
            return data[y * width + x]
        }
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            for (row in 0 until height) for (column in 0 until width)
                pixels[offset + row * stride + column] = getPixel(x + column, y + row)
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = "png:$left,$top,$width,$height"
        fun fill(left: Int, top: Int, right: Int, bottom: Int, colour: Int) {
            for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(height))
                for (x in left.coerceAtLeast(0) until right.coerceAtMost(width)) data[y * width + x] = colour
        }
    }

    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add(message) }
    }

    /** One phone frame being drawn: lines of text with their words' boxes, the screen's pixels under them. */
    private class Drawing(val pixels: Pixels, val random: Random) {
        val blocks = mutableListOf<OcrTextBlock>()

        /** A block of [lines] from [left], [top] (pixels), its words inked dark on [ground]; [slope]: rise per pixel. */
        fun text(lines: List<String>, left: Int, top: Int, ground: Int?, ink: Int, slope: Float = 0f, padding: Int = 8) {
            val lineHeight = 16
            val ocrLines = lines.mapIndexed { row, text ->
                val y = top + row * (lineHeight + 6)
                var x = left
                val elements = text.split(' ').filter { it.isNotEmpty() }.map { word ->
                    val lift = ((x - left) * slope).toInt()
                    val box = OcrRect(x, y - lift, x + word.length * 8, y - lift + lineHeight)
                    x += word.length * 8 + 6
                    OcrElement(word, box, 0.8f + random.nextInt(20) * 0.01f)
                }
                val right = x - 6
                val rise = ((right - left) * slope).toInt()
                val corners = if (slope == 0f) arrayOf(OcrPoint(left, y), OcrPoint(right, y), OcrPoint(right, y + lineHeight), OcrPoint(left, y + lineHeight))
                    else arrayOf(OcrPoint(left, y), OcrPoint(right, y - rise), OcrPoint(right, y - rise + lineHeight), OcrPoint(left, y + lineHeight))
                val box = OcrRect(left, y - rise, right, y + lineHeight)
                OcrLine(text, box, corners, elements, 0.85f, if (slope == 0f) 0f else slope * 57f)
            }
            val boxes = ocrLines.map { it.boundingBox!! }
            val box = OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
            if (ground != null) pixels.fill(box.left - padding, box.top - padding, box.right + padding, box.bottom + padding, ground)
            for (line in ocrLines) for (element in line.elements) {
                val b = element.boundingBox!!
                for (y in b.top + 3 until b.bottom - 3) for (x in b.left until b.right)
                    if ((x - b.left) % 3 != 2 && x in 0 until pixels.width && y in 0 until pixels.height) pixels.data[y * pixels.width + x] = ink
            }
            blocks.add(OcrTextBlock(lines.joinToString("\n"), box, ocrLines))
        }
    }

    private val region = floatArrayOf(0.55f, 0.25f, 0.40f, 0.60f)
    private val width = 512
    private val height = 432

    private fun frameX(frame: Float) = ((frame - region[0]) / region[2] * width).toInt()

    @Test fun aChatOnTheLightScreenIsKeptWithEachBubblesSideAndADarkSignIsNot() {
        val log = Log()
        val drawing = Drawing(Pixels(width, height).also { it.data.fill(0xff303030.toInt()) }, Random(1))
        val screenLeft = frameX(0.63f)
        drawing.pixels.fill(screenLeft, 40, screenLeft + 270, 400, 0xffeeeeee.toInt())
        drawing.text(listOf("Where are you?"), screenLeft + 12, 120, GtaPhone.INCOMING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        drawing.text(listOf("On my way now."), screenLeft + 130, 180, GtaPhone.OUTGOING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        drawing.text(listOf("PHARMACY"), 4, 300, null, 0xffeeeeee.toInt())
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val kept = phone.phoneBlocks(2, drawing.blocks, drawing.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), log)
        assertEquals(drawing.blocks.take(2), kept)
        val units = phone.phoneCoverUnits(2, kept, width, height, region, 1000, LinkedHashSet(), log)
        assertEquals(listOf("Where are you?", "On my way now."), units.map { it.text })
        assertEquals(listOf(false, true), phone.phoneSurfaces.map { it.second })
        assertNotNull(phone.phoneScreen)
    }

    @Test fun aDimmedChatInTheDarkIsKeptAndALoneGreySignIsNot() {
        // Night street or the character in bed (measured: bubbles about 110, text about 40, the scene darker).
        val log = Log()
        val drawing = Drawing(Pixels(width, height).also { it.data.fill(0xff282828.toInt()) }, Random(2))
        val screenLeft = frameX(0.63f)
        drawing.pixels.fill(screenLeft, 40, screenLeft + 270, 400, 0xff62666e.toInt())
        drawing.text(listOf("Where are you?"), screenLeft + 12, 120, 0xff6e7078.toInt(), 0xff2a2a2a.toInt())
        drawing.text(listOf("On my way now."), screenLeft + 130, 180, 0xff686e80.toInt(), 0xff2a2a2a.toInt())
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val kept = phone.phoneBlocks(2, drawing.blocks, drawing.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), log)
        assertEquals(drawing.blocks, kept)
        assertTrue(log.lines.any { "verdict=dim_panel" in it }, log.lines.toString())
        val units = phone.phoneCoverUnits(2, kept, width, height, region, 1000, LinkedHashSet(), log)
        assertEquals(listOf("Where are you?", "On my way now."), units.map { it.text })
        assertEquals(listOf(false, true), phone.phoneSurfaces.map { it.second })
        // The screen's edges are measured on the dim screen too.
        val span = assertNotNull(phone.phoneSpan)
        assertEquals(0.63f, span[0], 0.01f)

        // A single grey sign with dark text, no phone read lately: not the phone.
        val sign = Drawing(Pixels(width, height).also { it.data.fill(0xff282828.toInt()) }, Random(3))
        sign.text(listOf("Laundry open late"), frameX(0.64f), 200, 0xff6e7078.toInt(), 0xff2a2a2a.toInt())
        val fresh = GtaPhoneReads(HashMap(), HashSet())
        assertEquals(emptyList(), fresh.phoneBlocks(2, sign.blocks, sign.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), Log()))
        // The same sign right after the phone was read is taken as the phone's last bubble.
        assertEquals(sign.blocks, phone.phoneBlocks(2, sign.blocks, sign.pixels, region, 1500, null, HudSettleTracker(), LinkedHashSet(), Log()))
    }

    @Test fun theSelectedReplyUnderTheChatIsReadAsThePlayers() {
        // GTA 6 chat with two replies to pick at the bottom: the selected one blue with white text.
        val log = Log()
        val drawing = Drawing(Pixels(width, height).also { it.data.fill(0xff303030.toInt()) }, Random(4))
        val screenLeft = frameX(0.63f)
        drawing.pixels.fill(screenLeft, 40, screenLeft + 270, 400, 0xffeeeeee.toInt())
        drawing.text(listOf("You bailed me out again bro!"), screenLeft + 12, 120, GtaPhone.INCOMING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        drawing.text(listOf("I'm good. Thanks for", "the cash."), screenLeft + 90, 220, 0xff3058d0.toInt(), 0xffffffff.toInt())
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val kept = phone.phoneBlocks(2, drawing.blocks, drawing.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), log)
        assertEquals(drawing.blocks, kept)
        assertTrue(log.lines.any { "verdict=reply_option" in it }, log.lines.toString())
        val units = phone.phoneCoverUnits(2, kept, width, height, region, 1000, LinkedHashSet(), log)
        assertEquals(listOf("You bailed me out again bro!", "I'm good. Thanks for the cash."), units.map { it.text })
        assertEquals(true, phone.phoneSurfaces[1].second)

        // A blue box with white text and no chat around it (a sign, a HUD panel) is not the phone.
        val alone = Drawing(Pixels(width, height).also { it.data.fill(0xff303030.toInt()) }, Random(5))
        alone.text(listOf("Thanks for the cash."), frameX(0.64f), 220, 0xff3058d0.toInt(), 0xffffffff.toInt())
        assertEquals(emptyList(), GtaPhoneReads(HashMap(), HashSet())
            .phoneBlocks(2, alone.blocks, alone.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), Log()))
    }

    @Test fun aBubbleAndTheReplyReadAsOneBlockAreSplitNotDropped() {
        // iPad, 14 Dec: Vision read Lucia's bubble and the blue "Check In" under it as one block; whole, it was dropped
        // and "savings." read alone was translated in its place.
        val log = Log()
        val drawing = Drawing(Pixels(width, height).also { it.data.fill(0xff303030.toInt()) }, Random(6))
        val screenLeft = frameX(0.63f)
        drawing.pixels.fill(screenLeft, 40, screenLeft + 270, 400, 0xffeeeeee.toInt())
        drawing.text(listOf("Dropped a little more into our", "savings."), screenLeft + 12, 120, GtaPhone.INCOMING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        drawing.text(listOf("Check In"), screenLeft + 150, 190, 0xff3058d0.toInt(), 0xffffffff.toInt())
        val lines = drawing.blocks.flatMap { it.lines }
        val boxes = lines.map { it.boundingBox!! }
        val merged = OcrTextBlock(lines.joinToString("\n") { it.text },
            OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }), lines)
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val kept = phone.phoneBlocks(2, listOf(merged), drawing.pixels, region, 1000, null, HudSettleTracker(), LinkedHashSet(), log)
        assertEquals(listOf("Dropped a little more into our\nsavings.", "Check In"), kept.map { it.text })
        assertTrue(log.lines.any { "GTA_PHONE_SPLIT" in it && "looks=lit,lit,option" in it }, log.lines.toString())
        val units = phone.phoneCoverUnits(2, kept, width, height, region, 1000, LinkedHashSet(), log)
        assertEquals(listOf("Dropped a little more into our savings.", "Check In"), units.map { it.text })
        assertEquals(listOf(false, true), phone.phoneSurfaces.map { it.second })
    }

    @Test fun anotherAreaLosesOnlyItsLinesOnThePhone() {
        // The subtitle strip read the phone's last bubble with the steering wheel's badge below it as one block.
        val strip = floatArrayOf(0f, 0.7f, 1f, 0.3f)
        fun line(text: String, top: Int) = OcrLine(text, OcrRect(600, top, 700, top + 20), null, emptyList(), 0.9f, 0f)
        val block = OcrTextBlock("some help with some hunting.\nDECLASSE", OcrRect(600, 10, 700, 200),
            listOf(line("some help with some hunting.", 10), line("DECLASSE", 180)))
        // 1000×300 strip: the first line's middle is at frame y 0.7 + 20/300 × 0.3 = 0.72, the badge's at 0.889.
        val kept = withoutPhoneText(0, listOf(block), 1000, 300, strip, 1000, CoverBox(0.6f, 0.2f, 0.8f, 0.75f), 900, 3, Log())
        assertEquals(listOf("DECLASSE"), kept.map { it.text })
        assertEquals(listOf("DECLASSE"), kept.single().lines.map { it.text })
        // A block wholly on the phone goes; one beside it stays as it is.
        assertEquals(emptyList(), withoutPhoneText(0, listOf(OcrTextBlock("x", OcrRect(600, 10, 700, 30), listOf(line("x", 10)))),
            1000, 300, strip, 1000, CoverBox(0.6f, 0.2f, 0.8f, 0.75f), 900, 3, Log()))
        assertSame(block, withoutPhoneText(0, listOf(block), 1000, 300, strip, 1000, CoverBox(0.1f, 0.2f, 0.3f, 0.75f), 900, 3, Log()).single())
    }

    @Test fun aCoverLineLeavesSceneWordsBeforeASpeakerOut() {
        val line = OcrLine("YHO Lucia: Come here.", OcrRect(0, 0, 210, 20), null, listOf(
            OcrElement("YHO", OcrRect(0, 0, 30, 20), 0.9f), OcrElement("Lucia:", OcrRect(60, 0, 110, 20), 0.9f),
            OcrElement("Come", OcrRect(120, 0, 160, 20), 0.9f), OcrElement("here.", OcrRect(170, 0, 210, 20), 0.9f)), 0.9f, 0f)
        val cover = coverLine(line, 210, 20, floatArrayOf(0f, 0f, 1f, 1f))!!
        assertEquals("Lucia: Come here.", cover.text)
        assertEquals(60f / 210f, cover.box.left, 1e-6f)
        assertEquals(listOf("Lucia:", "Come", "here."), coverWordLine(line, 210, 20, floatArrayOf(0f, 0f, 1f, 1f))!!.words.map { it.text })
    }

    @Test fun everyDrawnPhoneFrameGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["frames"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "frame $i: ${actual[i]}")
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val messages = sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 && it.length <= 60 }.distinct().sorted()
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to messages.filterIndexed { i, _ -> i % 3 == 0 }
                .mapIndexed { index, text -> mapOf("id" to "$index", "english" to text, "turkish" to "TR $index") })))
        val random = Random(66)
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val settle = HudSettleTracker()
        val logged = LinkedHashSet<String>()
        val ids = HashMap<String, Int>()
        var time = 50_000L
        var sway = 0f
        // A chat stays on screen for a while; new messages come in now and then.
        var chat = List(4) { messages[random.nextInt(messages.size)] }
        val outgoing = BooleanArray(8) { random.nextBoolean() }
        return List(260) { number ->
            time += 150 + random.nextInt(200)
            sway = (sway + (random.nextInt(5) - 2) * 0.004f).coerceIn(-0.03f, 0.03f)
            if (random.nextInt(12) == 0) chat = chat.drop(1) + messages[random.nextInt(messages.size)]
            val pixels = Pixels(width, height)
            for (i in pixels.data.indices) pixels.data[i] = 0xff000000.toInt() or ((30 + (i / width * 3 + i % width) % 60) * 0x010101)
            val drawing = Drawing(pixels, random)
            val phoneUp = random.nextInt(6) != 0
            val slope = if (random.nextInt(4) == 0) 0.05f + random.nextInt(4) * 0.03f else 0f
            if (phoneUp) {
                val screenLeft = frameX(0.62f + sway)
                // The scene's light tints the whole phone now and then.
                val tint = if (random.nextInt(4) == 0) 0x100000 * (1 + random.nextInt(3)) else 0
                pixels.fill(screenLeft, 30, screenLeft + 268, 410, 0xffe9e9e9.toInt() - tint)
                drawing.text(listOf(listOf("Lucia", "Donnie", "Burned Man")[number / 40 % 3]), screenLeft + 90, 40, null, 0xff3060c0.toInt())
                var y = 80
                chat.forEachIndexed { index, text ->
                    val words = text.split(' ')
                    val lines = if (words.size > 5) listOf(words.take(words.size / 2).joinToString(" "), words.drop(words.size / 2).joinToString(" "))
                        else listOf(text)
                    val mine = outgoing[index]
                    val left = if (mine) screenLeft + 268 - 12 - lines.maxOf { it.length } * 8 else screenLeft + 12
                    if (y < 360) drawing.text(lines, left.coerceAtLeast(screenLeft + 4), y,
                        (if (mine) GtaPhone.OUTGOING_BACKGROUND else GtaPhone.INCOMING_BACKGROUND) - tint, GtaPhone.BUBBLE_TEXT, slope)
                    y += lines.size * 22 + 20
                }
                if (random.nextInt(5) == 0) drawing.text(listOf("New messages"), screenLeft + 80, 60, null, 0xff707070.toInt())
            }
            // The notification card in the corner and world text behind the phone.
            if (random.nextInt(5) == 0) drawing.text(listOf("Burned Man", "I sent you the cut"), frameX(0.80f), 340, 0xfff0f0f0.toInt(), 0xff202020.toInt())
            if (random.nextInt(4) == 0) drawing.text(listOf(listOf("PHARMACY", "AKB FLORIANA", "Fresh fish")[random.nextInt(3)]), 4, 20 + random.nextInt(300), null, 0xffe0e0e0.toInt())
            val log = Log()
            val blocks = drawing.blocks
            val kept = phone.phoneBlocks(2, blocks, pixels, region, time, if (random.nextBoolean()) memory else null, settle, logged, log)
            val units = phone.phoneCoverUnits(2, kept, width, height, region, time, logged, log)
            val sized = withTrueLineHeights(units, kept, width, height, region)
            val items = sized.map { unit -> CoverItem(ids.getOrPut(unit.text) { ids.size }, unit.text, unit.box, unit.lineHeight) }
            val changed = phone.votePhoneSides(items)
            fun box(b: CoverBox?) = b?.let { "${it.left.toBits()},${it.top.toBits()},${it.right.toBits()},${it.bottom.toBits()}" } ?: "-"
            val lines = blocks.flatMap { it.lines }.joinToString(";") { line ->
                val cover = coverLine(line, width, height, region)
                val words = coverWordLine(line, width, height, region)
                "${cover?.text}@${box(cover?.box)}/${words?.words?.joinToString(",") { it.text + "@" + box(it.box) }}"
            }
            "#$number kept=${kept.joinToString(",") { blocks.indexOf(it).toString() }} " +
                "units=${units.joinToString(";") { "${it.text}@${box(it.box)}/${it.lineHeight.toBits()}" }} " +
                "sized=${sized.joinToString(";") { it.lineHeight.toBits().toString() }} changed=$changed " +
                "screen=${box(phone.phoneScreen)}/${phone.phoneScreenAt} span=${phone.phoneSpan?.joinToString(",") { it.toBits().toString() }}/${phone.phoneSpanAt} " +
                "colours=${phone.phoneBlockColours.joinToString(";") { "${box(it.first)}:${it.second}" }} " +
                "surfaces=${phone.phoneSurfaces.joinToString(";") { "${box(it.first)}:${it.second}:${it.third}" }} " +
                "notes=${phone.phoneNoteBoxes.joinToString(";") { box(it) }} kinds=${phone.phoneKinds.entries.sortedBy { it.key }.joinToString(", ", "{", "}") { "${it.key}=${it.value}" }} " +
                "noteIds=${phone.phoneNotes.sorted()} lines=$lines log=${log.lines.joinToString(" | ")}"
        }
    }

    /** FNV-1a (64 bit) over the UTF-16 units, as hex. */
    private fun hash(value: String): String {
        var h = -0x340d631b7bdddcdbL
        for (c in value) {
            h = h xor c.code.toLong()
            h *= 0x100000001b3L
        }
        return h.toULong().toString(16)
    }

    private companion object {
        const val GOLDEN = "golden/gta-phone-reads.json"
    }

    @Test fun aPhoneCoverTakesItsBubblesColourAndKeepsIt() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val box = CoverBox(0.6f, 0.4f, 0.75f, 0.5f)
        val item = CoverItem(1, "Merhaba", box, 0.024f)
        val dusk = TextColours(0xCDB4B0, 0x4A4244)
        assertTrue(phone.colours.settle(listOf(item), 1000).isEmpty())
        phone.colours.measured = listOf(box to dusk)
        assertEquals(mapOf(1 to dusk), phone.colours.settle(listOf(item), 1000))
        // Video noise, then a read that measured nothing: the same colours.
        phone.colours.measured = listOf(box to TextColours(0xD2B8B2, 0x504648))
        assertEquals(mapOf(1 to dusk), phone.colours.settle(listOf(item), 1000))
        phone.colours.measured = emptyList()
        assertEquals(mapOf(1 to dusk), phone.colours.settle(listOf(item), 1000))
        // One read of a phone long lit, in other light: not yet. The same colours for over a second: taken.
        val day = TextColours(0xF6EFE8, 0x2A2A2A)
        phone.colours.measured = listOf(box to day)
        assertFalse(phone.phoneColoursChanged(listOf(item), 5000))
        phone.colours.measured = listOf(box to dusk)
        assertFalse(phone.phoneColoursChanged(listOf(item), 5300))
        phone.colours.measured = listOf(box to day)
        for (now in 5600L..6700L step 100) assertFalse(phone.phoneColoursChanged(listOf(item), now), "changed at $now")
        assertTrue(phone.phoneColoursChanged(listOf(item), 6800))
        assertEquals(mapOf(1 to day), phone.colours.shown)
        // Another bubble of that side, measured a little otherwise: the very same colours.
        val below = CoverBox(0.6f, 0.6f, 0.75f, 0.7f)
        phone.colours.measured = listOf(box to day, below to TextColours(0xF2EAE4, 0x404040))
        assertEquals(mapOf(1 to day, 2 to day), phone.colours.settle(listOf(item, CoverItem(2, "Selam", below, 0.024f)), 6900))
        // The covers gone: forgotten.
        assertTrue(phone.colours.settle(emptyList(), 7000).isEmpty())
    }

    @Test fun anotherMessageInACoversPlaceBringsItsOwnColours() {
        // 23 Dec log: the blue reply took the id of a white message and stood white for eight seconds.
        val box = CoverBox(0.6f, 0.5f, 0.75f, 0.6f)
        val colours = SteadyCoverColours()
        val white = TextColours(0xFFFFFC, 0x2A2A2A)
        val blue = TextColours(0x6B83D5, 0xFBFDFE)
        fun look(source: String, seen: TextColours, now: Long): TextColours? {
            colours.measured = listOf(box to seen)
            return colours.settle(listOf(CoverItem(3, "x", box, 0.02f, source = source)), now)[3]
        }
        assertEquals(white, look("Thanks Sweat Juicy.", white, 1_000))
        assertEquals(white, look("Thanks Sweat Juiey.", blue, 5_000))
        assertEquals(blue, look("Vogel was the first one. But yeah, business seems good.", blue, 5_300))
        // The picked reply's blue pulses: other colours for over a second are taken all the same.
        val pulse = SteadyCoverColours()
        fun pulsed(seen: TextColours, now: Long): TextColours? {
            pulse.measured = listOf(box to seen)
            return pulse.settle(listOf(CoverItem(3, "x", box, 0.02f, source = "Vogel was first.")), now)[3]
        }
        assertEquals(white, pulsed(white, 1_000))
        for (step in 0..11) assertEquals(white, pulsed(if (step % 2 == 0) blue else TextColours(0x4D65B5, 0xFFFFFF), 5_000L + step * 100))
        assertEquals(blue, pulsed(blue, 6_200))
    }

    @Test fun aPhonePutAwayIsGoneAfterTwoReadsWithoutItWhateverElseIsRead() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val chat = Drawing(Pixels(width, height).also { it.data.fill(0xff303030.toInt()) }, Random(1))
        val screenLeft = frameX(0.63f)
        chat.pixels.fill(screenLeft, 40, screenLeft + 270, 400, 0xffeeeeee.toInt())
        chat.text(listOf("Where are you?"), screenLeft + 12, 120, GtaPhone.INCOMING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        chat.text(listOf("On my way now."), screenLeft + 130, 180, GtaPhone.OUTGOING_BACKGROUND, GtaPhone.BUBBLE_TEXT)
        val street = Drawing(Pixels(width, height).also { it.data.fill(0xff202020.toInt()) }, Random(2))
        street.text(listOf("FANS WELCOME"), screenLeft + 12, 200, null, 0xffeeeeee.toInt())
        fun read(drawing: Drawing, now: Long) {
            phone.phoneBlocks(3, drawing.blocks, drawing.pixels, region, now, null, HudSettleTracker(), LinkedHashSet(), Log())
        }
        read(chat, 1_000)
        assertEquals(0, phone.emptyReads)
        read(street, 1_200)
        read(street, 1_400)
        assertEquals(2, phone.emptyReads)
        read(chat, 1_600)
        assertEquals(0, phone.emptyReads)
    }

    @Test fun messagesShareOneInkAndNotesKeepTheirs() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val boxes = List(3) { CoverBox(0.6f, 0.2f + it * 0.1f, 0.75f, 0.24f + it * 0.1f) }
        phone.phoneNoteBoxes = listOf(boxes[2])
        val read = listOf(TextColours(0x74767A, 0x1C1C1E), TextColours(0x74767A, 0x46484A), TextColours(0x707276, 0x5058A0))
        assertEquals(listOf(0x1C1C1E, 0x1C1C1E, 0x5058A0), phone.withOneInk(boxes.zip(read)).map { it.second.text })
        assertEquals(read.map { it.background }, phone.withOneInk(boxes.zip(read)).map { it.second.background })
    }

    @Test fun theCoversFollowAPhoneThatIsStillLightingUp() {
        // 23 Dec log: put up at 165, the phone was white 0.5 s later and its covers stood grey on it for 3 s.
        val box = CoverBox(0.6f, 0.2f, 0.75f, 0.3f)
        val item = CoverItem(1, "Kanka", box, 0.02f)
        val colours = SteadyCoverColours()
        fun look(ground: Int, ink: Int, now: Long): TextColours? {
            colours.measured = listOf(box to TextColours(ground, ink))
            return colours.settle(listOf(item), now)[1]
        }
        assertEquals(TextColours(0xB0A29C, 0x544A4A), look(0xB0A29C, 0x544A4A, 1_000))
        val white = TextColours(0xFFFFFD, 0x504A48)
        assertEquals(white, look(0xFFFFFD, 0x504A48, 1_300))
        // Once it is lit nothing pulls it back at once: a shadow must last.
        assertEquals(white, look(0xB0A29C, 0x544A4A, 1_600))
        assertEquals(white, look(0xFFFFFD, 0x504A48, 1_900))
        // Later a brighter read waits like any other.
        assertEquals(TextColours(0x807871, 0x342F2A), SteadyCoverColours().run {
            measured = listOf(box to TextColours(0x807871, 0x342F2A)); settle(listOf(item), 0); settle(listOf(item), 5_000)
            measured = listOf(box to white); settle(listOf(item), 5_100)[1] })
    }

    @Test fun aReplyToPickIsWhiteOnBlueHoweverItWasMeasured() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val reply = CoverBox(0.6f, 0.5f, 0.72f, 0.62f)
        val message = CoverBox(0.6f, 0.3f, 0.75f, 0.44f)
        phone.phoneGrounds = listOf(message to 0xFFFFFF, reply to 0x6B83D5)
        // The white phone around it taken for its ground, and the blue for its letters.
        assertEquals(TextColours(0x6B83D5, 0xFFFFFF), phone.replyLook(reply, TextColours(0xFFFFFF, 0x5267C5)))
        assertEquals(TextColours(0x6888E7, 0xFFFFFF), phone.replyLook(reply, TextColours(0x6888E7, 0x2A2A2A)))
        assertEquals(TextColours(0x6B83D5, 0xFFFFFF), phone.replyLook(reply, null))
        // A message keeps its own.
        val look = TextColours(0xFFFFFF, 0x2A2A2A)
        assertEquals(look, phone.replyLook(message, look))
        assertNull(phone.replyLook(message, null))
        // Its letters measured paler in one read than in the next: the same dark ink.
        val inks = listOf(0x0E0C0A, 0x827A77, 0x6B6A6D, 0x888482)
            .map { ink -> phone.withOneInk(listOf(message to TextColours(0xFFFFFC, ink))).single().second.text }
        assertEquals(listOf(0x0E0C0A, 0x2A2A2A, 0x2A2A2A, 0x2A2A2A), inks)
    }

    @Test fun palePrintOnAWhitePhoneIsWrittenDark() {
        val phone = GtaPhoneReads(HashMap(), HashSet())
        val boxes = List(3) { CoverBox(0.6f, 0.2f + it * 0.1f, 0.75f, 0.24f + it * 0.1f) }
        val read = listOf(TextColours(0xFFFFFF, 0xE7E1E2), TextColours(0xFDFDFD, 0xD8D8D8))
        assertEquals(listOf(0xFFFFFF to 0x2A2A2A, 0xFDFDFD to 0x2A2A2A),
            phone.withOneInk(boxes.zip(read)).map { it.second.background to it.second.text })
        // Letters too pale to be measured: the bubble's ground all the same.
        phone.phoneGrounds = listOf(boxes[2] to 0xFFFFFF)
        assertEquals(TextColours(0xFFFFFF, 0x2A2A2A), phone.groundLook(boxes[2]))
        assertNull(phone.groundLook(boxes[0]))
    }
}
