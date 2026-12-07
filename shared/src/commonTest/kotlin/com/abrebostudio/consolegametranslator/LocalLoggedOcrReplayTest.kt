package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** User gameplay OCR, with a simulated 600 ms local model so reads arrive during inference. */
class LocalLoggedOcrReplayTest {
    @Test fun reportedDialogueContinuesAfterTheRoomLineWithoutAnInferenceBacklog() {
        val sessions = parseJsonObject(readTestResource("local-ocr-2026-11-16.json"))["sessions"] as List<*>
        for (sessionIndex in sessions.indices) {
            val session = sessions[sessionIndex] as Map<*, *>
            val rows = (session["rows"] as List<*>).map { it as Map<*, *> }
            var time = 0L
            var index = 0
            var current: String? = null
            var translating: String? = null
            var visible = false
            var lastNonempty = 0L
            var calls = 0
            val cache = mutableMapOf<String, String>()
            val delivered = mutableListOf<Pair<Long, String>>()
            val tasks = ArrayDeque<() -> Unit>()
            val queue = LatestLocalTranslationQueue(testExecutor { tasks.add(it) })
            val policy = DeepLOcrPolicy { time }

            fun millis(value: String): Long {
                val parts = value.split(':', '.')
                return ((parts[0].toLong() * 60 + parts[1].toLong()) * 60 + parts[2].toLong()) * 1000 + parts[3].toLong()
            }
            lateinit var read: (Map<*, *>) -> Unit
            read = { row ->
                val text = row["text"] as String
                val confidence = (row["confidence"] as Number).toDouble().toFloat()
                if (text.isBlank() || confidence < .35f) {
                    policy.discardPending()
                    if (time - lastNonempty > 2000) { policy.clear(); current = null; translating = null; visible = false }
                } else {
                    lastNonempty = time
                    val confirmed = policy.observe(text, confidence, "en", 67)
                    if (confirmed != null) {
                        if (current != confirmed.key) { current = confirmed.key; visible = false }
                        if (!visible) {
                            val cached = cache[confirmed.key]
                            if (cached != null) { visible = true; delivered.add(time to cached) }
                            else if (translating != confirmed.key) {
                                translating = confirmed.key
                                queue.submit(0, confirmed.key) {
                                    calls++
                                    val finish = time + 600
                                    while (index < rows.size && millis(rows[index]["time"] as String) <= finish) {
                                        val next = rows[index++]
                                        time = millis(next["time"] as String)
                                        read(next)
                                    }
                                    time = finish
                                    cache[confirmed.key] = confirmed.text
                                    if (translating == confirmed.key) translating = null
                                    if (current == confirmed.key && policy.requestKey == confirmed.key) {
                                        visible = true; delivered.add(time to confirmed.text)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            while (index < rows.size || tasks.isNotEmpty()) {
                if (tasks.isNotEmpty()) tasks.removeFirst()()
                else {
                    val row = rows[index++]
                    time = millis(row["time"] as String)
                    read(row)
                }
            }
            for (fragment in listOf("his room all day", "other people to go with", "marina", "clear my head")) {
                assertTrue(delivered.any { it.second.contains(fragment, ignoreCase = true) }, "${session["name"]}: missing $fragment")
            }
            val firstNextLine = rows
                .first { (it["text"] as String).contains("other people to go with", ignoreCase = true) }
            val nextDelivery = delivered.first { it.second.contains("other people to go with", ignoreCase = true) }
            val delay = nextDelivery.first - millis(firstNextLine["time"] as String)
            println("LOCAL_REPLAY session=${session["name"]} reads=${rows.size} inferences=$calls nextLineDelayMs=$delay")
            assertTrue(delay in 0..2500, "New dialogue must not disappear while OCR variants churn")
            assertTrue(calls < rows.size / 5, "Work must be bounded by real dialogue, not every OCR frame")
        }
    }
}
