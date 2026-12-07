package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile

// SubtitleOcrController's speaker colours, button icon memory and subtitle event, moved unchanged (3d-2, piece 7c).

/** Each speaker's name colour as the game paints it, read from raw frames, and the user's options for them. */
class SpeakerColours {
    /** Each speaker's name colour as the game paints it, read from the frames. */
    val speakerColors = SpeakerColorBook()
    /** The user's choice: names in colour at all, and the colour of names the game writes white. */
    @Volatile var speakerColorsEnabled = false
        private set
    @Volatile private var speakerFixedColor: Int? = null

    /**
     * [enabled] off: no frame is sampled and no name is coloured. [fixedColor]
     * (RGB) colours the names the game writes without a colour; null leaves them.
     */
    fun setSpeakerColorOptions(enabled: Boolean, fixedColor: Int?) {
        val fixed = fixedColor?.and(0xFFFFFF)
        if (enabled == speakerColorsEnabled && fixed == speakerFixedColor) return
        speakerColorsEnabled = enabled
        speakerFixedColor = fixed
        if (!enabled) speakerColors.clear()
        // The covers on screen are sent again with or without their colours.
        speakerColors.touch()
    }

    fun speakerColorFor(name: String): Int? {
        if (!speakerColorsEnabled) return null
        return speakerColors.colorOf(name) ?: speakerFixedColor?.takeIf { speakerColors.isColourless(name) }
    }

    /**
     * The colour of each speaker name at the start of [lines] ("Lucia: …"), for
     * names whose colour is not settled yet. Only a raw frame has the game's
     * colours; a preprocessed one (grey, thresholded) is not read.
     */
    fun sampleSpeakerColors(
        regionIndex: Int,
        lines: List<OcrLine>,
        bitmap: OcrPixels,
        log: OcrLog,
    ): List<Pair<String, Int?>> {
        if (bitmap.isRecycled) return emptyList()
        return lines.mapNotNull { line ->
            val label = splitSpeakerLabel(line.text).label ?: return@mapNotNull null
            if (speakerColors.isSettled(label)) return@mapNotNull null
            fun skipped(reason: String): Pair<String, Int?>? {
                if (log.enabled) log.info("SPEAKER_COLOR area=${regionIndex + 1} name=${logText(label)} result=$reason")
                return null
            }
            val elements = line.elements
            val colon = elements.indexOfFirst { it.text.endsWith(":") }
            if (colon < 0 || colon > MAX_LABEL_ELEMENTS) return@mapNotNull skipped("no_colon")
            // "Lucia:" or "Lucia :" — the name's own words, the colon with them.
            val words = label.split(' ').size
            val first = (colon + 1 - words - if (elements[colon].text.any(Char::isLetter)) 0 else 1).coerceAtLeast(0)
            val name = pixelsIn(bitmap, elements.subList(first, colon + 1).mapNotNull { it.boundingBox })
                ?: return@mapNotNull skipped("no_box")
            val body = pixelsIn(bitmap, elements.drop(colon + 1).take(MAX_LABEL_ELEMENTS).mapNotNull { it.boundingBox })
            val read = readLabelInk(name, body)
            if (log.enabled) {
                fun hex(color: Int?) = color?.let { "#" + formatHex(it, 6) } ?: "-"
                log.info("SPEAKER_COLOR area=${regionIndex + 1} name=${logText(label)} result=${read.reason} " +
                    "ink=${hex(read.ink)} inkChroma=${read.ink?.let(::chroma) ?: -1} body=${hex(read.body)} " +
                    "bodyChroma=${read.body?.let(::chroma) ?: -1} color=${hex(read.color)}")
            }
            // A white or grey name is a colourless one (the fixed colour may apply);
            // other misses (the picture behind it) say nothing.
            when {
                read.color != null -> label to read.color
                read.reason == "white" -> label to null
                else -> null
            }
        }
    }

    private fun pixelsIn(bitmap: OcrPixels, boxes: List<OcrRect>): IntArray? {
        if (boxes.isEmpty()) return null
        val left = boxes.minOf { it.left }.coerceIn(0, bitmap.width - 1)
        val top = boxes.minOf { it.top }.coerceIn(0, bitmap.height - 1)
        val right = boxes.maxOf { it.right }.coerceIn(left + 1, bitmap.width)
        val bottom = boxes.maxOf { it.bottom }.coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top
        if (width * height > MAX_LABEL_PIXELS) return null
        return try {
            IntArray(width * height).also { bitmap.getPixels(it, 0, width, left, top, width, height) }
        } catch (_: RuntimeException) { null }
    }

    /**
     * This raw frame's speaker names' colours into the book; a pack's own name for the speaker (when it differs from
     * the read, [shownSpeaker]) gets the read name's colour too.
     */
    fun recordSpeakerColours(regionIndex: Int, lines: List<OcrLine>, bitmap: OcrPixels, shownSpeaker: String?, log: OcrLog) {
        fun record(name: String, color: Int?) =
            if (color != null) speakerColors.offer(name, color) else speakerColors.offerColourless(name)
        val samples = sampleSpeakerColors(regionIndex, lines, bitmap, log)
        samples.forEach { (label, color) -> record(label, color) }
        // Only a different name: the same one offered twice would pass for two agreeing frames.
        if (shownSpeaker != null && samples.size == 1 && !shownSpeaker.trim().equals(samples[0].first.trim(), ignoreCase = true))
            record(shownSpeaker, samples[0].second)
    }
}

/** Button icons found beside recent OCR reads, per area, keyed by the read's text ([iconReads]: on Android concurrent). */
class IconReads(private val iconReads: MutableMap<Int, LinkedHashMap<String, List<ButtonIcon>>>) {
    fun rememberIcons(index: Int, text: String, icons: List<ButtonIcon>) {
        if (icons.isEmpty() || text.isBlank()) return
        val reads = iconReads.getOrPut(index) { LinkedHashMap() }
        synchronized(reads) {
            reads.remove(text)
            reads[text] = icons
            while (reads.size > MAX_ICON_READS) reads.remove(reads.keys.first())
        }
    }

    /** Icons seen beside [source], also when OCR spelt it slightly differently. */
    fun iconsFor(index: Int, source: String): List<ButtonIcon> {
        val reads = iconReads[index] ?: return emptyList()
        synchronized(reads) {
            reads[source]?.let { return it }
            val words = iconKeyWords(source)
            if (words.isEmpty()) return emptyList()
            return reads.entries.lastOrNull { (key, _) ->
                val other = iconKeyWords(key)
                other.isNotEmpty() && words.count { it in other } * 5 >= words.size * 4 &&
                    other.count { it in words } * 5 >= other.size * 4
            }?.value ?: emptyList()
        }
    }

    private fun iconKeyWords(text: String): Set<String> =
        ICON_KEY_WORD.findAll(text.lowercase()).map { it.value }.toSet()

    fun clear() = iconReads.clear()
}

fun CoverHost.emitSubtitleText(
    index: Int,
    sourceText: String,
    translatedText: String,
    origin: String,
    engine: String,
    match: GameTranslationMatch? = null,
) {
    // Last guard for every live path (fresh, cached, comparison): a decoder's
    // "<unk>" is never shown. Game pack translations are authored text.
    val rejection = when {
        match != null -> null
        containsUnknownToken(translatedText) -> "unknown-token"
        // ", uh." -> ", ...": nothing left to read.
        translatedText.count(Char::isLetter) < 2 -> "no-letters"
        // One Latin letter read alone is a button glyph or a scrap ("A" -> "Bir", 30 Nov log).
        sourceText.count(Char::isLetter) < 2 && sourceText.none { it.isLetter() && it.code > 0x24F } -> "no-letters"
        isUntranslatedEcho(sourceText, translatedText) -> "untranslated"
        else -> null
    }
    if (rejection != null) {
        if (ocrLog.enabled) ocrLog.info(
            "SUBTITLE_REJECTED area=${index + 1} source=$origin reason=$rejection ocr=${logText(sourceText)}")
        // The English on screen changed, so an older live translation must
        // not stay drawn over it in the over-the-English mode.
        if (coverEnabled(index)) coverTracker(index).setLiveText(null)
        return
    }
    val baseEvent = subtitleTextEvent(index, translatedText, engine, match, speakerColours::speakerColorFor)
    val speaker = baseEvent["speaker"] as? String
    val displayText = baseEvent["text"] as String
    // Button icons cut from the frame go back into the translation. "text"
    // stays plain for receivers that cannot draw them.
    val icons = iconReads.iconsFor(index, sourceText)
    val richText = if (icons.isEmpty()) null else insertButtonIcons(displayText, icons.size, targetIsTurkish())
    val event = if (richText == null) baseEvent
        else baseEvent + mapOf("richText" to richText, "icons" to icons.map { it.png }) +
            speakerColorSpans(richText, speakerColours::speakerColorFor).let { spans ->
                if (spans.isEmpty()) emptyMap() else mapOf("richSpeakerColors" to spans) }
    // A live (non-pack) translation covers the whole English when no line is
    // in the pack. A HUD area never gets one stretched box: each of its
    // lines is translated on its own (updateCovers).
    if (coverEnabled(index)) {
        coverTracker(index).setLiveText(
            if (match == null && !hudCoverArea(index)) richText ?: displayText else null,
            sourceText,
            if (match == null) icons.map { it.png } else emptyList(),
        )
    }
    if (ocrLog.enabled) {
        val engineName = when (engine) {
            "none" -> "JSON"
            "opus" -> "OPUS-MT"
            "mlkit" -> "MLKit"
            "hplt" -> "HPLT"
            else -> engine
        }
        val score = match?.score?.let { formatFixed(it, 3) } ?: "-"
        ocrLog.info(
            "SUBTITLE_SOURCE area=${index + 1} source=$origin engine=$engineName " +
                "game=${match?.gameId ?: "-"} id=${match?.entryId ?: "-"} " +
                "score=$score matchType=${match?.matchType ?: "-"} " +
                "speaker=${speaker?.let(::logText) ?: "-"} " +
                "ocr=${logText(sourceText)} matched=${match?.let { logText(it.source) } ?: "-"} " +
                "output=${logText(displayText)}" + (if (icons.isEmpty()) "" else " icons=${icons.size}"),
        )
    }
    partialHold(index).shown(sourceText)
    sendEvent(event)
}

private const val MAX_ICON_READS = 6
private val ICON_KEY_WORD = Regex("""[\p{L}\p{N}]{2,}""")
/** A speaker label is its first few words ("Devil's Dozen Contact:"). */
private const val MAX_LABEL_ELEMENTS = 4
/** A label box larger than this is no name: it is not sampled. */
private const val MAX_LABEL_PIXELS = 120_000
