package com.abrebostudio.consolegametranslator

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * One line read on the phone: its text, its upright box (frame shares) and,
 * when the recognizer gives them, its four corners (x0, y0 … x3, y3, frame
 * shares, clockwise from the top left; tilted with the phone).
 */
class PhoneLine(val text: String, val box: CoverBox, val corners: FloatArray? = null)

/**
 * One message on the phone's screen. [outgoing]: the player's (true), the other
 * side's (false) or not told (null); [sure] when its place on the screen told
 * it; [note] for the screen's own labels ("New messages", a centred title).
 */
data class PhoneMessage(val unit: CoverUnit, val outgoing: Boolean?, val sure: Boolean, val note: Boolean)

/** A bubble's side as shown: [against] counts sure reads of the other side in a row. */
data class PhoneKind(val outgoing: Boolean, val sure: Boolean, val against: Int = 0)

/**
 * The phone's lines as messages, each with its side.
 *
 * Ideas from CouchSubs (AGPL; no code taken): the screen's place is held
 * steady across reads, a chat's header and notes are no bubbles, a sender's
 * name stays as the game shows it. Ours: the sides come from how the bubbles
 * line up with each other (the other side's start at one left edge, the
 * player's end at one right edge) in the phone's own upright space (a tilted
 * phone is turned back first), the screen's edges only break ties; and a side
 * once told changes only after [FLIP_READS] reads that agree (29–30 Nov logs:
 * the same bubble flipped sides between reads).
 */
object GtaPhoneChat {
    fun messages(
        lines: List<PhoneLine>,
        screenLeft: Float?,
        screenRight: Float?,
        cutLeft: Float,
        cutRight: Float,
    ): List<PhoneMessage> {
        val rows = lines.filter { it.text.isNotBlank() && it.box.height > 0f }
        if (rows.isEmpty()) return emptyList()
        // The phone's own upright space: every point turned back by the lines' tilt.
        val angle = tilt(rows)
        val pivotX = rows.map { it.box.centerX }.average().toFloat()
        val pivotY = rows.map { it.box.centerY }.average().toFloat()
        fun turn(x: Float, y: Float): Pair<Float, Float> {
            if (angle == 0.0) return x to y
            val dx = (x - pivotX) * ASPECT_X
            val dy = (y - pivotY) * ASPECT_Y
            val c = cos(angle)
            val s = sin(angle)
            return (pivotX + ((dx * c + dy * s) / ASPECT_X).toFloat()) to (pivotY + ((-dx * s + dy * c) / ASPECT_Y).toFloat())
        }
        val pieces = rows.map { line ->
            val points = line.corners?.takeIf { it.size == 8 } ?: with(line.box) {
                floatArrayOf(left, top, right, top, right, bottom, left, bottom)
            }
            val turned = (0 until 4).map { i -> turn(points[i * 2], points[i * 2 + 1]) }
            Placed(line, CoverBox(turned.minOf { it.first }, turned.minOf { it.second },
                turned.maxOf { it.first }, turned.maxOf { it.second }))
        }
        val span = if (screenLeft != null && screenRight != null && screenRight > screenLeft)
            turn(screenLeft, pivotY).first to turn(screenRight, pivotY).first else null
        val screenWidth = span?.let { it.second - it.first } ?: GtaPhone.SCREEN_WIDTH
        val tolerance = ALIGN_TOLERANCE * screenWidth
        val upright = wholeRows(pieces)

        // Lines into bubbles: a line joins the bubble it starts directly under, at the same left edge.
        val groups = ArrayList<MutableList<Placed>>()
        for (line in upright.sortedWith(compareBy<Placed> { it.space.top }.thenBy { it.space.left })) {
            val height = line.space.height
            val group = groups.lastOrNull { group ->
                val last = group.last().space
                val gap = line.space.top - last.bottom
                abs(line.space.left - group.first().space.left) < tolerance &&
                    gap < JOIN_GAP_LINES * maxOf(height, last.height) && gap > -0.5f * last.height
            }
            if (group != null) group.add(line) else groups.add(mutableListOf(line))
        }

        // A sender's name over a list row's message ("Burned Man" / "Yeah, we're good.") stays as the game shows it.
        val bubbles = groups.map { group ->
            val named = group.size >= 2 && isContactName(group.first().line.text)
            Bubble(if (named) group.drop(1) else group, named)
        }.filter { bubble ->
            // A bubble the cut-out runs through is only part of a message ("ate. Hold back a little.").
            bubble.box.left > cutLeft + CUT_EDGE && bubble.box.right < cutRight - CUT_EDGE
        }

        val column = if (bubbles.isEmpty()) null else
            bubbles.minOf { it.space.left } to bubbles.maxOf { it.space.right }
        // The screen's edges: measured, else the bubbles' own column when it is wide enough.
        val edges = span ?: column?.takeIf { it.second - it.first >= COLUMN_SHARE * GtaPhone.SCREEN_WIDTH }
        fun centred(box: CoverBox): Boolean {
            val (left, right) = edges ?: return false
            val width = right - left
            return (box.left - left) / width > NOTE_MARGIN && (right - box.right) / width > NOTE_MARGIN &&
                abs(box.centerX - (left + right) / 2f) < NOTE_CENTRE * width
        }
        // A centred line keeps to neither of the bubbles' edges ("New message" between the bubbles).
        val tolerance0 = tolerance
        fun offEdges(box: CoverBox) = column == null ||
            (box.left - column.first > tolerance0 && column.second - box.right > tolerance0)
        // A centred sentence is no note: it is a reply the player can pick under the chat ("Thanks for the heads
        // up."; CouchSubs reads them the same way, idea only). Only a short label stays a note.
        val replies = HashSet<Bubble>()
        val labelled = bubbles.map { bubble ->
            val single = bubble.lines.size == 1 && !bubble.named
            val middle = !bubble.named && centred(bubble.space) && offEdges(bubble.space)
            val note = noteKey(bubble.text) in NOTE_WORDS || (single && middle && isNoteLabel(bubble.text))
            if (!note && middle) replies.add(bubble)
            bubble to note
        }
        val kept = labelled.filterIndexed { index, (bubble, note) ->
            if (bubble.lines.size != 1 || bubble.named || !isContactName(bubble.text)) return@filterIndexed true
            // A name alone: the chat's header (centred) or a list row's sender, its message right below it.
            if (note) return@filterIndexed false
            val next = labelled.drop(index + 1).map { it.first }.firstOrNull { it.space.top >= bubble.space.bottom - 0.5f * bubble.lineHeight }
            !(next != null && abs(next.space.left - bubble.space.left) < tolerance &&
                next.space.top - bubble.space.bottom < ROW_GAP_LINES * bubble.lineHeight)
        }

        val chat = kept.filterNot { it.second }.map { it.first }
        val left = chat.minOfOrNull { it.space.left }
        val right = chat.maxOfOrNull { it.space.right }
        val aligned = left != null && right != null && chat.size >= 2 && right - left >= ALIGNED_SHARE * screenWidth
        return kept.map { (bubble, note) ->
            val unit = CoverUnit(bubble.text, bubble.box, bubble.lineHeight)
            if (note) return@map PhoneMessage(unit, null, sure = false, note = true)
            // A list row with its sender's name is someone else's message.
            if (bubble.named) return@map PhoneMessage(unit, false, sure = true, note = false)
            // A reply option is the player's.
            if (bubble in replies) return@map PhoneMessage(unit, true, sure = true, note = false)
            val byLine = if (!aligned) null else {
                val toLeft = bubble.space.left - left!!
                val toRight = right!! - bubble.space.right
                // A wrapped bubble nears both edges: the one it keeps to more closely.
                val atLeft = toLeft < tolerance && !(toRight < tolerance && toRight < toLeft - TIE_SHARE * tolerance)
                val atRight = toRight < tolerance && !(toLeft < tolerance && toLeft < toRight - TIE_SHARE * tolerance)
                when {
                    atLeft == atRight -> null
                    span == null -> atRight
                    // The column's edge must also be near the screen's on that side.
                    atRight && (span.second - bubble.space.right) / screenWidth <= EDGE_MARGIN -> true
                    atLeft && (bubble.space.left - span.first) / screenWidth <= EDGE_MARGIN -> false
                    else -> null
                }
            }
            val side = byLine ?: span?.let { GtaPhone.sideOf(bubble.space, it.first, it.second) }
            PhoneMessage(unit, side, sure = side != null, note = false)
        }
    }

    /** The side to show after a read that told [outgoing] ([sure]: by place, else by colour). */
    fun vote(before: PhoneKind?, outgoing: Boolean?, sure: Boolean): PhoneKind? {
        if (outgoing == null) return before
        if (before == null) return PhoneKind(outgoing, sure)
        if (!sure) return if (before.sure) before else PhoneKind(outgoing, false)
        return when {
            before.outgoing == outgoing -> PhoneKind(outgoing, true)
            !before.sure || before.against + 1 >= FLIP_READS -> PhoneKind(outgoing, true)
            else -> before.copy(against = before.against + 1)
        }
    }

    /**
     * Sides for the bubbles their place did not tell ([sides] null), from
     * their colour ([blueness], blue minus red of the ground; null unknown)
     * next to the bubbles of this read whose side is known: the player's are
     * bluer. With no known bubble beside them, null.
     */
    fun byColour(blueness: List<Int?>, sides: List<Boolean?>): List<Boolean?> {
        fun mean(outgoing: Boolean) = blueness.indices.filter { sides[it] == outgoing }.mapNotNull { blueness[it] }
            .takeIf { it.isNotEmpty() }?.average()
        val incoming = mean(false)
        val outgoing = mean(true)
        return sides.indices.map { i ->
            sides[i] ?: blueness[i]?.let { blue ->
                when {
                    incoming != null && outgoing != null && outgoing - incoming >= GtaPhone.OUTGOING_BLUE / 2 ->
                        abs(blue - outgoing) < abs(blue - incoming)
                    incoming != null && outgoing == null -> if (blue - incoming >= GtaPhone.OUTGOING_BLUE) true
                        else if (abs(blue - incoming) < GtaPhone.OUTGOING_BLUE / 2) false else null
                    outgoing != null && incoming == null -> if (outgoing - blue >= GtaPhone.OUTGOING_BLUE) false
                        else if (abs(blue - outgoing) < GtaPhone.OUTGOING_BLUE / 2) true else null
                    else -> null
                }
            }
        }
    }

    /** A contact's name ("Burned Man", "Kyle, Jason, Lucia"): capitalised words, no sentence end. */
    fun isContactName(text: String): Boolean {
        val trimmed = text.trim().trimEnd(',')
        if (trimmed.isEmpty() || trimmed.last() in ".!?…:;" || noteKey(trimmed) in NOTE_WORDS) return false
        val words = trimmed.split(' ', ',').filter(String::isNotBlank)
        if (words.isEmpty() || words.size > MAX_NAME_WORDS) return false
        if (trimmed.count(Char::isLetter) < 2 || trimmed.filter(Char::isLetter).all(Char::isUpperCase)) return false
        return words.all { word -> word.first().isUpperCase() && word.all { it.isLetter() || it in "'.-" } }
    }

    private class Placed(val line: PhoneLine, val space: CoverBox)

    private class Bubble(val lines: List<Placed>, val named: Boolean) {
        val space: CoverBox = lines.map { it.space }.reduce { a, b -> a.union(b) }
        val box: CoverBox = lines.map { it.line.box }.reduce { a, b -> a.union(b) }
        val lineHeight: Float = lines.map { it.space.height }.sorted()[lines.size / 2]
        val text: String = lines.joinToString(" ") { it.line.text.trim() }
    }

    /**
     * The recognizer breaks a tilted phone's row in two, the pieces often sharing a few letters ("Don't re" / "nt really
     * have any options. No"): alone they stood as messages of their own, or a word was lost (22 Dec log). Pieces that
     * follow on in one row are one line again.
     */
    private fun wholeRows(pieces: List<Placed>): List<Placed> {
        val left = pieces.sortedBy { it.space.left }.toMutableList()
        val rows = ArrayList<Placed>()
        while (left.isNotEmpty()) {
            var row = left.removeAt(0)
            while (true) {
                val next = left.firstOrNull { follows(row.space, it.space) } ?: break
                left.remove(next)
                val text = if (next.space.left < row.space.right) stitched(row.line.text, next.line.text)
                    else "${row.line.text.trim()} ${next.line.text.trim()}"
                row = Placed(PhoneLine(text, row.line.box.union(next.line.box)), row.space.union(next.space))
            }
            rows.add(row)
        }
        return rows
    }

    /** [b] goes on where [a] ends (at most a space later), or a little before, in the same row. */
    private fun follows(a: CoverBox, b: CoverBox): Boolean {
        val height = minOf(a.height, b.height)
        val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return overlap >= SAME_ROW_SHARE * height && maxOf(a.height, b.height) <= SAME_ROW_HEIGHTS * height &&
            b.left > a.left && b.right > a.right && b.left - a.right <= WORD_SPACE * height * ASPECT_Y / ASPECT_X
    }

    /** Two pieces that both hold the letters between them: once. Of the two readings the one with more marks and spaces stays. */
    fun stitched(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        val lettersA = a.indices.filter { a[it].isLetterOrDigit() }
        val lettersB = b.indices.filter { b[it].isLetterOrDigit() }
        for (count in minOf(lettersA.size, lettersB.size) downTo 1) {
            val from = lettersA.size - count
            if (!(0 until count).all { a[lettersA[from + it]].equals(b[lettersB[it]], ignoreCase = true) }) continue
            val startA = lettersA[from]
            val endB = lettersB[count - 1] + 1
            val sharedA = a.substring(startA, lettersA.last() + 1)
            val sharedB = b.substring(lettersB[0], endB)
            return a.substring(0, startA) + (if (sharedB.length > sharedA.length) sharedB else sharedA) + b.substring(endB)
        }
        return "$a $b"
    }

    /** The lines' tilt (radians, upright frame space), 0 when they stand level. */
    private fun tilt(lines: List<PhoneLine>): Double {
        val angles = lines.mapNotNull { line ->
            val c = line.corners?.takeIf { it.size == 8 } ?: return@mapNotNull null
            val dx = (c[2] - c[0]) * ASPECT_X
            val dy = (c[3] - c[1]) * ASPECT_Y
            if (dx <= 0f) null else atan2(dy.toDouble(), dx.toDouble())
        }.sorted()
        if (angles.isEmpty()) return 0.0
        val median = angles[angles.size / 2]
        return if (abs(median) < MIN_TILT) 0.0 else median
    }

    /** A note's short label ("Today 9:41 PM", "Delivered"): at most [NOTE_LABEL_WORDS] words, no sentence end. */
    fun isNoteLabel(text: String): Boolean {
        val trimmed = text.trim()
        val words = trimmed.split(' ').count { it.isNotBlank() }
        return words in 1..NOTE_LABEL_WORDS && trimmed.last() !in ".!?…"
    }

    private fun noteKey(text: String) = text.lowercase().filter { it.isLetter() || it == ' ' }.trim().replace(Regex(" +"), " ")

    /** The phone's own labels: no bubble beside the phone, no one's message. */
    private val NOTE_WORDS = setOf(
        "new messages", "new message", "messages", "suggested", "today", "yesterday", "delivered", "read",
        "gallery", "my photos", "photos", "contacts", "recent", "recents", "favorites", "favourites",
    )

    /** A frame is 16:9: tilt is measured with both axes in the same units. */
    private const val ASPECT_X = 16f
    private const val ASPECT_Y = 9f
    private const val MIN_TILT = 0.02
    /** Edges this close (share of the screen's width) line up. */
    private const val ALIGN_TOLERANCE = 0.05f
    /** Near both edges: one this much closer (share of the tolerance) decides. */
    private const val TIE_SHARE = 0.3f
    /** A line this close under the one before it (its heights) is the same bubble. */
    private const val JOIN_GAP_LINES = 0.6f
    /** Pieces of one row: this share of the lower one's height in common, heights within this ratio, at most this space apart (heights). */
    private const val SAME_ROW_SHARE = 0.6f
    private const val SAME_ROW_HEIGHTS = 1.6f
    private const val WORD_SPACE = 0.7f
    /** A name this close above a message (its heights) is a list row's sender. */
    private const val ROW_GAP_LINES = 1.3f
    /** A bubble this close to the cut-out's edge (frame share) is cut. */
    private const val CUT_EDGE = 0.004f
    /** The bubbles' column stands for the screen when at least this share of its width. */
    private const val COLUMN_SHARE = 0.75f
    /** The bubbles span at least this share of the screen before their edges tell sides. */
    private const val ALIGNED_SHARE = 0.5f
    /** A side's edge within this share of the screen's width of the screen's own. */
    private const val EDGE_MARGIN = 0.35f
    /** A note keeps this share of the width free on both sides, its middle near the screen's. */
    private const val NOTE_MARGIN = 0.15f
    private const val NOTE_CENTRE = 0.1f
    private const val MAX_NAME_WORDS = 4
    private const val NOTE_LABEL_WORDS = 4
    /** Sure reads of the other side in a row before a shown bubble changes sides. */
    const val FLIP_READS = 2
}
