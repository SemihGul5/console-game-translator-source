package com.abrebostudio.consolegametranslator

/**
 * Streaming JSONL backup, with an allowlist of fields and no credential/settings source. Shared since the iOS
 * translation cache (stage 4): both platforms write and read the same file. Rows are written as Android's org.json
 * wrote them ([androidJsonText]); a line is parsed by [backupFields] (Android: Gson's strict reader, as before).
 * Streams and files stay on the platform: [write] gets each piece of text, [scan] reads UTF-16 units as
 * `java.io.Reader.read` does (-1 at the end).
 */
object TranslationCacheBackup {
    const val MAX_FILE_BYTES = 72L * 1024 * 1024
    private const val MAX_LINE_CHARS = 1024 * 1024
    private const val MAX_ROWS = 100_000
    val models = mapOf("deepl" to "deepl-default-v1", "gemini" to GeminiClient.MODEL)
    data class Row(val provider: String, val entry: DeepLTranslationCache.Entry)
    data class Report(val valid: Int, val expired: Int, val duplicates: Int) {
        fun toMap(): Map<String, Int> = mapOf("valid" to valid, "expired" to expired, "duplicates" to duplicates)
    }

    fun write(output: (String) -> Unit, rows: Sequence<Row>, now: Long,
        maxRows: Int = Int.MAX_VALUE, maxBytes: Long = Long.MAX_VALUE): Int {
        var count = 0
        val header = androidJsonText(linkedMapOf("format" to "anlaoyna-translation-cache",
            "version" to 1, "exportedAt" to now)) + "\n"
        var bytes = header.encodeToByteArray().size.toLong()
        require(bytes <= maxBytes)
        output(header)
        for (row in rows) {
            if (count >= maxRows) break
            val entry = row.entry
            val line = androidJsonText(linkedMapOf("provider" to row.provider, "model" to models.getValue(row.provider),
                "source" to entry.source, "target" to entry.target, "key" to entry.key,
                "translation" to entry.translated, "at" to entry.at)) + "\n"
            val size = line.encodeToByteArray().size
            if (bytes + size > maxBytes) continue
            output(line); bytes += size; count++
        }
        return count
    }

    /** Validate the whole file before any cache is modified; age never resets on import. */
    fun scan(read: () -> Int, now: Long, maxAgeMs: Long, accept: (Row) -> Unit = {}): Report {
        var valid = 0; var expired = 0; var duplicates = 0; var count = 0
        val seen = HashSet<String>()
        val language = Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})*")
        fun line(): String? {
            val text = StringBuilder()
            while (true) {
                val char = read()
                if (char < 0) return if (text.isEmpty()) null else text.toString()
                if (char == 10) return text.toString().removeSuffix("\r")
                require(text.length < MAX_LINE_CHARS) { "Backup line too large" }
                text.append(char.toChar())
            }
        }
        val header = backupFields((line() ?: error("Missing backup header")).removePrefix("﻿"))
        require(header.keys == setOf("format", "version", "exportedAt") &&
            header["format"] == "anlaoyna-translation-cache" && header["version"] == 1L &&
            header["exportedAt"] is Long) { "Unsupported backup" }
        while (true) {
            val text = line() ?: break
            if (text.isBlank()) continue
            require(++count <= MAX_ROWS) { "Too many backup rows" }
            val row = backupFields(text)
            require(row.keys == setOf("provider", "model", "source", "target", "key", "translation", "at"))
            val provider = row["provider"] as? String ?: error("Missing provider")
            require(models[provider] != null && models[provider] == row["model"]) { "Unsupported model" }
            val source = row["source"] as? String ?: error("Missing source")
            val target = row["target"] as? String ?: error("Missing target")
            require(language.matches(source) && language.matches(target)) { "Invalid language" }
            val key = row["key"] as? String ?: error("Missing source text")
            val translation = row["translation"] as? String ?: error("Missing translation")
            val at = row["at"] as? Long ?: error("Invalid timestamp")
            require(key.isNotBlank() && key.length <= 16_384 && '\u0000' !in key &&
                translation.isNotBlank() && translation.length <= 131_072 && at >= 0) { "Invalid translation" }
            if (now - at !in 0..maxAgeMs) { expired++; continue }
            val digest = sha256Digest("$provider\u0000$source\u0000$target\u0000$key".encodeToByteArray())
            val identity = buildString(64) {
                val hex = "0123456789abcdef"
                digest.forEach { append(hex[(it.toInt() and 255) ushr 4]); append(hex[it.toInt() and 15]) }
            }
            if (!seen.add(identity)) duplicates++ else valid++
            accept(Row(provider, DeepLTranslationCache.Entry(source, target, key, translation, at)))
        }
        return Report(valid, expired, duplicates)
    }
}

/**
 * One backup line's fields: a JSON object of strings and integers only, each name once, nothing after it. Android:
 * Gson's `JsonReader` in strict mode, as the backup was always read; iOS: the same rules written out.
 */
internal expect fun backupFields(line: String): Map<String, Any>

/**
 * A backup line by the rules Android reads it with (Gson's `JsonReader` in strict mode, values only strings and
 * numbers, a number read as its literal and converted with `toLong`): one object, names quoted and unique, strings
 * with JSON escapes only and no raw control characters, numbers in JSON syntax (a fraction or exponent then fails
 * `toLong`), whitespace only around the tokens, nothing after the object, one byte order mark allowed first. iOS reads lines with it; a JVM test holds
 * it to Gson.
 */
internal fun strictBackupFields(line: String): Map<String, Any> = StrictBackupLine(line).fields()

private class StrictBackupLine(private val text: String) {
    private var at = 0

    fun fields(): Map<String, Any> {
        val result = linkedMapOf<String, Any>()
        // Gson skips one byte order mark at the very start of a document.
        if (text.startsWith('\uFEFF')) at = 1
        space()
        expect('{')
        space()
        if (peek() == '}') {
            at++
        } else {
            while (true) {
                space()
                val name = string()
                require(name !in result) { "Duplicate backup field" }
                space()
                expect(':')
                space()
                result[name] = when (peek()) {
                    '"' -> string()
                    '-', in '0'..'9' -> number()
                    else -> error("Invalid backup field")
                }
                space()
                when (next()) {
                    ',' -> continue
                    '}' -> break
                    else -> error("Invalid backup line")
                }
            }
        }
        space()
        require(at == text.length) { "Trailing backup data" }
        return result
    }

    private fun peek(): Char? = text.getOrNull(at)
    private fun next(): Char = text.getOrNull(at++) ?: error("Unterminated backup line")
    private fun expect(char: Char) = require(next() == char) { "Invalid backup line" }

    private fun space() {
        while (at < text.length && text[at] in " \t\n\r") at++
    }

    private fun string(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            val char = next()
            when {
                char == '"' -> return out.toString()
                char == '\\' -> when (val escape = next()) {
                    '"', '\\', '/' -> out.append(escape)
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000c')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'u' -> {
                        var code = 0
                        repeat(4) {
                            val digit = next().digitToIntOrNull(16) ?: error("Invalid escape")
                            code = code * 16 + digit
                        }
                        out.append(code.toChar())
                    }
                    else -> error("Invalid escape")
                }
                char < ' ' -> error("Unescaped control character")
                else -> out.append(char)
            }
        }
    }

    private fun number(): Long {
        val start = at
        if (peek() == '-') at++
        when (peek()) {
            '0' -> at++
            in '1'..'9' -> while (peek()?.isAsciiDigit() == true) at++
            else -> error("Invalid number")
        }
        // A leading zero followed by a digit is no JSON number (Gson: an unquoted literal, refused when strict).
        require(peek()?.isAsciiDigit() != true) { "Invalid number" }
        if (peek() == '.') {
            at++
            require(peek()?.isAsciiDigit() == true) { "Invalid number" }
            while (peek()?.isAsciiDigit() == true) at++
        }
        if (peek() == 'e' || peek() == 'E') {
            at++
            if (peek() == '+' || peek() == '-') at++
            require(peek()?.isAsciiDigit() == true) { "Invalid number" }
            while (peek()?.isAsciiDigit() == true) at++
        }
        // The literal itself, as Gson's nextString gives it; only a whole number fits a Long.
        return text.substring(start, at).toLong()
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}
