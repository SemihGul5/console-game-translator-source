package com.abrebostudio.consolegametranslator

import kotlin.test.*

class VoicePackTest {
    // docs/seslendirme/uygulama-entegrasyonu.tr.md, "Hash (yedek yol)": Python line_hash results.
    @Test fun lineKeysMatchThePythonReference() {
        assertEquals("f7033964ce87eb16", VoicePack.lineKey("Davey öldü.", "Abigail Marston"))
        assertEquals("fdba36deb2754843", VoicePack.lineKey("  Tamam,   beni\tyakaladın.  ", "Alan"))
        assertEquals("8074dd4a65cec0f4", VoicePack.lineKey("İstanbul'a gidiyoruz.", "saga"))
        assertEquals("1557583e26d777ec", VoicePack.lineKey("Şu havaya bak.", "Hosea Matthews"))
        assertEquals("d7356a1bc6eccec5", VoicePack.lineKey("Evet.", ""))
    }

    @Test fun lineNormalisationFollowsPythonWhitespaceAndNfc() {
        // NFD "ö" (o + U+0308) is composed; NBSP, ideographic space and newlines collapse; edges are stripped.
        assertEquals("Davey öldü.", VoicePack.normalizeLine(" Davey　\n öldü. "))
        assertEquals(VoicePack.lineKey("Davey öldü.", "Abigail Marston"),
            VoicePack.lineKey("Davey  öldü. ", " Abigail Marston "))
        // Python does not count U+200B as space.
        assertEquals("a​b", VoicePack.normalizeLine("a​b"))
    }

    private val sagaWhyHere = VoicePack.lineKey("Neden burada?", "Saga")

    private val manifest = """
        {
          "schemaVersion": 1, "packId": "alan-wake-2.tr.voice.0123456789abcdef", "game": "alan-wake-2",
          "lang": "tr", "kind": "voice", "codec": "opus", "container": "ogg", "parts": 2,
          "entries": {
            "aw2:map:2:98b815e9f669": "2e8b8f6b4ac7cf11",
            "aw2:map:3:aaaaaaaaaaaa": "2e8b8f6b4ac7cf11",
            "aw2:map:16:91107080c337": "d324207d807c679a",
            "aw2:map:8:bbbbbbbbbbbb": "fdba36deb2754843",
            "aw2:map:99:missing": "0000000000000000"
          },
          "lines": {
            "2e8b8f6b4ac7cf11": {"p": 0, "o": 0, "n": 7712, "s": 1.59, "sp": "Alan"},
            "d324207d807c679a": {"p": 0, "o": 7712, "n": 900, "s": 1, "sp": "Pat"},
            "fdba36deb2754843": {"p": 1, "o": 0, "n": 2210, "s": 2.1, "sp": "Alan"},
            "$sagaWhyHere": {"p": 1, "o": 2210, "n": 1500, "s": 0.8, "sp": "Saga", "ek": true},
            "badbadbadbadbad0": {"p": 7, "o": 0, "n": 900, "s": 1},
            "badbadbadbadbad1": {"p": 0, "o": 0, "n": 20, "s": 1}
          }
        }
    """.trimIndent()

    private val pack = VoicePack.parse(manifest)

    @Test fun indexIsRead() {
        assertEquals("alan-wake-2", pack.game)
        assertEquals("alan-wake-2.tr.voice.0123456789abcdef", pack.packId)
        assertEquals(2, pack.partCount)
        assertEquals(4, pack.lineCount, "a record outside the parts, or no longer than nonce and tag, is dropped")
        assertEquals(4, pack.entryCount, "an entry whose clip is missing is dropped")
        assertEquals(VoiceClip("d324207d807c679a", 0, 7712, 900, 1.0, "Pat"), pack.clip("d324207d807c679a"))
        assertTrue(pack.clip(sagaWhyHere)!!.extra)
        assertEquals("part-000.bin", VoicePack.partFileName(0))
        assertEquals("part-012.bin", VoicePack.partFileName(12))
    }

    @Test fun wrongSchemaOrAnotherPacksIndexIsRejected() {
        assertFailsWith<IllegalArgumentException> { VoicePack.parse("""{"schemaVersion": 2, "lines": {}}""") }
        assertFailsWith<IllegalArgumentException> { VoicePack.parse("not json") }
        assertFailsWith<IllegalArgumentException> { VoicePack.parse(manifest, "alan-wake-2.tr.voice.ffffffffffffffff") }
        assertEquals(4, VoicePack.parse(manifest, "alan-wake-2.tr.voice.0123456789abcdef").lineCount)
    }

    @Test fun theNameOnScreenFindsItsOwnVoiceFirst() {
        // An "ek" voice: no record points at it; the line and the name on screen find it, for any match type.
        assertEquals(listOf(sagaWhyHere), pack.clipsFor("aw2:map:3:aaaaaaaaaaaa", "Neden burada?", "Saga")?.map { it.key })
        assertEquals(sagaWhyHere, pack.clipSaying("aw2:map:3:aaaaaaaaaaaa", "Neden burada?", "Saga")?.key)
        // Another name, or none: the record's own recording.
        assertEquals(listOf("2e8b8f6b4ac7cf11"), pack.clipsFor("aw2:map:3:aaaaaaaaaaaa", "Neden burada?", "Alan")?.map { it.key })
        assertNull(pack.clipSpokenBy("Neden burada?", null))
    }

    @Test fun recordsAreFoundByIdJoinedIdsInOrderAndByHash() {
        assertEquals(listOf("2e8b8f6b4ac7cf11"), pack.clipsFor("aw2:map:3:aaaaaaaaaaaa", null, null)?.map { it.key })
        assertEquals(listOf("d324207d807c679a", "2e8b8f6b4ac7cf11"),
            pack.clipsFor("aw2:map:16:91107080c337+aw2:map:2:98b815e9f669", null, null)?.map { it.key })
        // An id the manifest does not know (the pack changed): the target text and speaker find the clip.
        assertEquals(listOf("fdba36deb2754843"),
            pack.clipsFor("aw2:map:7:changed", "Tamam, beni yakaladın.", "Alan")?.map { it.key })
        assertNull(pack.clipsFor("aw2:map:7:changed", "Tamam, beni yakaladın.", "Saga"))
        // One unknown part of a joined id: the whole line is silent.
        assertNull(pack.clipsFor("aw2:map:2:98b815e9f669+aw2:map:7:changed", "Tamam, beni yakaladın.", "Alan"))
    }

    private fun memory(
        id: String,
        matchType: String = "exact",
        segmentIndex: Int? = null,
        segmentCount: Int? = null,
        text: String = "Alan: Satır.",
        share: Pair<Double, Double>? = null,
    ) = mapOf("type" to "subtitleText", "text" to text, "speaker" to "Alan", "translationMemory" to buildMap {
        put("id", id)
        put("matchType", matchType)
        put("speaker", "Alan")
        segmentIndex?.let { put("segmentIndex", it) }
        segmentCount?.let { put("segmentCount", it) }
        share?.let { put("segmentFrom", it.first); put("segmentTo", it.second) }
    })

    @Test fun onlyExactMatchesPlayRecordings() {
        var clock = 0L
        val selector = VoicePackSelector(pack, { clock })
        val line = listOf(DubLine("Satır."))
        assertIs<VoiceChoice.Silent>(selector.choose(memory("aw2:map:2:98b815e9f669", "full_row_fuzzy"), line))
        assertIs<VoiceChoice.Silent>(selector.choose(memory("aw2:map:2:98b815e9f669", "sentence_partial"), line))
        assertIs<VoiceChoice.Silent>(selector.choose(mapOf("type" to "subtitleText", "text" to "Satır."), line))
        val played = assertIs<VoiceChoice.Pack>(selector.choose(memory("aw2:map:2:98b815e9f669"), line))
        assertEquals(listOf("2e8b8f6b4ac7cf11"), played.clips.map { it.key })
        clock += 25_000
        assertIs<VoiceChoice.Pack>(selector.choose(memory("aw2:map:16:91107080c337+aw2:map:2:98b815e9f669",
            "sentence_exact"), line))
        // An OCR misreading undone is the row itself: a part of it plays its stretch.
        clock += 25_000
        val part = assertIs<VoiceChoice.Pack>(selector.choose(memory("aw2:map:2:98b815e9f669", "ocr_variant",
            segmentIndex = 1, segmentCount = 2, share = 0.5 to 1.0), line)).clips.single()
        assertEquals(0.5, part.from)
    }

    @Test fun otherMatchesPlayOnlyARecordingOfTheShownLine() {
        val selector = VoicePackSelector(pack, { 0L })
        val line = listOf(DubLine("Tamam, beni yakaladın."))
        // A fuzzy read of the source or the most common translation: the record's recording says the shown line.
        for (type in listOf("full_row_fuzzy", "common_exact", "fuzzy")) {
            selector.reset()
            val played = assertIs<VoiceChoice.Pack>(selector.choose(
                memory("aw2:map:8:bbbbbbbbbbbb", type, text = "Alan: Tamam, beni yakaladın."), line), type)
            assertEquals(listOf("fdba36deb2754843"), played.clips.map { it.key })
        }
        selector.reset()
        // Other words on screen (a partial match): silent.
        assertIs<VoiceChoice.Silent>(selector.choose(
            memory("aw2:map:8:bbbbbbbbbbbb", "sentence_partial", text = "Alan: Tamam."), line))
        // A record the pack does not know: the name on screen and the line find the recording that says it.
        selector.reset()
        assertIs<VoiceChoice.Pack>(selector.choose(
            memory("aw2:map:7:changed", "full_row_fuzzy", text = "Alan: Tamam, beni yakaladın."), line))
        // Without a name there is no guess for a match that is not exact.
        selector.reset()
        assertIs<VoiceChoice.Silent>(selector.choose(mapOf("type" to "subtitleText", "text" to "Tamam, beni yakaladın.",
            "translationMemory" to mapOf("id" to "aw2:map:7:changed", "matchType" to "full_row_fuzzy")), line))
    }

    // uygulama-entegrasyonu.tr.md, "Ton varyantları": one sentence, two voices (<hash> and <hash>-<tone>).
    private val logan = VoicePack.lineKey("Logan!", "Saga")
    private val other = VoicePack.lineKey("Başka bir söz.", "Saga")
    private val tones = VoicePack.parse("""
        {"schemaVersion": 1, "packId": "alan-wake-2.tr.voice.0123456789abcdef", "game": "alan-wake-2",
         "lang": "tr", "parts": 1,
         "entries": {"aw2:map:20:phonecall000": "$logan", "aw2:map:21:nightmare000": "$logan-amused",
                     "aw2:map:22:othersaying0": "$other"},
         "lines": {"$logan": {"p": 0, "o": 0, "n": 900, "s": 0.8, "sp": "Saga"},
                   "$logan-amused": {"p": 0, "o": 900, "n": 900, "s": 0.9, "sp": "Saga"},
                   "$other": {"p": 0, "o": 1800, "n": 900, "s": 1.1, "sp": "Saga"}}}
    """.trimIndent())

    @Test fun eachRecordGetsItsOwnToneOfTheSameSentence() {
        assertEquals(3, tones.lineCount, "a tone variant key (<hash>-<tone>) is read like any other")
        assertEquals("$logan-amused", tones.clip("$logan-amused")?.key)
        assertEquals(listOf(logan), tones.clipsFor("aw2:map:20:phonecall000", "Logan!", "Saga")?.map { it.key })
        assertEquals(listOf("$logan-amused"),
            tones.clipsFor("aw2:map:21:nightmare000", "Logan!", "Saga")?.map { it.key })
        assertEquals("fe4a10ed5984790f", VoicePack.baseKey("fe4a10ed5984790f-amused"))
        assertEquals("fe4a10ed5984790f", VoicePack.baseKey("fe4a10ed5984790f"))
    }

    @Test fun aLooseMatchAcceptsAToneOfTheShownLineOnly() {
        // The record's tone variant says the shown line: its hash part is the line's.
        assertEquals("$logan-amused", tones.clipSaying("aw2:map:21:nightmare000", "Logan!", "Saga")?.key)
        assertEquals("$logan-amused", tones.clipSaying("aw2:map:21:nightmare000", "Logan!")?.key)
        // A record whose voice says another sentence is refused (no name on screen to look the line up by).
        assertNull(tones.clipSaying("aw2:map:22:othersaying0", "Logan!"))
        // With the name on screen, the line's own default voice is found instead, never the other sentence's.
        assertEquals(logan, tones.clipSaying("aw2:map:22:othersaying0", "Logan!", "Saga")?.key)
    }

    @Test fun theRecordIdComesBeforeTheNameOnScreen() {
        // The name on screen would find the default voice (<hash>); the record points at its tone.
        assertEquals(logan, tones.clipSpokenBy("Logan!", "Saga")?.key)
        val selector = VoicePackSelector(tones, { 0L })
        val event = mapOf("type" to "subtitleText", "text" to "Saga: Logan!", "speaker" to "Saga",
            "translationMemory" to mapOf("id" to "aw2:map:21:nightmare000", "matchType" to "exact", "speaker" to "Saga"))
        val played = assertIs<VoiceChoice.Pack>(selector.choose(event, listOf(DubLine("Logan!"))))
        assertEquals(listOf("$logan-amused"), played.clips.map { it.key })
        // Another character's name on screen: that character's recording, when there is one.
        assertEquals(listOf(sagaWhyHere), pack.clipsFor("aw2:map:3:aaaaaaaaaaaa", "Neden burada?", "Saga")?.map { it.key })
        // The same name written in another case is the same speaker.
        assertTrue(VoicePack.sameSpeaker(" saga ", "SAGA"))
    }

    @Test fun severalSpeakersTogetherAreDecidedEachOnItsOwn() {
        val selector = VoicePackSelector(pack, { 0L })
        val line = listOf(DubLine("Bir şey."))
        fun together(turns: String, text: String) = mapOf("type" to "subtitleText", "text" to text,
            "translationMemory" to mapOf("id" to turns.lines().joinToString("+") { it.substringAfter(' ') },
                "matchType" to "exact", "turns" to turns))
        // Both have recordings, one found exactly and one as the most common translation: both play, in order.
        val both = assertIs<VoiceChoice.Pack>(selector.choose(together(
            "exact aw2:map:16:91107080c337\ncommon_exact aw2:map:8:bbbbbbbbbbbb",
            "Pat: Bir şey.\nAlan: Tamam, beni yakaladın."), line))
        assertEquals(listOf("d324207d807c679a", "fdba36deb2754843"), both.clips.map { it.key })
        selector.reset()
        // One speaker has no recording, another's match is not the shown line: Pat still speaks.
        val one = assertIs<VoiceChoice.Pack>(selector.choose(together(
            "exact aw2:map:16:91107080c337\nexact aw2:map:7:changed\nfuzzy aw2:map:8:bbbbbbbbbbbb",
            "Pat: Bir şey.\nSaga: Başka.\nAlan: Tamam."), line))
        assertEquals(listOf("d324207d807c679a"), one.clips.map { it.key })
        selector.reset()
        // A changed id is still found by its own line's hash, with its own speaker.
        val hashed = assertIs<VoiceChoice.Pack>(selector.choose(together(
            "exact aw2:map:7:changed\nexact aw2:map:16:91107080c337",
            "Alan: Tamam, beni yakaladın.\nPat: Bir şey."), line))
        assertEquals(listOf("fdba36deb2754843", "d324207d807c679a"), hashed.clips.map { it.key })
        selector.reset()
        // None has a recording: silent.
        assertIs<VoiceChoice.Silent>(selector.choose(together(
            "exact aw2:map:7:changed\nfuzzy aw2:map:8:bbbbbbbbbbbb", "Saga: Başka.\nAlan: Tamam."), line))
    }

    @Test fun aRowShownInPartsPlaysItsRecordingOnce() {
        var clock = 0L
        val selector = VoicePackSelector(pack, { clock })
        val line = listOf(DubLine("Satır."))
        assertIs<VoiceChoice.Pack>(selector.choose(memory("aw2:map:2:98b815e9f669", segmentIndex = 0, segmentCount = 2), line))
        clock += 1_500
        assertIs<VoiceChoice.AlreadySaid>(
            selector.choose(memory("aw2:map:2:98b815e9f669", segmentIndex = 1, segmentCount = 2), line))
        // The first part was missed: the part on screen is silent (the recording would say the whole row).
        assertIs<VoiceChoice.Silent>(
            selector.choose(memory("aw2:map:16:91107080c337", segmentIndex = 1, segmentCount = 2), line))
        // Another recording said the line's start: only the rest is played.
        val rest = assertIs<VoiceChoice.Pack>(selector.choose(memory("aw2:map:16:91107080c337"),
            listOf(DubLine("devamı", grown = true, start = 0.4)))).clips.single()
        assertEquals(0.4 to 1.0, rest.from to rest.to)
    }

    @Test fun aRowShownInPartsPlaysEachPartsStretchOfItsRecording() {
        var clock = 0L
        val selector = VoicePackSelector(pack, { clock })
        val line = listOf(DubLine("Satır."))
        val row = "aw2:map:2:98b815e9f669"
        val first = assertIs<VoiceChoice.Pack>(
            selector.choose(memory(row, segmentIndex = 0, segmentCount = 3, share = 0.0 to 0.3), line)).clips.single()
        assertEquals(0.0 to 0.3, first.from to first.to)
        assertTrue(first.isPart)
        assertEquals(1.59 * 0.3, first.partSeconds, 1e-9)
        clock += 1_000
        // Read again: nothing new to say.
        assertIs<VoiceChoice.AlreadySaid>(
            selector.choose(memory(row, segmentIndex = 0, segmentCount = 3, share = 0.0 to 0.3), line))
        // The next part: its own stretch only.
        val second = assertIs<VoiceChoice.Pack>(
            selector.choose(memory(row, segmentIndex = 1, segmentCount = 3, share = 0.3 to 0.7), line)).clips.single()
        assertEquals(0.3 to 0.7, second.from to second.to)
        // The line grew to the last two parts: what was said is not said again.
        val rest = assertIs<VoiceChoice.Pack>(
            selector.choose(memory(row, segmentIndex = 1, segmentCount = 3, share = 0.3 to 1.0), line)).clips.single()
        assertEquals(0.7 to 1.0, rest.from to rest.to)
        // Later the scene is played again: from the start.
        clock += 30_000
        val again = assertIs<VoiceChoice.Pack>(
            selector.choose(memory(row, segmentIndex = 1, segmentCount = 3, share = 0.3 to 0.7), line)).clips.single()
        assertEquals(0.3 to 0.7, again.from to again.to)
        // A missed first part no longer silences the next one.
        val missed = assertIs<VoiceChoice.Pack>(selector.choose(
            memory("aw2:map:16:91107080c337", segmentIndex = 1, segmentCount = 2, share = 0.5 to 1.0), line))
        assertEquals(0.5, missed.clips.single().from)
    }

    // 26 Dec: a quarter of Innocence's lines were recorded but silent. One letter misread in a row shown in parts.
    @Test fun aPartReadWithAMisreadLetterPlaysItsStretch() {
        val row = "aw2:map:2:98b815e9f669"
        val line = listOf(DubLine("Satır."))
        for (type in listOf("fuzzy", "full_row_fuzzy", "partial", "one_word_context", "sentence_span_fuzzy",
            "sentence_prefix", "sentence_sequence", "sentence_partial", "sentence_partial_tail")) {
            val selector = VoicePackSelector(pack, { 0L })
            val clip = assertIs<VoiceChoice.Pack>(selector.choose(
                memory(row, type, segmentIndex = 1, segmentCount = 3, share = 0.3 to 0.7), line), type).clips.single()
            assertEquals("2e8b8f6b4ac7cf11", clip.key)
            assertEquals(0.3 to 0.7, clip.from to clip.to)
            // Read cleanly a moment later: already said.
            assertIs<VoiceChoice.AlreadySaid>(selector.choose(
                memory(row, segmentIndex = 1, segmentCount = 3, share = 0.3 to 0.7), line), type)
            // Its place in the row unknown: silent, the recording would say more than the screen.
            assertIs<VoiceChoice.Silent>(VoicePackSelector(pack, { 0L }).choose(
                memory(row, type, segmentIndex = 1, segmentCount = 3), line), type)
        }
        // A sentence many characters say names no row of its own: the voice could be anyone's.
        assertIs<VoiceChoice.Silent>(VoicePackSelector(pack, { 0L }).choose(
            memory(row, "common_exact", segmentIndex = 1, segmentCount = 3, share = 0.3 to 0.7), line))
    }

    @Test fun aShortSentenceOfALongRowIsSaid() {
        val selector = VoicePackSelector(pack, { 0L })
        val row = "aw2:map:2:98b815e9f669"
        val line = listOf(DubLine("Eve git."))
        fun said(share: Pair<Double, Double>) =
            selector.choose(memory(row, segmentIndex = 1, segmentCount = 12, share = share), line)
        assertIs<VoiceChoice.Pack>(said(0.60 to 0.62))
        // An earlier sentence shown after a later one was not heard yet.
        val earlier = assertIs<VoiceChoice.Pack>(said(0.40 to 0.42)).clips.single()
        assertEquals(0.40 to 0.42, earlier.from to earlier.to)
        assertIs<VoiceChoice.AlreadySaid>(said(0.40 to 0.42))
    }

    @Test fun aRowSeenWholeAfterItsFirstPartSaysTheRest() {
        val selector = VoicePackSelector(pack, { 0L })
        val row = "aw2:map:2:98b815e9f669"
        selector.choose(memory(row, segmentIndex = 0, segmentCount = 2, share = 0.0 to 0.4), listOf(DubLine("Satır.")))
        val rest = assertIs<VoiceChoice.Pack>(selector.choose(memory(row),
            listOf(DubLine("devamı", grown = true, start = 0.5)))).clips.single()
        assertEquals(0.4 to 1.0, rest.from to rest.to)
    }

    @Test fun rowsReadTogetherPlayOnlyTheirShownPart() {
        val selector = VoicePackSelector(pack, { 0L })
        val event = mapOf("type" to "subtitleText", "text" to "Pat: Bir şey. Satır.", "translationMemory" to mapOf(
            "id" to "aw2:map:16:91107080c337+aw2:map:2:98b815e9f669", "matchType" to "sentence_exact", "speaker" to "Pat",
            "turns" to "exact aw2:map:16:91107080c337\nexact aw2:map:2:98b815e9f669 0.000000-0.076412:0.076412,0.500000"))
        val clips = assertIs<VoiceChoice.Pack>(selector.choose(event, listOf(DubLine("Bir şey. Satır.")))).clips
        assertEquals(listOf("d324207d807c679a", "2e8b8f6b4ac7cf11"), clips.map { it.key })
        assertEquals(listOf(1.0, 0.076412), clips.map { it.to })
        assertEquals(listOf(0.076412, 0.5), clips.last().cuts)
    }

    @Test fun aShortSentencesCutIsNeverTheWholeRecording() {
        // Three sentences; the short one in the middle (1.4-1.7 s) stands between two pauses.
        val levels = FloatArray(300) { 0.8f }
        for (i in 120 until 140) levels[i] = 0f
        for (i in 170 until 200) levels[i] = 0f
        assertEquals(130 to 185, VoiceCut.windows(levels, 0.50, 0.53))
        // No pause at all: the stretch itself.
        assertEquals(150 to 159, VoiceCut.windows(FloatArray(300) { 0.8f }, 0.50, 0.53))
    }

    /** Speech and pauses in turn, in 10 ms windows. */
    private fun sound(vararg runs: Int) = FloatArray(runs.sum()).also { levels ->
        var at = 0
        runs.forEachIndexed { index, length ->
            if (index % 2 == 0) levels.fill(0.8f, at, at + length)
            at += length
        }
    }

    @Test fun aRowsSentencesAreFittedToItsPausesTogether() {
        // Four sentences of 200, 40, 60 and 200 windows with long pauses: on its own the second one's share (0.4-0.48
        // of the text) lies far from it in the file.
        val levels = sound(200, 150, 40, 180, 60, 170, 200)
        val cuts = listOf(0.4, 0.48, 0.6)
        assertEquals(275 to 480, VoiceCut.windows(levels, 0.4, 0.48, cuts))
        assertEquals(480 to 715, VoiceCut.windows(levels, 0.48, 0.6, cuts))
        assertEquals(0 to 275, VoiceCut.windows(levels, 0.0, 0.4, cuts))
        assertEquals(480 to 1_000, VoiceCut.windows(levels, 0.48, 1.0, cuts))
        // A breath inside the first sentence is not a cut, and two sentences said without a pause are parted by length.
        val breath = sound(100, 20, 100, 150, 100, 170, 200)
        assertEquals(0 to 295, VoiceCut.windows(breath, 0.0, 0.4, cuts))
        val (from, to) = VoiceCut.windows(breath, 0.4, 0.48, cuts)
        assertEquals(295, from)
        assertTrue(to in 405..415, "$to")
        // Silence only.
        assertEquals(0 to 0, VoiceCut.windows(FloatArray(0), 0.4, 0.48, cuts))
        VoiceCut.windows(FloatArray(50), 0.4, 0.48, cuts)
    }

    @Test fun aPartCarriesWhereTheRowsSentencesMeet() {
        val selector = VoicePackSelector(pack, { 0L })
        val row = "aw2:map:2:98b815e9f669"
        val part = memory(row, segmentIndex = 0, segmentCount = 3, share = 0.0 to 0.3).toMutableMap()
        part["translationMemory"] = part["translationMemory"] as Map<*, *> + ("segmentCuts" to "0.300000,0.700000")
        val line = listOf(DubLine("Satır."))
        assertEquals(listOf(0.3, 0.7), assertIs<VoiceChoice.Pack>(selector.choose(part, line)).clips.single().cuts)
        // The whole row right after it: the rest, cut at the same places.
        val rest = assertIs<VoiceChoice.Pack>(selector.choose(memory(row), line)).clips.single()
        assertEquals(0.3, rest.from)
        assertEquals(listOf(0.3, 0.7), rest.cuts)
    }

    @Test fun aCutFallsInThePauseBetweenSentences() {
        // 3 s: speech, a 300 ms pause at 1.2 s, speech, a short gap between words at 2.2 s, speech.
        val levels = FloatArray(300) { 0.8f }
        for (i in 120 until 150) levels[i] = 0.01f
        for (i in 220 until 225) levels[i] = 0.0f
        // The text puts the end of the first sentence at 42 %: the cut is the pause's middle, not the share.
        assertEquals(135, VoiceCut.cut(levels, 0.42))
        // No pause within reach: the share itself, of the speech; a gap between words is not a pause.
        assertEquals(230, VoiceCut.cut(levels, 0.74))
        val noPause = FloatArray(1_000) { 0.8f }
        assertEquals(400, VoiceCut.cut(noPause, 0.4))
        // The ends of the recording are not cut.
        assertEquals(0, VoiceCut.cut(levels, 0.0))
        assertEquals(300, VoiceCut.cut(levels, 1.0))
        assertEquals(135 to 300, VoiceCut.windows(levels, 0.42, 1.0))
        assertEquals(0 to 135, VoiceCut.windows(levels, 0.0, 0.42))
        // In samples of 24 kHz audio (240 a window).
        assertEquals(135 * 240 to 72_000, VoiceCut.frames(levels, 72_000, 0.42, 1.0))
        // Peaks of 10 ms windows (2 samples at 200 Hz).
        assertEquals(listOf(0.5f, 0.25f), VoiceCut.levels(floatArrayOf(0.1f, -0.5f, 0.25f), 200).toList())
    }

    @Test fun theSubtitleEventCarriesWhatTheSelectorReads() {
        val match = GameTranslationMatch("alan-wake-2", "aw2:map:2:98b815e9f669", null, null, "Alan",
            "Got it.", "Tamam.", 1.0, "exact", segmentIndex = 0, segmentCount = 2)
        val event = subtitleTextEvent(0, match.target, "none", match)
        val memory = event["translationMemory"] as Map<*, *>
        assertEquals(0, memory["segmentIndex"])
        assertEquals(2, memory["segmentCount"])
        assertIs<VoiceChoice.Pack>(VoicePackSelector(pack, { 0L }).choose(event, listOf(DubLine("Tamam."))))
        // A row without parts gets no segment keys: the event is as it was before the voice pack.
        val whole = subtitleTextEvent(0, "Tamam.", "none", match.copy(segmentIndex = null, segmentCount = null))
        assertEquals(setOf("gameId", "id", "score", "matchType", "speaker", "source"),
            (whole["translationMemory"] as Map<*, *>).keys)
    }

    @Test fun theHashFallbackReadsTheShownTextWithoutTheName() {
        assertEquals("Tamam, beni yakaladın.", VoicePackSelector.packText("Alan: Tamam, beni yakaladın.", "Alan"))
        assertEquals("Tamam.", VoicePackSelector.packText("Tamam.", null))
        val played = assertIs<VoiceChoice.Pack>(VoicePackSelector(pack, { 0L }).choose(
            memory("aw2:map:7:changed", text = "Alan: Tamam,  beni yakaladın."), listOf(DubLine("Tamam, beni yakaladın."))))
        assertEquals(listOf("fdba36deb2754843"), played.clips.map { it.key })
    }
}
