package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile

/**
 * The game's colours for one area's covers (the GTA 6 phone's bubbles, the user's own areas), held steady. Measured anew
 * with every read they changed with every other one (the phone fading in, a short message's pale letters, 22 Dec log), so a
 * cover keeps the colours it was given until others were measured there for [STEADY_MILLIS] on end; then all that wait
 * change together. A new cover takes the look of a shown one that is nearly its own. A phone or a message box fades in,
 * though: the covers put up while it was still dark follow it as it lights up, or they stood grey on the white phone for
 * seconds (23 Dec log). Another message in a cover's place brings its own colours: the player's blue reply stood white for
 * eight seconds in the look of the message before it (23 Dec log).
 */
class SteadyCoverColours {
    /** Each unit's box (frame) and the game's colours there, in the last read. */
    @Volatile var measured: List<Pair<CoverBox, TextColours>> = emptyList()
    /** Each cover's colours as shown. */
    @Volatile var shown: Map<Int, TextColours> = emptyMap()
    /** Covers whose place now measures other colours than shown, which ones and since when. */
    private var doubts: Map<Int, Pair<TextColours, Long>> = emptyMap()
    /** The words each cover stood for (English when known): a cover with quite other ones is another message. */
    private var words: Map<Int, Set<String>> = emptyMap()
    /** When the first of the covers now up got its colours. */
    private var openedAt = 0L

    /** The colours [items] are drawn in now ([now]: clock, ms); a cover never measured has none. */
    fun settle(items: List<CoverItem>, now: Long): Map<Int, TextColours> {
        val read = measured
        val before = shown
        if (before.isEmpty()) openedAt = now
        val opening = now - openedAt <= OPENING_MILLIS
        val lit = ArrayList<TextColours>()
        val waiting = HashMap<Int, Pair<TextColours, Long>>()
        val looks = LinkedHashMap<Int, TextColours>()
        val said = items.associate { it.id to wordsOf(it.source ?: it.text) }
        for (item in items) before[item.id]?.let { looks[item.id] = it }
        for (item in items) {
            val seen = read.maxByOrNull { overlapShare(it.first, item.box) }?.takeIf { overlapShare(it.first, item.box) >= 0.5f }?.second
            val kept = looks[item.id]
            if (kept == null) {
                if (seen != null) looks[item.id] = looks.values.firstOrNull { near(it, seen, ONE_COLOUR) } ?: seen
            } else if (seen == null) doubts[item.id]?.let { waiting[item.id] = it }
            else if (!near(kept, seen, GROUND_SLACK) && another(words[item.id], said.getValue(item.id)))
                looks[item.id] = before.entries.firstOrNull { it.key != item.id && near(it.value, seen, ONE_COLOUR) }?.value ?: seen
            else if (opening && clearer(seen, kept)) looks[item.id] = lit.firstOrNull { near(it, seen, ONE_COLOUR) } ?: seen.also(lit::add)
            else if (!near(kept, seen, GROUND_SLACK))
                // The picked reply's blue pulses: still one doubt, in its latest look.
                waiting[item.id] = seen to (doubts[item.id]?.takeIf { near(it.first, seen, DOUBT_SLACK) }?.second ?: now)
        }
        if (waiting.values.any { now - it.second >= STEADY_MILLIS }) {
            val taken = ArrayList<TextColours>()
            for ((id, doubt) in waiting) looks[id] = taken.firstOrNull { near(it, doubt.first, ONE_COLOUR) } ?: doubt.first.also(taken::add)
            waiting.clear()
        }
        doubts = waiting
        // A cover not measured since keeps the words its colours belong to.
        words = said.mapValues { (id, own) -> if (read.isEmpty()) words[id] ?: own else own }
        shown = looks
        return looks
    }

    /** Whether this read gives the shown covers other colours than they were drawn in. */
    fun changed(items: List<CoverItem>, now: Long): Boolean = shown.let { it != settle(items, now) }

    /** Forgets everything; true when covers were drawn in these colours. */
    fun clear(): Boolean {
        val had = shown.isNotEmpty()
        measured = emptyList()
        shown = emptyMap()
        doubts = emptyMap()
        words = emptyMap()
        return had
    }

    private fun wordsOf(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toSet()

    /** Fewer than half of the shorter text's words in common: another message, not the same one read a little otherwise. */
    private fun another(before: Set<String>?, now: Set<String>): Boolean = !before.isNullOrEmpty() && now.isNotEmpty() &&
        before.count { it in now } * 2 < minOf(before.size, now.size)

    /** The grounds no more than [slack] apart in every channel, the letters nearly ([sameColours]). */
    private fun near(a: TextColours, b: TextColours, slack: Int) = sameColours(a, b) && (0..16 step 8).all { shift ->
        kotlin.math.abs(((a.background shr shift) and 0xff) - ((b.background shr shift) and 0xff)) <= slack }

    /** [seen] is the look [kept] was on its way to: a brighter ground, or as bright a one with letters that stand out more. */
    private fun clearer(seen: TextColours, kept: TextColours): Boolean {
        val ground = colourLuma(seen.background) - colourLuma(kept.background)
        fun contrast(look: TextColours) = kotlin.math.abs(colourLuma(look.background) - colourLuma(look.text))
        return ground > GROUND_SLACK || ground >= 0 && contrast(seen) - contrast(kept) > GROUND_SLACK
    }

    private companion object {
        /** Two covers' grounds this near are one colour; the phone's cream and light blue bubbles are not. */
        const val ONE_COLOUR = 8
        /** A cover's ground may measure this far from the one shown (video noise, light on the phone). */
        const val GROUND_SLACK = 24
        /** Two doubts in a row this near are one. */
        const val DOUBT_SLACK = 48
        val WORD = Regex("""[\p{L}\p{N}]{2,}""")
        const val STEADY_MILLIS = 1_200L
        /** Covers this new may stand on something still fading in. */
        const val OPENING_MILLIS = 2_000L
    }
}
