package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The game's own look of a piece of screen text: its panel's colour and its letters' colour (0xRRGGBB). */
data class TextColours(val background: Int, val text: Int) {
    /** The empty panel beside the text when it was measured ([ScreenLabelRoom]); no part of the colours' equality. */
    var free: FreeRoom? = null
    /** The lightest points inside the text's box: the letters themselves where [text] is their dark outline. */
    var light: Int? = null
    /** Where the text stood when it was measured (frame). */
    var place: CoverBox? = null

    /** Whether this was measured on the row of [box] ([lineHeight]); a look without a place counts as measured there. */
    fun onRowOf(box: CoverBox, lineHeight: Float): Boolean = place.let { it == null ||
        abs(it.centerY - box.centerY) <= lineHeight * SAME_ROW_LINES && it.right > box.left && it.left < box.right }

    /** …and of a text as long as the one in [box] now: only then is [free] the room beside this one. */
    fun measuredAt(box: CoverBox, lineHeight: Float): Boolean = place.let { it == null || onRowOf(box, lineHeight) &&
        max(abs(it.left - box.left), abs(it.right - box.right)) <= lineHeight * FRAME_HEIGHT_TO_WIDTH * SAME_END_LINES }

    companion object {
        private const val SAME_ROW_LINES = 0.7f
        private const val SAME_END_LINES = 1.6f
        private const val FRAME_HEIGHT_TO_WIDTH = 9f / 16f
    }
}

/**
 * "Ekran yazıları" drawn in the game's own colours: a menu or help box's
 * translation takes the panel's colour behind the English and the colour of
 * its letters, so it looks like the game wrote it. Text standing over the
 * game world (no even panel behind it) or too faint keeps the area's look.
 */
object ScreenColours {
    /** [read] of text that stands on no menu. */
    fun read(width: Int, height: Int, box: IntArray, rgb: (Int, Int) -> Int): TextColours? =
        read(width, height, box, menu = false, rgb = rgb)

    /**
     * [box] (pixels: left, top, right, bottom) of an image [width] x [height]:
     * the panel is the median of a thin ring just outside the box, the letters
     * the points inside it that differ most from the panel. Null when the ring
     * is uneven (no panel), too few points fall inside the image, or the
     * letters hardly stand out from the panel.
     *
     * A ring mostly of one brightness is a panel too, whatever crosses the rest of it (the rows right above and
     * below in RDR 1's pause menu, an underline). On a wholly even panel faint letters count as well (a disabled
     * setting): the area's own white on black made them the brightest text of the page. [menu]: a game menu is up;
     * its text over the blurred scene behind it takes the scene's middle colour rather than a black box.
     */
    fun read(width: Int, height: Int, box: IntArray, menu: Boolean, rgb: (Int, Int) -> Int): TextColours? {
        if (width <= 0 || height <= 0 || box.size < 4) return null
        val left = box[0].coerceIn(0, width - 1)
        val top = box[1].coerceIn(0, height - 1)
        val right = box[2].coerceIn(0, width - 1)
        val bottom = box[3].coerceIn(0, height - 1)
        if (right - left < 2 || bottom - top < 2) return null
        fun ringOf(gap: Int): List<Int> {
            val points = ArrayList<Int>()
            fun ringAt(x: Int, y: Int) {
                if (x in 0 until width && y in 0 until height) points += rgb(x, y) and 0xffffff
            }
            for (step in 0..RING_SAMPLES) {
                val x = left + (right - left) * step / RING_SAMPLES
                ringAt(x, top - gap)
                ringAt(x, bottom + gap)
            }
            for (step in 0..SIDE_SAMPLES) {
                val y = top + (bottom - top) * step / SIDE_SAMPLES
                ringAt(left - gap, y)
                ringAt(right + gap, y)
            }
            return points
        }
        val tall = bottom - top > height / PARAGRAPH_HEIGHT
        val wide = ringOf(max(2, (bottom - top) / 4))
        // Round a tall text the ring lies outside its panel (a four-line bubble on GTA 6's phone, which stayed black):
        // the ground right beside the letters, when that is even.
        val ring = if (menu || !tall) wide
            else ringOf(max(2, height / CLOSE_RING)).takeIf { it.size >= MIN_RING_POINTS && spreadOf(it) <= MAX_RING_SPREAD } ?: wide
        if (ring.size < MIN_RING_POINTS) return null
        val lumas = ring.map(::luma).sorted()
        val spread = spreadOf(ring)
        // A grid of points inside the box: the letters and the ground between them.
        val stepX = max(1, (right - left) / INSIDE_SAMPLES)
        // A paragraph's rows are read as closely as a label's, or most of them fall between its lines.
        val paragraph = tall
        val stepY = max(1, if (paragraph) max((bottom - top) / PARAGRAPH_ROWS, height / PARAGRAPH_STEP) else (bottom - top) / INSIDE_ROWS)
        // Each point with its column, for telling words of two colours apart from mixed specks.
        val inside = ArrayList<Pair<Int, Int>>()
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                inside += x to (rgb(x, y) and 0xffffff)
                x += stepX
            }
            y += stepY
        }
        // The brightness most of the ring has: the fullest window of [PANEL_WINDOW].
        var start = 0
        var most = 0
        for (from in lumas.indices) {
            val count = lumas.indexOfLast { it <= lumas[from] + PANEL_WINDOW } - from + 1
            if (count > most) { most = count; start = lumas[from] }
        }
        // Round a paragraph the ring lies well outside, past the edge of its card: the ground right beside the letters.
        fun closeGround() = commonest(ringOf(max(2, min((bottom - top) / 4, height / CLOSE_RING))).ifEmpty { ring })
        var ground = when {
            spread <= MAX_RING_SPREAD -> median(ring)
            most * 100 >= ring.size * PANEL_SHARE_PERCENT -> median(ring.filter { luma(it) in start..start + PANEL_WINDOW })
            menu && spread <= MAX_MENU_SPREAD -> median(ring)
            // No panel around it, but a menu's text all the same.
            menu -> closeGround()
            else -> return null
        }
        // The ground between the letters is the one the cover must match: the ring round a label on a thin bar ("Shugendo",
        // the selected "Main Hall", Sekiro) lies outside it.
        if (menu && inside.size >= MIN_INSIDE_POINTS) {
            val inner = commonest(inside.map { it.second })
            // Heavy letters (GTA 6's map buttons) fill more of the box than their ground does: the ground goes on right
            // outside the box, letters do not.
            val ringShare = inside.count { channelContrast(it.second, ground) <= SAME_GROUND + 2 }
            if (channelContrast(inner, ground) > SAME_GROUND && ringShare * 100 <= inside.size * RING_SHARE_PERCENT) {
                val edge = ringOf(max(2, height / EDGE_RING))
                val sameEdge = edge.count { channelContrast(it, inner) <= PANEL_WINDOW }
                if (sameEdge * 100 >= edge.size * EDGE_SHARE_PERCENT) ground = inner
            }
        }
        val minContrast = if (most * 100 >= ring.size * EVEN_SHARE_PERCENT) MIN_FAINT_CONTRAST else MIN_CONTRAST
        if (inside.size < MIN_INSIDE_POINTS) return null
        // The letters: the share of them farthest from the panel.
        fun inkOn(ground: Int) = lineInk(inside.sortedByDescending { distance(it.second, ground) }
            .take(max(1, inside.size * (if (paragraph) PARAGRAPH_INK_PERCENT else INK_SHARE_PERCENT) / 100)))
        // Dark red on black (RDR 1's titles) is a colour's contrast, not a brightness's.
        fun standsOut(ink: Int, ground: Int) =
            abs(luma(ink) - luma(ground)) >= minContrast || channelContrast(ink, ground) >= MIN_CHANNEL_CONTRAST
        var ink = inkOn(ground)
        // Coloured letters as dark as their panel ("Unavailable" in red on grey): their shadow is farther from the panel than
        // they are, so the most coloured points are taken instead.
        val coloured = if (!menu || standsOut(ink, ground) && chroma(ink) >= PLAIN_CHROMA) null
            else mean(inside.map { it.second }.sortedByDescending(::chroma).take(max(1, inside.size * LIGHT_SHARE_PERCENT / 100)))
                .takeIf { luma(ink) <= luma(ground) && luma(ground) < READABLE_DARK &&
                    chroma(it) - chroma(ground) >= MIN_COLOURED_CHROMA && channelContrast(it, ground) >= MIN_COLOURED_CONTRAST }
        if (coloured != null) ink = brightened(coloured, luma(ground) + READABLE_COLOURED)
        else if (!standsOut(ink, ground)) {
            if (!menu) return null
            ground = closeGround()
            ink = inkOn(ground)
            // A disabled entry's faint letters on the even ground between them, whatever the picture round the box does
            // (Mafia: The Old Country's locked beads: one of three equal rows came out white).
            val faint = luma(ink) - luma(ground) >= MIN_FAINT_CONTRAST &&
                inside.count { channelContrast(it.second, ground) <= PANEL_WINDOW } * 100 >= inside.size * FAINT_GROUND_PERCENT
            // Still too near the ground to be the letters: plain ones that can be read on it.
            if (!standsOut(ink, ground)) ink = when {
                faint -> brightened(ink, luma(ground) + READABLE_FAINT)
                luma(ground) < READABLE_DARK -> PLAIN_LIGHT
                else -> PLAIN_DARK
            }
        }
        // On a bright blue highlight the letters' shaded sides differ most in one colour ("Difficulty", FF7 Remake): light
        // letters are the light points.
        if (menu && coloured == null && abs(luma(ink) - luma(ground)) < MIN_CONTRAST) {
            val light = mean(inside.map { it.second }.sortedByDescending(::luma).take(max(1, inside.size * LIGHT_SHARE_PERCENT / 100)))
            if (luma(light) - luma(ground) >= MIN_CONTRAST) ink = light
        }
        val lightest = inside.map { it.second }.sortedByDescending(::luma).take(max(1, inside.size * LIGHT_SHARE_PERCENT / 100))
        return TextColours(ground, ink).also { it.light = mean(lightest) }
    }

    /**
     * The letters' colour. A white line with coloured words in it ("Get on
     * Beverly's motorcycle." with the name in blue) is white: the mean of both
     * was a pale blue that is neither (16 Dec 2026); the coloured words get
     * their own colour (AccentBook); the edges where red letters meet white
     * ones tinted it pink. Only when a good share of the letters is white and
     * the two colours stand in a few stretches side by side (words): coloured
     * letters with white specks among them (a picture behind) keep the mean.
     */
    private fun lineInk(letters: List<Pair<Int, Int>>): Int {
        val colours = letters.map { it.second }
        val plain = colours.filter { chroma(it) < PLAIN_CHROMA }
        val coloured = colours.size - plain.size
        if (plain.size * 100 < colours.size * PLAIN_SHARE_PERCENT || coloured == 0) return mean(colours)
        // Column by column (its points' majority), left to right: how often white turns coloured or back.
        val columns = letters.groupBy({ it.first }, { chroma(it.second) < PLAIN_CHROMA }).entries.sortedBy { it.key }
            .map { (_, column) -> column.count { it } * 2 >= column.size }
        val changes = columns.zipWithNext().count { (a, b) -> a != b }
        return if (changes <= MAX_COLOUR_CHANGES) mean(plain) else mean(colours)
    }

    private fun chroma(color: Int): Int {
        val r = (color shr 16) and 0xff
        val g = (color shr 8) and 0xff
        val b = color and 0xff
        return maxOf(r, g, b) - minOf(r, g, b)
    }

    /** The difference of the channel that differs most. */
    private fun channelContrast(a: Int, b: Int): Int =
        intArrayOf(16, 8, 0).maxOf { abs(((a shr it) and 0xff) - ((b shr it) and 0xff)) }

    /** The brightness spread of the middle half of [ring]. */
    private fun spreadOf(ring: List<Int>): Int {
        if (ring.isEmpty()) return 0
        val lumas = ring.map(::luma).sorted()
        return lumas[lumas.size * 3 / 4] - lumas[lumas.size / 4]
    }

    private fun luma(color: Int) =
        (((color shr 16) and 0xff) * 299 + ((color shr 8) and 0xff) * 587 + (color and 0xff) * 114) / 1000

    private fun distance(a: Int, b: Int): Int {
        val r = ((a shr 16) and 0xff) - ((b shr 16) and 0xff)
        val g = ((a shr 8) and 0xff) - ((b shr 8) and 0xff)
        val bl = (a and 0xff) - (b and 0xff)
        return r * r + g * g + bl * bl
    }

    /** [color] in its own tone, as bright as [target] (luma) where its channels allow it: the plain letters have no shadow. */
    private fun brightened(color: Int, target: Int): Int {
        val factor = max(1f, target.toFloat() / max(1, luma(color)))
        fun channel(shift: Int) = min(255, (((color shr shift) and 0xff) * factor).toInt()) shl shift
        return channel(16) or channel(8) or channel(0)
    }

    /** The middle colour of the fullest brightness window of [PANEL_WINDOW]. */
    private fun commonest(colors: List<Int>): Int {
        val lumas = colors.map(::luma).sorted()
        var last = 0
        var most = 0
        var start = lumas[0]
        for (first in lumas.indices) {
            while (last < lumas.size && lumas[last] <= lumas[first] + PANEL_WINDOW) last++
            if (last - first > most) { most = last - first; start = lumas[first] }
        }
        return median(colors.filter { luma(it) in start..start + PANEL_WINDOW })
    }

    private fun median(colors: List<Int>): Int {
        fun channel(shift: Int) = colors.map { (it shr shift) and 0xff }.sorted()[colors.size / 2]
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun mean(colors: List<Int>): Int {
        fun channel(shift: Int) = colors.sumOf { (it shr shift) and 0xff } / colors.size
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** The close ring lies at most this part of the image's height outside the text (5 px of 1080). */
    private const val CLOSE_RING = 200
    private const val READABLE_DARK = 140
    private const val PLAIN_LIGHT = 0xF2F2F2
    private const val PLAIN_DARK = 0x0E1014
    private const val LIGHT_SHARE_PERCENT = 8
    private const val RING_SAMPLES = 24
    private const val SIDE_SAMPLES = 4
    private const val MIN_RING_POINTS = 16
    /** Luma spread (middle half of the ring) above which the text is not on a panel. */
    private const val MAX_RING_SPREAD = 36
    /** …unless this share of the ring lies within [PANEL_WINDOW] of brightness: a panel with something across it. */
    private const val PANEL_SHARE_PERCENT = 60
    private const val PANEL_WINDOW = 24
    /** In a menu the blurred scene behind the text may vary this much. */
    private const val MAX_MENU_SPREAD = 90
    private const val INSIDE_SAMPLES = 40
    private const val INSIDE_ROWS = 8
    /** A text higher than this part of the image is a paragraph; its rows are this part of the image apart, at most so many. */
    private const val PARAGRAPH_HEIGHT = 22
    private const val PARAGRAPH_STEP = 360
    private const val PARAGRAPH_ROWS = 64
    /** Half of a paragraph's box is the space between its lines and at their ends. */
    private const val PARAGRAPH_INK_PERCENT = 6
    private const val SAME_GROUND = 10
    /** The ring lies on another ground than the letters when at most this share of the points inside has its colour. */
    private const val RING_SHARE_PERCENT = 15
    /** The ring right at the box: this part of the image's height outside it, this share of it on the letters' ground. */
    private const val EDGE_RING = 540
    private const val EDGE_SHARE_PERCENT = 50
    /** In a menu coloured letters on a grey panel ("Unavailable" in red) need this much less than white ones. */
    private const val MIN_COLOURED_CONTRAST = 45
    private const val MIN_COLOURED_CHROMA = 60
    private const val READABLE_COLOURED = 50
    /** A disabled entry's letters are this much brighter than their ground at least. */
    private const val READABLE_FAINT = 80
    private const val MIN_INSIDE_POINTS = 12
    /** The letters are this share of the points inside the box (thin strokes). */
    private const val INK_SHARE_PERCENT = 12
    /** Letters must differ this much in brightness from their panel. */
    private const val MIN_CONTRAST = 70
    /** …or this much where nearly the whole ring ([EVEN_SHARE_PERCENT]) is one brightness (a disabled setting). */
    private const val MIN_FAINT_CONTRAST = 28
    private const val EVEN_SHARE_PERCENT = 90
    private const val FAINT_GROUND_PERCENT = 65
    private const val MIN_CHANNEL_CONTRAST = 90
    /** A letter point below this is white or grey… */
    private const val PLAIN_CHROMA = 40
    /** …and a line with this share of white points (and coloured ones beside them) is a white line. */
    private const val PLAIN_SHARE_PERCENT = 30
    /** Words of two colours: "white, blue, white, red" is three changes; specks change at every other column. */
    private const val MAX_COLOUR_CHANGES = 6
}
