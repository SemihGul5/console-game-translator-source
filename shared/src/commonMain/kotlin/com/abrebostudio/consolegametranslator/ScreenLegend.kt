package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max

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
                else pieces += LegendPiece(word.substring(0, colon), index, 0f, buttonShare(word, colon), button = true)
                pieces += LegendPiece(word.substring(colon + 1), index, labelStart(word, colon), 1f, button = false)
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

/** Where in [word]'s box its button ends and its label starts: a colon is narrow, a button's ring wide. */
private fun buttonShare(word: String, colon: Int): Float = (if (colon == 0) 0f else BUTTON_WIDTH) / wordWidth(word, colon)
private fun labelStart(word: String, colon: Int): Float =
    ((if (colon == 0) 0f else BUTTON_WIDTH) + COLON_WIDTH) / wordWidth(word, colon)
private fun wordWidth(word: String, colon: Int): Float = (if (colon == 0) 0f else BUTTON_WIDTH) + COLON_WIDTH +
    ScreenLabelRoom.textWidth(word.substring(colon + 1)) - ScreenLabelRoom.textWidth("")
/** In font sizes. */
private const val BUTTON_WIDTH = 0.8f
private const val COLON_WIDTH = 0.25f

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

/**
 * The menu's look from where its text stands ([lines]: text and frame box), also with
 * [ScreenScan.Look.menuBackdrop] only. Pages whose words are the game's own (Wolverine's "TECHNIQUES" and
 * "GALLERY", COD WWII's "MODIFY EQUIPMENT", Dark Souls III's question) were taken for the game world: their
 * headings in capitals were dropped as signs. Any of:
 * - shoulder buttons at both ends of a tab bar in the frame's upper part ("L1 … R1");
 * - two buttons' labels side by side at the frame's bottom ([bottomButtonLabels]: "SHOW PREVIEW ⊗ EQUIP   ◯ CLOSE",
 *   "Select … Back"). One above the other they are the GTA 6 phone's ("SCROLL" over "EXIT"), no menu;
 * - the two answers of a question side by side ("YES   NO");
 * - two pad letters, each before its own label ("B BACK", "Y MORE...", Mafia III);
 * - a list ([menuListHits]: Far Cry 5's tutorials, FF7 Remake's manual);
 * - headings in capitals, each over its own sentence ([headingHits]: Far Cry 6's amigo page).
 */
fun menuPlacedHits(lines: List<Pair<String, CoverBox>>): Boolean {
    fun words(text: String) = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    // A tab bar's shoulder buttons: alone on their line, or at its outer end ("L1 MATCH", "SETTINGS R1").
    val top = lines.filter { (_, box) -> box.centerY <= TAB_BAR_BOTTOM }
    fun edge(word: String?) = word?.trim { !it.isLetterOrDigit() }?.uppercase()
    for ((left, right) in SHOULDER_BUTTONS) {
        val lefts = top.filter { (text, _) -> edge(words(text).firstOrNull()) == left }
        val rights = top.filter { (text, _) -> edge(words(text).lastOrNull()) == right }
        if (lefts.any { (_, a) -> rights.any { (_, b) ->
                abs(a.centerY - b.centerY) <= maxOf(a.height, b.height) && b.right - a.left >= TAB_BAR_WIDTH } }) return true
    }
    val legend = bottomButtonLabels(lines)
    if (legend.any { (label, box) -> legend.any { (other, beside) ->
            other != label && abs(box.centerY - beside.centerY) <= maxOf(box.height, beside.height) * 0.5f } }) return true
    if (menuListHits(lines) || headingHits(lines) >= MENU_HEADINGS) return true
    if (lines.mapNotNull { (text, _) -> padLetterLabel(text) }.let { pads ->
            pads.distinctBy { it.first }.size >= 2 && pads.distinctBy { it.second }.size >= 2 }) return true
    fun answer(word: String) = lines.filter { (text, _) -> menuKey(text) == word }.map { it.second }
    return answer("yes").any { yes -> answer("no").any { no -> abs(yes.centerY - no.centerY) <= yes.height * 0.5f } }
}

/**
 * A list of short rows at one left edge: [LIST_ROWS] of them evenly apart, or [LEGEND_LIST_ROWS] in any spacing when a
 * button's label stands at the frame's bottom ("(B) BACK", "R3 Sort").
 */
private fun menuListHits(lines: List<Pair<String, CoverBox>>): Boolean {
    val legend = lines.filter { line -> bottomButtonLabels(listOf(line)).isNotEmpty() }
    // The GTA 6 phone's buttons, one above the other: its chats and contacts are lists too, but no menu's.
    if (legend.any { (text, a) -> menuKey(text).startsWith("scroll") && legend.any { (_, b) -> b.top > a.centerY && a.overlapsHorizontally(b) } }) return false
    val button = lines.any { line -> bottomButtonLabels(listOf(line)).isNotEmpty() &&
        line.first.trim().split(Regex("\\s+")).any(::isIconMisread) }
    val rows = lines.filter { (text, box) -> box.height > 0f && text.any(Char::isLetterOrDigit) &&
        text.trim().split(Regex("\\s+")).size <= LIST_ROW_MOST_WORDS && !LIST_SENTENCE_END.containsMatchIn(text) &&
        text.first(Char::isLetterOrDigit).let { !it.isLowerCase() } && !LIST_SENTENCE_INSIDE.containsMatchIn(text) }
    return rows.any { (_, first) ->
        val column = rows.filter { (_, box) -> abs(box.left - first.left) <= first.height * FRAME_HEIGHT_TO_WIDTH * LIST_COLUMN_LINES &&
            maxOf(box.height, first.height) <= minOf(box.height, first.height) * LIST_HEIGHT_RATIO }.sortedBy { it.second.centerY }
        if (column.size < LEGEND_LIST_ROWS) return@any false
        if (button && column.count { (text, _) -> text.count(Char::isLetter) >= 3 && text.count { it == ' ' } < ScreenLegend.LIST_ROW_WORDS } >= LEGEND_LIST_ROWS) return@any true
        val gaps = column.zipWithNext { a, b -> b.second.centerY - a.second.centerY }
        // The longest run of rows one pitch apart; a row OCR missed breaks it.
        var run = 1
        var longest = 1
        for ((index, gap) in gaps.withIndex()) {
            run = when {
                gap < first.height * LIST_PITCH_LINES -> 1
                index > 0 && run > 1 && abs(gap - gaps[index - 1]) <= gap * LIST_PITCH_SLACK -> run + 1
                else -> 2
            }
            longest = maxOf(longest, run)
        }
        longest >= LIST_ROWS
    }
}

/** The Xbox pad's letter and the known label behind it, a line of nothing else: "B BACK" is B and "back". */
private fun padLetterLabel(text: String): Pair<Char, String>? {
    val words = text.trim().split(Regex("\\s+"))
    if (words.size !in 2..4 || words[0].length != 1 || words[0][0] !in "ABXY") return null
    return uiCommandKey(words.drop(1).joinToString(" "))?.let { words[0][0] to it }
}

/** How many headings in capitals stand right over a sentence that starts at their left edge. */
private fun headingHits(lines: List<Pair<String, CoverBox>>): Int = lines.count { (text, box) ->
    text.count(Char::isLetter) >= 4 && text.none(Char::isLowerCase) && lines.any { (sentence, under) ->
        !isMenuLabelLine(sentence) && under.top - box.bottom in 0f..box.height * HEADING_GAP_LINES &&
            abs(under.left - box.left) <= box.height * FRAME_HEIGHT_TO_WIDTH * LIST_COLUMN_LINES }
}

private val LIST_SENTENCE_INSIDE = Regex("""\p{Ll}[.!?,] """)
private const val FRAME_HEIGHT_TO_WIDTH = 9f / 16f
private const val LIST_ROWS = 6
private const val LEGEND_LIST_ROWS = 4
private const val LIST_ROW_MOST_WORDS = 5
private const val LIST_COLUMN_LINES = 0.5f
private const val LIST_PITCH_LINES = 1.3f
private const val LIST_PITCH_SLACK = 0.12f
private const val MENU_HEADINGS = 2
private const val HEADING_GAP_LINES = 1.5f

/**
 * The buttons' labels at the frame's bottom, each with the box of its line: known interface words, each a line or a
 * piece of one between its buttons ("SHOW PREVIEW ⊗ EQUIP", "SELECT X"). A phone call's answers are none.
 */
fun bottomButtonLabels(lines: List<Pair<String, CoverBox>>): List<Pair<String, CoverBox>> =
    lines.filter { (_, box) -> box.centerY >= LEGEND_TOP }.flatMap { (text, box) ->
        val pieces = ArrayList<MutableList<String>>().apply { add(ArrayList()) }
        for (word in text.trim().split(Regex("\\s+"))) if (isIconMisread(word)) pieces.add(ArrayList()) else pieces.last().add(word)
        pieces.mapNotNull { piece -> uiCommandKey(piece.joinToString(" ")) }.filter { it !in PHONE_CALL_WORDS }.map { it to box }
    }

private val SHOULDER_BUTTONS = listOf("L1" to "R1", "L2" to "R2", "LB" to "RB", "LT" to "RT")
private val PHONE_CALL_WORDS = setOf("decline", "answer", "hang up", "accept")
/** A tab bar stands above this share of the frame and is at least this wide. */
private const val TAB_BAR_BOTTOM = 0.2f
private const val TAB_BAR_WIDTH = 0.14f
/** A menu's button legend stands below this share of the frame. */
private const val LEGEND_TOP = 0.85f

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
fun withoutLeadingIcon(line: CoverWordLine, menu: Boolean = false): CoverWordLine {
    if (menu) withoutGluedIcon(line)?.let { return it }
    val words = line.words
    if (words.size < 2) return line
    val first = words[0].text
    val next = words[1].text
    // "S $14,890 - Collectibles to sell": the money's icon.
    val beforeMoney = menu && first.length == 1 && !first[0].isDigit() && MONEY.containsMatchIn(next)
    if (!beforeMoney && (next.firstOrNull()?.isUpperCase() != true || next.count(Char::isLetter) < 2)) return line
    val icon = beforeMoney || when {
        first.none(Char::isLetterOrDigit) -> true
        // "<0>": an objective's diamond (007 First Light).
        BRACKETED_ICON.matches(first) -> true
        // "mn", "x": lower-case scraps. "Ha", "Ga" may be words ("Ha I'll try not to"): they stay.
        first.length <= 2 && first.all(Char::isLowerCase) && first !in SHORT_WORDS -> true
        // "R", "J", "P": one capital that is no word ("A", "I" are).
        first.length == 1 && first[0].isUpperCase() && first !in setOf("A", "I") -> true
        // "A Set Materia", "A View Objective": a button (Δ) before what it does.
        menu && first == "A" && startsButtonLabel(words.drop(1).map { it.text }) -> true
        // "A Open": the same button beside a door, outside any menu.
        first == "A" && isUiCommand(words.drop(1).joinToString(" ") { it.text }) -> true
        // "TR Scroll", "Re Sort", "On Change Category": a stick or a shoulder button before a known label.
        menu && first.length <= 2 && isUiCommand(words.drop(1).joinToString(" ") { it.text }) && !isUiCommand(line.line.text) -> true
        else -> false
    }
    if (!icon) return line
    val kept = words.drop(1)
    return CoverWordLine(CoverLine(kept.joinToString(" ") { it.text }, kept.map { it.box }.reduce(CoverBox::union)), kept)
}

private val BRACKETED_ICON = Regex("""<\S?>""")
private val MONEY = Regex("""^[$€£]\d""")

/** An icon glued to the first word ("YAttack", "UKids on Patrol", "aRoche"): cut off by the letters' widths, or null. */
private fun withoutGluedIcon(line: CoverWordLine): CoverWordLine? {
    val first = line.words.firstOrNull() ?: return null
    // A lock before a known tab ("aMAP").
    val lock = line.words.size == 1 && first.text.length > 3 && first.text.first().isLowerCase() &&
        first.text.drop(1).all(Char::isUpperCase) && isUiCommand(first.text)
    if (!lock && (!GLUED_ICON.matches(first.text) || first.text.first() in "iIeE" || line.words.size == 1 && first.text.length < 5)) return null
    val label = first.text.drop(1)
    val icon = ICON_WIDTH / (ICON_WIDTH + ScreenLabelRoom.textWidth(label) - ScreenLabelRoom.textWidth(""))
    val kept = listOf(CoverWord(label, first.box.run { copy(left = left + width * icon) })) + line.words.drop(1)
    return CoverWordLine(CoverLine(kept.joinToString(" ") { it.text }, kept.map { it.box }.reduce(CoverBox::union)), kept)
}

private val GLUED_ICON = Regex("[+*>•]\\p{Lu}\\p{L}{2,}|\\p{Lu}\\p{Lu}\\p{Ll}{2,}|\\p{Ll}\\p{Lu}\\p{Ll}{2,}")
/** An icon and the gap behind it, in font sizes. */
private const val ICON_WIDTH = 1.1f

/**
 * A row of buttons and their labels at the frame's bottom, read as one line ("O Full View Control Scheme A Revert Settings",
 * "Re Sort O Prioritize Equipped Gear Weapon Upgrade Settings"): a label each, the buttons left visible, or null.
 */
fun bottomLegendUnits(line: CoverWordLine): List<CoverUnit>? {
    if (line.line.box.centerY < LEGEND_TOP || LIST_SENTENCE_END.containsMatchIn(line.line.text)) return null
    val labels = splitCoverPrompts(listOf(line), everyRowIsLabel = true).prompts
    if (labels.size < 2) return null
    // The first label's own button may be read as two letters.
    return labels.map { label ->
        val rest = label.text.substringAfter(' ')
        if (label.text.substringBefore(' ').length > 2 || !startsButtonLabel(rest.split(' '))) return@map label
        val words = line.words.filter { it.box.left >= label.box.left && it.box.right <= label.box.right }.drop(1)
        if (words.isEmpty()) label else label.copy(text = rest, box = words.map { it.box }.reduce(CoverBox::union))
    }
}

/** [words] say what a button does ("Set Materia", "Revert Settings"). */
fun startsButtonLabel(words: List<String>): Boolean = words.firstOrNull()?.firstOrNull()?.isUpperCase() == true &&
    (words.first().lowercase() in BUTTON_ACTIONS || isUiCommand(words.joinToString(" ")))

private val BUTTON_ACTIONS = setOf("set", "view", "revert", "select", "equip", "unequip", "remove", "add", "reset", "restore", "switch",
    "toggle", "sort", "skip", "exit", "confirm", "cancel", "enable", "disable", "accept", "apply", "save", "load", "delete", "inspect",
    "compare", "prioritize", "customize")

/**
 * [line] with the box of its first word completed: beside an icon OCR sees a word's box start late, over its second letter
 * ("Upgrading" from the "p", FF7 Remake), and the first letter stayed beside the translation. The other words tell how wide it is.
 */
fun withWholeFirstWord(line: CoverWordLine): CoverWordLine {
    val first = line.words.firstOrNull() ?: return line
    val rest = line.words.drop(1)
    fun plain(text: String) = ScreenLabelRoom.textWidth(text) - ScreenLabelRoom.textWidth("")
    if (first.text.count(Char::isLetter) < 4 || rest.sumOf { word -> word.text.count(Char::isLetter) } < 4) return line
    val scale = rest.sumOf { it.box.width.toDouble() }.toFloat() / rest.sumOf { plain(it.text).toDouble() }.toFloat()
    val missing = plain(first.text) * scale - first.box.width
    val high = first.box.height * FRAME_HEIGHT_TO_WIDTH
    if (missing < high * CUT_LETTER_LINES || missing > high * CUT_MOST_LINES) return line
    val whole = first.copy(box = first.box.copy(left = max(0f, first.box.left - missing)))
    return CoverWordLine(line.line.copy(box = line.line.box.union(whole.box)), listOf(whole) + rest)
}

private const val CUT_LETTER_LINES = 0.3f
private const val CUT_MOST_LINES = 1.2f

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
    // Inside names ("Club / de Fútbol.").
    "de", "la", "el", "al", "le", "du", "da", "en", "am", "pm",
)

