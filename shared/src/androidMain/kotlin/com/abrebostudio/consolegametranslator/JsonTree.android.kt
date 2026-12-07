package com.abrebostudio.consolegametranslator

import org.json.JSONArray
import org.json.JSONObject

actual fun parseJsonObject(json: String): Map<String, Any?> = plain(JSONObject(json))

actual fun parseJsonArray(json: String): List<Any?> = plain(JSONArray(json))

private fun plain(value: JSONObject): Map<String, Any?> {
    val members = LinkedHashMap<String, Any?>()
    for (name in value.keys()) members[name] = plain(value.get(name))
    return members
}

private fun plain(value: JSONArray): List<Any?> = (0 until value.length()).map { plain(value.get(it)) }

private fun plain(value: Any?): Any? = when (value) {
    is JSONObject -> plain(value)
    is JSONArray -> plain(value)
    JSONObject.NULL -> null
    else -> value
}
