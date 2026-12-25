package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's text choice of a read (3d-2, piece 4) before it moves: the recorded sessions' reads
 * in their own timing (noisy rereads of pack lines among them) and [SceneScenario]'s frames go through it, and every
 * read's text, confidence and pack line must equal golden/ocr-read-choice.json, made by this test in the app before
 * the move (RECORD_GOLDEN=1).
 */
class OcrReadChoiceTest {
    private fun line(text: String, left: Int, top: Int, confidence: Float = 0.9f): OcrLine {
        var x = left
        val elements = text.split(' ').map { word ->
            OcrElement(word, OcrRect(x, top, x + word.length * 14, top + 30), confidence).also { x += word.length * 14 + 14 }
        }
        return OcrLine(text, OcrRect(left, top, x - 14, top + 30), null, elements, confidence, 0f)
    }

    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        OcrRect(lines.minOf { it.boundingBox!!.left }, lines.minOf { it.boundingBox!!.top },
            lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())

    private val pack = GameTranslationMemory.parse("test-game", "en", "tr", """{"game":"test-game","source":"en","target":"tr",
        "entries":[{"id":"1","english":"No, no, I- I want you here.","turkish":"Hayır, hayır, seni burada istiyorum."},
        {"id":"2","english":"Donnie, good work covering with Brian.","turkish":"Donnie, Brian'la iyi iş çıkardın."},
        {"id":"3","english":"Press to use your phone","turkish":"Telefonunuzu kullanmak için basın"},
        {"id":"4","english":"to use your phone","turkish":"tuşuna basın"}]}""")

    private fun choose(blocks: List<OcrTextBlock>, now: Long, reads: MutableMap<Int, PackRead>, sender: String? = null,
        dialogueFilter: Boolean = false): SubtitleOcrRead {
        val lines = readingOrderLines(blocks)
        val values = ocrConfidenceValues(lines)
        return chooseOcrRead(blocks, 742, 158, ocrRawText(lines), averageOcrConfidence(values), values, pack, sender, 0,
            screenArea = false, debugOnly = false, dialogueFilter = dialogueFilter, sourceLanguageCode = "en",
            gameSelected = { true }, lastPackReads = reads, now = now)
    }

    @Test fun linesAreReadTopToBottomAndAPlateInsideABlockIsLeftOut() {
        val blocks = listOf(block(line("you here.", 100, 60)), block(line("No, no, I- I want", 100, 20)))
        assertEquals("No, no, I- I want you here.", ocrRawText(readingOrderLines(blocks)))
        assertEquals(listOf("Hold on"), readingOrderLines(listOf(block(line("Hold on", 10, 10), line("8ZJK 264", 10, 50)))).map { it.text })
        assertEquals(0.5f, averageOcrConfidence(listOf(0.25f, 0.75f)))
    }

    @Test fun aRereadSpoiledByOcrKeepsThePackLineJustFound() {
        val reads = HashMap<Int, PackRead>()
        assertEquals("1", choose(listOf(block(line("No, no, I- I want you here.", 100, 20))), 1000, reads).memoryMatch?.entryId)
        assertEquals("1", choose(listOf(block(line("No, no, -| want you here.", 100, 20))), 1500, reads).memoryMatch?.entryId)
        // Two seconds later the line is no longer held.
        assertNull(choose(listOf(block(line("No, no, -| want you here.", 100, 20))), 4000, reads).memoryMatch)
    }

    /** GTA 6 on the iPad (23 Dec log): every few reads missed "Press", and the rest is a pack line of its own. */
    @Test fun aHintKeepsItsLineWhileOcrMissesItsFirstWord() {
        val reads = HashMap<Int, PackRead>()
        fun id(text: String, at: Long) = choose(listOf(block(line(text, 100, 20))), at, reads).memoryMatch?.entryId
        assertEquals(listOf<String?>("3", "3", "3", "3", "3"), listOf(id("Press to use your phone", 1000), id("to use your phone", 1100),
            id("• to use your phone", 2900), id("to use your phone", 4500), id("Press to use your phone", 4600)))
        // A word of the panel beside it, or a letter of its own cut off, changes nothing.
        assertEquals("3", id("CO to use your phone", 4700))
        assertEquals("3", id("o use your phone", 4800))
        // Without the whole hint before it, it is the line it reads like.
        assertEquals("4", id("to use your phone", 9000))
    }

    @Test fun aSenderNameFindsTheMessageThatStartsWithItAndAnUnknownMessageLosesTheName() {
        val reads = HashMap<Int, PackRead>()
        assertEquals("2", choose(listOf(block(line("good work covering with Brian.", 100, 20))), 1000, reads, sender = "Donnie")
            .memoryMatch?.entryId)
        assertEquals("Meet me later.", choose(listOf(block(line("Donnie Meet me later.", 100, 20))), 1000, reads,
            sender = "Donnie").text)
    }

    @Test fun everyRecordedReadGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["reads"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "read $i: ${actual[i]}")
    }

    /** One line per read: the area, the text chosen, its confidence and pack line. */
    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val rows = sessions.map { session -> ((session as Map<*, *>)["rows"] as List<*>).map { it as Map<*, *> } }
        // The pack: every line read at least three times, each with its own translation.
        val counts = rows.flatten().map { it["text"] as String }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val packLines = counts.filter { it.value >= 3 }.keys.sorted()
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to packLines.mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to "TR $index")
            })))
        val out = mutableListOf<String>()
        val random = Random(7)
        val reads = HashMap<Int, PackRead>()
        fun record(area: Int, blocks: List<OcrTextBlock>, width: Int, height: Int, now: Long, sender: String?,
            screenArea: Boolean, debugOnly: Boolean, dialogueFilter: Boolean, gameSelected: Boolean) {
            val lines = readingOrderLines(blocks)
            val rawText = ocrRawText(lines)
            val values = ocrConfidenceValues(lines)
            val confidence = averageOcrConfidence(values)
            val chosen = chooseOcrRead(blocks, width, height, rawText, confidence, values, if (debugOnly) null else memory,
                sender, area, screenArea, debugOnly, dialogueFilter, "en", { gameSelected }, reads, now)
            val match = chosen.memoryMatch
            // Confidences as bits: a float's decimal text is not the same on every platform.
            out.add("area=$area t=$now raw=$rawText conf=${confidence.toBits()} -> text=${chosen.text} " +
                "conf=${chosen.confidence.toBits()} match=${match?.let { "${it.entryId}/${it.matchType}/${it.target}/${it.speaker}" } ?: "-"}")
        }
        // The recorded sessions as the subtitle strip's reads, the dialogue filter on in every second session.
        rows.forEachIndexed { session, list ->
            list.forEach { row ->
                val parts = (row["time"] as String).split(':', '.')
                val now = ((parts[0].toLong() * 60 + parts[1].toLong()) * 60 + parts[2].toLong()) * 1000 + parts[3].toLong()
                val text = row["text"] as String
                val confidence = (row["confidence"] as Number).toDouble().toFloat()
                val words = text.split(' ').filter { it.isNotEmpty() }
                // Long lines come as two lines of one block, as the game wraps them.
                val blocks = when {
                    words.isEmpty() -> emptyList()
                    words.size > 8 -> listOf(block(line(words.take(words.size / 2).joinToString(" "), 60, 20, confidence),
                        line(words.drop(words.size / 2).joinToString(" "), 60, 60, confidence)))
                    else -> listOf(block(line(text, 60, 40, confidence)))
                }
                record(0, blocks, 742, 158, now, null, false, false, session % 2 == 1, true)
            }
        }
        // The other areas' synthetic frames, with and without a sender over them.
        for (frame in SceneScenario(packLines, seed = 404).frames(perArea = 120)) {
            val area = frame.area
            val sender = if (random.nextInt(4) == 0) listOf("Donnie", "Lucia", "Burned Man")[random.nextInt(3)] else null
            record(area.index + 1, frame.result.textBlocks, area.width, area.height, frame.time, sender, area.screen,
                frame.debugOnly, random.nextBoolean(), random.nextBoolean())
        }
        return out
    }

    /** FNV-1a (64 bit) over the UTF-16 units, as hex. */
    private fun hash(value: String): String {
        var h = -0x340d631b7bdddcdbL
        for (c in value) {
            h = h xor c.code.toLong()
            h *= 0x100000001b3L
        }
        return h.toULong().toString(16)
    }

    private companion object {
        const val GOLDEN = "golden/ocr-read-choice.json"
    }
}
