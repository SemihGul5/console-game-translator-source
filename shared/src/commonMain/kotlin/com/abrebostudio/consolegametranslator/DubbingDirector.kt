package com.abrebostudio.consolegametranslator

// Dublaj modu ve satır başına karar, Android (RemotePlayController) ve iOS (VoicePackPlayer.swift) için ortak:
// docs/seslendirme/guvenli-paket.tr.md, "İstemci".

/** What the user chose when starting the translation ("Altyazı", "Altyazı + Dublaj", "Dublaj"). */
enum class DubbingMode(val id: String) {
    /** Subtitles only, no voice: today's behaviour and the default. */
    SUBTITLE("subtitle"),

    /** Subtitles always shown; a line with a pack recording is also spoken. */
    SUBTITLE_AND_DUB("subtitleAndDub"),

    /** A line with a pack recording is spoken and its subtitle hidden; a line without one is shown, silent. */
    DUB("dub");

    val speaks: Boolean get() = this != SUBTITLE

    companion object {
        /** An unknown or missing id is [SUBTITLE]. */
        fun fromId(id: String?): DubbingMode = entries.firstOrNull { it.id == id } ?: SUBTITLE
    }
}

/**
 * The decision for one subtitle event. [voiced]: the line is (being) spoken from the pack; in [DubbingMode.DUB]
 * its subtitle is hidden ([hideSubtitle]). [clips]: recordings to start now (empty when the line's recording
 * already plays, or it is silent). [wholeLine]: every speaker shown is spoken (with several speakers together one
 * may have no recording): only then may the line be covered ("Seslendirilen satırları camla kapat").
 */
class DubbingDecision(
    val voiced: Boolean,
    val hideSubtitle: Boolean,
    val clips: List<VoiceClip>,
    val wholeLine: Boolean = voiced,
) {
    companion object {
        val NONE = DubbingDecision(voiced = false, hideSubtitle = false, clips = emptyList())
    }
}

/**
 * Decides, before a subtitle is shown, whether its line has a pack recording: so a line spoken in "Dublaj" mode
 * never flashes on screen (phone, PiP or TV) before it is hidden. One decision per line: on the same screen one
 * line may be hidden and the next shown. The same text sent again (OCR re-reads it, a listener reattaches) keeps
 * its decision. Used from one thread (Android main thread, iOS main queue).
 */
class DubbingDirector(private val now: () -> Long) {
    var mode: DubbingMode = DubbingMode.SUBTITLE
        private set

    /** The pack in use; null while none is ready (no download, no key yet): every line is then shown, silent. */
    var selector: VoicePackSelector? = null
        private set

    private val tracker = DubbingLineTracker(now, repeatAfterMs = 20_000L)
    private class Last(val text: String, val decision: DubbingDecision)
    private val last = HashMap<Int, Last>()

    val active: Boolean get() = mode.speaks && selector != null

    /** The pack in use speaks the language translated into ("tr", "ar"); an index without a language is trusted. */
    fun speaksLanguage(targetLanguage: String): Boolean {
        val pack = selector?.pack?.lang?.substringBefore('-').orEmpty()
        return pack.isEmpty() || pack.equals(targetLanguage.substringBefore('-'), ignoreCase = true)
    }

    fun setMode(value: DubbingMode) {
        if (value == mode) return
        mode = value
        reset()
    }

    fun setPack(pack: VoicePack?) {
        if (pack?.packId == selector?.pack?.packId) return
        selector = pack?.let { VoicePackSelector(it, now) }
        reset()
    }

    /** The session ended: lines may be said again. */
    fun reset() {
        tracker.reset()
        last.clear()
        selector?.reset()
    }

    /** An area's subtitle was cleared ([region] null: all). The pack selector keeps what it said (a row's parts). */
    fun cleared(region: Int?) {
        tracker.reset()
        if (region == null) last.clear() else last.remove(region)
    }

    /**
     * A "subtitleText" event (subtitleTextEvent) for [region]; [dubbingArea]: the area is one dubbing reads
     * (the pack's language, not a HUD area). Lines the tracker has seen keep their decision.
     */
    fun decide(event: Map<*, *>, region: Int, dubbingArea: Boolean): DubbingDecision {
        val memory = event["translationMemory"] as? Map<*, *>
        return decideLine(
            region = region,
            dubbingArea = dubbingArea,
            text = (event[LABELLED_TEXT_KEY] ?: event["text"]) as? String,
            eventSpeaker = event["speaker"] as? String,
            entryId = memory?.get("id") as? String,
            matchType = memory?.get("matchType") as? String,
            memorySpeaker = memory?.get("speaker") as? String,
            segmentIndex = (memory?.get("segmentIndex") as? Number)?.toInt() ?: -1,
            segmentCount = (memory?.get("segmentCount") as? Number)?.toInt() ?: -1,
            turns = memory?.get("turns") as? String,
            segmentFrom = (memory?.get("segmentFrom") as? Number)?.toDouble() ?: -1.0,
            segmentTo = (memory?.get("segmentTo") as? Number)?.toDouble() ?: -1.0,
            segmentCuts = memory?.get("segmentCuts") as? String,
        )
    }

    /** The same with plain values (for Swift, whose dictionaries' numbers do not reach Kotlin as numbers). */
    fun decideLine(
        region: Int,
        dubbingArea: Boolean,
        text: String?,
        eventSpeaker: String?,
        entryId: String?,
        matchType: String?,
        memorySpeaker: String?,
        segmentIndex: Int,
        segmentCount: Int,
        turns: String?,
        segmentFrom: Double,
        segmentTo: Double,
        segmentCuts: String?,
    ): DubbingDecision {
        val selector = selector
        if (!mode.speaks || selector == null || !dubbingArea || text == null) return DubbingDecision.NONE
        val lines = tracker.newLines(region, text, eventSpeaker)
        if (lines.isEmpty()) {
            // Read again, or a part already decided: the same text keeps its decision.
            val known = last[region]?.takeIf { it.text == text }?.decision ?: return DubbingDecision.NONE
            return DubbingDecision(known.voiced, known.hideSubtitle, emptyList(), known.wholeLine)
        }
        val choice = selector.choose(
            entryId = entryId,
            matchType = matchType,
            target = VoicePackSelector.packText(text, memorySpeaker),
            speaker = memorySpeaker,
            segmentIndex = segmentIndex,
            segmentCount = segmentCount,
            // Only what was really said is skipped: a line whose start stayed silent is said from its start.
            spokenShare = if (last[region]?.decision?.voiced == true) lines.maxOf(DubLine::start) else 0.0,
            turns = turns,
            segmentFrom = segmentFrom,
            segmentTo = segmentTo,
            segmentCuts = segmentCuts,
        )
        val decision = when (choice) {
            is VoiceChoice.Pack -> DubbingDecision(true, hide(choice.complete), choice.clips, choice.complete)
            VoiceChoice.AlreadySaid -> DubbingDecision(true, hide(true), emptyList())
            VoiceChoice.Silent -> DubbingDecision.NONE
        }
        last[region] = Last(text, decision)
        return decision
    }

    /**
     * The line [region] shows now is hidden: its translation drawn over the English ("subtitleCovers", the
     * cover mode) is hidden with it, or the Turkish would still show on the phone and the TV (10 Dec iPad test).
     */
    fun hidesRegion(region: Int): Boolean = active && last[region]?.decision?.hideSubtitle == true

    /** The line [region] shows now is spoken whole: its covers may be covered with glass in either dubbing mode. */
    fun voicesRegion(region: Int): Boolean = active && last[region]?.decision?.let { it.voiced && it.wholeLine } == true

    private fun hide(voiced: Boolean) = voiced && mode == DubbingMode.DUB

    companion object {
        /** The flag a hidden line's event carries: receivers (Dart, PiP, TV) keep its text off screen. */
        const val VOICE_ONLY_KEY = "voiceOnly"

        /**
         * The flag a line spoken whole carries in either dubbing mode: Dart covers it with glass when the user asks
         * ("Seslendirilen satırları camla kapat").
         */
        const val VOICED_KEY = "voiced"

        /** [event] with [VOICE_ONLY_KEY] when [decision] hides it and [VOICED_KEY] when its line is spoken whole. */
        fun annotate(event: Map<String, Any?>, decision: DubbingDecision): Map<String, Any?> {
            var shown = event
            if (decision.hideSubtitle) shown = shown + (VOICE_ONLY_KEY to true)
            if (decision.voiced && decision.wholeLine) shown = shown + (VOICED_KEY to true)
            return shown
        }
    }
}
