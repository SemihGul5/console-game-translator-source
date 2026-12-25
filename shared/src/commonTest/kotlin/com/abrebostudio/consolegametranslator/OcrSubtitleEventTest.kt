package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's speaker colours, button icon memory and subtitle event (3d-2, piece 7c) before they
 * move: drawn speaker labels (coloured, white or grey names over white text), reads with icons and their misspelt
 * rereads, and live or pack translations (some with "<unk>", echoes or no letters) go through them with a recording
 * [CoverHost], and every step's results must equal golden/ocr-subtitle-event.json, made by this test in the app before
 * the move (RECORD_GOLDEN=1).
 */
class OcrSubtitleEventTest {
    private class Pixels(override val width: Int, override val height: Int) : OcrPixels {
        val data = IntArray(width * height)
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int) = data[y * width + x]
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            require(x >= 0 && y >= 0 && x + width <= this.width && y + height <= this.height) { "outside" }
            for (row in 0 until height) for (column in 0 until width) pixels[offset + row * stride + column] = data[(y + row) * this.width + x + column]
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = "png"
    }

    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add(message) }
    }

    private class Host : CoverHost {
        override val screenIndex = 3
        override val phoneIndex = 2
        override var targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = Log()
        val trackers = HashMap<Int, SubtitleCoverTracker>()
        val holds = HashMap<Int, PartialReadHold>()
        val events = mutableListOf<Map<String, Any?>>()
        var covers = true
        override fun hudCoverArea(index: Int) = index != 0
        override fun targetIsTurkish() = targetLanguageCode.startsWith("tr")
        override fun isCloudEngine() = false
        override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? = null
        override fun screenMenuHolds(now: Long) = false
        override fun elapsedRealtime() = 0L
        override fun emitCovers(index: Int, items: List<CoverItem>) {}
        override fun showsPackLine(index: Int) = false
        override fun coverColoursOutdated(index: Int) = false
        override fun coverEnabled(index: Int) = covers
        override fun partialHold(index: Int) = holds.getOrPut(index) { PartialReadHold() }
        override fun sendEvent(event: Map<String, Any?>) { events += event }
    }

    /** A line "Name: text" whose name is inked [nameInk] and whose words are white, on a dark ground. */
    private fun label(pixels: Pixels, text: String, top: Int, nameInk: Int, nameWords: Int = 0): OcrLine {
        var x = 10
        val words = text.split(' ')
        // A name read without its colon: its first [nameWords] words are inked.
        val colon = words.indexOfFirst { it.endsWith(":") }.takeIf { it >= 0 } ?: (nameWords - 1)
        val elements = words.mapIndexed { index, word ->
            val box = OcrRect(x, top, x + word.length * 10, top + 20)
            for (y in box.top + 3 until box.bottom - 3) for (px in box.left until box.right)
                if ((px - box.left) % 3 != 2) pixels.data[y * pixels.width + px] = if (index <= colon) nameInk else 0xffffffff.toInt()
            x += word.length * 10 + 8
            OcrElement(word, box, 0.9f)
        }
        return OcrLine(text, OcrRect(10, top, x - 8, top + 20), null, elements, 0.9f, 0f)
    }

    @Test fun aColouredNameSettlesAfterAgreeingFramesAndOptionsSwitchItOff() {
        val colours = SpeakerColours()
        colours.setSpeakerColorOptions(true, null)
        repeat(3) {
            val pixels = Pixels(400, 60).also { it.data.fill(0xff101010.toInt()) }
            colours.recordSpeakerColours(0, listOf(label(pixels, "Lucia: Come here now.", 20, 0xffe8c040.toInt())), pixels, null, Log())
        }
        assertNotNull(colours.speakerColorFor("Lucia"))
        colours.setSpeakerColorOptions(false, null)
        assertNull(colours.speakerColorFor("Lucia"))
    }

    @Test fun aNameReadWithoutItsColonIsColouredWhenThePackFoundIt() {
        val colours = SpeakerColours()
        colours.setSpeakerColorOptions(true, null)
        repeat(3) {
            val pixels = Pixels(400, 60).also { it.data.fill(0xff101010.toInt()) }
            val line = label(pixels, "Saga Come here now.", 20, 0xffe8c040.toInt(), nameWords = 1)
            colours.recordSpeakerColours(0, listOf(line), pixels, "Saga", Log())
        }
        assertNotNull(colours.speakerColorFor("Saga"))
        // Without the pack's speaker, or with another one, nothing is sampled.
        val other = SpeakerColours().also { it.setSpeakerColorOptions(true, null) }
        repeat(3) {
            val pixels = Pixels(400, 60).also { it.data.fill(0xff101010.toInt()) }
            val line = label(pixels, "Saga Come here now.", 20, 0xffe8c040.toInt(), nameWords = 1)
            other.recordSpeakerColours(0, listOf(line), pixels, null, Log())
            other.recordSpeakerColours(0, listOf(line), pixels, "Logan", Log())
        }
        assertNull(other.speakerColorFor("Saga"))
        assertNull(other.speakerColorFor("Logan"))
    }

    @Test fun aRereadSpeltSlightlyDifferentlyFindsItsIcons() {
        val icons = IconReads(HashMap())
        val icon = ButtonIcon("png", CoverBox(0f, 0f, 0.1f, 0.1f))
        icons.rememberIcons(1, "Hold to sprint past the guards", listOf(icon))
        assertEquals(listOf(icon), icons.iconsFor(1, "Hold to sprint past the guards"))
        assertEquals(listOf(icon), icons.iconsFor(1, "Hold to sprint past the guard s"))
        assertEquals(emptyList<ButtonIcon>(), icons.iconsFor(1, "Something else entirely"))
    }

    @Test fun anUnknownTokenOrAnEchoIsNeverShown() {
        val host = Host()
        host.emitSubtitleText(0, "Come here.", "<unk> gel.", "live_translation", "opus")
        host.emitSubtitleText(0, "Hello there.", "Hello there.", "live_translation", "opus")
        assertEquals(emptyList<Map<String, Any?>>(), host.events)
        host.emitSubtitleText(0, "Come here.", "Buraya gel.", "live_translation", "opus")
        assertEquals("Buraya gel.", host.events.single()["text"])
    }

    /** A game file without any speaker, and a name in front of the line on screen. */
    private val nameless = GameTranslationMemory.parse("tlou", "en", "tr", """{"game":"tlou","source":"en","target":"tr",
        "entries":[{"id":"1","english":"Hey, can I get your number?","turkish":"Hey, numaranı alabilir miyim?"},
        {"id":"2","english":"We should leave before nightfall.","turkish":"Gece çökmeden gitmeliyiz."}]}""")

    private fun shown(host: Host, read: String): String {
        val match = requireNotNull(selectSubtitleSource(read, 0f, nameless) { error("not in the pack: $read") }.memoryMatch)
        host.emitSubtitleText(0, read, match.target, "game_memory", "none", match)
        return host.events.last()["text"] as String
    }

    @Test fun aNameTheGameFileDoesNotKnowIsShownOrHiddenAsTheUserChose() {
        val host = Host()
        val reads = listOf("Joel: Hey, can I get your number?", "JOEL: Hey, can I get your number?", "Joel: Hey, can l get your numher?")
        for (read in reads) assertEquals("${read.substringBefore(':')}: Hey, numaranı alabilir miyim?", shown(host, read))
        assertFalse(LABELLED_TEXT_KEY in host.events.last())
        host.speakerColours.namesShown = false
        for (read in reads) assertEquals("Hey, numaranı alabilir miyim?", shown(host, read))
        // Dubbing is told who speaks.
        assertEquals("Joel: Hey, numaranı alabilir miyim?", host.events.last()[LABELLED_TEXT_KEY])
        assertEquals("Joel", host.events.last()["speaker"])
        // A live translation, a line without a speaker, an interface word and another area.
        host.emitSubtitleText(0, "Joel: Come here.", "Joel: Buraya gel.", "live_translation", "opus")
        assertEquals("Buraya gel.", host.events.last()["text"])
        host.emitSubtitleText(0, "Watch out, come here.", "Dikkat: buraya gel.", "live_translation", "opus")
        assertEquals("Dikkat: buraya gel.", host.events.last()["text"])
        host.emitSubtitleText(1, "Joel: Come here.", "Joel: Buraya gel.", "live_translation", "opus")
        assertEquals("Joel: Buraya gel.", host.events.last()["text"])
    }

    @Test fun hiddenNamesLeaveInterfaceWordsAndTellSpeakersApart() {
        assertEquals("Hedef: Kaç.", withoutSpeakerNames("Hedef: Kaç.", "Objective: Run away.", null))
        assertEquals("Objective: Kaç.", withoutSpeakerNames("Objective: Kaç.", "Objective: Run away.", "Objective"))
        assertEquals("- Nereye?\n- Eve gidiyoruz.",
            withoutSpeakerNames("Joel: Nereye?\nEllie: Eve gidiyoruz.", "Joel: Where to? Ellie: We go home.", null))
        // Names written in Arabic, and only the first name of a line goes.
        assertEquals("تعال إلى هنا.", withoutSpeakerNames("جويل: تعال إلى هنا.", "Joel: Come here.", null))
        assertEquals("Dikkat: Kaç.", withoutSpeakerNames("Joel: Dikkat: Kaç.", "Joel: Careful: Run.", "Joel"))
    }

    @Test fun everyStepGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["steps"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "step $i: ${actual[i]}")
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val dialogue = sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 && it.length <= 34 }.distinct().sorted()
        val names = listOf("Lucia", "Jason", "Cal", "Isabella", "Devil's Dozen Contact")
        val inks = listOf(0xffe8c040.toInt(), 0xff40a0f0.toInt(), 0xffffffff.toInt(), 0xffb0b0b0.toInt(), 0xffe04060.toInt())
        val random = Random(909)
        val host = Host()
        val out = mutableListOf<String>()
        repeat(500) { step ->
            if (step % 120 == 0) host.speakerColours.setSpeakerColorOptions(step % 240 == 0, if (step % 360 == 120) 0x33cc99 else null)
            host.covers = random.nextInt(3) != 0
            host.targetLanguageCode = if (random.nextInt(8) == 0) "en" else "tr"
            val area = random.nextInt(3)
            // A frame with one or two speakers' lines, drawn.
            val pixels = Pixels(420, 70).also { it.data.fill(if (random.nextBoolean()) 0xff101418.toInt() else 0xff5a6070.toInt()) }
            val speaker = random.nextInt(names.size)
            val text = dialogue[random.nextInt(dialogue.size)]
            val lines = mutableListOf(label(pixels, "${names[speaker]}: $text", 8, inks[(speaker + step / 200) % inks.size]))
            if (random.nextInt(4) == 0) lines += label(pixels, "${names[(speaker + 1) % names.size]}: Yeah.", 38, inks[(speaker + 1) % inks.size])
            val log = Log()
            if (host.speakerColours.speakerColorsEnabled)
                host.speakerColours.recordSpeakerColours(area, lines, pixels, if (random.nextBoolean()) names[random.nextInt(names.size)] else null, log)
            // Icons beside the read, then a reread spelt a little differently.
            val source = lines.joinToString(" ") { it.text }
            if (random.nextInt(3) == 0) host.iconReads.rememberIcons(area, source, List(1 + random.nextInt(2)) { ButtonIcon("png$it", CoverBox(0f, 0f, 0.1f, 0.1f)) })
            val reread = if (random.nextBoolean()) source else source.replaceFirst('e', 'c')
            val translated = when (random.nextInt(7)) {
                0 -> "<unk> " + text
                1 -> reread
                2 -> ", ..."
                3 -> "TR: ${names[speaker]}: Çeviri $step"
                else -> "Çeviri $step, ${text.length} harf"
            }
            val match = if (random.nextInt(4) == 0) GameTranslationMatch("game", "id$step", null, null,
                if (random.nextBoolean()) names[speaker] else null, text, "Paket $step", 0.99, "exact") else null
            host.events.clear()
            host.ocrLog.lines.clear()
            host.emitSubtitleText(area, if (random.nextInt(10) == 0) "A" else reread, translated,
                listOf("live_translation", "live_cache", "game_memory")[random.nextInt(3)], listOf("opus", "mlkit", "none")[random.nextInt(3)], match)
            val book = names.joinToString(",") { "${host.speakerColours.speakerColorFor(it)}/${host.speakerColours.speakerColors.isColourless(it)}" }
            out += "#$step area=$area book=$book v=${host.speakerColours.speakerColors.version} " +
                "icons=${host.iconReads.iconsFor(area, reread).map { it.png }} event=${host.events.singleOrNull()?.let { e -> e.entries.sortedBy { it.key }.joinToString(", ", "{", "}") { "${it.key}=${it.value}" } }} " +
                "live=${host.trackers[area]?.hasLiveText()} log=${(log.lines + host.ocrLog.lines).joinToString(" | ")}"
        }
        return out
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
        const val GOLDEN = "golden/ocr-subtitle-event.json"
    }
}
