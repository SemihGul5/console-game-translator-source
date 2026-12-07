package com.abrebostudio.consolegametranslator

// SubtitleOcrController's cover units of an area, moved unchanged (3d-2, piece 7a).

/** A HUD or subtitle area's cover units and the sender's name over them, if any (evaluate()'s cover step). */
class AreaCoverUnits(val units: List<CoverUnit>, val sender: String?)

/**
 * Over-the-English mode for a user's area: the kept lines, split into one subtitle per speaker; a row of button
 * prompts into one label per button. [shielded]: the area's blocks before the HUD rules (a sender's name there counts).
 */
fun areaCoverUnits(
    textBlocks: List<OcrTextBlock>,
    shielded: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
    subtitleRegion: Boolean,
): AreaCoverUnits {
    fun wordLinesOf(blocks: List<OcrTextBlock>) =
        blocks.flatMap(::withoutPlateLines).mapNotNull { line -> coverWordLine(line, width, height, region) }
    val wordLines = wordLinesOf(textBlocks)
    // A sender's name over a phone message stays as the game shows it,
    // even when its contact icon made it look like a button label. The
    // message counts even while it is not translated yet (still settling).
    val sender = if (subtitleRegion) null
        else senderHeader((if (textBlocks === shielded) wordLines else wordLinesOf(shielded)).map { it.line })
    var coverSender = sender?.name
    // A HUD area (not a subtitle strip) covers each short row on its own.
    val split = splitCoverPrompts(if (sender == null) wordLines else wordLines.filterNot { it.line == sender.line },
        everyRowIsLabel = !subtitleRegion)
    val units = (split.prompts + groupCoverUnits(split.rest))
        .filter { unit -> unit.text.count(Char::isLetter) >= 2 && !isNonLinguisticOcr(unit.text) }
    // The name may only show as its own unit once the lines are grouped.
    val senderAlone = if (subtitleRegion || sender != null) null else senderUnit(units)
    if (senderAlone != null) coverSender = senderAlone.second
    return AreaCoverUnits(if (senderAlone == null) units else units.filterNot { it === senderAlone.first }, coverSender)
}

/** A sender's name over a phone message: it still helps find its pack line ("Donnie, good work…"). */
fun phoneCoverSender(shielded: List<OcrTextBlock>, width: Int, height: Int, region: FloatArray): String? =
    senderHeader(shielded.flatMap(::withoutPlateLines)
        .mapNotNull { line -> coverLine(line, width, height, region) })?.name

/**
 * Cover units of the whole screen's area, block by block: a help box stays
 * one translation, a row of button prompts one label per button, and lines
 * of different places on screen never join into one cover.
 */
fun screenCoverUnits(
    blocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
    gameMemory: GameTranslationMemory?,
    menu: Boolean = false,
): List<CoverUnit> {
    // Every line with its block: a map legend line ("2D VIEW") is no plate in a block of other lines.
    val wordLines = blocks.flatMapIndexed { blockIndex, block ->
        val lines = if (block.lines.size < 2) block.lines
            else block.lines.filterNot { isPlateCode(it.text) && !isUiCommand(it.text) }
        lines.mapNotNull { line -> coverWordLine(line, width, height, region)?.let { blockIndex to it } }
    }
    // A description's lines form one text even when each line came as a block of its own.
    val described = descriptionLines(wordLines.map { (_, wordLine) -> wordLine.line.text to wordLine.line.box })
    val descriptionLines = wordLines.filterIndexed { index, _ -> described[index] }.map { it.second.line }
    val descriptions = paragraphs(descriptionLines.map { it.text to it.box }).map { group ->
        val lines = group.map { descriptionLines[it] }
        CoverUnit(
            text = lines.joinToString(" ") { it.text.trim() },
            box = lines.map { it.box }.reduce(CoverBox::union),
            lineHeight = lines.map { it.box.height }.sorted()[lines.size / 2],
        )
    }
    val labels = wordLines.filterIndexed { index, _ -> !described[index] }
    val labelUnits = if (menu) {
        // Each menu label on its own; a row split at its wide gaps (tabs, "STYLE ... SOUVENIR").
        labels.flatMap { (_, wordLine) ->
            val split = splitCoverPrompts(listOf(wordLine), everyRowIsLabel = true)
            split.prompts + groupCoverUnits(split.rest)
        }
    } else {
        labels.groupBy({ it.first }, { it.second }).values.flatMap { blockLines ->
            val split = splitCoverPrompts(blockLines)
            split.prompts + groupCoverUnits(split.rest)
        }
    }
    val memory = if (menu) gameMemory else null
    return (labelUnits + descriptions).mapNotNull { unit ->
        if (!menu) return@mapNotNull unit
        fun known(text: String) = isUiCommand(text) || memory?.findQuick(text) != null
        // A list entry's icon read as a letter or two ("P Donnie's Trailer"): the entry alone, when it is known.
        val entry = withoutListIcon(unit.text)?.takeIf { rest -> !known(unit.text) && known(rest) }
            ?.let { rest -> unit.copy(text = rest) } ?: unit
        when {
            // Names stay as the game shows them: map places, "JASON & LUCIA", a shop's or place card's name.
            isPlaceName(entry.text) || isNamePair(entry.text) || isPlaceTitle(entry.text) -> null
            else -> entry
        }
    }.filter { unit ->
        unit.text.count(Char::isLetter) >= 2 && !isNonLinguisticOcr(unit.text) && !isMeasureOrTime(unit.text)
    }
}

/** [ScreenColours] of a frame box, read from [bitmap] (the [region] of the frame). */
fun screenColoursOf(box: CoverBox, bitmap: OcrPixels, region: FloatArray): TextColours? {
    if (region[2] <= 0f || region[3] <= 0f) return null
    fun x(value: Float) = ((value - region[0]) / region[2] * bitmap.width).toInt()
    fun y(value: Float) = ((value - region[1]) / region[3] * bitmap.height).toInt()
    val pixels = intArrayOf(x(box.left), y(box.top), x(box.right), y(box.bottom))
    return try {
        ScreenColours.read(bitmap.width, bitmap.height, pixels) { px, py -> bitmap.getPixel(px, py) }
    } catch (_: IllegalStateException) {
        null
    }
}
