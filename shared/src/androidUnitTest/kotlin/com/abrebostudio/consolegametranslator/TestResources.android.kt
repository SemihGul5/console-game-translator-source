package com.abrebostudio.consolegametranslator

/** On the test classpath (shared/build.gradle.kts adds the fixture folders). */
internal actual fun readTestResource(name: String): String =
    requireNotNull(TestResourceAnchor::class.java.getResourceAsStream("/$name")) { "No test resource $name" }
        .bufferedReader().use { it.readText() }

private object TestResourceAnchor

internal actual fun testExecutor(execute: (() -> Unit) -> Unit): TaskExecutor =
    java.util.concurrent.Executor { command -> execute(command::run) }

internal actual fun closedExecutor(): TaskExecutor =
    java.util.concurrent.Executor { throw java.util.concurrent.RejectedExecutionException("closed") }
