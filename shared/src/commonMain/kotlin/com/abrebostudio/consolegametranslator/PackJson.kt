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
}

/** A reader over [json]; a leading byte order mark is skipped. */
expect fun packJsonReader(json: String): PackJsonReader

/**
 * The pack error for a failure of the platform's JSON reader (malformed, cut off, wrongly nested), with the
 * messages the pack reader always used; null for any other error, which then passes through unchanged.
 */
expect fun packJsonFailure(error: Exception): IllegalArgumentException?
