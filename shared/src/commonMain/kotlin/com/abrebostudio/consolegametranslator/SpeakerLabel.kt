package com.abrebostudio.consolegametranslator

/**
 * A subtitle split into its speaker label ("Final Chapter", "Lucia") and what
 * is said. A translation model is given only the words said: it turned the
 * name "Final Chapter" into "Son Bölüm" (24 Nov log). The label goes back in
 * front of the translation as the game shows it.
 */
class LabelledText(val label: String?, val body: String) {
    fun relabel(translated: String): String =
        if (label == null || translated.isBlank()) translated else "$label: ${translated.trim()}"
}

fun splitSpeakerLabel(text: String): LabelledText {
    unknownSpeakerBody(text)?.let { return LabelledText(UNKNOWN_SPEAKER, it) }
    val match = SPEAKER_LABEL.find(text) ?: return LabelledText(null, text)
    val words = match.groupValues[1].split(' ').filter(String::isNotEmpty).toMutableList()
    // A scrap of scene text read before the name ("AYHO Lucia:") is no part of it.
    while (words.size > 1 && words.first().let { first ->
            first.count(Char::isLetter) <= 1 || first.all { !it.isLetter() || it.isUpperCase() } }) words.removeAt(0)
    val label = words.joinToString(" ")
    val body = match.groupValues[2].trim()
    if (label.lowercase() in INTERFACE_LABELS || isButtonVerbLabel(label) || body.count(Char::isLetter) < 2)
        return LabelledText(null, text)
    return LabelledText(label, body)
}

/** Somebody the player does not know yet, as games write it (Resident Evil Requiem, Final Fantasy VII). */
const val UNKNOWN_SPEAKER = "???"

/** What is said in "???: It hasn't been easy.", or null without that label. OCR may read a "?" as "7", "2" or "Z". */
fun unknownSpeakerBody(text: String): String? = UNKNOWN_SPEAKER_LABEL.find(text)?.groupValues?.get(1)?.trim()
    ?.takeIf { it.count(Char::isLetter) >= 2 }

private val UNKNOWN_SPEAKER_LABEL = Regex("""^\s*(?=[^:]*\?)[?72Z](?:\s?[?72Z]){1,3}\s?:\s*(\S.*)$""", RegexOption.DOT_MATCHES_ALL)

/**
 * One to four words, each starting with a capital, then ":" and the line. A mark
 * or two read before the name ("|Lucia:") is the edge of the subtitle box.
 */
private val SPEAKER_LABEL = Regex("""^\s*(?:[^\p{L}\p{N}\s]{1,2}\s*)?(\p{Lu}[\p{L}\p{N}’'.-]*(?: (?:& )?\p{Lu}[\p{L}\p{N}’'.-]*){0,3}):\s+(.+)$""",
    RegexOption.DOT_MATCHES_ALL)

/**
 * [shown] (the translation of [source] as it would be displayed) without the names of who speaks, for
 * "Konuşmacı adını göster" switched off. [speaker]: the pack match's speaker, whose name is in front. Without one
 * only a line whose English starts with a name loses it, so "Dikkat: …" of a line without a speaker stays. Several
 * speakers shown together are told apart by dashes. Words of the interface ("Objective:") are no names.
 */
fun withoutSpeakerNames(shown: String, source: String, speaker: String?): String {
    val name = speaker?.trim()?.takeIf(String::isNotEmpty)
    if (name != null) {
        val text = shown.trimStart()
        if (name.lowercase() in INTERFACE_LABELS || !text.startsWith("$name:", ignoreCase = true)) return shown
        return text.substring(name.length + 1).trim().ifEmpty { shown }
    }
    val turns = speakerTurns(source)
    if (turns.none { splitSpeakerLabel(it).label != null }) return shown
    if (turns.size == 1) return withoutLeadingLabel(shown) ?: shown
    return shown.split('\n').joinToString("\n") { line ->
        speakerTurns(line).joinToString(" ") { turn -> withoutLeadingLabel(turn)?.let { "- $it" } ?: turn }
    }
}

/** [text] after the name and colon it starts with, or null without one; Arabic, Persian and Thai have no capitals. */
private fun withoutLeadingLabel(text: String): String? {
    splitSpeakerLabel(text).takeIf { it.label != null }?.let { return it.body }
    val match = CASELESS_LABEL.find(text) ?: return null
    if (match.groupValues[1].any { it.isUpperCase() || it.isLowerCase() }) return null
    return match.groupValues[2].trim()
}

private val CASELESS_LABEL = Regex("""^\s*(\p{L}[^\s:]*(?: [^\s:]+){0,2}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)

/**
 * A button prompt's verb read with a colon ("Pres: to use your phone" for
 * "Press ◯ to use your phone": the button read as ":", iPad 21 Dec 2026), also
 * one letter off. It is no speaker.
 */
fun isButtonVerbLabel(label: String): Boolean {
    val word = label.trim().lowercase()
    if (' ' in word || word.length < 3) return false
    return BUTTON_VERBS.any { verb -> verb == word || (word.length >= 3 && oneEditApart(word, verb)) }
}

private val BUTTON_VERBS = setOf("press", "hold", "tap", "push", "pull", "use", "mash", "release", "select")

/** [a] and [b] differ by one letter added, dropped or changed. */
private fun oneEditApart(a: String, b: String): Boolean {
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    var i = 0
    var j = 0
    var edits = 0
    while (i < a.length && j < b.length) {
        if (a[i] == b[j]) { i++; j++; continue }
        if (++edits > 1) return false
        when {
            a.length > b.length -> i++
            a.length < b.length -> j++
            else -> { i++; j++ }
        }
    }
    return edits + (a.length - i) + (b.length - j) <= 1
}

/** Labels that are words of the interface, translated with the line. */
private val INTERFACE_LABELS = setOf("tip", "note", "hint", "objective", "warning", "reward", "new", "goal", "task")

/**
 * [text] without the sender's name read in front of a phone message ("Burned
 * Man Hey, I'm back…" -> "Hey, I'm back…"); a contact icon read as a letter or
 * two before the name goes with it. Unchanged when the name is not at the start.
 */
fun withoutSenderName(text: String, sender: String): String {
    val at = text.indexOf(sender)
    if (at < 0 || at > MAX_SENDER_SCRAP) return text
    if (text.substring(0, at).any { it.isLetter() } && text.substring(0, at).trim().count(Char::isLetterOrDigit) > 2) return text
    val rest = text.substring(at + sender.length).trimStart(' ', ':', ',', '-', '·', '\n')
    return if (rest.count(Char::isLetter) >= 2) rest else text
}

private const val MAX_SENDER_SCRAP = 4
