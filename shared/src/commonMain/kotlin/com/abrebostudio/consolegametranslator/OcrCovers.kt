package com.abrebostudio.consolegametranslator

// SubtitleOcrController's cover decisions, moved unchanged (3d-2, piece 7b).

/**
 * What the cover decisions and the subtitle event ask of the platform layer (on Android SubtitleOcrController
 * itself): the areas, the covers' trackers and how they are sent, the live translation of a label (caches and the
 * engine stay there), and the event sink. The decisions are extensions of it, so they read what they need when they
 * need it, as before the move.
 */
interface CoverHost {
    val screenIndex: Int
    val phoneIndex: Int
    val targetLanguageCode: String
    val phone: GtaPhoneReads
    /** Per area: the label keys read in the previous frame. */
    val coverLabelsSeen: MutableMap<Int, Set<String>>
    /** An OCR area that is not a subtitle strip (HUD prompts, a phone, a mission box). */
    fun hudCoverArea(index: Int): Boolean
    fun targetIsTurkish(): Boolean
    fun isCloudEngine(): Boolean
    fun coverTracker(index: Int): SubtitleCoverTracker
    /**
     * A label's live translation from the caches, or null. When [request] is set and nothing is cached yet, asks
     * the selected engine once; the result lands in the cache and is drawn on a following frame.
     */
    fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean = true): String?
    fun screenMenuHolds(now: Long): Boolean
    /** The whole screen's covers [items] stay, but their colours have to be sent anew ([ScreenColourHold]). */
    fun screenColoursDue(items: List<CoverItem>): Boolean = false
    /** The same for a user area's covers ([SteadyCoverColours]). */
    fun areaColoursDue(index: Int, items: List<CoverItem>): Boolean = false
    /** The monotonic clock in milliseconds (Android: `SystemClock.elapsedRealtime()`). */
    fun elapsedRealtime(): Long
    fun emitCovers(index: Int, items: List<CoverItem>)
    /** The area's own read shows a pack line now. */
    fun showsPackLine(index: Int): Boolean
    /** A speaker's colour settled after the area's covers were last sent. */
    fun coverColoursOutdated(index: Int): Boolean
    /** The area draws its translations over the English it read (its own switch). */
    fun coverEnabled(index: Int): Boolean
    val speakerColours: SpeakerColours
    val iconReads: IconReads
    val ocrLog: OcrLog
    /** The area's [PartialReadHold] (made on first use). */
    fun partialHold(index: Int): PartialReadHold
    /** Sends an event to the app's listeners (Dart). */
    fun sendEvent(event: Map<String, Any?>)
}

/** The GTA 6 phone's and the whole screen's area only draw covers: their read as one line is not looked up or shown. */
fun CoverHost.drawsCoversOnly(index: Int) = index >= 0 && (index == phoneIndex || index == screenIndex)

/** While a menu is up only the screen's area is translated: no OCR for the others but the subtitles' (see noteDialogue). */
fun CoverHost.restsInMenu(index: Int, now: Long) = index > 0 && index != screenIndex && screenMenuHolds(now)

/**
 * Each subtitle is looked up on its own, so two speakers get their own lines. The whole screen's area also passes
 * the read's [traces] (covers whose text OCR missed stay while their place looks the same) and whether the read is
 * [fresh] (false: the last OCR result used again for the same frame, which confirms no change).
 */
fun CoverHost.updateCovers(
    index: Int,
    areaUnits: List<CoverUnit>,
    memory: GameTranslationMemory?,
    icons: List<ButtonIcon>,
    areaMatch: GameTranslationMatch?,
    sender: String? = null,
    traces: CoverTraces? = null,
    fresh: Boolean = true,
) {
    // An area whose whole text matched one pack line with certainty: the pieces
    // it was split into (at an icon, as short label rows, or a subtitle's
    // second line read apart) are covered as that one line, so no piece is
    // looked up on its own and shown with another translation. Several
    // speakers read together are never one cover.
    val hudArea = hudCoverArea(index)
    // The name may also have been read as a short label beside its contact icon.
    val senderName = sender ?: if (!hudArea || index == screenIndex) null else areaUnits.minByOrNull { it.box.top }
        ?.takeIf { it.prompt && it.text.trim().split(' ').size <= 3 }?.text?.trim()
    // The area's own translation decides the grouping even when OCR spelled a
    // word differently in this frame ("so." / "s."): frames that match less
    // certainly must not cut the same message into other pieces.
    // A match joined from several pack lines (entry ids "a+b") is several
    // texts on screen, each keeping its own cover.
    val certainArea = areaMatch?.takeIf {
        speakerTurns(it.source).size < 2 && '+' !in it.entryId &&
            (it.matchType in CERTAIN_COVER_MATCHES || it.score >= JOIN_AREA_SCORE)
    }?.let { match -> if (senderName == null) match else withoutSender(match, senderName) }
    val (units, joinedUnit) = if (certainArea == null) areaUnits to null
        else joinUnitsOfPackLine(areaUnits, certainArea.source)
    // A prompt label (and every line of a HUD area) is translated on its own
    // once it has been read in two frames in a row, so one-frame OCR
    // misspellings cost no request.
    val hud = hudCoverArea(index)
    val labelKeys = units.mapTo(HashSet()) { unit ->
        when {
            unit.prompt -> coverLabelKey(unit.text)
            hud -> canonicalTranslationKey(unit.text)
            else -> canonicalTranslationKey(spokenLine(unit.text).body)
        }
    }
    val labelsBefore = coverLabelsSeen.put(index, labelKeys).orEmpty()
    val screen = index >= 0 && index == screenIndex
    // The phone's message list and a new menu page bring many new texts at once, and each may cost a search through the
    // whole pack: the list came up 1.1 s late and held up the chat behind it (GTA 6, 22 Dec log). The searches of one
    // read stop after a while; what was found is shown, the next read goes on with the rest.
    val searchUntil = if (screen || index >= 0 && index == phoneIndex) elapsedRealtime() + SEARCH_MILLIS else Long.MAX_VALUE
    val observations = units.map { unit ->
        // Interface words of the whole screen's area ("EXIT", "SET DESTINATION")
        // read the same everywhere: a fixed Turkish before the pack and the engine.
        if (screen && targetIsTurkish()) uiCommandTurkish(unit.text)?.let { turkish ->
            return@map CoverObservation(unit, CoverMatch("ui:${menuKey(unit.text)}", turkish, immediate = true))
        }
        val alone = unit.prompt || hud
        if (unit !== joinedUnit && memory != null && elapsedRealtime() > searchUntil && !memory.knows(unit.text))
            return@map CoverObservation(unit, null)
        // A message the area's pack lookup already missed is sent to the
        // on-device engine at once, while the slower pack searches below run.
        val earlyKey = if (hud && !unit.prompt && areaMatch == null && !isCloudEngine() &&
            unit.text.split(' ').count { word -> word.count(Char::isLetter) >= 2 } >= EARLY_COVER_WORDS)
            canonicalTranslationKey(unit.text).also { key ->
                coverLabelTranslation(key, unit.text, request = true, hudContext = false)
            } else null
        // A pack line that only repeats the English ("SELECT" -> "SELECT")
        // is no translation for a label; ask the live engine instead.
        val match = if (joinedUnit != null && unit === joinedUnit) certainArea
            else memory?.let { pack ->
                (pack.findExact(unit.text) ?: pack.find(unit.text)).let { if (screen || unit.prompt) pack.labelOr(it, unit.text) else it } }
                ?.takeUnless { alone && isUntranslatedEcho(unit.text, it.target) }
        if (match == null && alone) {
            // A message in a HUD area holding several pack lines is joined
            // sentence by sentence from the pack before any live request.
            if (!unit.prompt) composeFromPack(memory, unit.text)?.let { composed ->
                return@map CoverObservation(unit, CoverMatch("composed:${composed.key}", withoutButtonMarks(composed.text), immediate = true))
            }
            // Short labels get the HUD context; a sentence in a HUD area (a tip,
            // a message) is translated like a subtitle and shares its cache.
            val key = if (unit.prompt) coverLabelKey(unit.text) else canonicalTranslationKey(unit.text)
            // A control hint with a button icon in it ("press ⓡ to stomp…") gets the game's icon back in the
            // engine's translation too, as a pack line does; a prompt label leaves its button beside it.
            val hint = !unit.prompt && namesAButton(unit.text)
            // A tip's button icons, and symbols drawn into its sentence ("An advanced tracker [●] flashes…").
            val labelIcons = if (unit.prompt) emptyList()
                else iconsInside(unit, icons, strict = true).filter { hint || InlineIcons.anchorOf(it.png) != null }
            // The icon found once in this tip stays with it, also when a read misses it: the tip's words
            // without the scraps OCR makes of the icon ("Hold • to sprint", "Hold o to sprint") are its key.
            val iconKey = if (hint) "hint:${hintKey(unit.text)}" else null
            val found = labelIcons.map { it.png }
            val pngs = if (iconKey == null) found else iconReads.steadyLineIcons(iconKey, found)
            return@map CoverObservation(unit, coverLabelTranslation(key, unit.text,
                request = key in labelsBefore || key == earlyKey, hudContext = unit.prompt)
                ?.let { translated ->
                    // A symbol whose place is not known yet: the cover goes without it for now.
                    val placed = withIcons(translated, pngs)
                    CoverMatch("label:$key", placed ?: translated,
                        immediate = !(units.size == 1 && isNameLike(unit.text)), icons = if (placed == null) emptyList() else pngs,
                        iconsSteady = iconKey != null)
                })
        }
        if (match == null) return@map CoverObservation(unit, subtitleCoverWithoutWholeMatch(index, unit, memory, labelsBefore))
        CoverObservation(unit, match?.let {
            val text = (subtitleTextEvent(index, it.target, "none", it)["text"] as String).let { shown ->
                // The game's own name stays above a subtitle's cover ("EIVOR", SubtitleHeader): not a second time in it.
                // A menu's words are spoken by nobody ("LOCKED": not "Enzo: Kilitli.", Mafia's pack), unless a name is written.
                val named = !(screen && splitSpeakerLabel(unit.text).label == null)
                if (namesHidden(index) || !hudArea && sender != null || !named) withoutSpeakerNames(shown, unit.text, it.speaker)
                else shown }
            // The game's own buttons stay visible beside a prompt label.
            val unitIcons = if (unit.prompt) emptyList() else iconsInside(unit, icons)
            val key = "${it.gameId}:${it.entryId}:${it.segmentIndex ?: -1}"
            // The icon found once inside this pack line stays with it: a read that misses the
            // button ("Press • to use your phone") no longer drops it (iPad, 21 Dec 2026).
            // Only a line that names a button ("Press", "Hold"): an icon found once beside a line of dialogue
            // is no part of it.
            val found = unitIcons.map { icon -> icon.png }
            val prompt = !unit.prompt && namesAButton(it.source)
            val pngs = if (prompt) iconReads.steadyLineIcons(key, found) else found
            val placed = withIcons(text, pngs, memory, it.source)
            CoverMatch(
                key = key,
                text = placed ?: withoutButtonMarks(text),
                // A name alone at the top of a phone or notice area may be the sender
                // of a message read a frame later: it waits for a second frame.
                immediate = (it.matchType in CERTAIN_COVER_MATCHES || it.score >= CERTAIN_COVER_SCORE) &&
                    !(hud && units.size == 1 && isNameLike(unit.text)),
                icons = if (placed == null) emptyList() else pngs,
                line = it.source,
                iconsSteady = prompt,
            )
        })
    }
        // A "translation" that only repeats the English (a brand glued above the subtitle,
        // "UAPID", 30 Nov log) covers nothing: no cover for it.
        .map { observation ->
            val match = observation.match
            if (match != null && !screen && isUntranslatedEcho(observation.unit.text, match.text))
                observation.copy(match = null) else observation
        }
    val tracker = coverTracker(index)
    // A menu read misses a line now and then (a misread, the map dragged): its
    // covers stay longer, so they do not blink; they all go when the menu closes.
    if (screen) {
        tracker.onPage = screenMenuHolds(elapsedRealtime())
        tracker.missMillis = if (tracker.onPage) SCREEN_MENU_MISS_MILLIS else SCREEN_MISS_MILLIS
        // A still page's label that went and came back: the area waits longer before the next goes (CouchSubs' idea).
        tracker.reboundPatience = true
    }
    // A phone swaying in the hand is missed a frame or two: its bubbles stay (CouchSubs keeps them too),
    // and still go about a second after the phone is put away.
    if (index >= 0 && index == phoneIndex) {
        // A phone put away leaves none of its text in two reads: its bubbles do not hang in the air for longer.
        tracker.missMillis = if (phone.emptyReads >= PHONE_GONE_READS) PHONE_GONE_MILLIS else PHONE_MISS_MILLIS
        // Another screen (the message list after a chat) or a scroll: the old bubbles go at once.
        tracker.dropCovered = true
    }
    val changed = tracker.observe(observations, elapsedRealtime(), traces, fresh = fresh || !screen)
    // Coloured words settled, or their phrase's translation arrived, after the covers went up: paint them now.
    val accentsChanged = speakerColours.accentsChanged(index, accentSignature(tracker.current()))
    when {
        changed != null -> emitCovers(index, changed)
        // The same bubbles, but reads agreed one of them is on the other side: redraw it.
        index >= 0 && index == phoneIndex && phone.votePhoneSides(tracker.current()) -> emitCovers(index, tracker.current())
        index >= 0 && index == phoneIndex && phone.phoneColoursChanged(tracker.current(), elapsedRealtime()) ->
            emitCovers(index, tracker.current())
        // A speaker's colour settled after the line was put up: paint it now.
        (coverColoursOutdated(index) || accentsChanged) && tracker.current().isNotEmpty() ->
            emitCovers(index, tracker.current())
        !screen && index > 0 && index != phoneIndex && areaColoursDue(index, tracker.current()) -> emitCovers(index, tracker.current())
        // The map was dragged and stands still again: the covers over it take the colours that are behind them now.
        screen && screenColoursDue(tracker.current()) -> emitCovers(index, tracker.current())
    }
}

/**
 * The spans of [text] (a translation of [source]) in the colour the game gave
 * their English words ([AccentBook]), for receivers to paint. Off with the
 * speaker colours' option. A phrase's own translation is asked once its colour
 * settled; until it is cached only words the translation keeps (names) are found.
 */
fun CoverHost.accentColorSpans(source: String?, text: String): List<Map<String, Int>> {
    if (!speakerColours.speakerColorsEnabled) return emptyList()
    val runs = speakerColours.accents.runsFor(source)
    if (runs.isEmpty()) return emptyList()
    return accentSpans(text, runs) { phrase ->
        coverLabelTranslation(ACCENT_KEY_PREFIX + canonicalTranslationKey(phrase), phrase, request = true, hudContext = true)
    }
}

/** What the coloured words of [items] look like now ([NO_ACCENTS] without any): a change sends the covers again. */
fun CoverHost.accentSignature(items: List<CoverItem>): Int =
    if (!speakerColours.speakerColorsEnabled) NO_ACCENTS
    else items.mapNotNull { item -> accentColorSpans(item.source, item.text).takeIf { it.isNotEmpty() }?.let { item.id to it } }
        .hashCode()

/** [accentSignature] of covers without coloured words. */
val NO_ACCENTS = emptyList<Any>().hashCode()

/**
 * A subtitle box no single pack line matches. Several pack lines shown
 * together are joined sentence by sentence. Otherwise, when the area's own
 * translation came from the pack (it matched just one of the lines, so no
 * live text covers the box), the box is translated live on its own; its
 * speaker label stays as the game shows it.
 */
fun CoverHost.subtitleCoverWithoutWholeMatch(
    index: Int,
    unit: CoverUnit,
    memory: GameTranslationMemory?,
    labelsBefore: Set<String>,
): CoverMatch? {
    fun shown(text: String) = withoutButtonMarks(if (namesHidden(index)) withoutSpeakerNames(text, unit.text, null) else text)
    composeFromPack(memory, unit.text)
        ?.let { composed -> return CoverMatch("composed:${composed.key}", shown(composed.text), immediate = true) }
    // Only while the area shows a pack line: a box with no pack line at all is
    // already being translated by the area's own live path (no second request).
    if (coverTracker(index).hasLiveText() || !showsPackLine(index)) return null
    val line = spokenLine(unit.text)
    val key = canonicalTranslationKey(line.body)
    return coverLabelTranslation(key, line.body, request = key in labelsBefore, hudContext = false)
        ?.let { translated -> CoverMatch("live-box:$key", shown(line.withSpeaker(translated)), immediate = true) }
}

/** A pack line that starts with the sender's name, without it ("Donnie, az önce …" -> "Az önce …"). */
fun CoverHost.withoutSender(match: GameTranslationMatch, sender: String): GameTranslationMatch {
    val source = withoutLeadingName(match.source, sender, ROOT_LOCALE) ?: return match
    val locale = localeForTag(targetLanguageCode.substringBefore('-'))
    return match.copy(source = source, target = withoutLeadingName(match.target, sender, locale) ?: match.target)
}

/** [text]'s sentences each found in the pack with certainty, joined in order; or null. */
fun composeFromPack(memory: GameTranslationMemory?, text: String): ComposedCover? {
    if (memory == null) return null
    // Runs of several sentences are only probed exactly (a cheap hash lookup);
    // the slow fuzzy search is spent on one sentence at a time, so a message
    // of n sentences costs at most n fuzzy searches, not one per run.
    return composeFromSentences(text) { piece ->
        (memory.findExact(piece) ?: memory.takeIf { !SENTENCE_GAP.containsMatchIn(piece) }?.find(piece)?.takeIf {
            it.matchType in CERTAIN_COVER_MATCHES || it.score >= CERTAIN_COVER_SCORE
        })?.let { match -> match.target to "${match.gameId}:${match.entryId}:${match.segmentIndex ?: -1}" }
    }
}

/**
 * Labels are cached apart from subtitle lines: they are translated with a
 * HUD context, so "SELECT" alone becomes "SEÇ" rather than staying English.
 */
fun coverLabelKey(text: String) = COVER_LABEL_KEY_PREFIX + canonicalTranslationKey(text)

private val CERTAIN_COVER_MATCHES = setOf("exact", "spacing_exact", "full_row_fuzzy", "one_word_context")
private const val CERTAIN_COVER_SCORE = 0.985
/** One read's searches for new texts of the phone or a menu page ([updateCovers]). */
private const val SEARCH_MILLIS = 150L
const val EARLY_COVER_WORDS = 3
private const val JOIN_AREA_SCORE = 0.9
private val SENTENCE_GAP = Regex("""[.!?…]["'’”)]?\s+\S""")
/** Covers of the whole screen's area stay this long after their text was last read: in a menu… */
private const val SCREEN_MENU_MISS_MILLIS = 2_500L
/** …and outside one (a prompt or label read about every 0.7 s). */
private const val SCREEN_MISS_MILLIS = 1_500L
/** The GTA 6 phone's bubbles stay this long after their last read (4 reads a second). */
private const val PHONE_MISS_MILLIS = 1_300L
private const val PHONE_GONE_MILLIS = 300L
private const val PHONE_GONE_READS = 2
private const val COVER_LABEL_KEY_PREFIX = "hud-label:"
/** A coloured phrase's own translation is cached apart from labels and lines. */
private const val ACCENT_KEY_PREFIX = "accent:"

/** The button icons standing among [unit]'s words; [strict]: inside its box, not on a line above or below. */
private fun iconsInside(unit: CoverUnit, icons: List<ButtonIcon>, strict: Boolean = false): List<ButtonIcon> {
    val margin = if (strict) 0f else unit.lineHeight
    return icons.filter { icon ->
        icon.box.centerX in unit.box.left..unit.box.right && icon.box.centerY in (unit.box.top - margin)..(unit.box.bottom + margin)
    }
}

/** A tip's words of two letters or more, in lower case: the same tip however OCR read its button ("•", "o", "®"). */
fun hintKey(text: String): String =
    HINT_WORD.findAll(text.lowercase()).map { it.value }.filter { it.count(Char::isLetter) >= 2 }.joinToString(" ")

private val HINT_WORD = Regex("""[\p{L}\p{N}']+""")

/**
 * [text] (a translation) with the icons [pngs] put in, or null while a
 * symbol's place in it is not known yet (the cover then goes without icons
 * and takes them once placed, so a symbol never jumps). Button icons go as
 * [insertButtonIcons] puts them. A symbol drawn into a sentence ("An advanced
 * tracker [●] flashes…") goes where the pack's translation kept the space of
 * the game's symbol code ("Gelişmiş takip cihazı , tetiklenmek…": before a
 * mark, after a space), else after the translation of the words before it
 * ("advanced tracker" -> "gelişmiş takip cihazı"), else at the start.
 */
fun CoverHost.withIcons(
    text: String,
    pngs: List<String>,
    memory: GameTranslationMemory? = null,
    source: String? = null,
): String? {
    if (pngs.isEmpty()) return withoutButtonMarks(text)
    val anchors = pngs.map(InlineIcons::anchorOf)
    if (anchors.any { it == null }) return insertButtonIcons(text, pngs.size, targetIsTurkish())
    return placeSymbols(withoutButtonMarks(text), anchors.filterNotNull(), translate = { anchor ->
        coverLabelTranslation(ICON_ANCHOR_KEY_PREFIX + canonicalTranslationKey(anchor), anchor, request = true, hudContext = true)
    }, waited = InlineIcons::waited, packEnd = { anchor -> packPartEnd(memory, source, anchor) })
}

/**
 * Where the pack cut its line at a symbol (GTA 6: "This Zorrusso has an advanced tracker" | "installed. It
 * will…" as rows of their own beside the whole line): the translation of the part up to [anchor], which the
 * whole line's translation starts with ("Bu Zorrusso'da gelişmiş takip cihazı"). Null without such a row.
 */
private fun packPartEnd(memory: GameTranslationMemory?, source: String?, anchor: String): String? {
    if (memory == null || source == null) return null
    val at = source.indexOf(anchor, ignoreCase = true)
    if (at < 0) return null
    val part = source.substring(0, at + anchor.length)
    if (part.length >= source.trimEnd().length) return null
    return memory.findExact(part)?.target?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * [text] with one symbol per anchor put in, in order ([withIcons]); null while
 * one cannot be placed yet and [waited] says it may still wait for [translate].
 */
fun placeSymbols(
    text: String,
    anchors: List<String>,
    translate: (String) -> String?,
    waited: (String) -> Int,
    packEnd: (String) -> String? = { null },
): String? {
    var result = text
    var from = 0
    for (anchor in anchors) {
        // The pack's own row for the words up to the symbol: the symbol goes right after its translation.
        val part = packEnd(anchor)?.let { result.indexOf(it, from, ignoreCase = true).takeIf { at -> at >= 0 }?.plus(it.length) }
        if (part != null) {
            result = result.substring(0, part) + " $ICON_PLACEHOLDER" + result.substring(part)
            from = part + 2
            continue
        }
        // The space the game's symbol code left before a mark.
        val gap = SYMBOL_CODE_GAP.find(result, from)
        if (gap != null) {
            result = result.replaceRange(gap.range, " $ICON_PLACEHOLDER")
            from = gap.range.first + 2
            continue
        }
        val translated = translate(anchor)
        val span = accentSpans(result.substring(from), listOf(AccentRun(anchor, 0))) { translated }.firstOrNull()
        when {
            span != null -> {
                val at = from + span.getValue("end")
                result = result.substring(0, at) + " $ICON_PLACEHOLDER" + result.substring(at)
                from = at + 2
            }
            // Not placed yet: wait for the anchor's translation a little, then the start.
            waited(anchor) < MAX_ANCHOR_WAITS -> return null
            else -> {
                result = insertButtonIcons(result, 1, turkish = false)
                from = 2
            }
        }
    }
    return result
}

/** A space left before a mark by a removed symbol code ("cihazı , tetiklenmek"). */
private val SYMBOL_CODE_GAP = Regex("""(?<=\S)\s+(?=[,.;:!?…])""")
private const val ICON_ANCHOR_KEY_PREFIX = "icon-anchor:"
/** Covers sent without the symbol while its anchor's translation is on its way (about two seconds of reads). */
private const val MAX_ANCHOR_WAITS = 20
