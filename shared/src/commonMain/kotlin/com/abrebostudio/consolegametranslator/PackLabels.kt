package com.abrebostudio.consolegametranslator

/** Labels of a menu checked against the game's pack, and names on the game's map (GTA 6, 25 Dec log). */

/**
 * [line] as the label the pack knows, when OCR read more than the label: its icon as letters ("ASTEAL THE COQUETTE DIO",
 * "BD Join Billy on a Job", "IARANDY'S WISH LIST"), a model's number as letters ("DIO" for "D10"), or, on a [mapPage],
 * what the map writes beside it ("Piccia Furia West Vice Dale County"). Nothing is changed unless the rest is a whole
 * row of the pack and the line itself is none; the box loses what is no part of the label.
 */
fun asPackLabel(line: CoverWordLine, memory: GameTranslationMemory, mapPage: Boolean): CoverWordLine {
    val words = line.words
    if (words.size !in 2..MAX_LABEL_WORDS || SENTENCE_END.containsMatchIn(line.line.text) || isUiCommand(line.line.text) ||
        memory.isLabel(words)) return line
    val starts = ArrayList<List<CoverWord>>()
    starts += words
    // The icon as a word of its own ("A STEAL…", "8D Join…"), or glued to the first word by one or two letters.
    if (words.size > 2 && words[0].text.length <= 2 && (words[0].text == "A" || words[0].text.lowercase() !in ICON_LIKE_WORDS)) starts += words.drop(1)
    for (count in 1..2) withoutFirstLetters(words[0], count, words.drop(1))?.let { starts += listOf(it) + words.drop(1) }
    for (start in starts) {
        if (start !== words && memory.isLabel(start)) return lineOf(start)
        val numbered = start.map { word -> word.copy(text = lettersAsNumber(word.text)) }
        if (numbered != start && memory.isLabel(numbered)) return lineOf(numbered)
    }
    if (!mapPage) return line
    // A list's row the game cuts off at the panel's edge.
    if (line.line.text.any(Char::isLowerCase)) for (from in starts) {
        // The arrow behind such a row ("Meditate Around Leor >") is no word of it.
        val start = from.dropLastWhile { word -> word.text.none(Char::isLetterOrDigit) }
        if (start.isEmpty()) continue
        val whole = memory.cutLabel(start.joinToString(" ") { it.text })?.split(Regex("\\s+")) ?: continue
        if (whole.size == start.size) return lineOf(start.zip(whole) { word, text -> word.copy(text = text) })
    }
    for (start in starts) for (cut in 1..minOf(MAX_MAP_WORDS, start.size - 2)) {
        val front = start.dropLast(cut)
        if (isMapScrap(start.takeLast(cut), memory) && memory.isLabel(front)) return lineOf(front)
        val back = start.drop(cut)
        if (!isMapScrap(start.take(cut), memory)) continue
        if (memory.isLabel(back)) return lineOf(back)
        // Both at once: "atsonBay AOcelot Jugular".
        for (count in 1..2) withoutFirstLetters(back[0], count, back.drop(1))?.let { first ->
            (listOf(first) + back.drop(1)).takeIf(memory::isLabel)?.let { return lineOf(it) } }
    }
    return line
}

private fun GameTranslationMemory.isLabel(words: List<CoverWord>): Boolean {
    if (words.size < 2) return false
    val match = findExact(words.joinToString(" ") { it.text }) ?: return false
    return match.matchType == "exact" && !SENTENCE_END.containsMatchIn(match.source)
}

/** What the map writes: a place's name, or letters that are no word of the game ("VAaCitv", "etnty"). */
private fun isMapScrap(words: List<CoverWord>, memory: GameTranslationMemory): Boolean =
    isMapPlaceName(words.joinToString(" ") { it.text }) || words.all { word ->
        word.text.filter(Char::isLetter).let { it.length >= 3 && !memory.knowsWord(it) } }

private fun lineOf(words: List<CoverWord>) =
    CoverWordLine(CoverLine(words.joinToString(" ") { it.text }, words.map { it.box }.reduce(CoverBox::union)), words)

/**
 * [word] without [count] letters an icon was read as. Where the word itself starts the line's [others] tell by the width of
 * their letters: a card's portrait is wider than a list's icon ("RScOPE OUT THE BANK": the cover reached into the face).
 */
private fun withoutFirstLetters(word: CoverWord, count: Int, others: List<CoverWord>): CoverWord? {
    val rest = word.text.drop(count)
    if (rest.length < 3 || !rest[0].isLetterOrDigit()) return null
    fun width(text: String) = ScreenLabelRoom.textWidth(text) - ScreenLabelRoom.textWidth("")
    val scales = others.filter { it.text.length >= 3 }.map { it.box.width / width(it.text) }.sorted()
    if (scales.isNotEmpty()) {
        val left = word.box.right - width(rest) * scales[scales.size / 2] * LETTERS_MARGIN
        return CoverWord(rest, word.box.copy(left = left.coerceIn(word.box.left, word.box.right)))
    }
    val share = GLUED_ICON_WIDTH / (GLUED_ICON_WIDTH + width(rest))
    return CoverWord(rest, word.box.run { copy(left = left + width * share) })
}

/** "DIO", "DI0" → "D10": a capital and then only letters that look like digits. Other words stay. */
private fun lettersAsNumber(word: String): String =
    if (!NUMBER_AS_LETTERS.matches(word)) word
    else word.take(1) + word.drop(1).map { when (it) { 'I', 'l', '|' -> '1'; 'O', 'o' -> '0'; else -> it } }.joinToString("")

/**
 * The name of a place written on the map, also misread ("Salton Memorial lsland", "North Mariana ounty", "Port Viee ty",
 * "West Vice pale County", "South Vice-DaleCounty"). Only for a page known as the map: elsewhere [isPlaceName] decides.
 */
fun isMapPlaceName(text: String): Boolean {
    if (isPlaceName(text)) return true
    if (isUiCommand(text) || SENTENCE_END.containsMatchIn(text)) return false
    val all = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val words = if (all.size >= 3 && all.first().length <= 2) all.drop(1) else all
    if (words.size !in 2..MAX_MAP_WORDS + 1 || words.first().firstOrNull()?.isUpperCase() != true) return false
    val low = words.map { it.lowercase().trim('.', '-') }
    if (low.any { it in SENTENCE_WORDS } || low.first() in PLACE_TASK_VERBS || low.first() == "unknown") return false
    if (words.size <= 3 && low.first() in MAP_FIRST_WORDS && words.all { word -> word.all { it.isLetter() || it in "'’-." } }) return true
    val last = low.last().filter(Char::isLetter)
    return MAP_LAST_WORDS.any { last.endsWith(it) || last.length >= 5 && boundedLevenshteinDistance(last, it, 1) <= 1 }
}

/**
 * One word of a place's name the map writes, also misread ("City", "Citv", "ounty"): the rest of the name was read apart or
 * not at all. No label of the map is one of these.
 */
fun isMapNameWord(text: String): Boolean {
    val word = text.trim().lowercase().trim('.', '-')
    return word.length >= 3 && word.all(Char::isLetter) &&
        MAP_NAME_WORDS.any { it == word || it.length >= 4 && boundedLevenshteinDistance(word, it, 1) <= 1 }
}

/** A piece of a name the map writes ("ate", "etnty", "atsonBay"): one word that starts in lower case; no label does. */
fun isMapPiece(text: String): Boolean = text.trim().let { ' ' !in it && it.firstOrNull()?.isLowerCase() == true }

/**
 * [lines] of a map page without what the map writes in front of a card's line ("VICE-DALE COL on Waxman Island."): the
 * line right above starts further right, exactly where one of this line's words does.
 */
fun withoutMapInFront(lines: List<Pair<Int, CoverWordLine>>, aspect: Float): List<Pair<Int, CoverWordLine>> = lines.map { (part, read) ->
    var line = read
    val box = line.line.box
    val above = lines.map { it.second.line.box to it.second.words.size }.filter { (other, count) ->
        count >= CARD_LINE_WORDS && other.left - box.left > box.height / aspect * CARD_INDENT_LINES &&
            box.top - other.bottom in -box.height * 0.5f..box.height * CARD_NEXT_LINES }.minByOrNull { box.top - it.first.bottom }?.first
        ?: return@map part to line
    // Both read as one word ("COLon Waxman Island."): the card's part starts where its other lines do.
    line.words.indexOfFirst { above.left > it.box.left && above.left < it.box.right && GLUED_CAPITALS.matches(it.text) }.takeIf { it >= 0 }?.let { index ->
        val word = line.words[index]
        val capitals = word.text.takeWhile(Char::isUpperCase)
        val parts = listOf(CoverWord(capitals, word.box.copy(right = above.left)), CoverWord(word.text.drop(capitals.length), word.box.copy(left = above.left)))
        line = lineOf(line.words.take(index) + parts + line.words.drop(index + 1))
    }
    val from = line.words.indices.drop(1).firstOrNull { index ->
        kotlin.math.abs(line.words[index].box.left - above.left) <= box.height / aspect * CARD_EDGE_LINES } ?: return@map part to read
    val front = line.words.take(from).joinToString(" ") { it.text }
    val back = line.words.drop(from).joinToString(" ") { it.text }
    // The map's own: big capitals before a sentence in small letters, or a place's name.
    if (!(front.none(Char::isLowerCase) && front.count(Char::isLetter) >= 3 && back.any(Char::isLowerCase)) && !isMapPlaceName(front)) return@map part to read
    // The map's letters are larger and made the whole row's box tall: the card's line is as high as the one above and starts
    // under it, or it would not go on with that sentence.
    val rest = lineOf(line.words.drop(from))
    val own = rest.line.box
    val top = maxOf(own.centerY - above.height / 2, above.bottom - above.height * 0.1f)
    val fitted = own.copy(left = above.left, top = top, bottom = top + above.height)
    part to CoverWordLine(rest.line.copy(box = fitted), rest.words.map { it.copy(box = it.box.copy(top = fitted.top, bottom = fitted.bottom)) })
}

/**
 * A business's or a building's own name on the map ("Fleeca Bank", "Ajax Gym Deli/Cafe", "Vice City Hospital"): the pack
 * translates its kind and leaves the name in front ("Fleeca Bankası"). Without a name in front ("Community Center", "Mod
 * Shop") it is a kind of place like any label, and a job there ("Ajax Gym Job") is a mission.
 */
fun GameTranslationMemory.namesABusiness(read: String): Boolean {
    val match = labelOr(findExact(read), read) ?: return false
    if (match.matchType !in WHOLE_ROW_TYPES || SENTENCE_END.containsMatchIn(match.source)) return false
    val words = match.source.trim().split(Regex("\\s+"))
    val low = words.map { it.lowercase() }
    if (words.size !in 2..7 || low.first() in PLACE_TASK_VERBS || low.any { it in SENTENCE_WORDS && it != "the" } || low.last() in MISSION_LAST_WORDS) return false
    val name = if (low.first() == "the") low[1] else low.first()
    val translated = match.target.trim().lowercase().split(Regex("\\s+")).let { if (it.first() == "the") it.drop(1) else it }
    return name.count(Char::isLetter) >= 2 && translated.firstOrNull() == name &&
        words.flatMap { it.lowercase().split('/') }.any { it in BUSINESS_KINDS }
}

/** A whole row as read; the last two when its rows disagree on the translation ("Fleeca Bank"). */
private val WHOLE_ROW_TYPES = setOf("exact", "context_exact", "common_exact")
private val MISSION_LAST_WORDS = setOf("job", "jobs", "heist", "robbery", "membership", "member", "score", "plan", "list",
    "challenge", "run", "trial", "race")
private val BUSINESS_KINDS = setOf("gym", "bar", "club", "hotel", "hotels", "motel", "restaurant", "cafe", "diner", "grill", "store", "shop",
    "salon", "spa", "barber", "pharmacy", "clinic", "hospital", "bank", "casino", "theater", "dealership", "garage", "studio", "gallery",
    "museum", "church", "school", "market", "mart", "pawn", "jewelry", "customs", "auto", "autos", "center", "tower", "towers", "condos",
    "condominiums", "apartments", "plaza", "mall", "lounge", "pub", "tattoo", "laundromat", "cinema", "stadium", "arena", "marina", "farm",
    "farms", "park", "pier", "gas", "resort", "suites", "inn", "building", "house", "warehouse", "range")

/**
 * A car's name in a list or a card's title on the map ("Pfister Growler", "8Ascot Paragon", "GROTTI MONSTER"): it starts
 * with its maker's. Never translated there, also when the pack does ("Grotti Canavar").
 */
fun isVehicleName(text: String): Boolean {
    val words = text.trim().split(Regex("\\s+")).dropWhile { word -> word.count(Char::isLetter) < 3 && word.length <= 2 }
    if (words.size !in 2..6 || SENTENCE_END.containsMatchIn(text) || words.drop(1).any { it.lowercase() in SENTENCE_WORDS }) return false
    val maker = words.first().lowercase().filter(Char::isLetter)
    // Also with an icon's letter in front ("8Ascot") or a letter of its own lost ("Pegasi", "Scot").
    return CAR_MAKERS.any { maker.endsWith(it) && maker.length - it.length <= 1 ||
        it.length >= 5 && maker.length == it.length - 1 && boundedLevenshteinDistance(maker, it, 1) <= 1 } && words[1].first().let { it.isUpperCase() || it.isDigit() }
}

/** GTA's car makers; no word of a mission's title among them ("Western", "Obey"). */
private val CAR_MAKERS = setOf("albany", "annis", "ascot", "asterope", "benefactor", "bravado", "buckingham", "cheval", "declasse",
    "dewbauchee", "dinka", "enus", "gallivanter", "grotti", "imponte", "invetero", "karin", "lampadati", "maibatsu", "nagasaki",
    "ocelot", "pegassi", "pfister", "piccia", "principe", "progen", "schyster", "shitzu", "truffade", "übermacht", "ubermacht", "vapid", "vulcar")

private const val MAX_LABEL_WORDS = 9
private const val MAX_MAP_WORDS = 5
private const val GLUED_ICON_WIDTH = 1.1f
private const val LETTERS_MARGIN = 1.04f
private const val CARD_LINE_WORDS = 3
private const val CARD_INDENT_LINES = 1.5f
private const val CARD_NEXT_LINES = 1.3f
private const val CARD_EDGE_LINES = 0.4f
private val SENTENCE_END = Regex("[.!?…,:]\\s*$")
private val GLUED_CAPITALS = Regex("[A-Z]{2,}[a-z]{2,}")
private val NUMBER_AS_LETTERS = Regex("[A-Z][IlO0o1|]{1,3}")

/** Two letters that are a word in front of a label ("NO ENTRY", "MY CAR"), no icon. */
private val ICON_LIKE_WORDS = setOf("a", "i", "an", "at", "as", "be", "by", "do", "go", "he", "if", "in", "is", "it", "me", "my", "no",
    "of", "on", "or", "so", "to", "up", "us", "we", "mr", "ms", "dr", "st", "mt", "vs", "tv", "el", "la", "le", "de", "sw", "nw", "se", "ne")
private val SENTENCE_WORDS = setOf("the", "a", "an", "of", "in", "on", "at", "to", "from", "for", "with", "and", "or", "is", "are", "your", "you")
private val MAP_NAME_WORDS = setOf("city", "vice", "county", "island", "islands", "beach", "bay", "ocean", "north", "south")
private val MAP_FIRST_WORDS = setOf("port", "lake", "isla")
private val MAP_LAST_WORDS = setOf("county", "island", "islands", "ocean", "restaurant", "hospital", "casino")
