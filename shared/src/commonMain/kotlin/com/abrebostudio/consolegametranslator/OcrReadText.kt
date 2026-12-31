package com.abrebostudio.consolegametranslator

import kotlin.math.max

// Text rules of SubtitleOcrController, moved unchanged (3d-2, piece 1): which reads are the same line.
// `Locale.ROOT` case mapping is Kotlin's parameterless one; ML Kit's TranslateLanguage.ENGLISH is "en".

fun canonicalTranslationKey(text: String): String = withoutOcrDecorations(text)
    .lowercase()
    .replace(Regex(PUNCTUATION_OR_SPACE), " ")
    .trim()
    .replace(Regex("\\s+"), " ")

/**
 * Treat near-identical, long subtitle reads as OCR jitter without waiting
 * for another frame. Short lines remain exact-match only so a real one-word
 * dialogue change is not hidden. Negation changes always trigger translation.
 */
fun isOcrNoiseVariant(previous: String, candidate: String): Boolean {
    val left = canonicalTranslationKey(previous)
    val right = canonicalTranslationKey(candidate)
    if (left == right) return true

    val negations = setOf("not", "no", "never", "cannot", "can't", "cant", "don't", "dont", "won't", "wont", "isn't", "isnt", "aren't", "arent")
    fun negationSet(value: String): Set<String> = Regex("(?i)\\b(?:not|no|never|cannot|can’t|can't|cant|don’t|don't|dont|won’t|won't|wont|isn’t|isn't|isnt|aren’t|aren't|arent)\\b")
        .findAll(value)
        .map { it.value.lowercase().replace('’', '\'') }
        .filter { it in negations }
        .toSet()
    val leftNegations = negationSet(previous)
    val rightNegations = negationSet(candidate)
    if (leftNegations != rightNegations) return false

    val leftWords = left.split(' ').filter { it.length > 2 }.toSet()
    val rightWords = right.split(' ').filter { it.length > 2 }.toSet()
    val sharedWords = leftWords.intersect(rightWords).size
    val wordUnion = leftWords.union(rightWords).size.coerceAtLeast(1)

    // Long subtitle lines: retain the existing low-cost sentence similarity
    // check, including its protection against swallowing negation changes.
    if (left.length >= 36 && right.length >= 36) {
        val maxLength = max(left.length, right.length)
        if (kotlin.math.abs(left.length - right.length) > max(8, maxLength / 12)) return false
        val distanceLimit = maxLength / 10
        if (boundedLevenshteinDistance(left, right, distanceLimit) > distanceLimit) return false
        return sharedWords.toFloat() / wordUnion >= 0.70f
    }

    // Short/medium reads such as "... Company" -> "... mpanV" do not meet
    // the old 36-character gate. Suppress one badly read word only when at
    // least two other words anchor both readings to the same subtitle.
    val oldTokens = left.split(' ')
    val newTokens = right.split(' ')
    if (oldTokens.size != newTokens.size || oldTokens.size < 3) return false
    var changedIndex = -1
    for (tokenIndex in oldTokens.indices) {
        if (oldTokens[tokenIndex] == newTokens[tokenIndex]) continue
        if (changedIndex >= 0) return false
        changedIndex = tokenIndex
    }
    if (changedIndex < 0) return true
    val oldWord = oldTokens[changedIndex]
    val newWord = newTokens[changedIndex]
    if (oldWord.length < 4 || newWord.length < 4) return false
    val wordLength = max(oldWord.length, newWord.length)
    val wordDistanceLimit = max(2, (wordLength + 2) / 3)
    if (boundedLevenshteinDistance(oldWord, newWord, wordDistanceLimit) > wordDistanceLimit) return false
    val unchangedContextWords = oldTokens.indices.count {
        it != changedIndex && oldTokens[it] == newTokens[it]
    }
    return unchangedContextWords >= 2
}

/** Bounded, allocation-light Levenshtein distance; returns limit+1 on cutoff. */
fun boundedLevenshteinDistance(left: String, right: String, limit: Int): Int {
    if (kotlin.math.abs(left.length - right.length) > limit) return limit + 1
    var previous = IntArray(right.length + 1) { it }
    var current = IntArray(right.length + 1)
    for (i in left.indices) {
        current[0] = i + 1
        var rowMinimum = current[0]
        val from = max(1, i + 1 - limit)
        val to = minOf(right.length, i + 1 + limit)
        for (j in 1 until from) current[j] = limit + 1
        for (j in from..to) {
            val substitution = previous[j - 1] + if (left[i] == right[j - 1]) 0 else 1
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitution)
            rowMinimum = minOf(rowMinimum, current[j])
        }
        for (j in to + 1..right.length) current[j] = limit + 1
        if (rowMinimum > limit) return limit + 1
        val swap = previous
        previous = current
        current = swap
    }
    return previous[right.length]
}

fun normalizeOcrText(value: String, sourceLanguageCode: String): String {
    val cleaned = value
        // ML Kit sometimes recognizes subtitle separator strokes after a
        // speaker label as slash/pipe glyphs: "ISABELLA: / What...".
        .replace(
            Regex("""([\p{L}][\p{L}\p{N}_'’ -]{0,24}:)\s*[/\\|]+\s*"""),
            "$1 ",
        )
        // A standalone slash or vertical stroke is OCR noise, not dialogue.
        .replace(Regex("""(^|\s)[/\\|](?=\s|$)"""), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('/', '|', '\\')
        .trim()
        // "YHO Lucia: …": a bottle's brand glued in front of the speaker.
        .let(::stripSceneWordsBeforeSpeaker)
        // "Kenton 00:05": a call timer would send a new text every second.
        .let(::stripLabelClock)
    if (sourceLanguageCode != "en" || cleaned.isEmpty()) {
        return cleaned
    }
    // In English dialogue, isolated OCR specks such as "t" and "e" are
    // not useful words. Keep the valid standalone words I and A.
    val tokens = cleaned.split(Regex("\\s+"))
    return tokens
        .filterIndexed { index, token ->
            val word = token.trim { !it.isLetterOrDigit() }.lowercase()
            word.length != 1 || word == "i" || word == "a" ||
                // "MI6 Captive 3: …": the number belongs to the speaker's name (007 First Light).
                index in 1..3 && token.length == 2 && token[0].isDigit() && token[1] == ':' &&
                tokens.take(index).all { it.first().isUpperCase() && it.last().isLetterOrDigit() }
        }
        .joinToString(" ")
}

/**
 * A translation already made for a line that differs from [key] only by OCR's misread letters ("Nameless Puppet" /
 * "Nameless Pupps" / "lameless Purgpet", "You can become" / "You ean become"), from the last [RECENT_SIMILAR_KEYS]
 * entries of [cache]; or null. Lies of P on the iPad (15 Dec log): every misreading of a name was translated again
 * ("Topalsız Purgpet", "İsimsiz Yavrular") and the shown line kept changing.
 *
 * Meaning stays: numbers and negations must be the same; in a short line (under [LONG_SIMILAR_KEY] characters)
 * every word of up to three letters must be the same too ("thank you sir" is no misreading of "thank you son"),
 * and a line under [MIN_SIMILAR_KEY] characters is never matched.
 */
fun similarCachedTranslation(cache: Map<String, String>, key: String): Pair<String, String>? {
    if (key.length < MIN_SIMILAR_KEY) return null
    val digits = SIMILAR_DIGITS.findAll(key).map { it.value }.toList()
    val negations = key.split(' ').filter { it in SIMILAR_NEGATIONS }
    val shortWords = key.split(' ').filter { it.length <= 3 }
    val recent = cache.entries.toList().takeLast(RECENT_SIMILAR_KEYS).asReversed()
    for ((known, translated) in recent) {
        if (known == key || known.length < MIN_SIMILAR_KEY) continue
        val longest = max(known.length, key.length)
        val long = known.length >= LONG_SIMILAR_KEY && key.length >= LONG_SIMILAR_KEY
        val limit = if (long) longest / 8 else max(2, longest / 5)
        if (kotlin.math.abs(known.length - key.length) > limit) continue
        if (SIMILAR_DIGITS.findAll(known).map { it.value }.toList() != digits) continue
        if (known.split(' ').filter { it in SIMILAR_NEGATIONS } != negations) continue
        if (!long && known.split(' ').filter { it.length <= 3 } != shortWords) continue
        if (boundedLevenshteinDistance(known, key, limit) > limit) continue
        return known to translated
    }
    return null
}

private const val MIN_SIMILAR_KEY = 8
private const val LONG_SIMILAR_KEY = 24
private const val RECENT_SIMILAR_KEYS = 200
private val SIMILAR_DIGITS = Regex("[0-9]+")
private val SIMILAR_NEGATIONS = setOf("t", "not", "no", "never", "cannot", "cant", "dont", "wont", "isnt", "arent", "didnt", "doesnt",
    "wasnt", "werent", "shouldnt", "couldnt", "wouldnt", "nothing", "nobody", "none")
