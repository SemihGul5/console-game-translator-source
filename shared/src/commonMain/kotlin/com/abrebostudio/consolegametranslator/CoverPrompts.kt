package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.min

/** One recognized word, mapped into the frame. */
data class CoverWord(val text: String, val box: CoverBox)

/** One OCR line for the cover mode with its words (empty when OCR gave no word boxes). */
data class CoverWordLine(val line: CoverLine, val words: List<CoverWord>)

/** Button-prompt labels covered one by one, and every other line for [groupCoverUnits]. */
class CoverPromptSplit(val prompts: List<CoverUnit>, val rest: List<CoverLine>)

/**
 * A row of controller prompts ("PHOTO STUDIO [□]   SELECT [X]   BACK [O]") is a
 * list of separate labels, each with its button drawn beside it. In the cover
 * mode each label gets its own translation over its own English, and the
 * game's buttons stay visible between them: no icon is cut out or redrawn.
 *
 * A row is split where a wide gap (a button) or a button misread as a token
 * ("O", "(R1", "%") separates its words. It counts as a prompt row only when it
 * has at least two labels, each of at most [MAX_PROMPT_WORDS] words, and no
 * label continues a sentence across a button ("Hold [L3] to view…" stays one
 * line, so its translation keeps Turkish word order).
 *
 * With [everyRowIsLabel] (a HUD area, not a subtitle strip) a short row is a
 * label on its own too ("CHEMICALS [X]" above "TAUNT [□]"): each row gets its
 * own cover the size of its English instead of one box over the whole stack.
 * Only rows that look like labels count: upper-case text, or a row with a
 * button. Ordinary sentence-case rows (a phone message or notification wrapped
 * into short lines) stay lines, so [groupCoverUnits] joins them into one
 * paragraph that is looked up and translated as a whole, not line by line.
 */
fun splitCoverPrompts(lines: List<CoverWordLine>, everyRowIsLabel: Boolean = false): CoverPromptSplit {
    val usable = lines.filter { it.line.text.isNotBlank() && it.line.box.height > 0f }
    val rows = ArrayList<MutableList<CoverWordLine>>()
    for (line in usable.sortedBy { it.line.box.centerY }) {
        val row = rows.lastOrNull()?.takeIf { row ->
            val first = row.first().line.box
            abs(first.centerY - line.line.box.centerY) <= min(first.height, line.line.box.height) * SAME_ROW_CENTER_LINES
        }
        if (row != null) row.add(line) else rows.add(mutableListOf(line))
    }
    val prompts = ArrayList<CoverUnit>()
    val rest = ArrayList<CoverLine>()
    for (row in rows) {
        val labels = promptLabels(row, everyRowIsLabel)
        if (labels == null) rest += row.map { it.line } else prompts += labels
    }
    return CoverPromptSplit(prompts, rest)
}

/** The "&" of a title ("Wanted & Heat"), not a button read as one: letters close by on both sides, no button's action after it. */
private fun joinsWords(words: List<CoverWord>, index: Int, lineHeight: Float): Boolean {
    if (words[index].text != "&" || index == 0 || index == words.lastIndex) return false
    val before = words[index - 1]
    val after = words[index + 1]
    return before.text.count(Char::isLetter) >= 2 && after.text.count(Char::isLetter) >= 2 &&
        words[index].box.left - before.box.right < lineHeight * PROMPT_GAP_LINES &&
        after.box.left - words[index].box.right < lineHeight * PROMPT_GAP_LINES &&
        !startsButtonLabel(words.drop(index + 1).take(2).map { it.text })
}

private fun promptLabels(row: List<CoverWordLine>, single: Boolean): List<CoverUnit>? {
    if (row.any { it.words.isEmpty() }) return null
    val words = row.flatMap { it.words }.filter { it.text.isNotBlank() && it.box.width > 0f && it.box.height > 0f }
        .map(::withoutGluedButton).sortedBy { it.box.left }
    if (words.isEmpty() || (words.size < 2 && !single)) return null
    if (PROMPT_SPEAKER_LABEL.containsMatchIn(words.joinToString(" ") { it.text })) return null
    val lineHeight = words.map { it.box.height }.sorted()[words.size / 2]
    val segments = ArrayList<List<CoverWord>>()
    var current = ArrayList<CoverWord>()
    var previous: CoverWord? = null
    for ((index, word) in words.withIndex()) {
        // In a row of labels also a lone letter before the next one's action ("Control Scheme A Revert Settings",
        // "Change Level L Current Position").
        val button = isIconMisread(word.text) && !(single && joinsWords(words, index, lineHeight)) || single && index in 1 until words.lastIndex && word.text.length == 1 &&
            word.text[0].isUpperCase() && word.text != "I" && words[index + 1].text.first().isUpperCase() &&
            (word.text != "A" || startsButtonLabel(words.drop(index + 1).take(2).map { it.text }))
        if (button) {
            if (current.isNotEmpty()) segments += current
            current = ArrayList()
        } else {
            val gap = previous?.let { word.box.left - it.box.right } ?: 0f
            if (current.isNotEmpty() && gap >= lineHeight * PROMPT_GAP_LINES) {
                segments += current
                current = ArrayList()
            }
            current += word
        }
        previous = word
    }
    if (current.isNotEmpty()) segments += current
    // A counter beside a label in the row ("SCORE" "63/ 100"): the label alone, the game's number left visible.
    val labels = segments.map(::withoutEdgeButtons).map(::withoutEdgeNumberWords)
        .filter { segment -> segment.any { word -> word.text.count(Char::isLetter) >= 2 } }
    if (labels.isEmpty()) return null
    // One short row of a HUD area: the whole row (without button tokens) is one label.
    fun wholeRow(): List<CoverUnit>? {
        // Several pieces that read as one sentence across a button stay a line,
        // so no cover is drawn over the button between them.
        if (!single || labels.size != 1) return null
        val kept = labels.single()
        if (kept.size > MAX_PROMPT_WORDS) return null
        if (PROMPT_SENTENCE_PUNCTUATION.containsMatchIn(kept.joinToString(" ") { it.text })) return null
        val hadButton = kept.size < words.size
        if (!hadButton && !isLabelCase(kept)) return null
        return listOf(label(kept, lineHeight))
    }
    if (labels.size < 2 || labels.any { it.size > MAX_PROMPT_WORDS }) return wholeRow()
    // A sentence carried across a button: a later label starting in lower case or
    // with a joining word, or an earlier one ending with one or being a bare verb.
    if (labels.drop(1).any { label ->
            val first = label.first().text
            first.firstOrNull(Char::isLetter)?.isLowerCase() == true || first.lowercase() in PROMPT_JOINERS
        }) return wholeRow()
    if (labels.dropLast(1).any { label ->
            label.last().text.lowercase() in PROMPT_JOINERS ||
                (label.size == 1 && label[0].text.lowercase() in PROMPT_VERBS)
        }) return wholeRow()
    return labels.map { label(it, lineHeight) }
}

/**
 * The units that together show one pack line the whole area matched ([source]),
 * joined into one: a notification or tip split at its icon, or a label row that
 * is really the start of a sentence, is covered and translated as one text.
 * A unit belongs to the line when nearly all of its words are in it; nothing
 * changes unless the units that belong hold most of the line, and a single
 * unit takes the line only when it is not a button label.
 * Returns the units (the joined one where its first part stood) and the joined unit.
 */
fun joinUnitsOfPackLine(units: List<CoverUnit>, source: String): Pair<List<CoverUnit>, CoverUnit?> {
    val sourceWords = coverWords(source)
    if (units.isEmpty() || sourceWords.size < 2) return units to null
    val sourceSet = sourceWords.toSet()
    val members = units.filter { unit ->
        val words = coverWords(unit.text)
        words.isNotEmpty() && words.count { it in sourceSet } * 10 >= words.size * 8
    }
    if (members.isEmpty() || (members.size == 1 && members.single().prompt)) return units to null
    // Another speaker's line is its own subtitle, never part of this one.
    if (members.sortedBy { it.box.top }.drop(1).any { PROMPT_SPEAKER_LABEL.containsMatchIn(it.text) }) return units to null
    val covered = members.flatMap { coverWords(it.text) }.filter { it in sourceSet }.toSet()
    if (covered.size * 10 < sourceSet.size * 6) return units to null
    val ordered = members.sortedWith(compareBy<CoverUnit> { it.box.top }.thenBy { it.box.left })
    val joined = CoverUnit(
        text = ordered.joinToString(" ") { it.text.trim() },
        box = members.map { it.box }.reduce(CoverBox::union),
        lineHeight = members.map { it.lineHeight }.sorted()[members.size / 2],
    )
    val first = units.indexOfFirst { it in members }
    val result = units.filterNot { it in members }.toMutableList()
    result.add(first.coerceAtMost(result.size), joined)
    return result to joined
}

/** The sender's name above a phone message or notification, kept apart from the message. */
data class SenderHeader(val line: CoverLine, val name: String)

/**
 * The top line of a HUD area when it is a sender's name over a message
 * ("Donnie" above "Good work covering with Brian b4. …"): one to three words,
 * starting upper case but not all capitals, no punctuation, with a longer line
 * right under it. A contact icon read into the name ("3Donnie", "S Burned Man")
 * and a time beside it ("2:59") are dropped; a time row above it is skipped.
 */
fun senderHeader(lines: List<CoverLine>): SenderHeader? {
    val rows = lines.filter { it.text.isNotBlank() && it.box.height > 0f && it.text.count(Char::isLetter) >= 2 }
        .sortedBy { it.box.top }
    val first = rows.firstOrNull() ?: return null
    val name = senderName(first.text) ?: return null
    // The message starts on a later row; a time or icon beside the name is not it.
    val below = rows.drop(1).firstOrNull { it.box.top >= first.box.centerY } ?: return null
    // The message's own size: the middle height of its rows (one row of small letters, "gooood.", reads short).
    val message = rows.drop(1).filter { row ->
        row.box.top >= first.box.centerY && row.box.top - first.box.bottom <= first.box.height * MESSAGE_ROWS_LINES &&
            row.box.overlapsHorizontally(first.box)
    }.map { it.box.height }.sorted()
    val messageHeight = message.getOrNull(message.size / 2) ?: below.box.height
    return if (isMessageUnder(first.box, first.box.height, below.box, messageHeight, below.text, name)) SenderHeader(first, name) else null
}

/**
 * The same as [senderHeader] for the units a HUD area was split into: the top
 * unit (a name read as a short label beside its contact icon included) over a
 * message unit. Returns the unit and the name.
 */
fun senderUnit(units: List<CoverUnit>): Pair<CoverUnit, String>? {
    val sorted = units.sortedBy { it.box.top }
    val first = sorted.firstOrNull() ?: return null
    val name = senderName(first.text) ?: return null
    val below = sorted.drop(1).firstOrNull { !it.prompt && it.box.top >= first.box.centerY } ?: return null
    return if (isMessageUnder(first.box, first.lineHeight, below.box, below.lineHeight, below.text, name)) first to name else null
}

/** [text] reads like a person's or contact's name ("Burned Man", "Donnie"), the way [senderHeader] takes one. */
fun isNameLike(text: String): Boolean = senderName(text) != null

/** [text] as a sender's name without icon scraps and a time beside it, or null when it is no name. */
private fun senderName(text: String): String? {
    val tokens = text.trim().split(' ').filter(String::isNotBlank).toMutableList()
    // An icon read as a scrap: no letter, a button token, or one lone character ("S", "p").
    while (tokens.size > 1 && (tokens.first().none(Char::isLetter) || isIconMisread(tokens.first()) ||
            tokens.first().count(Char::isLetterOrDigit) <= 1)) tokens.removeAt(0)
    while (tokens.size > 1 && tokens.last().none(Char::isLetter)) tokens.removeAt(tokens.size - 1)
    val name = tokens.joinToString(" ").replace(LEADING_NON_LETTERS, "")
    val words = name.split(' ').filter(String::isNotBlank)
    if (words.isEmpty() || words.size > 3 || name.any { it in HEADER_PUNCTUATION }) return null
    // Every word of a name starts with a capital ("Burned Man"); "Inspect the chemicals" is no name.
    if (words.any { word -> !word.first().isUpperCase() } || name.count(Char::isLetter) < 2) return null
    if (name.filter(Char::isLetter).all(Char::isUpperCase)) return null
    return name
}

/**
 * A message right under a name: close below it, beside it horizontally, and
 * longer, or an amount ("$15,000 Pending" under "Burned Man").
 */
private fun isMessageUnder(name: CoverBox, lineHeight: Float, message: CoverBox, messageLineHeight: Float, text: String,
    shown: String): Boolean =
    // A box's title is written larger than its text ("High Points" over its tip, AC Valhalla): it is translated.
    // A sender's name stands as large as the message or smaller (GTA 6's notifications and chats).
    lineHeight <= messageLineHeight * SENDER_MAX_HEIGHT_RATIO &&
    message.top - name.bottom <= lineHeight * SENDER_GAP_LINES && message.overlapsHorizontally(name) &&
        (text.trim().length >= shown.length * 2 || (text.trim().length >= shown.length && text.any(Char::isDigit)))

private const val SENDER_GAP_LINES = 2.5f
/** A name taller than its message's rows by more than this is a title, not a sender. */
private const val SENDER_MAX_HEIGHT_RATIO = 1.2f
/** The message under a name: its rows within this many of the name's heights. */
private const val MESSAGE_ROWS_LINES = 4f

/**
 * [text] without [name] at its start ("Donnie, az önce …" -> "Az önce …"), the
 * rest starting upper case in [locale]; null when [text] does not start with it.
 */
fun withoutLeadingName(text: String, name: String, locale: PlatformLocale): String? {
    val match = Regex("^\\s*" + Regex.escape(name) + "(?![\\p{L}\\p{N}])[\\s,:;–—-]*", RegexOption.IGNORE_CASE)
        .find(text) ?: return null
    val rest = text.substring(match.range.last + 1)
    if (rest.isBlank()) return null
    return rest.replaceFirstChar { if (it.isLowerCase()) it.titlecaseIn(locale) else it.toString() }
}

private val LEADING_NON_LETTERS = Regex("^[^\\p{L}]+")
private const val HEADER_PUNCTUATION = ".!?…,;:"

/** Lower-case words of at least two letters or digits; button tokens drop out. */
private fun coverWords(text: String): List<String> =
    COVER_WORD.findAll(text.lowercase()).map { it.value }.filter { it.length >= 2 }.toList()

private val COVER_WORD = Regex("""[\p{L}\p{N}]+""")

/** Mostly upper-case letters, as HUD labels are ("FINAL CHAPTER", "SEE A DOCTOR"). */
private fun isLabelCase(words: List<CoverWord>): Boolean {
    val letters = words.sumOf { word -> word.text.count(Char::isLetter) }
    val upper = words.sumOf { word -> word.text.count(Char::isUpperCase) }
    return letters > 0 && upper * 10 >= letters * 7
}

/**
 * A button OCR read as a lone character at a label's edge ("CHEMICALS? A" for
 * the triangle, "RECENTER 3" for R3, "PHOTO STUDIO O"): dropped, so neither the
 * translation nor the cover box includes the button. One-letter words inside a
 * label ("SEE A DOCTOR") stay, and so does a title's "A" ("A Glimmer of Hope").
 */
private fun withoutEdgeButtons(label: List<CoverWord>): List<CoverWord> {
    var kept = label
    fun lone(word: CoverWord) = word.text.count(Char::isLetterOrDigit) <= 1
    while (kept.size > 1 && lone(kept.last())) kept = kept.dropLast(1)
    while (kept.size > 1 && lone(kept.first()) && !(kept.size > 2 && kept[0].text == "A" && kept[1].text.first().isUpperCase() &&
            kept.any { word -> word.text.any(Char::isLowerCase) } && !startsButtonLabel(kept.drop(1).map { it.text }))) kept = kept.drop(1)
    return kept
}

/**
 * A button glued to the end of a word by OCR ("MARKER\"O", "KYLE(O",
 * "KYLE()"): the word keeps its letters and its box is cut back in proportion.
 */
private fun withoutGluedButton(word: CoverWord): CoverWord {
    val text = word.text
    val cut = text.indexOfFirst { it in GLUED_BUTTON_START }.takeIf { it >= 2 } ?: return word
    if (text.substring(cut).count(Char::isLetterOrDigit) > 2 || text.substring(0, cut).count(Char::isLetter) < 2) return word
    val kept = cut.toFloat() / text.length
    return CoverWord(text.substring(0, cut), word.box.copy(right = word.box.left + word.box.width * kept))
}

/**
 * [line] without the button glued to its last word, a button label of the map: neither its text nor its box has the
 * button any more. OCR's box of such a line also starts late, over the first letter.
 */
fun withoutGluedMapButton(line: CoverWordLine): CoverWordLine {
    val last = line.words.lastOrNull() ?: return line
    // The stick's icon read as two letters ("2D VIEW SR").
    if (last.text.length <= 2 && line.words.size in 2..3 && isMapCommand(line.words.dropLast(1).joinToString(" ") { it.text })) {
        val words = line.words.dropLast(1)
        return CoverWordLine(CoverLine(words.joinToString(" ") { it.text }, words.map { it.box }.reduce(CoverBox::union)), words)
    }
    val command = GLUED_MAP_BUTTON.matchEntire(last.text)?.groupValues?.get(1) ?: return line
    if (!line.line.text.trim().endsWith(last.text)) return line
    val right = last.box.left + last.box.width * command.length / last.text.length
    val words = line.words.dropLast(1) + CoverWord(command, last.box.copy(right = right))
    val before = last.box.height * GLUED_LEFT_SHARE
    fun CoverBox.earlier() = copy(left = (left - before).coerceAtLeast(0f))
    return CoverWordLine(
        line.line.copy(text = line.line.text.trim().removeSuffix(last.text) + command, box = line.line.box.copy(right = right).earlier()),
        words.mapIndexed { index, word -> if (index == 0) word.copy(box = word.box.earlier()) else word })
}

/** The map's button labels with the button's letter and what OCR made of its ring ("DESTINATIONA", "RECENTERLic"). */
private val GLUED_MAP_BUTTON = Regex("^(RECENTER|MARKER|DESTINATION)[ABXYLRO0]\\p{L}{0,2}[)\\]]?$")
private const val GLUED_LEFT_SHARE = 0.25f

private fun label(words: List<CoverWord>, lineHeight: Float) = CoverUnit(
    text = words.joinToString(" ") { it.text },
    box = words.map { it.box }.reduce(CoverBox::union),
    lineHeight = lineHeight,
    prompt = true,
)

/**
 * A controller button that OCR turned into a token: no letters or digits
 * ("%", "©"), a bracketed scrap ("(R1", "[O]"), a lone "O"/"X", or a button
 * code ("R1", "L2").
 */
fun isIconMisread(token: String): Boolean {
    val value = token.trim()
    if (value.none(Char::isLetterOrDigit) || isShoulderPair(value)) return true
    val core = value.trim('(', ')', '[', ']', '{', '}', '<', '>', '|')
    if (core.none(Char::isLetterOrDigit)) return true
    if (value.first() in "([{<") return core.length <= 3
    if (core.length == 1 && core[0].uppercaseChar() in "OX0") return true
    return BUTTON_CODE.matches(core.uppercase())
}

private const val SAME_ROW_CENTER_LINES = 0.5f
private const val PROMPT_GAP_LINES = 0.9f
private const val MAX_PROMPT_WORDS = 4
/** A shoulder button or stick alone ("L1", "R3", "LB"). */
fun isButtonCode(text: String): Boolean = BUTTON_CODE.matches(text.trim { !it.isLetterOrDigit() })

private val BUTTON_CODE = Regex("[LRG][1-3]|[LR][BT]")
// A short HUD row ending with "?" or "!" is still a label (a dialogue choice).
private val PROMPT_SENTENCE_PUNCTUATION = Regex("""[.…;]""")
private const val GLUED_BUTTON_START = "\"“”([{<"
private val PROMPT_SPEAKER_LABEL = Regex("""^\s*[-–—]?\s*\p{Lu}[\p{L}\p{N} .’'&-]{0,24}:\s*\S""")
private val PROMPT_JOINERS = setOf("to", "and", "or", "for", "the", "a", "of", "with", "then", "while", "into", "onto")
private val PROMPT_VERBS = setOf("press", "hold", "tap", "use", "push", "pull", "release", "click", "mash", "rotate", "swipe")

