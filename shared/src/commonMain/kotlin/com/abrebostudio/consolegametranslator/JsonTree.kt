package com.abrebostudio.consolegametranslator

/**
 * A whole JSON document as plain Kotlin values, for small files read at once (the OCR correction table):
 * `Map<String, Any?>` (members in document order; a repeated name keeps its first place and last value),
 * `List<Any?>`, String, Boolean, null and numbers (Int, Long or Double, as org.json gives them).
 *
 * On Android this is org.json (`JSONObject(json)`, `JSONArray(json)`), the parser these files were read with before
 * the move, with its exceptions; on iOS the pack reader (PackJson.ios.kt), with IllegalArgumentException.
 */
expect fun parseJsonObject(json: String): Map<String, Any?>

expect fun parseJsonArray(json: String): List<Any?>
