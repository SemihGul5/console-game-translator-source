package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared translation cache repository and backup format (stage 4, for iOS), on both platforms: the same rules
 * as Android's TranslationCacheRepositoryTest (which still runs on Android's files), over in-memory journals and
 * text, and the backup text itself, which both platforms must write byte for byte.
 */
class TranslationCacheSharedTest {
    private class MemoryJournal : TranslationJournalFiles {
        var text: String? = null
        var temporary: String? = null
        override fun restoreBackupIfMissing() = Unit
        override fun exists() = text != null
        override fun length() = text?.encodeToByteArray()?.size?.toLong() ?: 0L
        override fun forEachLine(read: (String) -> Unit) =
            text.orEmpty().split('\n').filter { it.isNotEmpty() }.forEach(read)
        override fun makeDirectories() = Unit
        override fun append(text: String) { this.text = this.text.orEmpty() + text }
        override fun writeTemporary(rows: List<String>) { temporary = rows.joinToString("") }
        override fun commitTemporary() { text = temporary; temporary = null }
    }

    private var now = 100_000L
    private val day = 24L * 60 * 60 * 1000

    private class Files(val deepL: MemoryJournal = MemoryJournal(), val gemini: MemoryJournal = MemoryJournal())

    private fun repository(files: Files = Files(), policy: TranslationCachePolicy = TranslationCachePolicy()) =
        TranslationCacheRepository(
            DeepLTranslationCache(files.deepL, policy.maxEntries, policy.maxBytes, { now }, policy.maxAgeMs),
            DeepLTranslationCache(files.gemini, policy.maxEntries, policy.maxBytes, { now }, policy.maxAgeMs),
            policy, { now })

    private fun TranslationCacheRepository.backupText(): String = buildString { export { append(it) } }

    /** Reads [text] as UTF-16 units, as a Reader would. */
    private fun reader(text: String): () -> Int {
        var at = 0
        return { if (at < text.length) text[at++].code else -1 }
    }

    /** Reads [text] through its UTF-8 bytes and the strict decoder, as iOS reads a file. */
    private fun utf8Reader(text: String): () -> Int {
        val bytes = text.encodeToByteArray()
        var at = 0
        val decoder = StrictUtf8Reader { if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1 }
        return decoder::read
    }

    @Test fun theBackupIsWrittenAsAndroidWroteIt() {
        now = 1_700_000_000_000L
        val source = repository()
        source.deepL.put("en", "tr", "a/b \"q\"\ttab", "Çıkış şu köşede 😀 </script>")
        now += 5
        source.gemini.put("en", "ar", "hello", "مرحبا بك")
        now += 118
        assertEquals(
            "{\"format\":\"anlaoyna-translation-cache\",\"version\":1,\"exportedAt\":1700000000123}\n" +
                "{\"provider\":\"deepl\",\"model\":\"deepl-default-v1\",\"source\":\"en\",\"target\":\"tr\"," +
                "\"key\":\"a\\/b \\\"q\\\"\\ttab\",\"translation\":\"Çıkış şu köşede 😀 <\\/script>\",\"at\":1700000000000}\n" +
                "{\"provider\":\"gemini\",\"model\":\"${GeminiClient.MODEL}\",\"source\":\"en\",\"target\":\"ar\"," +
                "\"key\":\"hello\",\"translation\":\"مرحبا بك\",\"at\":1700000000005}\n",
            source.backupText())
    }

    @Test fun backupRoundTripPreservesUnicodeLanguageProviderAndDate() {
        val source = repository()
        source.deepL.put("en", "tr", "hello", "Merhaba\nÇıkış şu köşede.")
        source.gemini.put("en", "ar", "hello", "مرحبا بك")
        val text = source.backupText()
        assertTrue(text.contains(GeminiClient.MODEL))
        val targetFiles = Files()
        val target = repository(targetFiles)
        assertEquals(2, target.preview(utf8Reader(text)).valid)
        assertNull(target.deepL.get("en", "tr", "hello")) // Preview is read-only.
        target.importFile(utf8Reader(text))
        assertEquals("Merhaba\nÇıkış şu köşede.", target.deepL.get("en", "tr", "hello"))
        assertEquals("مرحبا بك", target.gemini.get("en", "ar", "hello"))
        assertNull(target.deepL.get("en", "ar", "hello"))
        assertEquals(now, target.gemini.snapshot().single().at)
        assertEquals("مرحبا بك", repository(targetFiles).gemini.get("en", "ar", "hello"))
    }

    @Test fun newestDuplicateWinsAndImportDoesNotOverwritePolicyOrResetAge() {
        val source = repository()
        source.deepL.put("en", "tr", "hello", "Older incoming")
        val text = source.backupText()
        val doubled = text + text.lines()[1] + "\n"
        now += 1
        val target = repository(policy = TranslationCachePolicy(1000, 30, 4))
        target.deepL.put("en", "tr", "hello", "Newer existing")
        val report = target.importFile(reader(doubled))
        assertEquals(1, report.valid)
        assertEquals(1, report.duplicates)
        assertEquals("Newer existing", target.deepL.get("en", "tr", "hello"))
        assertEquals(TranslationCachePolicy(1000, 30, 4), target.policy)
        assertEquals(now, target.deepL.snapshot().single().at)
    }

    @Test fun aBadLateRowOrUnknownModelImportsNothing() {
        val source = repository()
        source.deepL.put("en", "tr", "new", "Incoming")
        source.gemini.put("en", "tr", "gemini", "Gemini incoming")
        val valid = source.backupText()
        val target = repository()
        target.deepL.put("en", "tr", "old", "Existing")
        for (bad in listOf(valid + "not json\n", valid.replace(GeminiClient.MODEL, "wrong-model"))) {
            assertFails { target.importFile(reader(bad)) }
            assertNull(target.deepL.get("en", "tr", "new"))
            assertEquals("Existing", target.deepL.get("en", "tr", "old"))
            assertTrue(target.gemini.snapshot().isEmpty())
        }
    }

    @Test fun malformedUtf8FailsTheImport() {
        val source = repository()
        source.deepL.put("en", "tr", "hello", "Merhaba")
        val bytes = source.backupText().encodeToByteArray().toMutableList()
        bytes.add(bytes.size - 3, 0xC3.toByte()) // A lead byte without its continuation.
        var at = 0
        val decoder = StrictUtf8Reader { if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1 }
        assertFails { repository().preview(decoder::read) }
    }

    @Test fun clearIsProviderSpecificAndKeepsAfterRestart() {
        val files = Files()
        val target = repository(files)
        target.deepL.put("en", "tr", "hello", "DeepL")
        target.gemini.put("en", "tr", "hello", "Gemini")
        target.clear("deepl")
        assertNull(target.deepL.get("en", "tr", "hello"))
        assertEquals("Gemini", target.gemini.get("en", "tr", "hello"))
        val reopened = repository(files)
        assertNull(reopened.deepL.get("en", "tr", "hello"))
        assertEquals("Gemini", reopened.gemini.get("en", "tr", "hello"))
        assertFails { target.clear("hplt") }
    }

    @Test fun limitsCompactWithoutDeletingFreshRows() {
        val target = repository()
        repeat(1200) { target.deepL.put("en", "tr", "line $it", "Çeviri $it") }
        target.configure(TranslationCachePolicy(1000, 7, 4))
        assertEquals(1000, target.deepL.snapshot().size)
        assertNull(target.deepL.get("en", "tr", "line 0"))
        now += 8 * day
        target.gemini.put("en", "tr", "fresh", "Fresh")
        target.configure(TranslationCachePolicy(1000, 14, 4))
        target.configure(TranslationCachePolicy())
        assertEquals("Fresh", target.gemini.get("en", "tr", "fresh"))
        assertEquals(TranslationCachePolicy(), target.policy)
        val statistics = target.statistics()
        assertEquals(TranslationCachePolicy().toMap(), statistics["policy"])
        assertEquals(listOf("deepl", "gemini"),
            (statistics["providers"] as List<*>).map { (it as Map<*, *>)["provider"] })
    }

    @Test fun strictBackupRejectsDuplicateFieldsUnknownFieldsAndInvalidLanguages() {
        val source = repository()
        source.deepL.put("en", "tr", "hello", "Merhaba")
        val valid = source.backupText()
        assertEquals(1, TranslationCacheBackup.scan(reader(valid), now, TranslationCachePolicy().maxAgeMs).valid)
        val bad = listOf(
            valid.replace("\"provider\":\"deepl\"", "\"provider\":\"deepl\",\"provider\":\"gemini\""),
            valid.replace("\"source\":\"en\"", "\"source\":\"invalid_language\""),
            valid.trimEnd() + " trailing",
            valid.replace("\"target\":\"tr\"", "\"target\":\"tr\",\"apiKey\":\"private\""),
            valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("\"at\":100000", "\"at\":100000.0"),
            valid.replace("\"at\":100000", "\"at\":\"100000\""),
        )
        for (text in bad) assertFails { TranslationCacheBackup.scan(reader(text), now, TranslationCachePolicy().maxAgeMs) }
        // A byte order mark before the header and Windows line ends are fine.
        val windows = "\uFEFF" + valid.replace("\n", "\r\n")
        assertEquals(1, TranslationCacheBackup.scan(reader(windows), now, TranslationCachePolicy().maxAgeMs).valid)
    }

    @Test fun expiredAndFutureRowsAreSkipped() {
        val source = repository()
        source.deepL.put("en", "tr", "hello", "Merhaba")
        val text = source.backupText()
        assertEquals(1, TranslationCacheBackup.scan(reader(text), now + 91 * day, 90 * day).expired)
        assertEquals(1, TranslationCacheBackup.scan(reader(text), now - 1, 90 * day).expired)
        assertEquals(0, TranslationCacheBackup.scan(reader(text), now - 1, 90 * day).valid)
    }

    @Test fun contributionIsABoundedRecentSample() {
        val source = repository()
        source.deepL.replace((0..6000).map { index ->
            DeepLTranslationCache.Entry("en", "tr", "line $index", "Çeviri $index", now - index)
        })
        source.gemini.put("en", "ar", "greeting", "مرحبا")
        val output = StringBuilder()
        assertEquals(5000, source.contribution { output.append(it) })
        assertTrue(output.toString().encodeToByteArray().size <= 5 * 1024 * 1024)
        val rows = mutableListOf<TranslationCacheBackup.Row>()
        val report = TranslationCacheBackup.scan(reader(output.toString()), now, source.policy.maxAgeMs) { rows.add(it) }
        assertEquals(5000, report.valid)
        assertTrue(rows.any { it.provider == "gemini" && it.entry.target == "ar" })
        assertTrue(rows.none { it.entry.key == "line 6000" })
        assertEquals(6001, source.deepL.snapshot().size)
        assertEquals(6002, source.preview(reader(source.backupText())).valid)
    }

    @Test fun policyRejectsOutOfRangeFractionalAndMissingValues() {
        for (map in listOf(
            mapOf("maxEntries" to 50001, "days" to 90, "maxMiB" to 16),
            mapOf("maxEntries" to 20000, "days" to 181, "maxMiB" to 16),
            mapOf("maxEntries" to 20000, "days" to 90, "maxMiB" to 33),
            mapOf("maxEntries" to 20000.5, "days" to 90, "maxMiB" to 16),
            emptyMap<String, Int>(),
        )) assertFails { TranslationCachePolicy.fromMap(map) }
    }

    @Test fun theStrictUtf8ReaderGivesUtf16UnitsAndRefusesMalformedBytes() {
        val text = "aÇ€😀z"
        val read = utf8Reader(text)
        val units = generateSequence { read().takeIf { it >= 0 } }.toList()
        assertEquals(text.map { it.code }, units)
        for (bad in listOf(listOf(0x80), listOf(0xC0, 0x80), listOf(0xE0, 0x80, 0x80), listOf(0xED, 0xA0, 0x80),
            listOf(0xF4, 0x90, 0x80, 0x80), listOf(0xF5, 0x80, 0x80, 0x80), listOf(0xE2, 0x82))) {
            var at = 0
            val decoder = StrictUtf8Reader { if (at < bad.size) bad[at++] else -1 }
            assertFails { while (decoder.read() >= 0) Unit }
        }
    }
}
