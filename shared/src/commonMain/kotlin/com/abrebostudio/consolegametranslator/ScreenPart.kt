package com.abrebostudio.consolegametranslator

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A menu page of which only a part changed (the map's card of another job): OCR reads that part alone and the rest of
 * the page keeps the last read's lines. A read of the whole page took 250-450 ms (GTA 6 map, 22 Dec log), most of it
 * for lines that had not changed. Boxes are shares [left, top, width, height] of the read region.
 */
object ScreenPart {
    /**
     * [changed] grown until it cuts through none of the last read's text [blocks] (shares left, top, right, bottom);
     * null when it is then too big for a part to be worth it.
     */
    fun around(changed: FloatArray, blocks: List<FloatArray>): FloatArray? {
        var left = changed[0]
        var top = changed[1]
        var right = changed[0] + changed[2]
        var bottom = changed[1] + changed[3]
        val outside = blocks.toMutableList()
        do {
            val cut = outside.filter { it[0] < right && it[2] > left && it[1] < bottom && it[3] > top }
            for (block in cut) {
                left = min(left, block[0] - MARGIN); top = min(top, block[1] - MARGIN)
                right = max(right, block[2] + MARGIN); bottom = max(bottom, block[3] + MARGIN)
            }
            outside.removeAll(cut)
        } while (cut.isNotEmpty())
        left = max(0f, left); top = max(0f, top); right = min(1f, right); bottom = min(1f, bottom)
        return floatArrayOf(left, top, right - left, bottom - top).takeIf { it[2] * it[3] <= MAX_SHARE }
    }

    /** The text blocks of [result], read in a [width]×[height] picture, as shares of it. */
    fun blocksOf(result: OcrText, width: Int, height: Int): List<FloatArray> {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        return result.textBlocks.mapNotNull { block ->
            block.boundingBox?.let { floatArrayOf(it.left / w, it.top / h, it.right / w, it.bottom / h) }
        }
    }

    /** [part] of a [width]×[height] picture in pixels: left, top, width, height. */
    fun pixels(part: FloatArray, width: Int, height: Int): IntArray {
        val left = (part[0] * width).toInt().coerceIn(0, width - 1)
        val top = (part[1] * height).toInt().coerceIn(0, height - 1)
        return intArrayOf(left, top, (part[2] * width).roundToInt().coerceIn(1, width - left),
            (part[3] * height).roundToInt().coerceIn(1, height - top))
    }

    /** The whole region's read: [last]'s blocks outside the part [at] ([pixels]) and [read]'s, moved to their place. */
    fun merged(last: OcrText, read: OcrText, at: IntArray): OcrText {
        val (left, top, width, height) = at
        val kept = last.textBlocks.filter { block ->
            val box = block.boundingBox ?: return@filter false
            (box.left + box.right) / 2 !in left until left + width || (box.top + box.bottom) / 2 !in top until top + height
        }
        fun moved(box: OcrRect?) = box?.let { OcrRect(it.left + left, it.top + top, it.right + left, it.bottom + top) }
        val placed = read.textBlocks.map { block ->
            OcrTextBlock(block.text, moved(block.boundingBox), block.lines.map { line ->
                OcrLine(line.text, moved(line.boundingBox),
                    line.cornerPoints?.map { OcrPoint(it.x + left, it.y + top) }?.toTypedArray(),
                    line.elements.map { OcrElement(it.text, moved(it.boundingBox), it.confidence) }, line.confidence, line.angle)
            })
        }
        val blocks = (kept + placed).sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
        return OcrText(blocks.joinToString("\n") { it.text }, blocks)
    }

    /** Room around a block the part takes in, so no letter stands on its edge. */
    private const val MARGIN = 0.008f
    /** A bigger part costs about as much as the whole page. */
    private const val MAX_SHARE = 0.5f
}
