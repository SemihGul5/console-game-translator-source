package com.abrebostudio.consolegametranslator

import kotlin.math.max

// SubtitleOcrController's covers as sent to the app, the whole screen's menu watch, a read's delivery and the GTA 6
// phone's cut, moved unchanged (3d-2, piece 10).

/**
 * The whole platform layer as the shared decisions see it (on Android SubtitleOcrController itself): the covers'
 * own state, and the read rate of the whole screen's area while a menu is up (timers stay on the platform).
 */
interface OcrHost : OcrReadHost {
    /** "Menülerde Türkçeyi yanına yaz". */
    val screenMenuBeside: Boolean
    /** "Telefonun yanında": the phone's chat beside it instead of over it. */
    val gtaPhoneBeside: Boolean
    /** Whether a game menu is up, from the whole screen's reads. */
    val screenMenu: MenuState
    var screenMenuLogged: Boolean
    /** Every word's box (frame) of the last whole-screen read: what a label written beside its English must not cover. */
    var screenWordBoxes: List<CoverBox>
    /** Each shown screen cover's game colours, kept while the cover stays. */
    val screenItemColours: MutableMap<Int, TextColours>
    /** When the map's covers take new colours from what lies behind them. */
    val screenColourHold: ScreenColourHold
    /** Per area: the speaker colours its covers were last sent with. */
    val coverColorVersions: MutableMap<Int, Int>
    fun removeCoverTracker(index: Int): SubtitleCoverTracker?
    /** The whole screen's last pixel look showed a menu's backdrop ([ScreenScan.menuBackdrop]). */
    val screenMenuBackdrop: Boolean get() = false
    /** …or the map page's panel ([ScreenScan.mapPanel]). */
    val screenMapPanel: ScreenMapPanel.Panel? get() = null
    /** A menu is read faster: the whole screen's area takes [ScreenText.MENU_SETTINGS] while [active]. */
    fun applyScreenMenuSettings(regionIndex: Int, active: Boolean)

    override fun screenColoursDue(items: List<CoverItem>): Boolean = isMapCovers(items) &&
        screenColourHold.update(screenItemColours, measuredColours(items), elapsedRealtime(), crampedCovers(items))

    override fun areaColoursDue(index: Int, items: List<CoverItem>): Boolean =
        if (gameColoursIn(index)) areaColours[index]?.changed(items, elapsedRealtime()) == true
        // Switched off while its covers are up: back to the area's own look.
        else areaColours.remove(index)?.clear() == true

    override fun emitCovers(index: Int, items: List<CoverItem>) {
        coverColorVersions[index] = speakerColours.speakerColors.version
        if (index >= 0 && index == phoneIndex) {
            emitPhoneCovers(items)
            return
        }
        // The whole screen's covers reach receivers as style area ScreenText.AREA.
        val wire = if (index >= 0 && index == screenIndex) ScreenText.AREA else index
        // "Menülerde Türkçeyi yanına yaz": one-line menu labels go next to their English where there is room.
        var colours = if (wire == ScreenText.AREA) screenCoverColours(items)
            else if (gameColoursIn(index)) areaColours[index]?.settle(items, elapsedRealtime()) ?: emptyMap() else emptyMap()
        val shown = if (wire == ScreenText.AREA && screenMenuBeside && items.isNotEmpty() &&
            screenMenuHolds(elapsedRealtime())) {
            val labels = items.filter { it.box.height <= it.lineHeight * BESIDE_MAX_LINES }
            val beside = MenuLayout.beside(labels.map { it.id to it.box }, screenWordBoxes)
            items.map { item -> beside[item.id]?.let { box -> item.copy(box = box, fit = true) } ?: item }
        } else if (wire == ScreenText.AREA) ScreenLabelGroups.evened(items, colours, screenWordBoxes)
            .let { (evened, looks) -> evened.also { colours = looks } }
        else items
        if (ocrLog.enabled) ocrLog.info("SUBTITLE_COVERS area=${index + 1} items=${shown.size} " +
            shown.joinToString(" | ") { "#${it.id} top=${formatFixed(it.box.top, 3)} " +
                (if (wire == ScreenText.AREA) "x=${formatFixed(it.box.left, 3)}-${formatFixed(it.box.right, 3)} " +
                    // A label written clearly smaller than its box, and the room it knew of.
                    ScreenLabelRoom.writtenShare(it).let { share -> if (share >= 0.85f) "" else "small=${formatFixed(share, 2)} " +
                        "room=${colours[it.id]?.free?.let { room -> formatFixed(room.right, 3) } ?: "-"} " } else "") +
                logText(it.text.trimEnd('\u00A0')) })
        sendEvent(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to wire,
            "items" to shown.map { item ->
                mapOf(
                    // Ids are counted per area; receivers keep one list for all areas.
                    "id" to wire * COVER_ID_STRIDE + item.id,
                    "text" to item.text,
                    "left" to item.box.left.toDouble(),
                    "top" to item.box.top.toDouble(),
                    "width" to item.box.width.toDouble(),
                    "height" to item.box.height.toDouble(),
                    "lineHeight" to item.lineHeight.toDouble(),
                    "area" to wire,
                ) + (if (item.icons.isEmpty()) emptyMap() else mapOf("icons" to item.icons)) +
                    // Which button each icon is, when recognised: drawn sharp by receivers that know it.
                    (iconGlyphs(item.icons)?.let { mapOf("iconGlyphs" to it) } ?: emptyMap()) +
                    // Speaker names and coloured words (AccentBook) in the game's colours.
                    mergeColorSpans(speakerColorSpans(item.text, speakerColours::speakerColorFor),
                        accentColorSpans(item.source, item.text)).let { spans ->
                        if (spans.isEmpty()) emptyMap() else mapOf("speakerColors" to spans) } +
                    // A HUD area's covers (a phone message, a prompt) keep the size of
                    // the English they replace; subtitles use the subtitle font.
                    (if (item.fit || hudCoverArea(index)) mapOf("fit" to true) else emptyMap()) +
                    // The game's own colours (TV app 1.0.9 draws them; older ones keep the area's look).
                    (colours[item.id]?.let { colour ->
                        mapOf("background" to (OPAQUE or colour.background), "textColor" to (OPAQUE or colour.text))
                    } ?: emptyMap())
            },
        ))
    }

    override fun noteDialogue(now: Long) {
        if (!screenMenu.mapUp && screenMenu.dialogue(now) && ocrLog.enabled)
            ocrLog.info("SCREEN_MENU area=${screenIndex + 1} ended by=dialogue")
    }

    /**
     * Whether a game menu is up, from the interface words of this whole-screen
     * read ([menuCommandHits]); also keeps every word's place for labels written
     * beside their English. While a menu is up the screen is read faster; when
     * it goes, its covers go at once.
     */
    override fun observeScreenMenu(
        regionIndex: Int,
        blocks: List<OcrTextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        now: Long,
        still: Boolean,
    ): Boolean {
        screenWordBoxes = blocks.flatMap { it.lines }.flatMap { it.elements }
            .mapNotNull { element -> element.boundingBox?.let { frameBox(it, width, height, region) } }
        // A menu whose page is still in place stays up even when this read missed its interface words.
        if (still && screenTextOptions.menu) screenMenu.hold(now)
        val active = if (screenTextOptions.menu) {
            val lines = blocks.flatMap { block -> block.lines.map { it.text } }
            // While the GTA 6 phone is up its buttons are no menu's: a menu stops the phone's own reads.
            val phoneUp = phoneIndex >= 0 && phone.phoneScreen != null && now - phone.phoneScreenAt <= GtaPhone.SHIELD_MILLIS
            val words = menuCommandHits(if (phoneUp) lines.filter { uiCommandKey(it) != "scroll" } else lines)
            // A menu without the known words (Elden Ring's equipment page): its layout over a blurred or dimmed scene.
            val layout = words < MenuText.MIN_HITS && screenMenuBackdrop && !phoneUp && (menuLayoutHits(lines) ||
                menuPlacedHits(blocks.flatMap { it.lines }.mapNotNull { line ->
                    line.boundingBox?.let { line.text to frameBox(it, width, height, region) } }))
            // The map page: its panel, and a list read in it once; from then on the panel alone.
            val map = !phoneUp && screenMapPanel?.let { panel -> screenMenu.mapUp || ScreenMapPanel.listIn(panel,
                blocks.flatMap { it.lines }.mapNotNull { line -> line.boundingBox?.let { frameBox(it, width, height, region) } }) } == true
            if ((layout || map && words < MenuText.MIN_HITS) && !screenMenuLogged && ocrLog.enabled)
                ocrLog.info("SCREEN_MENU area=${regionIndex + 1} by=${if (map) "map" else "layout"}")
            screenMenu.observeMap(map, words, still)
            screenMenu.observe(if (layout || map) max(words, MenuText.MIN_HITS) else words, now)
        } else {
            screenMenu.clear()
            false
        }
        val ended = screenMenu.ended(now)
        if (active != screenMenuLogged) {
            screenMenuLogged = active
            if (ocrLog.enabled) ocrLog.info("SCREEN_MENU area=${regionIndex + 1} active=$active")
            applyScreenMenuSettings(regionIndex, active)
        }
        if (ended) {
            coverLabelsSeen.remove(regionIndex)
            removeCoverTracker(regionIndex)?.reset()?.let { emitCovers(regionIndex, it) }
        }
        return active
    }
}

/**
 * The game's colours of the screen's covers: measured this read where a cover's English was read, else kept from
 * before. A measurement close to the colours a cover already has ([sameColours]: video noise, the map shimmering
 * behind a panel) keeps them, so a cover's colour does not flicker; a clear change (a row highlighted) is taken.
 * On the map, which moves behind its covers, only once it stands still again ([ScreenColourHold]).
 */
fun OcrHost.screenCoverColours(items: List<CoverItem>): Map<Int, TextColours> {
    val measured = measuredColours(items)
    screenItemColours.keys.retainAll(items.mapTo(HashSet()) { it.id })
    for (item in items) moveLook(item, measured[item.id])
    if (isMapCovers(items)) screenColourHold.update(screenItemColours, measured, elapsedRealtime(), crampedCovers(items))
    else {
        screenColourHold.clear()
        for (item in items) {
            val now = measured[item.id] ?: continue
            val kept = screenItemColours[item.id]
            // Another panel, or another free room beside the label (its row changed): video noise moves neither.
            if (kept == null || !sameColours(kept, now) || !sameRoom(kept.free, now.free, item.lineHeight))
                screenItemColours[item.id] = now
        }
    }
    return HashMap(screenItemColours)
}

/**
 * A cover keeps its number while its place shows another text (another card opened, another row chosen): the kept look
 * is then that of the text before. On another row the new measurement counts at once; on the same row the colour stays
 * for the holds below and only the room beside the text is taken anew. Without a measurement there is no room to use.
 */
private fun OcrHost.moveLook(item: CoverItem, now: TextColours?) {
    val kept = screenItemColours[item.id] ?: return
    if (kept.measuredAt(item.box, item.lineHeight)) return
    val current = now?.takeIf { it.measuredAt(item.box, item.lineHeight) }
    if (current != null && !kept.onRowOf(item.box, item.lineHeight)) screenItemColours[item.id] = current
    else {
        kept.free = current?.free
        if (current != null) kept.place = current.place
    }
}

private fun OcrHost.crampedCovers(items: List<CoverItem>): Set<Int> = items.filter { item ->
    item.box.height < item.lineHeight * 1.5f && screenItemColours[item.id]?.free?.let { !ScreenLabelRoom.fits(item, it) } == true
}.mapTo(HashSet()) { it.id }

/** What the last read measured where each cover's English was read, by cover id. */
private fun OcrHost.measuredColours(items: List<CoverItem>): Map<Int, TextColours> {
    val measured = screenUnitColours
    return items.mapNotNull { item ->
        measured.maxByOrNull { overlapShare(it.first, item.box) }
            ?.takeIf { overlapShare(it.first, item.box) >= 0.5f }?.let { item.id to it.second }
    }.toMap()
}

/** The covers of the game's map: one of its buttons is among them. */
private fun isMapCovers(items: List<CoverItem>) = items.any { item -> item.readings().any(::isMapCommand) }

/**
 * The phone's covers: each bubble in the colour the game gives it ([GtaPhoneReads.colours]), else in the
 * style of its side (area 10 for the other side, 11 for the player), over its English or, with "Telefonun
 * yanında", as a chat left of the phone; there a note is faded, centred text
 * (style area 12; the phone app leaves it out for TV apps before 1.0.9).
 * Over the phone a note keeps the other side's look: its English must be hidden.
 * Receivers keep them under area 10.
 */
fun OcrHost.emitPhoneCovers(items: List<CoverItem>) {
    phone.votePhoneSides(items)
    val beside = gtaPhoneBeside
    // The chat beside the phone keeps the bubbles' style.
    phone.ownColours = !beside
    val colours = if (beside) emptyMap() else phone.colours.settle(items, elapsedRealtime())
    val bubbles = items.map { item ->
        val note = beside && item.id in phone.phoneNotes
        PhoneBubble(item.id, item.text, item.box, item.lineHeight, !note && phone.phoneKinds[item.id]?.outgoing == true,
            item.icons, note = note)
    }
    val placed = if (gtaPhoneBeside && bubbles.isNotEmpty()) {
        // The chat stays above the subtitle line (OCR 1, a strip at the bottom).
        val subtitleTop = regions.firstOrNull()?.takeIf { isSubtitleShapedRegion(it) }?.get(1)
        val maxBottom = subtitleTop?.let { it - 0.01f } ?: GtaPhoneLayout.DEFAULT_MAX_BOTTOM
        val screen = phone.phoneScreen
        // A phone in the left hand: the chat goes right of it.
        if (screen != null && screen.centerX < 0.5f) {
            val textRight = maxOf(screen.right, bubbles.maxOf { it.box.right })
            GtaPhoneLayout.besideRight(bubbles, textRight + PHONE_BEZEL, maxBottom)
        } else {
            val textLeft = minOf(screen?.left ?: 1f, bubbles.minOf { it.box.left })
            GtaPhoneLayout.beside(bubbles, textLeft - PHONE_BEZEL, maxBottom)
        }
    } else GtaPhoneLayout.over(phone.evenBubbles(bubbles), phone.steadyScreen())
    if (ocrLog.enabled) ocrLog.info("GTA_PHONE_COVERS beside=$gtaPhoneBeside items=${placed.size} " +
        placed.joinToString(" | ") { "#${it.bubble.id} ${if (it.bubble.note) "note" else if (it.bubble.outgoing) "out" else "in"} " +
            "top=${formatFixed(it.box.top, 3)} size=${formatFixed(it.box.width, 3)}x${formatFixed(it.box.height, 3)} " +
            "line=${formatFixed(it.bubble.lineHeight, 4)} " +
            (colours[it.bubble.id]?.let { look -> "colours=${look.background.toString(16)}/${look.text.toString(16)} " } ?: "") +
            logText(it.bubble.text) })
    sendEvent(mapOf(
        "type" to "subtitleCovers",
        "regionIndex" to GtaPhone.AREA_INCOMING,
        "items" to placed.map { placedBubble ->
            val bubble = placedBubble.bubble
            val box = placedBubble.box
            mapOf(
                "id" to GtaPhone.AREA_INCOMING * COVER_ID_STRIDE + bubble.id,
                "text" to bubble.text,
                "left" to box.left.toDouble(),
                "top" to box.top.toDouble(),
                "width" to box.width.toDouble(),
                "height" to box.height.toDouble(),
                "lineHeight" to bubble.lineHeight.toDouble(),
                "area" to when {
                    bubble.note -> GtaPhone.AREA_NOTE
                    bubble.outgoing -> GtaPhone.AREA_OUTGOING
                    else -> GtaPhone.AREA_INCOMING
                },
                "fit" to true,
            ) + (if (bubble.icons.isEmpty()) emptyMap() else mapOf("icons" to bubble.icons)) +
                (iconGlyphs(bubble.icons)?.let { mapOf("iconGlyphs" to it) } ?: emptyMap()) +
                (colours[bubble.id]?.let { colour ->
                    mapOf("background" to (OPAQUE or colour.background), "textColor" to (OPAQUE or colour.text))
                } ?: emptyMap())
        },
    ))
}

/**
 * A read's result reaches the line and the covers (the tail of SubtitleOcrController's finish): its icons are kept,
 * a user's area takes it as its subtitle line, and the cover units are covered.
 */
/** [reused]: the read is the last OCR result used again for the same frame (no new evidence). */
fun OcrHost.deliverRead(regionIndex: Int, current: EvaluatedRead, selected: SubtitleOcrRead, reused: Boolean = false) {
    val text = selected.text
    val confidence = selected.confidence
    iconReads.rememberIcons(regionIndex, text, current.icons)
    if (current.selected.text != text) iconReads.rememberIcons(regionIndex, current.selected.text, current.icons)
    // The phone's area only draws covers: no subtitle line, no dubbing.
    // Nor does the whole screen's area.
    if (regionIndex != phoneIndex && regionIndex != screenIndex)
        onRecognized(regionIndex, text, confidence, selected.memoryMatch)
    // The normal path above runs unchanged; covers only add placement.
    current.coverUnits?.let { units ->
        updateCovers(regionIndex, units, current.memory, current.icons, selected.memoryMatch, current.coverSender,
            current.coverTraces, fresh = !reused)
    }
}

/** Where the GTA 6 phone's area is cut: around the phone seen a moment ago, else where its pixels show it, else the right hand. */
fun phoneCutRegion(seen: CoverBox?, found: FloatArray?, capture: FloatArray): FloatArray = when {
    seen != null -> GtaPhone.around(seen.left, seen.right, capture)
    found != null -> found
    else -> GtaPhone.REGION
}

/** The cut-out [region] as a share of the copied area [capture]. */
fun phoneCutShare(region: FloatArray, capture: FloatArray): FloatArray = floatArrayOf(
    ((region[0] - capture[0]) / capture[2]).coerceIn(0f, 1f), ((region[1] - capture[1]) / capture[3]).coerceIn(0f, 1f),
    (region[2] / capture[2]).coerceIn(0f, 1f), (region[3] / capture[3]).coerceIn(0f, 1f),
)

const val COVER_ID_STRIDE = 1_000_000
/** Alpha byte of the game's colours sent with a screen cover. */
private const val OPAQUE = 0xFF000000.toInt()
/** A menu cover this many English lines tall or less may go beside its English. */
private const val BESIDE_MAX_LINES = 1.6f
/** From the phone's leftmost text to its left edge (bubble padding and bezel). */
private const val PHONE_BEZEL = 0.03f

/** Two colour pairs no more than [COLOUR_SLACK] apart in every channel (CouchSubs' idea: a steady look per item). */
fun sameColours(a: TextColours, b: TextColours): Boolean = nearColour(a.background, b.background) && nearColour(a.text, b.text)

private fun nearColour(a: Int, b: Int): Boolean = (0..16 step 8).all { shift ->
    kotlin.math.abs(((a shr shift) and 0xff) - ((b shr shift) and 0xff)) <= COLOUR_SLACK
}

/** The free room beside a label ends within a line's height of where it did. */
private fun sameRoom(a: FreeRoom?, b: FreeRoom?, lineHeight: Float): Boolean =
    if (a == null || b == null) a == b
    else kotlin.math.abs(a.left - b.left) <= lineHeight && kotlin.math.abs(a.right - b.right) <= lineHeight

/** Per channel (0-255). */
private const val COLOUR_SLACK = 40
