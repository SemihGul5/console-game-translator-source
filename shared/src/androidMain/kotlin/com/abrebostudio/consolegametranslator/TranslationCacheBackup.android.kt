package com.abrebostudio.consolegametranslator

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

/** Gson's strict reader, as TranslationCacheBackup read a line on Android before the move. */
internal actual fun backupFields(line: String): Map<String, Any> {
    val result = linkedMapOf<String, Any>()
    JsonReader(StringReader(line)).use { reader ->
        reader.setStrictness(Strictness.STRICT)
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(name !in result) { "Duplicate backup field" }
            result[name] = when (reader.peek()) {
                JsonToken.STRING -> reader.nextString()
                JsonToken.NUMBER -> reader.nextString().toLong()
                else -> error("Invalid backup field")
            }
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing backup data" }
    }
    return result
}
