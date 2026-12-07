package com.abrebostudio.consolegametranslator

/**
 * Small platform calls the shared engine needs. Android keeps the exact Java call it made before the move
 * (docs/ios/README.md, "Kotlin Multiplatform"); iOS gives the same result with Kotlin or Foundation.
 *
 * Locking: `@Synchronized` below is `kotlin.jvm.Synchronized` on Android and does nothing on iOS, so the iOS
 * layer must drive each engine object from one serial queue.
 */

/**
 * A map in insertion order, or in access order when [accessOrder] is set, that drops its eldest entry once a new
 * key makes it larger than [maxSize]. On Android: `java.util.LinkedHashMap` with `removeEldestEntry`.
 */
expect fun <K, V> boundedLinkedMap(maxSize: Int, initialCapacity: Int = 16, accessOrder: Boolean = false): MutableMap<K, V>

/** [boundedLinkedMap] whose limit is read at each insertion (`removeEldestEntry` reading a `var`). */
expect fun <K, V> boundedLinkedMap(maxSize: () -> Int, initialCapacity: Int, accessOrder: Boolean): MutableMap<K, V>

/** A language's case rules. On Android: `java.util.Locale` itself, so Android callers pass their Locale. */
expect class PlatformLocale

/** `Locale.forLanguageTag(tag)` on Android ("tr", "en-US"). */
expect fun localeForTag(tag: String): PlatformLocale

/** `Locale.ROOT` on Android; the same rules as Kotlin's parameterless `lowercase()`/`uppercase()`. */
expect val ROOT_LOCALE: PlatformLocale

/** `lowercase(locale)` on Android. */
expect fun String.lowercaseIn(locale: PlatformLocale): String

/** `uppercase(locale)` on Android. */
expect fun String.uppercaseIn(locale: PlatformLocale): String

/** `Char.uppercase(locale)` on Android. */
expect fun Char.uppercaseIn(locale: PlatformLocale): String

/** `Char.titlecase(locale)` on Android. */
expect fun Char.titlecaseIn(locale: PlatformLocale): String

/** `java.text.Normalizer.normalize(text, Form.NFD)` on Android. */
expect fun normalizeNfd(text: String): String

/** `java.text.Normalizer.normalize(text, Form.NFKC)` on Android. */
expect fun normalizeNfkc(text: String): String

/** `System.nanoTime()` on Android: monotonic, only differences between two reads mean anything. */
expect fun systemNanoTime(): Long

/** `kotlin.synchronized(lock, block)` on Android; no lock on iOS (see the note at the top). */
internal expect inline fun <R> synchronized(lock: Any, block: () -> R): R

/** On Android a daemon `Thread` named [name] at `Thread.MIN_PRIORITY`; on iOS a low-priority background queue. */
expect fun startBackgroundThread(name: String, work: () -> Unit)

/** `java.util.PriorityQueue` on Android: [peek] and [poll] give the least element by the comparator. */
expect class PriorityQueue<E>(initialCapacity: Int, comparator: Comparator<in E>) : MutableCollection<E>

expect fun <E> PriorityQueue<E>.peek(): E?

expect fun <E> PriorityQueue<E>.poll(): E?

/** `java.util.Arrays.binarySearch(this, key)` on Android: an index of [key], or -(insertion point) - 1. */
expect fun LongArray.binarySearchOf(key: Long): Int

/** `String.codePointAt(index)` on Android. */
expect fun String.codePointAtIndex(index: Int): Int

/** `Character.charCount(codePoint)` on Android. */
expect fun charCountOf(codePoint: Int): Int

/** Unicode categories Nd, Nl and No (`Character.getType`) on Android. */
expect fun isNumberCodePoint(codePoint: Int): Boolean

/**
 * Where a game index snapshot is written: `java.io.DataOutputStream` on Android (big-endian).
 * Not available on iOS yet; iOS parses the pack JSON (docs/ios/asama-3-plan.md, 3c).
 */
expect class SnapshotOutput

expect fun SnapshotOutput.writeInt(value: Int)

expect fun SnapshotOutput.write(bytes: ByteArray)

expect fun SnapshotOutput.write(bytes: ByteArray, offset: Int, length: Int)

/** The array's size, then its values, written through a 64 KiB buffer. */
expect fun writeIntArray(output: SnapshotOutput, values: IntArray)

expect fun writeLongArray(output: SnapshotOutput, values: LongArray)

/** Where a snapshot is read from: `java.io.DataInputStream` on Android. */
expect class SnapshotInput

expect fun SnapshotInput.readInt(): Int

expect fun SnapshotInput.readFully(bytes: ByteArray)

expect fun SnapshotInput.readFully(bytes: ByteArray, offset: Int, length: Int)

/** [count] big-endian ints from the start of [bytes] into [target] at [at] (`ByteBuffer.asIntBuffer` on Android). */
expect fun decodeIntArray(bytes: ByteArray, count: Int, target: IntArray, at: Int)

expect fun decodeLongArray(bytes: ByteArray, count: Int, target: LongArray, at: Int)

/** `java.io.EOFException` on Android: the input ended early. */
expect fun isEndOfInput(error: Throwable): Boolean

/**
 * `kotlin.jvm.Synchronized` on Android (a typealias, so the bytecode is the same as before the move);
 * no lock on iOS (see the note at the top).
 */
@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
expect annotation class Synchronized()

/** Runs work later on another thread: `java.util.concurrent.Executor` on Android. */
expect interface TaskExecutor

/** `execute(work)` on Android; false when the executor refuses it (`RejectedExecutionException`: shut down). */
expect fun TaskExecutor.tryExecute(work: () -> Unit): Boolean

/**
 * A regex that matches [text] literally: `Regex.escape` on Android (`\Q…\E`). On iOS each special character is
 * escaped instead, as Kotlin/Native's regex cannot read `\Q…\E` inside an inline flag group such as `(?i:…)`.
 */
expect fun regexLiteral(text: String): String

/**
 * canonicalTranslationKey's separators: `[\p{Punct}\s]+` on Android. Kotlin/Native's `\p{Punct}` also takes the
 * digits 0-9 (a bug, seen in 3d-2), so iOS writes out Java's ASCII punctuation `!"#$%&'()*+,-./:;<=>?@[\]^_`{|}~`.
 */
expect val PUNCTUATION_OR_SPACE: String

/** [value] with [decimals] digits after the point: `"%.<decimals>f".format(Locale.ROOT, value)` on Android (debug logs). */
expect fun formatFixed(value: Float, decimals: Int): String

/** [value] with [decimals] digits after the point: `"%.<decimals>f".format(Locale.ROOT, value)` on Android (debug logs). */
expect fun formatFixed(value: Double, decimals: Int): String

/** [value] as at least [digits] lower-case hex digits: `"%0<digits>x".format(Locale.ROOT, value)` on Android. */
expect fun formatHex(value: Int, digits: Int): String

/** SHA-256 of [bytes]: `MessageDigest.getInstance("SHA-256").digest(bytes)` on Android, CommonCrypto on iOS. */
expect fun sha256Digest(bytes: ByteArray): ByteArray

/**
 * The name of language [tag] in language [inLanguage]: `Locale.forLanguageTag(tag).getDisplayName(
 * Locale.forLanguageTag(inLanguage))` on Android (DeepL's language list), NSLocale on iOS.
 */
expect fun languageDisplayName(tag: String, inLanguage: String): String
