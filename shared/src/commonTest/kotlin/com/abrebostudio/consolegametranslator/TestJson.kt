package com.abrebostudio.consolegametranslator

/**
 * JSON text for tests, in place of org.json (JVM-only). Values: String, Number, Boolean, null, Map (members in
 * insertion order, as `mapOf` keeps them) and List.
 */
internal fun json(value: Any?): String = StringBuilder().also { writeJson(value, it) }.toString()

private fun writeJson(value: Any?, out: StringBuilder) {
    when (value) {
        null -> out.append("null")
        is String -> {
            out.append('"')
            for (c in value) when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
            out.append('"')
        }
        is Number, is Boolean -> out.append(value.toString())
        is Map<*, *> -> {
            out.append('{')
            value.entries.forEachIndexed { index, (name, member) ->
                if (index > 0) out.append(',')
                writeJson(name as String, out)
                out.append(':')
                writeJson(member, out)
            }
            out.append('}')
        }
        is List<*> -> {
            out.append('[')
            value.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                writeJson(item, out)
            }
            out.append(']')
        }
        else -> throw IllegalArgumentException("Not a JSON value: $value")
    }
}

/** A test pack in the old field names: one row per (english, turkish) pair, ids "0", "1", … */
internal fun testPack(vararg rows: Pair<String, String>): String = json(mapOf(
    "game" to "test-game", "source" to "en", "target" to "tr",
    "entries" to rows.mapIndexed { index, (source, target) ->
        mapOf("id" to "$index", "english" to source, "turkish" to target)
    },
))

/** A file from `shared/src/commonTest/resources` or the app's assets (`android/app/src/main/assets`), as UTF-8 text. */
internal expect fun readTestResource(name: String): String

/** An executor that hands each job to [execute] (a test queue); a `java.util.concurrent.Executor` on Android. */
internal expect fun testExecutor(execute: (() -> Unit) -> Unit): TaskExecutor

/** A shut-down executor: refuses every job (`RejectedExecutionException` on Android). */
internal expect fun closedExecutor(): TaskExecutor
