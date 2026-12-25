package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * One look for labels that belong together: a menu's list, a tab bar, the buttons at the corner of the map. Each cover
 * took its size from its own OCR box and shrank on its own, so "2B GÖRÜNÜM" stood at half the size of "HEDEF BELİRLE"
 * right below it (GTA 6's map, Dec 2026). Here a column's or a row's labels get one height, and with it one font size on
 * every receiver; over an uneven picture (the map) a column of button labels also ends at one edge and gets one letter
 * colour, each box as wide as its own text and in the colour that lies behind it.
 */
object ScreenLabelGroups {
    /** Boxes, texts and colours as they are sent. [words]: every word read on the screen, never covered by a wider box. */
    fun evened(read: List<CoverItem>, measured: Map<Int, TextColours>, words: List<CoverBox>):
        Pair<List<CoverItem>, Map<Int, TextColours>> {
        val items = evenParagraphs(raised(centredTogether(endingTogether(read))))
        // Nor does the free room beside such a label reach past that edge: the letters seen there are the button's.
        val cut = items.filterIndexed { index, item -> item.box.right < read[index].box.right }.associateBy { it.id }
        val colours = if (cut.isEmpty()) measured else measured.mapValues { (id, look) ->
            val right = cut[id]?.box?.right ?: return@mapValues look
            look.copy().also {
                it.light = look.light
                it.place = look.place
                it.free = look.free?.run { copy(right = min(this.right, right), lettersRight = min(lettersRight, right)) }
            }
        }
        val groups = groupsOf(items)
        if (groups.isEmpty()) return finished(ScreenLabelRoom.widened(items, colours), items) to colours
        val grouped = groups.flatMapTo(HashSet()) { group -> group.map { it.id } }
        fun sized(height: (List<CoverItem>) -> Float): List<CoverItem> {
            val heights = HashMap<Int, Float>()
            // Never so low that a label's English shows above and below its cover.
            for (group in groups) height(group).let { h -> group.forEach { heights[it.id] = max(h, it.box.height * LOWEST_SHARE) } }
            return items.map { item -> heights[item.id]?.let { item.copy(box = item.box.withHeight(it)) } ?: item }
        }
        val full = groups.associateWith(::commonHeight)
        val wide = ScreenLabelRoom.widened(sized { full.getValue(it) }, colours, grouped).associateBy { it.id }
        // Where one of them has a little too little room, all of them are written smaller rather than that one alone. One
        // with far too little ("Off" between its arrows) shrinks by itself: it must not make the whole list small.
        val heights = full.mapValues { (group, height) ->
            group.map { item -> fittingHeight(wide.getValue(item.id)) }.filter { it >= height * LOWEST_SHARE }
                .minOrNull()?.let { min(it, height) } ?: height
        }
        val placed = ScreenLabelRoom.widened(sized { heights.getValue(it) }, colours, grouped).associateByTo(HashMap()) { it.id }
        val looks = HashMap(colours)
        for (group in groups) {
            val column = legendColumn(group) ?: continue
            asLegend(column.map { placed.getValue(it.id) }, column, items, colours, words)?.forEach { (item, look) ->
                placed[item.id] = item
                looks[item.id] = look
            }
        }
        return finished(items.map { placed.getValue(it.id) }, items) to looks
    }

    /** [placed] ([items] before they were widened) with left-aligned labels at their left edge, without an "OK" that has no room. */
    private fun finished(placed: List<CoverItem>, items: List<CoverItem>): List<CoverItem> {
        val labels = items.filter(::isLabel)
        val lines = items.map { min(it.lineHeight, it.box.height) }.sorted()
        return placed.mapIndexedNotNull { index, item ->
            if (!isLabel(item)) return@mapIndexedNotNull item
            val font = min(item.box.height * ScreenLabelRoom.FONT_SHARE, ScreenLabelRoom.MAX_FONT_SHARE) * FRAME_HEIGHT_TO_WIDTH
            val room = item.box.width / font
            // Everyone reads "OK": better the game's own than a translation at half its size between two buttons.
            if (item.commandKey() == "ok" && room * FIT_WIDTH < ScreenLabelRoom.textWidth(item.text) * OK_SHARE)
                return@mapIndexedNotNull null
            if (item.text.startsWith(NO_BREAK_SPACE) || !startsLeft(items[index], labels, lines[lines.size / 2], items)) item
            else item.copy(text = startingLeft(item.text, room))
        }
    }

    /**
     * Paragraphs of one text, one under the other at one left edge, in one size: OCR's lines without a "g" or a "p" are
     * lower, and a prayer's two parts came out at 20 and 17 px (Mafia: The Old Country). The largest one all have room for.
     */
    private fun evenParagraphs(items: List<CoverItem>): List<CoverItem> {
        val texts = items.filter { !isLabel(it) && it.icons.isEmpty() }.sortedBy { it.box.top }
        if (texts.size < 2) return items
        val lines = HashMap<Int, Float>()
        var part = ArrayList<CoverItem>()
        fun close() {
            if (part.size > 1) {
                val low = part.minOf { it.lineHeight }
                var line = part.maxOf { it.lineHeight }
                while (line > low && part.any { !hasRoom(it, line) }) line = max(low, line * 0.97f)
                part.forEach { lines[it.id] = line }
            }
            part = ArrayList()
        }
        for (first in texts) {
            if (first.id in lines) continue
            part += first
            for (next in texts) {
                val last = part.last()
                val high = max(last.lineHeight, next.lineHeight)
                if (next.box.top >= last.box.bottom && next.box.top - last.box.bottom <= high * PARAGRAPH_GAP_LINES &&
                    abs(next.box.left - last.box.left) <= high * FRAME_HEIGHT_TO_WIDTH * LEFT_EDGE_LINES &&
                    high <= min(last.lineHeight, next.lineHeight) * SAME_PARAGRAPH) part += next
            }
            close()
        }
        return items.map { item -> lines[item.id]?.let { item.copy(lineHeight = it) } ?: item }
    }

    /** Whether [item]'s wrapped translation fits its box at the size of a line [line] high (a share of the frame). */
    private fun hasRoom(item: CoverItem, line: Float): Boolean {
        val font = min(line * ScreenLabelRoom.FONT_SHARE, ScreenLabelRoom.MAX_FONT_SHARE)
        val rows = ceil(ScreenLabelRoom.textWidth(item.text) * font * FRAME_HEIGHT_TO_WIDTH / (item.box.width * WRAPPED_SHARE))
        return rows * font * WRAPPED_LINE <= item.box.height
    }

    private fun isLabel(item: CoverItem) = item.box.height < item.lineHeight * MAX_LABEL_LINES && item.icons.isEmpty()

    /** Whether [item]'s English starts at an edge: others below or above it do, or it is a sentence or a heading at the left. */
    private fun startsLeft(item: CoverItem, labels: List<CoverItem>, line: Float, all: List<CoverItem>): Boolean {
        val slack = item.box.height * FRAME_HEIGHT_TO_WIDTH * LEFT_EDGE_LINES
        val others = labels.filter { it.id != item.id && abs(it.box.centerY - item.box.centerY) > item.box.height * 0.5f }
        val left = others.count { abs(it.box.left - item.box.left) <= slack }
        val middle = others.count { abs(it.box.centerX - item.box.centerX) <= slack }
        val right = others.count { abs(it.box.right - item.box.right) <= slack }
        if (left > 0) return left > middle && left >= right
        // A card's title over its text ("COLLECT YOUR PEEWEES REWARDS", GTA 6's map).
        if (all.any { it.box.height >= it.lineHeight * MAX_LABEL_LINES && abs(it.box.left - item.box.left) <= slack &&
                it.box.top - item.box.bottom in 0f..item.box.height * TITLE_GAP_LINES }) return true
        // No centred text starts at the screen's very edge ("EXPLORATION", GTA 6).
        if (middle == 0 && item.box.left <= SCREEN_EDGE) return true
        return middle == 0 && right == 0 && item.box.centerX < LEFT_PART &&
            ((item.source ?: item.text).trim().count { it == ' ' } >= SENTENCE_SPACES || item.box.height >= line * HEADING_SIZE)
    }

    /**
     * A label of a centred column whose box OCR started late or ended early ("Main Hall" without its "M" over the
     * highlight, Sekiro): as wide on both sides of the column's middle.
     */
    private fun centredTogether(items: List<CoverItem>): List<CoverItem> {
        val labels = items.filter(::isLabel)
        return items.map { item ->
            if (item !in labels) return@map item
            val line = item.box.height * FRAME_HEIGHT_TO_WIDTH
            val column = labels.filter { it.id != item.id && abs(it.box.centerY - item.box.centerY) > item.box.height &&
                abs(it.box.centerY - item.box.centerY) <= item.box.height * COLUMN_LINES &&
                abs(it.box.centerX - item.box.centerX) <= line * OFF_MIDDLE_LINES &&
                max(it.box.height, item.box.height) <= min(it.box.height, item.box.height) * SAME_SIZE }
            if (column.size < 3 || column.count { abs(it.box.left - item.box.left) <= line * LEFT_EDGE_LINES } * 2 >= column.size)
                return@map item
            val middle = column.map { it.box.centerX }.sorted()[column.size / 2]
            if (column.count { abs(it.box.centerX - middle) <= line * SAME_MIDDLE_LINES } < 3 ||
                abs(item.box.centerX - middle) <= line * SAME_MIDDLE_LINES) return@map item
            val half = max(middle - item.box.left, item.box.right - middle)
            item.copy(box = item.box.copy(left = max(0f, middle - half), right = min(1f, middle + half)))
        }
    }

    /**
     * OCR's box of a word without a "g" or a "p" ends at the letters' feet and is lower than the page's other lines of the
     * same font ("Roundtable Hold", "Price"): as high as they are.
     */
    private fun raised(items: List<CoverItem>): List<CoverItem> {
        val lines = items.map { it.lineHeight }.sorted()
        if (lines.size < MIN_PAGE_LINES) return items
        val usual = lines[lines.size / 2]
        return items.map { item ->
            // Capitals never have feet: a box of theirs says nothing about it.
            // But small ones end at their own top and bottom, and the text written into that came out a third smaller
            // (Far Cry 5's tutorials at 15 px).
            if (isLabel(item) && item.box.height < SMALL_CAPITALS && item.source?.let { text ->
                    text.none(Char::isLowerCase) && text.count(Char::isUpperCase) >= 3 } == true) {
                val high = min(item.box.height * CAPITALS_BOX, SMALL_CAPITALS)
                return@map item.copy(box = item.box.withHeight(high), lineHeight = max(item.lineHeight, high))
            }
            if (isLabel(item) && item.source?.let { text -> text.any(Char::isLowerCase) && text.none { it in BELOW_LINE } } == true &&
                item.box.height < usual && item.box.height >= usual * WITHOUT_FEET)
                item.copy(box = item.box.withHeight(usual), lineHeight = max(item.lineHeight, usual)) else item
        }
    }

    /**
     * A button label whose box reaches past the edge at which the labels above and below it end covers its own button, or
     * the map's writing OCR read along with it ("RECENTERLic"): it ends where they do.
     */
    private fun endingTogether(items: List<CoverItem>): List<CoverItem> {
        val commands = items.filter { item -> item.commandKey()?.let { isMapCommand(it) || it == "exit" } == true }
        if (commands.size < 3) return items
        val rights = commands.map { it.box.right }.sorted()
        val edge = rights[(rights.size - 1) / 2]
        val height = commands.map { it.box.height }.sorted()[(commands.size - 1) / 2]
        val slack = height * FRAME_HEIGHT_TO_WIDTH * EDGE_LINES
        if (commands.count { abs(it.box.right - edge) <= slack } < 2) return items
        val over = commands.filterTo(HashSet()) {
            it.box.right > edge + slack && it.box.right < edge + height * FRAME_HEIGHT_TO_WIDTH * GLUED_LINES && it.box.left < edge - slack }
        return items.map { if (it in over) it.copy(box = it.box.copy(right = edge).withHeight(min(it.box.height, height))) else it }
    }

    /**
     * The height most of [group] has at its taller end: OCR's box is lower for a word without a "g" or a "Ç", so the
     * middle one is too small, but a heading in the group is larger than the rest. No row reaches into the next one.
     */
    private fun commonHeight(group: List<CoverItem>): Float {
        val heights = group.map { it.box.height }.sorted()
        val height = heights[(heights.size - 1) * 3 / 4 + if (heights.size <= 4 && heights.size > 1) 1 else 0]
        val rows = group.map { it.box.centerY }.sorted()
        val pitch = rows.zipWithNext { a, b -> b - a }.filter { it > height * ROW_LINES }.minOrNull() ?: return height
        return max(heights[heights.size / 2], min(height, pitch * PITCH_SHARE))
    }

    /** One-line labels next to each other in a column (one edge or the middle shared) or on one row, two or more. */
    private fun groupsOf(items: List<CoverItem>): List<List<CoverItem>> {
        val labels = items.filter { it.box.height < it.lineHeight * MAX_LABEL_LINES &&
            it.text.count { c -> c == ' ' } < MAX_LABEL_WORDS && it.icons.isEmpty() }
        val parent = IntArray(labels.size) { it }
        fun root(index: Int): Int { var i = index; while (parent[i] != i) i = parent[i]; return i }
        for (a in labels.indices) for (b in a + 1 until labels.size)
            if (belongTogether(labels[a].box, labels[b].box)) parent[root(b)] = root(a)
        return labels.indices.groupBy(::root).values.mapNotNull { members ->
            val middle = members.map { labels[it].box.height }.sorted()[members.size / 2]
            // A heading reached through a row of another size is no part of the list.
            members.map { labels[it] }.filter { it.box.height <= middle * SAME_SIZE && middle <= it.box.height * SAME_SIZE }
                .takeIf { it.size >= 2 }
        }
    }

    private fun belongTogether(a: CoverBox, b: CoverBox): Boolean {
        val high = max(a.height, b.height)
        if (high > min(a.height, b.height) * LINK_SIZE) return false
        val apart = abs(a.centerY - b.centerY)
        if (apart <= high * ROW_LINES) return true
        val slack = high * FRAME_HEIGHT_TO_WIDTH * EDGE_LINES
        return apart <= high * PITCH_LINES && sharedEdge(a, b, slack)
    }

    private fun sharedEdge(a: CoverBox, b: CoverBox, slack: Float) =
        abs(a.left - b.left) <= slack || abs(a.right - b.right) <= slack || abs(a.centerX - b.centerX) <= slack

    /** The tallest box in which [item]'s translation is not shrunk to the box's width (receivers allow 1.05 of it). */
    private fun fittingHeight(item: CoverItem): Float =
        item.box.width * FIT_WIDTH / (ScreenLabelRoom.textWidth(item.text) * FRAME_HEIGHT_TO_WIDTH) / ScreenLabelRoom.FONT_SHARE

    /** The part of [group] that is a column of button labels ending at one right edge, their buttons right of it. */
    private fun legendColumn(group: List<CoverItem>): List<CoverItem>? {
        val commands = group.filter { item -> item.commandKey() != null }
        if (commands.size < 2) return null
        val right = commands.map { it.box.right }.sorted()[commands.size / 2]
        // At the left it is a settings list whose names happen to end together ("SENSITIVITY" over "Look Sensitivity", Far Cry 6).
        if (right < LEGEND_SIDE) return null
        val column = commands.filter { abs(it.box.right - right) <= it.box.height * FRAME_HEIGHT_TO_WIDTH * LEGEND_EDGE_LINES }
            .sortedBy { it.box.top }
        // One above the other, and the right edge is what they share: a list's rows share the left one.
        if (column.size < 2 || column.zipWithNext().any { (a, b) -> b.box.centerY - a.box.centerY < a.box.height }) return null
        val lefts = column.map { it.box.left }
        return column.takeIf { lefts.max() - lefts.min() > column[0].box.height * FRAME_HEIGHT_TO_WIDTH }
    }

    /**
     * [placed] ([column] before it was widened) as boxes of one height, each in the colour behind it, their texts in one
     * colour and ending at the right edge. Where the picture behind them is even each keeps its own colours, which cannot be seen there;
     * null for two of them alone.
     */
    private fun asLegend(placed: List<CoverItem>, column: List<CoverItem>, items: List<CoverItem>,
        colours: Map<Int, TextColours>, words: List<CoverBox>): List<Pair<CoverItem, TextColours>>? {
        val measured = column.map { colours[it.id] }
        val grounds = measured.mapNotNull { it?.background }
        val even = grounds.size == column.size && grounds.all { a -> grounds.all { b -> near(a, b) } } &&
            measured.all { it != null && luma(it.text) > luma(it.background) }
        // Two labels may end together by chance, their buttons at their left ("Toggle Data" over "Back", FF7 Remake).
        if (even && column.size < 3) return null
        val height = placed[0].box.height
        val right = column.map { it.box.right }.sorted()[column.size / 2]
        val font = min(height * ScreenLabelRoom.FONT_SHARE, ScreenLabelRoom.MAX_FONT_SHARE) * FRAME_HEIGHT_TO_WIDTH
        // Each box is as wide as its own text needs, and at least its English: a short label ("EXIT") gets no long empty
        // box. Nothing else that was read is covered, nor another cover.
        val ids = column.mapTo(HashSet()) { it.id }
        val others = words + items.filter { it.id !in ids }.map { it.box }
        val lefts = placed.mapIndexed { index, item ->
            // OCR's box often starts past the edge of the first letter; on an even ground the letters' own edge is known.
            val english = measured[index]?.free?.takeIf { even }?.let { min(it.lettersLeftOf(column[index]), column[index].box.left) }
                ?: (column[index].box.left - height * FRAME_HEIGHT_TO_WIDTH * FIRST_LETTER_LINES)
            val needed = ScreenLabelRoom.textWidth(item.text) * font * TEXT_SLACK
            // Roads read as large letters ("De") are nothing to spare.
            val taken = others.filter { other -> other.height <= item.box.height * 2 && other.left < english - height * FRAME_HEIGHT_TO_WIDTH * 0.5f &&
                other.right <= english + height * FRAME_HEIGHT_TO_WIDTH * 0.5f &&
                min(item.box.bottom, other.bottom) > max(item.box.top, other.top) }.maxOfOrNull { it.right } ?: 0f
            min(english, max(right - needed, taken))
        }
        // What lies behind each label: measured round its English, or round the nearest one's where that was too uneven.
        fun ending(index: Int): CoverItem {
            val box = placed[index].box.copy(left = lefts[index], right = right)
            return placed[index].copy(box = box, text = endingRight(placed[index].text, box.width / font))
        }
        if (even) return column.indices.map { ending(it) to measured[it]!! }
        val behind = column.indices.map { index ->
            measured.indices.filter { measured[it] != null }.minByOrNull { abs(it - index) }?.let { measured[it]!!.background }
        }
        if (behind.any { it == null }) return null
        // The game's letters are light with a dark outline (measured as dark letters over a light map): light where all of
        // the grounds let them be read without that outline, else all of them dark. A disabled button's are fainter.
        val lights = measured.map { it?.light }
        val brightest = lights.filterNotNull().maxByOrNull(::luma) ?: LIGHT_LETTERS
        val light = if (luma(brightest) >= MIN_LIGHT) brightest else LIGHT_LETTERS
        val letters = if (behind.all { luma(light) - luma(it!!) >= READABLE_CONTRAST }) light else DARK_LETTERS
        return column.indices.map { index ->
            val ground = behind[index]!!
            val disabled = lights[index]?.let { luma(it) < luma(brightest) - DISABLED_DARKER } == true
            ending(index) to
                TextColours(ground, if (disabled) mixed(letters, ground, DISABLED_SHARE) else letters)
        }
    }

    private fun mixed(a: Int, b: Int, share: Float): Int {
        fun channel(shift: Int) = (((a shr shift) and 0xff) * share + ((b shr shift) and 0xff) * (1 - share)).toInt() shl shift
        return channel(16) or channel(8) or channel(0)
    }

    /**
     * Receivers centre a label in its box: spaces that do not break in front of [text] move it to the right end of a box
     * [width] font sizes wide. Right-to-left text stays centred (its first characters stand on the right).
     */
    fun endingRight(text: String, width: Float): String {
        if (text.any { it.code in RIGHT_TO_LEFT }) return text
        val spaces = ((width - ScreenLabelRoom.textWidth(text)) / SPACE_WIDTH).toInt()
        return if (spaces <= 0) text else NO_BREAK_SPACE.toString().repeat(min(spaces, MAX_SPACES)) + text
    }

    /** The same for a text that starts at the left end of its box. */
    fun startingLeft(text: String, width: Float): String {
        if (text.any { it.code in RIGHT_TO_LEFT }) return text
        val spaces = ((width - ScreenLabelRoom.textWidth(text) * TEXT_SLACK) / SPACE_WIDTH).toInt()
        return if (spaces <= 0) text else text + NO_BREAK_SPACE.toString().repeat(min(spaces, MAX_SPACES))
    }

    private fun CoverBox.withHeight(height: Float): CoverBox {
        val top = (centerY - height / 2).coerceIn(0f, max(0f, 1f - height))
        return copy(top = top, bottom = top + height)
    }

    private fun near(a: Int, b: Int) = (0..16 step 8).all { abs(((a shr it) and 0xff) - ((b shr it) and 0xff)) <= SAME_GROUND }

    private fun luma(color: Int) =
        (((color shr 16) and 0xff) * 299 + ((color shr 8) and 0xff) * 587 + (color and 0xff) * 114) / 1000

    private const val FRAME_HEIGHT_TO_WIDTH = 9f / 16f
    private const val MAX_LABEL_LINES = 1.6f
    /** A longer text is a sentence, no label. */
    private const val MAX_LABEL_WORDS = 7
    /** OCR's boxes of one font differ this much ("Off" and "[Mounted / Vehicle]"). */
    private const val LINK_SIZE = 1.8f
    /** Paragraphs of one text: this far apart and this different in size at most. */
    private const val PARAGRAPH_GAP_LINES = 2.5f
    private const val SAME_PARAGRAPH = 1.3f
    /** A wrapped line fills this much of the width; its height in font sizes. */
    private const val WRAPPED_SHARE = 0.88f
    private const val WRAPPED_LINE = 1.2f
    private const val SAME_SIZE = 1.5f
    /** Two labels on one row, their middles this many line heights apart at most… */
    private const val ROW_LINES = 0.4f
    /** …and two neighbours in a column. */
    private const val PITCH_LINES = 5.5f
    private const val EDGE_LINES = 0.6f
    /** Labels starting this near each other stand at one left edge. */
    private const val LEFT_EDGE_LINES = 0.4f
    /** Alone in its column, a text in the frame's left part starts at the left when it has this many spaces… */
    private const val LEFT_PART = 0.4f
    private const val SENTENCE_SPACES = 3
    /** …or is this much larger than the page's lines. */
    private const val HEADING_SIZE = 1.25f
    private const val TITLE_GAP_LINES = 2f
    private const val SCREEN_EDGE = 0.05f
    /** A centred column: this far up and down, middles this near each other, a cut one this far off at most. */
    private const val COLUMN_LINES = 14f
    private const val SAME_MIDDLE_LINES = 0.2f
    private const val OFF_MIDDLE_LINES = 0.8f
    private const val MIN_PAGE_LINES = 4
    private const val BELOW_LINE = "gjpqyQ,;"
    /** Letters without feet are this share of their line's height at least. */
    private const val WITHOUT_FEET = 0.7f
    /** An "OK" is translated from this share of its size on. */
    private const val OK_SHARE = 0.75f
    private const val LEGEND_EDGE_LINES = 1f
    private const val LEGEND_SIDE = 0.5f
    /** Small capitals (shares of the frame's height): up to this high, this much taller. */
    private const val SMALL_CAPITALS = 0.0185f
    private const val CAPITALS_BOX = 1.25f
    private const val FIRST_LETTER_LINES = 0.35f
    /** A button and its surroundings read along with a label reach this many line heights past it. */
    private const val GLUED_LINES = 4f
    /** A row's cover fills this much of the way to the next row at most. */
    private const val PITCH_SHARE = 0.9f
    /** Receivers draw a cover a little taller than its box: this share of it still hides the English. */
    private const val LOWEST_SHARE = 0.88f
    private const val FIT_WIDTH = 1.05f
    /** Two grounds this near in every channel are one panel. */
    private const val SAME_GROUND = 24
    private const val LIGHT_LETTERS = 0xF2F2F2
    private const val DARK_LETTERS = 0x0E1014
    /** The lightest points of a label are its letters from here on (brightness)… */
    private const val MIN_LIGHT = 170
    /** …and can be read on a ground this much darker. */
    private const val READABLE_CONTRAST = 75
    /** A disabled button's letters: this much of the others' colour, the rest its ground. */
    private const val DISABLED_SHARE = 0.6f
    /** [ScreenLabelRoom.textWidth] is an estimate: a little more, so that no text shrinks alone. */
    private const val TEXT_SLACK = 1.05f
    private const val DISABLED_DARKER = 40
    private val RIGHT_TO_LEFT = 0x0590..0x08FF
    private const val NO_BREAK_SPACE = '\u00A0'
    /** The widest space of the receivers' fonts (Roboto 0.25, Arial 0.28): a box is never made wider by them. */
    private const val SPACE_WIDTH = 0.28f
    private const val MAX_SPACES = 60
}
