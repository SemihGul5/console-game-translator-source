package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A cheap look at the whole frame before the screen's area runs OCR ("Ekran
 * yazılarını otomatik çevir"): a 640×360 copy (nearest pixel, so thin letters
 * keep their contrast; couchsubs test frames: Elden Ring's thin HUD font was
 * lost with smoothing) split into 32×18 tiles. Two
 * savings, side by side so the log shows what each one brings (SCREEN_SCAN):
 *
 * - Ours: the frame has not changed since the last OCR (same tile brightness,
 *   same text tiles): the last OCR result is used again, no OCR.
 * - CouchSubs' idea (AGPL; no code taken): tiles that look like text (many
 *   sharp light/dark edges, both light and dark ink) and stay put between
 *   two looks; OCR runs only on the box around them, or not at all when
 *   there are none. Scenery that moves is no text; a still scene is read.
 *
 * Boxes are frame shares [left, top, width, height].
 */
class ScreenScan {
    /**
     * One look at the frame. [calmShare]: the share of the tiles without text whose brightness hardly varies
     * (deviation under [CALM_DEVIATION]); [textGroups]: how many separate groups the text tiles form.
     */
    class Look(
        val textLike: BooleanArray,
        val means: FloatArray,
        val signatures: LongArray,
        val calmShare: Float = 0f,
        val textGroups: Int = 0,
    ) {
        /**
         * The look of a game menu from CouchSubs' rule (ScreenTextDetector.isMenu, AGPL; see
         * docs/couchsubs-alinanlar.md): several groups of text, and most of the frame around them blurred or
         * dimmed (the scene behind the menu). A dark game scene looks the same, so this alone is no menu:
         * [menuCommandHits] and [menuLayoutHits] also need the menu's words or its layout.
         */
        val menuBackdrop get() = textGroups >= MENU_GROUPS && calmShare >= MENU_CALM_SHARE
    }

    sealed class Plan {
        /** Nothing like text outside the user's areas: no OCR, the screen's covers go. */
        object NoText : Plan()
        /** Same frame as the last OCR: read its result again over [region]. */
        class Reuse(val region: FloatArray) : Plan()
        /** OCR over [region] (the whole frame or the box around the text tiles). */
        class Read(
            val region: FloatArray,
            val tiles: BooleanArray,
            /** Only this share of [region] changed since the last OCR: read it alone ([ScreenPart]); null: all of it. */
            val part: FloatArray? = null,
            /** This read looks a second time at what the last one read first. */
            val confirms: Boolean = false,
        ) : Plan()
    }

    private var previous: Look? = null
    private var previousText: BooleanArray? = null
    /** Looks in a row each tile's pattern moved (text that changed moves once; scenery keeps moving). */
    private val movingRuns = IntArray(TILES)
    private var lastOcr: Look? = null
    private var lastOcrText: BooleanArray? = null
    private var lastOcrRegion: FloatArray? = null
    /** When the last OCR of the whole region ran: parts read since then do not put off the next one. */
    private var lastOcrAt = Long.MIN_VALUE / 2
    /** The last OCR's text blocks and what it read for the first time, shares of its region. */
    private var lastBlocks: List<FloatArray>? = null
    private var unconfirmed: FloatArray? = null
    /** The box OCR ran over; kept while the text stays inside it, so a line keeps its place in the crop. */
    private var sticky: FloatArray? = null
    private var smallerLooks = 0

    /** The last look showed a menu's backdrop ([Look.menuBackdrop]); read by the menu watch of the same read. */
    @Volatile var menuBackdrop = false
        private set
    private val map = ScreenMapPanel()
    /** The last look showed the map page's panel ([ScreenMapPanel]). */
    val mapPanel get() = map.panel

    // Counters for SCREEN_SCAN_STATS.
    var looks = 0; private set
    var reused = 0; private set
    var noText = 0; private set
    var cropped = 0; private set
    var full = 0; private set
    var croppedShare = 0.0; private set
    var parts = 0; private set
    var partShare = 0.0; private set

    @Synchronized
    fun reset() {
        previous = null; previousText = null
        movingRuns.fill(0)
        lastOcr = null; lastOcrText = null; lastOcrRegion = null
        lastBlocks = null; unconfirmed = null
        lastOcrAt = Long.MIN_VALUE / 2
        sticky = null; smallerLooks = 0
        menuBackdrop = false
        map.reset()
    }

    @Synchronized
    fun resetStats() {
        looks = 0; reused = 0; noText = 0; cropped = 0; full = 0; croppedShare = 0.0; parts = 0; partShare = 0.0
    }

    /**
     * What to do with this look. [owned]: tiles inside the user's areas (their
     * text is theirs; ignored here, also for "same frame"); null while a menu
     * is up (the screen's area reads everything then).
     */
    @Synchronized
    fun plan(look: Look, owned: BooleanArray?, now: Long): Plan {
        looks++
        menuBackdrop = look.menuBackdrop
        map.observe(look)
        val before = previous
        val beforeText = previousText
        val text = BooleanArray(TILES) { tile ->
            if (owned != null && owned[tile] || !look.textLike[tile]) return@BooleanArray false
            // Text stays put; scenery that moves with the camera does not. A tile
            // already taken for text keeps it (its background may move behind it).
            val bits = if (before == null) 0 else hamming(before.signatures[tile], look.signatures[tile])
            movingRuns[tile] = if (bits <= STABLE_BITS) 0 else movingRuns[tile] + 1
            // A text tile whose words just changed ("LOW" -> "VERY LOW") stays text for a look.
            bits <= STABLE_BITS || (beforeText?.get(tile) == true && (bits <= KEPT_TEXT_BITS || movingRuns[tile] <= 1))
        }
        previous = look
        previousText = text
        val last = lastOcr
        val lastText = lastOcrText
        val lastRegion = lastOcrRegion
        if (last != null && lastText != null && lastRegion != null && now - lastOcrAt < FORCE_MILLIS &&
            same(last, look, lastText, text, owned)) {
            // A menu's text read for the first time waited for the next forced read (2.5 s) to be confirmed: a still
            // page is looked at once more right away.
            val first = unconfirmed
            if (owned == null && first != null && lastBlocks != null) {
                val part = ScreenPart.around(first, lastBlocks!!)
                return read(Plan.Read(lastRegion, lastText, part, confirms = true))
            }
            reused++
            return Plan.Reuse(lastRegion)
        }
        if (text.none { it }) {
            noText++
            return Plan.NoText
        }
        // A menu page of which only a part changed (the map's card, a list's chosen row): that part alone.
        if (owned == null && last != null && lastText != null && lastRegion != null && now - lastOcrAt < FORCE_MILLIS) {
            changedPart(last, look, lastText, text, lastRegion)?.let { return read(Plan.Read(lastRegion, text, it)) }
        }
        val found = boxOf(text).let { if (it[2] * it[3] >= FULL_SHARE) floatArrayOf(0f, 0f, 1f, 1f) else it }
        val region = stickyRegion(found)
        return read(Plan.Read(region, text))
    }

    private fun read(plan: Plan.Read): Plan.Read {
        val share = plan.region[2] * plan.region[3]
        if (plan.part != null) {
            parts++
            partShare += plan.part[2] * plan.part[3]
        } else if (share >= 1f) full++ else {
            cropped++
            croppedShare += share
        }
        return plan
    }

    /** The share of [region] that changed since the last OCR, with what is still unconfirmed; null: read all of it. */
    private fun changedPart(last: Look, look: Look, lastText: BooleanArray, text: BooleanArray, region: FloatArray): FloatArray? {
        val blocks = lastBlocks ?: return null
        val changed = BooleanArray(TILES) { tile ->
            lastText[tile] != text[tile] || abs(last.means[tile] - look.means[tile]) > SAME_TILE ||
                text[tile] && hamming(last.signatures[tile], look.signatures[tile]) > SAME_TEXT_BITS
        }
        // A slow fade moves every tile a little: no tile tells where.
        if (changed.none { it }) return null
        val box = boxOf(changed)
        if (!contains(region, box)) return null
        var left = (box[0] - region[0]) / region[2]
        var top = (box[1] - region[1]) / region[3]
        var right = left + box[2] / region[2]
        var bottom = top + box[3] / region[3]
        unconfirmed?.let {
            left = min(left, it[0]); top = min(top, it[1])
            right = max(right, it[0] + it[2]); bottom = max(bottom, it[1] + it[3])
        }
        return ScreenPart.around(floatArrayOf(left, top, right - left, bottom - top), blocks)
    }

    /**
     * The crop stays the same while the text stays inside it: the scene and
     * settle checks compare a line's place within the crop, and a crop that
     * changed with every look made still text look moving. It shrinks only
     * after the text has stood in a much smaller box for a while.
     */
    private fun stickyRegion(found: FloatArray): FloatArray {
        val kept = sticky
        if (kept != null && contains(kept, found)) {
            smallerLooks = if (found[2] * found[3] < kept[2] * kept[3] * SHRINK_SHARE) smallerLooks + 1 else 0
            if (smallerLooks < SHRINK_LOOKS) return kept
        }
        smallerLooks = 0
        sticky = found
        return found
    }

    private fun contains(outer: FloatArray, inner: FloatArray) =
        inner[0] >= outer[0] - EPSILON && inner[1] >= outer[1] - EPSILON &&
            inner[0] + inner[2] <= outer[0] + outer[2] + EPSILON && inner[1] + inner[3] <= outer[1] + outer[3] + EPSILON

    /** The OCR of [plan] ran on [look]: later looks compare with it. */
    @Synchronized
    fun ocrDone(look: Look, plan: Plan.Read, now: Long, blocks: List<FloatArray>? = null) {
        lastOcr = look
        lastOcrText = plan.tiles
        lastOcrRegion = plan.region
        lastBlocks = blocks
        unconfirmed = if (plan.confirms) null else plan.part ?: floatArrayOf(0f, 0f, 1f, 1f)
        if (plan.part == null) lastOcrAt = now
    }

    /** No text: nothing to reuse. */
    @Synchronized
    fun cleared() {
        lastOcr = null; lastOcrText = null; lastOcrRegion = null
        lastBlocks = null; unconfirmed = null
    }

    private fun same(a: Look, b: Look, aText: BooleanArray, bText: BooleanArray, owned: BooleanArray?): Boolean {
        var sum = 0f
        var count = 0
        var changed = 0
        for (tile in 0 until TILES) {
            if (owned != null && owned[tile]) continue
            if (aText[tile] != bText[tile]) return false
            val diff = abs(a.means[tile] - b.means[tile])
            // A blinking map marker or a moving cursor away from the text is still the same frame.
            if (diff > SAME_TILE) {
                if (bText[tile] || ++changed > SAME_CHANGED_TILES) return false
                continue
            }
            // A text tile whose ink changed ("LOW" -> "VERY LOW") is a new frame.
            if (bText[tile] && hamming(a.signatures[tile], b.signatures[tile]) > SAME_TEXT_BITS) return false
            sum += diff
            count++
        }
        return count == 0 || sum / count <= SAME_MEAN
    }

    companion object {
        const val COLUMNS = 32
        const val ROWS = 18
        const val TILES = COLUMNS * ROWS
        const val WIDTH = 640
        const val HEIGHT = 360
        private const val TILE_W = WIDTH / COLUMNS
        private const val TILE_H = HEIGHT / ROWS

        /** A sharp edge between two neighbouring pixels, in brightness. */
        const val EDGE = 30
        /** A text tile has this many sharp edges… */
        const val MIN_EDGES = 10
        /** …and this many light and this many dark pixels (light text on dark, or dark on light). */
        const val MIN_INK = 3
        const val BRIGHT = 150
        const val DARK = 110
        /** A tile stays put between two looks: its ink pattern differs in at most this many of 64 points. */
        const val STABLE_BITS = 10
        /** A tile taken for text last time keeps it while its pattern moves less than this (scenery behind it). */
        const val KEPT_TEXT_BITS = 16
        /** Same frame: no tile's brightness moved more than this, on average no more than [SAME_MEAN]… */
        const val SAME_TILE = 12f
        const val SAME_MEAN = 2.5f
        /** …apart from at most this many tiles without text (a blinking marker; 29 Nov log: a still map was rarely "same"). */
        const val SAME_CHANGED_TILES = 3
        /** …and no text tile's ink pattern by more than this. */
        const val SAME_TEXT_BITS = 4
        /** A real OCR at least this often, even on a still screen. */
        const val FORCE_MILLIS = 2_500L
        /**
         * The box around the text tiles grows by this many tiles up and down, and by one more to the sides: a line's
         * short last word is too little ink for a text tile, and the crop cut it off ("…Undead Legion by one of").
         */
        const val PAD_TILES = 1
        const val PAD_COLUMNS = 2
        /** A box this big (share of the frame) is read as the whole frame. */
        const val FULL_SHARE = 0.6f
        /** The crop shrinks once the text stood in a box this much smaller… */
        const val SHRINK_SHARE = 0.5f
        /** …for this many looks in a row (about 4 s). */
        const val SHRINK_LOOKS = 6
        private const val EPSILON = 0.001f

        /** A tile is calm (blurred or dimmed) when its brightness deviation is under this (CouchSubs: 18). */
        const val CALM_DEVIATION = 18f
        /** A menu's backdrop: at least this share of the tiles without text is calm (CouchSubs: 60 %)… */
        const val MENU_CALM_SHARE = 0.6f
        /** …around at least this many groups of text tiles (CouchSubs: 3). */
        const val MENU_GROUPS = 3

        /** Looks at [luma] (brightness 0-255, [WIDTH]×[HEIGHT], row by row). */
        fun look(luma: IntArray): Look {
            val textLike = BooleanArray(TILES)
            val means = FloatArray(TILES)
            val signatures = LongArray(TILES)
            val deviations = FloatArray(TILES)
            for (row in 0 until ROWS) for (column in 0 until COLUMNS) {
                val tile = row * COLUMNS + column
                val x0 = column * TILE_W
                val y0 = row * TILE_H
                var sum = 0L
                var squares = 0L
                var edges = 0
                var bright = 0
                var dark = 0
                for (y in y0 until y0 + TILE_H) {
                    var left = luma[y * WIDTH + x0]
                    for (x in x0 until x0 + TILE_W) {
                        val value = luma[y * WIDTH + x]
                        sum += value
                        squares += value.toLong() * value
                        if (value >= BRIGHT) bright++ else if (value <= DARK) dark++
                        if (x > x0 && abs(value - left) >= EDGE) edges++
                        left = value
                    }
                }
                val mean = sum.toFloat() / (TILE_W * TILE_H)
                means[tile] = mean
                deviations[tile] = kotlin.math.sqrt(max(0f, squares.toFloat() / (TILE_W * TILE_H) - mean * mean))
                textLike[tile] = edges >= MIN_EDGES && bright >= MIN_INK && dark >= MIN_INK
                // 8×8 points: brighter than the tile's mean or not.
                var bits = 0L
                for (sy in 0 until 8) for (sx in 0 until 8) {
                    val x = x0 + (sx * TILE_W + TILE_W / 2) / 8
                    val y = y0 + (sy * TILE_H + TILE_H / 2) / 8
                    if (luma[y * WIDTH + x] > mean) bits = bits or (1L shl (sy * 8 + sx))
                }
                signatures[tile] = bits
            }
            val quiet = (0 until TILES).filter { !textLike[it] }
            val calm = if (quiet.isEmpty()) 0f else quiet.count { deviations[it] < CALM_DEVIATION }.toFloat() / quiet.size
            return Look(textLike, means, signatures, calm, groups(textLike))
        }

        /**
         * How many groups [tiles] form: neighbours up, down, left and right, and along a row across one empty tile
         * (a word gap). CouchSubs' ScreenTextDetector.components, counting only.
         */
        fun groups(tiles: BooleanArray): Int {
            val seen = BooleanArray(TILES)
            val stack = ArrayList<Int>()
            var count = 0
            for (start in 0 until TILES) {
                if (!tiles[start] || seen[start]) continue
                count++
                seen[start] = true
                stack.add(start)
                while (stack.isNotEmpty()) {
                    val index = stack.removeAt(stack.lastIndex)
                    val column = index % COLUMNS
                    val row = index / COLUMNS
                    for (next in intArrayOf(
                        if (column > 0) index - 1 else -1, if (column < COLUMNS - 1) index + 1 else -1,
                        if (column > 1) index - 2 else -1, if (column < COLUMNS - 2) index + 2 else -1,
                        if (row > 0) index - COLUMNS else -1, if (row < ROWS - 1) index + COLUMNS else -1,
                    )) if (next >= 0 && tiles[next] && !seen[next]) {
                        seen[next] = true
                        stack.add(next)
                    }
                }
            }
            return count
        }

        /** Tiles whose centre stands inside one of [areas] (frame shares). */
        fun owned(areas: List<FloatArray>): BooleanArray = BooleanArray(TILES) { tile ->
            val x = (tile % COLUMNS + 0.5f) / COLUMNS
            val y = (tile / COLUMNS + 0.5f) / ROWS
            areas.any { area -> area.size >= 4 && x in area[0]..area[0] + area[2] && y in area[1]..area[1] + area[3] }
        }

        /** The padded box around [tiles], as a frame share. */
        fun boxOf(tiles: BooleanArray): FloatArray {
            var left = COLUMNS; var top = ROWS; var right = -1; var bottom = -1
            for (tile in 0 until TILES) if (tiles[tile]) {
                val column = tile % COLUMNS
                val row = tile / COLUMNS
                left = min(left, column); right = max(right, column)
                top = min(top, row); bottom = max(bottom, row)
            }
            if (right < 0) return floatArrayOf(0f, 0f, 1f, 1f)
            left = max(0, left - PAD_COLUMNS); top = max(0, top - PAD_TILES)
            right = min(COLUMNS - 1, right + PAD_COLUMNS); bottom = min(ROWS - 1, bottom + PAD_TILES)
            return floatArrayOf(
                left.toFloat() / COLUMNS, top.toFloat() / ROWS,
                (right - left + 1).toFloat() / COLUMNS, (bottom - top + 1).toFloat() / ROWS,
            )
        }

        private fun hamming(a: Long, b: Long) = (a xor b).countOneBits()
    }
}
