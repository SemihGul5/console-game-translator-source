package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max

/**
 * GTA 6's map page by its pixels: a dark panel with a list over the frame's whole height at one side, and beside it a
 * wide, lighter map that stands still. The map is too detailed for a menu's calm backdrop ([ScreenScan.Look.menuBackdrop])
 * and OCR misses its button labels while it is dragged, so words alone let the page go now and then.
 *
 * A dark tree beside a bright beach has the same tiles (two scenes of GTA 6 on the test bench): the page counts only once
 * OCR has read a list in the panel too ([listIn]).
 *
 * Adapted from CouchSubs (ScreenTextDetector.kt: mapPanel, panelHolds, MapHold; AGPL-3.0-only, see
 * docs/couchsubs-alinanlar.md) to [ScreenScan]'s tiles and read rate.
 */
class ScreenMapPanel {
    /** Which side the panel stands on and how many tiles wide it is. */
    data class Panel(val left: Boolean, val width: Int)

    private var previous: ScreenScan.Look? = null
    private var misses = 0

    /** The panel standing now; found once, it stays up while it is in its place, whatever the map beside it does. */
    @Volatile var panel: Panel? = null
        private set

    fun observe(look: ScreenScan.Look): Panel? {
        val before = previous
        previous = look
        // The first look cannot tell a still map from a moving scene.
        val still = BooleanArray(ScreenScan.TILES) { before != null && abs(before.means[it] - look.means[it]) <= ScreenScan.SAME_TILE }
        val found = if (before == null || look.textGroups < GROUPS || look.calmShare < QUIET_SHARE) null else find(look, still)
        val kept = panel
        if (found != null) {
            misses = 0
            if (kept == null || kept.left != found.left || abs(kept.width - found.width) > 1) panel = found
        } else if (kept != null) {
            if (stands(kept, look)) misses = 0
            else if (++misses >= MISSES || before != null && still.count { !it } >= SCENE_CHANGE * ScreenScan.TILES) {
                panel = null
                misses = 0
            }
        }
        return panel
    }

    fun reset() {
        previous = null
        panel = null
        misses = 0
    }

    companion object {
        /** The panel's width in tiles: about 15 % to 45 % of the frame. */
        private val WIDTHS = 5..14
        /** Its ground is darker than this (brightness)… */
        private const val PANEL_DARK = 90f
        /** …and the map this much lighter than it. */
        private const val MAP_CONTRAST = 35f
        /** This share of the tiles beside the panel is map, and as many stand still. */
        private const val MAP_SHARE = 0.7f
        /** The panel fills this share of the frame's rows. */
        private const val PANEL_ROWS = 0.9f
        private const val PANEL_GROUND = 0.85f
        private const val ROW_SHARE = 0.6f
        private const val EDGE_ROWS = 0.75f
        private const val LIST_ROWS = 3
        private const val GROUPS = 2
        private const val QUIET_SHARE = 0.4f
        /** Looks in a row without the panel until it counts as gone (a menu is looked at about three times a second)… */
        private const val MISSES = 2
        /** …at once when this share of the frame changed with it. */
        private const val SCENE_CHANGE = 0.6f

        private const val COLUMNS = ScreenScan.COLUMNS
        private const val ROWS = ScreenScan.ROWS

        private const val SAME_LEFT = 0.012f

        /** Whether [lines] (frame boxes) hold a list in [panel]: three or more starting at one left edge inside it. */
        fun listIn(panel: Panel, lines: List<CoverBox>): Boolean {
            val width = panel.width.toFloat() / COLUMNS
            val inside = lines.filter { if (panel.left) it.right <= width + SAME_LEFT else it.left >= 1f - width - SAME_LEFT }
            return inside.any { first -> inside.count { abs(it.left - first.left) <= SAME_LEFT } >= LIST_ROWS }
        }

        /** The [k]th tile of [row], counted from the panel's outer edge. */
        private fun tile(row: Int, k: Int, left: Boolean) = row * COLUMNS + if (left) k else COLUMNS - 1 - k

        fun find(look: ScreenScan.Look, still: BooleanArray): Panel? {
            for (left in listOf(true, false)) for (width in WIDTHS) {
                val panel = Panel(left, width)
                if (!stands(panel, look)) continue
                val ground = (0 until ROWS).flatMap { row -> (0 until width).map { tile(row, it, left) } }
                    .filter { !look.textLike[it] }.map { look.means[it] }.sorted()
                val light = ground[ground.size / 2] + MAP_CONTRAST
                // The panel's edge: its last column is panel, the next one map.
                val edge = (0 until ROWS).count { row -> tile(row, width - 1, left).let { look.textLike[it] || look.means[it] < PANEL_DARK } }
                val beyond = (0 until ROWS).count { row -> tile(row, width, left).let { look.textLike[it] || look.means[it] >= light } }
                if (edge < EDGE_ROWS * ROWS || beyond < EDGE_ROWS * ROWS) continue
                val map = (0 until ROWS).flatMap { row -> (width until COLUMNS).map { tile(row, it, left) } }.filter { !look.textLike[it] }
                if (map.isEmpty() || map.count { look.means[it] >= light } < MAP_SHARE * map.size ||
                    map.count { still[it] } < MAP_SHARE * map.size) continue
                return panel
            }
            return null
        }

        /** Whether [panel] is in its place: dark or text over the frame's height, with a list in its outer half. */
        fun stands(panel: Panel, look: ScreenScan.Look): Boolean {
            var ground = 0
            var dark = 0
            var rows = 0
            var list = 0
            for (row in 0 until ROWS) {
                var own = 0
                for (k in 0 until panel.width) {
                    val tile = tile(row, k, panel.left)
                    if (look.textLike[tile]) { own++; continue }
                    ground++
                    if (look.means[tile] < PANEL_DARK) { own++; dark++ }
                }
                if (own >= ROW_SHARE * panel.width) rows++
                if ((0 until max(1, panel.width / 2)).any { look.textLike[tile(row, it, panel.left)] }) list++
            }
            return rows >= PANEL_ROWS * ROWS && ground > 0 && dark >= PANEL_GROUND * ground && list >= LIST_ROWS
        }
    }
}
