package com.abrebostudio.consolegametranslator

import kotlin.math.abs

/**
 * Screen text of menus that are no GTA menus (Elden Ring's equipment and level-up pages, 15 Dec test bench):
 *
 * - A button legend row ("Ⓐ:OK  Ⓑ:Back  Ⓧ:Remove"): OCR reads each button as a short token glued to the
 *   label's colon ("A:OK", "® :Back", "TF :Simple view") or not at all (":Help"). Each label gets its own cover
 *   over its own word, so the game's button stays visible and the token never reaches the translation.
 * - A list of short labels stacked in one block ("Vigor / Mind / Endurance"): each row is a label of its own,
 *   never one paragraph (it was translated as "Dirilik Zihin Dayanıklılık…" and wrapped past its numbers).
 * - An icon in front of a heading read as a letter or a sign ("R Character Status", "mn Base Stats",
 *   "? Defense Power"): dropped from the text and from the cover's box.
 */
object ScreenLegend {
    /** A button read before a label's colon is this short ("A", "TF", "TAP", "®"). */
    const val MAX_BUTTON_CHARS = 3

    /** A legend this many labels long shows a menu (with [ScreenScan.Look.menuBackdrop]). */
    const val MENU_LEGEND_LABELS = 2

    /** A legend label after its button is at most this many words; longer is a hint's sentence ("•: Hold down to…"). */
    const val LEGEND_LABEL_WORDS = 4

    /** A list row is at most this many words. */
    const val LIST_ROW_WORDS = 4
}

/** One piece of a legend row: a label's word (its part [from]..[to] of OCR word [word]) or a button. */
private class LegendPiece(val text: String, val word: Int, val from: Float, val to: Float, val button: Boolean)

/**
 * The words of a line cut into buttons and label words, or null when the line holds no legend label. A label
 * follows a colon right before its first letter (":OK", "A:OK"), or a colon alone after a button sign
 * ("•: Map"); a word of up to [ScreenLegend.MAX_BUTTON_CHARS] characters right before the colon is the button
 * ("x :Remove", "TF :Simple view"). "Cal: Go now" (a speaker) and "12:30" stay text.
 */
private fun legendPieces(words: List<String>): List<LegendPiece>? {
    val pieces = ArrayList<LegendPiece>()
    var found = false
    fun previousIsButton() {
        val last = pieces.lastOrNull() ?: return
        if (!last.button && last.from == 0f && last.to == 1f && last.text.length <= ScreenLegend.MAX_BUTTON_CHARS &&
            last.text.count(Char::isLetter) <= ScreenLegend.MAX_BUTTON_CHARS)
            pieces[pieces.lastIndex] = LegendPiece(last.text, last.word, 0f, 1f, button = true)
    }
    for ((index, word) in words.withIndex()) {
        val colon = word.indexOf(':')
        val next = words.getOrNull(index + 1)
        when {
            // "A:OK", ":Back", "Y:Switch": the button (if read) glued to its label.
            colon in 0..ScreenLegend.MAX_BUTTON_CHARS && colon < word.length - 1 && word[colon + 1].isLetter() -> {
                if (colon == 0) previousIsButton()
                else pieces += LegendPiece(word.substring(0, colon), index, 0f, colon.toFloat() / word.length, button = true)
                pieces += LegendPiece(word.substring(colon + 1), index, (colon + 1f) / word.length, 1f, button = false)
                found = true
            }
            // "•:" or ":" before a capitalised label ("•: Map", "A : OK"); a letter before it is a speaker ("I: …").
            word.endsWith(':') && word.length <= 2 && (word.length == 1 || !word[0].isLetterOrDigit()) &&
                next?.firstOrNull()?.isUpperCase() == true -> {
                if (word.length == 1) previousIsButton()
                pieces += LegendPiece(word, index, 0f, 1f, button = true)
                found = true
            }
            else -> pieces += LegendPiece(word, index, 0f, 1f, button = false)
        }
    }
    return if (found) pieces else null
}

/** How many legend labels [line] holds ("A:OK ® :Back" holds two; ":Help", whose button OCR missed, one). */
fun legendLabelCount(line: String): Int {
    val pieces = legendPieces(line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) ?: return 0
    return pieces.indices.count { i -> !pieces[i].button && (pieces[i].from > 0f || pieces.getOrNull(i - 1)?.button == true) }
}

/**
 * The menu's look from its text (with [ScreenScan.Look.menuBackdrop] only): a button legend of
 * [ScreenLegend.MENU_LEGEND_LABELS] labels. A page of short lines alone is no menu: a phone chat's wrapped
 * bubbles are short lines too (CouchSubs gta6-telefon-sohbet-1 on the test bench).
 */
fun menuLayoutHits(lines: List<String>): Boolean = lines.sumOf(::legendLabelCount) >= ScreenLegend.MENU_LEGEND_LABELS

/** A legend row's labels as cover units (each over its own words, the buttons left visible), or null for no legend. */
fun legendUnits(line: CoverWordLine): List<CoverUnit>? {
    if (line.words.isEmpty()) return null
    val pieces = legendPieces(line.words.map { it.text }) ?: return null
    val lineHeight = line.words.map { it.box.height }.sorted()[line.words.size / 2]
    fun boxOf(piece: LegendPiece): CoverBox {
        val box = line.words[piece.word].box
        return box.copy(left = box.left + box.width * piece.from, right = box.left + box.width * piece.to)
    }
    val labels = ArrayList<List<LegendPiece>>()
    var current = ArrayList<LegendPiece>()
    for (piece in pieces) {
        // A new label starts after a button and where a label word came off its button's colon.
        if (piece.button || (piece.from > 0f && current.isNotEmpty())) {
            if (current.isNotEmpty()) labels += current
            current = ArrayList()
        }
        if (!piece.button) current += piece
    }
    if (current.isNotEmpty()) labels += current
    // A sentence after a button (a hint wrapped over lines, Lies of P "•: Select upper belt / Press and hold to…")
    // is no legend: the line stays text, only the button in front goes (withoutLeadingIcon).
    if (labels.drop(if (pieces.first().button) 0 else 1).any { it.size > ScreenLegend.LEGEND_LABEL_WORDS }) return null
    val units = labels.filter { label -> label.sumOf { piece -> piece.text.count(Char::isLetter) } >= 2 }.map { label ->
        CoverUnit(label.joinToString(" ") { it.text }, label.map(::boxOf).reduce(CoverBox::union), lineHeight, prompt = true)
    }
    return units.takeIf { it.isNotEmpty() }
}

/**
 * The rows of one block as labels of their own when they are a list ("Vigor / Mind / Endurance", "Level /
 * Runes Held"): two rows or more, each a few words starting with a capital or a digit, none ending a sentence
 * or carrying one on ("Follow the plane" / "to the airport" stays one text), of one size and left edge, most
 * with a value beside them among [others] (the boxes of the screen's other lines). Null when they are no list.
 */
fun listRowUnits(lines: List<CoverWordLine>, others: List<CoverBox> = emptyList()): List<CoverUnit>? {
    if (lines.size < 2) return null
    val rows = lines.sortedBy { it.line.box.top }
    for ((index, row) in rows.withIndex()) {
        val text = row.line.text.trim()
        val words = text.split(Regex("\\s+")).filter { word -> word.any(Char::isLetterOrDigit) }
        if (words.isEmpty() || words.size > ScreenLegend.LIST_ROW_WORDS) return null
        val first = text.firstOrNull(Char::isLetterOrDigit) ?: return null
        if (first.isLowerCase()) return null
        if (LIST_SENTENCE_END.containsMatchIn(text)) return null
        if (words.last().lowercase() in LIST_JOINERS || (index > 0 && words.first().lowercase() in LIST_JOINERS)) return null
        // An instruction ("Hold L2 to aim" / "Press R2 to shoot") is no list: it keeps its icons and pack line.
        if (words.any { it.lowercase().trim(',', '.') in LIST_CONTROL_VERBS }) return null
        // Rows of one list stand one under the other.
        if (index > 0 && row.line.box.top < rows[index - 1].line.box.centerY) return null
    }
    // A list's rows are of one size and start at one left edge; a product's label (RIMM / PAINT / READY TO USE)
    // or a sign is mixed sizes, centred.
    val heights = rows.map { it.line.box.height }
    if (heights.max() > heights.min() * LIST_HEIGHT_RATIO) return null
    val lineHeight = heights.sorted()[heights.size / 2]
    if (rows.maxOf { it.line.box.left } - rows.minOf { it.line.box.left } > lineHeight * LIST_LEFT_LINES) return null
    // A list's rows name values beside them ("Vigor 15", "Level 9", "Attack Type Stab"): at least half the rows have
    // text right of them on the same line. A sign's lines ("RACE FANS / WELCOME", "No Waiting / No Checks") and a
    // phone's tiles ("Reminders / 7 Notifications") have none and stay one text.
    val valued = rows.count { row ->
        val box = row.line.box
        others.any { other -> other.left >= box.right && abs(other.centerY - box.centerY) <= box.height * LIST_ROW_CENTER }
    }
    if (valued * 2 < rows.size) return null
    // Not prompt labels: a row a pack line matches still gets the game's button icons put back into its translation.
    return rows.map { row -> CoverUnit(row.line.text.trim(), row.line.box, row.line.box.height) }
}

/**
 * [line] without an icon read in front of it ("R Character Status", "mn Base Stats", "? Defense Power",
 * "/ Attack Power"): a sign, a lower-case scrap or a lone capital, before a capitalised word. Its box loses
 * the icon too. Real short words stay ("A New Hope", "VS Strike", "No. Held", "1 Passive Effects").
 */
fun withoutLeadingIcon(line: CoverWordLine): CoverWordLine {
    val words = line.words
    if (words.size < 2) return line
    val first = words[0].text
    val next = words[1].text
    if (next.firstOrNull()?.isUpperCase() != true || next.count(Char::isLetter) < 2) return line
    val icon = when {
        first.none(Char::isLetterOrDigit) -> true
        // "mn", "x": lower-case scraps. "Ha", "Ga" may be words ("Ha I'll try not to"): they stay.
        first.length <= 2 && first.all(Char::isLowerCase) && first !in SHORT_WORDS -> true
        // "R", "J", "P": one capital that is no word ("A", "I" are).
        first.length == 1 && first[0].isUpperCase() && first !in setOf("A", "I") -> true
        else -> false
    }
    if (!icon) return line
    val kept = words.drop(1)
    return CoverWordLine(CoverLine(kept.joinToString(" ") { it.text }, kept.map { it.box }.reduce(CoverBox::union)), kept)
}

private const val LIST_HEIGHT_RATIO = 1.5f
private const val LIST_LEFT_LINES = 1f
private const val LIST_ROW_CENTER = 0.5f
private val LIST_CONTROL_VERBS = setOf(
    "press", "hold", "tap", "use", "release", "toggle", "push", "pull", "mash", "rotate", "swipe", "click", "aim",
)
/**
 * [line] without the numbers at its edges ("SCORE 51", "SCORE 53/ 100", "68% Accuracy"): a counter beside a
 * label changes every second and OCR reads it with the label now and then, so the label kept being translated
 * again ("PUAN 51", "PUAN 52" …) and its cover hid the game's live number under an old one (GTA 6, iPad, 15 Dec).
 * The label alone is covered; the number stays as the game shows it. A line without two letters stays as it is.
 */
fun withoutEdgeNumbers(line: CoverWordLine): CoverWordLine {
    // A measure on its own ("251 ft", "12:00 pm") is one thing: its unit must not stay alone ("Turn Right ft").
    if (isMeasureOrTime(line.line.text)) return line
    val kept = withoutEdgeNumberWords(line.words)
    if (kept === line.words) return line
    return CoverWordLine(CoverLine(kept.joinToString(" ") { it.text }, kept.map { it.box }.reduce(CoverBox::union)), kept)
}

/**
 * [words] without the numbers at their edges, or [words] itself when there are none, when nothing else would be
 * left (fewer than two letters) or when the words are a measure with its unit ([isMeasureOrTime]).
 */
fun withoutEdgeNumberWords(words: List<CoverWord>): List<CoverWord> {
    if (words.size < 2 || isMeasureOrTime(words.joinToString(" ") { it.text })) return words
    fun number(word: CoverWord) = word.text.none(Char::isLetter) && (word.text.any(Char::isDigit) || word.text.trim() in EDGE_NUMBER_SIGNS)
    var first = 0
    var last = words.lastIndex
    while (first < last && number(words[first])) first++
    while (last > first && number(words[last])) last--
    if (first == 0 && last == words.lastIndex) return words
    val kept = words.subList(first, last + 1)
    // A unit left alone ("ft", "km") is no label: the measure stays whole.
    if (kept.sumOf { word -> word.text.count(Char::isLetter) } < 2 || isMeasureOrTime("1 " + kept.joinToString(" ") { it.text })) return words
    return kept
}

private val EDGE_NUMBER_SIGNS = setOf("/", "%")
private val LIST_SENTENCE_END = Regex("""[.!?;,…]\s*$""")
private val LIST_JOINERS = setOf("to", "and", "or", "for", "the", "a", "an", "of", "with", "then", "in", "on", "at", "by", "from")

/** One- and two-letter words that start a heading for real. */
private val SHORT_WORDS = setOf(
    "a", "i", "an", "at", "as", "be", "by", "do", "go", "he", "hi", "if", "in", "is", "it", "me", "my", "no", "of",
    "oh", "ok", "on", "or", "so", "to", "up", "us", "we", "mr", "ms", "dr", "st", "mt", "vs", "tv", "hp", "fp", "mp",
    "xp", "sp", "ap", "lv", "uk", "us", "pc", "ps",
)

