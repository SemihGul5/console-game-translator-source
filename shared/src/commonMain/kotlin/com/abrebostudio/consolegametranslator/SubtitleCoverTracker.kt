package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A rectangle in the whole video frame, 0..1 on each axis from the top-left. */
data class CoverBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f

    fun union(other: CoverBox) = CoverBox(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))

    fun overlapsHorizontally(other: CoverBox) = min(right, other.right) > max(left, other.left)
}

/** One recognized OCR line, already mapped into the frame. */
data class CoverLine(val text: String, val box: CoverBox)

/**
 * One subtitle as it stands on screen: a speaker's line, or the lines that
 * continue it. [prompt] marks one label of a controller prompt row
 * ([splitCoverPrompts]): it is translated on its own and its cover keeps to the
 * label's size, so the game's buttons beside it stay visible.
 */
data class CoverUnit(val text: String, val box: CoverBox, val lineHeight: Float, val prompt: Boolean = false)

/**
 * Splits the subtitle area's lines into separate subtitles, so speakers talking
 * one after another ("Cal: …" above "Jason: …") are matched and covered one by
 * one. A line starts a new subtitle when it begins with a speaker label, when it
 * is clearly separated from the subtitle above it, or when it does not overlap
 * it horizontally (another column of text). The lines below a speaker's line
 * continue it (a two-line subtitle).
 */
fun groupCoverUnits(lines: List<CoverLine>): List<CoverUnit> {
    val readable = lines.filter { it.text.isNotBlank() && it.box.height > 0f }
    // A line of only digits (a speedometer, a counter: "2", "65") beside words is
    // HUD, not subtitle: joined to the line below it, it moved the cover up (30 Nov log).
    val rows = if (readable.any { line -> line.text.any(Char::isLetter) })
        readable.filter { line -> line.text.any(Char::isLetter) } else readable
        .sortedWith(compareBy<CoverLine> { it.box.top }.thenBy { it.box.left })
    if (rows.isEmpty()) return emptyList()
    val typicalHeight = rows.map { it.box.height }.sorted()[rows.size / 2]
    val groups = ArrayList<MutableList<CoverLine>>()
    for (line in rows) {
        val current = groups.lastOrNull()
        val previousBox = current?.map { it.box }?.reduce(CoverBox::union)
        val startsNew = current == null || previousBox == null ||
            COVER_SPEAKER_LABEL.containsMatchIn(line.text) ||
            line.box.top - previousBox.bottom > typicalHeight * NEW_SUBTITLE_GAP_LINES ||
            // An objective under a finished line ("Dr. Bill: Shut the dog up!" over "Drive to the office"):
            // two texts close together, each covered on its own.
            (SENTENCE_END.containsMatchIn(current!!.last().text) && screenTextKind(listOf(line.text)) == ScreenTextKind.MISSION) ||
            (!line.box.overlapsHorizontally(previousBox) && !sameRowNeighbour(current!!.last().box, line.box, typicalHeight))
        if (startsNew) groups.add(mutableListOf(line)) else current!!.add(line)
    }
    return groups.map { group ->
        CoverUnit(
            text = readingOrder(group).joinToString(" ") { it.text.trim() },
            box = group.map { it.box }.reduce(CoverBox::union),
            lineHeight = group.map { it.box.height }.sorted()[group.size / 2],
        )
    }
}

/**
 * The translation chosen for one subtitle. [key] identifies the source line (the
 * same pack entry keeps the same key however OCR spells it); [immediate] lets a
 * certain match appear without waiting for a second frame.
 */
data class CoverMatch(
    val key: String,
    val text: String,
    val immediate: Boolean,
    /** Button icons (PNG, base64) drawn where [text] holds [ICON_PLACEHOLDER]. */
    val icons: List<String> = emptyList(),
    /** The pack line's English, when [text] is a pack line (a piece of it read later keeps this one). */
    val line: String? = null,
    /** [icons] are the line's own ([IconReads.steadyLineIcons]), not just this read's: they correct the ones shown. */
    val iconsSteady: Boolean = false,
)

data class CoverObservation(val unit: CoverUnit, val match: CoverMatch?)

/** What is drawn over the English: [box] is the English subtitle's place in the frame. */
data class CoverItem(
    val id: Int,
    val text: String,
    val box: CoverBox,
    val lineHeight: Float,
    val icons: List<String> = emptyList(),
    /** A prompt label: drawn at the English label's size, never wider than needed. */
    val fit: Boolean = false,
    /** The English it translates (its coloured words are found by it: AccentBook), or null. */
    val source: String? = null,
)

/**
 * Turns frame-by-frame subtitle reads into a calm list of covers.
 *
 * - A different translation at the same place replaces the shown one only after
 *   [confirmFrames] consecutive frames, so reads alternating between two
 *   spellings ("I just" / "T just") never flicker.
 * - The next subtitle of a conversation (a certain pack line with other words
 *   than the shown one) takes its place at once: waiting for a second read drew every
 *   line 70-150 ms late (GTA 6, 22 Dec log).
 * - A new subtitle appears at once when its match is certain, otherwise after
 *   [confirmFrames] consecutive frames.
 * - The box follows the English only when it really moves (more than half a
 *   line, or a clearly different size); OCR jitter does not shake it. A read of
 *   only part of the subtitle (one of its two lines) shrinks it only after
 *   [SHRINK_FRAMES] such frames in a row.
 * - A newer live translation replaces the shown one at once, but going back to
 *   the one it just replaced (a read alternating between "uh.." and "I, uh..")
 *   waits for [confirmFrames] frames like any other change.
 * - Missed reads do not remove a cover; it goes when its subtitle has not been
 *   seen for [missMillis].
 * - When no subtitle in the area is in the game pack, the area's live
 *   translation ([setLiveText]) covers all of its English as one box.
 * - With the read's [CoverTraces] (the whole screen's area), a cover whose text
 *   was not read stays while its place still looks as when its text was read
 *   ([CoverTrace]): OCR missing a line of a still menu does not take it down.
 * - A read that is the previous one again (the same frame, [observe]'s `fresh`
 *   false) confirms nothing: one misread is not confirmed by being reused.
 * - Where the place's pixels are unchanged ([CoverTrace.UNCHANGED]), another
 *   reading of it (two lines read as one, an icon read as a letter) is OCR's:
 *   the shown translation stays.
 * - With [reboundPatience], a cover that went and came back within
 *   [REBOUND_MILLIS] was still on screen: the area waits longer before taking
 *   a cover down ([missMillis] up to [MAX_PATIENCE] + 1 times) where the
 *   pixels cannot tell (no trace); a place that clearly changed goes on time.
 * - A list or card that closed goes with the first read without it: several covers not read whose places all hold
 *   another picture now ([CoverTrace.gone]). They stood over the map for 2.4 to 7.3 s (GTA 6, 25 Dec log).
 */
class SubtitleCoverTracker(
    /** How long a cover stays after its text was last read (the whole screen's area changes it: menus). */
    @Volatile var missMillis: Long = DEFAULT_MISS_MILLIS,
    private val confirmFrames: Int = DEFAULT_CONFIRM_FRAMES,
) {
    /**
     * Covers missed in a read go at once where a read cover overlaps them, or
     * when the read is another screen (the GTA 6 phone: a scrolled chat, the
     * message list after a chat), instead of mixing with the new ones.
     */
    @Volatile var dropCovered: Boolean = false

    /** The area learns from covers that went and came back ([REBOUND_MILLIS]): it waits longer before the next goes. */
    @Volatile var reboundPatience: Boolean = false

    /**
     * The area shows a menu page now: its lists and cards stand on ground of their own, so a place that holds another
     * picture has lost its text. Off, a label over the moving game is not taken for gone because the scene behind it changed.
     */
    @Volatile var onPage: Boolean = false

    /**
     * The area is read seldom now ([OcrAreaRest]): [missMillis] can pass with one read, and a single read that missed
     * the text took its cover down. A second one in a row must miss it too ([unsettled] areas are read first).
     */
    @Volatile var sparseReads: Boolean = false

    /** The last read missed a shown text or found a new one that waits for a second read. */
    @Volatile var unsettled: Boolean = false
        private set

    private fun overlaps(a: CoverBox, b: CoverBox) =
        minOf(a.right, b.right) > maxOf(a.left, b.left) && minOf(a.bottom, b.bottom) > maxOf(a.top, b.top)

    private class Shown(
        val id: Int,
        var key: String,
        var text: String,
        var box: CoverBox,
        var lineHeight: Float,
        var lastSeen: Long,
        var icons: List<String> = emptyList(),
        var fit: Boolean = false,
        var pendingKey: String? = null,
        var pendingCount: Int = 0,
        var shrinkCount: Int = 0,
        /** Frames in a row that read the same text elsewhere (or another size): one alone is OCR jitter. */
        var moveCount: Int = 0,
        /** Another box read for a button of the map, and how many reads in a row agree on it. */
        var nextBox: CoverBox? = null,
        var agreed: Int = 0,
        var previousKey: String? = null,
        var source: String? = null,
        /** Letters of the read that set [box]: a read with more (a second line) grows it at once. */
        var boxLetters: Int = letterCount(source),
        /** The place's [CoverTrace] when its text was read. */
        var trace: IntArray? = null,
        /** Reads in a row without its text and with another picture in its place. */
        var goneReads: Int = 0,
        /** Reads in a row that did not find its text. */
        var misses: Int = 0,
        /** The pack line's English ([CoverMatch.line]). */
        var line: String? = null,
    ) {
        /**
         * The last few ways OCR read its English: the coloured words settle on one of them
         * ("Inspect the chemicals"), the cover may have come up with another ("IInspect …").
         */
        private val reads = ArrayDeque<String>().apply { source?.let(::add) }

        fun addSource(text: String?) {
            if (text.isNullOrBlank() || text in reads) return
            reads.addLast(text)
            while (reads.size > MAX_SOURCES) reads.removeFirst()
        }

        /** The reads, one per line; null without any. */
        fun sources(): String? = reads.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private class Candidate(
        val key: String,
        val text: String,
        val box: CoverBox,
        val lineHeight: Float,
        val immediate: Boolean,
        val icons: List<String> = emptyList(),
        val fit: Boolean = false,
        val source: String? = null,
        val line: String? = null,
        val iconsSteady: Boolean = false,
    )

    private class Pending(var count: Int, var lastFrame: Long)

    private val shown = ArrayList<Shown>()
    private val pendingNew = HashMap<String, Pending>()
    private var liveText: String? = null
    private var liveSource: String? = null
    private var liveIcons: List<String> = emptyList()
    private var nextId = 1
    private var frame = 0L
    private var published: List<CoverItem> = emptyList()
    /** Keys of covers that went, and when ([reboundPatience]). */
    private val gone = LinkedHashMap<String, Long>()
    private var patience = 0

    /**
     * The area's current live translation (not from the game pack), or null.
     * [source] is the English it was made from: the translation is only drawn
     * over subtitles that read like it, never over other text that is still on
     * screen (a brand on a bottle) after its own subtitle has gone.
     */
    @Synchronized fun setLiveText(text: String?, source: String? = null, icons: List<String> = emptyList()) {
        liveText = text?.takeIf { it.isNotBlank() }
        liveSource = if (liveText == null) null else source?.takeIf { it.isNotBlank() }
        liveIcons = if (liveText == null) emptyList() else icons
    }

    /** The covers last returned, to send again when only their look changed. */
    @Synchronized fun current(): List<CoverItem> = published

    /** True while the area's live translation is set ([setLiveText]). */
    @Synchronized fun hasLiveText(): Boolean = liveText != null

    /** Forget everything (area turned off, stream stopped). Returns the empty list if covers were shown. */
    @Synchronized fun reset(): List<CoverItem>? {
        shown.clear()
        pendingNew.clear()
        liveText = null
        liveSource = null
        liveIcons = emptyList()
        frame = 0
        gone.clear()
        patience = 0
        return publish(emptyList())
    }

    /**
     * Share of the shown covers with a trace whose place still looks the same in [traces], or null when none can
     * be compared: the page under the covers has not changed.
     */
    @Synchronized fun stillShare(traces: CoverTraces): Float? {
        val compared = shown.filter { it.trace != null && traces.at(it.box) != null }
        if (compared.isEmpty()) return null
        return compared.count { CoverTrace.still(it.trace, traces.at(it.box)) }.toFloat() / compared.size
    }

    /**
     * Feed one frame. Returns the new cover list when what should be on screen changed, otherwise null.
     * [traces]: the places' traces in this frame (covers whose text was not read stay while theirs is still).
     * [fresh]: false when this read is the previous one again (same frame): it keeps covers but confirms no change.
     */
    @Synchronized fun observe(
        observations: List<CoverObservation>,
        now: Long,
        traces: CoverTraces? = null,
        fresh: Boolean = true,
    ): List<CoverItem>? {
        frame++
        val candidates = candidatesFrom(observations)
        val unassigned = candidates.toMutableList()
        val claimed = HashSet<Shown>()
        val added = ArrayList<Shown>()
        // The same source line first, wherever OCR now places it; then by place.
        for (item in shown) {
            // The same text twice on the whole screen ("first slot" in two lines of a Lies of P card): each cover
            // takes the reading nearest to it, or the two swapped places with every read. Where only one of them was read
            // (the job's name in the list and on its card, GTA 6's map), a cover whose own place still shows its text
            // leaves the reading elsewhere to a cover there: it went over and left two on one place, each in the other's way.
            val sameKey = (if (traces == null) unassigned.firstOrNull { it.key == item.key }
                else unassigned.filter { it.key == item.key && (overlaps(it.box, item.box) ||
                    !CoverTrace.still(item.trace, traces.at(item.box)) &&
                    shown.none { other -> other !== item && other !in claimed && other.key == it.key && overlaps(it.box, other.box) }) }
                    .minByOrNull { abs(it.box.centerY - item.box.centerY) + abs(it.box.centerX - item.box.centerX) }) ?: continue
            unassigned.remove(sameKey)
            claimed.add(item)
            keep(item, sameKey, now)
        }
        // Several texts read and none of them shown: another screen of the phone.
        val otherScreen = dropCovered && claimed.isEmpty() && candidates.size >= OTHER_SCREEN_TEXTS
        for (item in shown) {
            if (item in claimed) continue
            val atPlace = unassigned.filter { samePlace(item, it) }.minByOrNull { abs(it.box.centerY - item.box.centerY) } ?: continue
            unassigned.remove(atPlace)
            claimed.add(item)
            // The place's pixels did not change: another reading of the same text keeps the shown translation.
            if (traces != null && CoverTrace.unchanged(item.trace, traces.at(item.box))) {
                item.lastSeen = now
                item.pendingKey = null
                item.pendingCount = 0
                continue
            }
            // A piece of the shown pack line ("to use your phone" of "Press ◯ to use your phone": the
            // button and the verb read as scraps, iPad 21 Dec 2026) is the same text read in part.
            if (isPieceOfLine(atPlace.line, item.line)) {
                item.lastSeen = now
                item.pendingKey = null
                item.pendingCount = 0
                item.addSource(atPlace.source)
                continue
            }
            // The same button of the map in other letters ("SETDESTINATION").
            if (mapButtonOf(item.source)?.let { it == mapButtonOf(atPlace.source) } == true) {
                keep(item, atPlace, now)
                continue
            }
            replaceWhenConfirmed(item, atPlace, now, fresh,
                nextLine = fresh && !atPlace.fit && atPlace.immediate &&
                    // The next card of a menu where the last one stood: its text is certain and the old one's picture is gone.
                    if (traces != null) onPage && CoverTrace.gone(item.trace, traces.at(item.box))
                    else isNextLine(item, atPlace) || isWholeBubble(item, atPlace))
        }
        // The phone: a bubble read a little otherwise whose translation is still on its way is there all the same. It went
        // after a second of such reads and came back a moment later (23 Dec log).
        if (dropCovered) for (item in shown) if (item !in claimed && observations.any { (unit, match) -> match == null &&
                overlaps(unit.box, item.box) && item.sources()?.let { readsLike(unit.text, it) } == true }) item.lastSeen = now
        for (candidate in unassigned) {
            // A piece of a subtitle that is already covered (one of its lines
            // looked up on its own) never gets a second cover on top of it.
            if (claimed.any { mostlyInside(candidate.box, it.box) }) continue
            val pending = pendingNew.getOrPut(candidate.key) { Pending(0, frame - 1) }
            // A reused read keeps a pending text waiting; only a fresh one counts.
            pending.count = if (pending.lastFrame != frame - 1) 1 else if (fresh) pending.count + 1 else max(1, pending.count)
            pending.lastFrame = frame
            if (candidate.immediate || pending.count >= confirmFrames) {
                pendingNew.remove(candidate.key)
                shown.add(Shown(nextId++, candidate.key, candidate.text, candidate.box, candidate.lineHeight, now,
                    candidate.icons, candidate.fit, source = candidate.source, line = candidate.line).also { added.add(it) })
                cameBack(candidate.key, now)
            }
        }
        pendingNew.entries.removeAll { it.value.lastFrame < frame }
        if (traces != null) {
            // Read this time: the place's look with its text (again after the box moved).
            for (item in shown) if ((item in claimed || item in added) && item.trace == null) item.trace = traces.at(item.box)
            // Not read, but the place still looks as it did with its text: OCR missed it, the text is there.
            for (item in shown) if (item !in claimed && item !in added && CoverTrace.still(item.trace, traces.at(item.box)))
                item.lastSeen = now
        }
        // The map's buttons come and go together: one that OCR cannot read over the roads (a faint "SET DESTINATION") stays
        // while the others are read.
        val buttons = claimed.count { it.source?.let(::isMapButton) == true }
        if (traces != null && fresh && onPage) {
            val missed = shown.filter { it !in claimed && it !in added && it.trace != null && it.source?.let(::isMapButton) != true }
            val closed = missed.filter { CoverTrace.gone(it.trace, traces.at(it.box)) }
            // A row whose place happens to look a little alike (a road behind it) goes with the others.
            if (closed.size >= CLOSED_COVERS && closed.size >= missed.size * CLOSED_SHARE)
                shown.removeAll(missed.filterNot { CoverTrace.still(it.trace, traces.at(it.box)) }.toSet())
            // The map closed: none of its buttons is read and every one's place shows something else. They stood 1.5 s over
            // what came after it.
            val left = shown.filter { it.trace != null && it.source?.let(::isMapButton) == true }
            if (buttons == 0 && left.size >= CLOSED_BUTTONS && left.all { CoverTrace.gone(it.trace, traces.at(it.box)) })
                shown.removeAll(left.toSet())
            // One alone goes with the second such read.
            for (item in shown) item.goneReads = if (item in closed) item.goneReads + 1 else 0
            shown.removeAll { it.goneReads >= GONE_READS }
        }
        for (item in shown) item.misses = if (item.lastSeen == now) 0 else item.misses + 1
        shown.removeAll { item ->
            if (sparseReads && item.misses == 1) return@removeAll false
            // Patience only where the pixels cannot tell: a place that clearly changed (another page) goes on time.
            val judged = traces != null && item.trace != null &&
                traces.at(item.box)?.let { CoverTrace.likeness(item.trace!!, it) != null || CoverTrace.gone(item.trace, it) } == true
            val waitMillis = if (judged) missMillis else missMillis * (1 + patience)
            val patient = if (buttons >= 2 && item.source?.let(::isMapButton) == true) waitMillis * BUTTON_WAITS else waitMillis
            (now - item.lastSeen > patient).also { went -> if (went && reboundPatience) wentAway(item.key, now) }
        }
        // The same text shown twice on one place: the one read this time (else the older) stays.
        if (traces != null) {
            val twice = shown.filter { item -> shown.any { other -> other !== item && other.key == item.key && overlaps(other.box, item.box) &&
                (other in claimed || other in added).let { read ->
                    val own = item in claimed || item in added
                    if (read != own) read else other.id < item.id } } }
            shown.removeAll(twice)
        }
        // A cover not read this time where a read one now stands is old text that moved
        // away (a scrolled chat, another screen): it goes at once, not after missMillis.
        if (dropCovered) {
            val read = claimed + added
            shown.removeAll { item -> item !in read && (otherScreen || read.any { overlaps(it.box, item.box) }) }
        }
        unsettled = pendingNew.isNotEmpty() || shown.any { it.misses > 0 || it.pendingKey != null }
        return publish(shown.sortedWith(compareBy<Shown> { it.box.top }.thenBy { it.box.left })
            .map { CoverItem(it.id, it.text, it.box, it.lineHeight, it.icons, it.fit, it.sources()) })
    }

    private fun candidatesFrom(observations: List<CoverObservation>): List<Candidate> {
        val matched = observations.filter { it.match != null }
        if (matched.isNotEmpty()) return matched.map { (unit, match) ->
            Candidate(match!!.key, match.text, unit.box, unit.lineHeight, match.immediate, match.icons, unit.prompt, unit.text,
                match.line, match.iconsSteady)
        }
        val live = liveText ?: return emptyList()
        val source = liveSource
        // Prompt labels wait for their own translations; the whole area's live
        // text is never stretched over them.
        val lines = observations.filterNot { it.unit.prompt }
        val units = if (source == null) lines else lines.filter { readsLike(it.unit.text, source) }
        if (units.isEmpty()) return emptyList()
        val box = units.map { it.unit.box }.reduce(CoverBox::union)
        val lineHeight = units.map { it.unit.lineHeight }.sorted()[units.size / 2]
        // The live pipeline has already corroborated this text before showing it.
        return listOf(Candidate("$LIVE_KEY_PREFIX$live", live, box, lineHeight, immediate = true, icons = liveIcons,
            source = source ?: units.joinToString(" ") { it.unit.text }))
    }

    private fun wentAway(key: String, now: Long) {
        gone.remove(key)
        gone[key] = now
        while (gone.size > GONE_KEYS) gone.remove(gone.keys.first())
    }

    /** A cover that went a moment ago is shown again: its text was there all along; the area waits longer. */
    private fun cameBack(key: String, now: Long) {
        val at = gone.remove(key) ?: return
        if (reboundPatience && now - at <= REBOUND_MILLIS) patience = min(MAX_PATIENCE, patience + 1)
    }

    private fun keep(item: Shown, candidate: Candidate, now: Long) {
        item.lastSeen = now
        item.addSource(candidate.source)
        item.pendingKey = null
        item.pendingCount = 0
        // A button icon found a frame later is added once; a frame that misses
        // the icon never takes it away again. Only a line's own icons replace shown ones (a button recognised later).
        if (candidate.icons.isNotEmpty() && (item.icons.isEmpty() || candidate.iconsSteady && candidate.icons != item.icons)) {
            item.text = candidate.text
            item.icons = candidate.icons
        }
        // A message the game types out is one pack line that grows sentence by sentence ("Hey Lu, checking in." …): the
        // cover grows with it. It kept the first sentence for as long as the message stood (GTA 6 on the iPad, 23 Dec log).
        // A read that finds less of it again takes nothing away.
        if (candidate.line != null && candidate.text.length > item.text.length && candidate.text.startsWith(item.text)) {
            item.text = candidate.text
            item.icons = candidate.icons
            item.line = candidate.line
        }
        val lineHeight = max(item.lineHeight, candidate.lineHeight)
        if (!moved(item.box, candidate.box, lineHeight)) {
            item.shrinkCount = 0
            item.moveCount = 0
            return
        }
        // The map's buttons stand still while the map is dragged behind them: OCR takes a road for a letter of theirs or
        // leaves one out, and the box jumped. Another box counts once some reads in a row agree on it.
        if (overlaps(item.box, candidate.box) && candidate.source?.let(::isMapButton) == true) {
            item.agreed = if (item.nextBox?.let { !moved(it, candidate.box, lineHeight) } == true) item.agreed + 1 else 1
            item.nextBox = candidate.box
            if (item.agreed < BUTTON_FRAMES) return
            item.nextBox = null
            item.agreed = 0
            // What it grew by at the right is its icon, never its text; on the same row it keeps its height too.
            val sameRow = abs(candidate.box.centerY - item.box.centerY) <= lineHeight * MOVE_LINES
            item.box = if (sameRow) item.box.copy(left = candidate.box.left, right = min(candidate.box.right, item.box.right)) else candidate.box
            item.trace = null
            return
        }
        // A frame that read only part of the subtitle does not shrink its cover.
        if (inside(candidate.box, item.box, lineHeight)) {
            if (++item.shrinkCount < SHRINK_FRAMES) return
        // One frame with a scrap glued to the line (a speedometer needle beside GTA 6's
        // objective in a car, 16 Dec 2026) does not move or grow it: the box jumped every read.
        // A real move (another place, not overlapping) or more text (a second line) is drawn at once.
        } else if (overlaps(item.box, candidate.box) && letterCount(candidate.source) <= item.boxLetters + MORE_LETTERS &&
            ++item.moveCount < MOVE_FRAMES) return
        item.shrinkCount = 0
        item.moveCount = 0
        item.boxLetters = letterCount(candidate.source)
        item.box = candidate.box
        item.lineHeight = candidate.lineHeight
        item.trace = null
    }

    private fun mapButtonOf(source: String?): String? = source?.takeIf(::isMapButton)?.let(::uiCommandKey)

    private fun mostlyInside(inner: CoverBox, outer: CoverBox): Boolean {
        val width = min(inner.right, outer.right) - max(inner.left, outer.left)
        val height = min(inner.bottom, outer.bottom) - max(inner.top, outer.top)
        if (width <= 0f || height <= 0f) return false
        return width * height >= inner.width * inner.height * MOSTLY_INSIDE
    }

    private fun inside(inner: CoverBox, outer: CoverBox, lineHeight: Float): Boolean {
        val slack = lineHeight * SAME_PLACE_LINES
        return inner.left >= outer.left - slack && inner.right <= outer.right + slack &&
            inner.top >= outer.top - slack && inner.bottom <= outer.bottom + slack
    }

    private fun replaceWhenConfirmed(item: Shown, candidate: Candidate, now: Long, fresh: Boolean = true,
        nextLine: Boolean = false) {
        val live = candidate.key.startsWith(LIVE_KEY_PREFIX) && item.key.startsWith(LIVE_KEY_PREFIX) &&
            candidate.key != item.previousKey
        // The same read again (the same frame) is no second sighting of a change.
        if (item.pendingKey == candidate.key) { if (fresh) item.pendingCount++ } else {
            item.pendingKey = candidate.key
            item.pendingCount = 1
        }
        // The shown subtitle stays meanwhile: a read that alternates never flickers.
        item.lastSeen = now
        if (!live && !nextLine && item.pendingCount < confirmFrames) return
        item.previousKey = item.key
        item.key = candidate.key
        item.text = candidate.text
        item.icons = candidate.icons
        item.fit = candidate.fit
        item.source = candidate.source
        item.line = candidate.line
        item.addSource(candidate.source)
        item.boxLetters = letterCount(candidate.source)
        item.box = candidate.box
        item.lineHeight = candidate.lineHeight
        item.trace = null
        item.lastSeen = now
        item.pendingKey = null
        item.pendingCount = 0
        item.shrinkCount = 0
    }

    /** Another line of the conversation, not another reading of the shown one or a piece of it. */
    private fun isNextLine(item: Shown, candidate: Candidate): Boolean {
        // Pack lines only: a live translation of a garbled read is not certain enough.
        if (candidate.key == item.previousKey || candidate.line == null) return false
        val shownText = item.source ?: return false
        val text = candidate.source ?: return false
        return coverWords(text).size >= NEXT_LINE_WORDS && coverWords(shownText).size >= NEXT_LINE_WORDS &&
            !readsLike(text, shownText) && !readsLike(shownText, text)
    }

    /**
     * The phone's message read whole where only pieces of it were read before (the phone still coming up): the pieces'
     * own translations ("wanna pro" for "wanna promise") stood for 0.8 s after the first whole read, because a
     * piece in the read between started the count again (GTA 6 on the iPad, 23 Dec log).
     */
    private fun isWholeBubble(item: Shown, candidate: Candidate): Boolean {
        if (!dropCovered || candidate.key == item.previousKey || candidate.line == null) return false
        val piece = item.source ?: return false
        val whole = candidate.source ?: return false
        return letterCount(whole) > letterCount(piece) + MORE_LETTERS && readsLike(piece, whole) &&
            inside(item.box, candidate.box, candidate.lineHeight)
    }

    private fun samePlace(item: Shown, candidate: Candidate): Boolean {
        val lineHeight = max(item.lineHeight, candidate.lineHeight)
        return item.box.overlapsHorizontally(candidate.box) &&
            min(item.box.bottom, candidate.box.bottom) - max(item.box.top, candidate.box.top) > -lineHeight * SAME_PLACE_LINES
    }

    private fun moved(old: CoverBox, new: CoverBox, lineHeight: Float): Boolean =
        abs(new.centerY - old.centerY) > lineHeight * MOVE_LINES ||
            abs(new.centerX - old.centerX) > lineHeight * MOVE_LINES * 2 ||
            abs(new.width - old.width) > old.width * RESIZE_RATIO ||
            abs(new.height - old.height) > old.height * RESIZE_RATIO

    /** At least half of the subtitle's words appear in the English the live translation came from. */
    private fun readsLike(unitText: String, source: String): Boolean {
        val words = coverWords(unitText)
        if (words.isEmpty()) return false
        val sourceWords = coverWords(source).toHashSet()
        return words.count { it in sourceWords } * 2 >= words.size
    }

    private fun coverWords(text: String): List<String> =
        COVER_WORD.findAll(text.lowercase()).map { it.value }.filter { it.length >= 2 }.toList()

    private fun publish(items: List<CoverItem>): List<CoverItem>? {
        if (items == published) return null
        val sameLook = items.size == published.size && items.zip(published).all { (a, b) -> a.copy(source = b.source) == b }
        published = items
        // Only another way of reading the English: nothing to draw again (its coloured words are checked apart).
        return if (sameLook) null else items
    }

    companion object {
        const val DEFAULT_MISS_MILLIS = 800L
        /** A read of this many texts, none of them shown, is another screen ([dropCovered]). */
        private const val OTHER_SCREEN_TEXTS = 2
        const val DEFAULT_CONFIRM_FRAMES = 2
        /** Words both texts need before one can be told to be the next line ([isNextLine]). */
        private const val NEXT_LINE_WORDS = 3
        private const val LIVE_KEY_PREFIX = "live:"
        private const val MOVE_LINES = 0.5f
        private const val RESIZE_RATIO = 0.25f
        private const val SAME_PLACE_LINES = 0.5f
        private const val SHRINK_FRAMES = 3
        private const val BUTTON_FRAMES = 4
        private const val BUTTON_WAITS = 5
        /** This many missed covers, and this share of them, whose places changed: their list or card closed. */
        private const val CLOSED_COVERS = 2
        private const val GONE_READS = 2
        private const val CLOSED_BUTTONS = 3
        private const val CLOSED_SHARE = 0.6f
        private const val MOVE_FRAMES = 2
        /** Reads of a cover's English kept for finding its coloured words. */
        private const val MAX_SOURCES = 6
        /** Letters a read must add to count as more text, not a scrap read with it. */
        private const val MORE_LETTERS = 2

        private fun letterCount(text: String?) = text?.count(Char::isLetter) ?: 0
        private const val MOSTLY_INSIDE = 0.6f
        /** A cover shown again this soon after it went was still on screen ([reboundPatience]). */
        const val REBOUND_MILLIS = 10_000L
        /** [missMillis] grows to at most (1 + this) times. */
        const val MAX_PATIENCE = 2
        private const val GONE_KEYS = 64
    }
}

/**
 * The words of one OCR line without the letterless tokens at its ends that stand
 * apart from the rest ("65 70 Drive to the office", "Drive to the office 2 7"): a
 * speedometer or counter beside the text. A number close to its words ("Call
 * 911") stays. Null when nothing is dropped or the line has no letters.
 */
fun strayNumberEdges(words: List<String>, boxes: List<CoverBox>): IntRange? {
    if (words.size != boxes.size) return null
    val lettered = words.indices.filter { index -> words[index].any(Char::isLetter) }
    if (lettered.isEmpty()) return null
    val height = lettered.map { boxes[it].height }.sorted()[lettered.size / 2]
    // Apart from the word beside it: a wide gap, or another row (ML Kit may join them).
    fun apart(number: CoverBox, word: CoverBox) =
        max(number.left - word.right, word.left - number.right) >= height * STRAY_NUMBER_GAP_LINES ||
            abs(number.centerY - word.centerY) > height * 0.5f
    var first = lettered.first()
    var last = lettered.last()
    // A button glyph or a bracket at the edge ("🔺", "《") comes and goes from
    // read to read: it must not move the cover (OcrDecorations.kt).
    while (first > 0 && !isOcrDecorationOnly(words[first - 1]) && !apart(boxes[first - 1], boxes[first])) first--
    while (last < words.lastIndex && !isOcrDecorationOnly(words[last + 1]) && !apart(boxes[last + 1], boxes[last])) last++
    return if (first == 0 && last == words.lastIndex) null else first..last
}

/**
 * OCR may split one subtitle row into two lines at a button icon ("Hold" and
 * "to view…"); a line beside the previous one on the same row continues it.
 */
private fun sameRowNeighbour(previous: CoverBox, line: CoverBox, typicalHeight: Float): Boolean {
    val overlap = min(previous.bottom, line.bottom) - max(previous.top, line.top)
    val gap = max(line.left - previous.right, previous.left - line.right)
    return overlap >= min(previous.height, line.height) * 0.5f && gap >= 0f && gap <= typicalHeight * SAME_ROW_GAP_LINES
}

/** Rows top to bottom, each row left to right. */
private fun readingOrder(lines: List<CoverLine>): List<CoverLine> {
    val rows = ArrayList<MutableList<CoverLine>>()
    for (line in lines.sortedBy { it.box.top }) {
        val row = rows.lastOrNull()?.takeIf { row -> abs(row.first().box.centerY - line.box.centerY) <= row.first().box.height * 0.5f }
        if (row != null) row.add(line) else rows.add(mutableListOf(line))
    }
    return rows.flatMap { row -> row.sortedBy { it.box.left } }
}

private const val SAME_ROW_GAP_LINES = 3.5f
/** A letterless token this many line heights from the words beside it is HUD. */
private const val STRAY_NUMBER_GAP_LINES = 1f
private const val NEW_SUBTITLE_GAP_LINES = 0.8f
private val SENTENCE_END = Regex("""[.!?…]["'’”)]?\s*$""")
private val COVER_WORD = Regex("""[\p{L}\p{N}]+""")
private val COVER_SPEAKER_LABEL = Regex("""^\s*[-–—]?\s*\p{Lu}[\p{L}\p{N} .’'&-]{0,24}:\s*\S""")

/**
 * [piece] is a part of the pack line [whole]: two words or more of it, in order, and not all of it. Both are the pack's
 * own English, so a part is the same text read without its button and verb, not another line.
 */
fun isPieceOfLine(piece: String?, whole: String?): Boolean {
    if (piece == null || whole == null) return false
    val part = LINE_WORD.findAll(piece.lowercase()).map { it.value }.toList()
    val all = LINE_WORD.findAll(whole.lowercase()).map { it.value }.toList()
    if (part.size < MIN_PIECE_WORDS || part.size >= all.size) return false
    return (0..all.size - part.size).any { start -> all.subList(start, start + part.size) == part }
}

private const val MIN_PIECE_WORDS = 2
private val LINE_WORD = Regex("""[\p{L}\p{N}']+""")
