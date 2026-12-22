package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's evaluation of one OCR result (3d-2, piece 9) before it moves: [SceneScenario]'s frames,
 * drawn as pixels, go through [evaluateRead] in the subtitle strip, a HUD area, the phone's and the whole screen's
 * areas, with and without a pack, covers, speaker colours and the dialogue filter, on a recording [OcrReadHost]; every
 * read's result and the host's state must equal golden/ocr-read.json, made by this test in the app before the move
 * (RECORD_GOLDEN=1).
 */
class OcrReadTest {
    private class Pixels(override val width: Int, override val height: Int) : OcrPixels {
        val data = IntArray(width * height)
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int): Int {
            require(x in 0 until width && y in 0 until height) { "outside" }
            return data[y * width + x]
        }
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            require(x >= 0 && y >= 0 && x + width <= this.width && y + height <= this.height) { "outside" }
            for (row in 0 until height) for (column in 0 until width) pixels[offset + row * stride + column] = data[(y + row) * this.width + x + column]
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = "png:$left,$top,$width,$height"
    }

    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add("I $message") }
        override fun debug(message: String) { lines.add("D $message") }
    }

    private class Host(private val areas: List<FloatArray>) : OcrReadHost {
        var now = 0L
        var memory: GameTranslationMemory? = null
        var covers = true
        var menu = false
        val menuCalls = mutableListOf<String>()
        override var screenIndex = 3
        override val phoneIndex = 2
        override val targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = Log()
        override val regionStates = mutableListOf<RegionState>()
        override val regions get() = areas
        override val regionSettings = List(4) { OcrRegionSettings() }
        override val sampleIntervalMillis = 100L
        override val translationEngine = "opus"
        override val sourceLanguageCode = "en"
        override val translationModelReady = true
        override val translationCache: MutableMap<String, String> = HashMap()
        override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
        override val cloudRetry = CloudTranslationRetryPolicy { now }
        override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = HashMap()
        override val sceneMotion: MutableMap<Int, SceneMotionTracker> = HashMap()
        override val subtitleBand = SubtitleBand()
        override val hudSettle: MutableMap<Int, HudSettleTracker> = HashMap()
        override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = HashMap()
        override val lastPackReads: MutableMap<Int, PackRead> = HashMap()
        override var screenTextOptions = ScreenTextOptions()
        override val areaColours: MutableMap<Int, SteadyCoverColours> = HashMap()
        override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
        override val screenMenuHoldsAt: (Long) -> Boolean = { menu }
        var gameSelected = true
        override val hasGameCheck: () -> Boolean = { gameSelected }
        override fun matchingGameMemory() = memory
        override fun observeScreenMenu(regionIndex: Int, blocks: List<OcrTextBlock>, width: Int, height: Int, region: FloatArray,
            now: Long, still: Boolean): Boolean {
            menuCalls += "menu:$regionIndex:${blocks.size}:$width:$height"
            return menu
        }
        override fun hudCoverArea(index: Int) = index != 0
        override fun targetIsTurkish() = true
        override fun isCloudEngine() = false
        override fun coverTracker(index: Int) = SubtitleCoverTracker()
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? = null
        override fun screenMenuHolds(now: Long) = menu
        override fun elapsedRealtime() = now
        override fun emitCovers(index: Int, items: List<CoverItem>) {}
        override fun showsPackLine(index: Int) = false
        override fun coverColoursOutdated(index: Int) = false
        override fun coverEnabled(index: Int) = covers
        override fun partialHold(index: Int) = PartialReadHold()
        override fun sendEvent(event: Map<String, Any?>) {}
        override fun liveTranslationSupported() = true
        override fun cloudCachedTranslation(key: String): String? = null
        override fun dropPendingCloudRequest(index: Int) {}
        override fun existingPartialHold(index: Int): PartialReadHold? = null
        val shownTrackers = HashMap<Int, SubtitleCoverTracker>()
        override fun existingCoverTracker(index: Int): SubtitleCoverTracker? = shownTrackers[index]
        override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {}
        override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {}
        override fun ensureTranslationModel() {}
    }

    private fun draw(frame: SceneScenario.Frame, random: Random, extra: List<OcrTextBlock>): Pixels {
        val pixels = Pixels(frame.area.width, frame.area.height)
        pixels.data.fill(listOf(0xff181c24.toInt(), 0xffe4e0d6.toInt(), 0xff606878.toInt())[random.nextInt(3)])
        for (block in frame.result.textBlocks + extra) {
            if (random.nextInt(3) == 0) block.boundingBox?.let { box ->
                for (y in (box.top - 6).coerceAtLeast(0) until (box.bottom + 6).coerceAtMost(pixels.height))
                    for (x in (box.left - 6).coerceAtLeast(0) until (box.right + 6).coerceAtMost(pixels.width))
                        pixels.data[y * pixels.width + x] = if (random.nextBoolean()) 0xffeeeeee.toInt() else 0xff202a40.toInt()
            }
            val ink = listOf(0xffffffff.toInt(), 0xff101010.toInt(), 0xffe8c040.toInt())[random.nextInt(3)]
            for (line in block.lines) for (element in line.elements) element.boundingBox?.let { b ->
                for (y in (b.top + 3).coerceAtLeast(0) until (b.bottom - 3).coerceAtMost(pixels.height))
                    for (x in b.left.coerceAtLeast(0) until b.right.coerceAtMost(pixels.width))
                        if ((x - b.left) % 3 != 2) pixels.data[y * pixels.width + x] = ink
            }
        }
        return pixels
    }

    @Test fun aSubtitleLineFromThePackIsChosenAndAPlateBesideItIsLeftOut() {
        val strip = floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)
        val host = Host(listOf(strip))
        host.memory = GameTranslationMemory.parse("test-game", "en", "tr", """{"game":"test-game","source":"en","target":"tr",
            "entries":[{"id":"1","english":"We should leave before nightfall.","turkish":"Gece çökmeden gitmeliyiz."}]}""")
        fun line(text: String, left: Int) = OcrLine(text, OcrRect(left, 60, left + text.length * 12, 90), null,
            text.split(' ').let { words -> var x = left; words.map { w -> OcrElement(w, OcrRect(x, 60, x + w.length * 12, 90), 0.9f).also { x += w.length * 12 + 12 } } },
            0.9f, 0f)
        val blocks = listOf(OcrTextBlock("We should leave before nightfall.", OcrRect(100, 60, 500, 90), listOf(line("We should leave before nightfall.", 100))),
            OcrTextBlock("8ZJK 264", OcrRect(600, 10, 700, 40), listOf(line("8ZJK 264", 600).let { OcrLine(it.text, OcrRect(600, 10, 700, 40), null, it.elements, 0.9f, 0f) })))
        val read = host.evaluateRead(OcrText("", blocks), Pixels(742, 158), 0, null, false, 0, 0, false)
        assertEquals("1", read.selected.memoryMatch?.entryId)
        assertEquals("We should leave before nightfall.", read.rawText)
    }

    /** GTA 6's car panel counts as a menu while the game runs on: the phone hint changed hands and look (23 Dec log). */
    @Test fun aControlHintStaysWithTheSubtitleAreaWhenAMenuComesUp() {
        val strip = floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)
        val whole = floatArrayOf(0f, 0f, 1f, 1f)
        val host = Host(listOf(strip, floatArrayOf(0f, 0f, 0.1f, 0.1f), floatArrayOf(0.8f, 0f, 0.1f, 0.1f), whole))
        host.menu = true
        fun block(text: String, left: Int, top: Int): OcrTextBlock {
            var x = left
            val words = text.split(' ').map { w -> OcrElement(w, OcrRect(x, top, x + w.length * 9, top + 20), 0.9f).also { x += w.length * 9 + 8 } }
            val box = OcrRect(left, top, x - 8, top + 20)
            return OcrTextBlock(text, box, listOf(OcrLine(text, box, null, words, 0.9f, 0f)))
        }
        // The hint at the bottom of the screen: 520-740 of 1280, 676-696 of 720.
        fun screen(hint: String) = OcrText("", listOf(block(hint, 520, 676), block("SELL VALUE", 988, 600)))
        fun strip(hint: String) = OcrText("", listOf(block(hint, 251, 114)))
        fun read(index: Int, text: OcrText) = host.evaluateRead(text, if (index == 0) Pixels(742, 158) else Pixels(1280, 720), index, null,
            false, 0, 0, false).coverUnits.orEmpty().map { it.text }

        // Nobody showed it before the menu: the whole screen's area writes it, as everything of a menu.
        assertEquals(emptyList(), read(0, strip("Press to use your phone")))
        assertTrue(read(3, screen("Press to use your phone")).any { "phone" in it })

        val tracker = SubtitleCoverTracker()
        tracker.observe(listOf(CoverObservation(CoverUnit("Press to use your phone", CoverBox(520 / 1280f, 676 / 720f, 732 / 1280f, 696 / 720f), 0.028f),
            CoverMatch("g:1:-1", "Telefonunuzu kullanmak için basın", true, line = "Press to use your phone"))), 0)
        host.shownTrackers[0] = tracker
        for (misread in listOf("Press to use your phone", "Pres$ to use your phone", "to use your phone")) {
            assertEquals(listOf(misread), read(0, strip(misread)))
            assertTrue(read(3, screen(misread)).none { "phone" in it }, misread)
        }
        // Another text in its place belongs to the menu.
        assertEquals(emptyList(), read(0, strip("Change category")))
        assertTrue("Change category" in read(3, screen("Change category")))

        // No subtitle area: the whole screen's own cover of a hint is not another area's.
        val alone = Host(listOf(whole))
        alone.menu = true
        alone.screenIndex = 0
        alone.shownTrackers[0] = tracker
        assertTrue(alone.evaluateRead(screen("Press to use your phone"), Pixels(1280, 720), 0, null, false, 0, 0, false)
            .coverUnits.orEmpty().any { "phone" in it.text })
    }

    /** The subtitle strip's right edge cuts GTA 6's car panel until it counts as a menu: "TRACK" for "TRACKER" (23 Dec log). */
    @Test fun aLabelCutByTheAreasEdgeIsNoSubtitle() {
        val silent = object : OcrLog { override val enabled = false; override fun info(message: String) {} }
        fun line(text: String, left: Int, right: Int, top: Int) = OcrLine(text, OcrRect(left, top, right, top + 20), null, emptyList(), 0.9f, 0f)
        fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text }, lines[0].boundingBox, lines.toList())
        fun kept(blocks: List<OcrTextBlock>, region: FloatArray = floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)) =
            withoutCutWords(0, blocks, 743, region, silent).flatMap { it.lines }.map { it.text }
        val hint = block(line("Press to use your phone", 251, 463, 114))
        // "SELL" and "COST" end a little before the edge, their next word lies behind it.
        assertEquals(listOf("Press to use your phone"),
            kept(listOf(block(line("TRACK", 719, 743, 5), line("SELL", 719, 740, 36), line("COST", 719, 735, 67)), hint)))
        assertEquals(listOf("Press to use your phone"), kept(listOf(block(line("CKER", 0, 30, 5)), hint)))
        // An area that ends with the screen cuts nothing off.
        assertEquals(listOf("TRACK"), kept(listOf(block(line("TRACK", 719, 743, 5))), floatArrayOf(0f, 0.78f, 1f, 0.22f)))
        // Subtitles: short in the middle or at the left, punctuated, long, and a sentence's wrapped last word.
        for (subtitle in listOf(line("Right", 350, 400, 60), line("Right", 6, 50, 60), line("Easy.", 690, 742, 60),
            line("You wanna take her to the shop", 300, 742, 60))) assertEquals(listOf(subtitle.text), kept(listOf(block(subtitle))))
        assertEquals(listOf("You wanna take her to the", "shop"),
            kept(listOf(block(line("You wanna take her to the", 0, 400, 60), line("shop", 0, 40, 84)))))
    }

    @Test fun everySyntheticReadGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["reads"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "read $i: ${actual[i]}")
    }

    private fun line(text: String, left: Int, top: Int): OcrLine {
        var x = left
        val elements = text.split(' ').map { word -> OcrElement(word, OcrRect(x, top, x + word.length * 12, top + 24), 0.9f).also { x += word.length * 12 + 12 } }
        return OcrLine(text, OcrRect(left, top, x - 12, top + 24), null, elements, 0.9f, 0f)
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val dialogue = sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 }.distinct().sorted()
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to (listOf("SELECT", "BACK", "Hold to skip", "Donnie") +
                dialogue.filterIndexed { i, _ -> i % 3 == 0 }).mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to "TR $index") +
                    (if (index % 5 == 0) mapOf("speaker" to "Lucia") else emptyMap())
            })))
        val scenario = SceneScenario(dialogue, seed = 909)
        val host = Host(scenario.areas.map { it.region })
        host.speakerColours.setSpeakerColorOptions(true, null)
        val random = Random(919)
        return scenario.frames(perArea = 110).mapIndexed { number, frame ->
            val area = frame.area
            host.now = frame.time
            host.memory = if (random.nextInt(4) == 0) null else memory
            host.covers = random.nextInt(3) != 0
            host.menu = frame.menuHolds && random.nextBoolean()
            host.gameSelected = random.nextBoolean()
            host.menuCalls.clear(); host.ocrLog.lines.clear(); host.screenUnitColours = emptyList()
            // Speaker labels and a sender above a message now and then.
            val extra = mutableListOf<OcrTextBlock>()
            if (random.nextInt(3) == 0) {
                val top = random.nextInt((area.height - 70).coerceAtLeast(1))
                extra += OcrTextBlock("x", OcrRect(10, top, 300, top + 24), listOf(line("Lucia: ${dialogue[random.nextInt(dialogue.size)].take(30)}", 10, top)))
                if (random.nextBoolean()) extra += OcrTextBlock("y", OcrRect(10, top + 34, 200, top + 58), listOf(line("Hold to skip", 10, top + 34)))
            }
            val result = OcrText(frame.result.text, frame.result.textBlocks + extra)
            val pixels = draw(frame, random, extra)
            val crop = if (area.screen && random.nextBoolean()) floatArrayOf(0.1f, 0.1f, 0.8f, 0.8f) else null
            val evaluated = host.evaluateRead(result, pixels, area.index, crop, frame.debugOnly, frame.time - 40,
                if (random.nextInt(4) == 0) 1 else 0, random.nextBoolean())
            fun box(b: CoverBox) = "${b.left.toBits()},${b.top.toBits()},${b.right.toBits()},${b.bottom.toBits()}"
            val match = evaluated.selected.memoryMatch
            "#$number area=${area.index} raw=${evaluated.rawText} conf=${evaluated.rawConfidence.toBits()} " +
                "text=${evaluated.selected.text} sconf=${evaluated.selected.confidence.toBits()} " +
                "match=${match?.let { "${it.entryId}/${it.matchType}/${it.target}/${it.speaker}" } ?: "-"} memory=${evaluated.memory != null} " +
                "lookup=${evaluated.lookupMillis} units=${evaluated.coverUnits?.joinToString(";") { "${it.text}@${box(it.box)}/${it.lineHeight.toBits()}/${it.prompt}" }} " +
                "icons=${evaluated.icons.joinToString(";") { "${it.png}@${box(it.box)}" }} sender=${evaluated.coverSender} " +
                "recovery=${evaluated.recoveryRead()} colours=${host.screenUnitColours.map { box(it.first) + ":" + it.second }} " +
                "calls=${host.menuCalls} pack=${host.lastPackReads[area.index]?.let { "${it.text}/${it.match.entryId}/${it.at}" }} " +
                "book=${listOf("Lucia", "Jason", "Cal").map { host.speakerColours.speakerColorFor(it) }} log=${host.ocrLog.lines}"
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
        const val GOLDEN = "golden/ocr-read.json"
    }
}
