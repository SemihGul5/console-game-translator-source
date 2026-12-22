package com.abrebostudio.consolegametranslator

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import java.io.ByteArrayOutputStream

/** [OcrPixels] over a Bitmap: each call is the Bitmap's own (3d-2, piece 5). */
internal class BitmapOcrPixels(private val bitmap: Bitmap) : OcrPixels {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
    override val isRecycled: Boolean get() = bitmap.isRecycled
    override fun getPixel(x: Int, y: Int): Int = bitmap.getPixel(x, y)
    override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) =
        bitmap.getPixels(pixels, offset, stride, x, y, width, height)

    override fun pngBase64Of(argb: IntArray, width: Int, height: Int): String? {
        val image = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
        return try {
            ByteArrayOutputStream().use { out ->
                image.compress(Bitmap.CompressFormat.PNG, 100, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            image.recycle()
        }
    }

    /** As findButtonIcons cut an icon before the move: a crop, PNG at quality 100, Base64 NO_WRAP. */
    override fun pngBase64(left: Int, top: Int, width: Int, height: Int): String {
        val crop = Bitmap.createBitmap(bitmap, left, top, width, height)
        return try {
            ByteArrayOutputStream().use { out ->
                crop.compress(Bitmap.CompressFormat.PNG, 100, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            if (crop !== bitmap) crop.recycle()
        }
    }
}

/**
 * [bitmap] with [ocrBottomPadding] rows of [ocrPaddingColor] below it, for the
 * recognizer only: letters touching the bottom edge are misread. The caller
 * recycles the copy; the word boxes are those of [bitmap] (rows added below).
 */
internal fun paddedBelow(bitmap: Bitmap): Bitmap {
    val pad = ocrBottomPadding(bitmap.height)
    val padded = Bitmap.createBitmap(bitmap.width, bitmap.height + pad, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(padded)
    canvas.drawColor(ocrPaddingColor(BitmapOcrPixels(bitmap)))
    canvas.drawBitmap(bitmap, 0f, 0f, null)
    return padded
}
