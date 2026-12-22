package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile

// SubtitleOcrController's GTA 6 phone reads and cover-line helpers, moved unchanged (3d-2, piece 6).

/**
 * What the GTA 6 phone's area learned from its reads: the screen's place and steady edges, each kept block's colour,
 * the messages' boxes and sides. [phoneKinds] and [phoneNotes] are the controller's (on Android concurrent ones).
 */
class GtaPhoneReads(
    /** Each phone cover's side as shown; it changes only after reads agree (GtaPhoneChat.vote). */
    val phoneKinds: MutableMap<Int, PhoneKind>,
    /** Phone covers that are notes: beside the phone they are drawn as faded, centred text ([GtaPhone.AREA_NOTE]). */
    val phoneNotes: MutableSet<Int>,
) {
    /** Message boxes (frame) of the last phone read, with whose each is (null: not told) and whether its place told it. */
    @Volatile var phoneSurfaces: List<Triple<CoverBox, Boolean?, Boolean>> = emptyList()
    /** Each phone cover's side as shown; it changes only after reads agree (GtaPhoneChat.vote). */
    /** Boxes (frame) of the notes ("New messages") in the last phone read. */
    @Volatile var phoneNoteBoxes: List<CoverBox> = emptyList()
    /** Phone covers that are notes: beside the phone they are drawn as faded, centred text ([GtaPhone.AREA_NOTE]). */
    /** Each kept phone block's box (frame) and colour (blue minus red) in the last read. */
    @Volatile var phoneBlockColours: List<Pair<CoverBox, Int>> = emptyList()
    /** Each kept phone block's box (frame) and its ground (0xRRGGBB) in the last read. */
    @Volatile var phoneGrounds: List<Pair<CoverBox, Int>> = emptyList()
    /** The bubbles' own colours, for the covers over them. */
    val colours = SteadyCoverColours()
    /** Reads in a row with nothing on a phone (street signs or a menu may be read there): it was put away. */
    @Volatile var emptyReads = 0
    /** The covers are drawn in the bubbles' own colours; false for the chat beside the phone. */
    @Volatile var ownColours = true
    /**
     * The phone's screen, left and right edge (frame), held steady across reads:
     * its width changes slowly, its middle follows the sway (CouchSubs holds the
     * phone's panel steady too; idea, no code). When it was last measured.
     */
    @Volatile var phoneSpan: FloatArray? = null
    @Volatile var phoneSpanAt = 0L
    /** The phone's text area in the frame and when it was last seen. */
    @Volatile var phoneScreen: CoverBox? = null
    @Volatile var phoneScreenAt = 0L
    /** The chat's one line height and the screen's right edge its covers keep to ([evenBubbles]); 0: none yet. */
    private var bubbleLine = 0f
    private var coverRight = 0f

    /**
     * The game writes a chat in one letter size, but each line's measured height goes with its letters (0.0192-0.0242
     * for one chat, GTA 6, 22 Dec log): every bubble takes the chat's middle one, kept while it hardly moves. A much
     * bigger or smaller text (a heading) keeps its own.
     */
    fun evenBubbles(bubbles: List<PhoneBubble>): List<PhoneBubble> {
        if (bubbles.isEmpty()) { bubbleLine = 0f; coverRight = 0f; return bubbles }
        val middle = bubbles.map { it.lineHeight }.sorted()[bubbles.size / 2]
        if (kotlin.math.abs(middle - bubbleLine) > bubbleLine * STEADY_LINE) bubbleLine = middle
        return bubbles.map { if (kotlin.math.abs(it.lineHeight - bubbleLine) <= bubbleLine * ONE_SIZE) it.copy(lineHeight = bubbleLine) else it }
    }

    /** [phoneScreen] with its right edge held while the phone only sways a little: long bubbles ended elsewhere with each read. */
    fun steadyScreen(): CoverBox? = phoneScreen?.let { screen ->
        if (kotlin.math.abs(screen.right - coverRight) > STEADY_EDGE) coverRight = screen.right
        screen.copy(right = coverRight)
    }

    /** When the phone was last read dimmed (a dark room, the night): its next dim bubble needs no company. */
    @Volatile var phoneDimAt = Long.MIN_VALUE / 2

    /**
     * The steady screen's edges, else the text read last, when seen within [PHONE_FOLLOW_MILLIS]: a read of only the
     * right-hand bubbles must not cut the next one through the left-hand ones ("ate. Hold back…", 30 Nov log).
     */
    fun seenScreen(now: Long): CoverBox? =
        phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }?.let { CoverBox(it[0], 0f, it[1], 1f) }
            ?: phoneScreen?.takeIf { now - phoneScreenAt <= PHONE_FOLLOW_MILLIS }

    /**
     * The GTA 6 phone's area keeps only text on the phone's screen: a flat light
     * panel with dark text ([GtaPhone.isPhoneText]) that also passes the HUD
     * rules (a light shirt or sign behind the phone is garbled, a sign or
     * unsettled). Each kept block's colour, the screen's steady edges and its
     * place are remembered for [phoneCoverUnits], [readPhone] and [withoutPhoneText].
     */
    fun phoneBlocks(
        regionIndex: Int,
        read: List<OcrTextBlock>,
        bitmap: OcrPixels,
        region: FloatArray,
        now: Long,
        memory: GameTranslationMemory?,
        settle: HudSettleTracker,
        logged: MutableSet<String>,
        log: OcrLog,
    ): List<OcrTextBlock> {
        if (bitmap.isRecycled) return emptyList()
        fun luma(x: Int, y: Int): Int {
            val pixel = bitmap.getPixel(x, y)
            return (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
        }
        fun boxesOf(block: OcrTextBlock) =
            block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
        // Each line's own corners (tilted with the phone), when the recognizer gives all four.
        fun quadsOf(block: OcrTextBlock) = block.lines.mapNotNull { line ->
            line.cornerPoints?.takeIf { it.size == 4 }?.let { points -> IntArray(8) { i -> if (i % 2 == 0) points[i / 2].x else points[i / 2].y } }
        }.takeIf { it.size == block.lines.size }
        // A block's look: the lit panel; the same panel dimmed (dark room, night); the selected reply (blue, white text).
        // [others]: lines kept out of the ring (the rest of the block, when one line is measured on its own).
        fun lookOf(lines: List<OcrLine>, others: List<OcrLine>): Pair<PanelLook?, PhoneInk?> {
            val block = OcrTextBlock("", null, lines)
            val quads = quadsOf(block)
            val otherQuads = quadsOf(OcrTextBlock("", null, others)) ?: emptyList()
            val otherBoxes = boxesOf(OcrTextBlock("", null, others))
            val ink = (if (quads != null) GtaPhone.measureQuads(bitmap.width, bitmap.height, quads, otherQuads) { x, y -> luma(x, y) } else null)
                ?: GtaPhone.measure(bitmap.width, bitmap.height, boxesOf(block), otherBoxes) { x, y -> luma(x, y) }
            val look = when {
                GtaPhone.isPhoneText(ink) -> PanelLook.LIT
                GtaPhone.isDimPhoneText(ink) -> PanelLook.DIM
                GtaPhone.isReplyOption(ink, quads?.let { q ->
                    GtaPhone.groundColorQuads(bitmap.width, bitmap.height, q) { x, y -> bitmap.getPixel(x, y) and 0xffffff }
                } ?: GtaPhone.groundColor(bitmap.width, bitmap.height, boxesOf(block)) { x, y -> bitmap.getPixel(x, y) and 0xffffff }) ->
                    PanelLook.OPTION
                else -> null
            }
            return look to ink
        }
        // The recognizer sometimes reads several bubbles as one block ("Dropped a little more into our / Smart move.
        // Gonna try match / Check In", iPad 14 Dec): measured whole, its ring runs over two bubbles and the blue reply
        // and it was dropped, so one line read alone ("savings.") was translated in its place. A block that fails as a
        // whole is measured line by line; each run of lines of one look becomes a block of its own.
        val blocks = ArrayList<OcrTextBlock>()
        val looks = ArrayList<Pair<PanelLook?, PhoneInk?>>()
        for (block in read) {
            val whole = lookOf(block.lines, emptyList())
            if (whole.first != null || block.lines.size < 2) {
                blocks.add(block)
                looks.add(whole)
                continue
            }
            val each = block.lines.map { line -> lookOf(listOf(line), block.lines.filter { it !== line }) }
            if (each.all { it.first == null }) {
                blocks.add(block)
                looks.add(whole)
                continue
            }
            var start = 0
            for (end in 1..block.lines.size) {
                if (end < block.lines.size && each[end].first == each[start].first) continue
                val lines = block.lines.subList(start, end)
                val boxes = lines.mapNotNull { it.boundingBox }
                val box = if (boxes.isEmpty()) null else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top },
                    boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
                blocks.add(OcrTextBlock(lines.joinToString("\n") { it.text }, box, lines))
                // A run of more than one line is measured again as a whole (its own ring), as any block is.
                looks.add(if (lines.size == 1) each[start] else lookOf(lines, block.lines.filter { line -> lines.none { it === line } })
                    .let { if (it.first == each[start].first) it else each[start] })
                start = end
            }
            if (log.enabled && logged.add("split|${canonicalTranslationKey(block.text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                log.info("GTA_PHONE_SPLIT area=${regionIndex + 1} lines=${block.lines.size} " +
                    "looks=${each.joinToString(",") { it.first?.name?.lowercase() ?: "-" }} text=${logText(block.text)}")
            }
        }
        val lit = looks.any { it.first == PanelLook.LIT }
        val dims = blocks.indices.filter { looks[it].first == PanelLook.DIM }
        // A dimmed screen is light at a lower level than a lit one (the chat's ground, a little under the bubbles').
        val dimGrounds = dims.mapNotNull { looks[it].second?.ground }.sorted()
        val dimLight = dimGrounds.getOrNull(dimGrounds.size / 2)?.let { minOf(GtaPhone.SPAN_LIGHT, it * DIM_SPAN_SHARE / 100) }
        // A dim block is the phone when the phone was read dim a moment ago, or when several of them stand on a
        // screen as wide as the phone's: a grey wall or sign is one block, or its grey runs far wider than a phone.
        val dimPhone = !lit && dims.isNotEmpty() && (
            (phoneScreen != null && now - phoneDimAt <= PHONE_FOLLOW_MILLIS) ||
                (dims.size >= MIN_DIM_BLOCKS && dimLight != null && GtaPhone.screenSpan(bitmap.width, bitmap.height,
                    dims.flatMap { boxesOf(blocks[it]) }, dimLight) { x, y -> luma(x, y) }
                    ?.let { (it[1] - it[0]).toFloat() / bitmap.width * region[2] }
                    ?.let { it in GtaPhone.SCREEN_WIDTH * SPAN_MIN_SHARE..GtaPhone.SCREEN_WIDTH * SPAN_MAX_SHARE } == true))
        // The reply option stands under the chat: only with the chat in the same read.
        val chatShown = lit || dimPhone
        val onPanel = blocks.filterIndexed { index, block ->
            val (look, ink) = looks[index]
            val keep = when (look) {
                PanelLook.LIT -> true
                PanelLook.DIM -> dimPhone
                PanelLook.OPTION -> chatShown
                null -> false
            }
            val text = block.lines.joinToString(" ") { it.text }
            val verdict = if (!keep) "not_phone" else when (look) { PanelLook.DIM -> "dim_panel"; PanelLook.OPTION -> "reply_option"; else -> "panel" }
            if (log.enabled && logged.add("$verdict|${canonicalTranslationKey(text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                log.info("GTA_PHONE area=${regionIndex + 1} verdict=$verdict " +
                    "ground=${ink?.ground ?: -1} spread=${ink?.spread ?: -1} dark=${ink?.dark ?: 0} " +
                    (if (look == PanelLook.OPTION) "light=${ink?.light ?: 0} " else "") + "text=${logText(text)}")
            }
            keep
        }
        val spanLight = if (dimPhone && dimLight != null) dimLight else GtaPhone.SPAN_LIGHT
        // The bottom-right notification card ("Burned Man / I sent you the cut…")
        // is also a light panel with dark text and pokes into this area. It is
        // read by the user's own notice area; here only the phone held up
        // counts (see GtaPhone.phoneText).
        val phoneText = GtaPhone.phoneText(onPanel.map { block ->
            block.boundingBox?.let { frameBox(it, bitmap.width, bitmap.height, region) }
        }, region)
        val onPhone = onPanel.filterIndexed { index, block ->
            val keep = phoneText[index]
            if (!keep && log.enabled && logged.add("notice|${canonicalTranslationKey(block.text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                log.info("GTA_PHONE area=${regionIndex + 1} verdict=not_on_phone text=${logText(block.text)}")
            }
            keep
        }
        // The phone sways in the hand, so its lines need no settling time once it is clearly the phone:
        // read a moment ago, or two bubbles at once. A single light sign with dark text still has to stay put.
        val open = (phoneScreen != null && now - phoneScreenAt <= PHONE_FOLLOW_MILLIS) || onPhone.size >= 2
        val kept = if (onPhone.isEmpty()) onPhone else hudEvidence(regionIndex, onPhone, bitmap, region, now, memory, settle, logged, log,
            phone = open)
        emptyReads = if (kept.isEmpty()) emptyReads + 1 else 0
        val frames = kept.mapNotNull { block ->
            val frame = block.boundingBox?.let { frameBox(it, bitmap.width, bitmap.height, region) } ?: return@mapNotNull null
            val ground = quadsOf(block)?.let { quads ->
                GtaPhone.groundColorQuads(bitmap.width, bitmap.height, quads) { x, y -> bitmap.getPixel(x, y) and 0xffffff }
            } ?: GtaPhone.groundColor(bitmap.width, bitmap.height, boxesOf(block)) { x, y -> bitmap.getPixel(x, y) and 0xffffff }
            Triple(frame, ground, block)
        }
        phoneGrounds = frames.mapNotNull { (frame, ground, _) -> ground?.let { frame to it } }
        phoneBlockColours = frames.mapNotNull { (frame, ground, _) -> ground?.let { frame to GtaPhone.blueness(it) } }
        // The screen's edges, measured on this read; a width far from the phone's (a photo, the gallery) is no measure.
        val span = if (bitmap.isRecycled) null else GtaPhone.screenSpan(bitmap.width, bitmap.height,
            kept.flatMap(::boxesOf), spanLight) { x, y -> luma(x, y) }
        val measuredSpan = span?.let { floatArrayOf(region[0] + it[0].toFloat() / bitmap.width * region[2],
            region[0] + it[1].toFloat() / bitmap.width * region[2]) }
            ?.takeIf { it[1] - it[0] in GtaPhone.SCREEN_WIDTH * SPAN_MIN_SHARE..GtaPhone.SCREEN_WIDTH * SPAN_MAX_SHARE }
        val previousSpan = phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }
        if (measuredSpan != null) {
            phoneSpan = if (previousSpan == null) measuredSpan else {
                val width = (previousSpan[1] - previousSpan[0]) * (1f - SPAN_WIDTH_WEIGHT) + (measuredSpan[1] - measuredSpan[0]) * SPAN_WIDTH_WEIGHT
                val centre = (measuredSpan[0] + measuredSpan[1]) / 2f
                floatArrayOf(centre - width / 2f, centre + width / 2f)
            }
            phoneSpanAt = now
        }
        frames.map { it.first }.reduceOrNull(CoverBox::union)?.let { phoneScreen = it; phoneScreenAt = now }
        if (dimPhone && frames.isNotEmpty()) phoneDimAt = now
        return kept
    }

    /**
     * The phone's kept blocks as messages ([GtaPhoneChat.messages]): one cover
     * per bubble or note ("New messages", "Messages"), a sender's name and the
     * chat's header left as the game shows them. Each message's side is
     * remembered for [emitPhoneCovers]: by its place, else by its colour next to
     * the bubbles whose place told theirs; notes are remembered as notes.
     */
    fun phoneCoverUnits(
        regionIndex: Int,
        blocks: List<OcrTextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        now: Long,
        logged: MutableSet<String>,
        log: OcrLog,
    ): List<CoverUnit> {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val lines = blocks.flatMap(::withoutPlateLines).mapNotNull { line ->
            val cover = coverLine(line, width, height, region) ?: return@mapNotNull null
            val corners = line.cornerPoints?.takeIf { it.size == 4 }?.let { points ->
                FloatArray(8) { i -> if (i % 2 == 0) region[0] + points[i / 2].x / w * region[2] else region[1] + points[i / 2].y / h * region[3] }
            }
            PhoneLine(cover.text, cover.box, corners)
        }
        val span = phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }
        val messages = GtaPhoneChat.messages(lines, span?.get(0), span?.get(1), region[0], region[0] + region[2])
        val colours = phoneBlockColours
        val blueness = messages.map { message ->
            colours.maxByOrNull { overlapShare(it.first, message.unit.box) }
                ?.takeIf { overlapShare(it.first, message.unit.box) >= 0.5f }?.second
        }
        val byColour = GtaPhoneChat.byColour(blueness, messages.map { it.outgoing })
        messages.forEachIndexed { index, message ->
            val side = when { message.note -> "note"; message.outgoing == true -> "right"; message.outgoing == false -> "left"
                byColour[index] == true -> "blue"; byColour[index] == false -> "cream"; else -> "-" }
            if (log.enabled && logged.add("side|$side|${canonicalTranslationKey(message.unit.text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                val box = message.unit.box
                log.info("GTA_PHONE_SIDE area=${regionIndex + 1} side=$side " +
                    "box=${formatFixed(box.left, 3)}-${formatFixed(box.right, 3)} " +
                    "screen=${formatFixed(span?.get(0) ?: -1f, 3)}-${formatFixed(span?.get(1) ?: -1f, 3)} text=${logText(message.unit.text)}")
            }
        }
        val shown = messages.withIndex().filter { (_, message) ->
            message.unit.text.count(Char::isLetter) >= 2 &&
                !isNonLinguisticOcr(message.unit.text) && !isMeasureOrTime(message.unit.text)
        }
        phoneSurfaces = shown.map { (index, message) ->
            Triple(message.unit.box, message.outgoing ?: byColour[index], message.outgoing != null)
        }
        phoneNoteBoxes = shown.filter { it.value.note }.map { it.value.unit.box }
        return shown.map { it.value.unit }
    }

    /**
     * The game writes every message in one ink; a short one's thin letters measure paler ("Couple mins!" on a dim phone), so
     * all take the darkest. A note ("New messages", blue) keeps its own.
     */
    fun withOneInk(colours: List<Pair<CoverBox, TextColours>>): List<Pair<CoverBox, TextColours>> {
        fun note(box: CoverBox) = phoneNoteBoxes.any { overlapShare(it, box) >= 0.5f }
        val ink = colours.filterNot { note(it.first) }.map { it.second.text }.minByOrNull(::colourLuma)
        return colours.map { (box, colour) ->
            val own = if (ink == null || note(box) || colourLuma(colour.text) >= colourLuma(colour.background)) colour.text else ink
            // Thin letters measure paler than the game writes them, and otherwise in every other read (#0e0c0a, then #827a77, 23 Dec
            // log): on a lit phone a message is written in the game's own dark ink.
            val pale = (colourLuma(colour.background) - colourLuma(own)).let { it in 0 until if (note(box)) NOTE_CONTRAST else INK_CONTRAST }
            box to if (pale && colourLuma(colour.background) >= WHITE_GROUND) TextColours(colour.background, DARK_INK)
                else if (own == colour.text) colour else TextColours(colour.background, own)
        }
    }

    /**
     * A bubble whose colours could not be measured (pale letters on a washed out phone): its ground as the phone's read
     * found it, and letters that can be read on it, not the app's own cream among the game's white ones.
     */
    fun groundLook(box: CoverBox): TextColours? =
        phoneGrounds.maxByOrNull { overlapShare(it.first, box) }?.takeIf { overlapShare(it.first, box) >= 0.5f }?.second
            ?.let { ground -> TextColours(ground, if (colourLuma(ground) >= LIGHT_GROUND) DARK_INK else 0xffffff) }

    /**
     * A reply to pick: white on blue, whatever [look] was measured. Its box holds a rim of the white phone, and was measured
     * as blue print on white; its cover stood white for seconds (23 Dec log).
     */
    fun replyLook(box: CoverBox, look: TextColours?): TextColours? {
        val option = phoneGrounds.firstOrNull { overlapShare(it.first, box) >= 0.5f && GtaPhone.isOptionGround(it.second) }?.second
            ?: return look
        return TextColours(look?.background?.takeIf(GtaPhone::isOptionGround) ?: option, 0xffffff)
    }

    /** Whether this read gives the shown phone covers other colours than they were drawn in. */
    fun phoneColoursChanged(items: List<CoverItem>, now: Long): Boolean = ownColours && colours.changed(items, now)

    /** This read's sides of the shown phone covers into [phoneKinds]; true when one of them changed sides. */
    fun votePhoneSides(items: List<CoverItem>): Boolean {
        val surfaces = phoneSurfaces
        val notes = phoneNoteBoxes
        var changed = false
        for (item in items) {
            // A cover read as a note this time is a note; one read as a bubble is not.
            if (notes.any { overlapShare(it, item.box) >= 0.5f }) phoneNotes.add(item.id)
            else if (surfaces.any { overlapShare(it.first, item.box) >= 0.5f }) phoneNotes.remove(item.id)
            val measured = surfaces.maxByOrNull { overlapShare(it.first, item.box) }
                ?.takeIf { overlapShare(it.first, item.box) >= 0.5f }
            val before = phoneKinds[item.id]
            val kind = GtaPhoneChat.vote(before, measured?.second, measured?.third ?: false) ?: continue
            phoneKinds[item.id] = kind
            if (before != null && before.outgoing != kind.outgoing) changed = true
        }
        val ids = items.mapTo(HashSet()) { it.id }
        phoneKinds.keys.retainAll(ids)
        phoneNotes.retainAll(ids)
        return changed
    }
}

/**
 * One OCR line for the cover mode. Scene text glued in front of a speaker
 * label ("YHO Lucia: …") is dropped from both the text and the box, so the
 * translation is not stretched over the bottle or sign next to the subtitle.
 */
fun coverLine(line: OcrLine, width: Int, height: Int, region: FloatArray): CoverLine? {
    val box = line.boundingBox ?: return null
    val elements = line.elements
    val drop = sceneWordsBeforeSpeaker(elements.map { it.text })
    val afterScene = elements.drop(drop)
    // A speedometer or counter read beside the line ("65 70 Drive to the office")
    // is no part of it: kept in the box it moved the cover left and right (30 Nov log).
    val words = if (afterScene.any { it.boundingBox == null }) null
        else strayNumberEdges(afterScene.map { it.text }, afterScene.map { frameBox(it.boundingBox!!, width, height, region) })
    val kept = if (words == null) afterScene else afterScene.subList(words.first, words.last + 1)
    val keptBoxes = kept.mapNotNull { it.boundingBox }
    if ((drop == 0 && kept.size == elements.size) || keptBoxes.size != kept.size || kept.isEmpty()) {
        return CoverLine(line.text, frameBox(box, width, height, region))
    }
    return CoverLine(
        kept.joinToString(" ") { it.text },
        keptBoxes.map { frameBox(it, width, height, region) }.reduce(CoverBox::union),
    )
}

fun coverWordLine(line: OcrLine, width: Int, height: Int, region: FloatArray): CoverWordLine? {
    val cover = coverLine(line, width, height, region) ?: return null
    val elements = line.elements
    val afterScene = elements.drop(sceneWordsBeforeSpeaker(elements.map { it.text }))
    val range = if (afterScene.any { it.boundingBox == null }) null
        else strayNumberEdges(afterScene.map { it.text }, afterScene.map { frameBox(it.boundingBox!!, width, height, region) })
    val kept = if (range == null) afterScene else afterScene.subList(range.first, range.last + 1)
    val words = if (kept.any { it.boundingBox == null }) emptyList()
        else kept.map { CoverWord(it.text, frameBox(it.boundingBox!!, width, height, region)) }
    return CoverWordLine(cover, words)
}

/** [units] with each one's line height from its lines' corners (the letters' height), never taller than before. */
fun withTrueLineHeights(
    units: List<CoverUnit>,
    blocks: List<OcrTextBlock>,
    width: Int,
    height: Int,
    region: FloatArray,
): List<CoverUnit> {
    val heights = blocks.flatMap { it.lines }.mapNotNull { line ->
        val box = line.boundingBox ?: return@mapNotNull null
        val points = line.cornerPoints?.takeIf { it.size == 4 } ?: return@mapNotNull null
        // Top left to bottom left, in frame heights (a frame is 16:9).
        val dx = (points[3].x - points[0].x).toFloat() / width.coerceAtLeast(1) * region[2] * FRAME_ASPECT
        val dy = (points[3].y - points[0].y).toFloat() / height.coerceAtLeast(1) * region[3]
        frameBox(box, width, height, region) to kotlin.math.hypot(dx, dy)
    }
    if (heights.isEmpty()) return units
    return units.map { unit ->
        val inside = heights.filter { (box, _) ->
            box.centerX in unit.box.left..unit.box.right && box.centerY in unit.box.top..unit.box.bottom
        }.map { it.second }.filter { it > 0f }.sorted()
        if (inside.isEmpty()) unit else unit.copy(lineHeight = minOf(unit.lineHeight, inside[inside.size / 2]))
    }
}

/** Shared area of [a] and [b] over the smaller of the two. */
fun overlapShare(a: CoverBox, b: CoverBox): Float {
    val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    if (width <= 0f || height <= 0f) return 0f
    val smaller = minOf(a.width * a.height, b.width * b.height)
    return if (smaller <= 0f) 0f else width * height / smaller
}

/** How a block of the phone's area looks ([GtaPhoneReads.phoneBlocks]). */
private enum class PanelLook { LIT, DIM, OPTION }

/** Letters on a white phone closer to it than this (luma) are hard to read; a note's are faded by intention. */
private const val INK_CONTRAST = 170
private const val NOTE_CONTRAST = 50
private const val WHITE_GROUND = 235
private const val LIGHT_GROUND = 128
private const val DARK_INK = GtaPhone.BUBBLE_TEXT and 0xffffff

internal fun colourLuma(colour: Int) =
    (((colour shr 16) and 0xff) * 299 + ((colour shr 8) and 0xff) * 587 + (colour and 0xff) * 114) / 1000

/** The chat's letter size is kept while the middle line height moves less than this share. */
private const val STEADY_LINE = 0.12f
/** Line heights this near the chat's are the same letters measured. */
private const val ONE_SIZE = 0.3f
/** The screen's right edge is kept while it moves less than this (frame width). */
private const val STEADY_EDGE = 0.01f

/** Dim panel blocks in one read that show the phone without a recent sighting. */
private const val MIN_DIM_BLOCKS = 2
/** A dimmed screen's chat counts as light from this share (percent) of its bubbles' ground. */
private const val DIM_SPAN_SHARE = 80

/** Frame width / height (Remote Play is 16:9). */
private const val FRAME_ASPECT = 16f / 9f
/** The phone's cut-out follows where it was read this recently. */
const val PHONE_FOLLOW_MILLIS = 1_500L
/** A measured screen width outside these shares of the phone's is no measure. */
private const val SPAN_MIN_SHARE = 0.75f
private const val SPAN_MAX_SHARE = 1.3f
/** How much one read moves the steady screen's width. */
private const val SPAN_WIDTH_WEIGHT = 0.3f
