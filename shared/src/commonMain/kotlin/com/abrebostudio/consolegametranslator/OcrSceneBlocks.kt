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
    val shapeReasons = sceneBlocks.map { (_, sceneLines, placement) ->
        sceneTextReason(sceneLines, placement, subtitleBand, subtitleRegion)
    }
    // Tilt is certain enough to learn from everywhere; plates and signs only in the
    // subtitle strip (a HUD prompt beside its button glyph, "DIVE G1", can look like a
    // plate code). A plate's words are also matched with OCR's look-alike letters
    // later ("DLD LRR" after "D1D LRR"; CouchSubs remembers plate rejects too, idea only).
    sceneBlocks.forEachIndexed { blockIndex, (block, _, _) ->
        val plate = isPlateCode(block.text) || isLetterPlate(block.text)
        when (shapeReasons[blockIndex]) {
            "tilted" -> if (!phoneArea) sceneWords?.remember(block.text, now, plate = plate)
            "plate", "sign" -> if (subtitleRegion) sceneWords?.remember(block.text, now, plate = true)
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
            (screenArea && shape == "plate" && block.lines.any { line -> isUiCommand(line.text) }) ||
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

/** Other areas leave out text this close around the GTA 6 phone's text. */
private const val PHONE_SHIELD_MARGIN = 0.01f

/** [this] (a share of the area [region]) as a share of the whole frame. */
fun SceneTextLine.inFrame(region: FloatArray): SceneTextLine = copy(
    left = region[0] + left * region[2],
    top = region[1] + top * region[3],
    right = region[0] + right * region[2],
    bottom = region[1] + bottom * region[3],
)
