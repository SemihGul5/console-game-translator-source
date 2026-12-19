package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * DeepL and the local models never answer for each other, for any language (user report, December 2026: DeepL and
 * Model B gave the same Persian text). DeepL's answers are cached per provider and language pair; the controllers'
 * in-memory cache holds one engine's and one pair's lines only; a language DeepL refuses is said plainly, never
 * replaced by another engine's text.
 */
class TranslationEngineSeparationTest {
    private class Journal : TranslationJournalFiles {
        var text: String? = null
        private var temporary: String? = null
        override fun restoreBackupIfMissing() = Unit
        override fun exists() = text != null
        override fun length() = text?.encodeToByteArray()?.size?.toLong() ?: 0L
        override fun forEachLine(read: (String) -> Unit) = text.orEmpty().split('\n').filter { it.isNotEmpty() }.forEach(read)
        override fun makeDirectories() = Unit
        override fun append(text: String) { this.text = this.text.orEmpty() + text }
        override fun writeTemporary(rows: List<String>) { temporary = rows.joinToString("") }
        override fun commitTemporary() { text = temporary; temporary = null }
    }

    private class Transport(val answer: (String?) -> String) : DeepLTransport {
        val bodies = mutableListOf<String?>()
        override fun request(url: String, apiKey: String, body: String?): String { bodies.add(body); return answer(body) }
    }

    /** The app's languages and a few of DeepL's newer ones. */
    private val targets = listOf("tr", "en-us", "ar", "th", "hu", "fa", "he", "vi", "ur", "sw")

    @Test fun deepLIsAskedForTheChosenTargetLanguageWhateverItIs() {
        for (target in targets) {
            val transport = Transport { """{"translations":[{"text":"[$target]","billed_characters":5}]}""" }
            assertEquals("[$target]", DeepLClient("key:fx", transport).translate("Hello", "en", target))
            assertTrue(transport.bodies.single()!!.contains("\"target_lang\":\"${target.uppercase()}\""), target)
        }
    }

    @Test fun aLanguageDeepLRefusesIsSaidPlainlyAndNeverRetried() {
        for (target in targets) {
            val transport = Transport { throw DeepLClient.errorForStatus(400) }
            val error = assertFailsWith<DeepLException> { DeepLClient("key:fx", transport).translate("Hello", "en", target) }
            assertEquals("DEEPL_LANGUAGE", error.code)
            assertEquals(Long.MAX_VALUE, error.retryDelayMs, "a refused language is never retried by itself")
            assertTrue(error.message!!.contains("hedef dile çeviri yapmıyor"), error.message)
        }
        // Other failures keep their own codes.
        val auth = assertFailsWith<DeepLException> {
            DeepLClient("key:fx", Transport { throw DeepLClient.errorForStatus(403) }).translate("Hello", "en", "fa")
        }
        assertEquals("DEEPL_AUTH", auth.code)
    }

    @Test fun deepLCacheEntriesBelongToTheirLanguagePairAndProvider() {
        val deepL = DeepLTranslationCache(Journal(), clock = { 1_000L })
        val gemini = DeepLTranslationCache(Journal(), clock = { 1_000L })
        val key = canonicalTranslationKey("Hello there")
        for (target in targets) deepL.put("en", target, key, "deepl:$target")
        for (target in targets) assertEquals("deepl:$target", deepL.get("en", target, key))
        assertNull(deepL.get("tr", "fa", key))
        // Another provider's cache knows nothing of it.
        for (target in targets) assertNull(gemini.get("en", target, key))
        // Each call of the engine uses its own pair: no call for a cached pair, one for a new one.
        var calls = 0
        val engine = DeepLTranslationEngine(deepL, client = { k ->
            calls++; DeepLClient(k, Transport { """{"translations":[{"text":"new"}]}""" })
        })
        assertEquals(DeepLTranslationEngine.Result("deepl:fa", true), engine.translate("en", "fa", key, "Hello there", "key:fx", 0))
        assertEquals(0, calls)
        assertEquals(DeepLTranslationEngine.Result("new", false), engine.translate("en", "ps", key, "Hello there", "key:fx", 0))
        assertEquals(1, calls)
    }

    @Test fun theInMemoryCacheHoldsOneEngineAndOneLanguagePair() {
        var engine = "mlkit"
        var source = "en"
        var target = "fa"
        val cache = ScopedTranslationCache({ translationCacheScope(engine, source, target) }, LinkedHashMap())
        val key = canonicalTranslationKey("Where are you going?")
        cache[key] = "Model B"
        assertEquals("Model B", cache[key])
        engine = "deepl"
        assertNull(cache[key], "Model B's line must not be shown as DeepL's")
        assertFalse(cache.containsKey(key))
        cache[key] = "DeepL"
        engine = "mlkit"
        assertNull(cache[key])
        // A late Model B result written after the switch stays in Model B's scope only.
        cache[key] = "late Model B"
        engine = "deepl"
        assertTrue(cache.isEmpty())
        // Same engine, other language: a new scope too, for any language.
        for (next in targets) {
            target = next
            assertNull(cache[key], next)
            cache[key] = "deepl:$next"
            assertEquals(1, cache.size)
        }
        source = "ja"
        assertEquals(0, cache.size)
    }
}
