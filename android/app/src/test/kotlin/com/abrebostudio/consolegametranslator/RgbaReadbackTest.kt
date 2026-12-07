package com.abrebostudio.consolegametranslator

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

/** Was in LoggedOcrRegressionTest; stays in the app with RgbaReadback (OpenGL readback, Android only). */
class RgbaReadbackTest {
    @Test fun bulkReadbackKeepsColourChannelsAndVerticalOrientationOnEitherByteOrder() {
        // OpenGL bottom row: blue/white; top row: red/green.
        val bytes = byteArrayOf(0, 0, -1, -1, -1, -1, -1, -1, -1, 0, 0, -1, 0, -1, 0, -1)
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val pixels = rgbaReadbackPixels(ByteBuffer.wrap(bytes).order(order).asIntBuffer(), 2, 2, order == ByteOrder.LITTLE_ENDIAN)
            assertArrayEquals(intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0xffffffff.toInt()), pixels)
        }
    }
}
