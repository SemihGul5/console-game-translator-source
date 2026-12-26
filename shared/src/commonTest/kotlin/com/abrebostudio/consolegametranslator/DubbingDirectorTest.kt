package com.abrebostudio.consolegametranslator

import kotlin.test.*

class DubbingDirectorTest {
    private val pack = VoicePack.parse("""
        {"schemaVersion": 1, "packId": "alan-wake-2.tr.voice.0123456789abcdef", "game": "alan-wake-2",
         "lang": "tr", "parts": 1,
         "entries": {"aw2:map:1:aaaaaaaaaaaa": "1111111111111111", "aw2:map:2:bbbbbbbbbbbb": "2222222222222222"},
         "lines": {"1111111111111111": {"p": 0, "o": 0, "n": 900, "s": 1.2, "sp": "Alan"},
                   "2222222222222222": {"p": 0, "o": 900, "n": 900, "s": 1.0, "sp": "Saga"}}}
    """.trimIndent())

    private var clock = 0L

    private fun director(mode: DubbingMode) = DubbingDirector { clock }.apply {
        setMode(mode)
        setPack(pack)
    }

    private fun line(id: String?, text: String, speaker: String? = "Alan") = buildMap {
        put("type", "subtitleText")
        put("text", if (speaker == null) text else "$speaker: $text")
        put("regionIndex", 0)
        if (speaker != null) put("speaker", speaker)
        if (id != null) put("translationMemory", mapOf("id" to id, "matchType" to "exact", "speaker" to speaker))
    }

    @Test fun modeIdsAreKeptAndAnUnknownOneIsSubtitles() {
        for (mode in DubbingMode.entries) assertEquals(mode, DubbingMode.fromId(mode.id))
        assertEquals(DubbingMode.SUBTITLE, DubbingMode.fromId(null))
        assertEquals(DubbingMode.SUBTITLE, DubbingMode.fromId("turkishVoice"))
        assertFalse(DubbingMode.SUBTITLE.speaks)
    }

    @Test fun aPackSpeaksOnlyItsOwnLanguage() {
        val director = director(DubbingMode.DUB)
        assertTrue(director.speaksLanguage("tr"))
        assertFalse(director.speaksLanguage("ar"))
        director.setPack(VoicePack.parse("""{"schemaVersion": 1, "packId": "x.ar.voice.1", "lang": "ar", "parts": 1, "lines": {}}"""))
        assertTrue(director.speaksLanguage("ar"))
        assertFalse(director.speaksLanguage("tr"))
    }

    @Test fun aLineThatGrewSkipsOnlyWhatWasSaid() {
        val long = "Göle dönelim hemen, geç kalıyoruz."
        // Its start had no recording: the line is said from its start.
        val silent = director(DubbingMode.DUB)
        assertFalse(silent.decide(line("aw2:map:9:cccccccccccc", "Göle dönelim"), 0, true).voiced)
        assertEquals(0.0, silent.decide(line("aw2:map:1:aaaaaaaaaaaa", long), 0, true).clips.single().from)
        // Another recording said its start: the rest only.
        val said = director(DubbingMode.DUB)
        assertTrue(said.decide(line("aw2:map:2:bbbbbbbbbbbb", "Göle dönelim"), 0, true).voiced)
        assertTrue(said.decide(line("aw2:map:1:aaaaaaaaaaaa", long), 0, true).clips.single().from in 0.3..0.5)
    }

    @Test fun subtitlesOnlyNeitherSpeaksNorHides() {
        val decision = director(DubbingMode.SUBTITLE).decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 0, true)
        assertFalse(decision.voiced)
        assertFalse(decision.hideSubtitle)
        assertTrue(decision.clips.isEmpty())
    }

    @Test fun subtitlesAndDubSpeaksAndAlwaysShows() {
        val decision = director(DubbingMode.SUBTITLE_AND_DUB).decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 0, true)
        assertTrue(decision.voiced)
        assertFalse(decision.hideSubtitle)
        assertEquals(listOf("1111111111111111"), decision.clips.map { it.key })
    }

    @Test fun dubHidesOnlyALineWithARecordingEachLineOnItsOwn() {
        val director = director(DubbingMode.DUB)
        val spoken = line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim.")
        val first = director.decide(spoken, 0, true)
        assertTrue(first.hideSubtitle)
        assertEquals(listOf("1111111111111111"), first.clips.map { it.key })
        // The same text read again keeps its decision and starts nothing.
        clock += 300
        val again = director.decide(spoken, 0, true)
        assertTrue(again.hideSubtitle)
        assertTrue(again.clips.isEmpty())
        // The next line has no recording (a record the pack lacks): shown, silent.
        clock += 2_000
        val unvoiced = director.decide(line("aw2:map:9:cccccccccccc", "Burada bir şey var."), 0, true)
        assertFalse(unvoiced.voiced)
        assertFalse(unvoiced.hideSubtitle)
        // A menu or a document: no pack match at all. Shown.
        assertFalse(director.decide(line(null, "Devam et", speaker = null), 0, true).hideSubtitle)
        // The next spoken line is hidden again.
        clock += 2_000
        assertTrue(director.decide(line("aw2:map:2:bbbbbbbbbbbb", "Neden burada?", "Saga"), 0, true).hideSubtitle)
    }

    @Test fun aHudAreaOrNoPackIsNeverVoiced() {
        assertFalse(director(DubbingMode.DUB).decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 2, false).hideSubtitle)
        val noPack = DubbingDirector { clock }.apply { setMode(DubbingMode.DUB) }
        assertFalse(noPack.active)
        assertFalse(noPack.decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 0, true).hideSubtitle)
    }

    @Test fun severalSpeakersAreHiddenOnlyWhenEachHasARecording() {
        val director = director(DubbingMode.DUB)
        fun together(turns: String, text: String) = mapOf("type" to "subtitleText", "text" to text, "regionIndex" to 0,
            "translationMemory" to mapOf("id" to turns.lines().joinToString("+") { it.substringAfter(' ') },
                "matchType" to "exact", "turns" to turns))
        val partial = director.decide(together("exact aw2:map:1:aaaaaaaaaaaa\nexact aw2:map:9:cccccccccccc",
            "Alan: Göle dönelim.\nCasey: Bekle."), 0, true)
        assertTrue(partial.voiced)
        assertFalse(partial.hideSubtitle, "Casey has no recording: the subtitle stays")
        clock += 3_000
        director.cleared(0)
        val both = director.decide(together("exact aw2:map:1:aaaaaaaaaaaa\nexact aw2:map:2:bbbbbbbbbbbb",
            "Alan: Göle döndük.\nSaga: Neden burada?"), 0, true)
        assertTrue(both.hideSubtitle)
    }

    @Test fun aHiddenLinesAreaHidesItsCoversToo() {
        val director = director(DubbingMode.DUB)
        assertFalse(director.hidesRegion(0))
        assertTrue(director.decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 0, true).hideSubtitle)
        assertTrue(director.hidesRegion(0), "its covers (the translation over the English) go with it")
        assertFalse(director.hidesRegion(1))
        // A line without a recording, or the subtitle cleared: covers show again.
        clock += 2_000
        director.decide(line("aw2:map:9:cccccccccccc", "Burada bir şey var."), 0, true)
        assertFalse(director.hidesRegion(0))
        clock += 2_000
        director.decide(line("aw2:map:2:bbbbbbbbbbbb", "Neden burada?", "Saga"), 0, true)
        director.cleared(0)
        assertFalse(director.hidesRegion(0))
        // Subtitles + dubbing never hides.
        assertFalse(director(DubbingMode.SUBTITLE_AND_DUB).apply {
            decide(line("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim."), 0, true)
        }.hidesRegion(0))
    }

    @Test fun onlyAHiddenLinesEventCarriesTheFlag() {
        val event = mapOf<String, Any?>("type" to "subtitleText", "text" to "x")
        assertEquals(true, DubbingDirector.annotate(event, DubbingDecision(true, true, emptyList()))["voiceOnly"])
        assertFalse(DubbingDirector.VOICE_ONLY_KEY in DubbingDirector.annotate(event, DubbingDecision(true, false, emptyList())))
    }
}
