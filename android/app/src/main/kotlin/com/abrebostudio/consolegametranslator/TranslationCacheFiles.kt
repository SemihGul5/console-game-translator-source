package com.abrebostudio.consolegametranslator

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader
import java.nio.charset.CodingErrorAction

/*
 * Android files and streams of the shared TranslationCacheRepository and TranslationCacheBackup (moved to the shared
 * module for the iOS translation cache, stage 4). The calls keep their names and do what they did before the move.
 */

/** The repository over this directory's journals, with Android's file names. */
internal fun TranslationCacheRepository(
    directory: File,
    initialPolicy: TranslationCachePolicy = TranslationCachePolicy(),
    clock: () -> Long = System::currentTimeMillis,
) = TranslationCacheRepository(
    DeepLTranslationCache(File(directory, "deepl_translations_v1.jsonl"),
        initialPolicy.maxEntries, initialPolicy.maxBytes, clock, initialPolicy.maxAgeMs),
    DeepLTranslationCache(File(directory, "gemini_3_5_flash_lite_translations_v1.jsonl"),
        initialPolicy.maxEntries, initialPolicy.maxBytes, clock, initialPolicy.maxAgeMs),
    initialPolicy,
    clock,
)

internal fun TranslationCacheRepository.export(output: OutputStream) {
    output.bufferedWriter(Charsets.UTF_8).use { writer -> export { writer.write(it) } }
}

/** Email-sized sample; full user backups remain available separately. */
internal fun TranslationCacheRepository.contribution(output: OutputStream): Int =
    output.bufferedWriter(Charsets.UTF_8).use { writer -> contribution { writer.write(it) } }

internal fun TranslationCacheRepository.preview(file: File): TranslationCacheBackup.Report {
    require(file.length() <= TranslationCacheBackup.MAX_FILE_BYTES)
    return strictBackupReader(file.inputStream()).use { reader -> preview(reader::read) }
}

internal fun TranslationCacheRepository.importFile(file: File): TranslationCacheBackup.Report {
    require(file.length() <= TranslationCacheBackup.MAX_FILE_BYTES)
    return strictBackupReader(file.inputStream()).use { reader -> importFile(reader::read) }
}

internal fun TranslationCacheBackup.write(output: OutputStream, rows: Sequence<TranslationCacheBackup.Row>, now: Long,
    maxRows: Int = Int.MAX_VALUE, maxBytes: Long = Long.MAX_VALUE): Int =
    output.bufferedWriter(Charsets.UTF_8).use { writer -> write({ writer.write(it) }, rows, now, maxRows, maxBytes) }

/** Validate the whole file before any cache is modified; age never resets on import. */
internal fun TranslationCacheBackup.scan(input: InputStream, now: Long, maxAgeMs: Long,
    accept: (TranslationCacheBackup.Row) -> Unit = {}): TranslationCacheBackup.Report =
    strictBackupReader(input).use { reader -> scan(reader::read, now, maxAgeMs, accept) }

/** Malformed UTF-8 fails the backup instead of turning into replacement characters. */
private fun strictBackupReader(input: InputStream): Reader {
    val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    return java.io.InputStreamReader(input, decoder).buffered()
}
