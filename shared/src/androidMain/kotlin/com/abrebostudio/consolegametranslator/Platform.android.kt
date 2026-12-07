package com.abrebostudio.consolegametranslator

import java.text.Normalizer
import java.util.Locale

actual fun <K, V> boundedLinkedMap(maxSize: Int, initialCapacity: Int, accessOrder: Boolean): MutableMap<K, V> =
    object : LinkedHashMap<K, V>(initialCapacity, .75f, accessOrder) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > maxSize
    }

actual fun <K, V> boundedLinkedMap(maxSize: () -> Int, initialCapacity: Int, accessOrder: Boolean): MutableMap<K, V> =
    object : LinkedHashMap<K, V>(initialCapacity, .75f, accessOrder) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > maxSize()
    }

actual typealias PlatformLocale = Locale

actual fun localeForTag(tag: String): PlatformLocale = Locale.forLanguageTag(tag)

actual val ROOT_LOCALE: PlatformLocale = Locale.ROOT

actual fun String.lowercaseIn(locale: PlatformLocale): String = lowercase(locale)

actual fun String.uppercaseIn(locale: PlatformLocale): String = uppercase(locale)

actual fun Char.uppercaseIn(locale: PlatformLocale): String = uppercase(locale)

actual fun Char.titlecaseIn(locale: PlatformLocale): String = titlecase(locale)

actual fun normalizeNfd(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)

actual fun normalizeNfkc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)

actual fun systemNanoTime(): Long = System.nanoTime()

internal actual inline fun <R> synchronized(lock: Any, block: () -> R): R = kotlin.synchronized(lock, block)

actual fun startBackgroundThread(name: String, work: () -> Unit) {
    Thread(work, name).apply {
        isDaemon = true
        priority = Thread.MIN_PRIORITY
    }.start()
}

actual typealias PriorityQueue<E> = java.util.PriorityQueue<E>

actual fun <E> PriorityQueue<E>.peek(): E? = peek()

actual fun <E> PriorityQueue<E>.poll(): E? = poll()

actual fun LongArray.binarySearchOf(key: Long): Int = java.util.Arrays.binarySearch(this, key)

actual fun String.codePointAtIndex(index: Int): Int = codePointAt(index)

actual fun charCountOf(codePoint: Int): Int = Character.charCount(codePoint)

actual fun isNumberCodePoint(codePoint: Int): Boolean = when (Character.getType(codePoint)) {
    Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(), Character.OTHER_NUMBER.toInt() -> true
    else -> false
}

actual typealias SnapshotOutput = java.io.DataOutputStream

actual fun SnapshotOutput.writeInt(value: Int) = writeInt(value)

actual fun SnapshotOutput.write(bytes: ByteArray) = write(bytes)

actual fun SnapshotOutput.write(bytes: ByteArray, offset: Int, length: Int) = write(bytes, offset, length)

actual fun writeIntArray(output: SnapshotOutput, values: IntArray) {
    output.writeInt(values.size)
    val buffer = java.nio.ByteBuffer.allocate(64 * 1024)
    var at = 0
    while (at < values.size) {
        val count = kotlin.math.min(values.size - at, buffer.capacity() / 4)
        buffer.clear()
        buffer.asIntBuffer().put(values, at, count)
        output.write(buffer.array(), 0, count * 4)
        at += count
    }
}

actual fun writeLongArray(output: SnapshotOutput, values: LongArray) {
    output.writeInt(values.size)
    val buffer = java.nio.ByteBuffer.allocate(64 * 1024)
    var at = 0
    while (at < values.size) {
        val count = kotlin.math.min(values.size - at, buffer.capacity() / 8)
        buffer.clear()
        buffer.asLongBuffer().put(values, at, count)
        output.write(buffer.array(), 0, count * 8)
        at += count
    }
}

actual typealias SnapshotInput = java.io.DataInputStream

actual fun SnapshotInput.readInt(): Int = readInt()

actual fun SnapshotInput.readFully(bytes: ByteArray) = readFully(bytes)

actual fun SnapshotInput.readFully(bytes: ByteArray, offset: Int, length: Int) = readFully(bytes, offset, length)

actual fun decodeIntArray(bytes: ByteArray, count: Int, target: IntArray, at: Int) {
    java.nio.ByteBuffer.wrap(bytes, 0, count * 4).asIntBuffer().get(target, at, count)
}

actual fun decodeLongArray(bytes: ByteArray, count: Int, target: LongArray, at: Int) {
    java.nio.ByteBuffer.wrap(bytes, 0, count * 8).asLongBuffer().get(target, at, count)
}

actual fun isEndOfInput(error: Throwable): Boolean = error is java.io.EOFException

actual typealias Synchronized = kotlin.jvm.Synchronized

actual typealias TaskExecutor = java.util.concurrent.Executor

actual fun TaskExecutor.tryExecute(work: () -> Unit): Boolean =
    try {
        execute(work)
        true
    } catch (_: java.util.concurrent.RejectedExecutionException) {
        false
    }

actual fun regexLiteral(text: String): String = Regex.escape(text)

actual val PUNCTUATION_OR_SPACE: String = "[\\p{Punct}\\s]+"

actual fun formatFixed(value: Float, decimals: Int): String = "%.${decimals}f".format(Locale.ROOT, value)

actual fun formatFixed(value: Double, decimals: Int): String = "%.${decimals}f".format(Locale.ROOT, value)

actual fun formatHex(value: Int, digits: Int): String = "%0${digits}x".format(Locale.ROOT, value)

actual fun sha256Digest(bytes: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)

actual fun languageDisplayName(tag: String, inLanguage: String): String =
    Locale.forLanguageTag(tag).getDisplayName(Locale.forLanguageTag(inLanguage))
