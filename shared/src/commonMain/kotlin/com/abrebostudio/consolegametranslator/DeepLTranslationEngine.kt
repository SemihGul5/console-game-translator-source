package com.abrebostudio.consolegametranslator

/** Serialized by the OCR network executor. Cached results never call the API factory. */
class DeepLTranslationEngine(
    private val cache: DeepLTranslationCache,
    private val client: (String) -> DeepLClient,
    private val diagnostic: (String) -> Unit = {},
    private val elapsedMillis: () -> Long = { systemNanoTime() / 1_000_000 },
) {
    data class Result(val text: String, val fromCache: Boolean)
    private var requestSequence = 0L

    fun translate(source: String, target: String, key: String, text: String,
        apiKey: String, regionIndex: Int, context: String? = null): Result {
        val chars = codePointCount(text)
        cache.get(source, target, key)?.let {
            diagnostic("DEEPL_CACHE_HIT area=${regionIndex + 1} sourceChars=$chars")
            return Result(it, true)
        }
        val id = ++requestSequence
        val started = elapsedMillis()
        diagnostic("DEEPL_REQUEST id=$id area=${regionIndex + 1} $source->$target sourceChars=$chars")
        val translated = client(apiKey).translateWithUsage(text, source, target, context)
        diagnostic("DEEPL_RESPONSE id=$id latencyMs=${elapsedMillis() - started} billedChars=${translated.billedCharacters ?: "unknown"}")
        cache.put(source, target, key, translated.text)
        return Result(translated.text, false)
    }
}

/** Java's `String.codePointCount(0, length)`: a surrogate pair counts once, an unpaired surrogate once. */
fun codePointCount(text: String): Int {
    var count = 0
    var index = 0
    while (index < text.length) {
        index += if (text[index].isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) 2 else 1
        count++
    }
    return count
}
