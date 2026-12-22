package com.abrebostudio.consolegametranslator

/** What [PackJsonReader.peek] sees next; the same tokens as Gson's `JsonToken`. */
enum class PackJsonToken { BEGIN_ARRAY, END_ARRAY, BEGIN_OBJECT, END_OBJECT, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

/**
 * The streaming JSON calls the game pack reader uses ([GameTranslationMemory.parse]). On Android a thin
 * wrapper over Gson's `JsonReader`, so packs read exactly as before; on iOS a Kotlin reader with the same rules.
 */
interface PackJsonReader {
    fun peek(): PackJsonToken
    fun beginObject()
    fun endObject()
    fun beginArray()
    fun endArray()
    fun hasNext(): Boolean
    fun nextName(): String
    /** A string, or a number's literal text. */
    fun nextString(): String
    fun nextNull()
    fun nextBoolean(): Boolean
    fun skipValue()
    /** The value at the cursor as compact JSON text: Gson's `JsonParser.parseReader(reader).toString()`. */
    fun nextValueJson(): String
    /** How much of the document was read, 0..1; 0 when the reader cannot tell. */
    val readShare: Float get() = 0f
}

/**
 * Tells how much of a pack is prepared, in whole percent: rising, each number once, on the loading thread.
 * It stops at 99: the pack is ready only when the load itself answers. The shares are the time each part took
 * for the largest pack (GTA 6: 61 MB of JSON, 300,000 rows).
 */
class PackProgress(private val report: (percent: Int) -> Unit) {
    enum class Part(internal val from: Float, internal val to: Float) {
        /** The file is read and its rows are checked and stored. */
        READ(0f, 58f),
        /** The word and letter tables: sizes first, then the entries. */
        COUNT(58f, 73f), WRITE(73f, 91f),
        /** The exact and the spaceless index, and the meanings. */
        INDEX(91f, 100f),
    }

    private var last = -1

    fun at(part: Part, share: Float) {
        val percent = (part.from + (part.to - part.from) * share.coerceIn(0f, 1f)).toInt().coerceAtMost(99)
        if (percent <= last) return
        last = percent
        report(percent)
    }
}

/** A reader over [json]; a leading byte order mark is skipped. */
expect fun packJsonReader(json: String): PackJsonReader

/**
 * The pack error for a failure of the platform's JSON reader (malformed, cut off, wrongly nested), with the
 * messages the pack reader always used; null for any other error, which then passes through unchanged.
 */
expect fun packJsonFailure(error: Exception): IllegalArgumentException?
