package com.abrebostudio.consolegametranslator

class DeepLException(val code: String, message: String, val retryDelayMs: Long = 0) :
    IllegalStateException(message)

data class DeepLTranslation(val text: String, val billedCharacters: Long?)

/**
 * Sends one DeepL request (Android: HttpURLConnection, iOS: URLSession): GET [url] when [body] is null, else POST
 * [body] as JSON; `Authorization: DeepL-Auth-Key <apiKey>`, `Accept: application/json`, no redirects, no caches,
 * [DeepLClient.CONNECT_TIMEOUT_MS]/[DeepLClient.READ_TIMEOUT_MS]. Answers the 2xx body as text. A non-2xx status
 * throws [DeepLClient.errorForStatus]; any other failure the network error. Never exposes bodies, keys or URLs.
 */
interface DeepLTransport {
    fun request(url: String, apiKey: String, body: String?): String
}

/**
 * Synchronous client; callers run it on a dedicated network executor. The request bodies, answers and errors are
 * shared (3e-4); sending is the platform's [transport].
 */
class DeepLClient(apiKey: String, private val transport: DeepLTransport) {
    private val key = validateKey(apiKey)
    private val origin = if (key.endsWith(":fx")) "https://api-free.deepl.com" else "https://api.deepl.com"

    fun checkConnection() { request("/v2/usage") }

    fun usage(): Map<String, Long> = parseResponse {
        val response = parseJsonObject(request("/v2/usage"))
        val count = (response["character_count"] as? Number)?.toLong()
        val limit = (response["character_limit"] as? Number)?.toLong()
        if (count == null || limit == null || count < 0 || limit < 0) {
            throw DeepLException("DEEPL_RESPONSE", "DeepL kullanım bilgisi alınamadı. Tekrar dene.")
        }
        mapOf("characterCount" to count, "characterLimit" to limit)
    }

    fun languages(source: Boolean): List<Map<String, Any>> = parseResponse {
        val response = parseJsonArray(request("/v2/languages?type=${if (source) "source" else "target"}"))
        response.indices.map { index ->
            val row = AndroidJson.getObject(response, index)
            val code = AndroidJson.getString(row, "language").lowercase()
            mapOf("code" to code, "name" to languageDisplayName(code, "tr"),
                "englishName" to AndroidJson.getString(row, "name"), "nativeName" to languageDisplayName(code, code),
                "downloaded" to true)
        }
    }

    fun translate(text: String, source: String, target: String): String =
        translateWithUsage(text, source, target).text

    /** [context] describes where the text appears; DeepL uses it but does not translate or bill it. */
    fun translateWithUsage(text: String, source: String, target: String, context: String? = null): DeepLTranslation = parseResponse {
        val body = linkedMapOf<String, Any?>("text" to listOf(text),
            "source_lang" to source.uppercase(),
            "target_lang" to target.uppercase(),
            "split_sentences" to "nonewlines",
            "show_billed_characters" to true)
        if (!context.isNullOrBlank()) body["context"] = context
        val response = try {
            parseJsonObject(request("/v2/translate", androidJsonText(body)))
        } catch (error: DeepLException) {
            // A 400 answer to a translation is DeepL refusing the language pair, for any language:
            // said plainly, never retried and never replaced by another engine's text.
            if (error.code == "DEEPL_LANGUAGE") throw unsupportedLanguage()
            throw error
        }
        val row = AndroidJson.getObject(AndroidJson.getArray(response, "translations"), 0)
        val translated = AndroidJson.getString(row, "text")
        if (translated.isBlank()) throw DeepLException("DEEPL_RESPONSE", "DeepL çeviri yanıtı geçersiz.")
        DeepLTranslation(translated, (row["billed_characters"] as? Number)?.toLong()?.takeIf { it >= 0 })
    }

    private fun <T> parseResponse(read: () -> T): T = try {
        read()
    } catch (error: DeepLException) {
        throw error
    } catch (_: Exception) {
        throw DeepLException("DEEPL_RESPONSE", "DeepL çeviri yanıtı geçersiz.", 5_000)
    }

    private fun request(path: String, body: String? = null): String = try {
        transport.request("$origin$path", key, body)
    } catch (error: DeepLException) {
        throw error
    } catch (_: Exception) {
        // Never expose response bodies, keys, request URLs or upstream exceptions.
        throw networkError()
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 12_000

        fun validateKey(value: String): String {
            val key = value.trim()
            if (key.isEmpty() || key.length > 512 || key.any { it.isWhitespace() || it.code !in 33..126 }) {
                throw DeepLException("DEEPL_KEY_REQUIRED", "Geçerli bir DeepL API anahtarı gir.")
            }
            return key
        }

        fun unsupportedLanguage() = DeepLException("DEEPL_LANGUAGE",
            "DeepL seçilen hedef dile çeviri yapmıyor. Çeviri yapılmadı; başka bir model ya da hedef dil seç.", Long.MAX_VALUE)

        fun networkError() =
            DeepLException("DEEPL_NETWORK", "DeepL bağlantısı kurulamadı. İnternet bağlantını kontrol et.", 5_000)

        fun errorForStatus(status: Int): DeepLException = when (status) {
            401, 403 -> DeepLException("DEEPL_AUTH", "DeepL API anahtarı kabul edilmedi. Anahtarını kontrol et.", Long.MAX_VALUE)
            456 -> DeepLException("DEEPL_QUOTA", "DeepL karakter kotası doldu. DeepL hesabını kontrol et.", Long.MAX_VALUE)
            429 -> DeepLException("DEEPL_RATE_LIMIT", "DeepL istek sınırına ulaşıldı. Biraz sonra tekrar dene.", 10_000)
            400 -> DeepLException("DEEPL_LANGUAGE", "DeepL dil seçimini kontrol et.", Long.MAX_VALUE)
            else -> DeepLException("DEEPL_UNAVAILABLE", "DeepL şu anda yanıt veremiyor. Biraz sonra tekrar dene.", 5_000)
        }
    }
}
