package com.abrebostudio.consolegametranslator

import java.nio.IntBuffer

/** Bulk row copies avoid four direct-buffer byte accesses per pixel on Android. */
internal fun rgbaReadbackPixels(buffer: IntBuffer, width: Int, height: Int, littleEndian: Boolean): IntArray =
    rgbaToArgb(rgbaReadbackRows(buffer, width, height), littleEndian)

/** The rows top first, still in GL's byte order: all that must happen while [buffer] is held. */
internal fun rgbaReadbackRows(buffer: IntBuffer, width: Int, height: Int): IntArray {
    val colors = IntArray(width * height)
    for (row in 0 until height) {
        buffer.position((height - 1 - row) * width)
        buffer.get(colors, row * width, width)
    }
    return colors
}

/** Turns [colors] (GL's RGBA) into Android's ARGB in place. */
internal fun rgbaToArgb(colors: IntArray, littleEndian: Boolean): IntArray {
    for (i in colors.indices) {
        val value = colors[i]
        colors[i] = if (littleEndian) (0xff shl 24) or ((value and 255) shl 16) or
            (value and 0xff00) or ((value ushr 16) and 255)
        else (0xff shl 24) or (value ushr 8)
    }
    return colors
}
