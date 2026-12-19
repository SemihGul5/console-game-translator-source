package com.abrebostudio.consolegametranslator

/**
 * The OCR controllers' in-memory translations, keyed by the English line's
 * [canonicalTranslationKey] alone. It holds the translations of one engine and
 * one language pair: when [scope] (engine, source, target) changes, the old
 * entries are dropped before anything is read or written, so a line Model B
 * translated can never be shown as DeepL's (or the reverse), for any language.
 * The controllers also clear it when the engine changes; this makes it hold
 * even for a result that arrives after the switch.
 */
class ScopedTranslationCache(
    private val scope: () -> String,
    private val backing: MutableMap<String, String>,
) : MutableMap<String, String> {
    private var current: String? = null

    private fun fresh(): MutableMap<String, String> {
        val now = scope()
        if (now != current) {
            backing.clear()
            current = now
        }
        return backing
    }

    override val size: Int get() = fresh().size
    override fun isEmpty(): Boolean = fresh().isEmpty()
    override fun containsKey(key: String): Boolean = fresh().containsKey(key)
    override fun containsValue(value: String): Boolean = fresh().containsValue(value)
    override fun get(key: String): String? = fresh()[key]
    override val keys: MutableSet<String> get() = fresh().keys
    override val values: MutableCollection<String> get() = fresh().values
    override val entries: MutableSet<MutableMap.MutableEntry<String, String>> get() = fresh().entries
    override fun put(key: String, value: String): String? = fresh().put(key, value)
    override fun putAll(from: Map<out String, String>) = fresh().putAll(from)
    override fun remove(key: String): String? = fresh().remove(key)
    override fun clear() = fresh().clear()
}

/** The scope of [ScopedTranslationCache]: engine and language pair. */
fun translationCacheScope(engine: String, source: String, target: String) = "$engine\u0000$source\u0000$target"
