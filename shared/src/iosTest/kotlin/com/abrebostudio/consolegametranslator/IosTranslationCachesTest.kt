package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import kotlin.test.*

/** The iOS translation cache on real files (IosTranslationCaches): backups, limits and clearing, as on Android. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosTranslationCachesTest {
    private val root = NSTemporaryDirectory() + "caches-test-${systemNanoTime()}"

    @AfterTest fun clean() {
        NSFileManager.defaultManager.removeItemAtPath(root, null)
    }

    private fun read(file: String) = NSString.stringWithContentsOfFile(file, NSUTF8StringEncoding, null)

    private fun write(file: String, text: String) {
        NSFileManager.defaultManager.createDirectoryAtPath(root, true, null, null)
        assertTrue(NSString.create(string = text).writeToFile(file, true, NSUTF8StringEncoding, null))
    }

    @Test fun aBackupGoesOutAndComesBackIntoAnotherDevicesCaches() {
        val source = IosTranslationCaches("$root/source", null)
        source.repository.deepL.put("en", "tr", "hello", "Merhaba\nÇıkış 😀")
        source.repository.gemini.put("en", "ar", "hello", "مرحبا بك")
        val backup = "$root/backup.jsonl"
        assertEquals(true, source.export(backup).value)
        val text = read(backup)!!
        assertTrue(text.startsWith("{\"format\":\"anlaoyna-translation-cache\",\"version\":1,\"exportedAt\":"))
        assertTrue(text.contains(GeminiClient.MODEL))

        val target = IosTranslationCaches("$root/target", null)
        val preview = target.preview(backup)
        assertNull(preview.code)
        assertEquals(mapOf("valid" to 2, "expired" to 0, "duplicates" to 0), preview.value)
        assertNull(target.repository.deepL.get("en", "tr", "hello"))
        assertEquals(mapOf("valid" to 2, "expired" to 0, "duplicates" to 0), target.importFile(backup).value)
        assertEquals("Merhaba\nÇıkış 😀", target.repository.deepL.get("en", "tr", "hello"))
        // The journals on disk hold the import: a new start reads it.
        assertEquals("مرحبا بك", IosTranslationCaches("$root/target", null).repository.gemini.get("en", "ar", "hello"))
    }

    @Test fun aDamagedOrForeignFileChangesNothing() {
        val target = IosTranslationCaches("$root/target", null)
        target.repository.deepL.put("en", "tr", "old", "Eski")
        val file = "$root/bad.jsonl"
        for (text in listOf("not a backup\n", "{\"format\":\"anlaoyna-translation-cache\",\"version\":2,\"exportedAt\":1}\n")) {
            write(file, text)
            assertEquals("CACHE_OPERATION", target.preview(file).code)
            assertEquals("CACHE_OPERATION", target.importFile(file).code)
        }
        assertEquals("CACHE_OPERATION", target.importFile("$root/missing.jsonl").code)
        assertEquals("Eski", target.repository.deepL.get("en", "tr", "old"))
    }

    @Test fun limitsAreKeptClearedAndRestoredAsTheScreenAsks() {
        val caches = IosTranslationCaches("$root/caches", mapOf("maxEntries" to 1000, "days" to 30, "maxMiB" to 4))
        assertEquals(TranslationCachePolicy(1000, 30, 4), caches.repository.policy)
        val bad = caches.configure(mapOf("maxEntries" to 1, "days" to 30, "maxMiB" to 4))
        assertEquals("CACHE_OPERATION", bad.code)
        assertEquals(TranslationCachePolicy(1000, 30, 4), caches.repository.policy)
        assertEquals(mapOf("maxEntries" to 2000, "days" to 60, "maxMiB" to 8),
            caches.configure(mapOf("maxEntries" to 2000, "days" to 60, "maxMiB" to 8)).value)
        assertEquals(TranslationCachePolicy().toMap(), caches.reset().value)

        caches.repository.deepL.put("en", "tr", "hello", "DeepL")
        caches.repository.gemini.put("en", "tr", "hello", "Gemini")
        assertEquals(true, caches.clear("gemini").value)
        assertEquals("CACHE_OPERATION", caches.clear("hplt").code)
        assertNull(caches.repository.gemini.get("en", "tr", "hello"))
        assertEquals("DeepL", caches.repository.deepL.get("en", "tr", "hello"))
        val providers = caches.statistics()["providers"] as List<*>
        assertEquals(listOf(1, 0), providers.map { (it as Map<*, *>)["count"] })
        // A saved policy that no longer parses falls back to the defaults.
        assertEquals(TranslationCachePolicy(),
            IosTranslationCaches("$root/other", mapOf("maxEntries" to "many")).repository.policy)
    }
}
