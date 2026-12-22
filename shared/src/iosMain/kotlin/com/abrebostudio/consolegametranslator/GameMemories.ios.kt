package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ExperimentalForeignApi
import platform.darwin.DISPATCH_QUEUE_PRIORITY_HIGH
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

/** A prepared game's identity: versions and languages never mix (the app's GameTranslationMemoryKey). */
data class GameMemoryKey(val gameId: String, val sourceLanguage: String, val targetLanguage: String, val contentKey: String)

/**
 * Keeps recently prepared indexes, not JSON strings (the app's GameTranslationMemoryCache, Android): at most
 * [maxEntries] games and [maxBytes]; a larger game is only weakly kept. Main thread only.
 */
@OptIn(ExperimentalNativeApi::class)
class GameMemoryCache(private val maxEntries: Int = 2, private val maxBytes: Long = 64L * 1024 * 1024) {
    private val entries = LinkedHashMap<GameMemoryKey, GameTranslationMemory>()
    private var retainedBytes = 0L
    private var largeKey: GameMemoryKey? = null
    private var largeMemory: WeakReference<GameTranslationMemory>? = null

    fun get(key: GameMemoryKey): GameTranslationMemory? {
        val memory = entries.remove(key)
        if (memory != null) { entries[key] = memory; return memory } // Most recently used last.
        return largeMemory?.get()?.takeIf { largeKey == key }
    }

    fun put(key: GameMemoryKey, memory: GameTranslationMemory) {
        require(key.gameId == memory.gameId && key.sourceLanguage == memory.sourceLanguage && key.targetLanguage == memory.targetLanguage)
        entries.remove(key)?.let { retainedBytes -= it.estimatedRetainedBytes }
        if (memory.estimatedRetainedBytes > maxBytes || maxEntries <= 0) {
            entries.clear()
            retainedBytes = 0
            largeKey = key.takeIf { maxEntries > 0 }
            largeMemory = if (maxEntries > 0) WeakReference(memory) else null
            return
        }
        largeKey = null
        largeMemory = null
        entries[key] = memory
        retainedBytes += memory.estimatedRetainedBytes
        val iterator = entries.entries.iterator()
        while ((entries.size > maxEntries || retainedBytes > maxBytes) && iterator.hasNext()) {
            retainedBytes -= iterator.next().value.estimatedRetainedBytes
            iterator.remove()
        }
    }

    fun removeGame(gameId: String, source: String? = null, target: String? = null) {
        fun matches(key: GameMemoryKey) = key.gameId == gameId &&
            (source == null || key.sourceLanguage == source) && (target == null || key.targetLanguage == target)
        if (largeKey?.let(::matches) == true) {
            largeKey = null
            largeMemory = null
        }
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (matches(entry.key)) {
                retainedBytes -= entry.value.estimatedRetainedBytes
                iterator.remove()
            }
        }
    }
}

/**
 * The selected game's translation pack on iOS: the channel methods `setGameTranslationMemory`,
 * `activateCachedGameTranslationMemory`, `commitGameTranslationSelection` (its check) and
 * `forgetGameTranslationMemory`, with the same arguments, answers and error codes as RemotePlayController.kt.
 * Packs are read and parsed off the main thread; everything else runs on the main thread (Swift calls it there).
 * iOS has no disk index yet (SnapshotOutput), so an app start reads the pack again.
 */
@OptIn(ExperimentalForeignApi::class)
class IosGameMemories(private val cacheRoot: String) {
    private val cache = GameMemoryCache()
    @Volatile private var generation = 0
    @Volatile var selected: GameTranslationMemory? = null
        private set
    var selectedKey: GameMemoryKey? = null
        private set
    /** Told every time the selected game changes (the OCR controller, 3e). */
    var onSelectionChanged: ((GameTranslationMemory?) -> Unit)? = null

    private fun keyOf(arguments: Map<Any?, *>?): GameMemoryKey? {
        fun text(name: String) = (arguments?.get(name) as? String)?.takeIf { it.isNotBlank() }
        return GameMemoryKey(text("gameId") ?: return null, text("sourceLanguage") ?: return null,
            text("targetLanguage") ?: return null, text("contentKey") ?: return null)
    }

    private fun apply(memory: GameTranslationMemory?, key: GameMemoryKey?) {
        selected = memory
        selectedKey = key
        onSelectionChanged?.invoke(memory)
    }

    private fun loaded(memory: GameTranslationMemory?): Map<String, Any?> = mapOf(
        "loaded" to (memory != null), "entryCount" to (memory?.entryCount ?: 0), "gameProfile" to memory?.gameProfileJson)

    /**
     * `setGameTranslationMemory`. [reply] gets the answer: a value, or an error code and message (FlutterError);
     * always on the main thread. [progress]: how much of the pack is prepared, 0..99 ([PackProgress]), before that
     * and only while this request is still the wanted one; main thread too.
     */
    fun load(arguments: Map<Any?, *>?, progress: (percent: Int) -> Unit, reply: (value: Map<String, Any?>?, errorCode: String?, errorMessage: String?) -> Unit) {
        val gameId = arguments?.get("gameId") as? String
        val source = arguments?.get("sourceLanguage") as? String
        val target = arguments?.get("targetLanguage") as? String
        val json = arguments?.get("json") as? String
        val filePath = arguments?.get("filePath") as? String
        if (gameId.isNullOrBlank() || source.isNullOrBlank() || target.isNullOrBlank() || (json == null && filePath == null)) {
            generation++
            apply(null, null)
            reply(mapOf("loaded" to false, "entryCount" to 0), null, null)
            return
        }
        val key = keyOf(arguments)
        val cached = if (key == null) null else selected?.takeIf { selectedKey == key } ?: cache.get(key)
        if (cached != null) {
            generation++
            if (cached !== selected || selectedKey != key) apply(cached, key)
            reply(loaded(cached), null, null)
            return
        }
        val request = ++generation
        val sha256 = arguments["sha256"] as? String ?: ""
        val bytes = (arguments["bytes"] as? Number)?.toLong() ?: 0L
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_HIGH.toLong(), 0u)) {
            var memory: GameTranslationMemory? = null
            var failure: String? = null
            if (request == generation) {
                try {
                    val text = json ?: IosGameTranslationPackFile.readJson(cacheRoot, filePath!!, sha256, bytes)
                    memory = GameTranslationMemory.parse(gameId, source, target, text, PackProgress { percent ->
                        onMain { if (request == generation) progress(percent) }
                    })
                    // The session's first line does not wait for what the pack prepares on first use.
                    memory.warmUp()
                } catch (error: Throwable) {
                    failure = error.message ?: "Oyun çeviri dosyası okunamadı."
                }
            }
            onMain {
                when {
                    request != generation || (memory == null && failure == null) ->
                        reply(mapOf("loaded" to false, "entryCount" to 0), null, null)
                    memory == null -> reply(null, "GAME_TRANSLATION_MEMORY_INVALID", failure)
                    else -> {
                        if (key != null) cache.put(key, memory)
                        apply(memory, key)
                        reply(loaded(memory), null, null)
                    }
                }
            }
        }
    }

    fun activateCached(arguments: Map<Any?, *>?): Map<String, Any?> {
        generation++
        val key = keyOf(arguments)
        val memory = if (key == null) null else selected?.takeIf { selectedKey == key } ?: cache.get(key)
        if (memory != null && (memory !== selected || key != selectedKey)) apply(memory, key)
        return loaded(memory) + ("cacheHit" to (memory != null))
    }

    /** `commitGameTranslationSelection`: null when [arguments] name the game that is ready, else the error code. */
    fun commitError(arguments: Map<Any?, *>?): String? {
        val key = keyOf(arguments)
        val packId = arguments?.get("packId") as? String
        return if (key == null || key != selectedKey || selected == null ||
            packId == null || !PACK_ID.matches(packId)) "GAME_SELECTION_NOT_READY" else null
    }

    fun forget(arguments: Any?) {
        val map = arguments as? Map<*, *>
        val gameId = (map?.get("gameId") as? String) ?: arguments as? String
        val source = map?.get("sourceLanguage") as? String
        val target = map?.get("targetLanguage") as? String
        if (gameId.isNullOrBlank()) return
        generation++
        cache.removeGame(gameId, source, target)
        val current = selected
        if (current != null && current.gameId == gameId && (source == null || source == current.sourceLanguage) &&
            (target == null || target == current.targetLanguage)) apply(null, null)
    }

    private fun onMain(work: () -> Unit) {
        dispatch_async(dispatch_get_main_queue()) { work() }
    }

    private companion object {
        val PACK_ID = Regex("[a-z0-9][a-z0-9_-]{0,111}")
    }
}
