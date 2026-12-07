package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * Pins SubtitleOcrController's cover units of an area (3d-2, piece 7a) before they move: [SceneScenario]'s frames with
 * sender names over messages and drawn panels go through the area, phone and screen cover steps and the screen's
 * colours, and every frame's units must equal golden/ocr-cover-units.json, made by this test in the app before the
 * move (RECORD_GOLDEN=1).
 */
class OcrCoverUnitsTest {
    private class Pixels(override val width: Int, override val height: Int) : OcrPixels {
        val data = IntArray(width * height)
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int): Int {
            require(x in 0 until width && y in 0 until height) { "outside" }
            return data[y * width + x]
        }
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            for (row in 0 until height) for (column in 0 until width) pixels[offset + row * stride + column] = getPixel(x + column, y + row)
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = "png"
        fun fill(box: OcrRect, pad: Int, colour: Int) {
            for (y in (box.top - pad).coerceAtLeast(0) until (box.bottom + pad).coerceAtMost(height))
                for (x in (box.left - pad).coerceAtLeast(0) until (box.right + pad).coerceAtMost(width)) data[y * width + x] = colour
        }
    }

    private fun line(text: String, left: Int, top: Int, height: Int = 24): OcrLine {
        var x = left
        val elements = text.split(' ').map { word ->
            OcrElement(word, OcrRect(x, top, x + word.length * 12, top + height), 0.9f).also { x += word.length * 12 + 12 }
        }
        return OcrLine(text, OcrRect(left, top, x - 12, top + height), null, elements, 0.9f, 0f)
    }

    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        OcrRect(lines.minOf { it.boundingBox!!.left }, lines.minOf { it.boundingBox!!.top },
            lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())

    @Test fun twoSpeakersInTheSubtitleStripAreTwoUnits() {
        val blocks = listOf(block(line("Cal: Look, I'm sorry.", 40, 20), line("Jason: I keep telling him.", 40, 60)))
        val area = areaCoverUnits(blocks, blocks, 742, 158, floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f), subtitleRegion = true)
        assertEquals(listOf("Cal: Look, I'm sorry.", "Jason: I keep telling him."), area.units.map { it.text })
        assertNull(area.sender)
    }

    @Test fun aSendersNameOverAMessageInAHudAreaIsNoUnitOfItsOwn() {
        val blocks = listOf(block(line("Donnie", 20, 10)), block(line("Good work covering with Brian.", 20, 50),
            line("Left a taste of the profits.", 20, 80)))
        val area = areaCoverUnits(blocks, blocks, 358, 130, floatArrayOf(0.70f, 0.04f, 0.28f, 0.18f), subtitleRegion = false)
        assertEquals("Donnie", area.sender)
        assertTrue(area.units.none { it.text == "Donnie" })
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
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json(mapOf("game" to "test-game",
            "source" to "en", "target" to "tr", "entries" to (listOf("Donnie's Trailer", "SET DESTINATION", "Map") +
                dialogue.filterIndexed { i, _ -> i % 4 == 0 }).mapIndexed { index, text ->
                mapOf("id" to "$index", "english" to text, "turkish" to "TR $index")
            })))
        val random = Random(77)
        return SceneScenario(dialogue, seed = 707).frames(perArea = 100).mapIndexed { number, frame ->
            val area = frame.area
            val w = area.width
            val h = area.height
            // A sender's name above a message, a list entry with its icon read as a letter, a place card now and then.
            val extra = mutableListOf<OcrTextBlock>()
            if (random.nextInt(3) == 0) {
                val top = random.nextInt((h - 90).coerceAtLeast(1))
                extra += block(line(listOf("Donnie", "Lucia", "Burned Man", "Cal")[random.nextInt(4)], 10, top))
                extra += block(line(dialogue[random.nextInt(dialogue.size)].take(40), 10, top + 34), line("See you there.", 10, top + 62))
            }
            if (random.nextInt(4) == 0) extra += block(line(listOf("P Donnie's Trailer", "SET DESTINATION", "VICE CITY", "JASON & LUCIA")[random.nextInt(4)],
                random.nextInt((w / 2).coerceAtLeast(1)), random.nextInt((h - 30).coerceAtLeast(1))))
            val blocks = frame.result.textBlocks + extra
            val shielded = if (random.nextBoolean()) blocks else blocks.filterIndexed { i, _ -> i % 3 != 1 }
            val pixels = Pixels(w, h)
            pixels.data.fill(if (random.nextBoolean()) 0xff1a1e2a.toInt() else 0xff8a9aa0.toInt())
            for (b in blocks) b.boundingBox?.let { box ->
                if (random.nextInt(3) == 0) pixels.fill(box, 6, listOf(0xff101820.toInt(), 0xfff2f0e8.toInt(), 0xff2050a0.toInt())[random.nextInt(3)])
                for (l in b.lines) for (e in l.elements) e.boundingBox?.let { pixels.fill(it, -4, if (random.nextBoolean()) 0xffffffff.toInt() else 0xff000000.toInt()) }
            }
            fun box(b: CoverBox) = "${b.left.toBits()},${b.top.toBits()},${b.right.toBits()},${b.bottom.toBits()}"
            fun units(list: List<CoverUnit>) = list.joinToString(";") { "${it.text}@${box(it.box)}/${it.lineHeight.toBits()}/${it.prompt}" }
            val asStrip = areaCoverUnits(blocks, shielded, w, h, area.region, subtitleRegion = true)
            val asHud = areaCoverUnits(blocks, shielded, w, h, area.region, subtitleRegion = false)
            val menu = random.nextBoolean()
            val screen = screenCoverUnits(blocks, w, h, area.region, if (random.nextBoolean()) memory else null, menu = menu)
            val colours = screen.mapNotNull { unit -> screenColoursOf(unit.box, pixels, area.region)?.let { "${it.background}/${it.text}" } }
            "#$number area=${area.index} strip=${units(asStrip.units)} sender=${asStrip.sender} hud=${units(asHud.units)} " +
                "sender=${asHud.sender} phoneSender=${phoneCoverSender(shielded, w, h, area.region)} menu=$menu " +
                "screen=${units(screen)} colours=${colours.joinToString(";").ifEmpty { "-" }}"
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
        const val GOLDEN = "golden/ocr-cover-units.json"
    }
}
