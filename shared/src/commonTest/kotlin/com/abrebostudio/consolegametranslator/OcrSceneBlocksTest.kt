package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * Pins SubtitleOcrController's scene-text and area-ownership steps (3d-2, piece 3) before they move: synthetic
 * frames ([SceneScenario]) go through them and every frame's kept blocks and log lines must equal
 * golden/ocr-scene-blocks.json, made by this test in the app before the move (RECORD_GOLDEN=1).
 */
class OcrSceneBlocksTest {
    private class Log : OcrLog {
        val lines = mutableListOf<String>()
        override val enabled = true
        override fun info(message: String) { lines.add(message) }
    }

    private val subtitleStrip = floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)

    private fun line(text: String, left: Int, top: Int, height: Int = 30, angle: Float = 0f, confidence: Float = 0.9f): OcrLine {
        var x = left
        val elements = text.split(' ').map { word ->
            OcrElement(word, OcrRect(x, top, x + word.length * 14, top + height), confidence).also { x += word.length * 14 + 14 }
        }
        return OcrLine(text, OcrRect(left, top, x - 14, top + height), null, elements, confidence, angle)
    }

    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        OcrRect(lines.minOf { it.boundingBox!!.left }, lines.minOf { it.boundingBox!!.top },
            lines.maxOf { it.boundingBox!!.right }, lines.maxOf { it.boundingBox!!.bottom }), lines.toList())

    private fun subtitleRead(blocks: List<OcrTextBlock>, now: Long, band: SubtitleBand, words: SceneWordMemory,
        motion: SceneMotionTracker, log: Log) = withoutSceneText(OcrText("", blocks), 742, 158, subtitleStrip, 0,
        phoneArea = false, screenArea = false, subtitleRegion = true, debugOnly = false, subtitleBand = band,
        sceneWords = words, motion = motion, ocrStartedAt = now, now = now, screenMenuHolds = { false }, log = log)

    @Test fun aTiltedSignIsDroppedAndAStraightPieceOfItReadMomentsLaterToo() {
        val band = SubtitleBand(); val words = SceneWordMemory(); val motion = SceneMotionTracker(); val log = Log()
        val dialogue = block(line("We should leave before nightfall, Lucia.", 120, 100))
        val sign = block(line("THE ONLY GOOD SUIT IS A", 400, 10, angle = 20f))
        assertEquals(listOf(dialogue), subtitleRead(listOf(dialogue, sign), 1000, band, words, motion, log))
        val piece = block(line("SUIT", 420, 20))
        assertEquals(emptyList<OcrTextBlock>(), subtitleRead(listOf(piece), 1100, band, words, motion, log))
        assertEquals(listOf("tilted", "scene_text_seen"), log.lines.map { it.substringAfter("reason=").substringBefore(' ') })
    }

    @Test fun aPlateInTheSubtitleStripIsDroppedAndABlockMovingWithTheCameraToo() {
        val band = SubtitleBand(); val words = SceneWordMemory(); val motion = SceneMotionTracker(); val log = Log()
        val plate = block(line("8ZJK 264", 300, 20))
        assertEquals(emptyList<OcrTextBlock>(), subtitleRead(listOf(plate), 1000, band, words, motion, log))
        assertEquals(1, subtitleRead(listOf(block(line("Open fresh oysters", 500, 10))), 1100, band, words, motion, log).size)
        assertEquals(0, subtitleRead(listOf(block(line("Open fresh oysters", 560, 30))), 1200, band, words, motion, log).size)
        assertTrue(log.lines.last().contains("reason=moving"), log.lines.last())
    }

    @Test fun textOnThePhoneScreenIsLeftToThePhoneAreaWhileThePhoneIsUp() {
        val log = Log()
        val onPhone = block(line("Meet me at the docks", 300, 60))
        val elsewhere = block(line("Press X to talk", 20, 60))
        val phone = CoverBox(0.40f, 0.70f, 0.75f, 0.95f)
        assertEquals(listOf(elsewhere), withoutPhoneText(0, listOf(onPhone, elsewhere), 742, 158, subtitleStrip, 4500,
            phone, 4000, 3, log))
        assertEquals(2, withoutPhoneText(0, listOf(onPhone, elsewhere), 742, 158, subtitleStrip, 4001 + GtaPhone.SHIELD_MILLIS,
            phone, 4000, 3, log).size)
        assertTrue(log.lines.single().contains("reason=gta_phone"))
    }

    @Test fun theScreenAreaLeavesTextInsideAUserAreaToThatArea() {
        val log = Log()
        val inUserArea = block(line("We should go", 400, 600))
        val free = block(line("SET DESTINATION", 600, 100))
        assertEquals(listOf(free), withoutUserAreasText(3, listOf(inUserArea, free), 1280, 720, floatArrayOf(0f, 0f, 1f, 1f),
            listOf(subtitleStrip, floatArrayOf(0.7f, 0.04f, 0.28f, 0.18f), floatArrayOf(0.55f, 0.25f, 0.4f, 0.6f), floatArrayOf(0f, 0f, 1f, 1f)),
            2, log))
        assertTrue(log.lines.single().contains("reason=user_area"))
    }

    @Test fun everySyntheticFrameGivesTheSameResultsAsBeforeTheMove() {
        val actual = results(dialogue(::readTestResource))
        val expected = parseJsonObject(readTestResource(GOLDEN))["frames"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) assertEquals(expected[i], hash(actual[i]), "frame $i: ${actual[i]}")
        // The frames reach every decision of the two steps.
        val seen = reasons(actual)
        for (reason in listOf("tilted", "plate", "sign", "moving", "scene_text_seen", "low_confidence", "other_area", "gta_phone", "user_area"))
            assertTrue(reason in seen, "$reason in $seen")
    }

    private fun reasons(lines: List<String>) = Regex("reason=([a-z_]+)").findAll(lines.joinToString("\n"))
        .groupingBy { it.groupValues[1] }.eachCount()

    /** One line per frame: the scene step's kept blocks, then each ownership step's, with every log line. */
    private fun results(dialogue: List<String>): List<String> {
        val scenario = SceneScenario(dialogue, seed = 2026)
        val bands = HashMap<Int, SubtitleBand>()
        val words = HashMap<Int, SceneWordMemory>()
        val motions = HashMap<Int, SceneMotionTracker>()
        return scenario.frames(perArea = 160).mapIndexed { number, frame ->
            val log = Log()
            val area = frame.area
            val blocks = frame.result.textBlocks
            val subtitleRegion = !area.screen && !area.phone && isSubtitleShapedRegion(area.region)
            val kept = withoutSceneText(frame.result, area.width, area.height, area.region, area.index, area.phone, area.screen,
                subtitleRegion, frame.debugOnly, bands.getOrPut(area.index) { SubtitleBand() },
                if (frame.debugOnly) null else words.getOrPut(area.index) { SceneWordMemory() },
                if (frame.debugOnly) null else motions.getOrPut(area.index) { SceneMotionTracker() },
                frame.time, frame.time, { frame.menuHolds }, log)
            fun ids(list: List<OcrTextBlock>) = list.joinToString(",") { blocks.indexOf(it).toString() }
            val phone = withoutPhoneText(area.index, blocks, area.width, area.height, area.region, frame.time,
                frame.phoneScreen, frame.phoneScreenAt, frame.phoneIndex, log)
            val others = withoutOtherAreasText(area.index, blocks, area.width, area.height, area.region,
                frame.areas, frame.phoneIndex, frame.screenIndex, log)
            val users = withoutUserAreasText(area.index, blocks, area.width, area.height, area.region,
                frame.areas, frame.phoneIndex, log)
            "#$number area=${area.index} t=${frame.time} scene=${ids(kept)} phone=${ids(phone)} others=${ids(others)} " +
                "users=${ids(users)} log=${log.lines.joinToString(" | ")}"
        }
    }

    private fun dialogue(read: (String) -> String): List<String> {
        val sessions = parseJsonObject(read("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        return sessions.flatMap { session ->
            ((session as Map<*, *>)["rows"] as List<*>).map { (it as Map<*, *>)["text"] as String }
        }.filter { it.count(Char::isLetter) >= 8 }.distinct().sorted()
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
        const val GOLDEN = "golden/ocr-scene-blocks.json"
    }
}
