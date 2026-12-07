package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSRecursiveLock
import platform.Foundation.timeIntervalSince1970
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite

/**
 * iOS translation cache (stage 4): the DeepL and Gemini caches of the live translators and of the cache screen,
 * with Android's file names and limits (TranslationCacheManager.kt / TranslationCacheDocuments.kt). The
 * repository and backup format are shared; this class gives them files. Swift keeps the policy (UserDefaults: it
 * cannot fail to save, unlike Android's preferences, so there is no rollback step), the
 * document picker and the "stop translating first" rule; the calls answer with [IosCloudAnswer] (Kotlin exceptions
 * never reach Swift) and block (files): call them off the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class IosTranslationCaches(directory: String, savedPolicy: Map<Any?, *>?) {
    /** The caches are used by the translators' queues and by the cache screen: a real lock on iOS. */
    val lock = object : TranslationCacheLock {
        private val lock = NSRecursiveLock()
        override fun <T> locked(work: () -> T): T {
            lock.lock()
            try { return work() } finally { lock.unlock() }
        }
    }
    private val clock: () -> Long = { (NSDate().timeIntervalSince1970 * 1000).toLong() }
    val repository: TranslationCacheRepository

    init {
        val policy = savedPolicy?.let { runCatching { TranslationCachePolicy.fromMap(it) }.getOrNull() }
            ?: TranslationCachePolicy()
        fun cache(name: String) = DeepLTranslationCache(IosTranslationJournal("$directory/$name"),
            policy.maxEntries, policy.maxBytes, clock, policy.maxAgeMs, lock)
        repository = TranslationCacheRepository(cache("deepl_translations_v1.jsonl"),
            cache("gemini_3_5_flash_lite_translations_v1.jsonl"), policy, clock, lock)
    }

    private fun answer(work: () -> Any?): IosCloudAnswer = try {
        IosCloudAnswer(work(), null, null)
    } catch (_: Throwable) {
        IosCloudAnswer(null, "CACHE_OPERATION",
            "Önbellek işlemi tamamlanamadı. Dosyayı ve kullanılabilir alanı kontrol et.")
    }

    /** `getTranslationCacheStatus` without `translationRunning` (Swift adds it). */
    fun statistics(): Map<String, Any> = repository.statistics()

    /** The new limits; on success the policy map for Swift to save. */
    fun configure(policy: Map<Any?, *>): IosCloudAnswer = answer {
        repository.configure(TranslationCachePolicy.fromMap(policy))
        repository.policy.toMap()
    }

    fun reset(): IosCloudAnswer = answer {
        repository.configure(TranslationCachePolicy())
        repository.policy.toMap()
    }

    fun clear(provider: String): IosCloudAnswer = answer { repository.clear(provider); true }

    /** The whole cache as a backup file at [path]. */
    fun export(path: String): IosCloudAnswer = answer {
        val file = fopen(path, "wb") ?: error("Backup not writable")
        var failed = false
        try {
            repository.export { text ->
                val bytes = text.encodeToByteArray()
                if (bytes.isNotEmpty()) {
                    val written = bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.convert(), file) }
                    if (written != bytes.size.toULong()) { failed = true; error("Backup not written") }
                }
            }
        } finally {
            if (fclose(file) != 0 && !failed) error("Backup not closed")
        }
        true
    }

    /** Counts in the backup at [path]; nothing changes. */
    fun preview(path: String): IosCloudAnswer = answer { read(path) { repository.preview(it) }.toMap() }

    /** Merges the backup at [path] into the caches; all or nothing. */
    fun importFile(path: String): IosCloudAnswer = answer { read(path) { repository.importFile(it) }.toMap() }

    private fun <T> read(path: String, work: (() -> Int) -> T): T {
        val size = (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? Number)
            ?.toLong() ?: error("Backup unreadable")
        require(size <= TranslationCacheBackup.MAX_FILE_BYTES)
        val file = fopen(path, "rb") ?: error("Backup unreadable")
        try {
            val buffer = ByteArray(64 * 1024)
            var length = 0
            var position = 0
            val reader = StrictUtf8Reader {
                if (position == length) {
                    length = buffer.usePinned { fread(it.addressOf(0), 1u, buffer.size.convert(), file) }.toInt()
                    position = 0
                }
                if (length <= 0) -1 else buffer[position++].toInt() and 0xFF
            }
            return work(reader::read)
        } finally {
            fclose(file)
        }
    }
}
