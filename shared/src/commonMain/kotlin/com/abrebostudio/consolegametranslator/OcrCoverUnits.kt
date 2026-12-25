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
    // A HUD area's label keeps the counter beside it out of its cover ("SCORE 51": "Puan" over "SCORE" only).
    fun wordLinesOf(blocks: List<OcrTextBlock>) =
        blocks.flatMap(::withoutPlateLines).mapNotNull { line -> coverWordLine(line, width, height, region) }
            .map { line -> if (subtitleRegion) line else withoutEdgeNumbers(line) }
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
    /** The read's blocks before the kinds were chosen: a list row's value ("15") is never translated, but tells a list. */
    context: List<OcrTextBlock> = blocks,
): List<CoverUnit> {
    // Every line with its block: a map legend line ("2D VIEW") is no plate in a block of other lines.
    // A button legend row ("Ⓐ:OK Ⓑ:Back") gives one label per button, the buttons left out (ScreenLegend);
    // an icon read in front of a heading ("R Character Status") is no part of it.
    val memory = if (menu) gameMemory else null
    val mapPage = menu && context.any { block -> block.lines.any { isMapCommand(it.text) } }
    val legendLabels = ArrayList<CoverUnit>()
    val iconLed = HashSet<CoverWordLine>()
    val whole = HashMap<CoverWordLine, CoverWordLine>()
    val wordLines = blocks.flatMapIndexed { blockIndex, block ->
        val lines = if (block.lines.size < 2) block.lines
            else block.lines.filterNot { isPlateCode(it.text) && !isUiCommand(it.text) }
        // A line that starts with a button or bullet icon starts an item of its own ("ⓧ Hold down to…" /
        // "ⓧ Use item"); the lines under it without one continue it. Items are told apart by their part number.
        var part = 0
        lines.mapNotNull { line ->
            val wordLine = coverWordLine(line, width, height, region)?.let(::withoutGluedMapButton) ?: return@mapNotNull null
            legendUnits(wordLine)?.let { units -> legendLabels += units; return@mapNotNull null }
            // Tabs OCR read with their marks ("0OURNAL MAP ARSENAL AMIGOS 9RIDES"): those that are known.
            if (menu && isTabRow(line.text) && wordLine.words.any { word -> word.text.count(Char::isLetter) >= 3 &&
                    word.text.any { it.isDigit() || it.isLowerCase() } }) {
                for (word in wordLine.words) {
                    val tab = tabWord(word.text) ?: continue
                    // The icon is as wide as a letter at least; it stays visible.
                    val icon = word.box.width * (word.text.length - tab.length) / word.text.length
                    legendLabels += CoverUnit(tab, word.box.copy(left = word.box.left + icon), wordLine.line.box.height, prompt = true)
                }
                return@mapNotNull null
            }
            if (menu) bottomLegendUnits(wordLine)?.let { units -> legendLabels += units; return@mapNotNull null }
            // A number at the edge of a text's line is part of its sentence ("…charge the ATB gauge 10" / "times.").
            val inText = !isMenuLabelLine(line.text) || line.text.trimStart().firstOrNull()?.isLowerCase() == true ||
                line.text.trim().split(' ').dropLast(1).lastOrNull() == "of"
            val unnumbered = if (menu && inText) wordLine else withoutEdgeNumbers(wordLine)
            val bare = withoutLeadingIcon(unnumbered, menu)
            val completed = if (menu) withWholeFirstWord(bare) else bare
            // The pack tells what of the line is the label (PackLabels).
            val kept = if (memory == null) completed else asPackLabel(completed, memory, mapPage)
            if (bare !== unnumbered || kept.line.box.left > completed.line.box.left) { part++; iconLed += kept }
            // The line with its numbers, for when it turns out to be a sentence's ("…larger than" / "2 lbs.").
            if (unnumbered !== wordLine) whole[kept] = withoutLeadingIcon(wordLine, menu)
            blockIndex * BLOCK_PARTS + part to kept
        }.let { found -> if (menu) joinedRows(found) else found }
    }.let { found -> if (mapPage) withoutMapInFront(found, FRAME_ASPECT) else found }
    .let { found -> withInlineIcons(if (menu) withoutListIcons(found) else found, whole, menu) }
    // A description's lines form one text even when each line came as a block of its own.
    val startsItem = BooleanArray(wordLines.size) { wordLines[it].second in iconLed }
    fun wholeOf(line: CoverWordLine) = (whole[line] ?: line).line
    val described = descriptionLines(wordLines.map { (_, wordLine) -> wholeOf(wordLine).let { it.text to it.box } }, startsItem, menu)
    val describedAt = wordLines.indices.filter { described[it] }
    val descriptionLines = describedAt.map { wholeOf(wordLines[it].second) }
    val descriptions = paragraphs(descriptionLines.map { it.text to it.box },
        BooleanArray(describedAt.size) { startsItem[describedAt[it]] }, menu).map { group ->
        val lines = group.map { descriptionLines[it] }
        CoverUnit(
            text = lines.joinToString(" ") { it.text.trim() },
            box = lines.map { it.box }.reduce(CoverBox::union),
            lineHeight = lines.map { it.box.height }.sorted()[lines.size / 2],
        )
    }
    val labels = wordLines.filterIndexed { index, _ -> !described[index] }
    // Every line's box: what stands beside a list's rows (their values).
    val rowMates = context.flatMap { it.lines }.mapNotNull { line -> line.boundingBox?.let { frameBox(it, width, height, region) } }
    val labelUnits = if (menu) {
        // Each menu label on its own; a row split at its wide gaps (tabs, "STYLE ... SOUVENIR").
        labels.flatMap { (_, wordLine) ->
            val split = splitCoverPrompts(listOf(wordLine), everyRowIsLabel = true)
            split.prompts + groupCoverUnits(split.rest)
        }
    } else {
        labels.groupBy({ it.first }, { it.second }).values.flatMap { blockLines ->
            // A stack of short labels ("Vigor / Mind / Endurance") is a list: a label per row, never a paragraph.
            listRowUnits(blockLines, rowMates)?.let { return@flatMap it }
            // A button's label at the bottom without a menu ("SCROLL ®" beside the GTA 6 phone): its icon stays visible.
            val (buttons, others) = blockLines.partition { row ->
                bottomButtonLabels(listOf(row.line.text to row.line.box)).isNotEmpty() && row.words.any { isIconMisread(it.text) } }
            val split = splitCoverPrompts(others)
            splitCoverPrompts(buttons, everyRowIsLabel = true).prompts + split.prompts + groupCoverUnits(split.rest)
        }
    }
    val units = (labelUnits + legendLabels + descriptions).let { if (menu) withListStarts(withSlidingRows(it)) else it }
        .map { unit -> if (menu) zeroAsLetter(unit.text).let { if (it == unit.text) unit else unit.copy(text = it) } else unit }
    // Entries of a list with a place's word in them; both axes in shares of the frame's height.
    val listed = if (menu && !mapPage)
        listedPlaces(units.map { unit -> unit.text to unit.box.run { copy(left = left * FRAME_ASPECT, right = right * FRAME_ASPECT) } })
            .mapTo(HashSet()) { units[it].text } else emptySet()
    return units.mapNotNull { unit ->
        if (!menu) return@mapNotNull unit
        fun known(text: String) = isUiCommand(text) || memory?.findQuick(text) != null
        // A list entry's icon read as a letter or two ("P Donnie's Trailer"): the entry alone, when it is known.
        val entry = withoutListIcon(unit.text)?.takeIf { rest -> !known(unit.text) && known(rest) }
            ?.let { rest -> unit.copy(text = rest) } ?: unit
        when {
            // A button alone ("LB" beside the tabs) is the game's icon.
            isButtonCode(entry.text) -> null
            // Roads that look like letters ("De" on GTA 6's golf course).
            mapPage && entry.text.count(Char::isLetter) <= 2 && !known(entry.text) -> null
            // The map's own writing, misread, and names the pack keeps in English ("Pfister Growler"): the engine would
            // make words of them ("Pfister hırlamak").
            mapPage && (isMapPiece(entry.text) && !isUiCommand(entry.text) || isMapPlaceName(entry.text) || isVehicleName(entry.text) || memory?.keepsName(entry.text) == true || memory?.namesABusiness(entry.text) == true) -> null
            // "Citv" of "Vice City".
            mapPage && isMapNameWord(entry.text) && !isUiCommand(entry.text) -> null
            // A place's name the frame's edge cuts off ("Cat" of "Catalan Bay").
            mapPage && ' ' !in entry.text && entry.box.right > MAP_EDGE -> null
            // Two capitals are a value's short name or a button misread ("HP", "SP", "RE" for RB).
            entry.text.filter(Char::isLetter).let { it.length == 2 && it.all(Char::isUpperCase) } && !known(entry.text) -> null
            // Names stay as the game shows them: map places, "JASON & LUCIA", a shop's or place card's name.
            isPlaceName(entry.text) && unit.text !in listed || isNamePair(entry.text) || isPlaceTitle(entry.text) -> null
            else -> entry
        }
    }.filter { unit ->
        unit.text.count(Char::isLetter) >= 2 && !isNonLinguisticOcr(unit.text) && !isMeasureOrTime(unit.text)
    }
}

/**
 * A row OCR cut at a symbol drawn into the sentence ("cards ◆ doubloons ◆ and", a pawn shop's card on GTA 6's map) as one
 * line: the rest of the row starts in lower case, and the text goes on above or below at the same left edge.
 */
private fun withInlineIcons(lines: List<Pair<Int, CoverWordLine>>, whole: Map<CoverWordLine, CoverWordLine>, menu: Boolean): List<Pair<Int, CoverWordLine>> {
    val rows = lines.toMutableList()
    fun textOf(row: Pair<Int, CoverWordLine>) = (whole[row.second] ?: row.second)
    fun words(text: String) = text.trim().count { it == ' ' } + 1
    var index = 0
    while (index < rows.size) {
        val left = textOf(rows[index])
        val a = left.line.box
        val rest = rows.indices.filter { other ->
            val right = textOf(rows[other])
            val b = right.line.box
            other != index && INLINE_REST.containsMatchIn(right.line.text) &&
                minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) >= minOf(a.height, b.height) * 0.5f &&
                b.left - a.right in 0f..maxOf(a.height, b.height) / FRAME_ASPECT * INLINE_ICON_LINES && !isUiCommand(right.line.text)
        }.minByOrNull { textOf(rows[it]).line.box.left }
        // Two texts side by side, not one row cut in two: the right one goes on at its own left edge.
        val ownText = rest != null && textOf(rows[rest]).line.box.let { b ->
            rows.indices.any { other ->
                val c = textOf(rows[other]).line.box
                other != rest && other != index && kotlin.math.abs(c.left - b.left) * FRAME_ASPECT <= b.height &&
                    maxOf(c.top - b.bottom, b.top - c.bottom) in -b.height * 0.5f..b.height * 1.5f
            } || b.height !in a.height * 0.55f..a.height * 1.8f
        }
        val inText = rest != null && !ownText && rows.indices.any { other ->
            val (text, c) = textOf(rows[other]).line
            val line = maxOf(a.height, c.height)
            other != index && other != rest && text.any(Char::isLowerCase) && kotlin.math.abs(c.left - a.left) * FRAME_ASPECT <= line * 1.5f &&
                maxOf(c.top - a.bottom, a.top - c.bottom) in -line * 0.3f..line * 1.3f &&
                maxOf(if (menu) words(text) else 0, words(left.line.text) + words(textOf(rows[rest]).line.text)) >= INLINE_TEXT_WORDS
        }
        if (!inText) { index++; continue }
        val right = textOf(rows[rest!!])
        rows[index] = rows[index].first to CoverWordLine(
            CoverLine(left.line.text + " " + right.line.text, a.union(right.line.box)), left.words + right.words)
        rows.removeAt(rest)
        if (rest < index) index--
    }
    return rows
}

private val INLINE_REST = Regex("""^\s*(\p{Ll}|\d+ \p{Ll})""")
/** A symbol in a sentence takes at most this many line heights. */
private const val INLINE_ICON_LINES = 3.5f
private const val INLINE_TEXT_WORDS = 4

/**
 * A list's entries without the icon OCR read as letters in front of them ("BD Join Billy on a Job", "A Rafa's Kidnapping",
 * GTA 6's missions): their second word stands where the other entries start.
 */
private fun withoutListIcons(lines: List<Pair<Int, CoverWordLine>>): List<Pair<Int, CoverWordLine>> = lines.map { (part, line) ->
    val words = line.words
    val high = line.line.box.height / FRAME_ASPECT
    if (words.size < 2 || words[0].text.length > 2 || !words[1].text.first().isUpperCase()) return@map part to line
    val starts = lines.count { (_, other) -> other !== line && kotlin.math.abs(other.line.box.left - words[1].box.left) <= high * LIST_START_LINES }
    val alike = lines.count { (_, other) -> other !== line && kotlin.math.abs(other.line.box.left - line.line.box.left) <= high * LIST_START_LINES &&
        other.words.firstOrNull()?.let { it.text.length > 2 } == true }
    if (starts < LIST_STARTS || alike >= starts) part to line
    else part to words.drop(1).let { kept -> CoverWordLine(CoverLine(kept.joinToString(" ") { it.text }, kept.map { it.box }.reduce(CoverBox::union)), kept) }
}

private const val MAP_EDGE = 0.985f
private const val LIST_STARTS = 3
private const val LIST_START_LINES = 0.4f

/**
 * The chosen row of a list whose text is too long slides through it ("lect Your Peewees Rewards" on GTA 6's map): every
 * read saw another piece, and its translation changed with each. The card beside it has the whole text as its title: the
 * row takes that, and starts where the list's other rows do, not over its icon.
 */
fun withSlidingRows(units: List<CoverUnit>): List<CoverUnit> {
    fun words(text: String) = text.split(' ').map { word -> word.filter(Char::isLetterOrDigit).lowercase() }.filter(String::isNotEmpty)
    val titles = units.filter { unit -> unit.text.any(Char::isLetter) && unit.text.none(Char::isLowerCase) }
        .map { it to words(it.text) }.filter { (_, title) -> title.size >= 3 }
    if (titles.isEmpty()) return units
    return units.map { unit ->
        if (unit.text.none(Char::isLowerCase) || unit.box.height > unit.lineHeight * 1.6f) return@map unit
        val piece = words(unit.text)
        val title = titles.firstOrNull { (_, title) -> isPieceOf(piece, title) }?.first ?: return@map unit
        val slack = unit.box.height / FRAME_ASPECT
        val starts = units.filter { it !== unit && it.text.any(Char::isLowerCase) && kotlin.math.abs(it.box.left - unit.box.left) <= slack * SLIDING_EDGE_LINES }
            .map { it.box.left }.sorted()
        val left = starts.getOrNull(starts.size / 2)?.takeIf { start -> starts.count { kotlin.math.abs(it - start) <= slack * LIST_START_LINES } >= LIST_STARTS }
        unit.copy(text = inTitleCase(title.text), box = unit.box.copy(left = left?.takeIf { it < unit.box.right } ?: unit.box.left))
    }
}

/**
 * A list's row whose box OCR started at its icon ("?Dre'Quan's Gift", GTA 6's map) starts where the other rows do. Its
 * letters tell it from a row that is indented less: they are as wide as the others' only from there on.
 */
fun withListStarts(units: List<CoverUnit>): List<CoverUnit> {
    val rows = units.filter { it.box.height <= it.lineHeight * 1.6f && it.text.any(Char::isLowerCase) }
    if (rows.size <= LIST_STARTS) return units
    fun letterWidth(unit: CoverUnit, left: Float) = (unit.box.right - left) / ScreenLabelRoom.textWidth(unit.text)
    return units.map { unit ->
        if (unit !in rows) return@map unit
        val line = unit.box.height / FRAME_ASPECT
        val near = rows.filter { it !== unit && it.box.left - unit.box.left in line * LIST_START_LINES..line * SLIDING_EDGE_LINES &&
            it.box.height in unit.box.height * 0.7f..unit.box.height * 1.4f }
        val start = near.map { it.box.left }.sorted().let { it.getOrNull(it.size / 2) } ?: return@map unit
        val list = near.filter { kotlin.math.abs(it.box.left - start) <= line * LIST_START_LINES }
        if (list.size < LIST_STARTS || start >= unit.box.right) return@map unit
        // Rows whose middles stand under each other are a centred column's ("Strong" over "Hold", Wolverine).
        val centred = list.count { kotlin.math.abs(it.box.centerX - unit.box.centerX) <= line * LIST_START_LINES }
        if (centred * 2 > list.size) return@map unit
        val usual = list.map { letterWidth(it, it.box.left) }.sorted()[list.size / 2]
        val whole = kotlin.math.abs(letterWidth(unit, unit.box.left) - usual)
        val cut = kotlin.math.abs(letterWidth(unit, start) - usual)
        if (cut < whole && cut <= usual * SAME_LETTERS) unit.copy(box = unit.box.copy(left = start)) else unit
    }
}

private const val SAME_LETTERS = 0.12f

/** Whether [piece] is a part of [title], its first and last word perhaps cut, and not all of it. */
private fun isPieceOf(piece: List<String>, title: List<String>): Boolean {
    if (piece == title || piece.size > title.size) return false
    return (0..title.size - piece.size).any { from ->
        val exact = piece.indices.count { piece[it] == title[from + it] }
        exact >= 2 && piece.indices.all { at ->
            val word = piece[at]
            val full = title[from + at]
            word == full || word.length <= full.length + 1 &&
                (at == 0 && word.commonSuffixWith(full).length >= word.length - 2 || at == piece.lastIndex && word.commonPrefixWith(full).length >= word.length - 2)
        }
    }
}

/** "COLLECT DRE'QUAN'S GIFT" as a list writes it: "Collect Dre'Quan's Gift". */
private fun inTitleCase(text: String): String = Regex("""\p{L}+""").replace(text.lowercase()) { match ->
    val afterMark = match.range.first > 0 && text[match.range.first - 1] in "'’"
    if (afterMark && match.value.length < 3) match.value else match.value.replaceFirstChar(Char::uppercaseChar)
}

private const val SLIDING_EDGE_LINES = 2.5f

/** Neighbours of one block that are one text on one row ("Battle" / "Log" on a panel drawn askew) as one line. */
private fun joinedRows(lines: List<Pair<Int, CoverWordLine>>): List<Pair<Int, CoverWordLine>> {
    val joined = ArrayList<Pair<Int, CoverWordLine>>()
    for ((part, line) in lines) {
        val (before, left) = joined.lastOrNull() ?: (-1 to line)
        val a = left.line.box
        val b = line.line.box
        val high = minOf(a.height, b.height) / FRAME_ASPECT
        if (before == part && kotlin.math.abs(a.centerY - b.centerY) <= minOf(a.height, b.height) * 0.5f &&
            b.left - a.right in -high * 0.6f..high * 0.5f && b.left > a.centerX)
            joined[joined.lastIndex] = part to CoverWordLine(
                CoverLine(left.line.text + " " + line.line.text, a.union(b)), left.words + line.words)
        else joined += part to line
    }
    return joined
}

/** [ScreenColours] of a frame box, read from [bitmap] (the [region] of the frame). */
fun screenColoursOf(box: CoverBox, bitmap: OcrPixels, region: FloatArray, menu: Boolean = false): TextColours? {
    if (region[2] <= 0f || region[3] <= 0f) return null
    fun x(value: Float) = ((value - region[0]) / region[2] * bitmap.width).toInt()
    fun y(value: Float) = ((value - region[1]) / region[3] * bitmap.height).toInt()
    val pixels = intArrayOf(x(box.left), y(box.top), x(box.right), y(box.bottom))
    return try {
        ScreenColours.read(bitmap.width, bitmap.height, pixels, menu) { px, py -> bitmap.getPixel(px, py) }
            ?.also {
                it.free = ScreenLabelRoom.freeAround(box, it.background, bitmap, region)
                it.place = box
            }
    } catch (_: IllegalStateException) {
        null
    }
}

/** Parts (items under their own icon) one block can be cut into ([screenCoverUnits]). */
private const val BLOCK_PARTS = 1000

private const val FRAME_ASPECT = 16f / 9f
