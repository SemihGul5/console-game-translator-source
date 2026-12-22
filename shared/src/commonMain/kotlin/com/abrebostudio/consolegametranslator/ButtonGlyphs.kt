package com.abrebostudio.consolegametranslator

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A controller icon recognised by its shape, so receivers draw it sharp at any
 * size instead of the small picture cut from the read (iPad, 21 Dec 2026: the
 * picture showed its pixels on the TV). Only PlayStation's four face buttons
 * are recognised: ✕ ○ △ □, drawn inside a ring as games show them (Lies of P,
 * GTA 6). Labelled buttons ("L2", "R3") and anything unsure get null: the
 * picture is sent as before, so no wrong button is ever drawn.
 */
object ButtonGlyph {
    const val CROSS = "cross"
    const val CIRCLE = "circle"
    const val TRIANGLE = "triangle"
    const val SQUARE = "square"
    /** A d-pad with no arm lit, and with one lit (GTA 6: "Press [up] to use your phone"). */
    const val DPAD = "dpad"
    const val DPAD_UP = "dpad_up"
    const val DPAD_DOWN = "dpad_down"
    const val DPAD_LEFT = "dpad_left"
    const val DPAD_RIGHT = "dpad_right"
}

/**
 * The face button an icon ([argb], [width] × [height], the picture cut from the
 * read) shows, or null. The icon's bright pixels are split into connected
 * pieces; the ring around the button (pieces reaching the picture's edge) is
 * left out, and what stands in the middle is the symbol. The symbol, scaled to
 * a [GRID] square, is compared with a drawn outline of each button: the one
 * that covers it best, clearly ahead of the others, is the button.
 */
fun classifyButtonGlyph(argb: IntArray, width: Int, height: Int): String? = glyphReading(argb, width, height).glyph

/** What [classifyButtonGlyph] saw: the symbol's share and shape, each outline's score, and the verdict. */
class GlyphReading(val glyph: String?, val reason: String, val scores: Map<String, Double> = emptyMap(), val aspect: Double = 0.0,
    val grid: String = "")

fun glyphReading(argb: IntArray, width: Int, height: Int): GlyphReading {
    fun none(reason: String) = GlyphReading(null, reason)
    if (width < MIN_ICON_SIDE || height < MIN_ICON_SIDE || argb.size < width * height) return none("small")
    val luma = IntArray(width * height) { i -> lumaOf(argb[i]) }
    // Controller prompts are white and grey on dark; a coloured icon (GTA 6's red tracker) is no button.
    val lit = luma.indices.filter { luma[it] > DARK_LUMA }
    val coloured = lit.count { chromaOf(argb[it]) > COLOURED_CHROMA }
    if (lit.isNotEmpty() && coloured * 100 > lit.size * MAX_COLOURED_PERCENT) return none("coloured")
    dpadGlyph(luma, width, height)?.let { return GlyphReading(it, "dpad") }
    // The symbol is the brightest thing: never below halfway from the middle tone to the brightest
    // (a thin symbol leaves Otsu's split between the dark disc and the ground).
    val sorted = luma.sortedArray()
    val threshold = max(otsuThreshold(luma), (sorted[sorted.size / 2] + sorted[sorted.size - 1 - sorted.size / 100]) / 2)
    // The ring around the button is left out by place, not by touching the edge: a triangle's corners
    // touch the ring (Lies of P), so the two were one piece. Only a disc in the middle is looked at…
    val centerX = (width - 1) / 2.0
    val centerY = (height - 1) / 2.0
    val disc = min(width, height) / 2.0 * DISC_SHARE
    fun distance(at: Int) = hypot(at % width - centerX, at / width - centerY)
    val bright = BooleanArray(luma.size) { luma[it] > threshold && distance(it) <= disc }
    val pieces = brightPieces(bright, width, height)
    // …and pieces of the ring inside it (arcs that stay in its outer band) are left out too.
    val symbol = pieces.filter { piece ->
        piece.size >= luma.size * MIN_PIECE_SHARE && piece.pixels.minOf(::distance) < disc * ARC_BAND
    }
    if (symbol.isEmpty()) return none("no_symbol pieces=${pieces.size}")
    val left = symbol.minOf { it.left }
    val right = symbol.maxOf { it.right }
    val top = symbol.minOf { it.top }
    val bottom = symbol.maxOf { it.bottom }
    val symbolWidth = right - left + 1
    val symbolHeight = bottom - top + 1
    if (symbolWidth < width * MIN_SYMBOL_SHARE || symbolHeight < height * MIN_SYMBOL_SHARE)
        return none("symbol_small ${symbolWidth}x$symbolHeight")
    val aspect = symbolWidth.toDouble() / symbolHeight
    val inSymbol = BooleanArray(luma.size)
    symbol.forEach { piece -> piece.pixels.forEach { inSymbol[it] = true } }
    // The symbol on the grid: a cell is ink when any pixel it covers is the symbol's. Each cell looks at
    // its own pixels (at least one), so a small symbol has no gaps and a large one keeps its thin strokes.
    val grid = BooleanArray(GRID * GRID)
    for (gy in 0 until GRID) {
        val y0 = top + gy * symbolHeight / GRID
        val y1 = max(y0 + 1, top + (gy + 1) * symbolHeight / GRID)
        for (gx in 0 until GRID) {
            val x0 = left + gx * symbolWidth / GRID
            val x1 = max(x0 + 1, left + (gx + 1) * symbolWidth / GRID)
            var ink = false
            for (y in y0 until min(y1, bottom + 1)) for (x in x0 until min(x1, right + 1)) if (inSymbol[y * width + x]) ink = true
            grid[gy * GRID + gx] = ink
        }
    }
    val all = TEMPLATES.mapValues { (_, template) -> overlap(grid, template) }
    val scores = all.filterKeys { glyph -> aspect in (ASPECTS[glyph] ?: return@filterKeys false) }
    val ranked = scores.entries.sortedByDescending { it.value }
    val best = ranked.firstOrNull() ?: return GlyphReading(null, "aspect", all, aspect)
    val runnerUp = ranked.getOrNull(1)
    val second = runnerUp?.value ?: 0.0
    // A small circle and square look alike on the grid; the square alone has ink in its corners.
    if (setOf(best.key, runnerUp?.key) == setOf(ButtonGlyph.CIRCLE, ButtonGlyph.SQUARE) && best.value - second < MIN_LEAD) {
        val corners = inkedCorners(grid)
        val glyph = when {
            corners >= SQUARE_CORNERS -> ButtonGlyph.SQUARE
            corners <= CIRCLE_CORNERS -> ButtonGlyph.CIRCLE
            else -> null
        }?.takeIf { (scores[it] ?: 0.0) >= MIN_SCORE }
        return GlyphReading(glyph, if (glyph != null) "ok corners=$corners" else "unsure corners=$corners", all, aspect, gridText(grid))
    }
    val glyph = best.key.takeIf { best.value >= MIN_SCORE && best.value - second >= MIN_LEAD }
    return GlyphReading(glyph, if (glyph != null) "ok" else "unsure", all, aspect, gridText(grid))
}

private fun gridText(grid: BooleanArray) = (0 until GRID).joinToString("\n") { y -> (0 until GRID).joinToString("") { x -> if (grid[y * GRID + x]) "#" else "." } }

/** How many of the grid's four corners (a [CORNER] square each) hold ink. */
private fun inkedCorners(grid: BooleanArray): Int {
    fun inked(fromX: Int, fromY: Int): Boolean {
        for (y in fromY until fromY + CORNER) for (x in fromX until fromX + CORNER) if (grid[y * GRID + x]) return true
        return false
    }
    val far = GRID - CORNER
    return listOf(inked(0, 0), inked(far, 0), inked(0, far), inked(far, far)).count { it }
}

/**
 * A d-pad, inside a ring or not (iPad, GTA 6, 21 Dec 2026): around the middle,
 * all four axis directions hold ink (the arms) and the diagonals none. Its
 * direction is the arm clearly brighter than the other three (the lit one);
 * with none lit, the d-pad as a whole. Null when it is no d-pad: a cross has
 * ink on the diagonals, a ring and a square all round.
 */
private fun dpadGlyph(luma: IntArray, width: Int, height: Int): String? {
    val centerX = (width - 1) / 2.0
    val centerY = (height - 1) / 2.0
    val half = min(width, height) / 2.0
    // Pixels in the band between the middle and the ring: by arm (up, right, down, left) or diagonal.
    val arms = Array(4) { ArrayList<Int>() }
    val diagonals = ArrayList<Int>()
    for (y in 0 until height) for (x in 0 until width) {
        val dx = x - centerX
        val dy = y - centerY
        val r = hypot(dx, dy) / half
        if (r < DPAD_INNER || r > DISC_SHARE) continue
        // Degrees from straight up, clockwise.
        val angle = (atan2(dx, -dy) * 180 / PI + 360) % 360
        val nearest = ((angle + 45) / 90).toInt() % 4
        val off = abs(angle - nearest * 90.0).let { min(it, 360 - it) }
        when {
            off <= DPAD_ARM_DEGREES -> arms[nearest] += luma[y * width + x]
            off >= DPAD_DIAGONAL_DEGREES -> diagonals += luma[y * width + x]
        }
    }
    if (arms.any { it.size < DPAD_MIN_SAMPLES } || diagonals.size < DPAD_MIN_SAMPLES) return null
    val ground = diagonals.sorted()[diagonals.size / 2]
    fun inked(values: List<Int>) = values.count { it > ground + DPAD_INK }.toDouble() / values.size
    if (inked(diagonals) > DPAD_MAX_DIAGONAL_INK || arms.any { inked(it) < DPAD_MIN_ARM_INK }) return null
    // The lit arm: its ink clearly brighter than every other arm's.
    val brightness = arms.map { arm -> arm.filter { it > ground + DPAD_INK }.let { ink -> ink.sum().toDouble() / ink.size } }
    val ranked = brightness.withIndex().sortedByDescending { it.value }
    if (ranked[0].value - ranked[1].value < DPAD_LIT_LEAD) return ButtonGlyph.DPAD
    return listOf(ButtonGlyph.DPAD_UP, ButtonGlyph.DPAD_RIGHT, ButtonGlyph.DPAD_DOWN, ButtonGlyph.DPAD_LEFT)[ranked[0].index]
}

/** Glyphs of the icons cut so far, by their PNG: the covers carry the PNG, the events add its glyph. */
object ButtonGlyphs {
    private val glyphs = boundedLinkedMap<String, String>(MAX_GLYPHS, accessOrder = true)
    @Synchronized fun remember(png: String, glyph: String) { glyphs[png] = glyph }
    @Synchronized fun of(png: String): String? = glyphs[png]
    private const val MAX_GLYPHS = 64
}

fun buttonGlyphOf(png: String): String? = ButtonGlyphs.of(png)

/**
 * The glyph of each of [pngs] in order ("cross", or null where the picture is
 * drawn), or null when none is known: events add it as "iconGlyphs" beside
 * "icons", so receivers that know it draw the button, older ones the picture.
 */
fun iconGlyphs(pngs: List<String>): List<String?>? =
    pngs.map(::buttonGlyphOf).takeIf { glyphs -> glyphs.any { it != null } }

private class Piece(val pixels: List<Int>, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val size get() = pixels.size
}

/** Eight-connected pieces of [bright]. */
private fun brightPieces(bright: BooleanArray, width: Int, height: Int): List<Piece> {
    val seen = BooleanArray(bright.size)
    val pieces = ArrayList<Piece>()
    val stack = IntArray(bright.size)
    for (start in bright.indices) {
        if (!bright[start] || seen[start]) continue
        val pixels = ArrayList<Int>()
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        var depth = 0
        stack[depth++] = start
        seen[start] = true
        while (depth > 0) {
            val at = stack[--depth]
            pixels += at
            val x = at % width
            val y = at / width
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx
                val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
                val next = ny * width + nx
                if (bright[next] && !seen[next]) { seen[next] = true; stack[depth++] = next }
            }
        }
        pieces += Piece(pixels, left, top, right, bottom)
    }
    return pieces
}

/** Otsu's threshold of [luma] (0–255): the split that best separates the letters from the ground. */
private fun otsuThreshold(luma: IntArray): Int {
    val histogram = IntArray(256)
    luma.forEach { histogram[it.coerceIn(0, 255)]++ }
    val total = luma.size.toDouble()
    val sum = (0..255).sumOf { it.toDouble() * histogram[it] }
    var backgroundSum = 0.0
    var background = 0.0
    var best = 0.0
    var threshold = 127
    for (t in 0..255) {
        background += histogram[t]
        if (background == 0.0) continue
        val foreground = total - background
        if (foreground == 0.0) break
        backgroundSum += t.toDouble() * histogram[t]
        val meanBack = backgroundSum / background
        val meanFore = (sum - backgroundSum) / foreground
        val between = background * foreground * (meanBack - meanFore) * (meanBack - meanFore)
        if (between > best) { best = between; threshold = t }
    }
    return threshold
}

/**
 * How well [grid] and [template] cover each other, 0–1: the share of the
 * symbol's cells near the outline and of the outline's cells near the symbol,
 * each within one cell (strokes differ in width from game to game).
 */
private fun overlap(grid: BooleanArray, template: BooleanArray): Double {
    fun near(cells: BooleanArray, x: Int, y: Int): Boolean {
        for (dy in -1..1) for (dx in -1..1) {
            val nx = x + dx
            val ny = y + dy
            if (nx in 0 until GRID && ny in 0 until GRID && cells[ny * GRID + nx]) return true
        }
        return false
    }
    var ink = 0
    var inkNear = 0
    var outline = 0
    var outlineNear = 0
    for (y in 0 until GRID) for (x in 0 until GRID) {
        val i = y * GRID + x
        if (grid[i]) { ink++; if (near(template, x, y)) inkNear++ }
        if (template[i]) { outline++; if (near(grid, x, y)) outlineNear++ }
    }
    if (ink == 0 || outline == 0) return 0.0
    return min(inkNear.toDouble() / ink, outlineNear.toDouble() / outline)
}

/** The four outlines on the [GRID] square, as games draw them: strokes about a tenth of the symbol. */
private val TEMPLATES: Map<String, BooleanArray> by lazy {
    val last = GRID - 1.0
    val half = last / 2
    val stroke = GRID * STROKE_SHARE
    fun draw(onStroke: (Double, Double) -> Boolean) = BooleanArray(GRID * GRID) { i -> onStroke((i % GRID).toDouble(), (i / GRID).toDouble()) }
    fun nearSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val t = (((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
    mapOf(
        ButtonGlyph.CIRCLE to draw { x, y -> abs(hypot(x - half, y - half) - (half - stroke / 2)) <= stroke / 2 },
        ButtonGlyph.SQUARE to draw { x, y ->
            min(min(x, last - x), min(y, last - y)) <= stroke / 2
        },
        ButtonGlyph.TRIANGLE to draw { x, y ->
            min(min(nearSegment(x, y, half, 0.0, 0.0, last), nearSegment(x, y, 0.0, last, last, last)),
                nearSegment(x, y, last, last, half, 0.0)) <= stroke / 2 + 0.5
        },
        ButtonGlyph.CROSS to draw { x, y ->
            min(nearSegment(x, y, 0.0, 0.0, last, last), nearSegment(x, y, last, 0.0, 0.0, last)) <= stroke / 2 + 0.5
        },
    )
}

/** Width / height of each symbol: a triangle is a little wider than tall. */
private val ASPECTS = mapOf(
    ButtonGlyph.CIRCLE to 0.8..1.25,
    ButtonGlyph.SQUARE to 0.8..1.25,
    ButtonGlyph.CROSS to 0.8..1.25,
    ButtonGlyph.TRIANGLE to 0.9..1.45,
)

private fun chromaOf(pixel: Int): Int {
    val r = (pixel shr 16) and 0xff
    val g = (pixel shr 8) and 0xff
    val b = pixel and 0xff
    return max(r, max(g, b)) - min(r, min(g, b))
}

private fun lumaOf(pixel: Int) =
    (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000

private const val GRID = 24
/** Of a button icon's pixels that are not dark, few are coloured: more than this share is a coloured symbol. */
private const val DARK_LUMA = 50
private const val COLOURED_CHROMA = 60
private const val MAX_COLOURED_PERCENT = 25
/** The band a d-pad's arms are looked for in, as a share of half the icon (the ring lies outside it). */
private const val DPAD_INNER = 0.3
/** Within this many degrees of an axis a pixel belongs to that arm; from this many on, to a diagonal. */
private const val DPAD_ARM_DEGREES = 12.0
private const val DPAD_DIAGONAL_DEGREES = 33.0
private const val DPAD_MIN_SAMPLES = 6
/** Ink is this much brighter than the diagonals' ground. */
private const val DPAD_INK = 35
private const val DPAD_MIN_ARM_INK = 0.3
private const val DPAD_MAX_DIAGONAL_INK = 0.1
/** A lit arm is this much brighter than the next. */
private const val DPAD_LIT_LEAD = 35.0
private const val STROKE_SHARE = 0.12
private const val MIN_ICON_SIDE = 10
/** The disc looked at, as a share of half the icon: the ring around a button lies outside it. */
private const val DISC_SHARE = 0.84
/** A piece whose every pixel lies in the disc's outer band (beyond this share of it) is an arc of the ring. */
private const val ARC_BAND = 0.78
private const val MIN_PIECE_SHARE = 0.01
private const val MIN_SYMBOL_SHARE = 0.25
private const val MIN_SCORE = 0.8
private const val MIN_LEAD = 0.12
/** The corner looked at, in grid cells: a circle passes far from it, a square fills it. */
private const val CORNER = 2
private const val SQUARE_CORNERS = 3
private const val CIRCLE_CORNERS = 1

