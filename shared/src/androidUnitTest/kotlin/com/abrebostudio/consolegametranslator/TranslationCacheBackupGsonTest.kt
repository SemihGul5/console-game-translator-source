package com.abrebostudio.consolegametranslator

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * iOS reads the translation cache backup with [strictBackupFields] and [StrictUtf8Reader]; Android with Gson's
 * strict reader and Java's decoder (as before the move). Here the iOS readers are held to Android's on hand-made
 * and random input: the same fields, or both refuse.
 */
class TranslationCacheBackupGsonTest {
    private fun outcome(read: () -> Map<String, Any>): Any = try { read() } catch (_: Exception) { "refused" }

    private fun assertSame(line: String) {
        assertEquals(outcome { backupFields(line) }, outcome { strictBackupFields(line) }, "line: $line")
    }

    private val valid = androidJsonText(linkedMapOf("provider" to "deepl", "model" to "deepl-default-v1",
        "source" to "en", "target" to "tr", "key" to "a/b \"q\" \\ tab\tline\nret\u0001 😀",
        "translation" to "Çıkış </script>", "at" to 1_700_000_000_123L))

    @Test fun handMadeLinesReadTheSame() {
        val lines = listOf(
            valid, "{}", " { } ", "{\"a\":1}", "{\"a\":-0}", "{\"a\":01}", "{\"a\":1.0}", "{\"a\":1e3}", "{\"a\":-}",
            "{\"a\":9223372036854775807}", "{\"a\":9223372036854775808}", "{\"a\":true}", "{\"a\":null}",
            "{\"a\":[1]}", "{\"a\":{}}", "{\"a\":\"x\",\"a\":\"y\"}", "{\"a\":\"x\",}", "{a:\"x\"}", "{'a':'x'}",
            "{\"a\":\"x\"} ", "{\"a\":\"x\"}x", "{\"a\":\"x\"}{}", "{\"a\":\"x\"};", "{\"a\":\"\\x\"}",
            "{\"a\":\"\\u00e7\"}", "{\"a\":\"\\u00E7\"}", "{\"a\":\"\\u12\"}", "{\"a\":\"\\ud83d\\ude00\"}",
            "{\"a\":\"\\ud83d\"}", "{\"a\":\"tab\there\"}", "{\"a\":\"\u0001\"}", "{\"a\":\"\u007f\"}",
            "{\"a\" : \"x\" , \"b\" :2}", "{\t\"a\"\t:\t1\t}", "{\"a\":1 2}", "{\"a\"1}", "{\"a\":}", "{\"a\"",
            "{\"a\":\"x", "", " ", "[]", "\"a\"", "1", "{\"a\":1}//c", "{\"a\":1}#", "{\"a\":+1}", "{\"a\":.5}",
            "{\"a\":1.}", "{\"a\":1e}", "{\"a\":0x10}", "{\"a\":Infinity}", "{\"a\":NaN}", "{\"\":\"\"}",
            "{\"a\":\"\\/\\\\\\b\\f\\n\\r\\t\\\"\"}", "\uFEFF{\"a\":1}", "{\"a\":1}\u00a0", "{\u00a0\"a\":1}",
        )
        for (line in lines) assertSame(line)
    }

    @Test fun randomlyDamagedLinesReadTheSame() {
        val random = Random(20261205)
        val alphabet = "{}[]\":,\\/ \t\r\n0123456789-+.eEuabcdfnrtxyz\u0001\u00e7😀'#"
        repeat(20_000) {
            val text = StringBuilder(valid)
            repeat(1 + random.nextInt(3)) {
                when (random.nextInt(3)) {
                    0 -> if (text.isNotEmpty()) text.deleteCharAt(random.nextInt(text.length))
                    1 -> text.insert(random.nextInt(text.length + 1), alphabet[random.nextInt(alphabet.length)])
                    else -> if (text.isNotEmpty()) text.setCharAt(random.nextInt(text.length),
                        alphabet[random.nextInt(alphabet.length)])
                }
            }
            assertSame(text.toString())
        }
    }

    @Test fun theStrictUtf8ReaderDecodesAsJavasReportingDecoder() {
        val random = Random(5)
        var refused = 0
        repeat(20_000) {
            val bytes = ByteArray(random.nextInt(12)) {
                // Mostly the bytes that make up UTF-8 sequences, edge values included.
                when (random.nextInt(6)) {
                    0 -> random.nextInt(0x80)
                    1 -> 0x80 + random.nextInt(0x40)
                    2 -> 0xC0 + random.nextInt(0x20)
                    3 -> 0xE0 + random.nextInt(0x10)
                    4 -> 0xF0 + random.nextInt(0x10)
                    else -> listOf(0xC2, 0xDF, 0xE0, 0xED, 0xEF, 0xF0, 0xF4, 0x80, 0x9F, 0xA0, 0xBF).random(random)
                }.toByte()
            }
            val java = try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) { null }
            val ours = try {
                var at = 0
                val reader = StrictUtf8Reader { if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1 }
                buildString { while (true) { val unit = reader.read(); if (unit < 0) break; append(unit.toChar()) } }
            } catch (_: Exception) { null }
            if (java == null) refused++
            assertEquals(java, ours, "bytes: ${bytes.joinToString(" ") { "%02x".format(it) }}")
        }
        assertTrue(refused in 1 until 20_000)
    }
}
