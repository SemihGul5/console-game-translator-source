package com.abrebostudio.consolegametranslator

import kotlin.time.TimeSource
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSLocale
import platform.Foundation.NSString
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.lowercaseStringWithLocale
import platform.Foundation.precomposedStringWithCompatibilityMapping
import platform.Foundation.uppercaseStringWithLocale
import platform.darwin.DISPATCH_QUEUE_PRIORITY_LOW
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue

actual fun <K, V> boundedLinkedMap(maxSize: Int, initialCapacity: Int, accessOrder: Boolean): MutableMap<K, V> =
    BoundedLinkedMap({ maxSize }, accessOrder, LinkedHashMap(initialCapacity))

actual fun <K, V> boundedLinkedMap(maxSize: () -> Int, initialCapacity: Int, accessOrder: Boolean): MutableMap<K, V> =
    BoundedLinkedMap(maxSize, accessOrder, LinkedHashMap(initialCapacity))

/** java.util.LinkedHashMap's eviction and access order: reads and re-puts move a key last; only a new key evicts. */
private class BoundedLinkedMap<K, V>(
    private val maxSize: () -> Int,
    private val accessOrder: Boolean,
    private val map: LinkedHashMap<K, V>,
) : MutableMap<K, V> by map {
    @Suppress("UNCHECKED_CAST")
    override fun get(key: K): V? {
        if (!accessOrder || !map.containsKey(key)) return map[key]
        val value = map.remove(key) as V
        map[key] = value
        return value
    }

    override fun put(key: K, value: V): V? {
        val existed = map.containsKey(key)
        val previous = if (accessOrder && existed) map.remove(key) else null
        val replaced = map.put(key, value)
        if (!existed && map.size > maxSize()) map.remove(map.keys.first())
        return if (accessOrder && existed) previous else replaced
    }

    override fun putAll(from: Map<out K, V>) = from.forEach { (key, value) -> put(key, value) }
}

/** [ns] is null for the root locale, whose rules are Kotlin's own parameterless case mapping (as on the JVM). */
actual class PlatformLocale internal constructor(internal val ns: NSLocale?)

actual fun localeForTag(tag: String): PlatformLocale =
    PlatformLocale(NSLocale(localeIdentifier = tag))

actual val ROOT_LOCALE: PlatformLocale = PlatformLocale(null)

@Suppress("CAST_NEVER_SUCCEEDS")
private fun String.ns() = this as NSString

actual fun String.lowercaseIn(locale: PlatformLocale): String =
    locale.ns?.let { ns().lowercaseStringWithLocale(it) } ?: lowercase()

actual fun String.uppercaseIn(locale: PlatformLocale): String =
    locale.ns?.let { ns().uppercaseStringWithLocale(it) } ?: uppercase()

actual fun Char.uppercaseIn(locale: PlatformLocale): String = toString().uppercaseIn(locale)

/** The JVM's `Char.titlecase(Locale)`, step by step. */
actual fun Char.titlecaseIn(locale: PlatformLocale): String {
    val localizedUppercase = uppercaseIn(locale)
    if (localizedUppercase.length > 1) {
        return if (this == 'ŉ') localizedUppercase else localizedUppercase[0] + localizedUppercase.substring(1).lowercase()
    }
    if (localizedUppercase != uppercase()) return localizedUppercase
    return titlecaseChar().toString()
}

actual fun normalizeNfd(text: String): String = text.ns().decomposedStringWithCanonicalMapping

actual fun normalizeNfkc(text: String): String = text.ns().precomposedStringWithCompatibilityMapping

private val CLOCK_START = TimeSource.Monotonic.markNow()

actual fun systemNanoTime(): Long = CLOCK_START.elapsedNow().inWholeNanoseconds

/** No lock on iOS: each engine object is driven from one serial queue (Platform.kt). */
internal actual inline fun <R> synchronized(lock: Any, block: () -> R): R = block()

actual fun startBackgroundThread(name: String, work: () -> Unit) {
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_LOW.toLong(), 0u)) { work() }
}

/** A binary min-heap by [comparator], like `java.util.PriorityQueue`. */
actual class PriorityQueue<E> actual constructor(
    initialCapacity: Int,
    private val comparator: Comparator<in E>,
) : AbstractMutableCollection<E>() {
    private val heap = ArrayList<E>(initialCapacity)

    override val size: Int get() = heap.size

    override fun add(element: E): Boolean {
        heap.add(element)
        siftUp(heap.size - 1)
        return true
    }

    override fun iterator(): MutableIterator<E> = object : MutableIterator<E> {
        private var next = 0
        override fun hasNext() = next < heap.size
        override fun next(): E = heap[next++]
        override fun remove() {
            heap.removeAt(--next)
            for (index in heap.size / 2 - 1 downTo 0) siftDown(index)
        }
    }

    internal fun first(): E? = heap.firstOrNull()

    internal fun removeFirst(): E? {
        if (heap.isEmpty()) return null
        val first = heap[0]
        val last = heap.removeAt(heap.size - 1)
        if (heap.isNotEmpty()) {
            heap[0] = last
            siftDown(0)
        }
        return first
    }

    private fun siftUp(start: Int) {
        var child = start
        while (child > 0) {
            val parent = (child - 1) / 2
            if (comparator.compare(heap[child], heap[parent]) >= 0) return
            heap[child] = heap[parent].also { heap[parent] = heap[child] }
            child = parent
        }
    }

    private fun siftDown(start: Int) {
        var parent = start
        while (true) {
            val left = 2 * parent + 1
            if (left >= heap.size) return
            val right = left + 1
            val child = if (right < heap.size && comparator.compare(heap[right], heap[left]) < 0) right else left
            if (comparator.compare(heap[child], heap[parent]) >= 0) return
            heap[child] = heap[parent].also { heap[parent] = heap[child] }
            parent = child
        }
    }
}

actual fun <E> PriorityQueue<E>.peek(): E? = first()

actual fun <E> PriorityQueue<E>.poll(): E? = removeFirst()

/** Java's `Arrays.binarySearch` step by step, so equal keys give the same index. */
actual fun LongArray.binarySearchOf(key: Long): Int {
    var low = 0
    var high = size - 1
    while (low <= high) {
        val mid = (low + high) ushr 1
        val value = this[mid]
        when {
            value < key -> low = mid + 1
            value > key -> high = mid - 1
            else -> return mid
        }
    }
    return -(low + 1)
}

/** Java's `String.codePointAt`: a surrogate pair is one code point, a lone surrogate is itself. */
actual fun String.codePointAtIndex(index: Int): Int {
    val high = this[index]
    if (high.isHighSurrogate() && index + 1 < length) {
        val low = this[index + 1]
        if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
    }
    return high.code
}

actual fun charCountOf(codePoint: Int): Int = if (codePoint >= 0x10000) 2 else 1

private val NUMBER_CATEGORIES = setOf(CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER)

/**
 * Below U+10000 the same categories as Java. Above it Kotlin has no category table, so only decimal digits
 * (Nd, from Foundation) count; letter-like and other numbers there (Aegean, Roman numeral signs …) do not.
 */
actual fun isNumberCodePoint(codePoint: Int): Boolean =
    if (codePoint < 0x10000) codePoint.toChar().category in NUMBER_CATEGORIES
    else NSCharacterSet.decimalDigitCharacterSet.longCharacterIsMember(codePoint.toUInt())

/** Index snapshots are not written on iOS yet: no instance exists, so none of these can run. */
actual class SnapshotOutput private constructor()

private fun noSnapshots(): Nothing = throw UnsupportedOperationException("Game index snapshots are Android-only for now")

actual fun SnapshotOutput.writeInt(value: Int): Unit = noSnapshots()

actual fun SnapshotOutput.write(bytes: ByteArray): Unit = noSnapshots()

actual fun SnapshotOutput.write(bytes: ByteArray, offset: Int, length: Int): Unit = noSnapshots()

actual fun writeIntArray(output: SnapshotOutput, values: IntArray): Unit = noSnapshots()

actual fun writeLongArray(output: SnapshotOutput, values: LongArray): Unit = noSnapshots()

actual class SnapshotInput private constructor()

actual fun SnapshotInput.readInt(): Int = noSnapshots()

actual fun SnapshotInput.readFully(bytes: ByteArray): Unit = noSnapshots()

actual fun SnapshotInput.readFully(bytes: ByteArray, offset: Int, length: Int): Unit = noSnapshots()

actual fun decodeIntArray(bytes: ByteArray, count: Int, target: IntArray, at: Int) {
    for (i in 0 until count) {
        val b = 4 * i
        target[at + i] = (bytes[b].toInt() and 0xff shl 24) or (bytes[b + 1].toInt() and 0xff shl 16) or
            (bytes[b + 2].toInt() and 0xff shl 8) or (bytes[b + 3].toInt() and 0xff)
    }
}

actual fun decodeLongArray(bytes: ByteArray, count: Int, target: LongArray, at: Int) {
    for (i in 0 until count) {
        var value = 0L
        for (j in 0 until 8) value = (value shl 8) or (bytes[8 * i + j].toLong() and 0xff)
        target[at + i] = value
    }
}

actual fun isEndOfInput(error: Throwable): Boolean = false

/** The iOS layer's executor (3e): [execute] returns false once it is shut down. */
actual interface TaskExecutor {
    fun execute(work: () -> Unit): Boolean
}

actual fun TaskExecutor.tryExecute(work: () -> Unit): Boolean = execute(work)

actual fun regexLiteral(text: String): String = buildString(text.length * 2) {
    for (c in text) {
        if (c in "\\^$.|?*+()[]{}") append('\\')
        append(c)
    }
}

actual val PUNCTUATION_OR_SPACE: String = "[!-/:-@\\[-`{-~\\s]+"

actual fun formatFixed(value: Float, decimals: Int): String = formatFixed(value.toDouble(), decimals)

/** Java's `%.nf`: the value rounded half away from zero (HALF_UP) to [decimals] digits, always that many shown. */
actual fun formatFixed(value: Double, decimals: Int): String {
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val magnitude = kotlin.math.abs(value)
    val units = kotlin.math.floor(magnitude * factor + 0.5).toLong()
    val whole = units / factor
    val fraction = (units % factor).toString().padStart(decimals, '0')
    val negative = value < 0.0 && units != 0L
    return (if (negative) "-" else "") + whole + if (decimals > 0) ".$fraction" else ""
}

/** Java's `%0nx`: an Int's 32 bits as unsigned hex (a negative one in eight digits), zero-padded to [digits]. */
actual fun formatHex(value: Int, digits: Int): String = value.toUInt().toString(16).padStart(digits, '0')

actual fun sha256Digest(bytes: ByteArray): ByteArray =
    IosGameTranslationPackFile.sha256Hex(bytes).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

actual fun languageDisplayName(tag: String, inLanguage: String): String =
    NSLocale(localeIdentifier = inLanguage).displayNameForKey(platform.Foundation.NSLocaleIdentifier, tag) ?: tag
