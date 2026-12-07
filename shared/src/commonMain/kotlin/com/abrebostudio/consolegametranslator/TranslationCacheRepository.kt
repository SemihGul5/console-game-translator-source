package com.abrebostudio.consolegametranslator

/**
 * One pair of caches for UI management and the live translators, using the existing file names. Shared since the
 * iOS translation cache (stage 4); files and streams stay on the platform (Android: `TranslationCacheFiles.kt`,
 * iOS: `IosTranslationCaches`). [lock] guards the whole repository where `@Synchronized` does not (iOS); the
 * caches take the same lock.
 */
class TranslationCacheRepository(
    val deepL: DeepLTranslationCache,
    val gemini: DeepLTranslationCache,
    initialPolicy: TranslationCachePolicy = TranslationCachePolicy(),
    private val clock: () -> Long,
    private val lock: TranslationCacheLock? = null,
) {
    var policy = initialPolicy; private set
    private val caches get() = mapOf("deepl" to deepL, "gemini" to gemini)

    private fun <T> guarded(work: () -> T): T = if (lock == null) work() else lock.locked(work)

    @Synchronized fun statistics(): Map<String, Any> = guarded {
        mapOf(
            "policy" to policy.toMap(),
            "providers" to caches.map { (provider, cache) -> mapOf("provider" to provider) + cache.statistics() },
        )
    }

    @Synchronized fun configure(next: TranslationCachePolicy): Unit = guarded {
        if (next == policy) return@guarded
        val previous = policy
        val old = caches.mapValues { it.value.snapshot() }
        try {
            caches.values.forEach { it.configure(next) }
            policy = next
        } catch (error: Exception) {
            caches.forEach { (name, cache) -> runCatching { cache.configure(previous); cache.replace(old.getValue(name)) } }
            throw error
        }
    }

    @Synchronized fun clear(provider: String): Unit = guarded {
        (caches[provider] ?: error("Invalid provider")).replace(emptyList())
    }

    @Synchronized fun export(output: (String) -> Unit): Unit = guarded {
        val rows = caches.asSequence().flatMap { (name, cache) ->
            cache.snapshot().asSequence().map { TranslationCacheBackup.Row(name, it) }
        }
        TranslationCacheBackup.write(output, rows, clock())
    }

    /** Email-sized sample; full user backups remain available separately. */
    @Synchronized fun contribution(output: (String) -> Unit): Int = guarded {
        val rows = caches.flatMap { (name, cache) ->
            cache.snapshot().map { TranslationCacheBackup.Row(name, it) }
        }.sortedByDescending { it.entry.at }.asSequence()
        TranslationCacheBackup.write(output, rows, clock(), maxRows = 5000, maxBytes = 5L * 1024 * 1024)
    }

    /** The caller checks the file size first ([TranslationCacheBackup.MAX_FILE_BYTES]). */
    @Synchronized fun preview(read: () -> Int): TranslationCacheBackup.Report = guarded {
        TranslationCacheBackup.scan(read, clock(), policy.maxAgeMs)
    }

    /** The caller checks the file size first ([TranslationCacheBackup.MAX_FILE_BYTES]). */
    @Synchronized fun importFile(read: () -> Int): TranslationCacheBackup.Report = guarded {
        val old = caches.mapValues { it.value.snapshot() }
        val buffers = old.mapValues { (_, rows) -> MergeBuffer(policy, rows) }
        // Parsing and building both bounded results completes before the first write.
        val report = TranslationCacheBackup.scan(read, clock(), policy.maxAgeMs) { row ->
            buffers.getValue(row.provider).add(row.entry)
        }
        try {
            caches.forEach { (name, cache) -> cache.replace(buffers.getValue(name).rows()) }
        } catch (error: Exception) {
            caches.forEach { (name, cache) -> runCatching { cache.replace(old.getValue(name)) } }
            throw error
        }
        report
    }

    private class MergeBuffer(private val policy: TranslationCachePolicy, initial: List<DeepLTranslationCache.Entry>) {
        private val entries = LinkedHashMap<String, Pair<DeepLTranslationCache.Entry, Int>>()
        private var bytes = 0L
        init { initial.forEach(::add) }
        fun add(entry: DeepLTranslationCache.Entry) {
            val id = "${entry.source}\u0000${entry.target}\u0000${entry.key}"
            val old = entries[id]
            if (old != null && old.first.at >= entry.at) return
            val size = entry.row().encodeToByteArray().size + 1
            if (size > policy.maxBytes) return
            if (old != null) { entries.remove(id); bytes -= old.second }
            entries[id] = entry to size; bytes += size
            while (entries.size > policy.maxEntries || bytes > policy.maxBytes) {
                val iterator = entries.entries.iterator()
                bytes -= iterator.next().value.second
                iterator.remove()
            }
        }
        fun rows(): List<DeepLTranslationCache.Entry> = entries.values.map { it.first }
    }
}
