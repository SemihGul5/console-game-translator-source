package com.abrebostudio.consolegametranslator

// SubtitleOcrController's evaluation of one OCR result, moved unchanged (3d-2, piece 9): every decision step of a
// read, in order. The platform layer reads the image, runs the recognizer and the recovery attempts, and calls this.

/**
 * What a read's evaluation asks of the platform layer (on Android SubtitleOcrController itself): the per-area memories
 * of the decision steps, the game pack in use and the whole screen's menu watch.
 */
interface OcrReadHost : SubtitleLineHost {
    val sceneWordMemories: MutableMap<Int, SceneWordMemory>
    val sceneMotion: MutableMap<Int, SceneMotionTracker>
    /** Frame heights of certain subtitles this session; short lines there are not signs. */
    val subtitleBand: SubtitleBand
    val hudSettle: MutableMap<Int, HudSettleTracker>
    /** Per HUD area: the block texts whose panel measurement was logged last. */
    val hudPanelLogged: MutableMap<Int, MutableSet<String>>
    /** The last read per area that the pack had, for rereads that only OCR spoiled. */
    val lastPackReads: MutableMap<Int, PackRead>
    val screenTextOptions: ScreenTextOptions
    /** The game's colours of this read's screen units, by box (frame). */
    var screenUnitColours: List<Pair<CoverBox, TextColours>>
    /** Per user area with [OcrRegionSettings.gameColours]: its covers' colours. */
    val areaColours: MutableMap<Int, SteadyCoverColours>
    /** Whether area [index] (not the subtitles', the phone's or the screen's) draws its covers in the game's colours. */
    fun gameColoursIn(index: Int): Boolean = index > 0 && index != phoneIndex && index != screenIndex &&
        regionSettings.getOrNull(index)?.let { it.gameColours && it.coverEnglish } == true
    /** [screenMenuHolds] as a function value, made once. */
    val screenMenuHoldsAt: (Long) -> Boolean
    /** A game is selected or a pack is loaded; read only when needed. */
    val hasGameCheck: () -> Boolean
    /** The selected pack when its languages are the app's, else null. */
    fun matchingGameMemory(): GameTranslationMemory?
    /**
     * The whole screen's read: whether a game menu is up (it may change the area's read rate and take its covers
     * down). [still]: the shown covers' places look as when their text was read (the page has not changed).
     */
    fun observeScreenMenu(regionIndex: Int, blocks: List<OcrTextBlock>, width: Int, height: Int, region: FloatArray,
        now: Long, still: Boolean = false): Boolean
    /** The subtitle area shows a spoken line while a menu is thought to be up ([isSpokenLine]). */
    fun noteDialogue(now: Long) {}
}

/** One OCR result's evaluation: the text chosen and its pack line, the cover units, icons and the sender's name. */
data class EvaluatedRead(
    val result: OcrText,
    val rawText: String,
    val rawConfidence: Float,
    val selected: SubtitleOcrRead,
    val memory: GameTranslationMemory?,
    val lookupMillis: Long,
    val coverUnits: List<CoverUnit>? = null,
    val icons: List<ButtonIcon> = emptyList(),
    val coverSender: String? = null,
    /** The whole screen's area: the traces of its shown covers and of the boxes read ([CoverTrace]). */
    val coverTraces: CoverTraces? = null,
) {
    fun recoveryRead() = OcrRecoveryPolicy.Read(rawText, rawConfidence, selected.text, selected.confidence)
}

fun OcrReadHost.evaluateRead(
    result: OcrText,
    pixels: OcrPixels,
    regionIndex: Int,
    cropRegion: FloatArray?,
    debugOnly: Boolean,
    ocrStartedAt: Long,
    preprocessingMode: Int,
    dialogueFilter: Boolean,
): EvaluatedRead {
    // In-world text (licence plates, signs, shirts, posters) is not a subtitle
    // even inside the subtitle area: it never reaches JSON lookup or translation.
    val region = cropRegion ?: regions.getOrNull(regionIndex)
    // Only a wide, centred area holds subtitles; a phone or mission area
    // keeps its short UI lines (plates and tilted text are dropped everywhere).
    val phoneArea = regionIndex == phoneIndex && regionIndex >= 0
    // The whole screen's area is wide and centred but holds no subtitles.
    val screenArea = regionIndex == screenIndex && regionIndex >= 0
    val subtitleRegion = !screenArea && !phoneArea && (region?.let(::isSubtitleShapedRegion) ?: true)
    // World text seen moments ago: a straight piece of a tilted sign
    // ("SUIT") and blocks that move with the camera are not subtitles.
    val now = elapsedRealtime()
    val sceneWords = if (debugOnly) null else sceneWordMemories.getOrPut(regionIndex) { SceneWordMemory() }
    val motion = if (debugOnly) null else sceneMotion.getOrPut(regionIndex) { SceneMotionTracker() }
    // The whole screen's covers: how their places look now, before anything is decided from the read.
    val screenTracker = if (screenArea && !debugOnly && region != null) existingCoverTracker(regionIndex) else null
    val shownTraces = screenTracker?.current()?.takeIf { it.isNotEmpty() }
        ?.let { items -> CoverTraces.measure(items.map { it.box }, pixels, region!!) }
    // Most covers' text still in place: the page has not changed, whatever this read missed.
    val pageStill = screenTracker != null && shownTraces != null && (screenTracker.stillShare(shownTraces) ?: 0f) >= STILL_PAGE_SHARE
    val sceneKept = withoutSceneText(result, pixels.width, pixels.height, region, regionIndex, phoneArea, screenArea,
        subtitleRegion, debugOnly, subtitleBand, sceneWords, motion, ocrStartedAt, now, screenMenuHoldsAt, ocrLog)
    // A HUD area translates text the pack does not know only with some
    // evidence that it is the game's interface, not a sign behind it.
    // OCR 1 is the dialogue area whatever its shape: never delayed here.
    // Text on the GTA 6 phone's screen belongs to the phone's own area:
    // other areas (the subtitle strip, a phone or notice area of the
    // user's) leave it out while the phone is up.
    val shielded = (if (debugOnly || phoneArea || region == null) sceneKept
        else withoutPhoneText(regionIndex, sceneKept, pixels.width, pixels.height, region, now, phone.phoneScreen, phone.phoneScreenAt, phoneIndex, ocrLog))
        .let { blocks ->
            // The subtitle strip leaves text standing wholly inside one of the
            // user's notice areas to that area (ownedByOtherArea).
            // The whole screen's area leaves every user area's text to it.
            // While a menu is up it takes the user's areas' text too.
            if (screenArea && !debugOnly && region != null) {
                if (observeScreenMenu(regionIndex, blocks, pixels.width, pixels.height, region, now, still = pageStill))
                    splitShownHints(blocks, shownHints(), pixels.width, pixels.height, region).second
                else withoutUserAreasText(regionIndex, blocks, pixels.width, pixels.height, region, regions, phoneIndex, ocrLog)
            }
            else if (debugOnly || phoneArea || region == null || !(subtitleRegion || regionIndex == 0)) blocks
            else withoutOtherAreasText(regionIndex, blocks, pixels.width, pixels.height, region, regions, phoneIndex, screenIndex, ocrLog)
                .let { if (regionIndex == 0) withoutCutWords(regionIndex, it, pixels.width, region, ocrLog) else it }
        }
    if (!debugOnly && regionIndex == 0 && region != null && screenMenuHolds(now) &&
        isSpokenLine(shielded.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { line.text to frameBox(it, pixels.width, pixels.height, region) } })) noteDialogue(now)
    val textBlocks = when {
        // A game menu is up: the screen's area translates it; no subtitle, phone or notice reads.
        // Only a control hint the subtitle area showed before stays with it ([splitShownHints]).
        !debugOnly && !screenArea && screenMenuHolds(now) -> {
            val hints = if (regionIndex == 0 && region != null)
                splitShownHints(shielded, shownHints(), pixels.width, pixels.height, region).first else emptyList()
            if (hints.isEmpty() && shielded.isNotEmpty() && ocrLog.enabled) ocrLog.info(
                "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=menu blocks=${shielded.size}")
            hints
        }
        phoneArea && !debugOnly && region != null -> phone.phoneBlocks(regionIndex, shielded, pixels, region, now,
            matchingGameMemory(), hudSettle.getOrPut(regionIndex) { HudSettleTracker() },
            hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }, ocrLog)
        screenArea && !debugOnly && region != null -> screenBlocks(regionIndex, shielded, pixels, region, now,
            screenTextOptions, screenMenuHolds(now), matchingGameMemory(), hudSettle.getOrPut(regionIndex) { HudSettleTracker() },
            hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }, ocrLog)
        debugOnly || subtitleRegion || regionIndex == 0 || region == null -> shielded
        else -> hudEvidence(regionIndex, shielded, pixels, region, now, matchingGameMemory(),
            hudSettle.getOrPut(regionIndex) { HudSettleTracker() }, hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }, ocrLog)
    }
    // A subtitle strip: counters ("1,320") out, a speaker's name on its own line above the line kept apart
    // (SubtitleHeader): it stays as the game shows it and only helps find the pack line.
    val headed = if (!debugOnly && region != null && !screenArea && !phoneArea && (subtitleRegion || regionIndex == 0))
        subtitleHeadedRead(textBlocks, pixels.width, pixels.height, region).let { read ->
            // Over the English the game's own name stays above the cover; elsewhere the subtitle needs it.
            if (coverEnabled(regionIndex)) read else withNameInLine(read, textBlocks) } else null
    val readBlocks = headed?.blocks ?: textBlocks
    // Over-the-English mode: the kept lines, split into one subtitle per
    // speaker; a row of button prompts into one label per button.
    var coverSender: String? = headed?.speaker
    val coverUnits = if (screenArea && !debugOnly && region != null && coverEnabled(regionIndex)) {
        screenCoverUnits(textBlocks, pixels.width, pixels.height, region, matchingGameMemory(), menu = screenMenuHolds(now),
            context = shielded)
    } else if (phoneArea && !debugOnly && region != null && coverEnabled(regionIndex)) {
        // A sender's name over a phone message still helps find its pack line ("Donnie, good work…").
        coverSender = phoneCoverSender(shielded, pixels.width, pixels.height, region)
        phone.phoneCoverUnits(regionIndex, textBlocks, pixels.width, pixels.height, region, now,
            hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }, ocrLog)
    } else if (!debugOnly && region != null && coverEnabled(regionIndex)) {
        val area = if (headed != null) areaCoverUnits(readBlocks, readBlocks, pixels.width, pixels.height, region, subtitleRegion)
            else areaCoverUnits(textBlocks, shielded, pixels.width, pixels.height, region, subtitleRegion)
        coverSender = area.sender ?: headed?.speaker
        area.units
    } else null
    // The screen's covers take the game's own colours where the English stands on a panel.
    if (screenArea && coverUnits != null && region != null && !pixels.isRecycled) {
        screenUnitColours = coverUnits.mapNotNull { unit ->
            screenColoursOf(unit.box, pixels, region, menu = screenMenuHolds(now))?.let { unit.box to it }
        }
    }
    // So do the covers over the phone's messages.
    if (phoneArea && coverUnits != null && region != null && !pixels.isRecycled) {
        phone.colours.measured = phone.withOneInk(coverUnits.mapNotNull { unit ->
            phone.replyLook(unit.box, screenColoursOf(unit.box, pixels, region) ?: phone.groundLook(unit.box))?.let { unit.box to it } })
    }
    // And, where the user wants it, an own area's covers ("Arka plan oyunun renginde").
    if (!screenArea && !phoneArea && region != null && !pixels.isRecycled && coverUnits != null && gameColoursIn(regionIndex))
        areaColours.getOrPut(regionIndex) { SteadyCoverColours() }.measured = coverUnits.mapNotNull { unit ->
            screenColoursOf(unit.box, pixels, region, menu = true)?.let { unit.box to it }
        }
    // Controller button icons between the kept words ("Hold [L3] to …").
    // A HUD area's and the screen's tips may draw a symbol into a sentence too; the subtitle strip not. A phone's messages hold no
    // button: "Hold tight ok" was taken for a button hint and got a picture of one (23 Dec log).
    val icons = if (!debugOnly && region != null && !phoneArea)
        findButtonIcons(readBlocks, pixels, region, prose = screenArea || (!subtitleRegion && regionIndex != 0)) else emptyList()
    val lines = readingOrderLines(readBlocks)
    val rawText = ocrRawText(lines)
    val rawConfidenceValues = ocrConfidenceValues(lines)
    val rawConfidence = averageOcrConfidence(rawConfidenceValues)
    val lookupStartedAt = elapsedRealtime()
    val memory = if (debugOnly) null else matchingGameMemory()
    val selected = chooseOcrRead(readBlocks, pixels.width, pixels.height, rawText, rawConfidence,
        rawConfidenceValues, memory, coverSender, regionIndex, screenArea, debugOnly, dialogueFilter,
        sourceLanguageCode, hasGameCheck, lastPackReads, now, phoneArea)
    // Speaker names keep the game's colour on the translation; a pack's own
    // name for the speaker (when it differs from the read) gets it too.
    // Only while the user has the option on; off, no frame is sampled.
    if (!debugOnly && speakerColours.speakerColorsEnabled && preprocessingMode == 0) {
        speakerColours.recordSpeakerColours(regionIndex, lines, pixels, selected.memoryMatch?.speaker, ocrLog)
        // Coloured words in a white line ("Stop the rival paparazzo." in red) keep their colour too;
        // the phone's bubbles are coloured as a whole.
        if (!phoneArea) speakerColours.recordAccents(regionIndex, lines, pixels, ocrLog)
    }
    // A tilted phone line's upright box is much taller than its letters (10°: 2-3 times):
    // the translation's size comes from the line's own height (its corners), not from that box.
    val sizedUnits = if (phoneArea && coverUnits != null && region != null)
        withTrueLineHeights(coverUnits, textBlocks, pixels.width, pixels.height, region) else coverUnits
    val coverTraces = if (screenArea && coverUnits != null && region != null && !pixels.isRecycled)
        CoverTraces.measure(coverUnits.map { it.box } + screenTracker?.current().orEmpty().map { it.box }, pixels, region)
    else null
    return EvaluatedRead(result, rawText, rawConfidence, selected, memory,
        elapsedRealtime() - lookupStartedAt, sizedUnits, icons, coverSender, coverTraces)
}

/** The control hints ("Press [up] to use your phone") among the subtitle area's covers. */
private fun OcrReadHost.shownHints(): List<CoverItem> =
    // Without a subtitle area the first one is the whole screen's or the phone's: its own covers are not another's.
    if (screenIndex == 0 || phoneIndex == 0 || !coverEnabled(0)) emptyList() else existingCoverTracker(0)?.current().orEmpty().filter { !it.fit && it.source?.let(::namesAButton) == true }

/** This share of the screen's covers still in place: the page is the same (a menu stays up). */
private const val STILL_PAGE_SHARE = 0.5f
