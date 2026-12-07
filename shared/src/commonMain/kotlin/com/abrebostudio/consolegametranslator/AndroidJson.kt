package com.abrebostudio.consolegametranslator

/**
 * JSON as Android's own org.json (AOSP libcore) writes and reads it, for code moved out of the app (3e-4): the cloud
 * request bodies and the translation cache journal are written byte for byte as on an Android device, on both
 * platforms. (The org.json used by JVM unit tests is a different library: other key order, other escapes.)
 *
 * Writing ([androidJsonText], AOSP JSONStringer): objects keep insertion order, no spaces; strings escape `"`, `\`
 * and `/` with a backslash, \t \b \n \r \f by name and other characters below 0x20 as \u00xx (lower-case hex);
 * numbers as JSONObject.numberToString.
 *
 * Reading ([AndroidJson], AOSP JSONObject getters) works on [parseJsonObject]'s plain maps: a JSON null is a
 * present key with a null value (org.json's JSONObject.NULL, whose text is "null").
 */
fun androidJsonText(value: Any?): String = StringBuilder().also { appendAndroidJson(it, value) }.toString()

private fun appendAndroidJson(out: StringBuilder, value: Any?) {
    when (value) {
        null -> out.append("null")
        is Boolean -> out.append(value)
        is Number -> out.append(androidNumberText(value))
        is Map<*, *> -> {
            out.append('{')
            var first = true
            for ((key, item) in value) {
                if (!first) out.append(',')
                first = false
                appendAndroidJsonString(out, key.toString())
                out.append(':')
                appendAndroidJson(out, item)
            }
            out.append('}')
        }
        is List<*> -> {
            out.append('[')
            value.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                appendAndroidJson(out, item)
            }
            out.append(']')
        }
        else -> appendAndroidJsonString(out, value.toString())
    }
}

private fun appendAndroidJsonString(out: StringBuilder, value: String) {
    out.append('"')
    for (c in value) {
        when (c) {
            '"', '\\', '/' -> out.append('\\').append(c)
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\u000c' -> out.append("\\f")
            else -> if (c.code <= 0x1F) out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
        }
    }
    out.append('"')
}

/** AOSP JSONObject.numberToString. */
private fun androidNumberText(number: Number): String {
    val double = number.toDouble()
    require(!double.isNaN() && !double.isInfinite()) { "Forbidden numeric value: $number" }
    if (number is Double && double == 0.0 && 1.0 / double < 0) return "-0"
    val long = number.toLong()
    if (double == long.toDouble()) return long.toString()
    return number.toString()
}

/** AOSP JSONObject/JSONArray getters over [parseJsonObject]/[parseJsonArray] values. */
object AndroidJson {
    /** JSON.toString: a string itself, any other value as text, nothing for an absent value. */
    private fun text(value: Any?, present: Boolean): String? = when {
        !present -> null
        value == null -> "null"
        value is String -> value
        else -> value.toString()
    }

    fun getString(row: Map<String, Any?>, name: String): String =
        text(row[name], name in row) ?: throw IllegalArgumentException("No value for $name")

    fun optString(row: Map<String, Any?>, name: String, fallback: String = ""): String =
        text(row[name], name in row) ?: fallback

    fun optBoolean(row: Map<String, Any?>, name: String, fallback: Boolean = false): Boolean = when (val value = row[name]) {
        is Boolean -> value
        is String -> if (value.equals("true", true)) true else if (value.equals("false", true)) false else fallback
        else -> fallback
    }

    fun optInt(row: Map<String, Any?>, name: String, fallback: Int = 0): Int = when (val value = row[name]) {
        is Number -> value.toInt()
        is String -> value.toDoubleOrNull()?.toInt() ?: fallback
        else -> fallback
    }

    fun getLong(row: Map<String, Any?>, name: String): Long = when (val value = row[name]) {
        is Number -> value.toLong()
        is String -> value.toDoubleOrNull()?.toLong() ?: throw IllegalArgumentException("$name is not a long")
        else -> throw IllegalArgumentException("$name is not a long")
    }

    @Suppress("UNCHECKED_CAST")
    fun getObject(row: Map<String, Any?>, name: String): Map<String, Any?> =
        row[name] as? Map<String, Any?> ?: throw IllegalArgumentException("$name is not an object")

    @Suppress("UNCHECKED_CAST")
    fun optObject(row: Map<String, Any?>, name: String): Map<String, Any?>? = row[name] as? Map<String, Any?>

    fun getArray(row: Map<String, Any?>, name: String): List<Any?> =
        row[name] as? List<Any?> ?: throw IllegalArgumentException("$name is not an array")

    fun optArray(row: Map<String, Any?>, name: String): List<Any?>? = row[name] as? List<Any?>

    @Suppress("UNCHECKED_CAST")
    fun getObject(array: List<Any?>, index: Int): Map<String, Any?> =
        array.getOrNull(index) as? Map<String, Any?> ?: throw IllegalArgumentException("Value at $index is not an object")
}
