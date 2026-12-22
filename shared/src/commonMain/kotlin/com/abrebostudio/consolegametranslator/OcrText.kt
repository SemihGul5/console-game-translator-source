package com.abrebostudio.consolegametranslator

/**
 * One OCR result, shaped and named as ML Kit's `com.google.mlkit.vision.text.Text` so the decision code reads the
 * same on both platforms (3d-2, piece 2). Android converts each fresh ML Kit result once (MlKitOcrText.kt in the app);
 * iOS fills it from its own recognizer. Pixel coordinates of the image that was read.
 */
class OcrText(val text: String, val textBlocks: List<OcrTextBlock>) {
    companion object {
        /** A read without any text. */
        val EMPTY = OcrText("", emptyList())
    }
}

class OcrTextBlock(val text: String, val boundingBox: OcrRect?, val lines: List<OcrLine>)

class OcrLine(
    val text: String,
    val boundingBox: OcrRect?,
    /** Top left, top right, bottom right, bottom left (ML Kit's order), or null. */
    val cornerPoints: Array<OcrPoint>?,
    val elements: List<OcrElement>,
    val confidence: Float,
    val angle: Float,
)

/** A word. */
class OcrElement(val text: String, val boundingBox: OcrRect?, val confidence: Float)

/** `android.graphics.Rect`'s fields (equal when all four are). */
data class OcrRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** `android.graphics.Point`'s fields. */
data class OcrPoint(val x: Int, val y: Int)
