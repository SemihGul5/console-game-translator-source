package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's cover decisions (3d-2, piece 7b) before they move: [SceneScenario]'s frames, cut into
 * cover units as the app does, go through [updateCovers] with a recording [CoverHost] (a label asked for is in its
 * cache from the next frame on), and every frame's covers sent, label requests and remembered label keys must equal
 * golden/ocr-covers.json, made by this test in the app before the move (RECORD_GOLDEN=1).
 */
class OcrCoversTest {
    private class Host(var now: Long = 0L) : CoverHost {
        override val screenIndex = 3
        override val phoneIndex = 2
        override var targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        val trackers = HashMap<Int, SubtitleCoverTracker>()
        val cache = HashMap<String, String>()
        val asked = mutableListOf<String>()
        val sent = mutableListOf<String>()
        var cloud = false
        var menu = false
        var packLine = false
        var newColours = false
        override fun hudCoverArea(index: Int) = index != 0
        override fun targetIsTurkish() = targetLanguageCode.startsWith("tr")
        override fun isCloudEngine() = cloud
        override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? {
            cache[key]?.let { return it }
            if (request) {
                asked += "$key/$hudContext"
                // The engine answers before the next frame.
                cache[key] = if (text.length % 5 == 0) text else "TR[$text]"
            }
            return null
        }
        override fun screenMenuHolds(now: Long) = menu
        override fun elapsedRealtime() = now
        override fun emitCovers(index: Int, items: List<CoverItem>) {
            sent += "area=$index " + items.joinToString(";") { item ->
                "${item.id}:${item.text}@${item.box.left.toBits()},${item.box.top.toBits()},${item.box.right.toBits()}," +
                    "${item.box.bottom.toBits()}/${item.lineHeight.toBits()}/${item.icons}/${item.fit}"
            }
        }
        override fun showsPackLine(index: Int) = packLine
        override fun coverColoursOutdated(index: Int) = newColours
        // The subtitle event's part of the host (piece 7c); the cover decisions do not use it.
        override fun coverEnabled(index: Int) = true
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = object : OcrLog {
            override val enabled = false
            override fun info(message: String) {}
        }
        override fun partialHold(index: Int) = PartialReadHold()
        override fun sendEvent(event: Map<String, Any?>) {}
    }

    private val pack = GameTranslationMemory.parse("test-game", "en", "tr", """{"game":"test-game","source":"en","target":"tr",
        "entries":[{"id":"1","english":"We should leave before nightfall.","turkish":"Gece çökmeden gitmeliyiz."},
        {"id":"2","english":"SELECT","turkish":"SELECT"}]}""")

    private fun unit(text: String, top: Float, prompt: Boolean = false) = CoverUnit(text, CoverBox(0.2f, top, 0.8f, top + 0.04f), 0.03f, prompt)

    @Test fun aPackLineIsCoveredAtOnceAndAnEchoLabelAsksTheEngineOnItsSecondFrame() {
        val host = Host(1000)
        host.updateCovers(0, listOf(unit("We should leave before nightfall.", 0.8f)), pack, emptyList(), null)
        assertTrue(host.sent.single().contains("Gece çökmeden gitmeliyiz."), host.sent.single())
        host.now = 1100
        host.updateCovers(1, listOf(unit("SELECT", 0.1f, prompt = true)), pack, emptyList(), null)
        assertEquals(emptyList<String>(), host.asked)
        host.now = 1200
        host.updateCovers(1, listOf(unit("SELECT", 0.1f, prompt = true)), pack, emptyList(), null)
        assertEquals(listOf("hud-label:select/true"), host.asked)
    }

    @Test fun aCoverShowsTheNameOnlyWhenTheUserWantsIt() {
        for (names in listOf(true, false)) for (text in listOf("Joel: We should leave before nightfall.",
            "Joel: We should leave before nightfall. We should leave before nightfall.")) {
            val host = Host(1000)
            host.speakerColours.namesShown = names
            host.updateCovers(0, listOf(unit(text, 0.8f)), pack, emptyList(), null)
            assertEquals(names, "Joel: Gece" in host.sent.single(), host.sent.single())
            assertTrue("Gece çökmeden gitmeliyiz." in host.sent.single(), host.sent.single())
        }
    }

    @Test fun thePacksNameIsNotWrittenUnderTheGamesOwn() {
        val named = GameTranslationMemory.parse("test-game", "en", "tr", """{"game":"test-game","source":"en","target":"tr",
            "entries":[{"id":"1","english":"Ah, I feel better. Stronger.","turkish":"Ah, daha iyiyim.","speaker":"Eivor"},
            {"id":"2","english":"What now?","turkish":"Şimdi ne olacak?","speaker":"Jason"},
            {"id":"3","english":"Let's not go.","turkish":"Gitmeyelim.","speaker":"Cal"},
            {"id":"4","english":"This door is locked.","turkish":"Kapı kilitli.","speaker":"Enzo"}]}""")
        fun cover(text: String, sender: String?) = Host(1000).also {
            it.updateCovers(0, listOf(unit(text, 0.8f)), named, emptyList(), null, sender) }.sent.single()
        // AC Valhalla: "EIVOR" stands above the line on the screen.
        cover("Ah, I feel better. Stronger.", "EIVOR").let { assertTrue(":Ah, daha iyiyim.@" in it, it) }
        // GTA 6: the name is in the line, and in its cover.
        cover("Jason: What now?", null).let { assertTrue(":Jason: Şimdi ne olacak?@" in it, it) }
        // The name's last letter lost.
        cover("Ca: Let's not go.", null).let { assertTrue(":Cal: Gitmeyelim.@" in it, it) }
        // A menu's words are spoken by nobody.
        val menu = Host(1000).also { it.updateCovers(3, listOf(unit("This door is locked.", 0.4f)), named, emptyList(), null) }
        assertTrue(":Kapı kilitli.@" in menu.sent.single(), menu.sent.single())
    }

    /** Each read cuts a hint's button anew: a blurred picture, two of them, the button recognised (23 Dec log). */
    @Test fun aHintsIconLooksTheSameInEveryAreaAndEveryTime() {
        ButtonGlyphs.remember("up-1", ButtonGlyph.DPAD_UP)
        ButtonGlyphs.remember("up-2", ButtonGlyph.DPAD_UP)
        val reads = IconReads(HashMap())
        assertEquals(emptyList(), reads.steadyLineIcons("phone", emptyList()))
        assertEquals(listOf("blur-1"), reads.steadyLineIcons("phone", listOf("blur-1")))
        assertEquals(listOf("blur-1"), reads.steadyLineIcons("phone", listOf("blur-2")))
        assertEquals(listOf("blur-1"), reads.steadyLineIcons("phone", listOf("blur-3", "scrap")))
        // The button recognised once is drawn from then on, always with the same picture behind it.
        assertEquals(listOf("up-1"), reads.steadyLineIcons("phone", listOf("up-1")))
        assertEquals(listOf("up-1"), reads.steadyLineIcons("phone", listOf("up-2")))
        repeat(5) { assertEquals(listOf("up-1"), reads.steadyLineIcons("phone", listOf("blur-$it", "scrap"))) }
        assertEquals(listOf("up-1"), reads.steadyLineIcons("phone", emptyList()))
        repeat(80) { ButtonGlyphs.remember("other-$it", ButtonGlyph.CROSS) }
        assertEquals(listOf(ButtonGlyph.DPAD_UP), iconGlyphs(reads.steadyLineIcons("phone", emptyList())).orEmpty())
        // Two icons read by mistake at first: the usual one takes over.
        reads.steadyLineIcons("ladder", listOf("a", "b"))
        assertEquals(listOf("a", "b"), reads.steadyLineIcons("ladder", listOf("c")))
        repeat(2) { reads.steadyLineIcons("ladder", listOf("c")) }
        assertEquals(listOf("c"), reads.steadyLineIcons("ladder", listOf("c")))
    }

    @Test fun aShownHintTakesItsOwnIconButNotAnotherReadsCut() {
        val tracker = SubtitleCoverTracker()
        fun read(now: Long, icon: String, steady: Boolean) = tracker.observe(listOf(CoverObservation(unit("Press to use your phone", 0.9f),
            CoverMatch("g:1:-1", "$ICON_PLACEHOLDER basın", true, listOf(icon), "Press to use your phone", steady))), now)
        assertEquals(listOf("blur"), read(0, "blur", steady = true)?.single()?.icons)
        assertNull(read(100, "other cut", steady = false))
        assertEquals(listOf("up"), read(200, "up", steady = true)?.single()?.icons)
        assertNull(read(300, "up", steady = true))
    }

    @Test fun theScreensInterfaceWordsTakeTheirFixedTurkish() {
        val host = Host(1000)
        host.updateCovers(3, listOf(unit("SET DESTINATION", 0.1f, prompt = true)), null, emptyList(), null)
        assertEquals(1, host.sent.size)
        assertFalse(host.sent.single().contains("SET DESTINATION@"), host.sent.single())
    }

    @Test fun everySyntheticFrameGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["frames"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "frame $i: ${actual[i]}")
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val dialogue = sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 }.distinct().sorted()
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to (listOf("SELECT", "BACK", "Hold to skip", "Donnie") +
                dialogue.filterIndexed { i, _ -> i % 3 == 0 }).mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to if (index == 0) "SELECT" else "TR $index")
            })))
        val random = Random(808)
        val host = Host()
        return SceneScenario(dialogue, seed = 808).frames(perArea = 110).mapIndexed { number, frame ->
            val area = frame.area
            host.now = frame.time
            host.cloud = random.nextInt(4) == 0
            host.menu = frame.menuHolds
            host.packLine = random.nextBoolean()
            host.newColours = random.nextInt(8) == 0
            host.targetLanguageCode = if (random.nextInt(6) == 0) "en" else "tr"
            host.asked.clear()
            host.sent.clear()
            val blocks = frame.result.textBlocks
            val units = if (area.screen) screenCoverUnits(blocks, area.width, area.height, area.region, memory, menu = frame.menuHolds)
                else areaCoverUnits(blocks, blocks, area.width, area.height, area.region, subtitleRegion = area.index == 0).units
            val rawText = ocrRawText(readingOrderLines(blocks))
            val areaMatch = if (random.nextBoolean()) memory.find(rawText) else null
            val icons = if (random.nextInt(4) == 0 && units.isNotEmpty()) {
                val u = units[random.nextInt(units.size)]
                listOf(ButtonIcon("png${random.nextInt(9)}", CoverBox(u.box.left + 0.01f, u.box.top, u.box.left + 0.03f, u.box.bottom)))
            } else emptyList()
            val sender = if (area.phone && random.nextBoolean()) listOf("Donnie", "Lucia")[random.nextInt(2)] else null
            host.updateCovers(area.index, units, if (random.nextInt(5) == 0) null else memory, icons, areaMatch, sender)
            "#$number area=${area.index} t=${frame.time} units=${units.size} sent=${host.sent} asked=${host.asked} " +
                "seen=${host.coverLabelsSeen[area.index]?.sorted()} tracker=${host.coverTracker(area.index).current().map { it.id }}"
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
        const val GOLDEN = "golden/ocr-covers.json"
    }
}
