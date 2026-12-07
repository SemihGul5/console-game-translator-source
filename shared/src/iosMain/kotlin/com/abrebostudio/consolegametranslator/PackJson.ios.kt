package com.abrebostudio.consolegametranslator

/** Malformed JSON (Gson: `MalformedJsonException`). */
class PackJsonSyntaxError(message: String) : Exception(message)

/** The JSON ended in the middle of a value (Gson: `EOFException`). */
class PackJsonEndOfInput(message: String) : Exception(message)

actual fun packJsonReader(json: String): PackJsonReader = KotlinPackJsonReader(json, if (json.startsWith('﻿')) 1 else 0)

actual fun packJsonFailure(error: Exception): IllegalArgumentException? = when (error) {
    is PackJsonSyntaxError -> IllegalArgumentException("Oyun JSON dosyası bozuk: ${error.message}", error)
    is PackJsonEndOfInput -> IllegalArgumentException("Oyun JSON dosyası eksik veya yarım.", error)
    is IllegalStateException -> IllegalArgumentException("Oyun JSON dosyası bozuk: ${error.message}", error)
    else -> null
}

/**
 * A streaming reader with Gson's `JsonReader` contract (tokens, `IllegalStateException` for a call that does not
 * fit the next token), for standard JSON. Like Gson's default, a document is one top-level value.
 */
private class KotlinPackJsonReader(private val text: String, private var pos: Int) : PackJsonReader {
    private enum class Scope { EMPTY_DOCUMENT, NONEMPTY_DOCUMENT, EMPTY_ARRAY, NONEMPTY_ARRAY, EMPTY_OBJECT, DANGLING_NAME, NONEMPTY_OBJECT }

    private val stack = arrayListOf(Scope.EMPTY_DOCUMENT)
    /** The next token, once found; [pos] then stands on its first character. */
    private var peeked: PackJsonToken? = null

    override fun peek(): PackJsonToken = peeked ?: findToken().also { peeked = it }

    private fun findToken(): PackJsonToken {
        when (stack.last()) {
            Scope.EMPTY_ARRAY -> {
                stack[stack.size - 1] = Scope.NONEMPTY_ARRAY
                if (nextNonWhitespace() == ']') return PackJsonToken.END_ARRAY
            }
            Scope.NONEMPTY_ARRAY -> when (nextNonWhitespace()) {
                ']' -> return PackJsonToken.END_ARRAY
                ',' -> { pos++; nextNonWhitespace() }
                else -> syntaxError("Unterminated array")
            }
            Scope.EMPTY_OBJECT, Scope.NONEMPTY_OBJECT -> {
                if (stack.last() == Scope.NONEMPTY_OBJECT) when (nextNonWhitespace()) {
                    '}' -> return PackJsonToken.END_OBJECT
                    ',' -> pos++
                    else -> syntaxError("Unterminated object")
                }
                val c = nextNonWhitespace()
                if (c == '}' && stack.last() == Scope.EMPTY_OBJECT) return PackJsonToken.END_OBJECT
                if (c != '"') syntaxError("Expected name")
                stack[stack.size - 1] = Scope.DANGLING_NAME
                return PackJsonToken.NAME
            }
            Scope.DANGLING_NAME -> {
                if (nextNonWhitespace() != ':') syntaxError("Expected ':'")
                pos++
                stack[stack.size - 1] = Scope.NONEMPTY_OBJECT
                nextNonWhitespace()
            }
            Scope.EMPTY_DOCUMENT -> {
                // As in Gson, a document with no value at all is cut off.
                stack[stack.size - 1] = Scope.NONEMPTY_DOCUMENT
                nextNonWhitespace()
            }
            Scope.NONEMPTY_DOCUMENT -> {
                skipWhitespace()
                if (pos >= text.length) return PackJsonToken.END_DOCUMENT
                syntaxError("Unexpected content after the document")
            }
        }
        // As in Gson, anything but a complete literal or number here is malformed (not cut off) JSON.
        return when (text[pos]) {
            '{' -> PackJsonToken.BEGIN_OBJECT
            '[' -> PackJsonToken.BEGIN_ARRAY
            '"' -> PackJsonToken.STRING
            else -> when {
                isLiteral("true") || isLiteral("false") -> PackJsonToken.BOOLEAN
                isLiteral("null") -> PackJsonToken.NULL
                numberEnd() > pos -> PackJsonToken.NUMBER
                else -> syntaxError("Use JsonReader.setStrictness(Strictness.LENIENT) to accept malformed JSON")
            }
        }
    }

    private fun isLiteral(word: String) =
        text.startsWith(word, pos) && (pos + word.length == text.length || isDelimiter(text[pos + word.length]))

    /** Where a valid number starting at [pos] ends, or [pos] when there is none. */
    private fun numberEnd(): Int {
        var at = pos
        fun digits(): Boolean {
            val start = at
            while (at < text.length && text[at] in '0'..'9') at++
            return at > start
        }
        if (at < text.length && text[at] == '-') at++
        if (at < text.length && text[at] == '0') at++ else if (!digits()) return pos
        if (at < text.length && text[at] == '.') { at++; if (!digits()) return pos }
        if (at < text.length && (text[at] == 'e' || text[at] == 'E')) {
            at++
            if (at < text.length && (text[at] == '+' || text[at] == '-')) at++
            if (!digits()) return pos
        }
        return if (at == text.length || isDelimiter(text[at])) at else pos
    }

    private fun expect(token: PackJsonToken) {
        val next = peek()
        if (next != token) throw IllegalStateException("Expected $token but was $next at ${location()}")
    }

    override fun beginObject() { expect(PackJsonToken.BEGIN_OBJECT); pos++; stack.add(Scope.EMPTY_OBJECT); peeked = null }
    override fun endObject() { expect(PackJsonToken.END_OBJECT); pos++; stack.removeAt(stack.size - 1); peeked = null }
    override fun beginArray() { expect(PackJsonToken.BEGIN_ARRAY); pos++; stack.add(Scope.EMPTY_ARRAY); peeked = null }
    override fun endArray() { expect(PackJsonToken.END_ARRAY); pos++; stack.removeAt(stack.size - 1); peeked = null }

    override fun hasNext(): Boolean = peek().let {
        it != PackJsonToken.END_OBJECT && it != PackJsonToken.END_ARRAY && it != PackJsonToken.END_DOCUMENT
    }

    override fun nextName(): String { expect(PackJsonToken.NAME); return readString().also { peeked = null } }

    override fun nextString(): String = when (val next = peek()) {
        PackJsonToken.STRING -> readString()
        PackJsonToken.NUMBER -> readNumber()
        else -> throw IllegalStateException("Expected a string but was $next at ${location()}")
    }.also { peeked = null }

    override fun nextBoolean(): Boolean {
        expect(PackJsonToken.BOOLEAN)
        val value = text[pos] == 't'
        pos += if (value) 4 else 5
        peeked = null
        return value
    }

    override fun nextNull() {
        expect(PackJsonToken.NULL)
        pos += 4
        peeked = null
    }

    override fun skipValue() {
        if (peek() == PackJsonToken.NAME) nextName() else nextValueJson()
    }

    override fun nextValueJson(): String = StringBuilder().also(::writeValue).toString()

    /** Gson's `JsonElement.toString()`: compact, keys in first-seen order, a repeated key keeps its last value. */
    private fun writeValue(out: StringBuilder) {
        when (val next = peek()) {
            PackJsonToken.BEGIN_OBJECT -> {
                beginObject()
                val members = LinkedHashMap<String, String>()
                while (hasNext()) members[nextName()] = nextValueJson()
                endObject()
                out.append('{')
                members.entries.forEachIndexed { index, (name, value) ->
                    if (index > 0) out.append(',')
                    quote(name, out)
                    out.append(':').append(value)
                }
                out.append('}')
            }
            PackJsonToken.BEGIN_ARRAY -> {
                beginArray()
                out.append('[')
                var first = true
                while (hasNext()) {
                    if (!first) out.append(',')
                    first = false
                    writeValue(out)
                }
                endArray()
                out.append(']')
            }
            PackJsonToken.STRING -> quote(nextString(), out)
            PackJsonToken.NUMBER -> out.append(nextString())
            PackJsonToken.BOOLEAN -> out.append(nextBoolean())
            PackJsonToken.NULL -> { nextNull(); out.append("null") }
            else -> throw IllegalStateException("Expected a JSON value but was $next at ${location()}")
        }
    }

    /** Gson's JsonWriter escaping (not HTML-safe). */
    private fun quote(value: String, out: StringBuilder) {
        out.append('"')
        for (c in value) when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\t' -> out.append("\\t")
            c == '\b' -> out.append("\\b")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\u000c' -> out.append("\\f")
            c < ' ' || c == ' ' || c == ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> out.append(c)
        }
        out.append('"')
    }

    /** [pos] is on the opening quote. */
    private fun readString(): String {
        pos++
        val out = StringBuilder()
        while (true) {
            if (pos >= text.length) syntaxError("Unterminated string")
            when (val c = text[pos++]) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= text.length) syntaxError("Unterminated escape sequence")
                    when (val escaped = text[pos++]) {
                        // Gson's default (legacy strict) also takes an escaped apostrophe and line break.
                        '"', '\\', '/', '\'', '\n' -> out.append(escaped)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) syntaxError("Unterminated escape sequence")
                            val code = text.substring(pos, pos + 4).takeIf { hex -> hex.all { it in "0123456789abcdefABCDEF" } }
                                ?.toInt(16) ?: syntaxError("Malformed Unicode escape")
                            out.append(code.toChar())
                            pos += 4
                        }
                        else -> syntaxError("Invalid escape sequence")
                    }
                }
                else -> out.append(c)
            }
        }
    }

    /** The number as written (checked when it was peeked). */
    private fun readNumber(): String {
        val start = pos
        pos = numberEnd()
        return text.substring(start, pos)
    }

    private fun isDelimiter(c: Char) = c == ',' || c == ']' || c == '}' || c == ':' || c == ' ' || c == '\t' || c == '\n' || c == '\r'

    private fun skipWhitespace() {
        while (pos < text.length && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
    }

    private fun nextNonWhitespace(): Char {
        skipWhitespace()
        if (pos >= text.length) endOfInput()
        return text[pos]
    }

    private fun location(): String {
        val before = text.substring(0, minOf(pos, text.length))
        return "line ${before.count { it == '\n' } + 1} column ${pos - before.lastIndexOf('\n')}"
    }

    private fun syntaxError(message: String): Nothing = throw PackJsonSyntaxError("$message at ${location()}")

    private fun endOfInput(): Nothing = throw PackJsonEndOfInput("End of input at ${location()}")
}
