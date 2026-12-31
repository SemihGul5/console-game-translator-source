package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile

// SubtitleOcrController's speaker colours, button icon memory and subtitle event, moved unchanged (3d-2, piece 7c).

/** Each speaker's name colour as the game paints it, read from raw frames, and the user's options for them. */
class SpeakerColours {
    /** Each speaker's name colour as the game paints it, read from the frames. */
    val speakerColors = SpeakerColorBook()
    /** Coloured words inside white lines ("Get on Beverly's motorcycle."), under the same option. */
    val accents = AccentBook()
    /** Per area: the coloured words its covers were last sent with ([accentSignature]). */
    private val accentsSent = HashMap<Int, Int>()
    /** Lines whose words' colours were logged ([recordAccents]). */
    private val missedLines = boundedLinkedMap<String, Boolean>(MAX_MISSED_LINES)

    /** The user's choice: names in colour at all, and the colour of names the game writes white. */
    @Volatile var speakerColorsEnabled = false
        private set
    @Volatile private var speakerFixedColor: Int? = null

    /** "Konuşmacı adını göster" off: subtitle areas show what is said without "Name:" in front ([namesHidden]). */
    @Volatile var namesShown = true

    /**
     * [enabled] off: no frame is sampled and no name is coloured. [fixedColor]
     * (RGB) colours the names the game writes without a colour; null leaves them.
     */
    fun setSpeakerColorOptions(enabled: Boolean, fixedColor: Int?) {
        val fixed = fixedColor?.and(0xFFFFFF)
        if (enabled == speakerColorsEnabled && fixed == speakerFixedColor) return
        speakerColorsEnabled = enabled
        speakerFixedColor = fixed
        if (!enabled) {
            speakerColors.clear()
            accents.clear()
        }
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
        colonlessName: String? = null,
    ): List<Pair<String, Int?>> {
        if (bitmap.isRecycled) return emptyList()
        return lines.mapNotNull { line ->
            val elements = line.elements
            val colonLabel = splitSpeakerLabel(line.text).label
            // The name the pack found at the start of a line read without its colon ("Saga Hey, kid.").
            val nameWords = colonlessName?.takeIf { colonLabel == null }?.let { startingName(elements, it) }
            val label = colonLabel ?: colonlessName?.takeIf { nameWords != null } ?: return@mapNotNull null
            if (speakerColors.isSettled(label)) return@mapNotNull null
            fun skipped(reason: String): Pair<String, Int?>? {
                if (log.enabled) log.info("SPEAKER_COLOR area=${regionIndex + 1} name=${logText(label)} result=$reason")
                return null
            }
            // The elements of the name (with its colon), then the line's own.
            val nameEnd = if (nameWords != null) nameWords else {
                val colon = elements.indexOfFirst { it.text.endsWith(":") }
                if (colon < 0 || colon > MAX_LABEL_ELEMENTS) return@mapNotNull skipped("no_colon")
                colon + 1
            }
            // "Lucia:" or "Lucia :" — the name's own words, the colon with them.
            val words = label.split(' ').size
            val first = if (nameWords != null) 0 else
                (nameEnd - words - if (elements[nameEnd - 1].text.any(Char::isLetter)) 0 else 1).coerceAtLeast(0)
            val name = pixelsIn(bitmap, elements.subList(first, nameEnd).mapNotNull { it.boundingBox })
                ?: return@mapNotNull skipped("no_box")
            val body = pixelsIn(bitmap, elements.drop(nameEnd).take(MAX_LABEL_ELEMENTS).mapNotNull { it.boundingBox })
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

    /** How many of [elements] spell [name] at the line's start, with words after it; else null. */
    private fun startingName(elements: List<OcrElement>, name: String): Int? {
        val words = name.split(' ').filter(String::isNotEmpty)
        if (words.isEmpty() || elements.size <= words.size) return null
        return words.size.takeIf {
            words.indices.all { i -> elements[i].text.trim('|', '[', '(', '"').equals(words[i], ignoreCase = true) }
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
     * This raw frame's coloured words inside white lines into [accents]. A
     * speaker's name at the start of a line is left to the speaker colours.
     */
    fun recordAccents(regionIndex: Int, lines: List<OcrLine>, bitmap: OcrPixels, log: OcrLog) {
        if (bitmap.isRecycled) return
        for (line in lines) {
            if (line.elements.size < 2 || accents.isSettled(line.text)) continue
            val label = splitSpeakerLabel(line.text).label
            val start = if (label == null) 0 else line.elements.indexOfFirst { it.text.endsWith(":") } + 1
            val words = line.elements.drop(start).filter { it.text.any(Char::isLetterOrDigit) }
            if (words.size < 2) continue
            val runs = readAccentRuns(words.map { word -> word.text to word.boundingBox?.let { pixelsIn(bitmap, listOf(it)) } }, pale = regionIndex < USER_AREAS)
            accents.offer(line.text, runs)
            // What a line without coloured words measured, once: a colour missed shows here.
            if (runs.isEmpty() && log.enabled && regionIndex == 0 && missedLines.put(accentKey(line.text), true) == null)
                log.info("ACCENT_NONE area=${regionIndex + 1} " + words.joinToString(" ") { word -> "${logText(word.text)}=" +
                    (word.boundingBox?.let { pixelsIn(bitmap, listOf(it)) }?.let(::glyphInk)?.let { "#" + formatHex(it, 6) } ?: "-") })
            if (runs.isNotEmpty() && log.enabled) log.info("ACCENT_COLOR area=${regionIndex + 1} line=${logText(line.text)} " +
                runs.joinToString(" ") { "${logText(it.phrase)}=#${formatHex(it.color, 6)}" } +
                " settled=${accents.isSettled(line.text)}")
        }
    }

    /** True when [signature] differs from the one area [index]'s covers were last sent with; it is kept as sent. */
    @Synchronized fun accentsChanged(index: Int, signature: Int): Boolean =
        (accentsSent.put(index, signature) ?: NO_ACCENTS) != signature

    /**
     * This raw frame's speaker names' colours into the book; a pack's own name for the speaker (when it differs from
     * the read, [shownSpeaker]) gets the read name's colour too.
     */
    fun recordSpeakerColours(regionIndex: Int, lines: List<OcrLine>, bitmap: OcrPixels, shownSpeaker: String?, log: OcrLog) {
        fun record(name: String, color: Int?) =
            if (color != null) speakerColors.offer(name, color) else speakerColors.offerColourless(name)
        val samples = sampleSpeakerColors(regionIndex, lines, bitmap, log, colonlessName = shownSpeaker?.trim())
        samples.forEach { (label, color) -> record(label, color) }
        // Only a different name: the same one offered twice would pass for two agreeing frames.
        if (shownSpeaker != null && samples.size == 1 && !shownSpeaker.trim().equals(samples[0].first.trim(), ignoreCase = true))
            record(shownSpeaker, samples[0].second)
    }
}

/** Button icons found beside recent OCR reads, per area, keyed by the read's text ([iconReads]: on Android concurrent). */
class IconReads(private val iconReads: MutableMap<Int, LinkedHashMap<String, List<ButtonIcon>>>) {
    /** The icons (PNG) last found inside each pack line's cover, by the cover's key. */
    private val lineIcons = boundedLinkedMap<String, LineIcons>(MAX_LINE_ICONS)

    /**
     * The icons to draw in the line [key] after a read that [found] these in it (none: OCR missed them). Each read cuts
     * them anew: the button was recognised in one and a blurred picture, or two of them, in the next, so the icon looked
     * different whenever the line's cover came up again ("Press [up] to use your phone", GTA 6, 23 Dec log).
     */
    @Synchronized fun steadyLineIcons(key: String, found: List<String>): List<String> {
        if (found.isEmpty()) return lineIcons[key]?.show().orEmpty()
        return (lineIcons[key] ?: LineIcons().also { lineIcons[key] = it }).take(found)
    }

    /** One line's icons as its reads found them: buttons recognised in all of them come before pictures, then the usual ones. */
    private class LineIcons {
        private val firstOf = LinkedHashMap<List<String?>, List<String>>()
        private val reads = HashMap<List<String?>, Int>()
        private var chosen: List<String?>? = null

        /** The chosen icons; their buttons are kept known, or the picture would be drawn after many other icons. */
        fun show(): List<String> {
            val look = chosen ?: return emptyList()
            return firstOf.getValue(look).onEachIndexed { index, png -> look[index]?.let { ButtonGlyphs.remember(png, it) } }
        }

        fun take(found: List<String>): List<String> {
            val look = found.map(::buttonGlyphOf)
            firstOf.getOrPut(look) { found }
            reads[look] = (reads[look] ?: 0) + 1
            val now = chosen
            fun known(look: List<String?>) = look.all { it != null }
            if (now == null || known(look) && !known(now) ||
                known(look) == known(now) && reads.getValue(look) > reads.getValue(now) + ICON_LEAD) chosen = look
            return show()
        }
    }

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

    @Synchronized fun clear() {
        iconReads.clear()
        lineIcons.clear()
    }
}

/** A "subtitleText" event's text with its speakers' names, when "text" is shown without them. */
const val LABELLED_TEXT_KEY = "labelledText"

/** Names are left out in subtitle areas only: "Price: 50" on a phone or in a menu is no speaker. */
fun CoverHost.namesHidden(index: Int) = !speakerColours.namesShown && !hudCoverArea(index)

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
    // "text" goes to receivers without pictures: a pack's places for buttons only count for the rich text.
    val markedText = translatedText.takeIf { BUTTON_MARK in it }
    val labelledEvent = subtitleTextEvent(index, withoutButtonMarks(translatedText), engine, match, speakerColours::speakerColorFor)
    val labelledText = labelledEvent["text"] as String
    val displayText = if (namesHidden(index)) withoutSpeakerNames(labelledText, sourceText, match?.speaker) else labelledText
    // Dubbing still reads who speaks from the text with the names.
    val namedEvent = if (displayText == labelledText) labelledEvent
        else labelledEvent - "speakerColors" + mapOf("text" to displayText, LABELLED_TEXT_KEY to labelledText)
    // Coloured words of the English (AccentBook) beside the speaker's name.
    val accents = accentColorSpans(sourceText, displayText)
    @Suppress("UNCHECKED_CAST")
    val baseEvent = if (accents.isEmpty()) namedEvent else namedEvent + ("speakerColors" to
        mergeColorSpans(namedEvent["speakerColors"] as? List<Map<String, Int>> ?: emptyList(), accents))
    val speaker = baseEvent["speaker"] as? String
    // Button icons cut from the frame go back into the translation. "text"
    // stays plain for receivers that cannot draw them.
    val icons = iconReads.iconsFor(index, sourceText)
    val richText = if (icons.isEmpty()) null else withIcons(markedText?.let { displayText.replace(withoutButtonMarks(it), it) } ?: displayText, icons.map { it.png })
    val event = if (richText == null) baseEvent
        else baseEvent + mapOf("richText" to richText, "icons" to icons.map { it.png }) +
            (iconGlyphs(icons.map { it.png })?.let { mapOf("iconGlyphs" to it) } ?: emptyMap()) +
            mergeColorSpans(speakerColorSpans(richText, speakerColours::speakerColorFor),
                accentColorSpans(sourceText, richText)).let { spans ->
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

private const val MAX_MISSED_LINES = 64
/** The areas the user draws: the subtitles and two more; the phone and the whole screen come after them. */
private const val USER_AREAS = 3
private const val MAX_ICON_READS = 6
private const val MAX_LINE_ICONS = 64
/** Another look of a line's icons is taken once this many more reads found it than the shown one. */
private const val ICON_LEAD = 2
private val ICON_KEY_WORD = Regex("""[\p{L}\p{N}]{2,}""")
/** A speaker label is its first few words ("Devil's Dozen Contact:"). */
private const val MAX_LABEL_ELEMENTS = 4
/** A label box larger than this is no name: it is not sampled. */
private const val MAX_LABEL_PIXELS = 120_000
