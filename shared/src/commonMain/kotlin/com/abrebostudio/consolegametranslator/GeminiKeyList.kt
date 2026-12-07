package com.abrebostudio.consolegametranslator

/**
 * Encrypted payload codec. Legacy single-key plaintext is decoded without dropping it. Shared since 3e-4: the
 * payload is written exactly as Gson wrote it on Android (a JSON array of strings with Gson's HTML-safe escapes),
 * so keys saved by earlier versions and by this one read back the same.
 */
object GeminiKeyList {
    const val MAX_KEYS = 5
    fun decode(payload: String): List<String> {
        val trimmed = payload.trim()
        val keys = if (trimmed.startsWith("[")) {
            val parsed = parseJsonArray(trimmed)
            require(parsed.size <= MAX_KEYS)
            parsed.map { require(it is String); GeminiClient.validateKey(it) }
        } else listOf(GeminiClient.validateKey(trimmed))
        return keys.distinct()
    }
    fun encode(keys: List<String>): String {
        require(keys.size <= MAX_KEYS)
        return keys.map { GeminiClient.validateKey(it) }.distinct().joinToString(",", "[", "]") { gsonString(it) }
    }
    fun id(key: String): String = sha256Digest(key.encodeToByteArray())
        .take(16).joinToString("") { formatHex(it.toInt() and 0xff, 2) }

    fun metadata(keys: List<String>): Map<String, Any?> = mapOf(
        "hasKey" to keys.isNotEmpty(), "model" to GeminiClient.MODEL,
        "keyCount" to keys.size, "maxKeys" to MAX_KEYS,
        "keys" to keys.mapIndexed { index, key -> mapOf("id" to id(key), "index" to index + 1) },
    )

    fun adding(keys: List<String>, value: String): List<String> {
        val key = GeminiClient.validateKey(value)
        if (key in keys) throw GeminiException("GEMINI_KEY_DUPLICATE", "Bu Gemini anahtarı zaten kayıtlı.")
        if (keys.size >= MAX_KEYS) throw GeminiException("GEMINI_KEY_LIMIT", "En fazla 5 Gemini anahtarı kaydedebilirsin.")
        return keys + key
    }

    /** A string as `Gson().toJson` writes it (JsonWriter with HTML-safe escapes). */
    internal fun gsonString(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\u000c' -> append("\\f")
                '<', '>', '&', '=', '\'', ' ', ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> if (c.code < 0x20) append("\\u").append(c.code.toString(16).padStart(4, '0')) else append(c)
            }
        }
        append('"')
    }
}
