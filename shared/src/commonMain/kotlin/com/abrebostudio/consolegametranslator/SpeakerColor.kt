package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Speaker names in the colour the game paints them (GTA 6: Lucia pink, Jason
 * turquoise), read from the frame instead of a palette, so a translated line
 * keeps the look of the English one. A name the game writes in white gets no
 * colour: the line is drawn as before.
 */

/** What a name's box showed: its ink, the ink of the words after it, and the verdict. */
data class LabelInk(val ink: Int?, val body: Int?, val color: Int?, val reason: String)

/**
 * The colour of a speaker's name: [name] are the ARGB pixels of the name's box,
 * [body] those of the words after it, or null. No colour when the name is
 * white or grey, or when it is as coloured as the words (then it is the
 * picture behind the line, not the name). A pale name (Jason, Donnie: light,
 * hardly saturated) still counts when the words beside it are white. White words on moving video measure faintly blue
 * (GTA 6: #cac6e6 in every line of the 20-23 Dec logs), as coloured as a pale name: there the name is compared with them
 * at one brightness, or Yago, Dre'Quan, Moses and Jason stayed white for dozens of reads.
 */
fun readLabelInk(name: IntArray, body: IntArray?): LabelInk {
    val ink = brightestColourful(name) ?: return LabelInk(null, null, null, "no_pixels")
    val bodyInk = body?.let(::brightestColourful)
    val reason = when {
        // Only a plainly grey ink is "white": a faint tint may be a pale name dimmed by the video.
        chroma(ink) < CLEAR_WHITE -> "white"
        bodyInk == null -> if (chroma(ink) >= MIN_CHROMA) null else "pale"
        chroma(bodyInk) in CLEAR_WHITE until TINTED_WHITE -> {
            val apart = colorDistance(brightened(ink), brightened(bodyInk))
            if (chroma(ink) >= MIN_TINTED_CHROMA && apart >= OFF_WHITE || chroma(ink) >= MIN_PALE_CHROMA &&
                chroma(ink) * 2 >= chroma(bodyInk) * 3 && apart >= CLEAR_WHITE) null else "pale"
        }
        chroma(ink) < MIN_PALE_CHROMA -> "pale"
        // Beside plainly white words, even a pale tint is the name's own.
        chroma(bodyInk) < CLEAR_WHITE -> null
        colorDistance(ink, bodyInk) < SAME_INK -> "same_as_body"
        // Beside coloured words (sky, neon behind the line) only a strong colour is sure.
        chroma(ink) < MIN_CHROMA -> "pale"
        else -> null
    }
    return LabelInk(ink, bodyInk, if (reason == null) brightened(ink) else null, reason ?: "color")
}

fun labelInkColor(name: IntArray, body: IntArray?): Int? = readLabelInk(name, body).color

/** The average of the most colourful bright pixels (the glyphs, not the picture between them). */
internal fun brightestColourful(pixels: IntArray): Int? {
    val bright = pixels.filter { maxChannel(it) >= MIN_INK_VALUE }
    if (bright.size < MIN_INK_PIXELS) return null
    val top = bright.sortedByDescending(::chroma).take(max(MIN_INK_PIXELS, bright.size / INK_SHARE))
    var red = 0L
    var green = 0L
    var blue = 0L
    top.forEach { pixel ->
        red += (pixel shr 16) and 0xff
        green += (pixel shr 8) and 0xff
        blue += pixel and 0xff
    }
    return rgb((red / top.size).toInt(), (green / top.size).toInt(), (blue / top.size).toInt())
}

/** Video compression and the glyph edges dim a colour: lift it to the game's brightness. */
internal fun brightened(color: Int): Int {
    val top = maxChannel(color)
    if (top >= BRIGHT_INK || top == 0) return color
    val scale = BRIGHT_INK.toFloat() / top
    fun lift(value: Int) = min(255, (value * scale).toInt())
    return rgb(lift((color shr 16) and 0xff), lift((color shr 8) and 0xff), lift(color and 0xff))
}

fun colorDistance(a: Int, b: Int): Int {
    val red = ((a shr 16) and 0xff) - ((b shr 16) and 0xff)
    val green = ((a shr 8) and 0xff) - ((b shr 8) and 0xff)
    val blue = (a and 0xff) - (b and 0xff)
    return sqrt((red * red + green * green + blue * blue).toDouble()).toInt()
}

private fun maxChannel(pixel: Int) = max(max((pixel shr 16) and 0xff, (pixel shr 8) and 0xff), pixel and 0xff)
private fun minChannel(pixel: Int) = min(min((pixel shr 16) and 0xff, (pixel shr 8) and 0xff), pixel and 0xff)
fun chroma(pixel: Int) = maxChannel(pixel) - minChannel(pixel)
private fun rgb(red: Int, green: Int, blue: Int) = (red shl 16) or (green shl 8) or blue

/**
 * Each speaker's colour for the session. One read can catch a bright sign
 * behind the name, so a colour counts once [SETTLE_READS] reads agree; then it
 * stays, and the name is no longer sampled.
 */
class SpeakerColorBook {
    private val settled = boundedLinkedMap<String, Int>(MAX_SPEAKERS)
    private val reads = HashMap<String, MutableList<Int>>()
    /** Settled names still read for a truer colour ([REFINE_READS]). */
    private val refining = HashMap<String, Refining>()
    private class Refining(val reads: MutableList<Int>, var tries: Int = 0)
    /**
     * Names the game writes without a colour (white, grey), once seen so twice.
     * A later colour that settles still wins: one dark frame can make a pale name look grey.
     */
    private val colourless = LinkedHashSet<String>()
    private val whiteReads = HashMap<String, Int>()

    /** Grows whenever a colour settles or the book is cleared. */
    @Volatile var version = 0
        private set

    /** True once the name's colour, or its lack of one, is sure: it needs no more reads. */
    @Synchronized fun isSettled(name: String) =
        key(name).let { it in settled && it !in refining || (whiteReads[it] ?: 0) >= SURE_WHITE_READS }

    /** The game wrote [name] without a colour in one more frame. */
    @Synchronized fun offerColourless(name: String) {
        val key = key(name)
        if (key.isEmpty() || key in settled) return
        val seen = (whiteReads[key] ?: 0) + 1
        whiteReads[key] = seen
        if (whiteReads.size > MAX_SPEAKERS) whiteReads.remove(whiteReads.keys.first())
        if (seen < SETTLE_READS || key in colourless) return
        colourless += key
        if (colourless.size > MAX_SPEAKERS) colourless.remove(colourless.first())
        version++
    }

    /** True when the game writes [name] without a colour. */
    @Synchronized fun isColourless(name: String) = key(name) in colourless

    /** The look changed without a new read (a setting): covers are sent again. */
    @Synchronized fun touch() {
        version++
    }

    @Synchronized fun offer(name: String, color: Int) {
        val key = key(name)
        if (key.isEmpty()) return
        settled[key]?.let { shown -> refine(key, shown, color); return }
        val seen = reads.getOrPut(key) { ArrayList() }
        seen += color
        val agreeing = seen.filter { colorDistance(it, color) < SAME_INK }
        if (agreeing.size >= SETTLE_READS) {
            settled[key] = rgb(agreeing.sumOf { (it shr 16) and 0xff } / agreeing.size,
                agreeing.sumOf { (it shr 8) and 0xff } / agreeing.size,
                agreeing.sumOf { it and 0xff } / agreeing.size)
            reads.remove(key)
            refining[key] = Refining(agreeing.toMutableList())
            if (refining.size > MAX_SPEAKERS) refining.remove(refining.keys.first())
            colourless.remove(key)
            whiteReads.remove(key)
            version++
        } else if (seen.size > MAX_READS) seen.removeAt(0)
        if (reads.size > MAX_SPEAKERS) reads.remove(reads.keys.first())
    }

    /** A few more reads: the name's colour is the one of the clearest half of them, taken once if it differs. */
    private fun refine(key: String, shown: Int, color: Int) {
        val refined = refining[key] ?: return
        val seen = refined.reads
        // A sign behind the name for a moment is no correction.
        if (colorDistance(shown, color) < SAME_INK) seen += color
        if (++refined.tries < REFINE_READS) return
        refining.remove(key)
        val clearest = seen.sortedByDescending(::chroma).take((seen.size / 2).coerceAtLeast(1))
        val truer = rgb(clearest.sumOf { (it shr 16) and 0xff } / clearest.size, clearest.sumOf { (it shr 8) and 0xff } / clearest.size,
            clearest.sumOf { it and 0xff } / clearest.size)
        if (colorDistance(shown, truer) < REFINED_DISTANCE) return
        settled[key] = truer
        version++
    }

    @Synchronized fun colorOf(name: String): Int? = settled[key(name)]

    @Synchronized fun clear() {
        settled.clear()
        reads.clear()
        refining.clear()
        colourless.clear()
        whiteReads.clear()
        version++
    }

    private fun key(name: String) = name.trim().lowercase()
}

/**
 * Where [text] shows a speaker whose colour is known: the name at the start
 * of the text or of a line ("Lucia: …\nJason: …"), up to and with its colon.
 * Each is (start, end, RGB colour), for the receivers to paint.
 */
fun speakerColorSpans(text: String, colorOf: (String) -> Int?): List<Map<String, Int>> =
    SPEAKER_AT_LINE.findAll(text).mapNotNull { match ->
        val name = match.groups[1] ?: return@mapNotNull null
        val color = colorOf(name.value) ?: return@mapNotNull null
        mapOf("start" to name.range.first, "end" to match.range.last + 1, "color" to color)
    }.toList()

private val SPEAKER_AT_LINE = Regex("""(?m)^[ \t]*(\p{Lu}[\p{L}\p{N}’'.-]*(?: (?:& )?\p{Lu}[\p{L}\p{N}’'.-]*){0,3}):""")

private const val MIN_INK_VALUE = 90
private const val MIN_INK_PIXELS = 8
private const val INK_SHARE = 5
private const val MIN_CHROMA = 45
/** A pale name beside white words: light blue, cream, mint. */
private const val MIN_PALE_CHROMA = 22
/** Below this the ink is grey or white (Mafia's names), not a faded tint. */
private const val CLEAR_WHITE = 12
/** White words' faint tint is weaker than this; above it the picture behind the line colours them. */
private const val TINTED_WHITE = 30
/** Beside faintly tinted words: the palest name (Jason's cream), and how far it is from them at one brightness. */
private const val MIN_TINTED_CHROMA = 16
private const val OFF_WHITE = 22
/** Clearly white reads after which a colourless name is not sampled again. */
private const val SURE_WHITE_READS = 6
private const val BRIGHT_INK = 230
private const val SAME_INK = 60
private const val SETTLE_READS = 2
/** Reads after the colour is shown that may still correct it: a line fading in measures paler (Lucia, 23 Dec log). */
private const val REFINE_READS = 6
/** The corrected colour is taken when it is at least this far from the one shown. */
private const val REFINED_DISTANCE = 16
private const val MAX_READS = 6
private const val MAX_SPEAKERS = 64
