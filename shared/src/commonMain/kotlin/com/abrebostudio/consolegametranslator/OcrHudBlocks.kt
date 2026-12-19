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
        if (menu && block.lines.all { isUiCommand(it.text) }) return@map true
        memory?.findQuick(text)?.takeUnless { match ->
            isUntranslatedEcho(match.source, match.target) ||
                (match.matchType == "ocr_variant" && text.split(' ').count { it.any(Char::isLetter) } < 3)
        } != null
    }
    // A stack of short capital lines is a sign or billboard unless a button sits beside it.
    val signLines = reads.indices.filter { !known[it] }.flatMap { index -> reads[index].first.lines.filter { isSignLine(it.text) } }
    // A menu is all capital labels: no sign rule there.
    val signs = !menu && signLines.size >= 2 && findButtonIcons(blocks, bitmap, region).isEmpty()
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
            signs && block.lines.all { isSignLine(it.text) } -> "sign"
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

fun findButtonIcons(
    blocks: List<OcrTextBlock>,
    bitmap: OcrPixels,
    region: FloatArray,
): List<ButtonIcon> {
    if (bitmap.isRecycled) return emptyList()
    val words = blocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { element ->
        element.boundingBox?.let { IconWord(it.left, it.top, it.right, it.bottom, element.text) }
    }
    if (words.size < 2) return emptyList()
    return buttonIconGaps(words, bitmap.width, bitmap.height).mapNotNull { area ->
        try {
            val pixels = IntArray(area.width * area.height)
            bitmap.getPixels(pixels, 0, area.width, area.left, area.top, area.width, area.height)
            val ink = iconInk(pixels, area, (area.height / ICON_AREA_LINES).roundToInt()) ?: return@mapNotNull null
            val left = (area.left + ink.left - 1).coerceAtLeast(0)
            val top = (area.top + ink.top - 1).coerceAtLeast(0)
            val right = (area.left + ink.right + 1).coerceAtMost(bitmap.width)
            val bottom = (area.top + ink.bottom + 1).coerceAtMost(bitmap.height)
            val png = bitmap.pngBase64(left, top, right - left, bottom - top)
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
    val wanted = blocks.filter { block ->
        val text = block.lines.joinToString(" ") { it.text }
        // Clock, money, distances: never translated.
        if (isMeasureOrTime(text)) return@filter false
        // In a menu everything is the menu's (tabs, lists, cards, legend).
        val kind = if (menu) ScreenTextKind.MENU
            else screenTextKind(block.lines.map { it.text }, findButtonIcons(listOf(block), bitmap, region).isNotEmpty())
        var keep = options.allows(kind)
        // A place name on the map is never translated (word list; the pixel test below too).
        if (keep && menu && block.lines.all { isPlaceName(it.text) }) {
            keep = false
            log("place|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=place_name text=${logText(text)}")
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
            if (stats != null && (!(stats.spread <= MENU_PANEL_SPREAD && abs(stats.ink) >= ScreenText.MENU_PANEL_INK) ||
                    (stats.ground >= MAP_GROUND && stats.spread > MAP_GROUND_SPREAD))) {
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
/** The map behind a place name: light (29 Nov log: ground 167-241)… */
private const val MAP_GROUND = 150
/** …and uneven (spread 17-55); a selected list row is light but even (spread 1). */
private const val MAP_GROUND_SPREAD = 12
