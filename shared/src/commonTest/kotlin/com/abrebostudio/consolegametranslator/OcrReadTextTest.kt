package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's text rules (3d-2, piece 1) before they move: every OCR read in the recorded
 * sessions goes through them and the results must equal golden/ocr-read-text.json, made by the code before the move.
 * The golden file was written by this test in the app before the move (android/app, RECORD_GOLDEN=1).
 */
class OcrReadTextTest {
    @Test fun aCleanedKeyIgnoresCasePunctuationAndSpacing() {
        assertEquals("i ll call you", canonicalTranslationKey("  I'll   CALL you!! "))
        assertEquals("", canonicalTranslationKey("... ?!"))
    }

    @Test fun aLongReadWithOcrJitterIsTheSameLineButANegationIsNot() {
        val line = "Yeah. I'd come down to the marina, sit on the dock, pour myself a drink"
        assertTrue(isOcrNoiseVariant(line, line.replace("marina", "marlna")))
        assertFalse(isOcrNoiseVariant("You must open the northern gate before night.",
            "You must not open the northern gate before night."))
        // Short lines: one changed word needs two unchanged words around it.
        assertTrue(isOcrNoiseVariant("Call the insurance company", "Call the insurance cornpany"))
        assertFalse(isOcrNoiseVariant("Go now", "Go home"))
    }

    @Test fun boundedDistanceStopsAtItsLimit() {
        assertEquals(1, boundedLevenshteinDistance("drink", "drlnk", 2))
        assertEquals(3, boundedLevenshteinDistance("abc", "xyzabc", 2))
    }

    @Test fun normalizingDropsSeparatorStrokesAndEnglishSpecks() {
        assertEquals("ISABELLA: What now?", normalizeOcrText("ISABELLA: / What now?", "en"))
        assertEquals("I see a boat", normalizeOcrText("I t see a e boat |", "en"))
        assertEquals("I t see a e boat", normalizeOcrText("I t see a e boat |", "tr"))
    }

    @Test fun everyRecordedReadGivesTheSameResultsAsBeforeTheMove() {
        val cases = Cases.load(::readTestResource)
        val actual = cases.results()
        val expected = parseJsonObject(readTestResource(GOLDEN))
        assertEquals(cases.texts.size, (expected["texts"] as Number).toInt())
        for ((name, values) in actual) {
            val stored = expected[name] as List<*>
            assertEquals(stored.size, values.size, name)
            for (i in values.indices) assertEquals(stored[i].toString(), values[i].toString(), "$name #$i: ${cases.describe(name, i)}")
        }
    }

    /** The inputs, in a fixed order: every distinct read of the recorded sessions, and each change between two reads. */
    private class Cases(val texts: List<String>, val pairs: List<Pair<String, String>>, val words: List<String>) {
        private val levCases = Random(11).let { random ->
            List(3000) { Triple(words[random.nextInt(words.size)], words[random.nextInt(words.size)], random.nextInt(7)) }
        }

        fun results(): Map<String, List<Any>> = linkedMapOf(
            "canonicalTranslationKey" to texts.map { hash(canonicalTranslationKey(it)) },
            "normalizeOcrTextEn" to texts.map { hash(normalizeOcrText(it, "en")) },
            "normalizeOcrTextTr" to texts.map { hash(normalizeOcrText(it, "tr")) },
            "isOcrNoiseVariant" to pairs.map { (a, b) -> if (isOcrNoiseVariant(a, b)) 1 else 0 },
            "boundedLevenshteinDistance" to levCases.map { (a, b, limit) -> boundedLevenshteinDistance(a, b, limit) },
        )

        fun describe(name: String, index: Int): String = when (name) {
            "isOcrNoiseVariant" -> "${pairs[index]}"
            "boundedLevenshteinDistance" -> "${levCases[index]}"
            else -> texts[index]
        }

        companion object {
            fun load(read: (String) -> String): Cases {
                val sequences = mutableListOf<List<String>>()
                val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
                for (session in sessions) {
                    val rows = (session as Map<*, *>)["rows"] as List<*>
                    sequences.add(rows.map { (it as Map<*, *>)["text"] as String })
                }
                for ((file, fields) in listOf("ocr-corrections-2026-11-16.json" to listOf("text"),
                        "ocr-corrections-2026-11-16-followup.json" to listOf("raw", "text"))) {
                    val rows = parseJsonArray(read(file)).map { it as Map<*, *> }
                    for (field in fields) sequences.add(rows.filter { field in it }.map { it[field] as String })
                }
                val texts = sequences.flatten().distinct().sorted()
                val pairs = sequences.flatMap { it.zipWithNext() }.filter { (a, b) -> a != b }.distinct().sortedWith(
                    compareBy<Pair<String, String>> { it.first }.thenBy { it.second })
                val words = texts.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.distinct().sorted()
                return Cases(texts, pairs, words)
            }

            /** FNV-1a (64 bit) over the UTF-16 units, as hex. */
            fun hash(value: String): String {
                var h = -0x340d631b7bdddcdbL
                for (c in value) {
                    h = h xor c.code.toLong()
                    h *= 0x100000001b3L
                }
                return h.toULong().toString(16)
            }
        }
    }

    private companion object {
        const val GOLDEN = "golden/ocr-read-text.json"
    }
}
