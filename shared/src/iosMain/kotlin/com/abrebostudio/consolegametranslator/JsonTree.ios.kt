package com.abrebostudio.consolegametranslator

@Suppress("UNCHECKED_CAST")
actual fun parseJsonObject(json: String): Map<String, Any?> =
    parseTree(json) as? Map<String, Any?> ?: throw IllegalArgumentException("JSON root is not an object")

@Suppress("UNCHECKED_CAST")
actual fun parseJsonArray(json: String): List<Any?> =
    parseTree(json) as? List<Any?> ?: throw IllegalArgumentException("JSON root is not an array")

private fun parseTree(json: String): Any? {
    try {
        val reader = packJsonReader(json)
        val value = reader.treeValue()
        if (reader.peek() != PackJsonToken.END_DOCUMENT) throw IllegalArgumentException("Content after the JSON value")
        return value
    } catch (error: IllegalArgumentException) {
        throw error
    } catch (error: Exception) {
        throw IllegalArgumentException("Invalid JSON: ${error.message}", error)
    }
}

private fun PackJsonReader.treeValue(): Any? = when (peek()) {
    PackJsonToken.BEGIN_OBJECT -> {
        val members = LinkedHashMap<String, Any?>()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            members[name] = treeValue()
        }
        endObject()
        members
    }
    PackJsonToken.BEGIN_ARRAY -> {
        val items = ArrayList<Any?>()
        beginArray()
        while (hasNext()) items.add(treeValue())
        endArray()
        items
    }
    PackJsonToken.STRING -> nextString()
    PackJsonToken.NUMBER -> number(nextString())
    PackJsonToken.BOOLEAN -> nextBoolean()
    PackJsonToken.NULL -> { nextNull(); null }
    else -> throw IllegalStateException("Expected a JSON value but was ${peek()}")
}

/** org.json's kinds: a whole number is an Int if it fits, else a Long; anything else a Double. */
private fun number(literal: String): Any =
    if (literal.none { it == '.' || it == 'e' || it == 'E' }) literal.toIntOrNull() ?: literal.toLongOrNull() ?: literal.toDouble()
    else literal.toDouble()
