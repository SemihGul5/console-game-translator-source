package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

/**
 * iOS counterpart of the app's GameTranslationPackFile (Android): the same names, limits and checks. Only a
 * bounded, hash-verified pack inside the app cache is read. Plain packs are `pack-<sha>.json` (≤ 25 MiB); larger
 * ones `pack-<sha>.json.gz` (≤ 25 MiB, ≤ 64 MiB expanded). The SHA-256 covers the file's exact bytes. iOS reads
 * packs from a String ([packJsonReader]), so the (expanded) JSON is returned whole.
 */
@OptIn(ExperimentalForeignApi::class)
object IosGameTranslationPackFile {
    const val MAX_FILE_BYTES = 25L * 1024 * 1024
    const val MAX_EXPANDED_BYTES = 64L * 1024 * 1024
    private val SHA256 = Regex("[a-f0-9]{64}")

    fun readJson(root: String, path: String, sha256: String, expectedBytes: Long,
        maxExpandedBytes: Long = MAX_EXPANDED_BYTES): String {
        require(SHA256.matches(sha256) && expectedBytes in 1..MAX_FILE_BYTES) { "Oyun çeviri dosyası bilgileri geçersiz." }
        val file = canonical(path)
        val name = file.substringAfterLast('/')
        val compressed = name == "pack-$sha256.json.gz"
        require(file.startsWith(canonical(root) + "/") && (compressed || name == "pack-$sha256.json") &&
            fileSize(file) == expectedBytes) { "Oyun çeviri dosyası bulunamadı veya boyutu değişmiş." }
        val data = NSData.dataWithContentsOfFile(file) ?: throw IllegalArgumentException("Oyun çeviri dosyası okunamadı.")
        val raw = data.toByteArray()
        require(raw.size.toLong() == expectedBytes) { "Oyun çeviri dosyası eksik." }
        require(sha256Hex(raw) == sha256) { "Oyun çeviri dosyası doğrulanamadı." }
        val json = if (compressed) gunzip(raw, maxExpandedBytes) else raw
        return try {
            json.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            throw IllegalArgumentException("Oyun çeviri dosyası UTF-8 değil.")
        }
    }

    private fun canonical(path: String): String =
        NSURL.fileURLWithPath(path).URLByStandardizingPath?.URLByResolvingSymlinksInPath?.path ?: path

    private fun fileSize(path: String): Long? {
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return null
        if (attributes["NSFileType"] != "NSFileTypeRegular") return null
        return (attributes["NSFileSize"] as? Number)?.toLong()
    }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val bytes = ByteArray(size)
        if (size > 0) bytes.usePinned { platform.posix.memcpy(it.addressOf(0), this.bytes, length) }
        return bytes
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
        digest.usePinned { out ->
            bytes.usePinned { input ->
                CC_SHA256(if (bytes.isEmpty()) null else input.addressOf(0), bytes.size.convert(), out.addressOf(0))
            }
        }
        return digest.joinToString("") { it.toString(16).padStart(2, '0') }
    }

    /** One gzip member, as Java's GZIPInputStream reads a pack; fails past [limit] bytes (also a gzip bomb). */
    fun gunzip(input: ByteArray, limit: Long): ByteArray = memScoped {
        val stream = alloc<z_stream>()
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.avail_in = 0u
        stream.next_in = null
        // 15 + 16: a gzip header and trailer around the deflate data (and their CRC check).
        require(inflateInit2_(stream.ptr, 15 + 16, zlibVersion()?.toKString(),
            sizeOf<z_stream>().convert()) == Z_OK) { "Oyun çeviri dosyası açılamadı." }
        var output = ByteArray(minOf(limit, maxOf(input.size.toLong() * 4, 64L * 1024)).toInt())
        var written = 0
        try {
            input.usePinned { source ->
                stream.next_in = if (input.isEmpty()) null else source.addressOf(0).reinterpret<UByteVar>()
                stream.avail_in = input.size.convert()
                while (true) {
                    if (written == output.size) {
                        if (written.toLong() >= limit) throw IllegalArgumentException("Açılmış oyun çeviri dosyası 64 MiB sınırını aşıyor.")
                        output = output.copyOf(minOf(limit, output.size.toLong() * 2).toInt())
                    }
                    val status = output.usePinned { target ->
                        stream.next_out = target.addressOf(written).reinterpret<UByteVar>()
                        stream.avail_out = (output.size - written).convert()
                        val result = inflate(stream.ptr, Z_NO_FLUSH)
                        written = output.size - stream.avail_out.toInt()
                        result
                    }
                    when {
                        status == Z_STREAM_END -> break
                        status == Z_OK -> continue
                        status == Z_BUF_ERROR && stream.avail_out.toInt() == 0 -> continue
                        else -> throw IllegalArgumentException("Oyun çeviri dosyası eksik veya bozuk.")
                    }
                }
            }
        } finally {
            inflateEnd(stream.ptr)
        }
        output.copyOf(written)
    }
}
