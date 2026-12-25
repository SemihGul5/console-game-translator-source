package com.abrebostudio.consolegametranslator

// SubtitleOcrController's text choice of a read, moved unchanged (3d-2, piece 4).

/** The lines of [textBlocks] in reading order (top, then left), without a licence plate inside a block of other text. */
fun readingOrderLines(textBlocks: List<OcrTextBlock>): List<OcrLine> = textBlocks.flatMap(::withoutPlateLines).sortedWith(
    compareBy<OcrLine> { it.boundingBox?.top ?: 0 }
        .thenBy { it.boundingBox?.left ?: 0 })

/** The read's text: its lines joined, without a plate code at the end. */
fun ocrRawText(lines: List<OcrLine>): String = withoutTrailingPlate(lines.joinToString(" ") { it.text })

/** The words' confidences (the lines' when no word has one). */
fun ocrConfidenceValues(lines: List<OcrLine>): List<Float> = lines.flatMap { line ->
    line.elements.map { it.confidence }.filter { it > 0f }
}.ifEmpty { lines.map { it.confidence }.filter { it > 0f } }

fun averageOcrConfidence(values: List<Float>): Float = if (values.isEmpty()) 0f
    else values.average().toFloat().coerceIn(0f, 1f)

/** A block's lines without a licence plate read inside a block of other text. */
fun withoutPlateLines(block: OcrTextBlock) =
    if (block.lines.size < 2) block.lines else block.lines.filterNot { isPlateCode(it.text) }

/** The last read of an area that the pack had. */
data class PackRead(val text: String, val match: GameTranslationMatch, val at: Long)

const val PACK_READ_HOLD_MILLIS = 2_000L

/**
 * evaluate()'s text step (SubtitleOcrController): which text of the kept blocks is the read and which pack line it
 * is, if any. A read the pack just had, spoiled only by OCR, keeps that line ([lastPackReads], per area).
 * [gameSelected] is read only when the dialogue filter runs, as before the move. [phoneArea]: the GTA 6 phone's read.
 */
fun chooseOcrRead(
    textBlocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    rawText: String,
    rawConfidence: Float,
    rawConfidenceValues: List<Float>,
    memory: GameTranslationMemory?,
    coverSender: String?,
    regionIndex: Int,
    screenArea: Boolean,
    debugOnly: Boolean,
    dialogueFilter: Boolean,
    sourceLanguageCode: String,
    gameSelected: () -> Boolean,
    lastPackReads: MutableMap<Int, PackRead>,
    now: Long,
    phoneArea: Boolean = false,
): SubtitleOcrRead {
    val blocks = textBlocks.sortedBy { it.boundingBox?.top ?: 0 }
        .map { block -> block.lines.joinToString(" ") { it.text } }
    val candidates = (blocks + blocks.zipWithNext { left, right -> "$left $right" })
        .filter { it.length >= 2 && it.any(Char::isLetterOrDigit) }.sortedByDescending(String::length).take(8)
    // A phone message whose pack line starts with its sender ("Donnie, good
    // work…") is that one line in every frame, also while the name line is
    // still settling and missing from the read: otherwise the read was
    // pieced together from other lines and the cover flipped between two
    // translations (24 Nov log).
    val senderMatch = coverSender?.takeIf { sender -> memory != null && !rawText.trimStart().startsWith(sender) }
        ?.let { sender -> memory?.findQuick("$sender $rawText") }?.takeIf { '+' !in it.entryId }
    // The whole screen's read is many separate texts: no lookup of it as one line
    // (a match joined a list entry and a card's text into one cover over half the screen).
    val chosen = if (screenArea && !debugOnly) SubtitleOcrRead(rawText, rawConfidence)
        else if (senderMatch != null) SubtitleOcrRead(rawText, rawConfidence, senderMatch) else selectSubtitleSource(
        rawText, rawConfidence, memory, candidates,
        // The GTA 6 phone's read is a whole chat, and each bubble is looked up on its own: the slow search for all of
        // it as one line took up to 1.3 s of each read and found nothing (22 Dec 2026 log).
        quickOnly = phoneArea && !debugOnly,
    ) {
        val acceptedLines = if (!debugOnly && dialogueFilter) {
            val candidates = textBlocks.flatMapIndexed { blockIndex, block ->
                block.lines.map { line ->
                    val box = line.boundingBox ?: OcrRect(0, 0, width, height)
                    val confidenceValues = line.elements.map { it.confidence }.filter { it > 0f }
                        .ifEmpty { listOfNotNull(line.confidence.takeIf { it > 0f }) }
                    OcrLineCandidate(
                        rawText = line.text,
                        text = normalizeOcrText(line.text, sourceLanguageCode),
                        blockIndex = blockIndex,
                        confidenceValues = confidenceValues,
                        left = box.left.toFloat() / width.coerceAtLeast(1),
                        top = box.top.toFloat() / height.coerceAtLeast(1),
                        right = box.right.toFloat() / width.coerceAtLeast(1),
                        bottom = box.bottom.toFloat() / height.coerceAtLeast(1),
                    )
                }
            }
                .sortedWith(compareBy<OcrLineCandidate> { it.top }.thenBy { it.left })
            // This callback is reached only after the normal full/block JSON lookup misses.
            filterDialogueOcrLines(candidates, rejectTimerGlyphs = canPrepareUnmatchedOcr(
                gameSelected(), memory != null, jsonMatched = false))
        } else null
        val text = acceptedLines?.let { accepted ->
            normalizeOcrText(accepted.joinToString(" ") { it.rawText }, sourceLanguageCode)
        } ?: normalizeOcrText(rawText, sourceLanguageCode)
        val confidenceValues = acceptedLines?.flatMap { it.confidenceValues } ?: rawConfidenceValues
        val confidence = if (confidenceValues.isEmpty()) 0f
            else confidenceValues.average().toFloat().coerceIn(0f, 1f)
        SubtitleOcrRead(text, confidence)
    }
    // A phone message the pack does not know is translated without its
    // sender's name, which stays in English on screen: one translation,
    // shared with the message's cover, and no "Yanmış adam" in it.
    // A read that differs from the line just found in the pack only by OCR
    // noise ("No, no, -| want you here." for "No, no, I- I want you here.")
    // keeps that line instead of a machine translation flashing over it.
    // So does a read cut short as the line fades ("Jason: Well, that"), and a
    // row that only shows the same translation with other punctuation
    // ("Lucia: Evet." / "Lucia: Evet..", 25 Nov log): the cover stays put.
    val previous = lastPackReads[regionIndex]?.takeIf { now - it.at <= PACK_READ_HOLD_MILLIS }
    val found = chosen.memoryMatch
    val held = when {
        memory == null || previous == null -> null
        found == null -> previous.takeIf { isNoisyRereadOf(it.text, rawText) || isFragmentOf(it.text, rawText) }
        found.entryId == previous.match.entryId -> null
        showsSameLine(previous.match, found) || isCutRereadOf(previous.text, rawText) ||
            isHintWithoutVerb(previous.match.source, found.source) -> previous
        else -> null
    }
    if (held != null) lastPackReads[regionIndex] = held.copy(at = now)
    else if (found != null) lastPackReads[regionIndex] = PackRead(rawText, found, now)
    val sender = coverSender
    val selected = when {
        held != null -> chosen.copy(memoryMatch = held.match)
        sender == null || chosen.memoryMatch != null -> chosen
        else -> chosen.copy(text = withoutSenderName(chosen.text, sender))
    }
    return selected
}
