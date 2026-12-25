package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.roundToInt

// SubtitleOcrController's HUD evidence, button icons and the whole screen's blocks, moved unchanged (3d-2, piece 5).

/**
 * The pixels of the image an OCR result was read from (ARGB), for the decisions that look at them. Named as
 * `android.graphics.Bitmap`'s calls; on Android a Bitmap itself, no copy (BitmapOcrPixels in the app).
 */
interface OcrPixels {
    val width: Int
    val height: Int
    /** The image is gone (Android: `Bitmap.isRecycled`); nothing may be read. */
    val isRecycled: Boolean
    fun getPixel(x: Int, y: Int): Int
    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int)
    /** The part at [left], [top] of [width] × [height] as a PNG in Base64 without line breaks (a button icon). */
    fun pngBase64(left: Int, top: Int, width: Int, height: Int): String
    /** [argb] ([width] × [height]) as a PNG in Base64, or null where the platform does not (then the crop goes as it is). */
    fun pngBase64Of(argb: IntArray, width: Int, height: Int): String? = null
}

/**
 * The blocks of a HUD area that may be translated: every block a pack line
 * matches, and others that read as words, are not a stack of sign lines and
 * have stayed in place. The flat-panel check is only measured and logged
 * (HUD_PANEL), not applied yet.
 */
fun hudEvidence(
    regionIndex: Int,
    blocks: List<OcrTextBlock>,
    bitmap: OcrPixels,
    region: FloatArray,
    now: Long,
    memory: GameTranslationMemory?,
    settle: HudSettleTracker,
    logged: MutableSet<String>,
    log: OcrLog,
    menu: Boolean = false,
    phone: Boolean = false,
    /** The area is a crop that changes (the whole screen's): places are compared in the frame. */
    inFrame: Boolean = false,
): List<OcrTextBlock> {
    val reads = blocks.map { block ->
        val text = block.lines.joinToString(" ") { it.text }
        Triple(block, text, block.lines.map { line ->
            line.toSceneTextLine(bitmap.width, bitmap.height).let { if (inFrame) it.inFrame(region) else it }
        })
    }
    // Every block is seen by the tracker, kept or not, so a sign stays unsettled while it moves.
    val settled = reads.map { (_, text, lines) -> settle.settled(text, lines, now) }
    settle.endFrame(now)
    // A pack line that only repeats its English ("FARMFIX" -> "Farmfix") is a
    // brand or a name the game also paints on signs: no evidence of interface.
    // A one- or two-word read undone into a pack line ("SLAVING" -> "Saving",
    // "FARMFIDX" -> "Farmfix") is too thin to count either.
    // In a menu an interface word is known too ("RECENTER", "BACK").
    val known = reads.map { (block, text, _) ->
        if (menu && block.lines.all { isUiCommand(it.text) || isTabRow(it.text) }) return@map true
        memory?.findQuick(text)?.takeUnless { match ->
            isUntranslatedEcho(match.source, match.target) ||
                (match.matchType == "ocr_variant" && text.split(' ').count { it.any(Char::isLetter) } < 3)
        } != null
    }
    // A stack of short capital lines is a sign or billboard unless a button sits beside it.
    val signLines = reads.indices.filter { !known[it] }.flatMap { index -> reads[index].first.lines.filter { isSignLine(it.text) } }
    // A menu is all capital labels: no sign rule there.
    val signs = !menu && signLines.size >= 2 && findButtonIcons(blocks, bitmap, region).isEmpty()
    // Two buttons' labels at the bottom are a legend ("SCROLL" over "EXIT" beside the GTA 6 phone), whose icons
    // the test above did not find; so is what stands between them.
    val legend = if (!signs || !inFrame) emptyList() else reads.map { (_, _, lines) ->
        bottomButtonLabels(lines.map { it.text to CoverBox(it.left, it.top, it.right, it.bottom) }) }
    val legendShown = legend.flatten().distinctBy { it.first }.size >= ScreenLegend.MENU_LEGEND_LABELS
    // Only a large pack's word list stands for the game's English; a small
    // pack lacks too many ordinary words to call one broken.
    val vocabulary = memory?.takeIf { it.entryCount >= HUD_VOCABULARY_ENTRIES }?.let { it::knowsWord }
    return reads.indices.filter { index ->
        val (block, text, _) = reads[index]
        val reason = if (known[index]) {
            // A pack line of one or two words can still be a sign glimpsed in
            // passing ("The Keys" read as "The Reys"): it has to stay put first.
            // A menu does not move on its own: what it shows needs no settling time.
            if (menu || phone || settled[index] || text.split(' ', '\n').count { word -> word.any(Char::isLetter) } >= KNOWN_SETTLE_WORDS) return@filter true
            "unsettled"
        } else when {
            isGarbledRead(text, vocabulary) -> "garbled"
            signs && block.lines.all { isSignLine(it.text) } && !(legendShown && legend[index].isNotEmpty()) -> "sign"
            // A sentence (a message, a tip) is no sign: it needs no settling time.
            // In a menu a piece of a description ("at his trailer.") needs no settling time either.
            // The phone sways in the hand: its panel test already shows it is the phone.
            !menu && !phone && !settled[index] && !isSentenceLike(text) -> "unsettled"
            else -> null
        }
        if (reason != null && log.enabled) log.info(
            "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=$reason text=${logText(block.text)}")
        // Measurement mode: what a flat-panel rule would say, once per text,
        // also for text the other rules dropped (signs measured for comparison).
        if (log.enabled && logged.add(canonicalTranslationKey(text))) {
            if (logged.size > 64) logged.remove(logged.first())
            val boxes = block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
            val stats = if (bitmap.isRecycled) null else measurePanel(bitmap.width, bitmap.height, boxes) { x, y ->
                val pixel = bitmap.getPixel(x, y)
                (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
            }
            log.info("HUD_PANEL area=${regionIndex + 1} verdict=" +
                "${if (stats == null) "unknown" else if (stats.flatPanel) "keep" else "would_reject"} " +
                "rejected=${reason ?: "-"} ground=${stats?.ground ?: -1} spread=${stats?.spread ?: -1} " +
                "ink=${stats?.ink ?: 0} text=${logText(text)}")
        }
        reason == null
    }.map { reads[it].first }
}

/**
 * [prose]: also symbols drawn into a sentence ([inlineIconGaps]: a HUD area's or the screen's tip, "An advanced
 * tracker [●] flashes…"), each remembered with its anchor ([InlineIcons]) to be placed in the translation.
 */
fun findButtonIcons(
    blocks: List<OcrTextBlock>,
    bitmap: OcrPixels,
    region: FloatArray,
    prose: Boolean = false,
): List<ButtonIcon> {
    if (bitmap.isRecycled) return emptyList()
    val words = blocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { element ->
        element.boundingBox?.let { IconWord(it.left, it.top, it.right, it.bottom, element.text) }
    }
    if (words.size < 2) return emptyList()
    val gaps = buttonIconGaps(words, bitmap.width, bitmap.height).map { it to null } +
        (if (prose) inlineIconGaps(words, bitmap.width, bitmap.height) else emptyList())
    return gaps.sortedWith(compareBy({ it.first.top }, { it.first.left })).mapNotNull { (area, anchor) ->
        try {
            val pixels = IntArray(area.width * area.height)
            bitmap.getPixels(pixels, 0, area.width, area.left, area.top, area.width, area.height)
            val ink = iconInk(pixels, area, (area.height / ICON_AREA_LINES).roundToInt()) ?: return@mapNotNull null
            val left = (area.left + ink.left - 1).coerceAtLeast(0)
            val top = (area.top + ink.top - 1).coerceAtLeast(0)
            val right = (area.left + ink.right + 1).coerceAtMost(bitmap.width)
            val bottom = (area.top + ink.bottom + 1).coerceAtMost(bitmap.height)
            val png = smoothIconPng(bitmap, left, top, right - left, bottom - top) ?: bitmap.pngBase64(left, top, right - left, bottom - top)
            // Its shape, when it is a known button, for receivers to draw it sharp. A symbol in a sentence
            // (a tracker, a blip) is no button: it keeps its picture.
            if (anchor == null && png.isNotEmpty() && buttonGlyphOf(png) == null) {
                val icon = IntArray((right - left) * (bottom - top))
                bitmap.getPixels(icon, 0, right - left, left, top, right - left, bottom - top)
                classifyButtonGlyph(icon, right - left, bottom - top)?.let { ButtonGlyphs.remember(png, it) }
            }
            if (anchor != null && png.isNotEmpty()) InlineIcons.remember(png, anchor)
            ButtonIcon(png, frameBox(OcrRect(left, top, right, bottom), bitmap.width, bitmap.height, region))
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * The whole screen's area keeps the kinds of screen text the user switched
 * on ([screenTextKind]), and of those only what passes the HUD rules (a sign
 * or a shirt in the world is garbled, a stack of sign lines or moving).
 */
fun screenBlocks(
    regionIndex: Int,
    blocks: List<OcrTextBlock>,
    bitmap: OcrPixels,
    region: FloatArray,
    now: Long,
    options: ScreenTextOptions,
    menu: Boolean,
    gameMemory: GameTranslationMemory?,
    settle: HudSettleTracker,
    logged: MutableSet<String>,
    ocrLog: OcrLog,
): List<OcrTextBlock> {
    fun log(key: String, message: String) {
        if (ocrLog.enabled && logged.add(key)) {
            if (logged.size > 96) logged.remove(logged.first())
            ocrLog.info(message)
        }
    }
    val memory = if (menu) gameMemory else null
    val written = blocks.flatMap { block -> block.lines.mapNotNull { line -> line.boundingBox?.let { line to it } } }
    // In shares of the frame's height, both ways: gaps and left edges are compared with line heights.
    val high = (bitmap.height.takeIf { it > 0 } ?: 1).toFloat()
    val placed = written.map { (line, box) ->
        line.text to CoverBox(box.left / high, box.top / high, box.right / high, box.bottom / high) }
    val mapNames = mapLabels(placed).map { written[it].first }
    val listed = if (menu) listedPlaces(placed).map { written[it].first } else emptyList()
    val mapPage = isMapPage(placed)
    val wanted = blocks.filter { block ->
        val text = block.lines.joinToString(" ") { it.text }
        // Clock, money, distances: never translated.
        if (isMeasureOrTime(text) || isWaypointDistance(text)) return@filter false
        // Nor is the publisher's line at the page's foot.
        if (isCopyright(text)) return@filter false
        // In a menu everything is the menu's (tabs, lists, cards, legend).
        val kind = if (menu) ScreenTextKind.MENU
            else screenTextKind(block.lines.map { it.text }, findButtonIcons(listOf(block), bitmap, region).isNotEmpty())
        var keep = options.allows(kind)
        // A place name on the map is never translated (word list; the pixel test below too).
        if (keep && menu && block.lines.all { line -> (isPlaceName(line.text) || mapPage && isMapPlaceName(line.text)) && listed.none { it === line } }) {
            keep = false
            log("place|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=place_name text=${logText(text)}")
        }
        // A region's name on the map ("Ocean", "Hamlet"), whatever lies behind it; the pack's line does not count either.
        if (keep && block.lines.isNotEmpty() && block.lines.all { line -> mapNames.any { it === line } }) {
            keep = false
            log("mapname|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=map_name text=${logText(text)}")
        }
        // A short label on the map itself (a place name: no panel behind it,
        // little contrast) is no menu text unless it is an interface word or a pack line.
        if (keep && menu && text.split(' ').count { word -> word.any(Char::isLetter) } <= MenuText.MAP_LABEL_WORDS &&
            block.lines.none { isUiCommand(it.text) } && memory?.findQuick(text) == null && !bitmap.isRecycled) {
            val boxes = block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
            val stats = measurePanel(bitmap.width, bitmap.height, boxes) { x, y ->
                val pixel = bitmap.getPixel(x, y)
                (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
            }
            // Off a flat panel, too little contrast, or on the light, uneven map itself
            // (a selected list row is light too, but perfectly even).
            // On a dark, perfectly even panel faint letters are a disabled or unselected entry ("Adaptive Triggers", ink 49).
            val faint = stats != null && stats.spread <= EVEN_PANEL_SPREAD && stats.ground <= DARK_PANEL_GROUND && abs(stats.ink) >= FAINT_PANEL_INK
            // On another page than the map a dark ground is a panel, also with a frame or a brush stroke across it: the
            // game's quiet labels stand on it ("Unavailable" in red, "Req. Materials", Sekiro).
            val quiet = stats != null && !mapPage && stats.ground <= DARK_PANEL_GROUND && stats.spread <= MENU_PANEL_SPREAD &&
                abs(stats.ink) >= FAINT_PANEL_INK
            // So does a bright label a frame crosses; and an entry of a card's list ("- Vehicles for use") is no name.
            val bright = stats != null && !mapPage && stats.ground <= DARK_PANEL_GROUND && abs(stats.ink) >= BRIGHT_INK
            val entry = block.lines.all { line -> LIST_BULLET.containsMatchIn(line.text) }
            // A town's name on a map whose page is known by its tab alone.
            val town = stats != null && stats.spread >= MAP_PICTURE_SPREAD &&
                block.lines.all { line -> written.indexOfFirst { it.first === line }.let { it >= 0 && standsAloneOnMapTab(placed, it) } }
            if (stats != null && (town || !faint && !quiet && !bright && !entry && (!(stats.spread <= MENU_PANEL_SPREAD && abs(stats.ink) >= ScreenText.MENU_PANEL_INK) ||
                    (stats.ground >= MAP_GROUND && stats.spread > MAP_GROUND_SPREAD)))) {
                keep = false
                log("map|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=map_label " +
                    "ground=${stats.ground} spread=${stats.spread} ink=${stats.ink} text=${logText(text)}")
            }
        }
        log("kind|$kind|$keep|${canonicalTranslationKey(text)}",
            "SCREEN_TEXT area=${regionIndex + 1} kind=$kind keep=$keep text=${logText(text)}")
        keep
    }
    return if (wanted.isEmpty()) wanted else hudEvidence(regionIndex, wanted, bitmap, region, now, gameMemory, settle, logged,
        ocrLog, menu = menu, inFrame = true)
}

private const val ICON_AREA_LINES = 1.6f
private const val KNOWN_SETTLE_WORDS = 3
private const val HUD_VOCABULARY_ENTRIES = 20_000
/** A short menu label's panel: ground no less even than this (as HudEvidence's panel rule). */
private const val MENU_PANEL_SPREAD = 60
/** The picture of a map behind a name is at least this uneven. */
private const val MAP_PICTURE_SPREAD = 40
/** A panel this even… */
private const val EVEN_PANEL_SPREAD = 6
/** …and dark (a map's land and sea are light)… */
private const val DARK_PANEL_GROUND = 100
/** …shows a faint label with this much ink. */
private const val FAINT_PANEL_INK = 28
/** Letters this much brighter than a dark panel are a label whatever crosses it. */
private const val BRIGHT_INK = 100
private val LIST_BULLET = Regex("^\\s*[-–•*]\\s+\\p{L}")
/** The map behind a place name: light (29 Nov log: ground 167-241)… */
private const val MAP_GROUND = 150
/** …and uneven (spread 17-55); a selected list row is light but even (spread 1). */
private const val MAP_GROUND_SPREAD = 12
