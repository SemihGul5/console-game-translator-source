package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import kotlin.test.*

/** The translation cache journal on iOS files (IosTranslationJournal): Android's file steps and bytes. */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
class IosTranslationJournalTest {
    private val directory = NSTemporaryDirectory() + "journal-test-${systemNanoTime()}/cache"
    private val path = "$directory/deepl_translations_v1.jsonl"

    @AfterTest fun clean() {
        NSFileManager.defaultManager.removeItemAtPath(directory.substringBeforeLast('/'), null)
    }

    private fun read(file: String) = NSString.stringWithContentsOfFile(file, NSUTF8StringEncoding, null)

    @Test fun rowsAreAppendedCompactedAndReadBackAsOnAndroid() {
        var now = 1_000L
        val cache = DeepLTranslationCache(IosTranslationJournal(path), maxEntries = 3, maxBytes = 2_048, clock = { now })
        cache.put("en", "tr", "hello/there", "Merhaba")
        assertEquals(DeepLTranslationCache.Entry("en", "tr", "hello/there", "Merhaba", 1_000L).row() + "\n", read(path))
        assertEquals("Merhaba", DeepLTranslationCache(IosTranslationJournal(path), clock = { now }).get("en", "tr", "hello/there"))
        for (i in 1..6) { now++; cache.put("en", "tr", "line $i", "Satır $i") }
        // Compaction rewrote the journal through .tmp/.bak and left neither behind.
        assertFalse(NSFileManager.defaultManager.fileExistsAtPath("$path.tmp"))
        assertFalse(NSFileManager.defaultManager.fileExistsAtPath("$path.bak"))
        val reopened = DeepLTranslationCache(IosTranslationJournal(path), maxEntries = 3, maxBytes = 2_048, clock = { now })
        assertNull(reopened.get("en", "tr", "line 1"))
        assertEquals("Satır 6", reopened.get("en", "tr", "line 6"))
        assertEquals(read(path)!!.encodeToByteArray().size.toLong(), reopened.statistics()["bytes"])
    }

    @Test fun aBackupLeftByAnInterruptedCompactionIsRestored() {
        DeepLTranslationCache(IosTranslationJournal(path), clock = { 5L }).put("en", "tr", "hello", "Merhaba")
        NSFileManager.defaultManager.moveItemAtPath(path, toPath = "$path.bak", error = null)
        assertEquals("Merhaba", DeepLTranslationCache(IosTranslationJournal(path), clock = { 5L }).get("en", "tr", "hello"))
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath(path))
    }

    @Test fun brokenLinesAreSkippedAndCrLfLinesRead() {
        val row = DeepLTranslationCache.Entry("en", "tr", "hello", "Merhaba", 5L).row()
        NSFileManager.defaultManager.createDirectoryAtPath(directory, true, null, null)
        (("not json\r\n{\"v\":2}\n$row\r\n") as NSString).writeToFile(path, true, NSUTF8StringEncoding, null)
        assertEquals("Merhaba", DeepLTranslationCache(IosTranslationJournal(path), clock = { 5L }).get("en", "tr", "hello"))
    }
}
