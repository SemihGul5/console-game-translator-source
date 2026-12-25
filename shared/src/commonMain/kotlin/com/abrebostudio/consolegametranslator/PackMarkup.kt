package com.abrebostudio.consolegametranslator

/**
 * A pack text without the game files' own codes, which the game never shows: "[FORMAT_TETRA_GOLD_BOLD]" (Far Cry 6),
 * "[beat]" and "[&sigh]" (Assassin's Creed), "<size=…>", "<li>", "<button=triangle>". Words in brackets a game does
 * show stay ("[laughs]", "<via radio>", "[interact]"). A text of nothing but codes stays as it is.
 * Every row of a pack passes here, so a text without a code costs only a look for its first character.
 */
fun withoutPackMarkup(text: String): String {
    val coded = text.indexOf('[') >= 0 || text.indexOf('<') >= 0
    if (!coded && !text.contains(BUTTON_STAND_IN)) return text
    val plain = DELAY_DIRECTIVE.replace(text, "")
    var result = STYLE_CODE.replace(plain, "")
    // "[BUTTON] tuşuna bas": "bu tuşa bas", where the button's picture goes (insertButtonIcons).
    result = CODED_BUTTON.replace(result) { "bu " + BUTTON_NOUNS.getValue(it.groupValues[1]) }
    result = BARE_BUTTON.replace(result, " ")
    result = GAME_CODE.replace(result, " ")
    if (result == plain) return plain
    return result.replace(SPACE_RUN, " ").trim().ifEmpty { plain }
}

private val DELAY_DIRECTIVE = Regex("""\[delay:\s*-?\d+(?:\.\d+)?\]""", RegexOption.IGNORE_CASE)

/** Codes around words, removed without a trace: "Avcı [B]Kulübesinde[/B]" keeps its spacing. */
private val STYLE_CODE = Regex(
    """\[/?FORMAT_[A-Z0-9_]+\]|</>|</?(?:[ubi]|size|colou?r|font|HiddenLore)(?:\s*=[^<>]*|\s+\w+\s*=[^<>]*)?\s*/?>""",
    RegexOption.IGNORE_CASE)

/** What a pack writes for a button the English shows as a picture. */
private const val BUTTON_STAND_IN = "ilgili tuş"
private const val BUTTON_CODE = """(?:<(?:button\s*=|InputAction\s)[^<>]*>|\[(?:BUTTON|DÜĞME)\]|\bilgili tuş)"""
private val BUTTON_NOUNS = mapOf("tuşuna" to "tuşa", "tuşunu" to "tuşu", "tuşuyla" to "tuşla", "tuşunun" to "tuşun",
    "düğmesine" to "düğmeye", "düğmesini" to "düğmeyi", "düğmesiyle" to "düğmeyle", "düğmesinin" to "düğmenin")
private val CODED_BUTTON = Regex(BUTTON_CODE + """\s+(""" + BUTTON_NOUNS.keys.joinToString("|") + """)(?!\p{L})""")
private val BARE_BUTTON = Regex(BUTTON_CODE + """(?!\p{L})""")

/** Codes standing for a pause, a sound, a line break or a number: a space is left. */
private val GAME_CODE = Regex(
    """</?(?:br|li|p)\s*/?>|<[A-Za-z][\w\-]*(?:\s+\w+)?\s*=[^<>]*>|\[beat\]|\[/?&[^\[\]()]*[\])]""",
    RegexOption.IGNORE_CASE)
private val SPACE_RUN = Regex(" {2,}")
