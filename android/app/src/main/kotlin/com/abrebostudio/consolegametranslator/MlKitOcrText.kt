package com.abrebostudio.consolegametranslator

import android.graphics.Rect
import com.google.mlkit.vision.text.Text

/**
 * ML Kit's result as the shared [OcrText], field by field, once per fresh OCR result (3d-2, piece 2). Each of
 * ML Kit's getters is read once here; the decision code then reads plain fields.
 */
internal fun Text.toOcrText(): OcrText = OcrText(text, textBlocks.map { block ->
    OcrTextBlock(block.text, block.boundingBox?.toOcrRect(), block.lines.map { line ->
        OcrLine(
            text = line.text,
            boundingBox = line.boundingBox?.toOcrRect(),
            cornerPoints = line.cornerPoints?.let { points -> Array(points.size) { OcrPoint(points[it].x, points[it].y) } },
            elements = line.elements.map { element ->
                OcrElement(element.text, element.boundingBox?.toOcrRect(), element.confidence)
            },
            confidence = line.confidence,
            angle = line.angle,
        )
    })
})

private fun Rect.toOcrRect() = OcrRect(left, top, right, bottom)
