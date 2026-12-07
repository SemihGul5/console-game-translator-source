package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's HUD evidence, button icons and the whole screen's blocks (3d-2, piece 5) before they
 * move: [SceneScenario]'s frames, drawn as pixels (flat dark or light panels, an uneven light map, the words' ink and
 * button shapes in wide gaps of prompts), go through them with a small and a 20 000-line pack, and every frame's
 * results must equal golden/ocr-hud-blocks.json, made by this test in the app before the move (RECORD_GOLDEN=1).
 */
class OcrHudBlocksTest {
    /** ARGB pixels in memory; an icon's "PNG" is a checksum of its pixels. */
    private class Pixels(override val width: Int, override val height: Int, val data: IntArray = IntArray(width * height)) : OcrPixels {
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int): Int {
            require(x in 0 until width && y in 0 until height) { "outside" }
            return data[y * width + x]
        }
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            require(x >= 0 && y >= 0 && x + width <= this.width && y + height <= this.height) { "outside" }
            for (row in 0 until height) for (column in 0 until width)
                pixels[offset + row * stride + column] = data[(y + row) * this.width + x + column]
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int): String {
            var sum = 17L
            for (row in top until top + height) for (column in left until left + width) sum = sum * 31 + getPixel(column, row)
            return "png:$width x $height:$sum"
        }
    }

    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add(message) }
    }

    private fun line(text: String, left: Int, top: Int, gapAfterFirst: Int = 14): OcrLine {
        var x = left
        val elements = text.split(' ').mapIndexed { index, word ->
            OcrElement(word, OcrRect(x, top, x + word.length * 14, top + 30), 0.9f).also { x += word.length * 14 + if (index == 0) gapAfterFirst else 14 }
        }
        return OcrLine(text, OcrRect(left, top, elements.last().boundingBox!!.right, top + 30), null, elements, 0.9f, 0f)
    }

    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        OcrRect(lines.minOf { it.boundingBox!!.left }, lines.minOf { it.boundingBox!!.top },
            lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())

    /** Dark ground, light words, and a light square in each wide gap after a prompt's first word. */
    private fun draw(width: Int, height: Int, blocks: List<OcrTextBlock>, ground: Int = 0xff202020.toInt()): Pixels {
        val pixels = Pixels(width, height)
        pixels.data.fill(ground)
        for (line in blocks.flatMap { it.lines }) {
            for (element in line.elements) ink(pixels, element.boundingBox!!, 0xffeeeeee.toInt())
            val words = line.elements
            for ((before, after) in words.zipWithNext()) {
                val gap = after.boundingBox!!.left - before.boundingBox!!.right
                if (gap >= 30) square(pixels, before.boundingBox!!.right + gap / 4, line.boundingBox!!.top + 3, gap / 2, 24, 0xffd0d0d0.toInt())
            }
        }
        return pixels
    }

    private fun ink(pixels: Pixels, box: OcrRect, colour: Int) {
        for (y in box.top + 6 until box.bottom - 6) for (x in box.left until box.right)
            if (x in 0 until pixels.width && y in 0 until pixels.height && (x - box.left) % 3 != 2) pixels.data[y * pixels.width + x] = colour
    }

    private fun square(pixels: Pixels, left: Int, top: Int, width: Int, height: Int, colour: Int) {
        for (y in top until top + height) for (x in left until left + width)
            if (x in 0 until pixels.width && y in 0 until pixels.height) pixels.data[y * pixels.width + x] = colour
    }

    private val hudArea = floatArrayOf(0.70f, 0.04f, 0.28f, 0.18f)

    @Test fun aButtonShapeInAPromptsWideGapIsCutOutAsAnIcon() {
        val prompt = block(line("Hold to skip", 20, 40, gapAfterFirst = 44))
        val icons = findButtonIcons(listOf(prompt), draw(358, 130, listOf(prompt)), hudArea)
        assertEquals(1, icons.size)
        assertTrue(icons[0].png.startsWith("png:"), icons[0].png)
        assertEquals(emptyList<ButtonIcon>(), findButtonIcons(listOf(block(line("Hold to skip", 20, 40))), draw(358, 130, emptyList()), hudArea))
    }

    @Test fun aHudAreaKeepsAPackLineAndASentenceButNotAStackOfSignLinesWithoutAButton() {
        val log = Log()
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", """{"game":"test-game","source":"en","target":"tr",
            "entries":[{"id":"1","english":"Reach the old warehouse","turkish":"Eski depoya ulaş"}]}""")
        val known = block(line("Reach the old warehouse", 10, 10))
        val sentence = block(line("You have a new message from Lucia.", 10, 50))
        val sign = block(line("AKB", 10, 90), line("FLORIANA", 10, 125))
        val blocks = listOf(known, sentence, sign)
        val kept = hudEvidence(1, blocks, draw(358, 170, blocks), hudArea, 1000, memory, HudSettleTracker(), LinkedHashSet(), log)
        assertEquals(listOf(known, sentence), kept)
        assertTrue(log.lines.any { "reason=sign" in it }, log.lines.toString())
    }

    @Test fun inAMenuTheScreenAreaLeavesClockAndPlaceNamesOut() {
        val log = Log()
        val blocks = listOf(block(line("12:45", 10, 10)), block(line("SET DESTINATION", 10, 60)))
        val kept = screenBlocks(3, blocks, draw(1280, 720, blocks), floatArrayOf(0f, 0f, 1f, 1f), 1000, ScreenTextOptions(),
            menu = true, gameMemory = null, settle = HudSettleTracker(), logged = LinkedHashSet(), ocrLog = log)
        assertEquals(listOf(blocks[1]), kept)
    }

    @Test fun everySyntheticFrameGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(::readTestResource)
        val expected = parseJsonObject(readTestResource(GOLDEN))["frames"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "frame $i: ${actual[i]}")
    }

    private fun results(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        val dialogue = sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 }.distinct().sorted()
        fun pack(lines: List<String>) = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to lines.mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to "TR $index")
            })))
        val known = dialogue.filterIndexed { index, _ -> index % 2 == 0 } + listOf("BACK", "SELECT", "RECENTER", "Hold to skip", "PHARMACY")
        val small = pack(known)
        // From 20 000 lines on, the pack's words stand for the game's English (the garbled-read rule).
        val large = pack(known + (0 until 20_000 - known.size).map { "Filler line $it about the harbour and the old warehouse" })
        val random = Random(505)
        val settles = HashMap<String, HudSettleTracker>()
        val logged = HashMap<String, MutableSet<String>>()
        return SceneScenario(dialogue, seed = 505).frames(perArea = 110).mapIndexed { number, frame ->
            val area = frame.area
            val w = area.width
            val h = area.height
            // Some frames also show a prompt with a button between its first two words.
            val prompts = if (random.nextInt(3) == 0) listOf(block(line(listOf("Hold to skip", "Press to talk",
                "Use the map", "Hold A to sprint")[random.nextInt(4)], random.nextInt(w / 2), random.nextInt((h - 40).coerceAtLeast(1)),
                gapAfterFirst = 30 + random.nextInt(60)))) else emptyList()
            val blocks = frame.result.textBlocks + prompts
            val pixels = Pixels(w, h)
            when (random.nextInt(4)) {
                0 -> pixels.data.fill(0xff1c1c24.toInt())
                1 -> pixels.data.fill(0xffd8d4c8.toInt())
                2 -> for (i in pixels.data.indices) pixels.data[i] = (0xff000000.toInt() or (0x969696 + ((i / 8 + i / w / 8) % 7) * 0x0b0b0b))
                else -> for (i in pixels.data.indices) pixels.data[i] = 0xff000000.toInt() or ((40 + (i % w) * 150 / w) * 0x010101)
            }
            val light = random.nextBoolean()
            for (line in blocks.flatMap { it.lines }) {
                for (element in line.elements) element.boundingBox?.let { ink(pixels, it, if (light) 0xfff0f0f0.toInt() else 0xff101010.toInt()) }
                for ((before, after) in line.elements.zipWithNext()) {
                    val gap = after.boundingBox!!.left - before.boundingBox!!.right
                    if (gap >= 30 && random.nextInt(4) != 0)
                        square(pixels, before.boundingBox!!.right + gap / 4, line.boundingBox!!.top + 3, gap / 2, 24, 0xffcfcfcf.toInt())
                }
            }
            val log = Log()
            val memory = if (random.nextBoolean()) large else if (random.nextBoolean()) small else null
            fun ids(list: List<OcrTextBlock>) = list.joinToString(",") { blocks.indexOf(it).toString() }
            val icons = findButtonIcons(blocks, pixels, area.region)
            val hud = hudEvidence(area.index, blocks, pixels, area.region, frame.time, memory,
                settles.getOrPut("hud${area.index}") { HudSettleTracker() }, logged.getOrPut("hud${area.index}") { LinkedHashSet() }, log,
                menu = random.nextInt(5) == 0, phone = random.nextInt(5) == 0)
            val options = ScreenTextOptions(random.nextBoolean(), random.nextBoolean(), random.nextBoolean(), random.nextBoolean())
            val screen = screenBlocks(area.index, blocks, pixels, area.region, frame.time, options, frame.menuHolds, memory,
                settles.getOrPut("screen${area.index}") { HudSettleTracker() }, logged.getOrPut("screen${area.index}") { LinkedHashSet() }, log)
            "#$number area=${area.index} icons=${icons.joinToString(";") { "${it.png}@${it.box.left.toBits()},${it.box.top.toBits()}," +
                "${it.box.right.toBits()},${it.box.bottom.toBits()}" }} hud=${ids(hud)} screen=${ids(screen)} log=${log.lines.joinToString(" | ")}"
        }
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
        const val GOLDEN = "golden/ocr-hud-blocks.json"
    }
}
