package com.abrebostudio.consolegametranslator

/**
 * Decodes UTF-8 bytes to UTF-16 units one at a time, as `java.io.InputStreamReader` with a decoder that REPORTs
 * malformed input does for the translation cache backup on Android: a malformed or overlong sequence, an encoded
 * surrogate or a code point above U+10FFFF throws instead of becoming a replacement character. [nextByte] gives
 * 0..255, or -1 at the end; [read] gives a UTF-16 unit, or -1 at the end. Used by iOS; tested against Java's decoder.
 */
class StrictUtf8Reader(private val nextByte: () -> Int) {
    private var pendingLow = -1

    fun read(): Int {
        if (pendingLow >= 0) return pendingLow.also { pendingLow = -1 }
        val first = nextByte()
        if (first < 0) return -1
        if (first < 0x80) return first
        val (length, minimum, initial) = when {
            first in 0xC2..0xDF -> Triple(2, 0x80, first and 0x1F)
            first in 0xE0..0xEF -> Triple(3, 0x800, first and 0x0F)
            first in 0xF0..0xF4 -> Triple(4, 0x10000, first and 0x07)
            else -> throw IllegalArgumentException("Malformed UTF-8")
        }
        var code = initial
        repeat(length - 1) {
            val next = nextByte()
            require(next in 0x80..0xBF) { "Malformed UTF-8" }
            code = (code shl 6) or (next and 0x3F)
        }
        require(code >= minimum && code <= 0x10FFFF && code !in 0xD800..0xDFFF) { "Malformed UTF-8" }
        if (code < 0x10000) return code
        val shifted = code - 0x10000
        pendingLow = 0xDC00 + (shifted and 0x3FF)
        return 0xD800 + (shifted shr 10)
    }
}
