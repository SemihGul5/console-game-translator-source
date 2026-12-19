package com.abrebostudio.consolegametranslator

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

// Apple Vision's lines as the shared OCR model: the iOS app reads text with Vision (ios/Runner/OcrReader.swift),
// and so does the screen-text test bench on a Mac (tool/screen_text_lab), so both group lines the same way.

/**
 * The rotation of a line from its corners (top left, top right, …), in degrees, clockwise positive in image
 * coordinates: what ML Kit's `Line.getAngle` gives on Android (iOS reads text with Apple Vision, which has no angle).
 */
fun ocrLineAngle(corners: List<OcrPoint>?): Float {
    if (corners == null || corners.size < 2) return 0f
    val dx = (corners[1].x - corners[0].x).toDouble()
    val dy = (corners[1].y - corners[0].y).toDouble()
    if (dx == 0.0 && dy == 0.0) return 0f
    return (atan2(dy, dx) * 180.0 / PI).toFloat()
}

/** A line read by Apple Vision as the shared model's [OcrLine] (its angle from the corners: [ocrLineAngle]). */
fun visionLine(text: String, box: OcrRect, corners: List<OcrPoint>?, elements: List<OcrElement>,
    confidence: Float): OcrLine =
    OcrLine(text, box, corners?.takeIf { it.size == 4 }?.toTypedArray(), elements, confidence, ocrLineAngle(corners))

/**
 * Apple Vision's lines grouped into blocks the way ML Kit groups lines into paragraphs: a line joins the block above
 * it when it starts close below that block's last line (within ¾ of the smaller line height), the two lines are of
 * a similar height and they overlap horizontally. Blocks and their lines are in reading order (top, then left).
 */
fun groupVisionLines(lines: List<OcrLine>): OcrText {
    fun box(line: OcrLine) = line.boundingBox ?: OcrRect(0, 0, 0, 0)
    val ordered = lines.filter { it.text.isNotBlank() }.map(::withLatinLetters)
        .sortedWith(compareBy({ box(it).top }, { box(it).left }))
    val groups = mutableListOf<MutableList<OcrLine>>()
    for (line in ordered) {
        val b = box(line)
        val h = (b.bottom - b.top).coerceAtLeast(1)
        val group = groups.lastOrNull { group ->
            val last = box(group.last())
            val lastHeight = (last.bottom - last.top).coerceAtLeast(1)
            val left = group.minOf { box(it).left }
            val right = group.maxOf { box(it).right }
            val gap = b.top - last.bottom
            gap <= min(h, lastHeight) * 3 / 4 && gap >= -min(h, lastHeight) / 2 &&
                max(h, lastHeight) <= min(h, lastHeight) * 8 / 5 &&
                b.left < right && b.right > left
        }
        if (group != null) group.add(line) else groups.add(mutableListOf(line))
    }
    val blocks = groups.map { group ->
        val boxes = group.map(::box)
        OcrTextBlock(group.joinToString("\n") { it.text },
            OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }),
            group)
    }.sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
    return OcrText(blocks.joinToString("\n") { it.text }, blocks)
}

/**
 * Apple Vision reads Latin text (its languages here are all Latin-script) now and then with Cyrillic or Greek
 * letters that look the same ("MАР" for the GTA 6 menu's "MAP", 13 Dec replay): such a word matched no interface
 * word and no pack line. A word made only of such look-alikes, or mixing them with Latin letters, is written in
 * Latin letters; a real Cyrillic or Greek word (one with a letter that has no Latin twin) stays.
 */
fun latinLetters(text: String): String {
    if (text.none { it in LATIN_TWINS }) return text
    return WORD.replace(text) { match ->
        val word = match.value
        if (word.none { it in LATIN_TWINS }) return@replace word
        val foreign = word.any { it.isLetter() && it !in LATIN_TWINS && !it.isLatin() }
        if (foreign) word else buildString(word.length) { word.forEach { append(LATIN_TWINS[it] ?: it) } }
    }
}

private fun Char.isLatin() = this in 'A'..'Z' || this in 'a'..'z' || this in 'À'..'ɏ'

private fun withLatinLetters(line: OcrLine): OcrLine {
    val text = latinLetters(line.text)
    if (text == line.text) return line
    return OcrLine(text, line.boundingBox, line.cornerPoints,
        line.elements.map { OcrElement(latinLetters(it.text), it.boundingBox, it.confidence) }, line.confidence, line.angle)
}

private val WORD = Regex("""\p{L}+""")

/** Cyrillic and Greek letters drawn like a Latin one, and that Latin letter. */
private val LATIN_TWINS: Map<Char, Char> = mapOf(
    'А' to 'A', 'В' to 'B', 'Е' to 'E', 'К' to 'K', 'М' to 'M', 'Н' to 'H', 'О' to 'O', 'Р' to 'P', 'С' to 'C',
    'Т' to 'T', 'Х' to 'X', 'У' to 'Y', 'Ѕ' to 'S', 'І' to 'I', 'Ј' to 'J',
    'а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'у' to 'y', 'х' to 'x', 'ѕ' to 's', 'і' to 'i', 'ј' to 'j',
    'Α' to 'A', 'Β' to 'B', 'Ε' to 'E', 'Ζ' to 'Z', 'Η' to 'H', 'Ι' to 'I', 'Κ' to 'K', 'Μ' to 'M', 'Ν' to 'N',
    'Ο' to 'O', 'Ρ' to 'P', 'Τ' to 'T', 'Υ' to 'Y', 'Χ' to 'X', 'ο' to 'o',
)
