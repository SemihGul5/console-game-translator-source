package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile

/**
 * Words the game paints in another colour inside a white line (GTA V and 6:
 * "Get on **Beverly's motorcycle**." in blue, "Stop the **rival paparazzo**."
 * in red) keep that colour on the translation, as speaker names do
 * ([SpeakerColorBook]). The English words' colour is read from the frame; the
 * words they became are found in the translation through the phrase's own
 * translation ("Beverly'nin motosikleti" -> "Beverly'nin motosikletine bin.").
 * When they are not found the line is drawn as before: a wrong word is never
 * coloured.
 */

/** A run of coloured words in an English line: [phrase] as read (no edge punctuation), [color] RGB. */
data class AccentRun(val phrase: String, val color: Int)

/**
 * The coloured runs of one line: [words] are its words in order, each with the
 * ARGB pixels of its box (null: no box). A word is coloured when its ink is
 * clearly coloured and far from the line's plainest word, which must itself be
 * white or grey: a line all in one colour (a yellow menu title) or over a
 * coloured picture has no runs. Neighbouring coloured words of one colour are
 * one run. [pale] also takes a pale colour beside plainly white words; not for the whole screen, where the picture
 * behind a word tints it as much.
 */
fun readAccentRuns(words: List<Pair<String, IntArray?>>, pale: Boolean = false): List<AccentRun> {
    if (words.size < 2) return emptyList()
    val inks = words.map { (_, pixels) -> pixels?.let(::glyphInk) }
    val plain = inks.filterNotNull().minByOrNull(::chroma) ?: return emptyList()
    if (chroma(plain) >= PLAIN_MAX_CHROMA) return emptyList()
    val accent = inks.map { ink -> ink != null && (chroma(ink) >= ACCENT_MIN_CHROMA && colorDistance(ink, plain) >= FROM_PLAIN_DISTANCE ||
        // Beside plainly white words a pale colour is one too (GTA 6's "Follow Moses": pink of 30-47, 23 Dec log).
        pale && chroma(plain) < PLAIN_WHITE_CHROMA && chroma(ink) >= PALE_ACCENT_CHROMA && chroma(ink) >= chroma(plain) * 2 &&
            colorDistance(brightened(ink), brightened(plain)) >= PALE_ACCENT_CHROMA &&
            // White letters over the blue map measure #c6cde6: the video's own tint, no colour of the game's.
            colorDistance(brightened(ink), VIDEO_WHITE) >= OFF_VIDEO_WHITE) }
    if (accent.none { it } || accent.all { it }) return emptyList()
    val runs = ArrayList<AccentRun>()
    var index = 0
    while (index < words.size) {
        if (!accent[index]) { index++; continue }
        val first = index
        while (index + 1 < words.size && accent[index + 1] &&
            colorDistance(inks[index + 1]!!, inks[first]!!) < ACCENT_DISTANCE) index++
        val runInks = (first..index).map { inks[it]!! }
        val phrase = words.subList(first, index + 1).joinToString(" ") { it.first }.trim(::edgePunctuation)
        if (phrase.count(Char::isLetter) >= 2) runs += AccentRun(phrase, brightened(meanColor(runInks)))
        index++
    }
    return runs
}

/**
 * Each English line's coloured runs for the session, settled once two reads
 * of the line agree (one read can catch a bright sign behind a word); then they
 * stay. Keyed by the whole line, so a word coloured in an objective is not
 * coloured when a dialogue line says it in white.
 */
class AccentBook {
    private val settled = boundedLinkedMap<String, List<AccentRun>>(MAX_LINES)
    /** Each unsettled line's last reads. */
    private val reads = boundedLinkedMap<String, MutableList<List<AccentRun>>>(MAX_LINES)

    /** Grows whenever a line's runs settle or the book is cleared. */
    @Volatile var version = 0
        private set

    @Synchronized fun isSettled(line: String) = accentKey(line) in settled

    /** One read of [line] showed [runs] (empty: no coloured words). */
    @Synchronized fun offer(line: String, runs: List<AccentRun>) {
        val key = accentKey(line)
        if (key.isEmpty() || key in settled) return
        val seen = reads.getOrPut(key) { ArrayList() }
        // Agreeing with any recent read, not only the last: a pale colour wavers from frame to frame
        // (GTA 6's pink "dockyard": #E697AE, #F2A3BF, #F9BED9).
        val agreeing = seen.filter { runs.isNotEmpty() && sameRuns(it, runs) } + listOf(runs)
        if (runs.isNotEmpty() && agreeing.size >= SETTLE_READS) {
            // The clearest of the reads: bright scenery washes a word's colour out, it never adds to it (the pink "Moses" settled
            // as cream, 23 Dec log).
            settled[key] = runs.indices.map { index -> agreeing.map { it[index] }.maxBy { chroma(it.color) } }
            reads.remove(key)
            version++
            return
        }
        seen += runs
        while (seen.size > KEPT_READS) seen.removeAt(0)
    }

    /** The settled runs of every line [source] holds (a cover may join two lines), each phrase once. */
    @Synchronized fun runsFor(source: String?): List<AccentRun> {
        if (source.isNullOrBlank() || settled.isEmpty()) return emptyList()
        val text = " ${accentKey(source)} "
        return settled.entries.filter { (key, _) -> " $key " in text }.flatMap { it.value }
            .distinctBy { accentKey(it.phrase) }
    }

    @Synchronized fun clear() {
        settled.clear()
        reads.clear()
        version++
    }

    private fun sameRuns(a: List<AccentRun>, b: List<AccentRun>) = a.size == b.size &&
        a.zip(b).all { (x, y) -> accentKey(x.phrase) == accentKey(y.phrase) && colorDistance(x.color, y.color) < SAME_RUN_DISTANCE }
}

/** Lower-case words joined by single spaces: the same line read with other spacing or punctuation is one key. */
fun accentKey(text: String): String =
    ACCENT_KEY_WORD.findAll(text.lowercase()).joinToString(" ") { it.value }

/**
 * Where [runs] stand in [translation], as receivers paint spans (start, end,
 * RGB colour). Each run's words are looked for by their stems, both in the
 * run's own translation ([translate], null while it is not ready) and as read
 * (a name the translation keeps): "motosikleti" finds "motosikletine",
 * "Beverly's" finds "Beverly'nin". A stretch of found words is coloured only
 * when one of them is a sure match (four letters or more).
 */
fun accentSpans(translation: String, runs: List<AccentRun>, translate: (String) -> String?): List<Map<String, Int>> {
    if (runs.isEmpty() || translation.isBlank()) return emptyList()
    val words = TARGET_WORD.findAll(translation).toList()
    val spans = ArrayList<Map<String, Int>>()
    for (run in runs) {
        val candidates = (stems(translate(run.phrase).orEmpty()) + stems(run.phrase)).distinct()
        if (candidates.isEmpty()) continue
        val found = words.map { word -> matchStrength(stem(word.value), candidates) }
        // The game colours the term in capitals and writes it plainly after that ("MEDALLIONS and BEADS. Medallions
        // are rarer…", Mafia: The Old Country): so does the translation when it has it in capitals too.
        val capitals = isCapitals(run.phrase) && words.indices.any { found[it] == SURE && isCapitals(words[it].value) }
        val strength = if (!capitals) found else found.mapIndexed { index, value -> if (isCapitals(words[index].value)) value else NONE }
        var index = 0
        while (index < words.size) {
            if (strength[index] == 0) { index++; continue }
            val first = index
            while (index + 1 < words.size && strength[index + 1] > 0 &&
                translation.substring(words[index].range.last + 1, words[index + 1].range.first).isBlank()) index++
            if ((first..index).any { strength[it] == SURE })
                spans += mapOf("start" to words[first].range.first, "end" to words[index].range.last + 1, "color" to run.color)
            index++
        }
    }
    return mergeColorSpans(spans)
}

/** [spans] of several kinds (speaker names, accents) in order, none overlapping an earlier one, at most [MAX_SPANS]. */
fun mergeColorSpans(vararg lists: List<Map<String, Int>>): List<Map<String, Int>> {
    val merged = ArrayList<Map<String, Int>>()
    for (span in lists.flatMap { it }.sortedBy { it.getValue("start") }) {
        if (merged.isNotEmpty() && span.getValue("start") < merged.last().getValue("end")) continue
        merged += span
        if (merged.size >= MAX_SPANS) break
    }
    return merged
}

private fun isCapitals(text: String) = text.count(Char::isUpperCase) >= 2 && text.none(Char::isLowerCase)

private const val NONE = 0
private const val WEAK = 1
private const val SURE = 2

/** How [word] matches one of [candidates]: the same word, or (four letters or more) the same stem. */
private fun matchStrength(word: String, candidates: List<String>): Int {
    var best = NONE
    for (candidate in candidates) {
        val shorter = minOf(word.length, candidate.length)
        if (word == candidate) {
            if (shorter >= SURE_LETTERS) return SURE
            best = WEAK
            continue
        }
        if (shorter < SURE_LETTERS) continue
        val prefix = word.commonPrefixWith(candidate).length
        if (prefix >= SURE_LETTERS && prefix * 10 >= shorter * STEM_SHARE_TENTHS) return SURE
    }
    return best
}

private fun stems(text: String): List<String> = TARGET_WORD.findAll(text).map { stem(it.value) }.filter(String::isNotEmpty).toList()

/** A word folded for comparison: lower case, dotted/dotless i alike, without what follows an apostrophe. */
private fun stem(word: String): String = word.substringBefore('\'').substringBefore('’')
    .replace('İ', 'i').replace('I', 'i').lowercase().replace("̇", "").replace('ı', 'i')

private fun edgePunctuation(char: Char) = !char.isLetterOrDigit()

/**
 * A word's ink: the mean of the brightest pixels of its box, the letters' cores.
 * Not the most colourful ones (as for speaker names): beside white letters
 * those were the picture behind them, an orange face or a pink wall (AC
 * Shadows, GTA 6), and white words read as coloured.
 */
internal fun glyphInk(pixels: IntArray): Int? {
    if (pixels.size < MIN_GLYPH_PIXELS) return null
    val top = pixels.sortedByDescending(::luma).take(maxOf(MIN_GLYPH_PIXELS, pixels.size * GLYPH_SHARE_PERCENT / 100))
    return meanColor(top).takeIf { maxOf((it shr 16) and 0xff, (it shr 8) and 0xff, it and 0xff) >= MIN_GLYPH_VALUE }
}

private fun luma(color: Int) =
    (((color shr 16) and 0xff) * 299 + ((color shr 8) and 0xff) * 587 + (color and 0xff) * 114) / 1000

private fun meanColor(colors: List<Int>): Int {
    fun channel(shift: Int) = colors.sumOf { (it shr shift) and 0xff } / colors.size
    return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private const val MIN_GLYPH_PIXELS = 8
/** Thin strokes: about this share of a word's box is its letters' cores. */
private const val GLYPH_SHARE_PERCENT = 10
/** Darker than this is no lettering. */
private const val MIN_GLYPH_VALUE = 90
/** The line's plainest word above this is no white: the whole line is coloured (or the picture is). */
private const val PLAIN_MAX_CHROMA = 40
private const val ACCENT_MIN_CHROMA = 45
/** The plainest word is surely white below this, and a word this coloured beside it is no white one. */
private const val PLAIN_WHITE_CHROMA = 16
private const val PALE_ACCENT_CHROMA = 28
/** What white letters measure on moving video, at full brightness, and how far from it a pale colour must be. */
private const val VIDEO_WHITE = 0xCAC7E6
private const val OFF_VIDEO_WHITE = 22
/** A coloured word this far from the line's white at least: RDR2's pale yellow "horse" is 53 from it. */
private const val FROM_PLAIN_DISTANCE = 40
/** Inks this close are one colour (one run; two reads that agree). */
private const val ACCENT_DISTANCE = 60
private const val SETTLE_READS = 2
private const val KEPT_READS = 4
/** Two reads of the same words agree up to this far apart in colour. */
private const val SAME_RUN_DISTANCE = 90
private const val MAX_LINES = 64
private const val MAX_SPANS = 8
private const val SURE_LETTERS = 4
/** A stem shared over this many tenths of the shorter word ("paparazzo" / "paparazziyi": 8 of 9). */
private const val STEM_SHARE_TENTHS = 6
private val ACCENT_KEY_WORD = Regex("""[\p{L}\p{N}]+""")
private val TARGET_WORD = Regex("""[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*""")
