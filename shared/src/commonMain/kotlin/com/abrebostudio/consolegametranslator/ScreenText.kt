package com.abrebostudio.consolegametranslator

/**
 * "Ekran yazılarını otomatik çevir": the rest of the game's screen text (a
 * mission objective, a help box or button prompt, item and HUD labels) read
 * by an OCR area of its own over the whole frame, outside the user's areas.
 *
 * Idea from CouchSubs (AGPL; no code taken): screen text is sorted into kinds
 * the user switches on one by one ("Görev ve hedef yazısı", "Yardım kutuları
 * ve tuş ipuçları", "Menüler", "Diğer ekran yazıları"). Menus: see MenuText.
 *
 * Covers reach the TV with the receivers' existing cover protocol under the
 * extra subtitle style [AREA] (the subtitle area's look), so TV app 1.0.5 and
 * later draw them without an update.
 */
object ScreenText {
    /** The whole frame; text inside the user's own areas stays theirs. */
    val REGION: FloatArray get() = floatArrayOf(0f, 0f, 1f, 1f)

    /** Original picture, a read every ~0.7 s: screen text stays put for a while. */
    val SETTINGS = OcrRegionSettings(
        sampleRateHz = 1.5,
        preprocessingMode = 0,
        dialogueFilter = false,
        captureScale = 1f,
        holdMillis = 2500L,
        autoHideMillis = 2000L,
        coverEnglish = true,
    )

    /** While a menu is up (MenuText) the screen is read faster: menus change with each button press. */
    val MENU_SETTINGS = SETTINGS.copy(sampleRateHz = 3.0)

    /** A short menu label off a flat panel (a place name on the map) needs this much ink contrast. */
    const val MENU_PANEL_INK = 60

    /** Subtitle style (and covers' area) of screen text on the receivers. */
    const val AREA = 9

    /** Receivers know areas 0..11; 9 is taken when the user has more areas. */
    const val MAX_USER_REGIONS = 9

    /** A block whose centre is this close inside a user's area belongs to that area. */
    const val USER_AREA_MARGIN = 0.005f

    /** A help box: this many words, or two sentences, is more than an objective or a label. */
    const val HELP_WORDS = 8

    /** An objective is short: a verb and what to do it to. */
    const val MISSION_MAX_WORDS = 9
}

enum class ScreenTextKind { MISSION, HELP, MENU, OTHER }

/** Which kinds the user wants translated (the setting's check boxes). */
data class ScreenTextOptions(
    val mission: Boolean = true,
    val help: Boolean = true,
    val menu: Boolean = true,
    val other: Boolean = true,
) {
    fun allows(kind: ScreenTextKind) = when (kind) {
        ScreenTextKind.MISSION -> mission
        ScreenTextKind.HELP -> help
        ScreenTextKind.MENU -> menu
        ScreenTextKind.OTHER -> other
    }

    val any get() = mission || help || menu || other
}

private val SCREEN_WORD = Regex("[\\p{L}\\p{N}'’]+")

/**
 * Controller buttons as OCR spells them in prompts ("Hold L2 to aim", "Press (X)").
 * A single letter counts only in brackets: "A" and "O" are words too.
 */
private val SCREEN_BUTTON = Regex(
    "(^|[\\s(\\[])(L1|L2|L3|R1|R2|R3|LB|RB|LT|RT|LS|RS|OPTIONS|TOUCHPAD|Δ|△|□|○|◯|✕)(?=$|[\\s)\\].,:])" +
        "|[(\\[](X|A|B|Y|O)[)\\]]",
)

/** Words that start a button prompt or a hint. */
private val SCREEN_PROMPT_VERBS = setOf(
    "press", "hold", "tap", "use", "mash", "release", "toggle", "push", "pull", "rotate", "move", "aim", "flick",
)

/** Verbs objectives start with ("Follow the plane", "Approach the horse", "Get in the Speedboat"). */
private val SCREEN_MISSION_VERBS = setOf(
    "approach", "follow", "get", "go", "find", "reach", "return", "head", "meet", "lose", "escape", "kill",
    "take", "deliver", "drive", "collect", "defend", "chase", "enter", "leave", "wait", "talk", "speak", "pick",
    "destroy", "survive", "locate", "climb", "investigate", "steal", "search", "board", "park", "fly",
    "swim", "ride", "protect", "eliminate", "defeat", "hide", "loot", "rob", "grab", "bring", "track",
    "catch", "evade", "stop", "help", "rescue", "save", "break", "open", "cross", "travel",
    "sell", "buy", "visit", "explore", "clear", "hunt", "fish", "retrieve", "secure", "plant", "place",
)

/**
 * The kind of one block of screen text ([lines] in reading order).
 * [hasButtonIcon]: a controller glyph stands between or beside its words.
 */
fun screenTextKind(lines: List<String>, hasButtonIcon: Boolean = false): ScreenTextKind {
    val text = lines.joinToString(" ") { it.trim() }.trim()
    val words = SCREEN_WORD.findAll(text).map { it.value }.filter { word -> word.any(Char::isLetter) }.toList()
    if (words.isEmpty()) return ScreenTextKind.OTHER
    val first = words.first().lowercase()
    val sentences = Regex("[.!?](\\s|$)").findAll(text).count()
    val buttonWord = SCREEN_BUTTON.containsMatchIn(text)
    // "Hold L2 to aim", "Press [X] to open the door", a tip of two sentences.
    if (hasButtonIcon || (first in SCREEN_PROMPT_VERBS && (buttonWord || words.size >= 3)) ||
        (buttonWord && words.size >= 3) || words.size >= ScreenText.HELP_WORDS || sentences >= 2)
        return ScreenTextKind.HELP
    // "Follow the plane", "Approach the horse.": one short imperative line, not shouted.
    val shouted = words.count { it.length >= 2 && it == it.uppercase() } * 2 > words.size
    if (words.size in 2..ScreenText.MISSION_MAX_WORDS && first in SCREEN_MISSION_VERBS && !shouted &&
        words.first().first().isUpperCase() && ':' !in text.substringBefore(' '))
        return ScreenTextKind.MISSION
    return ScreenTextKind.OTHER
}

/** Whether [box] (frame) stands inside one of the user's [areas] ([left, top, width, height]). */
fun insideUserArea(box: CoverBox, areas: List<FloatArray>, margin: Float = ScreenText.USER_AREA_MARGIN): Boolean =
    areas.any { area ->
        area.size >= 4 &&
            box.centerX in (area[0] - margin)..(area[0] + area[2] + margin) &&
            box.centerY in (area[1] - margin)..(area[1] + area[3] + margin)
    }
