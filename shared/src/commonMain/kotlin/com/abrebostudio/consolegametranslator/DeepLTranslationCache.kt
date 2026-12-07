package com.abrebostudio.consolegametranslator

/**
 * The cache journal's file and its siblings, as the platform stores them (Android: java.io.File in the app's files;
 * iOS: NSFileManager). Only file I/O: what the journal holds, its row format and its limits are
 * [DeepLTranslationCache]'s. Rows are UTF-8 text lines.
 */
interface TranslationJournalFiles {
    /** A `.bak` left by an interrupted compaction becomes the journal again when the journal itself is missing. */
    fun restoreBackupIfMissing()
    fun exists(): Boolean
    /** The journal's size in bytes; 0 when it is missing. */
    fun length(): Long
    fun forEachLine(read: (String) -> Unit)
    fun makeDirectories()
    fun append(text: String)
    /** Writes [rows] (each ending in a line break) to the `.tmp` sibling. */
    fun writeTemporary(rows: List<String>)
    /** Puts the `.tmp` file in the journal's place through a `.bak` copy; throws (journal kept) when that fails. */
    fun commitTemporary()
}

/**
 * A lock around [DeepLTranslationCache]'s methods where `@Synchronized` does not lock (iOS: a recursive lock, as the
 * methods call each other). Android passes none: its `@Synchronized` methods lock as before.
 */
interface TranslationCacheLock {
    fun <T> locked(work: () -> T): T
}

/**
 * Bounded local journal. Only successful translations are retained; keys never enter it. Shared since 3e-4: the
 * same rows, limits and compaction on both platforms; a row is written as Android's org.json wrote it
 * ([androidJsonText]), so a journal reads the same everywhere.
 */
class DeepLTranslationCache(
    private val files: TranslationJournalFiles,
    private var maxEntries: Int = 50_000,
    private var maxBytes: Long = 32L * 1024 * 1024,
    private val clock: () -> Long,
    private var maxAgeMs: Long = 90L * 24 * 60 * 60 * 1000,
    private val lock: TranslationCacheLock? = null,
) {
    data class Entry(val source: String, val target: String, val key: String,
        val translated: String, val at: Long) {
        /** The journal row without its line break: `{"v":1,"source":…,"target":…,"key":…,"translation":…,"at":…}`. */
        fun row(): String = androidJsonText(linkedMapOf("v" to 1, "source" to source, "target" to target,
            "key" to key, "translation" to translated, "at" to at))
    }
    private val entries: MutableMap<String, Entry> = boundedLinkedMap({ maxEntries }, 128, accessOrder = true)
    private var loaded = false
    private var journalRows = 0
    private fun id(source: String, target: String, key: String) = "$source\u0000$target\u0000$key"

    private fun <T> guarded(work: () -> T): T = if (lock == null) work() else lock.locked(work)

    @Synchronized fun get(source: String, target: String, key: String): String? = guarded {
        load()
        val id = id(source, target, key)
        val entry = entries[id] ?: return@guarded null
        if (clock() - entry.at > maxAgeMs || entry.at > clock()) { entries.remove(id); return@guarded null }
        entry.translated
    }

    /** OCR can reuse the loaded cache without doing file I/O on its executor. */
    @Synchronized fun getIfLoaded(source: String, target: String, key: String): String? = guarded {
        if (loaded) get(source, target, key) else null
    }

    @Synchronized fun put(source: String, target: String, key: String, translation: String): Unit = guarded {
        load()
        if (translation.isBlank() || key.isBlank()) return@guarded
        val entry = Entry(source, target, key, translation, clock())
        val row = entry.row() + "\n"
        if (row.encodeToByteArray().size > maxBytes / 4) return@guarded
        entries[id(source, target, key)] = entry
        // Disk failure must not turn an already paid, successful translation into a retry.
        runCatching {
            files.makeDirectories()
            if (files.length() + row.encodeToByteArray().size > maxBytes || journalRows >= maxEntries * 2) {
                compact()
            } else {
                files.append(row)
                journalRows++
            }
        }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        files.restoreBackupIfMissing()
        if (!files.exists() || files.length() > maxBytes) return
        runCatching {
            files.forEachLine { line ->
                journalRows++
                runCatching {
                    val row = parseJsonObject(line)
                    if (AndroidJson.optInt(row, "v") != 1) return@runCatching
                    val entry = Entry(AndroidJson.getString(row, "source"), AndroidJson.getString(row, "target"),
                        AndroidJson.getString(row, "key"), AndroidJson.getString(row, "translation"),
                        AndroidJson.getLong(row, "at"))
                    if (entry.key.isNotBlank() && entry.translated.isNotBlank() && clock() - entry.at in 0..maxAgeMs) {
                        entries[id(entry.source, entry.target, entry.key)] = entry
                    }
                }
            }
        }
    }

    private fun compact() {
        var bytes = 0L
        val rows = mutableListOf<String>()
        // Most recently used entries fit first when the byte cap is reached.
        for (entry in entries.values.toList().asReversed()) {
            if (clock() - entry.at !in 0..maxAgeMs) continue
            val row = entry.row() + "\n"
            val size = row.encodeToByteArray().size
            if (bytes + size > maxBytes) continue
            bytes += size
            rows.add(row)
        }
        files.writeTemporary(rows.asReversed())
        files.commitTemporary()
        journalRows = rows.size
    }

    @Synchronized fun snapshot(): List<Entry> = guarded {
        load()
        val now = clock()
        entries.values.filter { now - it.at in 0..maxAgeMs }
    }

    @Synchronized fun statistics(): Map<String, Any> = guarded {
        mapOf("count" to snapshot().size, "bytes" to files.length())
    }

    @Synchronized fun configure(policy: TranslationCachePolicy): Unit = guarded {
        load() // Read with the old byte cap before applying a smaller one.
        val previous = Triple(maxEntries, maxBytes, maxAgeMs)
        val oldRows = entries.values.toList()
        try {
            maxEntries = policy.maxEntries
            maxBytes = policy.maxBytes
            maxAgeMs = policy.maxAgeMs
            replace(snapshot())
        } catch (error: Exception) {
            maxEntries = previous.first; maxBytes = previous.second; maxAgeMs = previous.third
            entries.clear(); oldRows.forEach { entries[id(it.source, it.target, it.key)] = it }
            throw error
        }
    }

    /** Management operations report disk failures instead of silently claiming a saved import. */
    @Synchronized fun replace(rows: List<Entry>): Unit = guarded {
        load()
        val previous = entries.values.toList()
        entries.clear()
        rows.forEach { entries[id(it.source, it.target, it.key)] = it }
        try {
            files.makeDirectories()
            compact()
            // Match the durable, bounded set, including evictions caused by the byte limit.
            entries.clear(); loaded = false; journalRows = 0
            load()
        } catch (error: Exception) {
            entries.clear(); previous.forEach { entries[id(it.source, it.target, it.key)] = it }
            throw error
        }
    }
}
