package com.abrebostudio.consolegametranslator

import kotlin.random.Random

/**
 * Synthetic OCR frames for pinning SubtitleOcrController's scene-text and area-ownership steps (3d-2, piece 3):
 * dialogue lines from the recorded sessions, plates, tilted and straight signs, pieces of signs read again, blocks
 * moving with the camera, interface words, low-confidence scraps, the GTA 6 phone's screen and the user's other
 * areas. Seeded and free of trigonometry, so every platform builds the same frames.
 */
internal class SceneScenario(private val dialogue: List<String>, seed: Int) {
    class Area(val index: Int, val region: FloatArray, val phone: Boolean, val screen: Boolean) {
        val width = (region[2] * 1280).toInt()
        val height = (region[3] * 720).toInt()
    }

    class Frame(
        val area: Area,
        val time: Long,
        val result: OcrText,
        val debugOnly: Boolean,
        val menuHolds: Boolean,
        /** The user's areas for the ownership steps (the phone's and the screen's areas after them, or -1). */
        val areas: List<FloatArray>,
        val phoneIndex: Int,
        val screenIndex: Int,
        val phoneScreen: CoverBox?,
        val phoneScreenAt: Long,
    )

    private val random = Random(seed)

    val areas = listOf(
        Area(0, floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f), phone = false, screen = false),
        Area(1, floatArrayOf(0.70f, 0.04f, 0.28f, 0.18f), phone = false, screen = false),
        Area(2, floatArrayOf(0.55f, 0.25f, 0.40f, 0.60f), phone = true, screen = false),
        Area(3, floatArrayOf(0f, 0f, 1f, 1f), phone = false, screen = true),
    )

    /** A thing on screen: its text lines, where its first line starts (crop share), and how it behaves. */
    private class Thing(
        val lines: List<String>,
        var left: Float,
        var top: Float,
        val lineHeight: Float,
        val slope: Float,
        val angle: Float,
        val confidence: Float,
        val world: Boolean,
        var framesLeft: Int,
    )

    fun frames(perArea: Int): List<Frame> = areas.flatMap { area -> stream(area, perArea) }

    private fun stream(area: Area, count: Int): List<Frame> {
        var time = 10_000L + area.index * 100_000L
        val things = mutableListOf<Thing>()
        var cameraX = 0f
        var cameraY = 0f
        return List(count) {
            time += 60 + random.nextInt(90)
            // The camera pans now and then: world text moves with it, subtitles and interface words stay.
            val panning = random.nextInt(4) == 0
            val dx = if (panning) (random.nextInt(9) - 4) * 0.012f else 0f
            val dy = if (panning) (random.nextInt(5) - 2) * 0.01f else 0f
            cameraX += dx
            cameraY += dy
            things.forEach { thing ->
                thing.framesLeft--
                if (thing.world) { thing.left += dx; thing.top += dy }
            }
            things.removeAll { it.framesLeft <= 0 }
            if (things.size < 4 && random.nextInt(3) != 0) things.add(newThing(area))
            val blocks = things.filter { random.nextInt(10) != 0 }.map { block(it, area) }
            val phoneScreen = if (random.nextBoolean()) CoverBox(0.60f + random.nextInt(10) * 0.01f, 0.30f,
                0.80f + random.nextInt(10) * 0.01f, 0.80f) else null
            Frame(
                area = area,
                time = time,
                result = OcrText(blocks.joinToString("\n") { it.text }, blocks),
                debugOnly = random.nextInt(20) == 0,
                menuHolds = random.nextInt(3) == 0,
                areas = when (random.nextInt(3)) {
                    0 -> listOf(areas[0].region)
                    1 -> listOf(areas[0].region, areas[1].region)
                    else -> listOf(areas[0].region, areas[1].region, floatArrayOf(0.02f, 0.70f, 0.25f, 0.25f), areas[2].region, areas[3].region)
                },
                phoneIndex = if (random.nextBoolean()) 3 else -1,
                screenIndex = if (random.nextBoolean()) 4 else -1,
                phoneScreen = phoneScreen,
                phoneScreenAt = time - random.nextInt(3000),
            )
        }
    }

    private fun newThing(area: Area): Thing {
        val left = 0.05f + random.nextInt(60) * 0.01f
        val top = 0.05f + random.nextInt(70) * 0.01f
        return when (random.nextInt(9)) {
            0, 1, 2 -> {
                val text = dialogue[random.nextInt(dialogue.size)]
                val speaker = if (random.nextInt(4) == 0) SPEAKERS[random.nextInt(SPEAKERS.size)] + ": " else ""
                val words = (speaker + text).split(' ').filter { it.isNotEmpty() }
                val lines = if (words.size > 9) listOf(words.take(words.size / 2), words.drop(words.size / 2)) else listOf(words)
                val subtitle = area.index == 0 && random.nextInt(3) != 0
                Thing(lines.map { it.joinToString(" ") }, if (subtitle) 0.15f + random.nextInt(10) * 0.01f else left,
                    if (subtitle) 0.35f + random.nextInt(20) * 0.01f else top, 0.16f + random.nextInt(4) * 0.02f,
                    0f, (random.nextInt(5) - 2) * 0.5f, 0.55f + random.nextInt(45) * 0.01f, world = false,
                    framesLeft = 8 + random.nextInt(20))
            }
            3 -> Thing(PLATES[random.nextInt(PLATES.size)], left, top, 0.10f, 0f, 0f, 0.8f, world = true, framesLeft = 4 + random.nextInt(10))
            4 -> {
                val tilt = random.nextInt(TILTS.size)
                Thing(listOf(TILTED_SIGNS[random.nextInt(TILTED_SIGNS.size)]), left, top, 0.12f, TILTS[tilt], ANGLES[tilt], 0.7f,
                    world = true, framesLeft = 4 + random.nextInt(10))
            }
            5 -> Thing(listOf(SIGN_PIECES[random.nextInt(SIGN_PIECES.size)]), left, top, 0.12f, 0f, 0f, 0.75f,
                world = random.nextBoolean(), framesLeft = 3 + random.nextInt(8))
            6 -> Thing(SIGN_LINES[random.nextInt(SIGN_LINES.size)], left, top, 0.10f, 0f, 0f, 0.8f, world = true, framesLeft = 4 + random.nextInt(8))
            7 -> Thing(listOf(UI_WORDS[random.nextInt(UI_WORDS.size)]), left, top, 0.09f, 0f, 0f, 0.9f, world = false, framesLeft = 5 + random.nextInt(15))
            else -> Thing(listOf(SCRAPS[random.nextInt(SCRAPS.size)]), left, top, 0.08f, 0f, 0f, 0.25f + random.nextInt(30) * 0.01f,
                world = random.nextBoolean(), framesLeft = 2 + random.nextInt(4))
        }
    }

    /** The thing as ML Kit would give it: one block of lines, each with its words' boxes (pixels of the crop). */
    private fun block(thing: Thing, area: Area): OcrTextBlock {
        val w = area.width
        val h = area.height
        val lines = thing.lines.mapIndexed { row, text ->
            val words = text.split(' ').filter { it.isNotEmpty() }
            val charWidth = thing.lineHeight * 0.55f * h / w
            var x = thing.left
            val top = thing.top + row * thing.lineHeight * 1.2f
            val elements = words.map { word ->
                val wordLeft = x
                val wordRight = x + word.length * charWidth
                x = wordRight + charWidth
                // A tilted line climbs along its words.
                val lift = (wordLeft - thing.left) * thing.slope * w / h
                val box = OcrRect((wordLeft * w).toInt(), ((top - lift) * h).toInt(), (wordRight * w).toInt(),
                    ((top - lift + thing.lineHeight) * h).toInt())
                OcrElement(word, box, (thing.confidence + random.nextInt(10) * 0.01f).coerceAtMost(1f))
            }
            val box = if (elements.isEmpty()) null else OcrRect(elements.minOf { it.boundingBox!!.left }, elements.minOf { it.boundingBox!!.top },
                elements.maxOf { it.boundingBox!!.right }, elements.maxOf { it.boundingBox!!.bottom })
            val corners = box?.let { arrayOf(OcrPoint(it.left, it.top), OcrPoint(it.right, it.top), OcrPoint(it.right, it.bottom), OcrPoint(it.left, it.bottom)) }
            OcrLine(text, box, corners, elements, thing.confidence, thing.angle)
        }
        val boxes = lines.mapNotNull { it.boundingBox }
        val box = if (boxes.isEmpty()) null else OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
        return OcrTextBlock(lines.joinToString("\n") { it.text }, box, lines)
    }

    private companion object {
        val SPEAKERS = listOf("Lucia", "Jason", "ISABELLA", "Cal")
        val PLATES = listOf(listOf("8ZJK 264"), listOf("LEO-4821"), listOf("D1D LRR"), listOf("DLD LRR"), listOf("LEONIDA", "7KX 552"))
        val TILTED_SIGNS = listOf("THE ONLY GOOD SUIT IS A", "PHARMACY OPEN 24 HOURS", "Fresh fish every day")
        val TILTS = listOf(0.14f, 0.27f, 0.36f, 0.47f)
        val ANGLES = listOf(8f, 15f, 20f, 25f)
        val SIGN_PIECES = listOf("SUIT", "PHARMACY", "fresh fish", "OPEN 24")
        val SIGN_LINES = listOf(listOf("AKB", "FLORIANA"), listOf("RACE FANS", "WELCOME"), listOf("NO!", "GET DOWN!"))
        val UI_WORDS = listOf("BACK", "SELECT", "2D VIEW", "RECENTER", "Hold to skip")
        val SCRAPS = listOf("ae", "Th", "ok", "I'm", "Ugh.")
    }
}
