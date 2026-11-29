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
 * [AREA_OUTGOING]), so the TV app needs no update.
 */
internal object GtaPhone {
    /**
     * Where the phone's screen can be while it is held up (measured on 1080p
     * frames: screen about x 0.60-0.81, y 0.20-0.92, swaying a little). The
     * subtitle line left of it is white text and never passes [isPhoneText].
     */
    val REGION: FloatArray get() = floatArrayOf(0.54f, 0.08f, 0.35f, 0.90f)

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

    /** Receivers know areas 0..11: with more user areas the phone has no free style slot. */
    const val MAX_USER_REGIONS = 10

    /** Bubble looks as the game paints them (measured): cream and light blue, dark text. */
    const val INCOMING_BACKGROUND = 0xFFF6EFE8.toInt()
    const val OUTGOING_BACKGROUND = 0xFFD3DCF4.toInt()
    const val BUBBLE_TEXT = 0xFF2A2A2A.toInt()

    /** How long the last phone sighting keeps other areas off the phone's screen. */
    const val SHIELD_MILLIS = 800L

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

    /**
     * What the pixels around a block of text look like: [ground] the median
     * brightness of a thin strip just outside its line boxes, [spread] that
     * strip's spread (upper minus lower quartile), [dark] how much darker than
     * the ground the darkest tenth inside the boxes is (the strokes of dark
     * text). Boxes are pixels (left, top, right, bottom) of a [width] x
     * [height] image; [luma] is a pixel's brightness 0-255.
     */
    fun measure(width: Int, height: Int, boxes: List<IntArray>, luma: (Int, Int) -> Int): PhoneInk? {
        if (boxes.isEmpty() || width <= 0 || height <= 0) return null
        val ground = ArrayList<Int>()
        val inside = ArrayList<Int>()
        fun outside(x: Int, y: Int) {
            if (x in 0 until width && y in 0 until height && boxes.none { x in it[0]..it[2] && y in it[1]..it[3] }) ground += luma(x, y)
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
        return PhoneInk(median, ground[ground.size * 3 / 4] - ground[ground.size / 4], median - inside[inside.size / 10])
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

    const val PHONE_TEXT_MAX_LEFT = 0.74f
    private const val EDGE_MARGIN = 0.004f
    private const val MIN_GROUND = 150
    private const val MIN_INK = 45
    private const val MAX_SPREAD = 24
    private const val OUTGOING_BLUE = 15
    private const val INK_SAMPLES = 24
    private const val MIN_INK_POINTS = 12
    private const val RING_SAMPLES = 16
    private const val MIN_RING_POINTS = 8
}

/** See [GtaPhone.measure]. */
internal data class PhoneInk(val ground: Int, val spread: Int, val dark: Int)

/** One translated phone bubble: [box] is the English text's place in the frame (0..1). */
internal data class PhoneBubble(
    val id: Int,
    val text: String,
    val box: CoverBox,
    val lineHeight: Float,
    val outgoing: Boolean,
    val icons: List<String> = emptyList(),
)

/** Where a bubble's translation is drawn ([box], frame fractions). */
internal data class PlacedBubble(val bubble: PhoneBubble, val box: CoverBox)

/**
 * "Telefonun yanında": the translated chat stands left of the phone like a
 * second chat, in reading order, each bubble at the height of its English one
 * where there is room. The other side's bubbles keep to the panel's left edge,
 * the player's to its right edge.
 *
 * Box sizes are estimated from the text so the receiver can write it at the
 * English line height (it shrinks only what does not fit).
 */
internal object GtaPhoneLayout {
    /**
     * [phoneLeft]: the phone's left edge (frame fraction of the width);
     * [maxBottom]: lowest the chat may reach (above the subtitle line);
     * [aspect]: frame width / height.
     */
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
            val left = if (bubble.outgoing) panelRight - width else panelLeft
            PlacedBubble(bubble, CoverBox(left, top, left + width, top + height))
        }
    }

    /** Lines and widest line (frame width fraction) of [text] wrapped at [maxWidth]. */
    internal fun wrap(text: String, maxWidth: Float, lineHeight: Float, aspect: Float): Pair<Int, Float> {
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
