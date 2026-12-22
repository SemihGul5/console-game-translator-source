package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Room for a one-line label's translation. Receivers write it inside the English label's box and shrink it to that
 * width, down to half size: games set their menus in narrow fonts and Turkish runs longer, so "Hold" → "Basılı Tut"
 * or "Off" → "Kapalı" came out at 9 px beside rows of 20 px (Marvel's Wolverine, RDR 1 and 2 on the test bench,
 * 22 Dec 2026). Where the panel beside the label is empty, its cover is sent wider instead, just as wide as the
 * translation needs; receivers centre the text in the box, so it still starts (or ends) at the English's edge.
 */
object ScreenLabelRoom {
    /** How far the ground beside a label is looked at, in line heights. */
    const val REACH_LINES = 12f

    /** The subtitle font on the receivers (22 dp of 540): no label is written larger. */
    const val MAX_FONT_SHARE = 22f / 540f

    /** The letters' height as a share of the label's box (receivers' FIT_HEIGHT_RATIO). */
    const val FONT_SHARE = 0.95f

    /**
     * The empty ground beside [box] (frame) on its own row, as the frame's x of its left and right end: columns whose
     * points stay near [ground] (0xRRGGBB) and change only softly (a blurred scene) from one to the next. An icon, a
     * slider, a frame or other text ends it, a small gap before it. [bitmap] is the [region] of the frame.
     */
    fun freeAround(box: CoverBox, ground: Int, bitmap: OcrPixels, region: FloatArray): FreeRoom? {
        if (region.size < 4 || region[2] <= 0f || region[3] <= 0f || bitmap.isRecycled) return null
        val width = bitmap.width
        val left = ((box.left - region[0]) / region[2] * width).toInt()
        val right = ((box.right - region[0]) / region[2] * width).toInt()
        val top = ((box.top - region[1]) / region[3] * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = ((box.bottom - region[1]) / region[3] * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val line = bottom - top
        if (line < MIN_LINE || right <= left) return null
        val step = max(1, line / COLUMN_STEPS)
        val margin = (line * MARGIN_LINES).toInt()
        val reach = (line * REACH_LINES).toInt()
        val base = luma(ground)
        fun column(x: Int): IntArray? {
            val points = IntArray(ROWS) { row -> luma(bitmap.getPixel(x, top + line * row / (ROWS - 1))) }
            return points.takeIf { it.all { value -> abs(value - base) <= GROUND_SLACK } }
        }
        // OCR's box often leaves out an edge of the first or last letter: where the ground really starts, within
        // [INK_LINES] and with [INK_GROUND_LINES] of it behind (the inside of a round button is less).
        fun groundFrom(from: Int, direction: Int, most: Float, ground: Float): Int? {
            val needed = (line * ground).toInt().coerceAtLeast(2)
            var x = from
            while (x in 0 until width && abs(x - from) <= line * most) {
                if ((0..needed).all { n -> (x + direction * n).let { it !in 0 until width || column(it) != null } }) return x
                x += direction
            }
            return null
        }
        // At the left a whole letter may be missing, close to an icon ("O" of "Other Features", FF7 Remake): the gap
        // before it will do. At the right that would be a button ("2D VIEW (R3)", GTA 6).
        fun inkEnd(from: Int, direction: Int) = groundFrom(from, direction, INK_LINES, INK_GROUND_LINES)
            ?: if (direction < 0) groundFrom(from, direction, LETTER_LINES, ICON_GAP_LINES) else null
        fun free(from: Int, direction: Int): Int {
            var last = from
            var before: IntArray? = null
            // Past the soft edge of the last letter, which is no step on the ground.
            var x = from + direction * (line * SOFT_EDGE_LINES).toInt()
            while (x in 0 until width && abs(x - from) <= reach) {
                val now = column(x) ?: break
                if (before != null && now.indices.any { abs(now[it] - before!![it]) > STEP_SLACK }) break
                before = now
                last = x
                x += direction * step
            }
            // The frame's edge or the reach ends it too: the same small gap is kept.
            return if (direction > 0) max(from, last - margin) else min(from, last + margin)
        }
        fun frameX(x: Int) = region[0] + x.toFloat() / width * region[2]
        val inkLeft = inkEnd(left, -1)
        val inkRight = inkEnd(right, 1)
        val letters = min(box.left, frameX(inkLeft ?: left)) to max(box.right, frameX(inkRight ?: right))
        return FreeRoom(
            if (inkLeft == null) letters.first else min(letters.first, frameX(free(inkLeft, -1))),
            if (inkRight == null) letters.second else max(letters.second, frameX(free(inkRight, 1))),
            letters.first, letters.second,
        )
    }

    /**
     * [items] with each one-line label's box widened into its free room ([TextColours.free] of [colours], by cover id)
     * when its translation is wider than the English. Labels in a column keep the edge they share (a list's left edge,
     * its values' right edge or middle); one alone grows to the right, then to the left. [grouped]: covers written at one
     * size with others ([ScreenLabelGroups]), whose size counts more than that edge.
     */
    fun widened(items: List<CoverItem>, colours: Map<Int, TextColours>, grouped: Set<Int> = emptySet()): List<CoverItem> {
        val labels = items.filter { it.box.height < it.lineHeight * MAX_LABEL_LINES }
        if (labels.isEmpty()) return items
        val placed = items.mapTo(ArrayList()) { it.box }
        for ((index, item) in items.withIndex()) {
            if (item !in labels) continue
            val free = colours[item.id]?.free ?: continue
            val font = min(item.box.height * FONT_SHARE, MAX_FONT_SHARE)
            // No other cover's place is taken, whatever the pixels say.
            val sameRow = placed.filterIndexed { at, other ->
                at != index && min(other.bottom, item.box.bottom) > max(other.top, item.box.top) }
            val gap = item.box.height * FRAME_HEIGHT_TO_WIDTH * MARGIN_LINES
            val leftEnd = max(free.left, sameRow.filter { it.centerX < item.box.centerX }.maxOfOrNull { it.right + gap } ?: 0f)
            val rightEnd = min(free.right, sameRow.filter { it.centerX >= item.box.centerX }.minOfOrNull { it.left - gap } ?: 1f)
            // The letters OCR's box left out are covered too.
            val box = item.box.copy(
                left = min(item.box.left, max(free.lettersLeftOf(item), leftEnd)),
                right = max(item.box.right, min(free.lettersRightOf(item), rightEnd)),
            )
            placed[index] = box
            val roomLeft = max(0f, box.left - leftEnd)
            val roomRight = max(0f, rightEnd - box.right)
            val needed = textWidth(item.text) * font * FRAME_HEIGHT_TO_WIDTH
            val extra = needed - box.width
            if (extra <= 0f) continue
            // Past the shared edge only as far as the text would otherwise get small.
            val beyond = max(0f, needed * (if (item.id in grouped) GROUPED_SHARE else READABLE_SHARE) - box.width)
            val (toLeft, toRight) = when (edgeOf(item, labels)) {
                Edge.LEFT -> min(extra, roomRight).let { min(max(0f, beyond - it), roomLeft) to it }
                Edge.RIGHT -> min(extra, roomLeft).let { it to min(max(0f, beyond - it), roomRight) }
                Edge.MIDDLE -> min(extra / 2f, min(roomLeft, roomRight)).let { both ->
                    // Off the middle only as far as it must.
                    val rest = max(0f, beyond - both * 2f)
                    val more = min(rest, roomRight - both)
                    both + min(rest - more, roomLeft - both) to both + more
                }
            }
            placed[index] = box.copy(left = box.left - toLeft, right = box.right + toRight)
        }
        return items.mapIndexed { index, item -> placed[index].let { if (it == item.box) item else item.copy(box = it) } }
    }

    /** The share of its line's size a one-line [item] is written at in its box (receivers shrink it to the width). */
    fun writtenShare(item: CoverItem): Float = if (item.box.height >= item.lineHeight * MAX_LABEL_LINES) 1f else
        min(1f, item.box.width * 1.05f / (textWidth(item.text) * min(item.box.height * FONT_SHARE, MAX_FONT_SHARE) * FRAME_HEIGHT_TO_WIDTH))

    /** Whether [item]'s text keeps its size in the [free] room from its left edge on. */
    fun fits(item: CoverItem, free: FreeRoom): Boolean =
        max(free.right, item.box.right) - item.box.left >= textWidth(item.text) * min(item.box.height * FONT_SHARE, MAX_FONT_SHARE) * FRAME_HEIGHT_TO_WIDTH

    private enum class Edge { LEFT, RIGHT, MIDDLE }

    /** The edge [item] shares with most other labels of its column, or what its place on the screen suggests. */
    private fun edgeOf(item: CoverItem, labels: List<CoverItem>): Edge {
        val slack = item.box.height * FRAME_HEIGHT_TO_WIDTH * EDGE_LINES
        val others = labels.filter { it.id != item.id && abs(it.box.centerY - item.box.centerY) > item.box.height * 0.5f }
        val left = others.count { abs(it.box.left - item.box.left) <= slack }
        val right = others.count { abs(it.box.right - item.box.right) <= slack }
        val middle = others.count { abs(it.box.centerX - item.box.centerX) <= slack }
        return when {
            left == 0 && right == 0 && middle == 0 ->
                if (abs(item.box.centerX - 0.5f) <= CENTRED_SHARE) Edge.MIDDLE else Edge.LEFT
            left >= right && left >= middle -> Edge.LEFT
            // At the screen's left lines may end together by chance ("STUNT SPOTS" under "EXPLORATION", GTA 6): it starts there.
            left > 0 && left >= middle && item.box.centerX < LEFT_PART -> Edge.LEFT
            middle >= right -> Edge.MIDDLE
            else -> Edge.RIGHT
        }
    }

    /** About how wide [text] is in the receivers' plain font, in font sizes (Roboto; Arial within a few percent). */
    fun textWidth(text: String): Float {
        var width = 0
        for (c in text) width += when {
            c == '\u00A0' -> 280
            c == ICON_PLACEHOLDER || c.code >= FIRST_WIDE_CODE && c.code < 0xFB00 -> 1000
            c in 'a'..'z' -> LOWER_WIDTHS[c - 'a']
            c in 'A'..'Z' -> UPPER_WIDTHS[c - 'A']
            c.isDigit() -> 560
            c in " .,:;'’!|ıİ()[]-/" -> 270
            c in "ğçşöüéáóúñêâ" -> 545
            c.isUpperCase() -> 660
            else -> 550
        }
        return width / 1000f + SIDE_PADDING
    }

    private val LOWER_WIDTHS = intArrayOf(544, 561, 523, 564, 530, 347, 561, 551, 243, 239, 507, 243, 876, 552, 570, 561,
        568, 338, 516, 327, 551, 484, 751, 496, 473, 496)
    private val UPPER_WIDTHS = intArrayOf(652, 623, 651, 656, 568, 553, 681, 713, 272, 552, 627, 538, 873, 713, 688, 631,
        688, 616, 593, 597, 648, 636, 887, 627, 601, 599)
    /** From here on (CJK, kana, Hangul) a letter is as wide as it is high. */
    private const val FIRST_WIDE_CODE = 0x2E80

    private fun luma(color: Int) =
        (((color shr 16) and 0xff) * 299 + ((color shr 8) and 0xff) * 587 + (color and 0xff) * 114) / 1000

    private const val FRAME_HEIGHT_TO_WIDTH = 9f / 16f
    private const val MAX_LABEL_LINES = 1.6f
    private const val MIN_LINE = 6
    private const val COLUMN_STEPS = 8
    private const val ROWS = 5
    /** How far the letters may reach past OCR's box, and how much ground must follow, in line heights. */
    private const val INK_LINES = 0.6f
    private const val INK_GROUND_LINES = 0.5f
    private const val LETTER_LINES = 1.1f
    private const val ICON_GAP_LINES = 0.22f
    private const val SOFT_EDGE_LINES = 0.15f
    /** Below this share of its size a label is hard to read across a room. */
    private const val READABLE_SHARE = 0.75f
    private const val GROUPED_SHARE = 0.95f
    /** Kept between a widened cover and what stands beside it, in line heights. */
    private const val MARGIN_LINES = 0.4f
    /** A point this near the panel's brightness is ground… */
    private const val GROUND_SLACK = 40
    /** …and no edge of a shape when it is this near the column before. */
    private const val STEP_SLACK = 12
    private const val EDGE_LINES = 0.4f
    private const val CENTRED_SHARE = 0.03f
    private const val LEFT_PART = 0.25f
    /** The receivers' padding beside the text, in font sizes. */
    private const val SIDE_PADDING = 0.2f
}

/** Empty ground beside a label: the frame's x where it starts on the left and ends on the right; and the letters' own ends. */
data class FreeRoom(val left: Float, val right: Float, val lettersLeft: Float, val lettersRight: Float) {
    /**
     * The letters' left end beside [item]. Letters are looked for about a line past OCR's box at most: an end farther
     * away was measured on another, longer text ("Hedefler" got the card's width, GTA 6's map, 22 Dec 2026).
     */
    fun lettersLeftOf(item: CoverItem): Float =
        if (item.box.left - lettersLeft <= reachOf(item)) lettersLeft else item.box.left

    /** The same at the right. */
    fun lettersRightOf(item: CoverItem): Float =
        if (lettersRight - item.box.right <= reachOf(item)) lettersRight else item.box.right

    private fun reachOf(item: CoverItem) = max(item.box.height, item.lineHeight) * (9f / 16f) * LETTERS_REACH_LINES

    private companion object {
        const val LETTERS_REACH_LINES = 1.6f
    }
}
