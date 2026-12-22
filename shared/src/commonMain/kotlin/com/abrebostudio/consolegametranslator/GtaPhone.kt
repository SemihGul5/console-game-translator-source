package com.abrebostudio.consolegametranslator

import kotlin.math.max
import kotlin.math.min

/**
 * "GTA 6 telefonunu çevir": GTA 6's in-game phone, read by an OCR area of its
 * own while GTA 6 is the selected game (the user's areas are not touched).
 *
 * Idea from CouchSubs (AGPL; no code taken): the phone's messages are
 * translated bubble by bubble, either drawn over each bubble ("Telefonun
 * üzerinde", the default) or as a chat beside the phone ("Telefonun yanında";
 * the other side on the left, the player on the right).
 *
 * Covers reach the TV with the receivers' existing cover protocol: the two
 * bubble looks are two extra subtitle styles ([AREA_INCOMING],
 * [AREA_OUTGOING]). The notes beside the phone ([AREA_NOTE], "Yeni mesajlar")
 * are a third style that TV app 1.0.9 knows; the phone leaves them out for
 * older TV apps.
 */
object GtaPhone {
    /**
     * Where the phone's screen can be while it is held up (measured on 1080p
     * frames: screen about x 0.60-0.81, y 0.20-0.92, swaying a little). The
     * subtitle line left of it is white text and never passes [isPhoneText].
     */
    val REGION: FloatArray get() = floatArrayOf(0.54f, 0.08f, 0.35f, 0.90f)

    /**
     * What the phone's area copies from the frame: wide enough for a phone in
     * either hand (held in the left one it stands left of the middle). Before
     * OCR only the phone's part is cut out ([locate]; else [REGION], the right
     * hand), so OCR costs what it did with the right-hand area alone.
     * CouchSubs looks for the phone over the whole frame (idea; no code).
     */
    val CAPTURE: FloatArray get() = floatArrayOf(0.08f, 0.08f, 0.84f, 0.90f)

    /** The phone's screen is about this wide (frame share). */
    const val SCREEN_WIDTH = 0.21f

    /** Space kept around the phone's screen in the cut-out, each side (frame share). */
    const val CUT_MARGIN = 0.05f

    /** A cut-out is at least as wide as the right-hand area. */
    const val MIN_CUT_WIDTH = 0.30f

    /** Light, even screen: this share of a column's points light… */
    const val SCREEN_LIGHT = 150
    const val MIN_SCREEN_SHARE = 0.55f

    /**
     * The screen in a dark room or at night (measured on a night street frame:
     * bubbles 81-116, the street around them 40-60). Only looked for when no
     * screen is light enough for [SCREEN_LIGHT].
     */
    const val SCREEN_LIGHT_DIM = 80

    /** …with some dark ink (text) among them. */
    const val INK_DARK = 100
    const val MIN_INK_SHARE = 0.02f

    /**
     * Where the phone is in [luma] (brightness of the [capture] area shrunk to
     * [width]×[height]): the window as wide as the phone's screen with the most
     * light points and some dark text, as a frame cut-out [left, top, width,
     * height]; null when no window looks like the phone (the right-hand area is
     * read as before).
     */
    fun locate(luma: IntArray, width: Int, height: Int, capture: FloatArray): FloatArray? {
        if (width <= 0 || height <= 0 || luma.size < width * height) return null
        // A dark room or a night street dims the screen (bubbles about 80-120): looked for again more loosely.
        return locateAt(luma, width, height, capture, SCREEN_LIGHT) ?: locateAt(luma, width, height, capture, SCREEN_LIGHT_DIM)
    }

    private fun locateAt(luma: IntArray, width: Int, height: Int, capture: FloatArray, lightLevel: Int): FloatArray? {
        val top = height * 12 / 100
        val bottom = height * 92 / 100
        val rows = (bottom - top).coerceAtLeast(1)
        val light = IntArray(width)
        val dark = IntArray(width)
        for (x in 0 until width) for (y in top until bottom) {
            val value = luma[y * width + x]
            if (value >= lightLevel) light[x]++ else if (value <= INK_DARK) dark[x]++
        }
        val window = ((SCREEN_WIDTH / capture[2]) * width).toInt().coerceIn(1, width)
        var best = -1
        var bestShare = 0f
        var lightSum = (0 until window).sumOf { light[it] }
        var darkSum = (0 until window).sumOf { dark[it] }
        for (start in 0..width - window) {
            if (start > 0) {
                lightSum += light[start + window - 1] - light[start - 1]
                darkSum += dark[start + window - 1] - dark[start - 1]
            }
            val share = lightSum.toFloat() / (window * rows)
            val ink = darkSum.toFloat() / (window * rows)
            if (share >= MIN_SCREEN_SHARE && ink >= MIN_INK_SHARE && share > bestShare) {
                best = start
                bestShare = share
            }
        }
        if (best < 0) return null
        val left = capture[0] + capture[2] * best / width
        return around(left, left + capture[2] * window / width, capture)
    }

    /** The cut-out around a phone screen from [left] to [right] (frame shares), inside [capture]. */
    fun around(left: Float, right: Float, capture: FloatArray): FloatArray {
        val center = (left + right) / 2f
        val half = max((right - left) / 2f + CUT_MARGIN, MIN_CUT_WIDTH / 2f)
        val from = max(capture[0], center - half)
        val to = min(capture[0] + capture[2], center + half)
        return floatArrayOf(from, capture[1], to - from, capture[3])
    }

    /** Original picture (the panel test needs real colours), 4 reads a second. */
    val SETTINGS = OcrRegionSettings(
        sampleRateHz = 4.0,
        preprocessingMode = 0,
        dialogueFilter = false,
        captureScale = 1f,
        holdMillis = 2500L,
        autoHideMillis = 2000L,
        coverEnglish = true,
    )

    /** Subtitle style (and covers' area) of the other side's bubbles and of the player's. */
    const val AREA_INCOMING = 10
    const val AREA_OUTGOING = 11

    /**
     * Subtitle style of a note beside the phone ("New messages", "Today"):
     * faded, centred text without a box, as CouchSubs shows them (idea only).
     */
    const val AREA_NOTE = 12

    /** Receivers know areas 0..11: with more user areas the phone has no free style slot. */
    const val MAX_USER_REGIONS = 10

    /** Bubble looks as the game paints them (measured): cream and light blue, dark text. */
    const val INCOMING_BACKGROUND = 0xFFF6EFE8.toInt()
    const val OUTGOING_BACKGROUND = 0xFFD3DCF4.toInt()
    const val BUBBLE_TEXT = 0xFF2A2A2A.toInt()

    /** How long the last phone sighting keeps other areas off the phone's screen. */
    const val SHIELD_MILLIS = 1_500L

    fun isGta6(gameId: String?): Boolean {
        val id = gameId?.trim()?.lowercase() ?: return false
        return id == "gta6" || id.startsWith("gta6-") || id.startsWith("gta6.") || id.startsWith("gta6_")
    }

    /**
     * The phone's screen is a flat light panel with dark text (a white chat,
     * cream and blue bubbles, blue labels). Measured on real frames: ground
     * 175-220, spread 1-18, the text 50-124 darker than the ground. Subtitles
     * and HUD prompts are light text on dark (ground under 100); a fading phone
     * waits for the next frame. A light shirt or paint can measured spread
     * 25-27; what still passes meets the HUD rules (garbled, sign, unsettled).
     */
    fun isPhoneText(ink: PhoneInk?): Boolean =
        ink != null && ink.ground >= MIN_GROUND && ink.dark >= MIN_INK && ink.spread <= MAX_SPREAD

    /**
     * The phone's screen dimmed by a dark room or the night (the character in
     * bed, a night street): the same flat panel with dark text, only darker.
     * Measured on a night street frame: ground 81-116, spread 3-17, the text
     * 43-79 darker. A grey wall or sign looks the same, so the caller keeps
     * these only when the phone shows more than one such block or was just read.
     */
    fun isDimPhoneText(ink: PhoneInk?): Boolean =
        ink != null && ink.ground in MIN_DIM_GROUND until MIN_GROUND && ink.dark >= MIN_DIM_INK && ink.spread <= MAX_SPREAD

    /**
     * The reply the player picks at the bottom of a chat: the selected option
     * is a saturated blue bubble with white text (about #3058D0; seen on GTA 6
     * frames, CouchSubs samples the same colour), which [isPhoneText] never
     * passes. [ground] is the ring's colour (0xRRGGBB, [groundColor]). The
     * caller keeps it only beside other text of the phone.
     */
    fun isReplyOption(ink: PhoneInk?, ground: Int?): Boolean {
        // The selected reply's blue runs a little lighter to one side: its ring spreads more than a flat bubble's
        // (measured 16-35 on the iPad, 14 Dec); the blue and the chat beside it keep a busy scene out.
        if (ink == null || ground == null || ink.spread > OPTION_MAX_SPREAD || ink.light < MIN_INK) return false
        val blue = ground and 0xff
        return blue >= OPTION_MIN_BLUE && blueness(ground) >= OPTION_BLUENESS
    }

    /**
     * The player's own bubbles are light blue, the other side's and the chat's
     * background cream. The scene's light tints the whole phone (a sunset
     * makes white pink), so each bubble is compared with the least blue one
     * read with it: [blueness] is blue minus red of each bubble's ground.
     * With only one kind on screen every bubble keeps the cream look.
     */
    fun outgoingFlags(blueness: List<Int>): List<Boolean> {
        val least = blueness.minOrNull() ?: return emptyList()
        return blueness.map { it - least >= OUTGOING_BLUE }
    }

    /**
     * Which light-panel blocks ([boxes], frame fractions; null when unknown)
     * are on the phone held up. The phone's text starts left of
     * [PHONE_TEXT_MAX_LEFT] (bubbles and header measured at x 0.62-0.67); the
     * notification card in the bottom-right corner starts at about 0.79 and
     * shows while the phone is down, so with no block left of the line
     * nothing here is the phone. A block cut by the area's right edge
     * ([region] is left, top, width, height) is never kept: its text is
     * incomplete.
     */
    fun phoneText(boxes: List<CoverBox?>, region: FloatArray): List<Boolean> {
        val phoneUp = boxes.any { it != null && it.left < PHONE_TEXT_MAX_LEFT }
        val rightEdge = region[0] + region[2] - EDGE_MARGIN
        return boxes.map { box -> phoneUp && box != null && box.right < rightEdge }
    }

    /** Blue minus red of a colour (0xRRGGBB). */
    fun blueness(rgb: Int): Int = (rgb and 0xff) - ((rgb shr 16) and 0xff)

    /** The blue a reply to pick is drawn on (lit phone): never a message's, the player's own bubbles are pale. */
    fun isOptionGround(rgb: Int): Boolean = (rgb and 0xff) >= OPTION_MIN_BLUE && blueness(rgb) >= OPTION_BLUENESS

    /**
     * What the pixels around a block of text look like: [ground] the median
     * brightness of a thin strip just outside its line boxes, [spread] that
     * strip's spread (upper minus lower quartile), [dark] how much darker than
     * the ground the darkest tenth inside the boxes is (the strokes of dark
     * text). Boxes are pixels (left, top, right, bottom) of a [width] x
     * [height] image; [luma] is a pixel's brightness 0-255.
     */
    fun measure(width: Int, height: Int, boxes: List<IntArray>, luma: (Int, Int) -> Int): PhoneInk? =
        measure(width, height, boxes, emptyList(), luma)

    /** [measure] whose ring keeps off [others] too (the block's other lines, measured one line at a time). */
    fun measure(width: Int, height: Int, boxes: List<IntArray>, others: List<IntArray>, luma: (Int, Int) -> Int): PhoneInk? {
        if (boxes.isEmpty() || width <= 0 || height <= 0) return null
        val ground = ArrayList<Int>()
        val inside = ArrayList<Int>()
        val all = boxes + others
        fun outside(x: Int, y: Int) {
            if (x in 0 until width && y in 0 until height && all.none { x in it[0]..it[2] && y in it[1]..it[3] }) ground += luma(x, y)
        }
        for (box in boxes) {
            val boxHeight = (box[3] - box[1]).coerceAtLeast(1)
            val gap = max(2, boxHeight / 4)
            for (step in 0..INK_SAMPLES) {
                val x = box[0] + (box[2] - box[0]) * step / INK_SAMPLES
                outside(x, box[1] - gap)
                outside(x, box[3] + gap)
            }
            for (step in 0..INK_SAMPLES / 4) {
                val y = box[1] + boxHeight * step / (INK_SAMPLES / 4)
                outside(box[0] - gap, y)
                outside(box[2] + gap, y)
            }
            for (row in 1 until 6) for (step in 1 until INK_SAMPLES) {
                val x = box[0] + (box[2] - box[0]) * step / INK_SAMPLES
                val y = box[1] + boxHeight * row / 6
                if (x in 0 until width && y in 0 until height) inside += luma(x, y)
            }
        }
        if (ground.size < MIN_INK_POINTS || inside.size < MIN_INK_POINTS) return null
        ground.sort()
        inside.sort()
        val median = ground[ground.size / 2]
        return PhoneInk(median, ground[ground.size * 3 / 4] - ground[ground.size / 4], median - inside[inside.size / 10],
            inside[inside.size * 9 / 10] - median)
    }

    /**
     * Median colour (0xRRGGBB) of a thin ring just outside [boxes] (pixels of
     * an image [width] x [height]): the bubble behind the text. Null when too
     * few points fall inside the image.
     */
    fun groundColor(width: Int, height: Int, boxes: List<IntArray>, rgb: (Int, Int) -> Int): Int? {
        if (boxes.isEmpty() || width <= 0 || height <= 0) return null
        val reds = ArrayList<Int>()
        val greens = ArrayList<Int>()
        val blues = ArrayList<Int>()
        fun sample(x: Int, y: Int) {
            if (x !in 0 until width || y !in 0 until height) return
            if (boxes.any { x in it[0]..it[2] && y in it[1]..it[3] }) return
            val color = rgb(x, y)
            reds += (color shr 16) and 0xff
            greens += (color shr 8) and 0xff
            blues += color and 0xff
        }
        for (box in boxes) {
            val gap = max(2, (box[3] - box[1]) / 4)
            for (step in 0..RING_SAMPLES) {
                val x = box[0] + (box[2] - box[0]) * step / RING_SAMPLES
                sample(x, box[1] - gap)
                sample(x, box[3] + gap)
            }
        }
        if (reds.size < MIN_RING_POINTS) return null
        reds.sort(); greens.sort(); blues.sort()
        return (reds[reds.size / 2] shl 16) or (greens[greens.size / 2] shl 8) or blues[blues.size / 2]
    }

    /**
     * [measure] for lines as the recognizer found them, tilted with the phone:
     * [quads] are each line's four corners (x, y pairs clockwise from the top
     * left). The ring and the ink are sampled along the line's own edges, so a
     * phone held at an angle while walking still shows its bubble's ground
     * (with axis boxes the ring of a tilted line reached past the bubble).
     * CouchSubs flattens the phone's screen for the same reason (idea; no code).
     */
    fun measureQuads(width: Int, height: Int, quads: List<IntArray>, luma: (Int, Int) -> Int): PhoneInk? =
        measureQuads(width, height, quads, emptyList(), luma)

    /** [measureQuads] whose ring keeps off [others] too. */
    fun measureQuads(width: Int, height: Int, quads: List<IntArray>, others: List<IntArray>, luma: (Int, Int) -> Int): PhoneInk? {
        if (quads.isEmpty() || width <= 0 || height <= 0) return null
        val ground = ArrayList<Int>()
        val inside = ArrayList<Int>()
        val all = quads + others
        for (quad in quads) eachSample(quad, width, height, all,
            ring = { x, y -> ground += luma(x, y) }, ink = { x, y -> inside += luma(x, y) })
        if (ground.size < MIN_INK_POINTS || inside.size < MIN_INK_POINTS) return null
        ground.sort()
        inside.sort()
        val median = ground[ground.size / 2]
        return PhoneInk(median, ground[ground.size * 3 / 4] - ground[ground.size / 4], median - inside[inside.size / 10],
            inside[inside.size * 9 / 10] - median)
    }

    /** [groundColor] along the lines' own edges (see [measureQuads]). */
    fun groundColorQuads(width: Int, height: Int, quads: List<IntArray>, rgb: (Int, Int) -> Int): Int? {
        if (quads.isEmpty() || width <= 0 || height <= 0) return null
        val reds = ArrayList<Int>()
        val greens = ArrayList<Int>()
        val blues = ArrayList<Int>()
        for (quad in quads) eachSample(quad, width, height, quads, ring = { x, y ->
            val color = rgb(x, y)
            reds += (color shr 16) and 0xff
            greens += (color shr 8) and 0xff
            blues += color and 0xff
        }, ink = { _, _ -> })
        if (reds.size < MIN_RING_POINTS) return null
        reds.sort(); greens.sort(); blues.sort()
        return (reds[reds.size / 2] shl 16) or (greens[greens.size / 2] shl 8) or blues[blues.size / 2]
    }

    /** Points a quarter line above and below [quad]'s long edges (ring) and between them (ink). */
    private fun eachSample(
        quad: IntArray, width: Int, height: Int, all: List<IntArray>,
        ring: (Int, Int) -> Unit, ink: (Int, Int) -> Unit,
    ) {
        val (x0, y0, x1, y1) = listOf(quad[0], quad[1], quad[2], quad[3]).map(Int::toFloat)
        val (x2, y2, x3, y3) = listOf(quad[4], quad[5], quad[6], quad[7]).map(Int::toFloat)
        // Top edge 0→1, bottom edge 3→2; the line's height runs from the top edge to the bottom one.
        val lineHeight = kotlin.math.hypot((x3 - x0).toDouble(), (y3 - y0).toDouble()).toFloat().coerceAtLeast(1f)
        val gap = max(2f, lineHeight / 4f) / lineHeight
        for (step in 0..INK_SAMPLES) {
            val t = step.toFloat() / INK_SAMPLES
            val topX = x0 + (x1 - x0) * t; val topY = y0 + (y1 - y0) * t
            val bottomX = x3 + (x2 - x3) * t; val bottomY = y3 + (y2 - y3) * t
            val downX = bottomX - topX; val downY = bottomY - topY
            fun outside(x: Float, y: Float) {
                val px = x.toInt(); val py = y.toInt()
                if (px in 0 until width && py in 0 until height && all.none { inQuad(it, x, y) }) ring(px, py)
            }
            outside(topX - downX * gap, topY - downY * gap)
            outside(bottomX + downX * gap, bottomY + downY * gap)
            if (step in 1 until INK_SAMPLES) for (row in 1 until 6) {
                val x = (topX + downX * row / 6f).toInt(); val y = (topY + downY * row / 6f).toInt()
                if (x in 0 until width && y in 0 until height) ink(x, y)
            }
        }
    }

    /** Whether ([x], [y]) stands inside the convex [quad] (corners clockwise). */
    private fun inQuad(quad: IntArray, x: Float, y: Float): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = quad[i * 2].toFloat(); val ay = quad[i * 2 + 1].toFloat()
            val bx = quad[(i * 2 + 2) % 8].toFloat(); val by = quad[(i * 2 + 3) % 8].toFloat()
            val cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            val side = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
            if (side != 0) {
                if (sign == 0) sign = side else if (side != sign) return false
            }
        }
        return true
    }

    /**
     * The phone screen's left and right edge (pixels) around the text [boxes]:
     * the run of columns that are light (the chat behind the bubbles) through
     * the rows of the chat, from the text's middle outwards; a few dark columns
     * (letters) do not end it. A dimmed screen is light at a lower [lightLevel].
     * Null when it cannot be told.
     */
    fun screenSpan(width: Int, height: Int, boxes: List<IntArray>, luma: (Int, Int) -> Int): IntArray? =
        screenSpan(width, height, boxes, SPAN_LIGHT, luma)

    fun screenSpan(width: Int, height: Int, boxes: List<IntArray>, lightLevel: Int, luma: (Int, Int) -> Int): IntArray? {
        if (boxes.isEmpty() || width <= 2 || height <= 2) return null
        val top = boxes.minOf { it[1] }.coerceIn(0, height - 1)
        val bottom = boxes.maxOf { it[3] }.coerceIn(top, height - 1)
        val rows = IntArray(SPAN_ROWS) { top + (bottom - top) * it / (SPAN_ROWS - 1) }
        val share = FloatArray(width) { x -> rows.count { y -> luma(x, y) >= lightLevel }.toFloat() / rows.size }
        val center = boxes.map { (it[0] + it[2]) / 2 }.sorted()[boxes.size / 2].coerceIn(0, width - 1)
        fun edge(step: Int): Int {
            var x = center
            var last = center
            var dark = 0
            while (x + step in 0 until width) {
                x += step
                if (share[x] >= SPAN_SHARE) { last = x; dark = 0 } else if (++dark > SPAN_GAP) break
            }
            return last
        }
        val left = edge(-1)
        val right = edge(1)
        return if (right - left >= width / 8) intArrayOf(left, right) else null
    }

    /**
     * Whose message a bubble is, from the edge it keeps to on the phone's
     * screen ([screenLeft]..[screenRight], same units as [box]): right
     * (the player's, true) or left (the other side's, false); null when it
     * fills the screen or stands in the middle — then its colour decides.
     * CouchSubs tells the sides the same way (idea; no code): by colour alone
     * (29 Nov log) every message of a chat came out as the player's.
     */
    fun sideOf(box: CoverBox, screenLeft: Float, screenRight: Float): Boolean? {
        val width = screenRight - screenLeft
        if (width <= 0f) return null
        val left = (box.left - screenLeft) / width
        val right = (screenRight - box.right) / width
        if (left < WIDE_MARGIN && right < WIDE_MARGIN) return null
        if (right < left * SIDE_RATIO) return true
        if (left < right * SIDE_RATIO) return false
        return null
    }

    private const val SPAN_ROWS = 24
    const val SPAN_LIGHT = 140
    private const val SPAN_SHARE = 0.55f
    private const val SPAN_GAP = 3
    /** A bubble this close to both edges (share of the screen width) fills the screen. */
    private const val WIDE_MARGIN = 0.08f
    /** One side's margin under this share of the other's: the bubble keeps to that side. */
    private const val SIDE_RATIO = 0.5f

    const val PHONE_TEXT_MAX_LEFT = 0.74f
    private const val EDGE_MARGIN = 0.004f
    private const val MIN_GROUND = 150
    private const val MIN_INK = 45
    private const val MAX_SPREAD = 24
    private const val MIN_DIM_GROUND = 75
    private const val MIN_DIM_INK = 32
    private const val OPTION_MIN_BLUE = 140
    private const val OPTION_BLUENESS = 70
    private const val OPTION_MAX_SPREAD = 40
    const val OUTGOING_BLUE = 15
    private const val INK_SAMPLES = 24
    private const val MIN_INK_POINTS = 12
    private const val RING_SAMPLES = 16
    private const val MIN_RING_POINTS = 8
}

/** See [GtaPhone.measure]; [light]: how much lighter than the ground the lightest tenth inside is (white text). */
data class PhoneInk(val ground: Int, val spread: Int, val dark: Int, val light: Int = 0)

/** One translated phone bubble: [box] is the English text's place in the frame (0..1). */
data class PhoneBubble(
    val id: Int,
    val text: String,
    val box: CoverBox,
    val lineHeight: Float,
    val outgoing: Boolean,
    val icons: List<String> = emptyList(),
    /** The screen's own label ("New messages"): beside the phone it is centred in the chat. */
    val note: Boolean = false,
)

/** Where a bubble's translation is drawn ([box], frame fractions). */
data class PlacedBubble(val bubble: PhoneBubble, val box: CoverBox)

/**
 * "Telefonun yanında": the translated chat stands left of the phone like a
 * second chat, in reading order, each bubble at the height of its English one
 * where there is room. The other side's bubbles keep to the panel's left edge,
 * the player's to its right edge, and a note stands in the middle.
 *
 * Box sizes are estimated from the text so the receiver can write it at the
 * English line height (it shrinks only what does not fit).
 */
object GtaPhoneLayout {
    /**
     * [phoneLeft]: the phone's left edge (frame fraction of the width);
     * [maxBottom]: lowest the chat may reach (above the subtitle line);
     * [aspect]: frame width / height.
     */
    /**
     * The phone in the left hand: the chat stands right of it ([phoneRight]),
     * laid out as the mirror image of [beside] (the player still on the right).
     */
    fun besideRight(
        bubbles: List<PhoneBubble>,
        phoneRight: Float,
        maxBottom: Float = DEFAULT_MAX_BOTTOM,
        aspect: Float = 16f / 9f,
    ): List<PlacedBubble> {
        fun mirror(box: CoverBox) = CoverBox(1f - box.right, box.top, 1f - box.left, box.bottom)
        val mirrored = bubbles.map { it.copy(box = mirror(it.box), outgoing = !it.outgoing && !it.note) }
        return beside(mirrored, 1f - phoneRight, maxBottom, aspect).map { placed ->
            val original = bubbles.first { it.id == placed.bubble.id }
            PlacedBubble(original, mirror(placed.box))
        }
    }

    fun beside(
        bubbles: List<PhoneBubble>,
        phoneLeft: Float,
        maxBottom: Float = DEFAULT_MAX_BOTTOM,
        aspect: Float = 16f / 9f,
    ): List<PlacedBubble> {
        if (bubbles.isEmpty()) return emptyList()
        val panelRight = (phoneLeft - PANEL_GAP).coerceIn(MIN_PANEL_WIDTH + EDGE, 1f)
        val panelWidth = min(MAX_PANEL_WIDTH, panelRight - EDGE).coerceAtLeast(MIN_PANEL_WIDTH)
        val panelLeft = max(EDGE, panelRight - panelWidth)
        val maxBubbleWidth = (panelRight - panelLeft) * MAX_BUBBLE_SHARE
        val bottomLimit = maxBottom.coerceIn(MIN_TOP + 0.1f, 1f - EDGE)
        val sized = bubbles.sortedBy { it.box.top }.map { bubble ->
            val lineHeight = bubble.lineHeight.coerceIn(0.012f, 0.08f)
            val (lines, widest) = wrap(bubble.text, maxBubbleWidth - BUBBLE_PADDING, lineHeight, aspect)
            val width = min(maxBubbleWidth, widest + BUBBLE_PADDING)
            val height = if (lines <= 1) lineHeight * SINGLE_LINE_HEIGHT
                else lineHeight * (lines * WRAPPED_LINE_HEIGHT + WRAPPED_EXTRA)
            Triple(bubble, width, height)
        }
        // Top down, each at its English bubble's height unless the one above is in the way.
        val tops = FloatArray(sized.size)
        var previousBottom = -1f
        sized.forEachIndexed { index, (bubble, _, height) ->
            val gap = bubble.lineHeight.coerceIn(0.012f, 0.08f) * GAP_LINES
            val top = max(bubble.box.top, if (previousBottom < 0f) MIN_TOP else previousBottom + gap)
            tops[index] = top
            previousBottom = top + height
        }
        // The newest messages are at the bottom: when the chat runs too low it moves up,
        // and bubbles pushed off the top (the oldest) are left out.
        val overflow = previousBottom - bottomLimit
        val shift = if (overflow > 0f) overflow else 0f
        return sized.mapIndexedNotNull { index, (bubble, width, height) ->
            val top = tops[index] - shift
            if (top < MIN_TOP) return@mapIndexedNotNull null
            val left = when {
                bubble.note -> (panelLeft + panelRight - width) / 2f
                bubble.outgoing -> panelRight - width
                else -> panelLeft
            }
            PlacedBubble(bubble, CoverBox(left, top, left + width, top + height))
        }
    }

    /**
     * Over the English: the translation in the English's own letter size. The recognizer's line is as high as its
     * letters, a font's line is higher ([LETTERS_TO_LINE]): drawn at the line's height the Turkish came out clearly
     * smaller than the English beside it (GTA 6, 22 Dec test). One that needs more room takes some of its bubble's
     * padding (never the next bubble's, nor above the topmost text: the chat's header is there).
     */
    fun over(bubbles: List<PhoneBubble>, screen: CoverBox? = null, aspect: Float = 16f / 9f): List<PlacedBubble> {
        val topmost = bubbles.minByOrNull { it.box.top }
        return bubbles.map { bubble ->
            val box = bubble.box
            val oneLine = box.height < bubble.lineHeight * MULTI_LINE
            // Receivers wrap a box of several lines and write one line as high as its box: it stays the kind it is.
            val lineHeight = (bubble.lineHeight * LETTERS_TO_LINE).let { if (oneLine) it else min(it, box.height / MULTI_LINE) }
            val sized = bubble.copy(lineHeight = lineHeight)
            val (lines, widest) = wrap(bubble.text, if (oneLine) Float.MAX_VALUE else box.width, lineHeight, aspect)
            if (oneLine && widest / SLACK <= box.width * ONE_LINE_SPILL) {
                val more = max(0f, lineHeight - box.height) / 2f
                return@map PlacedBubble(sized, CoverBox(box.left, max(0f, box.top - more), box.right, min(1f, box.bottom + more)))
            }
            if (!oneLine && lines * lineHeight * TEXT_TO_LINE * FONT_LINE <= box.height) return@map PlacedBubble(sized, box)
            val side = bubble.lineHeight * PADDING_LINES / aspect
            val beside = bubbles.filter { it !== bubble && it.box.left < box.right && it.box.right > box.left }
            val above = beside.filter { it.box.bottom <= box.centerY }.maxOfOrNull { it.box.bottom }
            val below = beside.filter { it.box.top >= box.centerY }.minOfOrNull { it.box.top }
            // Two neighbours that both grow share the room between them.
            fun room(gap: Float?) = min(bubble.lineHeight * PADDING_LINES, max(0f, (gap ?: 1f) / 2f))
            // One line grows to the sides only: its height is its letters'.
            val most = if (oneLine) max(0f, lineHeight - box.height) / 2f else 1f
            val up = if (bubble === topmost) 0f else min(most, room(above?.let { box.top - it }))
            val down = min(most, room(below?.let { it - box.bottom }))
            // To the right only: a card's icon stands left of its text.
            val right = min(screen?.right ?: 1f, box.right + side)
            PlacedBubble(sized, CoverBox(box.left, max(0f, box.top - up), max(right, box.right),
                min(1f, box.bottom + down)))
        }
    }

    /** Lines and widest line (frame width fraction) of [text] wrapped at [maxWidth]. */
    fun wrap(text: String, maxWidth: Float, lineHeight: Float, aspect: Float): Pair<Int, Float> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return 1 to 0f
        val space = charWidth(' ', lineHeight, aspect)
        var lines = 1
        var current = 0f
        var widest = 0f
        for (word in words) {
            val width = word.sumOf { charWidth(it, lineHeight, aspect).toDouble() }.toFloat()
            if (current > 0f && current + space + width > maxWidth) {
                widest = max(widest, current)
                lines++
                current = width
            } else {
                current += if (current > 0f) space + width else width
            }
        }
        widest = max(widest, current)
        return lines to widest
    }

    /** A sans-serif glyph's width at the English line height, a little generous. */
    private fun charWidth(char: Char, lineHeight: Float, aspect: Float): Float {
        val em = lineHeight * TEXT_TO_LINE / aspect
        val share = when {
            char == ' ' -> 0.28f
            char == ICON_CHAR -> 1.2f
            char.isUpperCase() -> 0.68f
            char.isDigit() -> 0.56f
            char.isLetter() -> 0.52f
            else -> 0.32f
        }
        return em * share * SLACK
    }

    private const val ICON_CHAR = '￼'
    private const val TEXT_TO_LINE = 0.95f
    /** A font's size over the height of its letters from the tallest to the lowest, for [TEXT_TO_LINE] of it. */
    private const val LETTERS_TO_LINE = 1.15f
    /** A box this many line heights high holds several lines, as receivers see it. */
    private const val MULTI_LINE = 1.6f
    /** Receivers let one line run this much past its box before they shrink it. */
    private const val ONE_LINE_SPILL = 1.05f
    /** Height of a wrapped line over the font's size, as receivers draw it. */
    private const val FONT_LINE = 1.15f
    /** Part of a bubble's padding a longer translation may take, in line heights. */
    private const val PADDING_LINES = 0.35f
    private const val SLACK = 1.08f
    private const val PANEL_GAP = 0.012f
    private const val EDGE = 0.01f
    private const val MAX_PANEL_WIDTH = 0.26f
    private const val MIN_PANEL_WIDTH = 0.12f
    private const val MAX_BUBBLE_SHARE = 0.86f
    private const val BUBBLE_PADDING = 0.008f
    private const val SINGLE_LINE_HEIGHT = 1.02f
    private const val WRAPPED_LINE_HEIGHT = 1.14f
    private const val WRAPPED_EXTRA = 0.12f
    private const val GAP_LINES = 0.35f
    private const val MIN_TOP = 0.02f
    const val DEFAULT_MAX_BOTTOM = 0.97f
}
