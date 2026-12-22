package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max

/** A recognized word's box, relative to the OCR crop (0..1 on each axis). */
data class SceneTextWord(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerY get() = (top + bottom) / 2f
    val height get() = bottom - top
}

/**
 * One OCR line as the scene-text check sees it. Coordinates are relative to the
 * crop; [angle] is the recognizer's line angle in degrees; [confidence] is the
 * mean word confidence, or a negative value when the recognizer gave none.
 */
data class SceneTextLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val angle: Float,
    val confidence: Float,
    val words: List<SceneTextWord>,
)

/**
 * Where a block sits in the whole video frame (0..1, from the top-left), and the
 * height of one of its lines on the same scale.
 */
data class ScenePlacement(val centerX: Float, val centerY: Float, val lineHeight: Float)

/** Maps a block's crop-relative lines into the frame; [region] is the crop's [left, top, width, height]. */
fun scenePlacement(lines: List<SceneTextLine>, region: FloatArray): ScenePlacement? {
    if (lines.isEmpty() || region.size < 4 || region[2] <= 0f || region[3] <= 0f) return null
    val top = lines.minOf { it.top }
    val bottom = lines.maxOf { it.bottom }
    val left = lines.minOf { it.left }
    val right = lines.maxOf { it.right }
    val lineHeight = lines.map { it.bottom - it.top }.sorted()[lines.size / 2]
    return ScenePlacement(
        centerX = region[0] + (left + right) / 2f * region[2],
        centerY = region[1] + (top + bottom) / 2f * region[3],
        lineHeight = lineHeight * region[3],
    )
}

/**
 * A subtitle-shaped OCR area: horizontally centred in the frame and wide. A
 * phone screen at the side or a mission box in a corner is not; its short UI
 * lines ("Lucia", "Messages") and small, less certain text are real content.
 * [region] is the area's [left, top, width, height] in the frame.
 */
fun isSubtitleShapedRegion(region: FloatArray): Boolean =
    region.size >= 4 && region[2] >= MIN_SUBTITLE_REGION_WIDTH &&
        abs(region[0] + region[2] / 2f - 0.5f) <= MAX_SUBTITLE_REGION_OFFSET

/**
 * Text that belongs to the game world (licence plates, shop signs, shirts,
 * posters) is not a subtitle even when it passes through the subtitle area.
 * Returns why an OCR block is such scene text, or null when it may be a subtitle.
 *
 * Shape rules (tilt, plate code) apply in every OCR area. The low-confidence and
 * short-label rules apply only in a subtitle-shaped area ([subtitleRegion]); a
 * phone or mission area keeps its short UI lines. The short-label rule uses the
 * block's place in the whole frame ([placement]), never in the user's crop,
 * whose middle is usually exactly where subtitles are; heights where this
 * session already read certain subtitles ([band]) are exempt.
 * A block that starts with a speaker label is always kept.
 */
fun sceneTextReason(
    lines: List<SceneTextLine>,
    placement: ScenePlacement? = null,
    band: SubtitleBand? = null,
    subtitleRegion: Boolean = true,
): String? {
    val text = lines.joinToString(" ") { it.text.trim() }.trim()
    if (text.isEmpty() || SCENE_SPEAKER_LABEL.containsMatchIn(text)) return null
    if (lines.any(::isTiltedLine)) return "tilted"
    if (isPlateLike(lines)) return "plate"
    if (!subtitleRegion) return null
    // A plate read with a symbol for a letter ("FX1% 73B", "FX1$73B") or with a car's badge
    // beside it ("PENUMBAA FX1$73B"), and a badge alone ("PENUMBAA", "SCHAFTER"), only in the
    // subtitle strip: the back of a car in front (iPad, GTA 6, 21 Dec 2026).
    if (lines.size == 1 && isPlateNumberLine(lines[0].text)) return "plate"
    // A plate read without its digits ("DID LRR" for "D1D LRR", 30 Nov log) and a sign of short
    // upper-case lines ("RACE FANS / WELCOME") only in the subtitle strip: menus and HUD prompts elsewhere look alike.
    if (lines.size == 1 && isLetterPlate(lines[0].text)) return "plate"
    if (isSignLines(lines)) return "sign"
    if (isLowConfidenceFragment(lines, text)) return "low_confidence"
    if (placement != null && isShortSceneLabel(lines, text, placement, band)) return "short_scene_label"
    // A badge alone, also at the subtitles' own height (the car's back sits in the strip).
    if (placement != null && lines.size == 1 && isBadgeWord(lines[0].text)) return "badge"
    if (placement != null && lines.size == 1 && isCapsSign(lines[0].text)) return "caps_sign"
    return null
}

/**
 * A sign, shirt or poster seen straight on: one short line (at most three words)
 * without sentence punctuation, away from the frame's top and bottom subtitle
 * strips and not at a height where this session read a certain subtitle.
 * Apostrophes do not count as punctuation ("Frank's Autocare").
 */
fun isShortSceneLabel(
    lines: List<SceneTextLine>,
    text: String,
    placement: ScenePlacement,
    band: SubtitleBand?,
): Boolean {
    if (lines.size != 1) return false
    if (SCENE_WORD.findAll(text).count() !in 1..MAX_LABEL_WORDS) return false
    if (SCENE_SENTENCE_PUNCTUATION.containsMatchIn(text) || ':' in text) return false
    if (placement.centerY <= SUBTITLE_EDGE_BAND || placement.centerY >= 1f - SUBTITLE_EDGE_BAND) return false
    return band?.contains(placement) != true
}

/**
 * A certain subtitle, whose height is remembered: a speaker-labelled block, or a
 * horizontally centred block of at least four words with dialogue punctuation.
 */
fun isCertainSubtitle(lines: List<SceneTextLine>, placement: ScenePlacement): Boolean {
    val text = lines.joinToString(" ") { it.text.trim() }.trim()
    if (SCENE_SPEAKER_LABEL.containsMatchIn(text)) return true
    return SCENE_WORD.findAll(text).count() >= MIN_CERTAIN_WORDS &&
        SCENE_SENTENCE_PUNCTUATION.containsMatchIn(text) &&
        abs(placement.centerX - 0.5f) <= CENTERED_DISTANCE
}

/**
 * Heights (frame-relative) where this session read certain subtitles. Each game
 * keeps its subtitles in one place; a short line there ("Let's go") is dialogue,
 * not a sign. Forgotten when the OCR areas change.
 */
class SubtitleBand(private val capacity: Int = BAND_CAPACITY) {
    private val heights = ArrayDeque<ScenePlacement>()

    @Synchronized fun contains(placement: ScenePlacement): Boolean = heights.any { near(it, placement) }

    @Synchronized fun remember(placement: ScenePlacement) {
        heights.removeAll { near(it, placement) }
        heights.addLast(placement)
        while (heights.size > capacity) heights.removeFirst()
    }

    @Synchronized fun clear() = heights.clear()

    private fun near(known: ScenePlacement, placement: ScenePlacement) =
        abs(known.centerY - placement.centerY) <= max(known.lineHeight, placement.lineHeight) * BAND_MARGIN_LINES
}

/**
 * Subtitles are drawn horizontally. Perspective text (a plate on a passing car,
 * a sign seen from the side) is rotated: the recognizer reports an angle, the
 * word centres drift one way along the line, or the line's box is much taller
 * than its words.
 */
fun isTiltedLine(line: SceneTextLine): Boolean {
    if (line.text.count(Char::isLetterOrDigit) >= MIN_TILT_CHARACTERS && abs(line.angle) >= TILT_ANGLE_DEGREES) return true
    val words = line.words.filter { it.height > 0f }
    if (words.size < 2) return false
    val wordHeight = words.map { it.height }.sorted()[words.size / 2]
    if (wordHeight <= 0f) return false
    if (line.bottom - line.top > wordHeight * TILT_BOX_HEIGHT_RATIO) return true
    if (words.size < 3) return false
    val ordered = words.sortedBy { it.left }
    val drift = ordered.last().centerY - ordered.first().centerY
    if (abs(drift) < wordHeight * TILT_DRIFT_WORD_HEIGHTS) return false
    // One direction only: recognizer jitter moves boxes a little both ways.
    val tolerance = wordHeight * TILT_JITTER_WORD_HEIGHTS
    return ordered.zipWithNext().all { (a, b) ->
        val step = b.centerY - a.centerY
        if (drift > 0) step >= -tolerance else step <= tolerance
    }
}

/**
 * A licence plate: short upper-case lines, no sentence punctuation, and one line
 * that is a letter/digit code ("8ZJK 264", "LEO-4821"). A state name above the
 * code ("LEONIDA") belongs to the same plate.
 */
fun isPlateLike(lines: List<SceneTextLine>): Boolean {
    if (lines.isEmpty() || lines.size > MAX_PLATE_LINES) return false
    val texts = lines.map { zeroAsLetter(it.text.trim()) }.filter { it.isNotEmpty() }
    if (texts.isEmpty()) return false
    if (texts.any { value -> value.any(Char::isLowerCase) || SCENE_SENTENCE_PUNCTUATION.containsMatchIn(value) }) return false
    if (texts.any { it.split(SCENE_WHITESPACE).size > MAX_PLATE_TOKENS }) return false
    return texts.any(::isPlateCode)
}

/** "STUNT SP0TS" (a list's heading, GTA 6): a zero inside a word beside another whole word is an "O"; a plate stands alone. */
fun zeroAsLetter(text: String): String =
    if ('0' !in text || text.split(SCENE_WHITESPACE).none { word -> word.length >= 4 && word.all(Char::isLetter) }) text
    else ZERO_IN_WORD.replace(text, "O")

private val ZERO_IN_WORD = Regex("""(?<=\p{Lu}{2})0(?=\p{Lu}{2})""")

/**
 * A plate number on one line, as OCR reads it: at most three tokens of
 * upper-case letters and digits once the marks OCR puts for a letter or at the
 * plate's edge are dropped ("FX1% 73B", "FX1$73B", "HV85.", "PENUMBAA FX1$73B"),
 * one of them with both a letter and a digit. Lower case ("855, on scene now.")
 * and four or more words ("I NEED 50 GRAND") stay subtitles. Idea from CouchSubs
 * (SceneText.isPlateNumber, #1411; no code taken).
 */
fun isPlateNumberLine(text: String): Boolean {
    if (text.any(Char::isLowerCase)) return false
    val tokens = text.trim().split(SCENE_WHITESPACE).map { token -> token.filter(Char::isLetterOrDigit) }.filter(String::isNotEmpty)
    if (tokens.isEmpty() || tokens.size > MAX_PLATE_TOKENS) return false
    if (tokens.any { token -> !token.all { it in 'A'..'Z' || it in '0'..'9' } }) return false
    return tokens.any { token -> token.any { it in 'A'..'Z' } && token.any { it in '0'..'9' } } &&
        tokens.sumOf { it.length } >= MIN_PLATE_NUMBER_CHARACTERS
}

/**
 * A car's badge or a brand read alone in the subtitle strip: one upper-case
 * word of five letters or more ("PENUMBRA", "SCHAFTER" and their misreads
 * "PENUMBAA", "ENUMSAA"), no digit, maybe an edge read as "." or "!" and a
 * scrap of one or two characters after it. A subtitle has a speaker's label
 * (exempt before this) or lower case; a shouted word alone ("PLEASE!") is
 * speech. Idea from CouchSubs (SceneText.badgeWord, #1777; no code taken).
 */
fun isBadgeWord(text: String): Boolean {
    val body = text.trim().trimEnd { it in ".!?…" }
    if (body.isEmpty() || body.any(Char::isDigit) || body.any(Char::isLowerCase)) return false
    val tokens = body.split(SCENE_WHITESPACE).filter(String::isNotEmpty)
    val word = tokens.firstOrNull()?.trim { !it.isLetter() } ?: return false
    if (word.length < MIN_BADGE_LETTERS || !word.all { it in 'A'..'Z' }) return false
    if (tokens.drop(1).any { it.length > BADGE_CRUMB }) return false
    // An interface word ("SELECT", "CONFIRM") is a button's label, covered as such.
    return word.lowercase() !in SHOUTED_WORDS && !isButtonWord(word)
}

/**
 * A sign or a plate's motto read in the subtitle strip: one line in capitals
 * only, up to [MAX_CAPS_SIGN_WORDS] words, without a speaker, an exclamation or a
 * question ("a GOODTIME STATE" under a GTA 6 plate, "HIIS TA" of a badge,
 * "SECI TRAI SELL COS", a credits row). A subtitle has lower case, a speaker's
 * label (exempt before this) or, when shouted, "!" or "?" ("GET DOWN!").
 * A single short scrap is left to the other rules.
 */
fun isCapsSign(text: String): Boolean {
    val body = text.trim()
    val letters = body.filter(Char::isLetter)
    // Mostly capitals: OCR's stray small letter at the edge ("a GOODTIME STATE") is allowed.
    if (letters.length < MIN_CAPS_SIGN_LETTERS || letters.count(Char::isLowerCase) > 1) return false
    if ('!' in body || '?' in body || isButtonWord(body)) return false
    val words = SCENE_WORD.findAll(body).count()
    return words in 2..MAX_CAPS_SIGN_WORDS
}

/** Words a game's subtitle may shout alone, five letters or more (not a badge). */
private val SHOUTED_WORDS = setOf(
    "please", "sorry", "thanks", "hurry", "freeze", "listen", "watch", "jesus", "christ", "fucking", "fucker",
    "motherfucker", "motherfuckers", "goddamn", "goddammit", "shit", "damn", "help", "again", "enough", "never",
    "nooo", "noooo", "nooooo", "yeah", "yesss", "hello", "really", "right", "maybe", "where", "what", "whoa",
    "wait", "stop", "move", "come", "go", "behind", "incoming", "reloading", "covering", "contact", "clear",
    "ready", "attack", "retreat", "charge", "everyone", "everybody", "anyone", "seriously", "absolutely",
    "please", "thank", "sorry", "hands", "drop", "police", "medic", "grenade", "sniper", "enemy", "danger",
    "fire", "shoot", "kill", "run", "down", "jason", "lucia",
)

/**
 * A plate read as letters only: two short tokens (2–4 letters each, 5–8 in
 * all), upper case (OCR's lower-case "i" and "l" for the plate's "1" allowed),
 * no punctuation, and a token of three or more letters with no vowel ("LRR"),
 * which no spoken word has. OCR reads a plate's digits as letters ("D1D" ->
 * "DID", "DLD", "DiD"), so [isPlateCode] (a digit needed) misses those reads.
 */
fun isLetterPlate(text: String): Boolean {
    val folded = text.trim().map { if (it == 'i' || it == 'l') it.uppercaseChar() else it }.joinToString("")
    val tokens = folded.split(SCENE_WHITESPACE).filter { it.isNotEmpty() }
    if (tokens.size != 2 || tokens.any { token -> token.length !in 2..4 || !token.all { it in 'A'..'Z' || it in '0'..'9' } }) return false
    if (tokens.sumOf { it.length } !in MIN_LETTER_PLATE..MAX_LETTER_PLATE) return false
    return tokens.any { token -> token.length >= 3 && token.all { it in 'A'..'Z' } && token.none { it in PLATE_VOWELS } }
}

/**
 * A sign or plate of short upper-case lines read as one block ("AKB /
 * FLORIANA", "RACE FANS / WELCOME"): at least two lines, each at most three
 * words and [MAX_SIGN_LINE] characters, no lower case, no question mark, no
 * dash of a dialogue turn; only the last line may end with a mark, and only
 * when it is one word (OCR reads a plate's edge as "." or "!"). Shouted lines
 * ("NO! / GET DOWN!") carry a mark on their first line. Idea from CouchSubs
 * (SceneText.isSign; no code taken).
 */
fun isSignLines(lines: List<SceneTextLine>): Boolean {
    val texts = lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    if (texts.size < 2) return false
    val signLine = texts.all { text ->
        text.length <= MAX_SIGN_LINE && text.any(Char::isUpperCase) && text.none(Char::isLowerCase) &&
            '?' !in text && text[0] !in "-–—" && SCENE_WORD.findAll(text).count() <= MAX_PLATE_TOKENS
    }
    if (!signLine) return false
    if (texts.dropLast(1).any { SCENE_SENTENCE_PUNCTUATION.containsMatchIn(it) }) return false
    val last = texts.last()
    return !SCENE_SENTENCE_PUNCTUATION.containsMatchIn(last) || SCENE_WORD.findAll(last).count() <= 1
}

private const val MIN_LETTER_PLATE = 5
private const val MAX_LETTER_PLATE = 8
private const val MAX_SIGN_LINE = 20
private const val PLATE_VOWELS = "AEIOUY"

/**
 * [text] without a licence plate read after its last sentence ("… hang on.
 * HCO 11M" -> "… hang on."): a car behind the subtitle strip.
 */
fun withoutTrailingPlate(text: String): String {
    val match = TRAILING_PLATE.find(text) ?: return text
    // OCR may read a mark into the plate ("HCO? 11IM"): one per token at most.
    val tokens = match.groupValues[2].split(' ').filter(String::isNotEmpty)
    if (tokens.any { token -> token.count { !it.isLetterOrDigit() } > 1 }) return text
    val plate = tokens.joinToString(" ") { token -> token.filter(Char::isLetterOrDigit) }
    return if (isPlateCode(plate)) match.groupValues[1].trimEnd() else text
}

private val TRAILING_PLATE = Regex("""^(.*?[.!?…])\s+(\S+(?:\s+\S+)?)\s*$""")

/** "8ZJK 264", "6ABC123", "LEO-4821": 5–10 letters/digits with a digit, mixed or a digit run. */
fun isPlateCode(value: String): Boolean {
    val tokens = value.trim().split(SCENE_WHITESPACE).filter { it.isNotEmpty() }
    if (tokens.isEmpty() || tokens.size > MAX_PLATE_TOKENS) return false
    if (tokens.any { token -> token.any { !it.isLetterOrDigit() && it !in PLATE_SEPARATORS } }) return false
    if (value.any(Char::isLowerCase)) return false
    val characters = value.count(Char::isLetterOrDigit)
    if (characters !in MIN_PLATE_CHARACTERS..MAX_PLATE_CHARACTERS) return false
    val digits = value.count(Char::isDigit)
    if (digits == 0) return false
    val mixedToken = tokens.any { token -> token.any(Char::isLetter) && token.any(Char::isDigit) }
    return mixedToken || digits >= MIN_PLATE_DIGIT_RUN
}

/**
 * A one- or two-word read with no punctuation that the recognizer itself barely
 * trusts: usually a glimpse of a sign or a plate, not a line of dialogue.
 */
fun isLowConfidenceFragment(lines: List<SceneTextLine>, text: String): Boolean {
    val words = SCENE_WORD.findAll(text).count()
    if (words !in 1..MAX_LOW_CONFIDENCE_WORDS || SCENE_ANY_PUNCTUATION.containsMatchIn(text)) return false
    val known = lines.filter { it.confidence >= 0f }
    if (known.isEmpty()) return false
    return known.map { it.confidence }.average() < LOW_CONFIDENCE
}

private const val TILT_ANGLE_DEGREES = 5f
private const val MIN_TILT_CHARACTERS = 3
private const val TILT_BOX_HEIGHT_RATIO = 1.8f
private const val TILT_DRIFT_WORD_HEIGHTS = 0.6f
private const val TILT_JITTER_WORD_HEIGHTS = 0.15f
private const val MAX_PLATE_LINES = 3
/** "HV85": a plate number of four characters or more ([isPlateNumberLine]). */
private const val MIN_PLATE_NUMBER_CHARACTERS = 4
private const val MIN_BADGE_LETTERS = 5
private const val MIN_CAPS_SIGN_LETTERS = 5
private const val MAX_CAPS_SIGN_WORDS = 8
/** What OCR reads after a badge's last letter ("SCHAFTER L"). */
private const val BADGE_CRUMB = 2
private const val MAX_PLATE_TOKENS = 3
private const val MIN_PLATE_CHARACTERS = 5
private const val MAX_PLATE_CHARACTERS = 10
private const val MIN_PLATE_DIGIT_RUN = 3
private const val MAX_LOW_CONFIDENCE_WORDS = 2
private const val LOW_CONFIDENCE = 0.40
private const val PLATE_SEPARATORS = "-·•"
private const val MAX_LABEL_WORDS = 3
private const val SUBTITLE_EDGE_BAND = 0.22f
private const val MIN_CERTAIN_WORDS = 4
private const val CENTERED_DISTANCE = 0.20f
private const val BAND_CAPACITY = 4
private const val BAND_MARGIN_LINES = 1.0f
private const val MIN_SUBTITLE_REGION_WIDTH = 0.40f
private const val MAX_SUBTITLE_REGION_OFFSET = 0.15f

private val SCENE_SPEAKER_LABEL = Regex("""^\s*\p{Lu}[\p{L}\p{N} .’'&-]{0,24}:\s*\S""")

/**
 * Scene text (a brand on a bottle, a sign) that OCR glued onto the start of a
 * subtitle line in front of its speaker label: "YHO Lucia: These are…".
 * Returns how many leading words to drop: one or two short words without
 * lowercase letters, followed by a capitalised speaker label and its line.
 */
fun sceneWordsBeforeSpeaker(words: List<String>): Int {
    for (count in 1..MAX_GLUED_SCENE_WORDS) {
        if (words.size < count + 2) return 0
        val glued = words.take(count)
        if (glued.any { word -> word.length > MAX_GLUED_SCENE_WORD_LENGTH || word.any(Char::isLowerCase) }) return 0
        val label = words[count]
        val twoWordLabel = words.size >= count + 3 && GLUED_LABEL_NAME.matches(label) && GLUED_LABEL.matches(words[count + 1])
        if (GLUED_LABEL.matches(label) || twoWordLabel) return count
    }
    return 0
}

/** [sceneWordsBeforeSpeaker] applied to a whole line of text. */
fun stripSceneWordsBeforeSpeaker(text: String): String {
    val words = text.trim().split(SCENE_WHITESPACE)
    val drop = sceneWordsBeforeSpeaker(words)
    return if (drop == 0) text else words.drop(drop).joinToString(" ")
}

private const val MAX_GLUED_SCENE_WORDS = 2
private const val MAX_GLUED_SCENE_WORD_LENGTH = 6
private val GLUED_LABEL = Regex("""\p{Lu}[\p{L}’'.-]{1,20}:""")
private val GLUED_LABEL_NAME = Regex("""\p{Lu}[\p{L}’'.-]{1,20}""")
private val SCENE_WHITESPACE = Regex("\\s+")
private val SCENE_WORD = Regex("""[\p{L}\p{N}]+(?:['’][\p{L}]+)*""")
private val SCENE_SENTENCE_PUNCTUATION = Regex("""[.!?…,;"“”]""")
private val SCENE_ANY_PUNCTUATION = Regex("""[.!?…,;:"“”'’]""")

/**
 * Upper-case words of [text] with at least [minLength] letters/digits. Digits
 * OCR puts in place of letters inside a word ("1SA", "5UIT") read as letters.
 */
fun sceneTokens(text: String, minLength: Int = 3): List<String> =
    SCENE_WORD.findAll(text).map { normalizeSceneToken(it.value) }.filter { it.length >= minLength }.toList()

private fun normalizeSceneToken(value: String): String {
    val upper = value.uppercase().filter(Char::isLetterOrDigit)
    if (upper.none(Char::isLetter)) return upper
    return upper.map { when (it) { '1' -> 'I'; '5' -> 'S'; '0' -> 'O'; else -> it } }.joinToString("")
}

/** [token] with the letters OCR mixes up on plates and signs made one ("D1D", "DID", "DLD", "D0D"). */
fun foldLookAlikes(token: String): String = token.map { c ->
    when (c) {
        'I', 'L', '1', 'J', '|' -> 'I'
        'O', '0', 'D', 'Q' -> 'O'
        'S', '5' -> 'S'
        'B', '8' -> 'B'
        'Z', '2' -> 'Z'
        'G', '6' -> 'G'
        else -> c
    }
}.joinToString("")

/** Two OCR readings of the same word: equal, one letter apart, or one inside the other ("TSUIT"/"SUIT"). */
fun similarSceneToken(a: String, b: String): Boolean {
    if (a == b) return true
    val shorter = minOf(a.length, b.length)
    val longer = maxOf(a.length, b.length)
    if (shorter < 3 || longer < 4) return false
    if (shorter >= 4 && (a.contains(b) || b.contains(a))) return true
    return longer - shorter <= 1 && editDistanceAtMostOne(a, b)
}

private fun editDistanceAtMostOne(a: String, b: String): Boolean {
    if (a.length == b.length) return a.indices.count { a[it] != b[it] } <= 1
    val (short, long) = if (a.length < b.length) a to b else b to a
    var i = 0
    var j = 0
    var skipped = false
    while (i < short.length && j < long.length) {
        if (short[i] == long[j]) { i++; j++ }
        else { if (skipped) return false; skipped = true; j++ }
    }
    return true
}

/**
 * A block starting with a speaker label, or a certain subtitle: never treated as
 * scene text by the motion and seen-words checks.
 */
fun isSceneExempt(lines: List<SceneTextLine>, placement: ScenePlacement?): Boolean {
    val text = lines.joinToString(" ") { it.text.trim() }.trim()
    if (SCENE_SPEAKER_LABEL.containsMatchIn(text)) return true
    return placement != null && isCertainSubtitle(lines, placement)
}

/**
 * Words of signs and other world text rejected as tilted a moment ago in one
 * OCR area. A sign seen at an angle is rejected as tilted, but OCR
 * often also reads one straight part of it ("SUIT" under "THE ONLY GOOD SUIT
 * IS A …"), which a pack then translates. A later block made only of those
 * words is the same sign, not a subtitle.
 */
class SceneWordMemory(
    private val holdMillis: Long = SCENE_WORD_HOLD_MS,
    private val capacity: Int = SCENE_WORD_CAPACITY,
) {
    private val words = LinkedHashMap<String, Long>()
    /**
     * Whole tilted blocks (their words, sorted): read straight again in full, they were
     * no sign. GTA 6's "Drive to the office" over the speedometer was read tilted once
     * (the needles beside it) and then rejected as seen for seconds (16 Dec 2026).
     */
    private val tiltedBlocks = LinkedHashMap<String, Long>()
    /** Words learned from a plate ("DID", "LRR"): short ones are everyday words too, never an echo alone. */
    private val plateWords = HashSet<String>()

    /** Remembers [text]'s words; [plate]: a plate's or a sign's, also matched by look-alike letters. */
    @Synchronized fun remember(text: String, now: Long, plate: Boolean = false) {
        sceneTokens(text).filterNot { it in SCENE_STOP_WORDS }.forEach { word ->
            words.remove(word)
            words[word] = now
            if (plate) plateWords.add(word) else plateWords.remove(word)
        }
        while (words.size > capacity) words.remove(words.keys.first())
        plateWords.retainAll(words.keys)
        if (!plate) blockKey(text)?.let { key ->
            tiltedBlocks.remove(key)
            tiltedBlocks[key] = now
            while (tiltedBlocks.size > capacity) tiltedBlocks.remove(tiltedBlocks.keys.first())
        }
    }

    /** A block's words (two or more), sorted: the same text whatever OCR made of its spacing and order. */
    private fun blockKey(text: String): String? =
        sceneTokens(text).filterNot { it in SCENE_STOP_WORDS }.takeIf { it.size >= 2 }?.sorted()?.joinToString(" ")

    /** True when every (or, from four words, three in four) word of [text] was just seen on a rejected sign. */
    @Synchronized fun isSceneEcho(text: String, now: Long): Boolean {
        words.entries.removeAll { now - it.value > holdMillis }
        tiltedBlocks.entries.removeAll { now - it.value > holdMillis }
        plateWords.retainAll(words.keys)
        if (words.isEmpty()) return false
        // The whole tilted block read straight: the tilt was a misread, not a sign seen from the side.
        if (blockKey(text)?.let { it in tiltedBlocks } == true) return false
        val tokens = sceneTokens(text).filterNot { it in SCENE_STOP_WORDS }
        // One short word that only a plate had ("Did it." after "D1D LRR") is speech.
        if (tokens.size == 1 && tokens[0].length < 4 && tokens[0] in plateWords) return false
        if (tokens.isEmpty()) {
            // A two-letter scrap of a remembered word ("SA" of "ISA").
            val short = sceneTokens(text, 2)
            return short.isNotEmpty() && short.all { piece -> words.keys.any { it.length > piece.length && piece in it } }
        }
        if (tokens.size > MAX_SCENE_ECHO_WORDS) return false
        val known = tokens.count { token -> words.keys.any { similarSceneToken(token, it) } }
        if (if (tokens.size < 4) known == tokens.size else known * 4 >= tokens.size * 3) return true
        // A plate read again with other look-alike letters ("DLD LRR", "DLU LRR" after "D1D LRR"):
        // every short word the same up to them, or one letter off when another word is exactly the same.
        if (tokens.size !in 2..3 || known == 0 || tokens.none { it in plateWords }) return false
        return tokens.all { token -> words.keys.any { similarSceneToken(token, it) || lookAlike(token, it) } }
    }

    private fun lookAlike(a: String, b: String): Boolean {
        if (a.length != b.length || a.length !in 3..4) return false
        val x = foldLookAlikes(a)
        val y = foldLookAlikes(b)
        return x.indices.count { x[it] != y[it] } <= 1
    }

    @Synchronized fun clear() {
        words.clear()
        tiltedBlocks.clear()
        plateWords.clear()
    }
}

/** A block's box in crop pixels and its line height. */
data class SceneBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val lineHeight: Float)

/** [lines] (crop-relative) as a pixel box of a [width]×[height] crop. */
fun sceneBox(lines: List<SceneTextLine>, width: Int, height: Int): SceneBox? {
    if (lines.isEmpty() || width <= 0 || height <= 0) return null
    val lineHeight = lines.map { it.bottom - it.top }.sorted()[lines.size / 2] * height
    if (lineHeight <= 0f) return null
    return SceneBox(lines.minOf { it.left } * width, lines.minOf { it.top } * height,
        lines.maxOf { it.right } * width, lines.maxOf { it.bottom } * height, lineHeight)
}

/**
 * HUD prompts and subtitles stay put on screen; signs, plates and posters move
 * whenever the camera does. Compares each block with the same text in the
 * previous OCR frame of one area: when it moved by more than a third of a line,
 * it is world text. Several evaluations of one frame (OCR recovery) share
 * [frameKey], so the check gives the same answer for all of them.
 */
class SceneMotionTracker(private val maxGapMillis: Long = SCENE_MOTION_MAX_GAP_MS) {
    private class Seen(val words: List<String>, val box: SceneBox)
    private var frame = Long.MIN_VALUE
    private var frameAt = 0L
    private var previous = emptyList<Seen>()
    private var previousAt = Long.MIN_VALUE
    private val current = mutableListOf<Seen>()

    @Synchronized fun moved(frameKey: Long, now: Long, text: String, box: SceneBox): Boolean {
        if (frameKey != frame) {
            if (current.isNotEmpty()) {
                previous = current.toList()
                previousAt = frameAt
            }
            current.clear()
            frame = frameKey
            frameAt = now
        }
        val words = sceneTokens(text, 2)
        if (words.isEmpty()) return false
        current.add(Seen(words, box))
        if (previousAt == Long.MIN_VALUE || now - previousAt > maxGapMillis) return false
        val before = previous.filter { sameSceneWords(it.words, words) }
            .minByOrNull { boxShift(it.box, box) } ?: return false
        return boxShift(before.box, box) > max(before.box.lineHeight, box.lineHeight) * SCENE_MOTION_LINES
    }

    @Synchronized fun clear() {
        previous = emptyList()
        previousAt = Long.MIN_VALUE
        current.clear()
        frame = Long.MIN_VALUE
    }

    /**
     * How far a block moved. A different reading of its first or last letter
     * moves one edge only, and a new line moves only its bottom, so each axis
     * takes the smaller of its two edge shifts.
     */
    private fun boxShift(a: SceneBox, b: SceneBox): Float = max(
        minOf(abs(a.left - b.left), abs(a.right - b.right)),
        minOf(abs(a.top - b.top), abs(a.bottom - b.bottom)),
    )
}

/** Most words of the two readings match ([similarSceneToken]). */
fun sameSceneWords(a: List<String>, b: List<String>): Boolean {
    if (a.isEmpty() || b.isEmpty()) return false
    val matched = a.count { word -> b.any { similarSceneToken(word, it) } }
    return matched * 10 >= max(a.size, b.size) * 6
}

private const val SCENE_WORD_HOLD_MS = 6000L
private const val SCENE_WORD_CAPACITY = 48
private const val MAX_SCENE_ECHO_WORDS = 6
private const val SCENE_MOTION_MAX_GAP_MS = 1500L
private const val SCENE_MOTION_LINES = 0.35f
private val SCENE_STOP_WORDS = setOf(
    "THE", "AND", "YOU", "FOR", "ARE", "BUT", "NOT", "THIS", "THAT", "WITH", "WAS", "HAVE",
    "YOUR", "ALL", "CAN", "HIS", "HER", "OUR", "ITS", "FROM", "THEY", "WHAT", "OUT", "GET",
)
