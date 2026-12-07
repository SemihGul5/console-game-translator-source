package com.abrebostudio.consolegametranslator

import kotlin.test.*

class LatestLocalTranslationQueueTest {
    private class Worker {
        val work = ArrayDeque<() -> Unit>()
        val executor = testExecutor { work.add(it) }
        fun execute(command: () -> Unit) { work.add(command) }
        fun drain() { while (work.isNotEmpty()) work.removeFirst()() }
    }

    @Test fun oneRunningJobRetainsOnlyTheLatestPendingReadForEachRegion() {
        val worker = Worker()
        val queue = LatestLocalTranslationQueue(worker.executor)
        val calls = mutableListOf<String>()
        queue.submit(0, "first") {
            calls.add("first")
            repeat(1000) { index -> queue.submit(0, "variant $index") { calls.add("variant $index") } }
            queue.submit(1, "other region") { calls.add("other region") }
        }
        worker.drain()
        assertEquals(listOf("first", "variant 999", "other region"), calls)
    }

    @Test fun returningToTheRunningReadingDoesNotDuplicateInferenceOrKeepAnObsoleteVariant() {
        val worker = Worker()
        val queue = LatestLocalTranslationQueue(worker.executor)
        var calls = 0
        queue.submit(0, "current") {
            calls++
            queue.submit(0, "noise") { error("Obsolete variant") }
            repeat(1000) { queue.submit(0, "current") { error("Duplicate inference") } }
        }
        worker.drain()
        assertEquals(1, calls)
    }

    @Test fun aLanguageChangeOrModelCloseCanRunBeforeTheNextInference() {
        val worker = Worker()
        val queue = LatestLocalTranslationQueue(worker.executor)
        val calls = mutableListOf<String>()
        queue.submit(0, "old model") {
            calls.add("old model")
            queue.submit(0, "new model") { calls.add("new model") }
            worker.execute { calls.add("close old model") }
        }
        worker.drain()
        assertEquals(listOf("old model", "close old model", "new model"), calls)
    }

    @Test fun stoppingClearsPendingWorkAndAllowsAFreshSessionToStart() {
        val worker = Worker()
        val queue = LatestLocalTranslationQueue(worker.executor)
        queue.submit(0, "stopped") { error("Stopped session") }
        queue.clear()
        var calls = 0
        queue.submit(0, "new session") { calls++ }
        worker.drain()
        assertEquals(1, calls)
    }

    @Test fun closingTheExecutorCannotCrashAQueuedOcrCallback() {
        val queue = LatestLocalTranslationQueue(closedExecutor())
        repeat(100) { queue.submit(0, "stopped $it") { error("Closed worker must not run") } }
        queue.clear()
    }
}
