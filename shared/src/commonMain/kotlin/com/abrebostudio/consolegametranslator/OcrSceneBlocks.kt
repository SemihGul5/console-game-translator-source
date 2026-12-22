package com.abrebostudio.consolegametranslator

import kotlin.math.roundToInt

// SubtitleOcrController's scene-text and area-ownership steps, moved unchanged (3d-2, piece 3).

/** Debug diagnostics of the OCR decisions: on Android `BuildConfig.DEBUG` and `Log.i("GameTranslateOCR", …)`. */
interface OcrLog {
    val enabled: Boolean
    fun info(message: String)
    /** A debug-level line (Android: `Log.d`). */
    fun debug(message: String) {}
}

/**
 * evaluate()'s first step (SubtitleOcrController): in-world text (licence plates, signs, shirts, posters) is not a
 * subtitle even inside the subtitle area: it never reaches JSON lookup or translation. Learns this frame's certain
 * subtitle heights into [subtitleBand] and the rejected signs' words into [sceneWords].
 */
fun withoutSceneText(
    result: OcrText,
    width: Int,
    height: Int,
    region: FloatArray?,
    regionIndex: Int,
    phoneArea: Boolean,
    screenArea: Boolean,
    subtitleRegion: Boolean,
    debugOnly: Boolean,
    subtitleBand: SubtitleBand,
    sceneWords: SceneWordMemory?,
    motion: SceneMotionTracker?,
    ocrStartedAt: Long,
    now: Long,
    screenMenuHolds: (Long) -> Boolean,
    log: OcrLog,
): List<OcrTextBlock> {
    val sceneBlocks = result.textBlocks.map { block ->
        val sceneLines = block.lines.map { it.toSceneTextLine(width, height) }
        Triple(block, sceneLines, region?.let { scenePlacement(sceneLines, it) })
    }
    // Learn this frame's certain subtitle heights first, so a short reply
    // beside them in the same frame is judged with them.
    if (!debugOnly && subtitleRegion) sceneBlocks.forEach { (_, sceneLines, placement) ->
        if (placement != null && sceneTextReason(sceneLines) == null && isCertainSubtitle(sceneLines, placement))
            subtitleBand.remember(placement)
    }
    // A page of straight lines on the whole screen: ML Kit gives a short word among them a few degrees ("Strong" 6.3°,
    // "Taps" 6.9° in Wolverine's settings), and the value stayed English. That is no sign seen from the side.
    val page = screenArea && sceneBlocks.sumOf { (_, sceneLines, _) ->
        sceneLines.count { line -> kotlin.math.abs(line.angle) < STRAIGHT_DEGREES } } >= PAGE_LINES
    val shapeReasons = sceneBlocks.map { (_, sceneLines, placement) ->
        sceneTextReason(if (page) sceneLines.map(::withoutShortWordTilt) else sceneLines, placement, subtitleBand, subtitleRegion)
            // Nor is a paragraph on a panel drawn slightly askew (FF7 Remake's enemy page): a sign has no three lines of prose.
            ?.takeUnless { shape -> page && shape == "tilted" && sceneLines.size >= PROSE_LINES &&
                sceneLines.all { kotlin.math.abs(it.angle) < PROSE_DEGREES } && isSentenceLike(sceneLines.joinToString(" ") { it.text }) }
    }
    // Tilt is certain enough to learn from everywhere; plates and signs only in the
    // subtitle strip (a HUD prompt beside its button glyph, "DIVE G1", can look like a
    // plate code). A plate's words are also matched with OCR's look-alike letters
    // later ("DLD LRR" after "D1D LRR"; CouchSubs remembers plate rejects too, idea only).
    sceneBlocks.forEachIndexed { blockIndex, (block, _, _) ->
        val plate = isPlateCode(block.text) || isLetterPlate(block.text)
        when (shapeReasons[blockIndex]) {
            "tilted" -> if (!phoneArea) sceneWords?.remember(block.text, now, plate = plate)
            "plate", "sign", "badge" -> if (subtitleRegion) sceneWords?.remember(block.text, now, plate = true)
        }
    }
    return sceneBlocks.filterIndexed { blockIndex, (block, sceneLines, placement) ->
        // The whole screen's area reads a crop that changes with the text on screen: its lines are compared in
        // the frame, or still text looks moved whenever the crop does.
        val inFrame = screenArea && region != null && region[2] > 0f && region[3] > 0f
        val moved = motion != null && (if (inFrame) sceneBox(sceneLines.map { it.inFrame(region!!) },
            (width / region!![2]).roundToInt(), (height / region[3]).roundToInt()) else sceneBox(sceneLines, width, height))
            ?.let { box -> motion.moved(ocrStartedAt, now, block.text, box) } == true
        // A map legend line ("2D VIEW") looks like a plate code; interface words stay.
        val reason = shapeReasons[blockIndex]?.takeUnless { shape ->
            // So does a tab beside its shoulder button ("L1 MATCH", COD WWII).
            (screenArea && shape == "plate" && block.lines.any { line -> isUiCommand(line.text) || isShoulderTab(line.text) }) ||
                // The GTA 6 phone tilts in the hand while walking: its lines are no sign seen
                // from the side (its own panel test stands in).
                (phoneArea && shape == "tilted")
        } ?: when {
            // The phone sways in the hand; its own panel test stands in for these.
            debugOnly || phoneArea || isSceneExempt(sceneLines, placement) -> null
            // A menu's legend and panels stay put while the map behind them is dragged.
            screenArea && screenMenuHolds(now) && block.lines.any { isUiCommand(it.text) } -> null
            moved -> "moving"
            sceneWords?.isSceneEcho(block.text, now) == true -> "scene_text_seen"
            else -> null
        }
        if (reason != null && !debugOnly && log.enabled) log.info(
            "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=$reason text=${logText(block.text)}")
        reason == null
    }.map { it.first }
}

fun withoutOtherAreasText(
    regionIndex: Int,
    blocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
    all: List<FloatArray>,
    phone: Int,
    screen: Int,
    log: OcrLog,
): List<OcrTextBlock> {
    fun owner(index: Int) = index != 0 && index != phone && index != screen && all.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
    if (all.indices.none { owner(it) }) return blocks
    return blocks.filter { block ->
        val box = block.boundingBox ?: return@filter true
        val owned = ownedByOtherArea(frameBox(box, width, height, region), regionIndex, all, isOwnerArea = { owner(it) })
        if (owned && log.enabled) log.info(
            "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=other_area text=${logText(block.text)}")
        !owned
    }
}

/** Blocks of another area that stand on the GTA 6 phone's screen (seen moments ago) are left out. */
fun withoutPhoneText(
    regionIndex: Int,
    blocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
    now: Long,
    phoneScreen: CoverBox?,
    phoneScreenAt: Long,
    phoneIndex: Int,
    log: OcrLog,
): List<OcrTextBlock> {
    val screen = phoneScreen ?: return blocks
    if (phoneIndex < 0 || now - phoneScreenAt > GtaPhone.SHIELD_MILLIS) return blocks
    fun onPhone(box: OcrRect): Boolean {
        val frame = frameBox(box, width, height, region)
        return frame.centerX in (screen.left - PHONE_SHIELD_MARGIN)..(screen.right + PHONE_SHIELD_MARGIN) &&
            frame.centerY in (screen.top - PHONE_SHIELD_MARGIN)..(screen.bottom + PHONE_SHIELD_MARGIN)
    }
    return blocks.mapNotNull { block ->
        val box = block.boundingBox ?: return@mapNotNull block
        if (onPhone(box)) {
            if (log.enabled) log.info("SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=gta_phone text=${logText(block.text)}")
            return@mapNotNull null
        }
        // A block reaching past the phone (its last bubble read with the steering wheel's badge below it, iPad 14 Dec:
        // "some help with some hunting. DECLASSE") loses only its lines on the phone.
        val off = block.lines.filter { line -> line.boundingBox?.let { !onPhone(it) } ?: true }
        if (off.size == block.lines.size) return@mapNotNull block
        if (log.enabled) log.info("SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=gta_phone " +
            "text=${logText(block.lines.filter { it !in off }.joinToString("\n") { it.text })}")
        if (off.isEmpty()) return@mapNotNull null
        val boxes = off.mapNotNull { it.boundingBox }
        OcrTextBlock(off.joinToString("\n") { it.text },
            if (boxes.isEmpty()) box else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }),
            off)
    }
}

/** The whole screen's area leaves text standing inside one of the user's areas to that area. */
fun withoutUserAreasText(
    regionIndex: Int,
    blocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
    all: List<FloatArray>,
    phone: Int,
    log: OcrLog,
): List<OcrTextBlock> {
    val others = all.filterIndexed { index, _ -> index != regionIndex && index != phone }
    if (others.isEmpty()) return blocks
    return blocks.filter { block ->
        val box = block.boundingBox ?: return@filter true
        val owned = insideUserArea(frameBox(box, width, height, region), others)
        if (owned && log.enabled) log.info(
            "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=user_area text=${logText(block.text)}")
        !owned
    }
}

/**
 * [blocks] split at a control hint the subtitle area already draws ([hints]: its covers, "Press [up] to use your phone"):
 * the lines that are it, and everything else. A side panel over the running game (GTA 6's car for sale) counts as a menu,
 * and the whole screen's area took the hint over for as long as it stood: the same line changed its size, colours and
 * icon back and forth (23 Dec log). So the hint stays with the area that put it up.
 */
fun splitShownHints(blocks: List<OcrTextBlock>, hints: List<CoverItem>, width: Int, height: Int, region: FloatArray):
    Pair<List<OcrTextBlock>, List<OcrTextBlock>> {
    if (hints.isEmpty() || blocks.isEmpty()) return emptyList<OcrTextBlock>() to blocks
    fun words(text: String) = HINT_WORD.findAll(text.lowercase()).map { it.value }.toSet()
    val own = HashSet<OcrLine>()
    for (hint in hints) {
        val slack = hint.lineHeight * HINT_PLACE_LINES
        val there = blocks.flatMap { it.lines }.filter { line -> line.boundingBox?.let { frameBox(it, width, height, region) }?.let { box ->
            box.centerX in hint.box.left - slack..hint.box.right + slack && box.centerY in hint.box.top - slack..hint.box.bottom + slack } == true }
        // Another text that came up in the hint's place is not it.
        val read = words(there.joinToString(" ") { it.text })
        val said = words(hint.source.orEmpty())
        if (read.count { it in said } * 2 >= read.size && read.any { it in said }) own += there
    }
    if (own.isEmpty()) return emptyList<OcrTextBlock>() to blocks
    return linesOf(blocks) { it in own } to linesOf(blocks) { it !in own }
}

/** [blocks] with only the lines to [keep]; a block left without one goes. */
private fun linesOf(blocks: List<OcrTextBlock>, keep: (OcrLine) -> Boolean): List<OcrTextBlock> = blocks.mapNotNull { block ->
    val kept = block.lines.filter(keep)
    val boxes = kept.mapNotNull { it.boundingBox }
    when {
        kept.isEmpty() -> null
        kept.size == block.lines.size -> block
        else -> OcrTextBlock(kept.joinToString("\n") { it.text }, if (boxes.isEmpty()) block.boundingBox
            else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }), kept)
    }
}

/**
 * The subtitle area leaves out a word or two its side edge cuts off: they begin a label of a panel beside it, and half of
 * one is another word (GTA 6's car panel, 23 Dec log: "TRACK|ER", "COST| TO REGISTER", "SELL| VALUE" flashed as covers).
 * A subtitle stays: a longer line, one with punctuation ("Easy."), and a sentence's last word wrapped below it.
 */
fun withoutCutWords(regionIndex: Int, blocks: List<OcrTextBlock>, width: Int, region: FloatArray, log: OcrLog): List<OcrTextBlock> {
    // Nothing is cut where the area ends with the screen.
    val leftCuts = region[0] > SCREEN_EDGE
    val rightCuts = region[0] + region[2] < 1f - SCREEN_EDGE
    val lines = blocks.flatMap { it.lines }
    val cut = lines.filter { line ->
        val box = line.boundingBox ?: return@filter false
        val high = box.bottom - box.top
        // The next word may start right behind the edge; subtitles aligned left can begin close to the left one.
        if (!(rightCuts && width - box.right <= high * CUT_RIGHT_LINES || leftCuts && box.left <= high * CUT_LEFT_LINES)) return@filter false
        if (wordCount(line.text) > CUT_WORDS || line.text.any { it in SPOKEN_MARKS }) return@filter false
        lines.none { other ->
            val near = other.boundingBox
            other !== line && near != null && wordCount(other.text) > CUT_WORDS && near.left < box.right && near.right > box.left &&
                maxOf(near.top, box.top) - minOf(near.bottom, box.bottom) < high
        }
    }.toSet()
    if (cut.isEmpty()) return blocks
    if (log.enabled) log.info(
        "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=cut_off text=${logText(cut.joinToString("\n") { it.text })}")
    return linesOf(blocks) { it !in cut }
}

private fun wordCount(text: String) = text.split(' ').count { it.isNotBlank() }
private const val SCREEN_EDGE = 0.01f
private const val CUT_WORDS = 2
private const val CUT_RIGHT_LINES = 0.5f
private const val CUT_LEFT_LINES = 0.1f
private const val SPOKEN_MARKS = ".,!?…:;\"“”"

private val HINT_WORD = Regex("""[\p{L}\p{N}]{2,}""")
/** A hint's line stands this near its cover's box, in line heights. */
private const val HINT_PLACE_LINES = 0.5f

fun frameBox(box: OcrRect, width: Int, height: Int, region: FloatArray): CoverBox {
    val w = width.coerceAtLeast(1).toFloat()
    val h = height.coerceAtLeast(1).toFloat()
    return CoverBox(
        region[0] + box.left / w * region[2],
        region[1] + box.top / h * region[3],
        region[0] + box.right / w * region[2],
        region[1] + box.bottom / h * region[3],
    )
}

fun OcrLine.toSceneTextLine(width: Int, height: Int): SceneTextLine {
    val w = width.coerceAtLeast(1).toFloat()
    val h = height.coerceAtLeast(1).toFloat()
    val box = boundingBox ?: OcrRect(0, 0, width, height)
    val words = elements.mapNotNull { element ->
        element.boundingBox?.let { SceneTextWord(it.left / w, it.top / h, it.right / w, it.bottom / h) }
    }
    val confidences = elements.map { it.confidence }.filter { it > 0f }
        .ifEmpty { listOfNotNull(confidence.takeIf { it > 0f }) }
    return SceneTextLine(
        text = text,
        left = box.left / w,
        top = box.top / h,
        right = box.right / w,
        bottom = box.bottom / h,
        angle = angle,
        confidence = if (confidences.isEmpty()) -1f else confidences.average().toFloat(),
        words = words,
    )
}

fun logText(value: String): String =
    "\"${value.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").take(1000)}\""

/** One word standing up to [SHORT_WORD_TILT] degrees off counts as straight ([withoutSceneText]'s page of lines). */
private fun withoutShortWordTilt(line: SceneTextLine): SceneTextLine =
    if (line.words.size <= 1 && kotlin.math.abs(line.angle) <= SHORT_WORD_TILT && line.text.none(Char::isDigit)) line.copy(angle = 0f)
    else line

/** "L1 MATCH", "SETTINGS R1": a menu's tab read with the shoulder button at its end. */
private fun isShoulderTab(text: String): Boolean {
    val words = text.trim().split(' ').filter { it.isNotEmpty() }
    if (words.size !in 2..4) return false
    val button = Regex("[LR][12]")
    val rest = if (button.matches(words.first())) words.drop(1) else if (button.matches(words.last())) words.dropLast(1) else return false
    return rest.all { word -> word.all(Char::isLetter) } && rest.any { it.length >= 3 }
}

private const val STRAIGHT_DEGREES = 2.5f
private const val SHORT_WORD_TILT = 9f
/** This many straight lines in one read are a page of text (a menu), not a street. */
private const val PAGE_LINES = 10
private const val PROSE_LINES = 3
private const val PROSE_DEGREES = 5f

/** Other areas leave out text this close around the GTA 6 phone's text. */
private const val PHONE_SHIELD_MARGIN = 0.01f

/** [this] (a share of the area [region]) as a share of the whole frame. */
fun SceneTextLine.inFrame(region: FloatArray): SceneTextLine = copy(
    left = region[0] + left * region[2],
    top = region[1] + top * region[3],
    right = region[0] + right * region[2],
    bottom = region[1] + bottom * region[3],
)
