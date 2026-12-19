package com.abrebostudio.consolegametranslator

/*
 * Signs that decorate a line without being part of what it says: controller
 * button glyphs the OCR reads as symbols or emoji ("🔺", "▲", "✕", "○") and the
 * CJK quote/title brackets some games put round names and items ("《》", "「」",
 * "『』", "【】"). OCR reads them on one frame and misses them on the next, so
 * they must not decide whether a line changed (canonicalTranslationKey) nor
 * where its cover goes (strayNumberEdges), whatever the language (user report, December 2026).
 *
 * Letters and digits of every script (Persian, Arabic, CJK…) are never
 * decorations, nor is the button icon placeholder U+FFFC.
 */

/** Whether [codePoint] is a decoration sign (see the file comment). */
fun isOcrDecoration(codePoint: Int): Boolean = when (codePoint) {
    // Variation selectors and the zero-width joiner of emoji sequences.
    0xFE0E, 0xFE0F, 0x200D -> true
    // CJK angle, corner, lenticular, tortoise shell and white brackets: 〈〉《》「」『』【】〔〕〖〗〘〙〚〛
    in 0x3008..0x3011, in 0x3014..0x301B -> true
    // Halfwidth corner brackets ｢｣.
    0xFF62, 0xFF63 -> true
    // Arrows, geometric shapes (■□▲△►▼○●◆◇◎), miscellaneous symbols, dingbats (✕✖✗✘), misc arrows/symbols (⬛⭕).
    in 0x2190..0x21FF, in 0x25A0..0x25FF, in 0x2600..0x27BF, in 0x2B00..0x2BFF -> true
    // Emoji and pictographs (🔺 U+1F53A, 🎮, 🔴…), incl. the symbol and arrow supplements.
    in 0x1F000..0x1FAFF -> true
    // Emoji skin tone modifiers are inside the range above; tag characters of flag sequences:
    in 0xE0020..0xE007F -> true
    else -> false
}

/** [text]'s code points, a surrogate pair as one. */
private inline fun forEachCodePoint(text: String, action: (codePoint: Int, start: Int, end: Int) -> Unit) {
    var index = 0
    while (index < text.length) {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            val codePoint = ((high.code - 0xD800) shl 10) + (text[index + 1].code - 0xDC00) + 0x10000
            action(codePoint, index, index + 2)
            index += 2
        } else {
            action(high.code, index, index + 1)
            index++
        }
    }
}

/** [text] with each run of decoration signs replaced by one space (no other change). */
fun withoutOcrDecorations(text: String): String {
    if (text.all { it.code < 0x200D }) return text
    val out = StringBuilder(text.length)
    var inRun = false
    forEachCodePoint(text) { codePoint, start, end ->
        if (isOcrDecoration(codePoint)) {
            if (!inRun) out.append(' ')
            inRun = true
        } else {
            out.append(text, start, end)
            inRun = false
        }
    }
    return out.toString()
}

/** A word made only of decoration signs (and punctuation round them), such as "🔺", "《", "」:" or "▲▲". */
fun isOcrDecorationOnly(text: String): Boolean {
    var decorations = 0
    var other = 0
    forEachCodePoint(text) { codePoint, _, _ ->
        when {
            isOcrDecoration(codePoint) -> decorations++
            codePoint < 0x80 && !Char(codePoint).isLetterOrDigit() -> Unit
            codePoint < 0x10000 && Char(codePoint).isWhitespace() -> Unit
            else -> other++
        }
    }
    return decorations > 0 && other == 0
}
