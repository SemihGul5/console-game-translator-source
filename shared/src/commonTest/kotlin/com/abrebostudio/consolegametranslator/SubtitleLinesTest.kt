package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * Pins SubtitleOcrController's subtitle line decisions (3d-2, piece 8) before they move: the recorded sessions' reads
 * in their own timing (blank reads, low confidence, OCR noise and new lines among them) go through [onRecognized]
 * with every engine and with a pack, on a recording [SubtitleLineHost] whose engines answer a few reads later, and
 * every read's events, translation requests, line state and debug lines must equal golden/subtitle-lines.json, made
 * by this test in the app before the move (RECORD_GOLDEN=1).
 */
class SubtitleLinesTest {
    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add("I $message") }
        override fun debug(message: String) { lines.add("D $message") }
    }

    /** A recording host; each engine's answer lands [delay] reads after the request. */
    private class Host(override var translationEngine: String, override var sourceLanguageCode: String = "en") : SubtitleLineHost {
        var now = 0L
        override val screenIndex = -1
        override val phoneIndex = -1
        override val targetLanguageCode = "tr"
        override val phone = GtaPhoneReads(HashMap(), HashSet())
        override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
        override val speakerColours = SpeakerColours()
        override val iconReads = IconReads(HashMap())
        override val ocrLog = Log()
        override val regionStates = MutableList(2) { RegionState(deepLOcrPolicy = DeepLOcrPolicy { now }, localOcrPolicy = DeepLOcrPolicy { now }) }
        override val regions = listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f), floatArrayOf(0.70f, 0.04f, 0.28f, 0.18f))
        override val regionSettings = listOf(OcrRegionSettings(), OcrRegionSettings(sampleRateHz = 4.0))
        override val sampleIntervalMillis = 100L
        override var translationModelReady = false
        override val translationCache: MutableMap<String, String> = boundedLinkedMap(Int.MAX_VALUE, 16, accessOrder = true)
        override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
        override val cloudRetry = CloudTranslationRetryPolicy { now }
        val cloudStore = HashMap<String, String>()
        val calls = mutableListOf<String>()
        val events = mutableListOf<String>()
        val holds = HashMap<Int, PartialReadHold>()
        val trackers = HashMap<Int, SubtitleCoverTracker>()
        private val answers = ArrayDeque<Pair<Int, () -> Unit>>()
        private var step = 0

        override fun hudCoverArea(index: Int) = index != 0
        override fun targetIsTurkish() = true
        override fun isCloudEngine() = translationEngine in setOf("deepl", "gemini")
        override fun coverTracker(index: Int) = trackers.getOrPut(index) { SubtitleCoverTracker() }
        override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? = null
        override fun screenMenuHolds(now: Long) = false
        override fun elapsedRealtime() = now
        override fun emitCovers(index: Int, items: List<CoverItem>) {}
        override fun showsPackLine(index: Int) = regionStates.getOrNull(index)?.memoryMatchedKey != null
        override fun coverColoursOutdated(index: Int) = false
        override fun coverEnabled(index: Int) = index == 0
        override fun partialHold(index: Int) = holds.getOrPut(index) { PartialReadHold() }
        override fun sendEvent(event: Map<String, Any?>) {
            events += "${event["type"]}:${event["regionIndex"]}:${event["text"]}:${event["translationEngine"]}:${(event["confidence"] as? Float)?.toBits()}"
        }
        override fun liveTranslationSupported() = translationEngine != "none"
        override fun cloudCachedTranslation(key: String) = cloudStore[key]
        override fun dropPendingCloudRequest(index: Int) { calls += "drop:$index" }
        override fun existingPartialHold(index: Int) = holds[index]
        override fun existingCoverTracker(index: Int) = trackers[index]

        private fun ask(kind: String, index: Int, state: RegionState, key: String, text: String, delay: Int, deliver: Boolean = true) {
            calls += "$kind:$index:$key"
            state.translatingKey = key
            latestMarianKeyByRegion[index] = key
            answers.addLast(step + delay to {
                val translated = if (key.length % 7 == 0) "<unk> $text" else "TR($text)"
                translationCache[key] = translated
                if (state.translatingKey == key) state.translatingKey = null
                if (deliver && latestMarianKeyByRegion[index] == key && state.sourceKey == key) {
                    state.visibleSince = now
                    emitSubtitleText(index, text, translated, "live_translation", kind)
                }
            })
        }
        override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {
            if (!canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key) || state.translatingKey == key) return
            ask(translationEngine, index, state, key, text, 3)
        }
        override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) =
            ask("opus", index, state, key, sourceText, 2)
        override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) =
            ask("hplt", index, state, key, sourceText, 4)
        override fun translate(index: Int, state: RegionState, key: String, sourceText: String) =
            ask("mlkit", index, state, key, sourceText, 1)
        override fun ensureTranslationModel() {
            calls += "ensureModel"
            answers.addLast(step + 5 to { translationModelReady = true })
        }

        /** The engines' answers that are due before the next read. */
        fun nextRead() {
            step++
            while (answers.isNotEmpty() && answers.first().first <= step) answers.removeFirst().second()
        }
    }

    private fun read(host: Host, index: Int, text: String, confidence: Float, match: GameTranslationMatch? = null) {
        host.nextRead()
        host.onRecognized(index, text, confidence, match)
    }

    @Test fun aPackLineIsShownOnceAndABlankReadClearsItAfterTheHoldTime() {
        val host = Host("opus")
        val match = GameTranslationMatch("game", "1", null, null, null, "Come here.", "Buraya gel.", 1.0, "exact")
        host.now = 1000; read(host, 0, "Come here.", 0.9f, match)
        host.now = 1100; read(host, 0, "Come here.", 0.9f, match)
        assertEquals(1, host.events.count { it.startsWith("subtitleText") })
        host.now = 1200; read(host, 0, "", 0f)
        host.now = 1200 + 2500; read(host, 0, "", 0f)
        assertEquals("subtitleCleared:0:null:null:null", host.events.last())
    }

    @Test fun aLowConfidenceReadIsIgnoredAndANewLineNeedsItsReadsConfirmedBeforeTranslation() {
        val host = Host("opus")
        host.now = 1000; read(host, 0, "We should leave before nightfall.", 0.2f)
        assertEquals(emptyList<String>(), host.calls)
        for (t in 1100..1500 step 100) { host.now = t.toLong(); read(host, 0, "We should leave before nightfall.", 0.9f) }
        assertEquals(1, host.calls.count { it.startsWith("opus:0:") })
    }

    @Test fun everyRecordedReadGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["chunks"] as List<*>
        val chunks = actual.chunked(20)
        assertEquals(expected.size, chunks.size)
        for (i in chunks.indices) assertEquals(expected[i], hash(chunks[i].joinToString("\n")), "chunk $i:\n${chunks[i].joinToString("\n")}")
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val rows = sessions.flatMap { session -> ((session as Map<*, *>)["rows"] as List<*>).map { it as Map<*, *> } }
        fun millis(value: String): Long {
            val parts = value.split(':', '.')
            return ((parts[0].toLong() * 60 + parts[1].toLong()) * 60 + parts[2].toLong()) * 1000 + parts[3].toLong()
        }
        val counts = rows.map { it["text"] as String }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val packLines = counts.filter { it.value >= 4 }.keys.sorted().filterIndexed { i, _ -> i % 2 == 0 }
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to packLines.mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to "Paket $index")
            })))
        val out = mutableListOf<String>()
        val runs = listOf("opus" to null, "mlkit" to null, "deepl" to null, "gemini" to null, "hplt" to null, "compare" to null,
            "opus" to memory, "none" to null)
        for ((engine, pack) in runs) {
            val host = Host(engine)
            // Some answers are already stored by the cloud engine.
            rows.filterIndexed { i, _ -> i % 9 == 0 }.forEach { host.cloudStore[canonicalTranslationKey(it["text"] as String)] = "Bulut ${(it["text"] as String).length}" }
            rows.forEachIndexed { number, row ->
                host.now = millis(row["time"] as String)
                val text = row["text"] as String
                val confidence = (row["confidence"] as Number).toDouble().toFloat()
                // The second area reads every third row, a little later.
                val index = if (number % 3 == 2) 1 else 0
                host.calls.clear(); host.events.clear(); host.ocrLog.lines.clear()
                read(host, index, text, confidence, pack?.find(text))
                val state = host.regionStates[index]
                out += "$engine${if (pack != null) "+pack" else ""} #$number a=$index calls=${host.calls} events=${host.events} " +
                    "state=${state.sourceText}|${state.sourceKey}|${state.sourceConfidence.toBits()}|${state.translatingKey}|" +
                    "${state.memoryMatchedKey}|${state.visibleSince}|${state.emptySince}|${state.clearSent}|${state.fallbackVisibleKey}|" +
                    "${state.lastConfirmedLiveAt} latest=${host.latestMarianKeyByRegion[index]} log=${host.ocrLog.lines}"
            }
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
        const val GOLDEN = "golden/subtitle-lines.json"
    }
}
