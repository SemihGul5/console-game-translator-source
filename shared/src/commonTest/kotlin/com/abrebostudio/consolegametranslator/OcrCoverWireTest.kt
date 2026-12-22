package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's covers as sent to the app, the whole screen's menu watch, a read's delivery and the
 * GTA 6 phone's cut (3d-2, piece 10) before they move: seeded steps over every kind of area go through them on a
 * recording [OcrHost], and every step's events, calls and state must equal golden/ocr-cover-wire.json, made by this
 * test in the app before the move (RECORD_GOLDEN=1).
 */
class OcrCoverWireTest {
    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add("I $message") }
        override fun debug(message: String) { lines.add("D $message") }
    }

    private class Host : OcrHost {
        var now = 0L
        var menuHolds = false
        override var screenMenuBeside = false
        override var gtaPhoneBeside = false
        override val screenMenu = MenuState()
        override var screenMenuLogged = false
        override var screenWordBoxes: List<CoverBox> = emptyList()
        override val screenItemColours: MutableMap<Int, TextColours> = HashMap()
        override val screenColourHold = ScreenColourHold()
        override val coverColorVersions: MutableMap<Int, Int> = HashMap()
        val trackers = HashMap<Int, SubtitleCoverTracker>()
        val calls = mutableListOf<String>()
        val events = mutableListOf<String>()
        override fun removeCoverTracker(index: Int) = trackers.remove(index)
        override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) { calls += "settings:$regionIndex:$active" }
        override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = HashMap()
        override val sceneMotion: MutableMap<Int, SceneMotionTracker> = HashMap()
        override val subtitleBand = SubtitleBand()
        override val hudSettle: MutableMap<Int, HudSettleTracker> = HashMap()
        override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = HashMap()
        override val lastPackReads: MutableMap<Int, PackRead> = HashMap()
        override var screenTextOptions = ScreenTextOptions()
        override val areaColours: MutableMap<Int, SteadyCoverColours> = HashMap()
        override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
        override val screenMenuHoldsAt: (Long) -> Boolean = { menuHolds }
        override val hasGameCheck: () -> Boolean = { true }
        override fun matchingGameMemory(): GameTranslationMemory? = null
        override val regionStates = mutableListOf<RegionState>()
        override val regions = listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f), floatArrayOf(0.70f, 0.04f, 0.28f, 0.18f),
            floatArrayOf(0.55f, 0.25f, 0.40f, 0.60f), floatArrayOf(0f, 0f, 1f, 1f))
        override var regionSettings = List(4) { OcrRegionSettings() }
        override val sampleIntervalMillis = 100L
        override var translationEngine = "opus"
        override val sourceLanguageCode = "en"
        override val translationModelReady = true
        override val translationCache: MutableMap<String, String> = HashMap()
        override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
        override val cloudRetry = CloudTranslationRetryPolicy { now }
        override fun liveTranslationSupported() = true
        override fun cloudCachedTranslation(key: String): String? = null
        override fun dropPendingCloudRequest(index: Int) { calls += "drop:$index" }
        override fun existingPartialHold(index: Int): PartialReadHold? = null
        override fun existingCoverTracker(index: Int) = trackers[index]
        override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) { calls += "deepl:$index:$key" }
        override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) { calls += "opus:$index:$key" }
        override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) { calls += "hplt:$index:$key" }
        override fun translate(index: Int, state: RegionState, key: String, sourceText: String) { calls += "mlkit:$index:$key" }
        override fun ensureTranslationModel() { calls += "ensureModel" }
        override val screenIndex = 3
        override val phoneIndex = 2
        override val targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = Log()
        override fun hudCoverArea(index: Int) = index != 0
        override fun targetIsTurkish() = true
        override fun isCloudEngine() = false
        override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
        /** Live label translations by key (none in the golden steps). */
        val labels = HashMap<String, String>()
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? = labels[key]
        override fun screenMenuHolds(now: Long) = menuHolds
        override fun elapsedRealtime() = now
        override fun showsPackLine(index: Int) = false
        override fun coverColoursOutdated(index: Int) = false
        override fun coverEnabled(index: Int) = true
        override fun partialHold(index: Int) = PartialReadHold()
        override fun sendEvent(event: Map<String, Any?>) { events += sorted(event) }

        fun sorted(value: Any?): String = when (value) {
            is Map<*, *> -> value.entries.sortedBy { it.key.toString() }.joinToString(", ", "{", "}") { "${it.key}=${sorted(it.value)}" }
            is List<*> -> value.joinToString(", ", "[", "]") { sorted(it) }
            is Float -> "f${value.toBits()}"
            is Double -> "d${value.toBits()}"
            else -> value.toString()
        }
    }

    private fun item(id: Int, text: String, left: Float, top: Float, lines: Float = 1f, icons: List<String> = emptyList()) =
        CoverItem(id, text, CoverBox(left, top, left + 0.2f, top + 0.03f * lines), 0.03f, icons)

    @Test fun anObjectivesColouredWordKeepsItsColourOnThePackTranslation() {
        // GTA 6 on the iPad: "Inspect the chemicals" (pink) from the pack stayed white (16 Dec 2026).
        val host = Host()
        host.speakerColours.setSpeakerColorOptions(true, null)
        val memory = GameTranslationMemory.parse("gta6", "en", "tr", """{"game":"gta6","source":"en","target":"tr",
            "entries":[{"id":"4f9d","english":"Inspect the chemicals","turkish":"Kimyasalları inceleyin"}]}""")!!
        val unit = CoverUnit("Inspect the chemicals", CoverBox(.45f, .945f, .58f, .97f), .025f)
        val match = memory.findExact(unit.text)
        host.updateCovers(0, listOf(unit), memory, emptyList(), match)
        host.speakerColours.accents.offer(unit.text, listOf(AccentRun("chemicals", 0xe6a4b9)))
        host.speakerColours.accents.offer(unit.text, listOf(AccentRun("chemicals", 0xe6a8b9)))
        host.labels["accent:chemicals"] = "Kimyasallar"
        host.now += 100
        host.events.clear()
        host.updateCovers(0, listOf(unit), memory, emptyList(), match)
        assertTrue(host.events.any { "speakerColors" in it && "color=15115449" in it }, host.events.toString())
    }

    @Test fun aSubtitleCoverIsSentWithItsAreaAndTheScreensMenuLabelsGoBesideTheirEnglish() {
        val host = Host()
        host.emitCovers(0, listOf(item(1, "Gece çökmeden gitmeliyiz.", 0.3f, 0.85f)))
        assertTrue(host.events.single().contains("regionIndex=0"), host.events.single())
        host.events.clear()
        host.screenMenuBeside = true; host.menuHolds = true
        host.emitCovers(3, listOf(item(2, "GERİ", 0.1f, 0.1f)))
        assertTrue(host.events.single().contains("regionIndex=${ScreenText.AREA}"), host.events.single())
    }

    @Test fun aCoverThatNowShowsAnotherTextDoesNotKeepTheOldOnesWidth() {
        // GTA 6's map, 22 Dec 2026: "Hedefler" and "Satılacak mal yok" got the width of the card's text before them.
        val host = Host()
        host.menuHolds = true
        fun look(box: CoverBox, right: Float, ground: Int = 0x101010) = TextColours(ground, 0xEEEEEE).also {
            it.place = box
            it.free = FreeRoom(box.left - 0.005f, right, box.left - 0.002f, box.right + 0.002f)
        }
        fun cover(id: Int, text: String, box: CoverBox, source: String) = CoverItem(id, text, box, 0.03f, source = source)
        val legend = cover(1, "ORTALA", CoverBox(0.86f, 0.75f, 0.92f, 0.78f), "RECENTER")
        val card = CoverBox(0.05f, 0.44f, 0.45f, 0.47f)
        host.screenUnitColours = listOf(card to look(card, 0.5f), legend.box to look(legend.box, 0.94f))
        host.emitCovers(3, listOf(legend, cover(2, "Kirk'ün Bay Mangrove'u Bulmasına Yardım Edin", card, "Help Kirk Find Mr. Mangrove")))
        // The same number, another row: once unmeasured (dragging), then measured.
        val label = CoverBox(0.05f, 0.11f, 0.11f, 0.14f)
        fun width(): Float {
            host.now += 300
            host.events.clear()
            host.emitCovers(3, listOf(legend, cover(2, "Hedefler", label, "TARGETS")))
            return Regex("""x=([\d.]+)-([\d.]+) "Hedefler""").find(host.ocrLog.lines.last())!!
                .let { it.groupValues[2].toFloat() - it.groupValues[1].toFloat() }
        }
        host.screenUnitColours = listOf(legend.box to look(legend.box, 0.94f))
        assertTrue(width() < 0.09f, host.ocrLog.lines.last())
        host.screenUnitColours = listOf(label to look(label, 0.4f, ground = 0x402010), legend.box to look(legend.box, 0.94f))
        assertTrue(width() < 0.09f, host.ocrLog.lines.last())
        // Another place's colour is no longer this one's: it changes without waiting for the map to stand still.
        assertEquals(0x402010, host.screenItemColours.getValue(2).background)
        // The same row, a shorter text than before: the old letters' end is not kept either.
        val longer = CoverBox(0.05f, 0.11f, 0.30f, 0.14f)
        host.screenUnitColours = listOf(longer to look(longer, 0.4f), legend.box to look(legend.box, 0.94f))
        host.emitCovers(3, listOf(legend, cover(2, "Yasa Dışı Faaliyetlerin Hedefleri", longer, "ILLEGAL OPERATIONS TARGETS")))
        host.screenUnitColours = listOf(label to look(label, 0.4f), legend.box to look(legend.box, 0.94f))
        assertTrue(width() < 0.09f, host.ocrLog.lines.last())
    }

    @Test fun aMenuOpensWithItsInterfaceWordsAndItsCoversGoWhenItCloses() {
        val host = Host()
        val words = listOf("BACK", "SELECT", "MAP", "SETTINGS", "EXIT")
        val blocks = words.mapIndexed { i, w -> OcrTextBlock(w, OcrRect(10, 10 + i * 40, 100, 40 + i * 40),
            listOf(OcrLine(w, OcrRect(10, 10 + i * 40, 100, 40 + i * 40), null, listOf(OcrElement(w, OcrRect(10, 10 + i * 40, 100, 40 + i * 40), 0.9f)), 0.9f, 0f))) }
        host.now = 1000
        assertTrue(host.observeScreenMenu(3, blocks, 1280, 720, floatArrayOf(0f, 0f, 1f, 1f), 1000))
        assertEquals(listOf("settings:3:true"), host.calls)
    }

    @Test fun thePhonesCutFollowsThePhoneSeenAMomentAgo() {
        val capture = GtaPhone.CAPTURE
        val cut = phoneCutRegion(CoverBox(0.62f, 0f, 0.83f, 1f), null, capture)
        assertEquals(GtaPhone.around(0.62f, 0.83f, capture).toList(), cut.toList())
        assertEquals(GtaPhone.REGION.toList(), phoneCutRegion(null, null, capture).toList())
    }

    @Test fun everyStepGivesTheSameResultsAsBeforeTheMove() {
        val actual = results()
        val expected = parseJsonObject(readTestResource(GOLDEN))["steps"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "step $i: ${actual[i]}")
    }

    private fun results(): List<String> {
        val random = Random(1010)
        val host = Host()
        host.speakerColours.setSpeakerColorOptions(true, 0x33cc99)
        val texts = listOf("Lucia: Buraya gel.", "GERİ", "SEÇ", "Haritayı aç", "Jason: Tamam.", "Bir mesajın var.", "Görev: depoya git")
        val menuWords = listOf("BACK", "SELECT", "MAP", "SETTINGS", "EXIT", "RECENTER", "Go to the warehouse", "Lucia")
        val out = mutableListOf<String>()
        repeat(600) { step ->
            host.now = 10_000L + step * 120L
            host.menuHolds = random.nextInt(3) == 0
            host.screenMenuBeside = random.nextBoolean()
            host.gtaPhoneBeside = random.nextBoolean()
            host.screenTextOptions = ScreenTextOptions(menu = random.nextInt(4) != 0)
            host.calls.clear(); host.events.clear(); host.ocrLog.lines.clear()
            val area = random.nextInt(4)
            when (random.nextInt(4)) {
                0, 1 -> {
                    // Covers of an area; the screen's take measured colours, the phone's their sides.
                    val items = List(random.nextInt(4)) { i ->
                        item(i + random.nextInt(3), texts[random.nextInt(texts.size)], 0.05f + random.nextInt(15) * 0.05f,
                            0.05f + random.nextInt(15) * 0.05f, if (random.nextBoolean()) 1f else 2.5f,
                            if (random.nextInt(4) == 0) listOf("png") else emptyList())
                    }
                    if (area == 3) {
                        host.screenUnitColours = items.filter { random.nextBoolean() }.map { it.box to TextColours(random.nextInt(0xffffff), random.nextInt(0xffffff)) }
                        host.screenWordBoxes = List(random.nextInt(5)) { CoverBox(random.nextInt(10) * 0.1f, random.nextInt(10) * 0.1f, random.nextInt(10) * 0.1f + 0.05f, random.nextInt(10) * 0.1f + 0.03f) }
                    }
                    if (area == 2) {
                        host.phone.phoneSurfaces = items.map { Triple(it.box, if (random.nextBoolean()) random.nextBoolean() else null, random.nextBoolean()) }
                        host.phone.phoneNoteBoxes = items.filter { random.nextInt(5) == 0 }.map { it.box }
                        host.phone.phoneScreen = if (random.nextBoolean()) CoverBox(0.3f + random.nextInt(4) * 0.1f, 0.3f, 0.5f + random.nextInt(4) * 0.1f, 0.8f) else null
                    }
                    host.emitCovers(area, items)
                }
                2 -> {
                    // The whole screen's read: menu words or not.
                    val blocks = List(random.nextInt(6)) { i ->
                        val w = menuWords[random.nextInt(menuWords.size)]
                        val box = OcrRect(10 + i * 30, 10 + i * 40, 200 + i * 30, 40 + i * 40)
                        OcrTextBlock(w, box, listOf(OcrLine(w, box, null, w.split(' ').map { OcrElement(it, box, 0.9f) }, 0.9f, 0f)))
                    }
                    if (random.nextBoolean()) host.coverTracker(3).observe(listOf(CoverObservation(CoverUnit("GERİ", CoverBox(0f, 0f, 0.1f, 0.05f), 0.03f),
                        CoverMatch("ui:back", "GERİ", immediate = true))), host.now)
                    val active = host.observeScreenMenu(3, blocks, 1280, 720, floatArrayOf(0f, 0f, 1f, 1f), host.now)
                    out += "menu active=$active boxes=${host.screenWordBoxes.size}"
                }
                else -> {
                    // A read's delivery.
                    val text = texts[random.nextInt(texts.size)]
                    val match = if (random.nextBoolean()) GameTranslationMatch("game", "id$step", null, null, null, text, "Paket $step", 0.99, "exact") else null
                    val units = if (random.nextBoolean()) listOf(CoverUnit(text, CoverBox(0.2f, 0.8f, 0.8f, 0.85f), 0.03f)) else null
                    val selected = SubtitleOcrRead(if (random.nextInt(5) == 0) "" else text, 0.5f + random.nextInt(50) * 0.01f, match)
                    val current = EvaluatedRead(OcrText(text, emptyList()), text, 0.8f, SubtitleOcrRead(text, 0.8f, match), null, 0L, units,
                        if (random.nextBoolean()) listOf(ButtonIcon("png", CoverBox(0.2f, 0.8f, 0.22f, 0.82f))) else emptyList(), null)
                    host.deliverRead(area, current, selected)
                    out += "delivered icons=${host.iconReads.iconsFor(area, text).size} state=${host.regionStates.getOrNull(area)?.let { "${it.sourceText}|${it.memoryMatchedKey}|${it.translatingKey}" }}"
                }
            }
            // The phone's cut for a seen or found phone.
            val seen = if (random.nextBoolean()) host.phone.seenScreen(host.now - random.nextInt(3000)) else null
            val found = if (random.nextBoolean()) floatArrayOf(0.5f + random.nextInt(4) * 0.05f, 0.25f, 0.3f, 0.6f) else null
            val cut = phoneCutRegion(seen, found, GtaPhone.CAPTURE)
            out += "#$step area=$area events=${host.events} calls=${host.calls} versions=${host.coverColorVersions.sortedText()} " +
                "colours=${host.screenItemColours.sortedText()} kinds=${host.phone.phoneKinds.sortedText()} notes=${host.phone.phoneNotes.sorted()} " +
                "cut=${cut.map { it.toBits() }} share=${phoneCutShare(cut, GtaPhone.CAPTURE).map { it.toBits() }} log=${host.ocrLog.lines}"
        }
        return out
    }

    private fun <K : Comparable<K>, V> Map<K, V>.sortedText() =
        entries.sortedBy { it.key }.joinToString(", ", "{", "}") { "${it.key}=${it.value}" }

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
        const val GOLDEN = "golden/ocr-cover-wire.json"
    }

    @Test fun aUserAreasCoversTakeTheGamesColoursUnlessTheUserSwitchedThatOff() {
        val host = Host()
        val box = CoverBox(0.72f, 0.08f, 0.9f, 0.11f)
        val card = TextColours(0x223344, 0xF0F0F0)
        host.areaColours[1] = SteadyCoverColours().also { it.measured = listOf(box to card) }
        host.regionSettings = List(4) { OcrRegionSettings(gameColours = false) }
        val item = CoverItem(1, "Marinaya git", box, 0.03f)
        host.emitCovers(1, listOf(item))
        assertFalse("background" in host.events.last(), host.events.last())
        host.regionSettings = List(4) { OcrRegionSettings() }
        assertTrue(host.areaColoursDue(1, listOf(item)))
        host.emitCovers(1, listOf(item))
        assertTrue("background" in host.events.last(), host.events.last())
        assertEquals(card, host.areaColours.getValue(1).shown[1])
        // OCR 1's subtitles keep the player's look; so do the phone's and the screen's areas theirs.
        assertEquals(listOf(1), (0..3).filter(host::gameColoursIn))
        // Switched off again: sent once more in the area's own look.
        host.regionSettings = List(4) { OcrRegionSettings(gameColours = false) }
        assertTrue(host.areaColoursDue(1, listOf(item)))
        assertFalse(host.areaColoursDue(1, listOf(item)))
    }
}
