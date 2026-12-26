package com.abrebostudio.consolegametranslator

// Pre-recorded character voices (Gemini TTS) for a game: docs/seslendirme/guvenli-paket.tr.md (the
// encrypted pack and its index) and uygulama-entegrasyonu.tr.md (finding a line's recording). This file
// reads the decrypted index and picks the recordings; decrypting and playing them is the platform's job
// (Android VoicePackPlayer.kt, iOS VoicePackPlayer.swift).

/**
 * One recorded line, a record of the pack's part file [part] at byte [offset], [length] bytes (nonce and tag
 * included); decrypted it is an Ogg/Opus file of [seconds]. [extra]: an "ek" voice, found only by the name on
 * screen (no record id points at it).
 *
 * [from]..[to]: the stretch to play, as shares of the recording (0..1). A multi-sentence row shown in parts
 * plays each part's sentences only; the player cuts at the pauses between them ([VoiceCut]). [cuts]: where all the
 * row's sentences meet (shares), when known.
 */
data class VoiceClip(
    val key: String,
    val part: Int,
    val offset: Long,
    val length: Int,
    val seconds: Double,
    val speaker: String?,
    val extra: Boolean = false,
    val from: Double = 0.0,
    val to: Double = 1.0,
    val cuts: List<Double> = emptyList(),
) {
    /** Only a stretch of the recording is played. */
    val isPart: Boolean get() = from > 0.0 || to < 1.0

    /** About how long the stretch lasts (before the cut moves to a pause). */
    val partSeconds: Double get() = seconds * (to - from)
}

/**
 * A game's decrypted voice pack index (schemaVersion 1): `entries` maps a pack record id to a clip key,
 * `lines` maps a clip key to where its recording is. Many records share one clip (the same sentence in
 * several rows).
 */
class VoicePack private constructor(
    val packId: String,
    val game: String,
    val lang: String,
    val codec: String,
    val container: String,
    val partCount: Int,
    private val entries: Map<String, String>,
    private val lines: Map<String, VoiceClip>,
) {
    val entryCount: Int get() = entries.size
    val lineCount: Int get() = lines.size

    fun clip(key: String): VoiceClip? = lines[key]

    /**
     * Step 0 of the lookup (uygulama-entegrasyonu.tr.md): the recording of [target], the shown line, said by
     * [speaker], the name on screen. A sentence several characters say may have one record only, or none
     * ("ek" voices); this finds the voice of the one speaking. Null without a name.
     */
    fun clipSpokenBy(target: String?, speaker: String?): VoiceClip? {
        if (target.isNullOrBlank() || speaker.isNullOrBlank()) return null
        return lines[lineKey(target, speaker)]
    }

    /**
     * The record's own clip: [entryId]'s, unless a name is on screen ([speaker]) and the record's voice is
     * someone else's. The record id comes first (uygulama-entegrasyonu.tr.md, "Ton varyantları"): it points at
     * the line's own tone ("<hash>-amused"), which the shown name's hash ([clipSpokenBy]) would miss.
     */
    private fun recordClip(entryId: String, speaker: String?): VoiceClip? {
        val clip = entries[entryId.trim()]?.let(lines::get) ?: return null
        if (speaker.isNullOrBlank() || clip.speaker == null || sameSpeaker(clip.speaker, speaker)) return clip
        return null
    }

    /**
     * The clips for a matched record, in order: [entryId] may join several records with '+'
     * ("sentence_exact"), each played in turn. One record: the record's own clip ([recordClip], its tone
     * included), else the shown name's recording ([clipSpokenBy]: no record, or another character speaks it),
     * else the record's clip anyway, else (the pack was updated and the id changed) the hash of its target text
     * and speaker. Null when any record has no clip: the line is then silent.
     */
    fun clipsFor(entryId: String, target: String?, speaker: String?): List<VoiceClip>? {
        val ids = entryId.split('+').map(String::trim).filter(String::isNotEmpty)
        if (ids.isEmpty()) return null
        if (ids.size == 1) {
            val clip = recordClip(ids[0], speaker) ?: clipSpokenBy(target, speaker)
                ?: entries[ids[0]]?.let(lines::get)
                ?: target?.takeIf(String::isNotBlank)?.let { lines[lineKey(it, speaker.orEmpty())] }
            return clip?.let(::listOf)
        }
        return ids.map { id -> entries[id]?.let(lines::get) ?: return null }
    }

    /**
     * A record found some other way (a fuzzy read of the source, the most common translation of a repeated
     * line): its clip only when the recording says [target], the line on screen, word for word, so a wrong
     * recording is never played. The record's own clip comes first and is checked by its key's hash part (a tone
     * variant "<hash>-amused" says the same line as "<hash>"); else the shown name's recording. A partial match
     * shows other words, so its hash differs and it gets null.
     */
    fun clipSaying(entryId: String, target: String?, speaker: String? = null): VoiceClip? {
        if ('+' in entryId || target.isNullOrBlank()) return null
        recordClip(entryId, speaker)?.takeIf { says(it, target) }?.let { return it }
        clipSpokenBy(target, speaker)?.let { return it }
        return entries[entryId.trim()]?.let(lines::get)?.takeIf { says(it, target) }
    }

    /** [clip] is the recording of the row [entryId] itself. */
    fun isRowClip(entryId: String, clip: VoiceClip): Boolean = entries[entryId.trim()] == clip.key

    /** [clip] says [target]: the line's hash is the key's, without a tone ("-amused"). */
    private fun says(clip: VoiceClip, target: String): Boolean =
        lineKey(target, clip.speaker.orEmpty()) == baseKey(clip.key)

    companion object {
        const val SCHEMA_VERSION = 1

        /** AES-GCM's nonce (12 bytes) and tag (16 bytes): a record is longer. */
        private const val RECORD_OVERHEAD = 28

        /**
         * Match types whose record is the line on screen word for word: plain, spacing-only, the conversation's
         * pick among identical sources, sentences found one by one (ids joined with '+'), and one usual OCR
         * misreading undone ("ocr_variant": the fixed read is the row exactly; a part of a row read so stayed
         * silent, 16 Dec Mafia log). Other matches play when the recording says the shown line ([clipSaying]), or as
         * [PART_MATCH_TYPES]; the rest are silent so a wrong recording is never played.
         */
        val EXACT_MATCH_TYPES = setOf("exact", "spacing_exact", "context_exact", "sentence_exact", "ocr_variant")

        /**
         * Match types that found one row though its English was not read letter for letter. When the shown part's
         * place in the row is known, its stretch of the recording is what the screen says (26 Dec: a quarter of
         * Innocence's lines stayed silent though recorded).
         */
        val PART_MATCH_TYPES = setOf("fuzzy", "full_row_fuzzy", "partial", "one_word_context", "sentence_span_fuzzy",
            "sentence_prefix", "sentence_sequence", "sentence_partial", "sentence_partial_tail")

        /**
         * Reads the decrypted index.bin (guvenli-paket.tr.md, "Şifreli dizin"). [packId], when given, must be
         * the index's own. [IllegalArgumentException] when it is not a schemaVersion 1 voice index.
         */
        @Throws(IllegalArgumentException::class)
        fun parse(indexJson: String, packId: String? = null): VoicePack {
            val root = try {
                parseJsonObject(indexJson)
            } catch (error: Exception) {
                throw IllegalArgumentException("voice pack index is not JSON", error)
            }
            val version = (root["schemaVersion"] as? Number)?.toInt()
            require(version == SCHEMA_VERSION) { "voice pack schemaVersion $version is not $SCHEMA_VERSION" }
            val id = root["packId"] as? String ?: ""
            require(packId == null || id == packId) { "voice pack index is for another pack" }
            val parts = (root["parts"] as? Number)?.toInt() ?: 0
            require(parts > 0) { "voice pack has no parts" }
            val rawLines = root["lines"] as? Map<*, *> ?: throw IllegalArgumentException("voice pack has no lines")
            val rawEntries = root["entries"] as? Map<*, *> ?: emptyMap<String, String>()
            val lines = HashMap<String, VoiceClip>(rawLines.size * 2)
            for ((key, value) in rawLines) {
                val name = key as? String ?: continue
                val line = value as? Map<*, *> ?: continue
                val part = (line["p"] as? Number)?.toInt() ?: continue
                val offset = (line["o"] as? Number)?.toLong() ?: continue
                val length = (line["n"] as? Number)?.toInt() ?: continue
                if (part !in 0 until parts || offset < 0 || length <= RECORD_OVERHEAD) continue
                lines[name] = VoiceClip(
                    key = name,
                    part = part,
                    offset = offset,
                    length = length,
                    seconds = (line["s"] as? Number)?.toDouble() ?: 0.0,
                    speaker = (line["sp"] as? String)?.takeIf(String::isNotBlank),
                    extra = line["ek"] == true,
                )
            }
            val entries = HashMap<String, String>(rawEntries.size * 2)
            for ((entry, key) in rawEntries) {
                if (entry is String && key is String && key in lines) entries[entry] = key
            }
            return VoicePack(
                packId = id,
                game = root["game"] as? String ?: "",
                lang = root["lang"] as? String ?: "",
                codec = root["codec"] as? String ?: "opus",
                container = root["container"] as? String ?: "ogg",
                partCount = parts,
                entries = entries,
                lines = lines,
            )
        }

        /** A clip key without its tone: "fe4a10ed5984790f-amused" -> "fe4a10ed5984790f". */
        fun baseKey(key: String): String = key.substringBefore('-')

        /** Two speaker names as the pack's hash compares them (trimmed, upper case). */
        fun sameSpeaker(a: String, b: String): Boolean =
            pythonStrip(a).uppercaseIn(ROOT_LOCALE) == pythonStrip(b).uppercaseIn(ROOT_LOCALE)

        /** The part file of [part]: "part-000.bin". */
        fun partFileName(part: Int): String = "part-" + part.toString().padStart(3, '0') + ".bin"

        /**
         * The clip key the pack builder gives a line (tool/seslendirme/gemini_seslendirme.py `line_hash`):
         * the first 16 hex digits of sha256(utf8(normalizeLine(text) + U+001F + speaker.strip().upper())).
         */
        fun lineKey(text: String, speaker: String): String {
            val raw = normalizeLine(text) + '\u001F' + pythonStrip(speaker).uppercaseIn(ROOT_LOCALE)
            val digest = sha256Digest(raw.encodeToByteArray())
            val out = StringBuilder(16)
            for (index in 0 until 8) out.append(formatHex(digest[index].toInt() and 0xFF, 2))
            return out.toString()
        }

        /** Python's `re.sub(r"\s+", " ", unicodedata.normalize("NFC", text).strip())`. */
        fun normalizeLine(text: String): String {
            val stripped = pythonStrip(normalizeNfc(text))
            val out = StringBuilder(stripped.length)
            var space = false
            for (char in stripped) {
                if (isPythonSpace(char)) {
                    if (!space) out.append(' ')
                    space = true
                } else {
                    out.append(char)
                    space = false
                }
            }
            return out.toString()
        }

        private fun pythonStrip(text: String): String = text.trim(::isPythonSpace)

        /**
         * Python's `str.isspace()`, which `\s` and `strip()` use: wider than Kotlin's ASCII `\s` (it takes
         * U+00A0, U+2000–U+200A, U+3000…) and, unlike [Char.isWhitespace], also U+001C–U+001F and U+0085.
         * U+200B (zero width space) is not one.
         */
        private fun isPythonSpace(char: Char): Boolean = when (char) {
            in '\u0009'..'\u000D', in '\u001C'..' ', '\u0085', ' ', ' ', in ' '..' ',
            ' ', ' ', ' ', ' ', '　' -> true
            else -> false
        }

    }
}

/** What to do with a subtitle's new lines when a voice pack is loaded. */
sealed class VoiceChoice {
    /**
     * Play these recordings, in order. [complete]: every speaker shown has one (with several speakers
     * together one may have none; then the subtitle stays on screen in "Dublaj" mode).
     */
    class Pack(val clips: List<VoiceClip>, val complete: Boolean = true) : VoiceChoice()

    /** The recording that holds this text was just played (an earlier part of the same row): say nothing. */
    object AlreadySaid : VoiceChoice()

    /** No recording (no match, no clip, or the clip would say more than shown): the line is silent. */
    object Silent : VoiceChoice()
}

/**
 * Picks pack recordings for subtitle events. A recording is a whole pack row, while the game may show a
 * multi-sentence row in parts (segmentFrom..segmentTo): each part plays its own stretch, and what was heard in the
 * last [repeatAfterMs] is not said again when the line grows or is read again.
 *
 * Used from one thread (Android main thread, iOS main queue).
 */
class VoicePackSelector(
    val pack: VoicePack,
    private val now: () -> Long,
    private val repeatAfterMs: Long = 20_000L,
) {
    private class Heard(val from: Double, val to: Double, val cuts: List<Double>, var at: Long)

    /** The stretches of each recording played lately. */
    private val heard = HashMap<String, MutableList<Heard>>()

    fun reset() = heard.clear()

    /** [event]: a "subtitleText" event (subtitleTextEvent); [lines]: what the line tracker found new in it. */
    fun choose(event: Map<*, *>, lines: List<DubLine>): VoiceChoice {
        val memory = event["translationMemory"] as? Map<*, *> ?: return VoiceChoice.Silent
        val speaker = memory["speaker"] as? String
        return choose(
            entryId = memory["id"] as? String,
            matchType = memory["matchType"] as? String,
            target = packText(event["text"] as? String, speaker),
            speaker = speaker,
            segmentIndex = (memory["segmentIndex"] as? Number)?.toInt() ?: -1,
            segmentCount = (memory["segmentCount"] as? Number)?.toInt() ?: -1,
            spokenShare = lines.maxOfOrNull(DubLine::start) ?: 0.0,
            turns = memory["turns"] as? String,
            segmentFrom = (memory["segmentFrom"] as? Number)?.toDouble() ?: -1.0,
            segmentTo = (memory["segmentTo"] as? Number)?.toDouble() ?: -1.0,
            segmentCuts = memory["segmentCuts"] as? String,
        )
    }

    companion object {
        /** What is left of a stretch already heard is not played when it is less than this share of the recording. */
        const val MIN_PART_SHARE = 0.03

        /**
         * The pack row's target text as the event shows it: "text" without the "Name: " that subtitleTextEvent
         * puts in front when the row has a speaker. Used only by the hash fallback.
         */
        fun packText(text: String?, speaker: String?): String? {
            if (text == null) return null
            val name = speaker?.trim().orEmpty()
            return if (name.isNotEmpty() && text.trimStart().startsWith("$name:", ignoreCase = true)) {
                text.trimStart().substring(name.length + 1).trim()
            } else text
        }
    }

    /**
     * The same with plain values; -1 means no segment. [spokenShare]: how much of the shown line another recording
     * already said (the line grew after it), 0 when none. [turns]: several lines shown together
     * (GameTranslationMatch.turns), each decided on its own.
     */
    fun choose(
        entryId: String?,
        matchType: String?,
        target: String?,
        speaker: String?,
        segmentIndex: Int,
        segmentCount: Int,
        spokenShare: Double,
        turns: String?,
        segmentFrom: Double = -1.0,
        segmentTo: Double = -1.0,
        segmentCuts: String? = null,
    ): VoiceChoice {
        if (entryId.isNullOrBlank()) return VoiceChoice.Silent
        var complete = true
        val part = if (segmentCount > 1) stretch(segmentFrom, segmentTo, segmentCuts) else null
        val clips = when {
            !turns.isNullOrBlank() -> turnClips(turns, target)?.also { complete = it.second }?.first
            else -> clipsOf(entryId, matchType, target, speaker, part)
        } ?: return VoiceChoice.Silent
        val time = now()
        heard.values.forEach { list -> list.removeAll { time - it.at > repeatAfterMs } }
        // A later part whose place in the row is unknown: the recording would say the whole row.
        if (turns.isNullOrBlank() && part == null && segmentIndex > 0 && segmentCount > 1 &&
            clips.none { !heard[it.key].isNullOrEmpty() }) return VoiceChoice.Silent
        val single = clips.singleOrNull()
        val fresh = clips.mapNotNull { unheard(it, if (it === single) spokenShare else 0.0, time) }
        return if (fresh.isEmpty()) VoiceChoice.AlreadySaid else VoiceChoice.Pack(fresh, complete)
    }

    /** The shown part of a row; [cuts] as in [VoiceClip.cuts]. */
    private class Stretch(val from: Double, val to: Double, val cuts: List<Double>)

    private fun stretch(from: Double, to: Double, cuts: String?): Stretch? =
        if (from >= 0.0 && to <= 1.0 && to > from) Stretch(from, to,
            cuts?.split(',')?.mapNotNull(String::toDoubleOrNull).orEmpty()) else null

    /**
     * The recordings of one matched row (or of several joined with '+'). [part]: the stretch of the row on screen,
     * when it is shown in parts and its place is known. The translation on screen is then that stretch of this very
     * row, however its English was read (one letter misread, its end not read yet), so its recording says the shown
     * words. Without a known place a match that is not exact plays only a recording of the shown line
     * ([VoicePack.clipSaying]). "common_exact" names no row of its own (a sentence many characters say), so its part
     * stays silent too.
     */
    private fun clipsOf(
        id: String,
        matchType: String?,
        target: String?,
        speaker: String?,
        part: Stretch?,
    ): List<VoiceClip>? {
        val exact = matchType in VoicePack.EXACT_MATCH_TYPES || (part != null && matchType in VoicePack.PART_MATCH_TYPES)
        val clips = if (exact) pack.clipsFor(id, target, speaker) else pack.clipSaying(id, target, speaker)?.let(::listOf)
        // Another recording than the row's (found by the shown words) says the part only: it is played whole.
        return if (part == null) clips
            else clips?.map { if (pack.isRowClip(id, it)) it.copy(from = part.from, to = part.to, cuts = part.cuts) else it }
    }

    /**
     * What of [clip]'s stretch was not heard yet: all of it, or from where the recording was last played to (the
     * line grew, or was read again). [spokenShare] of a stretch never heard was said by another recording. Null when
     * nothing is left to say.
     */
    private fun unheard(clip: VoiceClip, spokenShare: Double, time: Long): VoiceClip? {
        val list = heard.getOrPut(clip.key) { ArrayList() }
        val known = list.filter { it.to > clip.from + EDGE && it.from < clip.to - EDGE }
        known.forEach { it.at = time }
        val start = if (known.isEmpty()) clip.from + (clip.to - clip.from) * spokenShare.coerceIn(0.0, 1.0)
            else maxOf(clip.from, known.maxOf { it.to })
        // The row seen whole after its parts carries no places: theirs are the same row's.
        val cuts = clip.cuts.ifEmpty { known.firstOrNull { it.cuts.isNotEmpty() }?.cuts.orEmpty() }
        list += Heard(clip.from, clip.to, cuts, time)
        if (start > clip.from && clip.to - start < MIN_PART_SHARE) return null
        return clip.copy(from = start, cuts = cuts)
    }

    /**
     * Several lines shown together ("Saga: …" under "Alan: …"): each one's recording by its own match, in order; one
     * with none (no recording, or a match not word for word) is left out and the others still speak. [target] is the
     * shown text, one "Name: line" per speaker. Each of [turns] is "matchType id", with "from-to:cuts" behind it
     * when only that stretch of the row is shown. The clips and whether every line has one; null when none has.
     */
    private fun turnClips(turns: String, target: String?): Pair<List<VoiceClip>, Boolean>? {
        val parts = turns.lines().map(String::trim).filter(String::isNotEmpty)
        val shown = target?.lines()?.takeIf { it.size == parts.size }
        var complete = true
        val clips = parts.flatMapIndexed { index, turn ->
            val type = turn.substringBefore(' ')
            val rest = turn.substringAfter(' ', "").trim()
            val place = TURN_PART.find(rest)
            val id = if (place == null) rest else rest.substring(0, place.range.first)
            val part = place?.let { stretch(it.groupValues[1].toDouble(), it.groupValues[2].toDouble(), it.groupValues[3]) }
            val label = shown?.get(index)?.let { TURN_LINE.find(it) }
            val line = label?.groupValues?.get(2) ?: shown?.get(index)?.trim()
            val name = label?.groupValues?.get(1)?.trim()
            val found = if (id.isEmpty()) emptyList() else clipsOf(id, type, line, name, part).orEmpty()
            if (found.isEmpty()) complete = false
            found
        }
        return if (clips.isEmpty()) null else clips to complete
    }
}

/** Two stretches that only touch do not overlap. */
private const val EDGE = 1e-6

/** The shown stretch behind a turn's row id (GameTranslationMatch.turnText). */
private val TURN_PART = Regex("""\s(\d\.\d+)-(\d\.\d+)(?::([\d.,]+))?$""")

/** "Name: line", one speaker's line of several shown together (VoicePackSelector.turnClips). */
private val TURN_LINE = Regex("""^\s*([^:\n]{1,40}):\s*(.*)$""")
