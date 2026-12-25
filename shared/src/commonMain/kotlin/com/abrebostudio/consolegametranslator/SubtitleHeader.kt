package com.abrebostudio.consolegametranslator

import kotlin.math.abs

/**
 * A subtitle strip's read before its text is chosen (Lies of P on the iPad, 15 Dec log):
 *
 * - A counter in the strip ("1,320" runes at the bottom right) is no part of the line. OCR put it before, between
 *   or after the words from read to read ("Nameless Puppet 1,320 You can…", "1,320 Nameless Puppet…", ".320…"),
 *   so the same line was translated again and again.
 * - A speaker's name standing on its own line above the line, with a gap ("Nameless Puppet" over "You can become a
 *   real human."), is the speaker, not the first words: it stays as the game shows it, and only the line is
 *   translated and covered. Read as one text the cover was four lines tall, name and gap included. A name in capitals
 *   centred over a line in small letters needs no gap ("EIVOR" over "Ah, I feel better.", AC Valhalla).
 */
class SubtitleHeadedRead(val blocks: List<OcrTextBlock>, val speaker: String?)

fun subtitleHeadedRead(blocks: List<OcrTextBlock>, width: Int, height: Int, region: FloatArray): SubtitleHeadedRead {
    // Lines of only numbers go while there are words: they are counters, money, a clock.
    val worded = blocks.any { block -> block.lines.any { it.text.count(Char::isLetter) >= 2 } }
    // A waypoint's distance under the line ("⟡ 11M", GTA 6 on the iPad) is a measure too, read with or without
    // its icon, on a line of its own or glued after the sentence ("…a sick day. ≥ 11M").
    val withoutNumbers = if (!worded) blocks else blocks.mapNotNull { block ->
        keepLines(block.withLines(block.lines.map(::withoutTrailingMeasure))) { line -> !isCounterLine(line.text) }
    }
    val lines = withoutNumbers.flatMap { it.lines }.mapNotNull { line ->
        line.boundingBox?.let { line to frameBox(it, width, height, region) }
    }.sortedBy { it.second.top }
    if (lines.size < 2) return SubtitleHeadedRead(withoutNumbers, null)
    val (top, topBox) = lines.first()
    val name = top.text.trim()
    val capitals = isCapitalName(name)
    if (!capitals && !isNameLike(name) || name.split(' ').size > SubtitleHeader.NAME_WORDS) return SubtitleHeadedRead(withoutNumbers, null)
    // The line it names: the next one down, beside it, longer, a clear gap below the name but not far.
    val (next, nextBox) = lines.drop(1).firstOrNull { it.second.top >= topBox.centerY } ?: return SubtitleHeadedRead(withoutNumbers, null)
    val lineHeight = minOf(topBox.height, nextBox.height)
    val gap = nextBox.top - topBox.bottom
    if (capitals && (next.text.none(Char::isLowerCase) || abs(topBox.centerX - nextBox.centerX) > lineHeight)) return SubtitleHeadedRead(withoutNumbers, null)
    if (!capitals && gap < lineHeight * SubtitleHeader.MIN_GAP_LINES || gap > lineHeight * SubtitleHeader.MAX_GAP_LINES ||
        !nextBox.overlapsHorizontally(topBox) || next.text.trim().length < name.length) return SubtitleHeadedRead(withoutNumbers, null)
    return SubtitleHeadedRead(withoutNumbers.mapNotNull { block -> keepLines(block) { it !== top } }, name)
}

/** "EIVOR", "LADY MARIA": words in capitals only, none of them the interface's ("PAUSED"). */
private fun isCapitalName(text: String): Boolean = text.count(Char::isLetter) >= 3 && !isUiCommand(text) &&
    text.all { it.isUpperCase() || it in " '’-." } && !text.endsWith('.')

/**
 * [read] for a subtitle shown at its own fixed place: the game's name over the line is not beside the translation
 * there, so it joins the line as games with one line write it ("EIVOR: Ah, I feel better."). From there on it is a
 * speaker's label like any other: never translated, coloured, left out when the user wants no names.
 */
fun withNameInLine(read: SubtitleHeadedRead, headed: List<OcrTextBlock>): SubtitleHeadedRead {
    val speaker = read.speaker ?: return read
    val name = headed.flatMap { it.lines }.firstOrNull { it.text.trim() == speaker } ?: return read
    val first = read.blocks.flatMap { it.lines }.minByOrNull { it.boundingBox?.top ?: Int.MAX_VALUE } ?: return read
    val words = name.elements.mapIndexed { index, word ->
        if (index == name.elements.lastIndex) OcrElement(word.text.trimEnd(':') + ":", word.boundingBox, word.confidence) else word }
    val joined = OcrLine("${speaker.trimEnd(':')}: ${first.text.trim()}", first.boundingBox, null, words + first.elements, first.confidence, first.angle)
    return SubtitleHeadedRead(read.blocks.map { block ->
        if (first in block.lines) block.withLines(block.lines.map { if (it === first) joined else it }) else block }, null)
}

object SubtitleHeader {
    /** A speaker's name is at most this many words ("Nameless Puppet", "Lady Maria"). */
    const val NAME_WORDS = 3

    /** Between the name and its line: at least this much (a two-line subtitle's lines stand closer)… */
    const val MIN_GAP_LINES = 0.6f

    /** …and at most this much, in line heights. */
    const val MAX_GAP_LINES = 2.5f
}

/** A line that is only a counter or a measure, after any icon read in front of it ("1,320", "* 11M", "11MI"). */
private fun isCounterLine(text: String): Boolean {
    val bare = text.trim().trimStart { !it.isLetterOrDigit() }.trim()
    return bare.isNotEmpty() && isMeasureOrTime(bare)
}

/**
 * [line] without a measure glued after its last sentence ("I'm Jason, Kyle's taking a sick day. ≥ 11M"); [line]
 * itself when there is none. Only after a sentence's end, so "Call 911" or "Meet me at 5 pm" keep their words.
 */
private fun withoutTrailingMeasure(line: OcrLine): OcrLine {
    val words = line.elements
    if (words.size < 2) return line
    val end = words.indexOfLast { word -> SENTENCE_END.containsMatchIn(word.text) }
    if (end < 0 || end == words.lastIndex || words.size - 1 - end > MAX_TRAILING_WORDS) return line
    if (!isCounterLine(words.subList(end + 1, words.size).joinToString(" ") { it.text })) return line
    val kept = words.subList(0, end + 1)
    val boxes = kept.mapNotNull { it.boundingBox }
    val box = if (boxes.size != kept.size) line.boundingBox
        else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    return OcrLine(kept.joinToString(" ") { it.text }, box, null, kept, line.confidence, line.angle)
}

private fun OcrTextBlock.withLines(lines: List<OcrLine>): OcrTextBlock =
    if (lines.indices.all { lines[it] === this.lines[it] }) this
    else OcrTextBlock(lines.joinToString("\n") { it.text }, boundingBox, lines)

private val SENTENCE_END = Regex("""[.!?…]["'’”)]?$""")
private const val MAX_TRAILING_WORDS = 3

/** [block] with only the lines [keep] takes, or null when none is left. */
private fun keepLines(block: OcrTextBlock, keep: (OcrLine) -> Boolean): OcrTextBlock? {
    val kept = block.lines.filter(keep)
    if (kept.size == block.lines.size) return block
    if (kept.isEmpty()) return null
    val boxes = kept.mapNotNull { it.boundingBox }
    val box = if (boxes.isEmpty()) block.boundingBox
        else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    return OcrTextBlock(kept.joinToString("\n") { it.text }, box, kept)
}
