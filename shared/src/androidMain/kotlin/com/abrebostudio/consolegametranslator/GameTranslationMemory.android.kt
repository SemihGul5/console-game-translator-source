package com.abrebostudio.consolegametranslator

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.PushbackReader
import java.io.Reader
import java.io.StringReader
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import kotlin.math.min

// The Android halves of GameTranslationMemory (Gson streaming, snapshot files), unchanged from before the move.

/** Gson's reader, as GameTranslationMemory always used it. */
private class GsonPackJsonReader(private val reader: JsonReader, private val share: (() -> Float)?) : PackJsonReader {
    override val readShare: Float get() = share?.invoke() ?: 0f
    override fun peek(): PackJsonToken = when (reader.peek()) {
        JsonToken.BEGIN_ARRAY -> PackJsonToken.BEGIN_ARRAY
        JsonToken.END_ARRAY -> PackJsonToken.END_ARRAY
        JsonToken.BEGIN_OBJECT -> PackJsonToken.BEGIN_OBJECT
        JsonToken.END_OBJECT -> PackJsonToken.END_OBJECT
        JsonToken.NAME -> PackJsonToken.NAME
        JsonToken.STRING -> PackJsonToken.STRING
        JsonToken.NUMBER -> PackJsonToken.NUMBER
        JsonToken.BOOLEAN -> PackJsonToken.BOOLEAN
        JsonToken.NULL -> PackJsonToken.NULL
        JsonToken.END_DOCUMENT -> PackJsonToken.END_DOCUMENT
        null -> throw IllegalStateException("JSON token missing")
    }
    override fun beginObject() = reader.beginObject()
    override fun endObject() = reader.endObject()
    override fun beginArray() = reader.beginArray()
    override fun endArray() = reader.endArray()
    override fun hasNext() = reader.hasNext()
    override fun nextName(): String = reader.nextName()
    override fun nextString(): String = reader.nextString()
    override fun nextNull() = reader.nextNull()
    override fun nextBoolean() = reader.nextBoolean()
    override fun skipValue() = reader.skipValue()
    override fun nextValueJson(): String = JsonParser.parseReader(reader).toString()
}

/** A leading byte order mark is skipped, as the pack reader always did. [readShare]: how much of the file was read, 0..1. */
fun packJsonReader(json: Reader, readShare: (() -> Float)? = null): PackJsonReader {
    val input = PushbackReader(json, 1)
    val first = input.read()
    if (first != -1 && first != 0xFEFF) input.unread(first)
    return GsonPackJsonReader(JsonReader(input), readShare)
}

actual fun packJsonReader(json: String): PackJsonReader = packJsonReader(StringReader(json))

actual fun packJsonFailure(error: Exception): IllegalArgumentException? = when (error) {
    is MalformedJsonException -> IllegalArgumentException("Oyun JSON dosyası bozuk: ${error.message}", error)
    is EOFException -> IllegalArgumentException("Oyun JSON dosyası eksik veya yarım.", error)
    is IllegalStateException -> IllegalArgumentException("Oyun JSON dosyası bozuk: ${error.message}", error)
    is JsonParseException -> IllegalArgumentException("Oyun JSON dosyası bozuk: ${error.message}", error)
    else -> null
}

/**
 * Streams the pack: large (also gzip-expanded) JSON never exists as one
 * String or a JSONObject tree, only as the blocks kept for matching.
 */
fun GameTranslationMemory.Companion.parse(
    gameId: String,
    sourceLanguage: String,
    targetLanguage: String,
    json: Reader,
): GameTranslationMemory = parse(gameId, sourceLanguage, targetLanguage, packJsonReader(json))

/** Hides bytes beyond [limit] so the checksum covers exactly the snapshot body. */
private class LimitedInputStream(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val value = super.read()
        if (value >= 0) remaining--
        return value
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining <= 0) return -1
        val count = super.read(buffer, offset, min(length.toLong(), remaining).toInt())
        if (count > 0) remaining -= count
        return count
    }
    override fun skip(count: Long): Long = super.skip(min(count, remaining)).also { remaining -= it }
    override fun available(): Int = min(super.available().toLong(), remaining).toInt()
    override fun markSupported() = false
}

/**
 * Reads a snapshot written by [GameTranslationMemory.writeSnapshot] for exactly this game, language pair,
 * pack version and app build. Any mismatch or damage throws; callers rebuild from JSON.
 */
fun GameTranslationMemory.Companion.readSnapshot(
    bytes: ByteArray,
    gameId: String,
    sourceLanguage: String,
    targetLanguage: String,
    contentKey: String,
    buildTag: String,
): GameTranslationMemory = readSnapshot(ByteArrayInputStream(bytes), bytes.size.toLong(),
    gameId, sourceLanguage, targetLanguage, contentKey, buildTag)

fun GameTranslationMemory.Companion.readSnapshot(
    file: File,
    gameId: String,
    sourceLanguage: String,
    targetLanguage: String,
    contentKey: String,
    buildTag: String,
): GameTranslationMemory = BufferedInputStream(file.inputStream(), 64 * 1024).use { input ->
    readSnapshot(input, file.length(), gameId, sourceLanguage, targetLanguage, contentKey, buildTag)
}

/** [length] includes the trailing CRC-32 of everything before it. */
private fun GameTranslationMemory.Companion.readSnapshot(
    input: InputStream,
    length: Long,
    gameId: String,
    sourceLanguage: String,
    targetLanguage: String,
    contentKey: String,
    buildTag: String,
): GameTranslationMemory {
    require(length >= 16) { "Oyun indeksi bozuk." }
    val limit = length - 8
    val checksum = CRC32()
    val body = CheckedInputStream(LimitedInputStream(input, limit), checksum)
    val reader = GameTranslationMemory.Companion.SnapshotReader(DataInputStream(body), limit)
    return readSnapshotBody(reader, gameId, sourceLanguage, targetLanguage, contentKey, buildTag) {
        DataInputStream(input).readLong() == checksum.value
    }
}
