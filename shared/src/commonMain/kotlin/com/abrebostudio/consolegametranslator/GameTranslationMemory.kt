package com.abrebostudio.consolegametranslator

import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class GameTranslationMatch(
    val gameId: String,
    val entryId: String,
    val chapter: String?,
    val kind: String?,
    val speaker: String?,
    val source: String,
    val target: String,
    val score: Double,
    val matchType: String,
    val segmentIndex: Int? = null,
    val segmentCount: Int? = null,
    /**
     * A part of a multi-sentence row: where its translated sentences start and end in the row's whole
     * translation, as shares of its length (0..1). The voice pack plays only that stretch of the row's
     * recording. Null for a whole row, or a row whose translation could not be split into sentences.
     */
    val segmentFrom: Double? = null,
    val segmentTo: Double? = null,
    /** With [segmentFrom]: where all the row's sentences meet, as shares ("0.250000,0.610000"), for [VoiceCut]. */
    val segmentCuts: String? = null,
    /**
     * Several lines shown together ([combineSpeakerTurns], or rows read as one of which a part is there): one
     * [turnText] per line, in [target]'s order, so the voice pack decides for each on its own. Null otherwise.
     */
    val turns: String? = null,
) {
    /** This match as one of [turns]: "<matchType> <entryId>", then " <from>-<to>:<cuts>" when only that part is shown. */
    fun turnText(): String {
        turns?.let { return it }
        val from = segmentFrom
        val to = segmentTo
        return "$matchType $entryId" + if (from != null && to != null)
            " ${shareText(from)}-${shareText(to)}" + segmentCuts?.let { ":$it" }.orEmpty() else ""
    }

    companion object {
        /** A share (0..1) with six digits, never "1.0E-4". */
        fun shareText(value: Double): String = (value.coerceIn(0.0, 1.0) * 1_000_000).roundToInt()
            .let { "${it / 1_000_000}.${(it % 1_000_000).toString().padStart(6, '0')}" }
    }
}

/**
 * Parsed once when a game is selected; OCR frames only query its in-memory indexes.
 *
 * Large packs (hundreds of thousands of rows) must fit in a phone's Java heap, so
 * nothing is kept as one object per row: texts live in UTF-8 blocks addressed by
 * offset arrays ([TextTable]), row fields in primitive arrays ([Store]) and
 * indexes in sorted primitive arrays. A row is materialised as an [Entry] view
 * only when a query actually looks at it.
 */
class GameTranslationMemory private constructor(
    val gameId: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val entryCount: Int,
    val gameProfileJson: String?,
    private val store: Store,
    private val speakerTranslations: Map<String, String>,
    prebuiltExact: HashIndex? = null,
    prebuiltCompact: HashIndex? = null,
    prebuiltMeanings: Set<MeaningTokens>? = null,
    progress: PackProgress? = null,
) {
    /**
     * Records are the kept pack rows (unique translations); entries are what the
     * matcher searches: whole rows plus their aligned sentences. A record whose
     * sentences align with its translation keeps their character ranges once;
     * sentence entries and multi-sentence spans refer to those ranges.
     */
    private class Store(
        val ids: TextTable,
        val sources: TextTable,
        val targets: TextTable,
        val chapters: TextTable,
        val kinds: TextTable,
        val speakers: TextTable,
        val normalized: TextTable,
        val recordChapter: IntArray,
        val recordKind: IntArray,
        val recordSpeaker: IntArray,
        /** First aligned sentence of the record, or -1. */
        val recordSentenceFirst: IntArray,
        val recordSentenceCount: IntArray,
        val sentenceSourceStart: IntArray,
        val sentenceSourceEnd: IntArray,
        val sentenceTargetStart: IntArray,
        val sentenceTargetEnd: IntArray,
        val entryRecord: IntArray,
        val entryLength: IntArray,
        val entryWordCount: IntArray,
        /** [WHOLE_SINGLE], [WHOLE_PARENT] or the global index of an aligned sentence. */
        val entrySentence: IntArray,
        val spanRecord: IntArray,
        val spanStart: IntArray,
        val spanEnd: IntArray,
        val spanLength: IntArray,
        val grams: PostingTable,
        val words: PostingTable,
    ) {
        val recordCount get() = ids.size
        val entryCount get() = entryRecord.size
        val spanCount get() = spanRecord.size

        fun segmentIndex(entry: Int): Int = when (val sentence = entrySentence[entry]) {
            WHOLE_SINGLE -> 0
            WHOLE_PARENT -> -1
            else -> if (sentenceTargetStart[sentence] < 0) -1 else sentence - recordSentenceFirst[entryRecord[entry]]
        }

        fun segmentCount(entry: Int): Int = when (val sentence = entrySentence[entry]) {
            WHOLE_SINGLE -> 1
            WHOLE_PARENT -> -1
            else -> if (sentenceTargetStart[sentence] < 0) -1 else recordSentenceCount[entryRecord[entry]]
        }

        /**
         * Sentences [start]..[end] (inclusive, of the row's [recordSentenceCount]) of [record] as shares of its
         * translated length: where they start and end in the row's recording. Null for one sentence, or when the
         * translation is not split.
         */
        fun segmentShare(record: Int, start: Int, end: Int): Pair<Double, Double>? {
            val first = recordSentenceFirst[record]
            val count = recordSentenceCount[record]
            if (first < 0 || count < 2 || start < 0 || end >= count || start > end) return null
            var total = 0
            var before = 0
            var through = 0
            for (k in 0 until count) {
                val sentence = first + k
                if (sentenceTargetStart[sentence] < 0) return null
                val length = (sentenceTargetEnd[sentence] - sentenceTargetStart[sentence]).coerceAtLeast(0)
                total += length
                if (k < start) before += length
                if (k <= end) through += length
            }
            if (total == 0) return null
            return before.toDouble() / total to through.toDouble() / total
        }

        /** Where the sentences of [record] meet, as shares of its translated length; null as [segmentShare]. */
        fun segmentCuts(record: Int): String? {
            val count = recordSentenceCount[record]
            if (count < 2) return null
            val ends = (0 until count - 1).map { segmentShare(record, 0, it)?.second ?: return null }
            return ends.joinToString(",", transform = GameTranslationMatch::shareText)
        }

        /**
         * A run of sentences of a row whose translation could not be split: it
         * shows the whole row's translation ([WHOLE_TARGET] as its target start).
         */
        fun isUnsplitPart(entry: Int): Boolean = entrySentence[entry].let { it >= 0 && sentenceTargetStart[it] < 0 }

        fun intArrays() = arrayOf(recordChapter, recordKind, recordSpeaker, recordSentenceFirst, recordSentenceCount,
            sentenceSourceStart, sentenceSourceEnd, sentenceTargetStart, sentenceTargetEnd,
            entryRecord, entryLength, entryWordCount, entrySentence, spanRecord, spanStart, spanEnd, spanLength)

        fun textTables() = arrayOf(ids, sources, targets, chapters, kinds, speakers, normalized)

        /** Cheap structural checks; a damaged snapshot must fail here, not during a lookup. */
        fun validate() {
            val records = recordCount
            val entries = entryCount
            val spans = spanCount
            val sentences = sentenceSourceStart.size
            require(sources.size == records && targets.size == records && recordChapter.size == records &&
                recordKind.size == records && recordSpeaker.size == records && recordSentenceFirst.size == records &&
                recordSentenceCount.size == records) { "Oyun indeksi bozuk." }
            require(sentenceSourceEnd.size == sentences && sentenceTargetStart.size == sentences &&
                sentenceTargetEnd.size == sentences) { "Oyun indeksi bozuk." }
            require(normalized.size == entries && entryLength.size == entries && entryWordCount.size == entries &&
                entrySentence.size == entries) { "Oyun indeksi bozuk." }
            require(spanStart.size == spans && spanEnd.size == spans && spanLength.size == spans) { "Oyun indeksi bozuk." }
            for (record in 0 until records) {
                val first = recordSentenceFirst[record]
                val count = recordSentenceCount[record]
                require(recordChapter[record] in -1 until chapters.size && recordKind[record] in -1 until kinds.size &&
                    recordSpeaker[record] in -1 until speakers.size &&
                    (first == -1 && count == 0 || first >= 0 && count >= 2 && first.toLong() + count <= sentences)) {
                    "Oyun indeksi bozuk."
                }
            }
            for (entry in 0 until entries) {
                val record = entryRecord[entry]
                require(record in 0 until records && entryLength[entry] >= 0 && entryWordCount[entry] >= 0) {
                    "Oyun indeksi bozuk."
                }
                val sentence = entrySentence[entry]
                require(sentence == WHOLE_SINGLE || sentence == WHOLE_PARENT ||
                    recordSentenceFirst[record] >= 0 && sentence - recordSentenceFirst[record] in 0 until recordSentenceCount[record]) {
                    "Oyun indeksi bozuk."
                }
            }
            for (span in 0 until spans) {
                val record = spanRecord[span]
                require(record in 0 until records && recordSentenceFirst[record] >= 0 &&
                    spanStart[span] in 0..spanEnd[span] && spanEnd[span] < recordSentenceCount[record]) { "Oyun indeksi bozuk." }
            }
            grams.validate(entries)
            words.validate(entries)
        }

        fun retainedBytes(): Long = 256L + intArrays().sumOf { 16L + 4L * it.size } +
            textTables().sumOf { it.retainedBytes() } + grams.retainedBytes() + words.retainedBytes()
    }

    /** A row of the matcher, decoded only when a query inspects it. */
    private inner class Entry(val index: Int) {
        private val record get() = store.entryRecord[index]
        val id: String get() = store.ids[record]
        val chapter: String? get() = store.chapters.optional(store.recordChapter[record])
        val kind: String? get() = store.kinds.optional(store.recordKind[record])
        val speaker: String? get() = store.speakers.optional(store.recordSpeaker[record])
        val source: String by lazy(LazyThreadSafetyMode.NONE) {
            entryText(store.sources, index, store.sentenceSourceStart, store.sentenceSourceEnd)
        }
        val target: String by lazy(LazyThreadSafetyMode.NONE) {
            entryText(store.targets, index, store.sentenceTargetStart, store.sentenceTargetEnd)
        }
        val normalizedSource: String by lazy(LazyThreadSafetyMode.NONE) { store.normalized[index] }
        val words: List<String> by lazy(LazyThreadSafetyMode.NONE) { normalizedSource.split(' ').filter(String::isNotBlank) }
        val segmentIndex: Int? get() = store.segmentIndex(index).takeIf { it >= 0 }
        val segmentCount: Int? get() = store.segmentCount(index).takeIf { it >= 0 }
        val segmentShare: Pair<Double, Double>?
            get() = segmentIndex?.let { store.segmentShare(record, it, it) }
        val segmentCuts: String?
            get() = if (segmentIndex == null) null else store.segmentCuts(record)
        val meaning: MeaningTokens by lazy(LazyThreadSafetyMode.NONE) { meaningTokens(normalizedSource) }
        val normalizedSpeaker: String get() = speakerKey(store.recordSpeaker[record])
    }

    private fun entryText(table: TextTable, entry: Int, starts: IntArray, ends: IntArray): String {
        val text = table[store.entryRecord[entry]]
        val sentence = store.entrySentence[entry]
        return if (sentence < 0 || starts[sentence] < 0) text else text.substring(starts[sentence], ends[sentence])
    }

    private val normalizedSpeakers = Array(store.speakers.size) { normalize(store.speakers[it]) }
    private fun speakerKey(speaker: Int) = if (speaker < 0) "" else normalizedSpeakers[speaker]

    private fun entry(index: Int) = Entry(index)

    // A spaceless key resolves OCR word joins in O(log n); both are verified byte for byte.
    private val exactIndex = prebuiltExact ?: HashIndex.build(store.normalized, skipSpaces = false)
        .also { progress?.at(PackProgress.Part.INDEX, 0.33f) }
    private val compactIndex = prebuiltCompact ?: HashIndex.build(store.normalized, skipSpaces = true)
        .also { progress?.at(PackProgress.Part.INDEX, 0.66f) }
    private val spanLengthIndex = lengthPostings(store.spanCount) { store.spanLength[it] }
    private val lengthIndex = lengthPostings(store.entryCount) { store.entryLength[it] }

    private data class RankedMatch(
        val entry: Entry,
        val score: Double,
        val similarity: Double,
        val tokenCoverage: Double,
        val sourceCoverage: Double,
        val partial: Boolean,
    )

    private val availableMeanings: Set<MeaningTokens> = prebuiltMeanings ?: HashSet<MeaningTokens>().also { meanings ->
        for (index in 0 until store.entryCount) meanings.add(meaningTokens(store.normalized[index]))
    }
    private val gramVotes = IntArray(store.entryCount)

    /** Row fingerprints and each row's first entry, for the fuzzy prefilter ([FuzzySignatures]). */
    private class Prefilter(val signatures: FuzzySignatures, val firstEntry: IntArray)

    /**
     * Built after loading, off the reading thread for a large pack: until it is
     * ready the fuzzy search works as before, so loading never waits for it.
     */
    @Volatile private var prefilter: Prefilter? = null

    private fun buildPrefilter(): Prefilter {
        val firstEntry = IntArray(store.recordCount) { -1 }
        for (entry in 0 until store.entryCount) {
            val record = store.entryRecord[entry]
            if (firstEntry[record] < 0) firstEntry[record] = entry
        }
        val signatures = FuzzySignatures.build(store.recordCount) { record ->
            firstEntry[record].let { if (it < 0) "" else store.normalized[it] }
        }
        return Prefilter(signatures, firstEntry)
    }

    init {
        if (store.recordCount <= SYNC_PREFILTER_RECORDS) prefilter = buildPrefilter()
        else startBackgroundThread("pack-fingerprints") { prefilter = buildPrefilter() }
    }

    /** The entries of the rows whose fingerprints are nearest to [query] (see [FuzzySignatures.nearest]). */
    private fun prefilteredEntries(query: String, limit: Int, minLength: Int, eligible: (Int) -> Boolean): List<Int>? {
        val index = prefilter ?: return null
        val entries = ArrayList<Int>()
        for (record in index.signatures.nearest(query, limit, minLength, Int.MAX_VALUE)) {
            var entry = index.firstEntry[record]
            if (entry < 0) continue
            while (entry < store.entryCount && store.entryRecord[entry] == record) {
                if (eligible(entry)) entries.add(entry)
                entry++
            }
        }
        return entries
    }
    private data class SearchKey(val query: String, val speaker: String?)
    private inner class SearchWork(val query: String, val speaker: String?) {
        val words by lazy { collectWordCandidateIndices(query) }
        val context by lazy { oneWordContext(query, speaker) }
        val wholeRowMatch by lazy {
            val wordCount = query.count { it == ' ' } + 1
            // Compare complete rows separately from their aligned fragments;
            // an observed ending can also prove joined/split OCR words complete.
            rankCandidates(query, speaker, words.filter { index ->
                // Whole rows: single-sentence rows and multi-sentence parents, not their sentences.
                store.entrySentence[index] < 0 &&
                    (store.entryWordCount[index] == wordCount || hasWholeRowEnding(query, store.normalized[index]))
            })
        }
        val wordMatch by lazy { rankCandidates(query, speaker, words) }
        val allMatch by lazy { rankCandidates(query, speaker, collectCandidateIndices(query, words)) }
    }
    private val searches = HashMap<SearchKey, SearchWork>()
    private fun search(query: String, speaker: String?) =
        searches.getOrPut(SearchKey(query, speaker)) { SearchWork(query, speaker) }

    private val lookupCache = boundedLinkedMap<String, GameTranslationMatch?>(64, initialCapacity = 32, accessOrder = true)

    /** Actual array and block sizes, identical for a parsed pack and its snapshot. */
    val estimatedRetainedBytes: Long =
        store.retainedBytes() + exactIndex.retainedBytes() + compactIndex.retainedBytes() +
            8L * store.entryCount + // gramVotes (4 B) and per-query scratch
            28L * store.recordCount + // fuzzy prefilter fingerprints (~16 B words, offsets, lengths, scores)
            spanLengthIndex.values.sumOf { 64L + 4L * it.size } + lengthIndex.values.sumOf { 64L + 4L * it.size } +
            speakerTranslations.entries.sumOf { (key, value) -> 96L + 2L * (key.length + value.length) } +
            normalizedSpeakers.sumOf { 48L + 2L * it.length } + 64L * availableMeanings.size

    fun find(read: String): GameTranslationMatch? = synchronized(lookupCache) {
        val ocrText = withPronoun(read)
        if (lookupCache.containsKey(ocrText)) return@synchronized lookupCache[ocrText]
        // A row picked by the conversation around it is not cached, and neither is
        // a line left open for want of one: the same words may be another scene's.
        // It is kept only while the conversation stays where it was.
        unsettledHit("f\u0000$ocrText")?.let { return@synchronized it.match }
        val unresolved = unresolvedLines
        foundRecord = -1
        readText = ocrText
        val match = findUncached(ocrText)?.takeUnless { isCaseMismatchedScrap(prepareQuery(ocrText).body, it) }
        remembered(match).also {
            if (cacheable(it, unresolved)) lookupCache[ocrText] = it else keepUnsettled("f\u0000$ocrText", it)
        }
    }

    /**
     * "you know how | do." -> "you know how I do.": a stroke before a verb "I" takes is the pronoun. Left as it is, the
     * line missed its exact row and cost a search through the whole pack (521 ms, GTA 6, 22 Dec log).
     */
    private fun withPronoun(read: String): String =
        if ('|' !in read || !sourceLanguage.startsWith("en")) read else PRONOUN_STROKE.replace(read, "I")

    /**
     * What the first line of a session would otherwise wait for (382 ms, GTA 6, 22 Dec log): the names written into the
     * pack's rows and one search through it. Call it off the reading thread, once the pack is chosen.
     */
    fun warmUp() {
        inlineLabels.size
        // Two rows' worth of common words in no row's order: found nowhere exactly, so nothing is remembered.
        find("Someone: that thing you were going there about with them again maybe")
    }

    /** [read] was looked up before and is answered without a search. */
    fun knows(read: String): Boolean = synchronized(lookupCache) {
        val text = withPronoun(read)
        lookupCache.containsKey(text) || unsettledHit("f\u0000$text") != null
    }

    private class Unsettled(val record: Int, val match: GameTranslationMatch?)
    private val unsettledCache = boundedLinkedMap<String, Unsettled>(96, initialCapacity = 16, accessOrder = true)
    private fun unsettledHit(key: String) = unsettledCache[key]?.takeIf { it.record == contextVersion }
    private fun keepUnsettled(key: String, match: GameTranslationMatch?) { unsettledCache[key] = Unsettled(contextVersion, match) }

    /** Notes where in the script an exactly found line of some length sits. */
    private fun remembered(match: GameTranslationMatch?): GameTranslationMatch? {
        val record = foundRecord
        if (match != null && match.matchType == "exact" && record >= 0 && store.ids[record] == match.entryId &&
            normalize(match.source).length >= MIN_CONTEXT_QUERY) rememberRecord(record)
        return match
    }

    /** Cheap exact probes let clean OCR blocks win before any fuzzy search. */
    fun findExact(read: String): GameTranslationMatch? = synchronized(lookupCache) {
        val ocrText = withPronoun(read)
        lookupCache[ocrText]?.takeIf { it.matchType == "exact" || it.matchType == "spacing_exact" }
            ?.let { return@synchronized it }
        unsettledHit("e\u0000$ocrText")?.let { return@synchronized it.match }
        val unresolved = unresolvedLines
        val query = prepareQuery(ocrText)
        foundRecord = -1
        readText = ocrText
        val match = if (query.label != null) {
            findExactNormalized(normalize(ocrText), null)
                ?: findExactNormalized(normalize(query.body), null)?.let { withLabel(it, query.label) }
        } else findExactNormalized(normalize(query.body), query.speaker)
            ?: query.speaker?.let { findExactNormalized(normalize("$it: ${query.body}"), null) }
        // "Alan Go back to the start.": the name read without its colon (Alan Wake 2, 9 Dec log).
        val colonless = if (match == null && query.label == null && query.speaker == null) colonlessSpeaker(ocrText) else null
        val speaker = colonless?.first ?: query.speaker
        val body = colonless?.let { ocrText } ?: query.body
        val found = colonless?.second ?: match
        remembered(withDisplaySpeaker(found?.takeUnless { isCaseMismatchedScrap(body, it) }, speaker)).also {
            if (it != null && it.matchType !in UNSETTLED_EXACT) lookupCache[ocrText] = it
            else if (it != null || unresolvedLines != unresolved) keepUnsettled("e\u0000$ocrText", it)
        }
    }

    /**
     * A label on screen ("FISHING") by the pack's own labels: whole rows of the same words without a sentence's
     * end. [found], what a subtitle's lookup gave, may be somebody asking "Fishing?" («Balığa mı?», Red Dead
     * Redemption 2) or shouting "Exit!" ("get out", 007 First Light), or nothing because labels and speech disagree.
     * Any other text keeps [found].
     */
    fun labelOr(found: GameTranslationMatch?, read: String): GameTranslationMatch? = synchronized(lookupCache) {
        val spokenEnd = found?.source?.trimEnd()?.lastOrNull()
        if (found != null && spokenEnd != '?' && spokenEnd != '!') return@synchronized found
        val query = normalize(read)
        if (found == null && query.count { it == ' ' } >= MAX_LABEL_WORDS) return@synchronized writtenRow(query)
        if (query.isEmpty() || query.count { it == ' ' } >= MAX_LABEL_WORDS || endMarks(read).isNotEmpty()) return@synchronized found
        val labels = exactEntries(query).filter { entry ->
            (entry.segmentCount ?: 1) == 1 && endMarks(entry.source).isEmpty() && entry.normalizedSpeaker.isEmpty()
        }
        val target = labels.groupBy { normalize(it.target) }.values.maxByOrNull { it.size }?.first()
        // Asked by somebody and written nowhere as a label: not this label's meaning.
        target?.toMatch(1.0, "exact") ?: found?.takeIf { spokenEnd == '!' }
    }

    /**
     * A description on screen whose rows disagree on the translation ("Pawn shop that buys collectibles, like cards, doubloons,
     * and meteorites." twice in GTA 6's pack, 25 Dec log): every one of them says it, so the one most rows give. A symbol
     * drawn into the sentence may be read as a letter ("cards e doubloons").
     */
    private fun writtenRow(query: String): GameTranslationMatch? {
        val words = query.split(' ')
        val plain = words.filterNot { it.length == 1 && it[0].isLetter() && it != "a" && it != "i" }
        for (text in listOf(query, plain.joinToString(" ")).distinct()) {
            val rows = exactEntries(text).filter { (it.segmentCount ?: 1) == 1 && it.normalizedSpeaker.isEmpty() }
            rows.groupBy { normalize(it.target) }.values.maxByOrNull { it.size }?.let { return it.first().toMatch(1.0, "exact") }
        }
        return null
    }

    /**
     * The label a list has no room for ("Meditate Around Leor", cut in the middle of "Leonida"): the pack's only label that
     * starts with the same words and goes on with the last one's letters, of which the very last may be half a letter.
     */
    fun cutLabel(read: String): String? {
        val words = normalize(read).split(' ')
        val last = words.last()
        if (words.size !in 3..MAX_CUT_LABEL_WORDS || last.length < 4 || endMarks(read).isNotEmpty() || knowsWord(last)) return null
        val slot = words.dropLast(1).map { store.words.find(it).also { slot -> if (slot < 0) return null } }.minByOrNull { store.words.count(it) }!!
        if (store.words.count(slot) > MAX_CUT_LABEL_ROWS) return null
        var found: Entry? = null
        for (index in store.words.postings(slot)) {
            val entry = entry(index)
            if ((entry.segmentCount ?: 1) != 1 || entry.normalizedSpeaker.isNotEmpty() || entry.words.size != words.size) continue
            if (!entry.words.last().startsWith(last.dropLast(1)) || entry.words.dropLast(1) != words.dropLast(1) || endMarks(entry.source).isNotEmpty()) continue
            if (found != null && found.normalizedSource != entry.normalizedSource) return null
            found = entry
        }
        return found?.source?.trim()
    }

    /**
     * A subtitle whose "Name:" label was read without the colon ("Saga Hey,
     * kid."; Alan Wake 2, 9 Dec log): one of the pack's speakers at the start,
     * then a whole pack row found exactly (a row of that speaker or of none; the
     * Alan Wake 2 pack gives its rows no speaker). The line must open as a
     * subtitle does, with a capital ("Alan is late." stays as read), and one word
     * alone must end a sentence ("Logan Right.", not "Alan Wake"). The speaker's
     * key and the match.
     */
    private fun colonlessSpeaker(ocrText: String): Pair<String, GameTranslationMatch>? {
        for ((speaker, body) in colonlessLabels(ocrText)) {
            findExactNormalized(normalize(body), speaker)?.let { return speaker to it }
        }
        return null
    }

    /**
     * Several speakers read together, a later name without its colon ("Hey, kid. Alan Let's go."): the turns,
     * each such name given its colon back ("Hey, kid.", "Alan: Let's go."), for [speakerTurns]' path. A turn
     * starts after a sentence's end, at one of the pack's speakers followed by a capital ("… gone. Alan is
     * late." stays one turn). Empty when there is no such name.
     */
    fun colonlessSpeakerTurns(text: String): List<String> {
        if (speakerTranslations.isEmpty()) return emptyList()
        val turns = ArrayList<String>()
        var turnStart = 0
        var nameEnd = -1
        for (gap in SENTENCE_GAP.findAll(text)) {
            val start = gap.range.last + 1
            if (start <= turnStart) continue
            val words = text.substring(start).split(' ').take(MAX_COLONLESS_NAME_WORDS + 1)
            for (count in minOf(MAX_COLONLESS_NAME_WORDS, words.size - 1) downTo 1) {
                val name = words.take(count).joinToString(" ")
                val next = words[count].firstOrNull(Char::isLetterOrDigit)
                if (name.endsWith(':') || next == null || !next.isUpperCase() ||
                    !speakerTranslations.containsKey(normalize(name))) continue
                turns += withColon(text.substring(turnStart, gap.range.first), nameEnd - turnStart)
                turnStart = start
                nameEnd = start + name.length
                break
            }
        }
        if (turns.isEmpty()) return emptyList()
        turns += withColon(text.substring(turnStart), nameEnd - turnStart)
        return turns.map(String::trim).filter(String::isNotEmpty).takeIf { it.size > 1 } ?: emptyList()
    }

    /** [turn] with ":" after its first [nameLength] characters (a name read without it); as is when negative. */
    private fun withColon(turn: String, nameLength: Int) =
        if (nameLength <= 0 || nameLength > turn.length) turn else turn.substring(0, nameLength) + ":" + turn.substring(nameLength)

    /** Ways to read [ocrText] as "Name line" without the colon, longest name first: speaker key and line. */
    private fun colonlessLabels(ocrText: String): List<Pair<String, String>> {
        if (speakerTranslations.isEmpty() || SPEAKER_PREFIX.containsMatchIn(ocrText)) return emptyList()
        val words = ocrText.trim().split(' ').filter(String::isNotEmpty)
        if (words.firstOrNull()?.first()?.isUpperCase() != true) return emptyList()
        return (minOf(MAX_COLONLESS_NAME_WORDS, words.size - 1) downTo 1).mapNotNull { count ->
            val speaker = normalize(words.take(count).joinToString(" "))
            val rest = words.drop(count)
            val opening = rest.first().firstOrNull(Char::isLetterOrDigit)
            when {
                !speakerTranslations.containsKey(speaker) || opening == null || opening.isLowerCase() -> null
                rest.size == 1 && rest.first().last() !in SENTENCE_END -> null
                else -> speaker to rest.joinToString(" ")
            }
        }
    }

    /**
     * A read of at most [MAX_SCRAP_LETTERS] letters is a pack row only with the
     * row's own capitals: "sg" glimpsed in a scene is not the label "SG".
     */
    private fun isCaseMismatchedScrap(read: String, match: GameTranslationMatch): Boolean {
        val letters = read.filter(Char::isLetter)
        return letters.length <= MAX_SCRAP_LETTERS && letters != match.source.filter(Char::isLetter)
    }

    /** Whether the pack leaves the label [read] as it is: a name ("Pfister Growler", "Hamlet"), not a word nobody translated ("SHOP"). */
    fun keepsName(read: String): Boolean {
        val match = labelOr(findExact(read), read) ?: return false
        return endMarks(match.source).isEmpty() && isUntranslatedEcho(match.source, match.target) &&
            (' ' in match.source.trim() || match.source.any(Char::isLowerCase))
    }

    /** Whether [word] occurs in any pack line (as the matcher normalizes it). */
    fun knowsWord(word: String): Boolean {
        val normalized = normalize(word)
        return normalized.isNotEmpty() && ' ' !in normalized && store.words.find(normalized) >= 0
    }

    private class QuickResult(val match: GameTranslationMatch?)
    private val quickCache = boundedLinkedMap<String, QuickResult>(64, initialCapacity = 32, accessOrder = true)

    /**
     * The pack line(s) of [ocrText] found with hash lookups only, no fuzzy search:
     * the whole line (with or without its speaker label), the line as runs of whole
     * sentences each found exactly (two subtitles read together are two pack
     * lines), then one likely OCR misreading fixed ("rn" read for "m", a stray or
     * a lost letter). Every way is tried before any slow search, so a clean read
     * never waits for one.
     */
    fun findQuick(ocrText: String): GameTranslationMatch? = synchronized(lookupCache) {
        quickCache[ocrText]?.let { return@synchronized it.match }
        unsettledHit("q\u0000$ocrText")?.let { return@synchronized it.match }
        val unresolved = unresolvedLines
        findQuickUncached(ocrText).also {
            if (cacheable(it, unresolved)) quickCache[ocrText] = QuickResult(it) else keepUnsettled("q\u0000$ocrText", it)
        }
    }

    private fun findQuickUncached(ocrText: String): GameTranslationMatch? {
        findExact(ocrText)?.let { return it }
        val query = prepareQuery(ocrText)
        fun shown(match: GameTranslationMatch) =
            if (query.label != null) withLabel(match, query.label) else withDisplaySpeaker(match, query.speaker)!!
        fun piece(text: String): GameTranslationMatch? {
            val normalized = normalize(text)
            readText = text
            // A misreading is undone in one sentence at a time, not in every run tried.
            return findExactNormalized(normalized, query.speaker)
                ?: if (quickSentences(text).size == 1) correctedQuery(normalized, query.speaker) else null
        }
        correctedQuery(normalize(query.body), query.speaker)?.let { return shown(it) }
        val sentences = quickSentences(query.body)
        if (sentences.size < 2 || sentences.size > MAX_QUICK_SENTENCES) return null
        // Longest runs first: a pack line of several sentences stays one line.
        val matches = ArrayList<GameTranslationMatch>()
        val sources = ArrayList<String>()
        var start = 0
        while (start < sentences.size) {
            var end = if (start == 0) sentences.size - 1 else sentences.size
            var found: GameTranslationMatch? = null
            while (end > start && found == null) {
                found = piece(sentences.subList(start, end).joinToString(" "))
                if (found == null) end--
            }
            matches += found ?: return null
            sources += sentences.subList(start, end).joinToString(" ")
            start = end
        }
        val first = matches.first()
        val oneEntry = matches.all { it.entryId == first.entryId }
        return shown(first.copy(
            entryId = matches.map { it.entryId }.distinct().joinToString("+"),
            source = matches.joinToString(" ") { it.source.trim() },
            target = matches.joinToString(" ") { it.target.trim() },
            score = matches.minOf { it.score },
            matchType = "sentence_exact",
            segmentIndex = if (oneEntry) first.segmentIndex else null,
            segmentCount = if (oneEntry) first.segmentCount else null,
            segmentFrom = if (oneEntry) joinedShare(matches)?.first else null,
            segmentTo = if (oneEntry) joinedShare(matches)?.second else null,
            segmentCuts = if (oneEntry) first.segmentCuts else null,
            turns = if (oneEntry) null else joinedTurns(matches),
        ))
    }

    /**
     * A short line ([MIN_VARIANT_LETTERS]..[MAX_VARIANT_LETTERS] letters) as it
     * reads after one usual OCR misreading is undone, looked up exactly. Every
     * fix that finds a line must agree on its translation, and a fix may not
     * change a number or a negation.
     */
    private fun correctedQuery(query: String, speaker: String?): GameTranslationMatch? {
        val letters = query.count { it != ' ' }
        if (letters < MIN_VARIANT_LETTERS || letters > MAX_VARIANT_LETTERS) return null
        // A read that is itself a pack line ("Really?" with several translations)
        // or made only of words the pack knows is no misreading: "Really?" must
        // not become "Rally" by dropping a letter.
        if (exactEntries(query).isNotEmpty()) return null
        // One word alone is too little context to change ("SLAVING" -> "Saving").
        if (query.split(' ').count { it.isNotEmpty() } < 2) return null
        // Only the words the pack does not know are misreadings to undo.
        val unknown = ArrayList<IntRange>()
        var start = 0
        for (word in query.split(' ')) {
            if (word.isNotEmpty() && store.words.find(word) < 0) unknown += start until start + word.length
            start += word.length + 1
        }
        if (unknown.isEmpty()) return null
        val meaning = meaningTokens(query)
        var found: Entry? = null
        for (variant in ocrVariants(query, unknown, insertLetters = letters >= MIN_INSERT_LETTERS)) {
            val entries = exactEntries(variant).filter { speakerMatches(it, speaker) }
            if (entries.isEmpty() || meaningTokens(variant) != meaning) continue
            val entry = equivalentOutput(entries) ?: return null
            if (found != null && (found.target != entry.target || found.normalizedSpeaker != entry.normalizedSpeaker)) return null
            if (found == null) found = entry
        }
        return found?.toMatch(OCR_VARIANT_SCORE, "ocr_variant")
    }

    /**
     * [label] is a name-like "Name:" prefix the pack does not list as a speaker
     * ("Final Chapter: Got someone coming in…"): the line is looked up without
     * it, and the label is shown as the game shows it.
     */
    private data class QueryText(
        val body: String,
        val speaker: String?,
        val label: String? = null,
        /** The pack writes [label] into some rows' own text ("Moses: All good."). */
        val inlineLabel: Boolean = false,
    )

    /** A pack row that already starts with the label shows it in its own text. */
    private fun withLabel(match: GameTranslationMatch, label: String) =
        if (normalize(match.source).startsWith(normalize(label) + " ")) match else match.copy(speaker = label)

    fun rejectionReason(ocrText: String): String {
        val text = prepareQuery(ocrText)
        val query = normalize(text.body)
        val exact = exactEntries(query).filter { speakerMatches(it, text.speaker) }
        return when {
            query.isEmpty() -> "empty"
            exact.isNotEmpty() && equivalentOutput(exact) == null -> "ambiguous_exact"
            !isSafeExactQuery(query) -> "short_not_exact"
            else -> "not_found"
        }
    }

    private fun exactEntries(query: String): List<Entry> =
        ownLinesFirst(exactIndex.find(store.normalized, query, skipSpaces = false)).map(::entry)

    private fun compactEntries(query: String): List<Entry> =
        ownLinesFirst(compactIndex.find(store.normalized, query, skipSpaces = true)).map(::entry)

    /**
     * A line the pack has on its own, or as an aligned sentence, wins over the
     * same words inside a row whose translation could not be split.
     */
    private fun ownLinesFirst(entries: List<Int>): List<Int> =
        if (entries.none(store::isUnsplitPart) || entries.all(store::isUnsplitPart)) entries
        else entries.filterNot(store::isUnsplitPart)

    private fun prepareQuery(ocrText: String): QueryText {
        // "???:" stays on screen even where the pack names who it is: the game has not told the player yet.
        unknownSpeakerBody(ocrText)?.let { return QueryText(it, null, UNKNOWN_SPEAKER) }
        val prefix = SPEAKER_PREFIX.find(ocrText) ?: return QueryText(ocrText, null)
        val read = prefix.groupValues[1].trim()
        // Scene text read just before the label ("AYHO Lucia:", "M Mattia:") is no part of the name.
        val cleaned = withoutLabelScraps(read)
        fun knownSpeaker(label: String) = if (speakerTranslations.containsKey(label)) label else {
            speakerTranslations.keys.filter { candidate ->
                // "Ca:" for "Cal:": of a two-letter read only the lost last letter is put back.
                if (label.length == 2) candidate.length == 3 && candidate.startsWith(label)
                else label.length >= 3 && kotlin.math.abs(candidate.length - label.length) <= 1 &&
                    editDistance(candidate, label, 1) <= 1
            }.singleOrNull()
        }
        val speaker = knownSpeaker(normalize(read)) ?: cleaned.takeIf { it != read }?.let { bare ->
            // The capitals before a name may be its own ("O MI6 Handler", a headset before 007 First Light's handler):
            // the longest name the pack lists wins.
            val words = read.split(' ').filter(String::isNotBlank)
            (1..words.size - bare.split(' ').size).firstNotNullOfOrNull { knownSpeaker(normalize(words.drop(it).joinToString(" "))) }
        } ?: NUMBERED_SPEAKER.matchEntire(read)?.let { numbered ->
            // Extras are counted ("MI6 Captive 3:", 007 First Light); the pack lists the name without its number.
            normalize(numbered.groupValues[1]).takeIf(speakerTranslations::containsKey)
        }
        val body = ocrText.substring(prefix.range.last + 1).trimStart(' ', '/', '|', 92.toChar())
        if (speaker != null) return QueryText(body, speaker)
        val shown = if (normalize(read) in inlineLabels) read else cleaned
        // Rows that carry this label in their own text are searched with it first,
        // then the line without it: one "Moses: All good." row must not hide every
        // other line Moses says (GTA 6, 28 Nov log).
        if (normalize(shown) in inlineLabels) {
            return if (body.count(Char::isLetter) >= 2) QueryText(body, null, shown, inlineLabel = true)
                else QueryText(ocrText, null)
        }
        // A name the pack does not list is shown as read around the pack line, long
        // or short ("STRANGER: What?"): a pack may list no speakers at all, and a
        // line with several translations is settled like any other (conversation,
        // most rows), not by the name.
        return if (isNameLabel(shown) && !isButtonVerbLabel(shown) && body.count(Char::isLetter) >= 2) QueryText(body, null, shown)
            else QueryText(ocrText, null)
    }

    /**
     * Names written into the pack's own rows ("Cal: Look, I'm sorry. …"), found
     * once by scanning only the first bytes of each source for a colon.
     */
    private val inlineLabels: Set<String> by lazy {
        val labels = HashSet<String>()
        for (record in 0 until store.sources.size) {
            val label = store.sources.prefixBefore(record, ':', INLINE_LABEL_BYTES) ?: continue
            if (SPEAKER_PREFIX.matches("$label: ")) labels.add(normalize(label))
        }
        labels
    }

    /**
     * [label] without leading scraps: one-letter tokens and capitals-only tokens
     * before a name written in lower case ("AYHO A Lucia" -> "Lucia").
     */
    private fun withoutLabelScraps(label: String): String {
        val words = label.split(' ').filter(String::isNotBlank).toMutableList()
        while (words.size > 1) {
            val first = words.first()
            val nameFollows = words.drop(1).any { word -> word.any(Char::isLowerCase) }
            // A speedometer or timer read before the name ("70 65 Kolt & Associates") is no part of it.
            val scrap = first.count(Char::isLetterOrDigit) <= 1 ||
                (first.none(Char::isLetter) && nameFollows) ||
                (first.filter(Char::isLetter).let { it.isNotEmpty() && it.all(Char::isUpperCase) } && nameFollows)
            if (!scrap) break
            words.removeAt(0)
        }
        return words.joinToString(" ")
    }

    /** One to three words, each starting with a capital letter ("Final Chapter", "Cal"). */
    private fun isNameLabel(label: String): Boolean {
        // "Kolt & Associates": an "&" may join the words of a name (GTA 6, 30 Nov log).
        val words = label.split(' ').filter(String::isNotBlank)
        val nameWords = words.filter { it != "&" }
        return words.size in 1..4 && nameWords.size in 1..3 && words.first() != "&" && words.last() != "&" &&
            label.count(Char::isLetter) >= 2 && nameWords.all { word -> word.first().isUpperCase() }
    }

    private fun withDisplaySpeaker(match: GameTranslationMatch?, speaker: String?): GameTranslationMatch? =
        if (match == null || speaker == null) match else match.copy(speaker = speakerTranslations[speaker] ?: match.speaker)

    private fun speakerMatches(entry: Entry, expected: String?) = speakerMatchesRecord(store.entryRecord[entry.index], expected)

    private fun speakerMatchesRecord(record: Int, expected: String?): Boolean {
        if (expected == null) return true
        val speaker = speakerKey(store.recordSpeaker[record])
        return speaker.isEmpty() || speaker == expected
    }

    private fun findUncached(ocrText: String): GameTranslationMatch? {
        findQuick(ocrText)?.let { return it }
        try {
            val query = prepareQuery(ocrText)
            // An unknown label: only the whole text's exact row keeps it, then the line without it.
            if (query.label != null) return findExactNormalized(normalize(ocrText), null)
                ?: (if (query.inlineLabel) findBody(ocrText, null) else null)
                ?: findBody(query.body, null)?.let { withLabel(it, query.label) }
            val match = findBody(query.body, query.speaker)
                ?: query.speaker?.let { findBody("$it: ${query.body}", null) }
            if (match != null || query.speaker != null) return withDisplaySpeaker(match, query.speaker)
            // Nothing found for the whole read: a name read without its colon is searched as "Name: line" is.
            for ((speaker, body) in colonlessLabels(ocrText)) {
                findBody(body, speaker)?.let { return withDisplaySpeaker(it, speaker) }
            }
            return null
        } finally { searches.clear() }
    }

    private fun findBody(bodyText: String, expectedSpeaker: String?): GameTranslationMatch? {
        val query = normalize(bodyText)
        findExactNormalized(query, expectedSpeaker)?.let { return it }
        if (exactEntries(query).any { speakerMatches(it, expectedSpeaker) }) return null

        // A strongly matched whole row must win before sentence splitting:
        // a short damaged opening ("Yyan.") is not an unmatched new subtitle.
        // A joined word or a lost short token can change the word count. Require
        // the actual row ending and near-full character coverage in that case.
        if (isSafeExactQuery(query) && canContainMeaning(query)) {
            val work = search(query, expectedSpeaker)
            val context = work.context
            if (context.match != null || context.ambiguous) return context.match
            val fullRow = work.wholeRowMatch
            if (fullRow != null && fullRow.matchType == "fuzzy") {
                val normalizedSource = normalize(fullRow.source)
                val sameWordCount = normalizedSource.count { it == ' ' } == query.count { it == ' ' }
                val observedEnding = hasWholeRowEnding(query, normalizedSource)
                if ((fullRow.score >= 0.99 && sameWordCount) ||
                    (fullRow.score >= 0.985 && observedEnding && !isBetterVisiblePrefix(query, normalizedSource))) {
                    return fullRow.copy(matchType = "full_row_fuzzy")
                }
            }
        }

        val (completeSentences, trailingText) = splitCompleteSentences(bodyText)
        if (completeSentences.isNotEmpty()) {
            if (completeSentences.size > 1 || trailingText.isNotEmpty()) {
                findAlignedSentenceSequence(completeSentences, expectedSpeaker, trailingText)?.let { return it }
            }
            // A visible prefix cannot reveal the translation of a later sentence.
            if (trailingText.isNotEmpty()) return findAlignedSpan(query, expectedSpeaker)
        }
        // Common single lines use the indexed search before span reconstruction.
        return findNormalized(query, expectedSpeaker)
            ?: if (completeSentences.isNotEmpty()) findAlignedSpan(query, expectedSpeaker) else null
    }

    /** Spaces may join/split, but a later sentence must already be visible. */
    private fun hasWholeRowEnding(query: String, source: String): Boolean {
        if (query.length < 32 || query.count { it == ' ' } < 4) return false
        val compactQuery = query.replace(" ", "")
        val compactSource = source.replace(" ", "")
        if (kotlin.math.abs(compactQuery.length - compactSource.length) > max(2, compactSource.length * 6 / 100)) return false
        val ending = source.split(' ').takeLast(3).joinToString("")
        return ending.length >= 8 && compactQuery.endsWith(ending)
    }

    /** A repeated ending is not proof that the next identical sentence is visible. */
    private fun isBetterVisiblePrefix(query: String, source: String): Boolean {
        val compactQuery = query.replace(" ", "")
        val compactSource = source.replace(" ", "")
        if (compactQuery.length >= compactSource.length) return false
        val limit = max(compactQuery.length, compactSource.length) * 10
        val wholeCost = ocrTextDistance(compactQuery, compactSource, limit)
        val prefixCost = ocrTextDistance(compactQuery, compactSource.take(compactQuery.length), limit)
        return prefixCost <= wholeCost
    }

    private fun spanSentences(span: Int, table: TextTable, starts: IntArray, ends: IntArray): String {
        val record = store.spanRecord[span]
        val text = table[record]
        val first = store.recordSentenceFirst[record]
        val builder = StringBuilder()
        for (sentence in store.spanStart[span]..store.spanEnd[span]) {
            if (sentence > store.spanStart[span]) builder.append(' ')
            builder.append(text, starts[first + sentence], ends[first + sentence])
        }
        return builder.toString()
    }

    private fun spanSource(span: Int) =
        spanSentences(span, store.sources, store.sentenceSourceStart, store.sentenceSourceEnd)

    private fun spanMatch(span: Int, score: Double, matchType: String): GameTranslationMatch {
        val record = store.spanRecord[span]
        return GameTranslationMatch(
            gameId = gameId,
            entryId = store.ids[record],
            chapter = store.chapters.optional(store.recordChapter[record]),
            kind = store.kinds.optional(store.recordKind[record]),
            speaker = store.speakers.optional(store.recordSpeaker[record]),
            source = spanSource(span),
            target = spanSentences(span, store.targets, store.sentenceTargetStart, store.sentenceTargetEnd),
            score = score.coerceIn(0.0, 1.0),
            matchType = matchType,
            segmentIndex = store.spanStart[span],
            segmentCount = store.recordSentenceCount[record],
            segmentFrom = store.segmentShare(record, store.spanStart[span], store.spanEnd[span])?.first,
            segmentTo = store.segmentShare(record, store.spanStart[span], store.spanEnd[span])?.second,
            segmentCuts = store.segmentCuts(record),
        )
    }

    /** Recover lost OCR sentence boundaries without revealing unseen sentences. */
    private fun findAlignedSpan(query: String, expectedSpeaker: String?): GameTranslationMatch? {
        if (query.length < MIN_PARTIAL_QUERY_LENGTH) return null
        val meaning = meaningTokens(query)
        val radius = max(3, query.length / 10)
        // Only spans of rows whose fingerprints hold the read are spelled out and compared.
        val rows = if (query.length < MIN_PREFILTER_QUERY) null
            else prefilter?.signatures?.nearest(query, PREFILTER_ROWS, query.length - radius, Int.MAX_VALUE)?.toHashSet()
        val nearbySpans = (query.length - radius..query.length + radius).asSequence()
            .flatMap { length -> spanLengthIndex[length]?.asSequence() ?: emptySequence() }
        val ranked = nearbySpans.filter { span ->
            (rows == null || store.spanRecord[span] in rows) && speakerMatchesRecord(store.spanRecord[span], expectedSpeaker)
        }.mapNotNull { span ->
            val normalized = normalize(spanSource(span))
            if (meaningTokens(normalized) != meaning) return@mapNotNull null
            val maxLength = max(query.length, normalized.length)
            val limit = maxLength * 8 / 100
            if (kotlin.math.abs(query.length - normalized.length) > limit) return@mapNotNull null
            val similarity = 1.0 - editDistance(query, normalized, limit).toDouble() / maxLength
            if (similarity < 0.92 || tokenCoverage(query.split(' '), normalized.split(' ')) < 0.85) null
            else span to similarity
        }.sortedByDescending { it.second }.take(2).toList()
        val best = ranked.firstOrNull() ?: return null
        if (ranked.size > 1 && best.second - ranked[1].second < 0.05) return null
        return spanMatch(best.first, best.second, "sentence_span_fuzzy")
    }

    private fun findExactNormalized(
        query: String,
        expectedSpeaker: String?,
    ): GameTranslationMatch? {
        if (query.length < 2 || query.none(Char::isLetterOrDigit)) return null
        val matching = exactEntries(query).filter { entry ->
            speakerMatches(entry, expectedSpeaker)
        }
        // A name on screen whose own rows agree on one translation: those rows, so their translation is shown and
        // their recording speaks it. "Luca: Andiamo." took the translation most rows give, which Luca's
        // recording does not say, and stayed silent (16 Dec Mafia log). Own rows that disagree are decided with
        // the rest, as before ([ownRow] then keeps the speaker's row).
        val own = expectedSpeaker?.let { speaker -> matching.filter { it.normalizedSpeaker == speaker } }.orEmpty()
        val exact = if (own.isNotEmpty() && equivalentOutput(own) != null) own else matching
        if (exact.isNotEmpty()) {
            // Localisation IDs and aligned sentences can share the same output, and
            // rows that differ only in punctuation ("Oh, shit!" / "Oh shit...") are
            // one line: the row punctuated as read is shown. Truly different
            // translations go by the conversation being read (the row next to the
            // last line found), else by the translation most rows give.
            val entry = equivalentOutput(exact)
                ?: return ownRow(inConversation(exact, query)?.toMatch(1.0, CONTEXT_EXACT)
                    ?: sceneSpeaker(exact, expectedSpeaker)
                    ?: mostCommon(exact).also { if (it == null) unresolvedLines++ }, exact, expectedSpeaker)
            foundRecord = store.entryRecord[entry.index]
            return ownRow(entry.toMatch(1.0, "exact"), exact, expectedSpeaker)
        }
        // Resolve OCR word joins in O(1), but only for the complete character
        // sequence of one unique source/aligned sentence, never a parent prefix.
        val wordCount = query.count { it == ' ' } + 1
        if (query.length >= 12 && wordCount >= 2) {
            val compact = compactEntries(query)
            if (compact.isNotEmpty()) {
                val meaning = meaningTokens(query)
                val compatible = compact.filter { entry ->
                    // OCR may also split a word the pack writes joined ("left a" for "lefta").
                    entry.meaning == meaning && store.entryWordCount[entry.index] >= wordCount - MAX_OCR_SPLIT_WORDS &&
                        (speakerMatches(entry, expectedSpeaker))
                }
                equivalentOutput(compatible)?.let { return ownRow(it.toMatch(1.0, "spacing_exact"), compatible, expectedSpeaker) }
            }
        }
        return null
    }

    /**
     * [match] as the shown speaker's own row when one of [entries] is that speaker's with the same translation:
     * "Tammy: Run!" picked "Koş!" from a row without a speaker, and Tammy's own recorded "Koş!" stayed silent
     * (Alan Wake 2, 9 Dec log). The translation shown is the same; only the row (and so its recording) is the
     * speaker's.
     */
    private fun ownRow(match: GameTranslationMatch?, entries: List<Entry>, speaker: String?): GameTranslationMatch? {
        if (match == null || speaker == null || match.speaker?.let(::normalize) == speaker) return match
        val own = entries.firstOrNull { it.normalizedSpeaker == speaker && it.target.trim() == match.target.trim() }
            ?: return match
        return own.toMatch(match.score, match.matchType)
    }

    /**
     * Records of the last lines of some length found exactly, newest first:
     * where the game's script is being read. Several, because the OCR areas
     * share this memory: a tip read top left must not wipe out the phone
     * message that places the tip's own line (24 Nov log).
     */
    private val recentRecords = IntArray(RECENT_RECORDS) { -1 }

    /** Changes whenever [recentRecords] gains a record it did not hold. */
    private var contextVersion = 0

    private fun rememberRecord(record: Int) {
        val at = recentRecords.indexOf(record)
        if (at == 0) return
        // Already held: only its place changes, the set of places stays.
        val end = if (at > 0) at else recentRecords.size - 1
        for (index in end downTo 1) recentRecords[index] = recentRecords[index - 1]
        recentRecords[0] = record
        if (at < 0) contextVersion++
    }

    /** The record of the last unique exact row found inside one lookup. */
    private var foundRecord = -1

    /** Counts lines with several translations that no nearby line settled. */
    private var unresolvedLines = 0

    private fun cacheable(match: GameTranslationMatch?, unresolvedBefore: Int) =
        if (match == null) unresolvedLines == unresolvedBefore else match.matchType !in UNSETTLED_EXACT

    /** The OCR read being looked up (or the sentence of it): its punctuation picks among equal rows. */
    private var readText = ""

    /**
     * The translation most of [candidates] give (punctuation aside), when one
     * clearly leads: "Oh shit" is "Hassiktir" in four rows and "Kahretsin" in two.
     */
    private fun mostCommon(candidates: List<Entry>): GameTranslationMatch? {
        val read = readText
        // A read starting in lower case is the end of a longer line ("people?"), not a line of its own.
        val body = SPEAKER_PREFIX.find(read)?.let { read.substring(it.range.last + 1) } ?: read
        if (body.firstOrNull(Char::isLetter)?.isUpperCase() != true) return null
        // "Hey." has 3,400 rows: counted once, not on every frame it stays on screen.
        val key = "$read\u0000${candidates.size}\u0000${candidates.first().index}"
        if (commonCache.containsKey(key)) return commonCache[key]
        // Same text first (cheap), then each distinct text normalised once.
        val groups = candidates.groupBy { it.target }.entries.groupBy({ normalize(it.key) }, { it.value })
            .values.map { it.flatten() }.sortedByDescending { it.size }
        val match = when {
            // One translation, several characters, no scene to place it: the text is known. Its recording is
            // the voice of the character who says it most (the name is not shown).
            groups.size == 1 && groups[0].map { it.normalizedSpeaker }.distinct().size > 1 -> {
                val bySpeaker = groups[0].groupBy { it.normalizedSpeaker }.values.maxByOrNull { it.size }!!
                punctuatedAsRead(bySpeaker).toMatch(COMMON_EXACT_SCORE, COMMON_EXACT).copy(speaker = null)
            }
            groups.size < 2 || groups[0].size < 2 || groups[0].size <= groups[1].size -> null
            else -> {
                val group = groups[0]
                val speakers = group.map { it.normalizedSpeaker }.distinct()
                punctuatedAsRead(group).toMatch(COMMON_EXACT_SCORE, COMMON_EXACT)
                    .let { if (speakers.size > 1) it.copy(speaker = null) else it }
            }
        }
        commonCache[key] = match
        return match
    }

    private val commonCache = boundedLinkedMap<String, GameTranslationMatch?>(64, initialCapacity = 16, accessOrder = true)

    /** The row whose punctuation is closest to the read's: its end first ("!", "..."), then all of it. */
    private fun punctuatedAsRead(candidates: List<Entry>): Entry {
        val read = readText
        val readEnd = endMarks(read)
        val readMarks = marks(read)
        return candidates.maxWithOrNull(compareBy<Entry>(
            { if (endMarks(it.source) == readEnd) 1 else 0 },
            { if (marks(it.source) == readMarks) 1 else 0 },
            { if (it.segmentCount == 1 || it.segmentCount == null) 1 else 0 },
            { -candidates.indexOf(it) },
        )) ?: candidates.first()
    }

    /**
     * The one of several rows with the same English ("What- they're comin'
     * here?" in two scenes, translated two ways) that sits in the script next
     * to the last line found. Null when none is close or the line is too short
     * to tell ("people?").
     */
    private fun inConversation(candidates: List<Entry>, query: String): Entry? {
        if (query.count { it == ' ' } + 1 < MIN_CONTEXT_WORDS) return null
        // The newest line read that has one of the rows close by decides.
        for (last in recentRecords) {
            if (last < 0) break
            val nearest = candidates.minByOrNull { kotlin.math.abs(store.entryRecord[it.index] - last) } ?: return null
            val distance = kotlin.math.abs(store.entryRecord[nearest.index] - last)
            if (distance > MAX_CONTEXT_RECORDS) continue
            // Two rows equally close tell nothing.
            val shown = normalize(nearest.target)
            if (candidates.any { kotlin.math.abs(store.entryRecord[it.index] - last) == distance && normalize(it.target) != shown }) return null
            return nearest
        }
        return null
    }

    /**
     * One line several characters say, translated alike ("Come on." is "Hadi." for Torrisi and for Leo), read
     * with no name on screen: the row of the scene being read, the one nearest the last lines found in the
     * script (the pack runs from the game's first scene to its last), however short the line. The text is the
     * same either way; the row only decides whose recording speaks it, so the guessed name is not shown.
     * Null with a name on screen, other translations among the rows, no row close by, or two characters
     * equally close.
     */
    private fun sceneSpeaker(candidates: List<Entry>, expectedSpeaker: String?): GameTranslationMatch? {
        if (expectedSpeaker != null) return null
        val shown = normalize(candidates.firstOrNull()?.target ?: return null)
        if (shown.isEmpty() || candidates.any { normalize(it.target) != shown }) return null
        for (last in recentRecords) {
            if (last < 0) break
            fun distance(entry: Entry) = kotlin.math.abs(store.entryRecord[entry.index] - last)
            val nearest = candidates.minByOrNull(::distance) ?: return null
            val away = distance(nearest)
            if (away > MAX_CONTEXT_RECORDS) continue
            if (candidates.any { distance(it) == away && it.normalizedSpeaker != nearest.normalizedSpeaker }) return null
            return nearest.toMatch(1.0, CONTEXT_EXACT).copy(speaker = null)
        }
        return null
    }

    private fun equivalentOutput(candidates: List<Entry>): Entry? {
        val first = candidates.firstOrNull() ?: return null
        if (candidates.all { it.target == first.target && it.normalizedSpeaker == first.normalizedSpeaker })
            return candidates.firstOrNull { it.segmentCount == 1 || it.segmentCount == null } ?: first
        // The same words, punctuated differently ("Hassiktir!" / "Hassiktir..."): one translation.
        val shown = normalize(first.target)
        if (shown.isEmpty() || candidates.any { normalize(it.target) != shown || it.normalizedSpeaker != first.normalizedSpeaker }) return null
        return punctuatedAsRead(candidates)
    }

    private fun findNormalized(
        query: String,
        expectedSpeaker: String?,
    ): GameTranslationMatch? {
        if (!isSafeExactQuery(query)) return null
        findExactNormalized(query, expectedSpeaker)?.let { return it }

        if (exactEntries(query).any { speakerMatches(it, expectedSpeaker) }) return null
        if (!canContainMeaning(query)) return null
        val work = search(query, expectedSpeaker)
        val fast = work.wordMatch
        if (fast?.matchType == "fuzzy" && fast.score >= 0.985) return fast
        val context = work.context
        if (context.match != null || context.ambiguous) return context.match
        return work.allMatch
    }

    private data class ContextAttempt(val match: GameTranslationMatch?, val ambiguous: Boolean = false)

    /** One unreadable word may be recovered from unique, otherwise exact context. */
    private fun oneWordContext(query: String, speaker: String?): ContextAttempt {
        val words = query.split(' ')
        if (words.size < 4) return ContextAttempt(null)
        val wordSlots = IntArray(words.size) { store.words.find(words[it]) }
        val unknown = words.indices.filter { words[it].length >= 3 && wordSlots[it] < 0 }
        if (unknown.size > 1 || (unknown.isEmpty() && words.size < 5)) return ContextAttempt(null)
        val gap = unknown.singleOrNull()
        // Two rare anchors keep a real-but-wrong OCR word from hiding the row:
        // with one wrong word, at least one anchor must still be correct.
        val anchors = words.indices.filter { it != gap && wordSlots[it] >= 0 }
            .sortedBy { store.words.count(wordSlots[it]) }.take(if (gap == null) 2 else 1)
        if (anchors.isEmpty()) return ContextAttempt(null)
        val meaning = meaningTokens(query)
        val embeddedNumbers = embeddedOcrNumbersOnly(query)
        val candidates = ArrayList<Entry>()
        for ((anchorAt, anchor) in anchors.withIndex()) for (index in store.words.postings(wordSlots[anchor])) {
            // Cheap array checks first; every skip condition is independent.
            if (store.entryWordCount[index] != words.size ||
                !speakerMatchesRecord(store.entryRecord[index], speaker)) continue
            val entry = entry(index)
            if (anchorAt > 0 && words[anchors[0]] in entry.words) continue
            var changed = -1
            var different = false
            for (i in words.indices) if (words[i] != entry.words[i]) {
                if (changed >= 0) { different = true; break }; changed = i
            }
            if (different || changed < 0) continue
            if ((gap != null && changed != gap) || words[changed].length < 3 || entry.words[changed].length < 3) continue
            // The unreadable slot itself could be a missing negation or number.
            if (entry.meaning != meaning && !(embeddedNumbers && entry.meaning.numbers.isEmpty() &&
                    entry.meaning.negated == meaning.negated)) return ContextAttempt(null, ambiguous = true)
            candidates.add(entry)
        }
        if (candidates.isEmpty()) return ContextAttempt(null)
        val selected = equivalentOutput(candidates) ?: return ContextAttempt(null, ambiguous = true)
        return ContextAttempt(selected.toMatch(1.0 - 1.0 / words.size, "one_word_context"))
    }

    private fun rankCandidates(query: String, expectedSpeaker: String?, candidates: List<Int>): GameTranslationMatch? {
        val queryWords = query.split(' ').filter(String::isNotBlank)
        val meaning = meaningTokens(query)
        val embeddedNumbers = embeddedOcrNumbersOnly(query)
        val ocrNegation = !meaning.negated && hasOcrNegation(query)

        val ranked = candidates.mapNotNull { index ->
            if (!speakerMatchesRecord(store.entryRecord[index], expectedSpeaker)) return@mapNotNull null
            val entry = entry(index)
            if (!((meaning.numbers == entry.meaning.numbers || (entry.meaning.numbers.isEmpty() && embeddedNumbers)) &&
                    (meaning.negated == entry.meaning.negated || (!meaning.negated && entry.meaning.negated && ocrNegation)))) {
                return@mapNotNull null
            }
            val source = entry.normalizedSource
            if (source == query) return@mapNotNull null

            val partial = source.length > query.length * 1.10
            // A partial OCR may only reveal an aligned sentence, never its parent.
            if (partial && entry.segmentCount == null) return@mapNotNull null
            val sourceCoverage = (query.length.toDouble() / source.length).coerceIn(0.0, 1.0)
            if (partial && (query.length < MIN_PARTIAL_QUERY_LENGTH || queryWords.size < MIN_PARTIAL_WORDS ||
                    sourceCoverage < minimumPartialSourceCoverage(query.length, queryWords.size))) return@mapNotNull null
            val maxLength = max(query.length, source.length)
            val similarity = if (partial) {
                1.0 - substringEditDistance(query, source).toDouble() / query.length
            } else {
                val limit = (maxLength * (1.0 - MIN_FULL_SIMILARITY) * 100).toInt()
                val cost = ocrTextDistance(query, source, limit)
                if (cost > limit) return@mapNotNull null
                1.0 - cost.toDouble() / (maxLength * 100)
            }.coerceIn(0.0, 1.0)
            if (partial && similarity < MIN_PARTIAL_SIMILARITY) return@mapNotNull null
            val tokenCoverage = tokenCoverage(queryWords, entry.words)
            if (tokenCoverage < if (partial) MIN_PARTIAL_TOKEN_COVERAGE else MIN_FULL_TOKEN_COVERAGE) return@mapNotNull null
            val score = if (partial) {
                0.64 + 0.20 * similarity + 0.07 * tokenCoverage + 0.09 * sourceCoverage
            } else {
                0.82 + 0.18 * similarity
            }
            RankedMatch(entry, score, similarity, tokenCoverage, sourceCoverage, partial)
        }.sortedByDescending(RankedMatch::score)

        val best = ranked.firstOrNull() ?: return null
        val secondScore = ranked.drop(1).firstOrNull {
            it.entry.target != best.entry.target || it.entry.normalizedSpeaker != best.entry.normalizedSpeaker
        }?.score ?: 0.0
        // Full scores compress similarity into a 0.18 range. Compare the actual
        // similarity margin, rather than demanding an impossible 0.075 score gap.
        val scoreGap = (best.score - secondScore) / if (best.partial) 1.0 else 0.18
        val accepted = if (best.partial) {
            query.length >= MIN_PARTIAL_QUERY_LENGTH &&
                queryWords.size >= MIN_PARTIAL_WORDS &&
                best.similarity >= MIN_PARTIAL_SIMILARITY &&
                best.tokenCoverage >= MIN_PARTIAL_TOKEN_COVERAGE &&
                best.sourceCoverage >= minimumPartialSourceCoverage(query.length, queryWords.size) &&
                scoreGap >= MIN_PARTIAL_SCORE_GAP
        } else {
            query.length >= MIN_FUZZY_QUERY_LENGTH &&
                queryWords.size >= MIN_FUZZY_WORDS &&
                best.similarity >= MIN_FULL_SIMILARITY &&
                best.tokenCoverage >= MIN_FULL_TOKEN_COVERAGE &&
                scoreGap >= MIN_FULL_SCORE_GAP
        }
        if (!accepted) return null
        return best.entry.toMatch(best.score, if (best.partial) "partial" else "fuzzy")
    }

    private fun collectWordCandidateIndices(query: String): List<Int> {
        val words = query.split(' ')
        val partial = query.length >= MIN_PARTIAL_QUERY_LENGTH && words.size >= MIN_PARTIAL_WORDS
        val maxLength = if (partial) (query.length / minimumPartialSourceCoverage(query.length, words.size)).toInt()
            else (query.length / MIN_FULL_SIMILARITY).toInt()
        val minLength = ceil(query.length * MIN_FULL_SIMILARITY).toInt()
        val votes = gramVotes
        val touched = IntPostings()
        val rare = words.filter { it.length >= 3 }.distinct().map { it to store.words.find(it) }.filter { it.second >= 0 }
            .sortedBy { store.words.count(it.second) }.take(6)
        for ((_, slot) in rare) for (index in store.words.postings(slot)) {
            val length = store.entryLength[index]
            if (length in minLength..maxLength &&
                (length <= query.length * 1.10 || store.entrySentence[index] != WHOLE_PARENT)) {
                if (votes[index]++ == 0) touched.add(index)
            }
        }
        return topCandidates(touched.freeze(), votes, query.length)
    }

    private fun topCandidates(touched: IntArray, votes: IntArray, length: Int, minimum: Int = 1): List<Int> {
        val order = compareByDescending<Int> { votes[it] }
            .thenBy { kotlin.math.abs(store.entryLength[it] - length) }.thenBy { it }
        val top = PriorityQueue(96, order.reversed())
        for (index in touched) if (votes[index] >= minimum) {
            if (top.size < 96) top.add(index)
            else if (order.compare(index, top.peek()!!) < 0) { top.poll(); top.add(index) }
        }
        val result = top.sortedWith(order)
        for (index in touched) votes[index] = 0
        return result
    }

    private fun collectCandidateIndices(query: String, wordCandidates: List<Int>): List<Int> {
        val words = query.split(' ')
        val partialAllowed = query.length >= MIN_PARTIAL_QUERY_LENGTH && words.size >= MIN_PARTIAL_WORDS
        val minimumLength = ceil(query.length * MIN_FULL_SIMILARITY).toInt()
        val maximumLength = if (partialAllowed) {
            (query.length / minimumPartialSourceCoverage(query.length, words.size)).toInt()
        } else (query.length / MIN_FULL_SIMILARITY).toInt()
        fun eligible(index: Int): Boolean {
            val length = store.entryLength[index]
            return length in minimumLength..maximumLength &&
                (length <= query.length * 1.10 || store.entrySentence[index] != WHOLE_PARENT)
        }
        // The rows whose fingerprints share the most with the read, instead of
        // counting every row that shares a single three-letter piece with it
        // (common pieces such as "the" touch most of a large pack). A short read
        // has few pieces, so a few misread letters weigh too much in its
        // fingerprint; it keeps the piece count, which is cheap for it.
        if (query.length >= MIN_PREFILTER_QUERY) prefilteredEntries(query, PREFILTER_ROWS, minimumLength, ::eligible)?.let { nearest ->
            val candidates = LinkedHashSet<Int>()
            candidates.addAll(wordCandidates)
            candidates.addAll(nearest)
            return withShortLines(candidates, words.size, minimumLength, maximumLength)
        }
        val grams = trigrams(query)
        val counts = gramVotes
        val touched = IntPostings()
        for (gram in grams) {
            val slot = store.grams.find(gramCode(gram, 0))
            if (slot < 0) continue
            for (index in store.grams.postings(slot)) {
                if (!eligible(index)) continue
                if (counts[index]++ == 0) touched.add(index)
            }
        }
        val minSharedGrams = max(2, ceil(grams.size * 0.22).toInt())
        // If source.contains(query), all query trigrams already occur in source.
        // A second O(dictionary size) substring scan cannot add another candidate.
        val gramCandidates = topCandidates(touched.freeze(), counts, query.length, minSharedGrams)
        val candidates = LinkedHashSet<Int>()
        candidates.addAll(wordCandidates)
        candidates.addAll(gramCandidates)
        return withShortLines(candidates, words.size, minimumLength, maximumLength)
    }

    /** A one-word read also compares rows of a similar length. */
    private fun withShortLines(candidates: LinkedHashSet<Int>, wordCount: Int, minimumLength: Int, maximumLength: Int): List<Int> {
        if (wordCount <= 1) for (length in minimumLength..maximumLength) {
            for (index in lengthIndex[length] ?: IntArray(0)) {
                if (candidates.size >= 192) break
                candidates.add(index)
            }
        }
        return candidates.toList()
    }

    private fun canContainMeaning(query: String): Boolean {
        val meaning = meaningTokens(query)
        if (meaning in availableMeanings) return true
        val numbers = if (embeddedOcrNumbersOnly(query)) emptyList() else meaning.numbers
        return meaning.copy(numbers = numbers) in availableMeanings ||
            (!meaning.negated && hasOcrNegation(query) && meaning.copy(numbers = numbers, negated = true) in availableMeanings)
    }

    private fun findAlignedSentenceSequence(
        sentences: List<String>,
        expectedSpeaker: String?,
        trailingText: String,
    ): GameTranslationMatch? {
        val matches = ArrayList<GameTranslationMatch>()
        for (sentence in sentences) {
            val match = findNormalized(normalize(sentence), expectedSpeaker) ?: return null
            if (match.segmentIndex == null || match.segmentCount == null) return null
            val previous = matches.lastOrNull()
            if (previous != null &&
                (match.gameId != previous.gameId ||
                    match.entryId != previous.entryId ||
                    match.speaker != previous.speaker ||
                    match.segmentCount != previous.segmentCount ||
                    match.segmentIndex != previous.segmentIndex?.plus(1))) {
                return null
            }
            matches.add(match)
        }

        var partialTailMatched = false
        val previous = matches.lastOrNull()
        if (trailingText.isNotEmpty() && previous?.segmentIndex != null) {
            val tailMatch = findNormalized(normalize(trailingText), expectedSpeaker)
            if (tailMatch != null &&
                tailMatch.gameId == previous.gameId &&
                tailMatch.entryId == previous.entryId &&
                tailMatch.speaker == previous.speaker &&
                tailMatch.segmentCount == previous.segmentCount &&
                tailMatch.segmentIndex == previous.segmentIndex + 1) {
                matches.add(tailMatch)
                partialTailMatched = tailMatch.matchType == "partial"
            }
        }
        val first = matches.firstOrNull() ?: return null
        return first.copy(
            source = matches.joinToString(" ") { it.source.trim() },
            target = matches.joinToString(" ") { it.target.trim() },
            score = matches.minOf(GameTranslationMatch::score),
            segmentFrom = joinedShare(matches)?.first,
            segmentTo = joinedShare(matches)?.second,
            matchType = when {
                partialTailMatched -> "sentence_partial_tail"
                matches.any { it.matchType == "partial" } -> "sentence_partial"
                trailingText.isNotEmpty() -> "sentence_prefix"
                else -> "sentence_sequence"
            },
        )
    }

    private fun Entry.toMatch(score: Double, matchType: String) = GameTranslationMatch(
        gameId = gameId,
        entryId = id,
        chapter = chapter,
        kind = kind,
        speaker = speaker,
        source = source,
        target = target,
        score = score.coerceIn(0.0, 1.0),
        matchType = matchType,
        segmentIndex = segmentIndex,
        segmentCount = segmentCount,
        segmentFrom = segmentShare?.first,
        segmentTo = segmentShare?.second,
        segmentCuts = segmentCuts,
    )

    /**
     * Lines of several rows read together, when a row is there only in part: each run of one row's sentences as a
     * turn of its own with its stretch, or its recording would say the whole row (26 Dec, Returnal: 25 s for one
     * sentence). Null when every row is there whole.
     */
    private fun joinedTurns(parts: List<GameTranslationMatch>): String? {
        if (parts.none { (it.segmentCount ?: 1) > 1 }) return null
        val runs = ArrayList<MutableList<GameTranslationMatch>>()
        for (part in parts) {
            if (runs.lastOrNull()?.first()?.entryId == part.entryId) runs.last() += part else runs += mutableListOf(part)
        }
        return runs.joinToString("\n") { run ->
            val share = joinedShare(run)
            run.first().copy(segmentFrom = share?.first, segmentTo = share?.second).turnText()
        }
    }

    /**
     * Consecutive parts of one row read together: the stretch from the first part's start to the last one's
     * end. A sentence the row says more than once ("Lion! … Lion! Where did he go?") is found at its first place;
     * read right before the next part, it is the one that stands there. Null unless every part has its share.
     */
    private fun joinedShare(parts: List<GameTranslationMatch>): Pair<Double, Double>? {
        val to = parts.lastOrNull()?.segmentTo ?: return null
        var from = to
        for (part in parts.asReversed()) {
            if (part.entryId != parts.first().entryId) return null
            from -= (part.segmentTo ?: return null) - (part.segmentFrom ?: return null)
        }
        // The shares are sums of fractions: the part's own start is exact.
        val first = parts.first().segmentFrom!!
        if (kotlin.math.abs(first - from) < 1e-9) from = first
        if (from < -1e-9) return null
        return max(from, 0.0) to to
    }

    /**
     * Writes the prepared blocks and arrays as they are. Reading it back skips JSON
     * parsing, text normalisation, sentence splitting and trigram indexing.
     */
    fun writeSnapshot(output: SnapshotOutput, contentKey: String, buildTag: String) {
        require(store.textTables().none { it.hasIrregularText } &&
            speakerTranslations.all { (key, value) -> isWellFormedText(key) && isWellFormedText(value) } &&
            (gameProfileJson == null || isWellFormedText(gameProfileJson))) { "Oyun indeksi metni kaydedilemez." }
        output.writeInt(SNAPSHOT_MAGIC)
        output.writeInt(SNAPSHOT_VERSION)
        for (value in listOf(buildTag, gameId, sourceLanguage, targetLanguage, contentKey)) writeSnapshotText(output, value)
        output.writeInt(entryCount)
        if (gameProfileJson == null) output.writeInt(-1) else writeSnapshotText(output, gameProfileJson)
        output.writeInt(speakerTranslations.size)
        speakerTranslations.forEach { (name, translated) ->
            writeSnapshotText(output, name); writeSnapshotText(output, translated)
        }
        store.textTables().forEach { it.write(output) }
        store.intArrays().forEach { writeIntArray(output, it) }
        store.grams.write(output)
        store.words.write(output)
        // Derived data a reload would otherwise recompute for every entry.
        writeLongArray(output, exactIndex.keys)
        writeLongArray(output, compactIndex.keys)
        output.writeInt(availableMeanings.size)
        for (meaning in availableMeanings) {
            output.writeInt(if (meaning.negated) 1 else 0)
            output.writeInt(meaning.numbers.size)
            meaning.numbers.forEach { writeSnapshotText(output, it) }
        }
    }

    companion object {
        private const val SNAPSHOT_MAGIC = 0x47544D49 // "GTMI"
        private const val SNAPSHOT_VERSION = 4

        private fun isWellFormedText(value: String): Boolean {
            var index = 0
            while (index < value.length) {
                val character = value[index]
                if (character.isHighSurrogate()) {
                    if (index + 1 >= value.length || !value[index + 1].isLowSurrogate()) return false
                    index += 2
                    continue
                }
                if (character.isLowSurrogate()) return false
                index++
            }
            return true
        }

        private fun writeSnapshotText(output: SnapshotOutput, value: String) {
            val bytes = value.encodeToByteArray()
            output.writeInt(bytes.size)
            output.write(bytes)
        }

        private fun writeByteArray(output: SnapshotOutput, values: ByteArray, length: Int = values.size) {
            output.writeInt(length)
            output.write(values, 0, length)
        }

        /**
         * Streams a snapshot without holding the file in memory. Every count is
         * checked against the bytes left, so damage cannot request a huge array.
         */
        internal class SnapshotReader(private val data: SnapshotInput, private val limit: Long) {
            private var offset = 0L
            private val scratch = ByteArray(64 * 1024)
            private fun need(length: Long) {
                if (length < 0 || length > limit - offset) throw IllegalArgumentException("Oyun indeksi bozuk.")
            }
            fun int(): Int {
                need(4)
                offset += 4
                return data.readInt()
            }
            fun count(elementBytes: Int = 1): Int = int().also { need(it.toLong() * elementBytes) }
            fun bytes(): ByteArray {
                val length = count()
                return ByteArray(length).also { data.readFully(it); offset += length }
            }
            fun text(): String = bytes().decodeToString()
            fun optionalText(): String? {
                val length = int()
                if (length == -1) return null
                need(length.toLong())
                val value = ByteArray(length).also { data.readFully(it) }
                offset += length
                return value.decodeToString()
            }
            fun ints(): IntArray {
                val size = count(4)
                val result = IntArray(size)
                var at = 0
                while (at < size) {
                    val chunk = min(size - at, scratch.size / 4)
                    data.readFully(scratch, 0, chunk * 4)
                    decodeIntArray(scratch, chunk, result, at)
                    at += chunk
                }
                offset += size * 4L
                return result
            }
            fun longs(): LongArray {
                val size = count(8)
                val result = LongArray(size)
                var at = 0
                while (at < size) {
                    val chunk = min(size - at, scratch.size / 8)
                    data.readFully(scratch, 0, chunk * 8)
                    decodeLongArray(scratch, chunk, result, at)
                    at += chunk
                }
                offset += size * 8L
                return result
            }
            /** Pages are read one by one; a damaged length cannot allocate beyond the bytes left. */
            fun textTable(): TextTable {
                val length = count()
                val pages = Array(TextTable.pageCount(length)) { page ->
                    ByteArray(min(TextTable.PAGE_SIZE, length - page * TextTable.PAGE_SIZE)).also { data.readFully(it) }
                }
                offset += length
                val offsets = ints()
                require(offsets.isNotEmpty() && offsets[0] == 0 && offsets.last() == length) { "Oyun indeksi bozuk." }
                for (i in 1 until offsets.size) require(offsets[i] >= offsets[i - 1]) { "Oyun indeksi bozuk." }
                return TextTable(pages, offsets)
            }
            val finished get() = offset == limit
        }

        /**
         * Reads a snapshot written by [writeSnapshot] for exactly this game, language pair,
         * pack version and app build. Any mismatch or damage throws; callers rebuild from JSON.
         * The platform opens the stream and checks the trailing CRC-32 ([checksumMatches]).
         */
        internal fun readSnapshotBody(
            reader: SnapshotReader,
            gameId: String,
            sourceLanguage: String,
            targetLanguage: String,
            contentKey: String,
            buildTag: String,
            checksumMatches: () -> Boolean,
        ): GameTranslationMemory {
            val memory = try {
                require(reader.int() == SNAPSHOT_MAGIC && reader.int() == SNAPSHOT_VERSION) { "Oyun indeksi sürümü farklı." }
                require(reader.text() == buildTag && reader.text() == gameId && reader.text() == sourceLanguage &&
                    reader.text() == targetLanguage && reader.text() == contentKey) { "Oyun indeksi bu paket için değil." }
                val entryCount = reader.int()
                val gameProfileJson = reader.optionalText()
                val speakers = LinkedHashMap<String, String>()
                repeat(reader.count(8)) { speakers[reader.text()] = reader.text() }
                fun table() = reader.textTable()
                val ids = table(); val sources = table(); val targets = table(); val chapters = table()
                val kinds = table(); val speakerNames = table(); val normalized = table()
                val ints = Array(17) { reader.ints() }
                fun postings(keyed: Boolean) = PostingTable(
                    keys = reader.longs(),
                    keyText = if (keyed) table() else null,
                    offsets = reader.ints(),
                    counts = reader.ints(),
                    data = reader.bytes(),
                )
                val grams = postings(keyed = false)
                val words = postings(keyed = true)
                val exactKeys = reader.longs()
                val compactKeys = reader.longs()
                val meanings = HashSet<MeaningTokens>()
                repeat(reader.count(8)) {
                    val negated = when (reader.int()) { 0 -> false; 1 -> true; else -> throw IllegalArgumentException("Oyun indeksi bozuk.") }
                    val numbers = List(reader.count(4)) { reader.text() }
                    meanings.add(MeaningTokens(numbers, negated))
                }
                require(reader.finished) { "Oyun indeksi bozuk." }
                val store = Store(ids, sources, targets, chapters, kinds, speakerNames, normalized,
                    ints[0], ints[1], ints[2], ints[3], ints[4], ints[5], ints[6], ints[7], ints[8], ints[9],
                    ints[10], ints[11], ints[12], ints[13], ints[14], ints[15], ints[16], grams, words)
                // The checksum is verified before the arrays are trusted for indexing.
                require(checksumMatches()) { "Oyun indeksi bozuk." }
                store.validate()
                val exact = HashIndex.read(exactKeys, store.entryCount)
                val compact = HashIndex.read(compactKeys, store.entryCount)
                GameTranslationMemory(gameId, sourceLanguage, targetLanguage, entryCount, gameProfileJson, store, speakers,
                    exact, compact, meanings)
            } catch (error: Exception) {
                if (isEndOfInput(error)) throw IllegalArgumentException("Oyun indeksi bozuk.", error)
                throw error
            }
            return memory
        }

        /**
         * UTF-8 texts in fixed-size pages addressed by global byte offsets. Pages
         * never move or grow, so building a table never copies or doubles a large
         * array. A text that UTF-8 cannot carry exactly is kept aside unchanged.
         */
        internal class TextTable(
            private val pages: Array<ByteArray>,
            private val offsets: IntArray,
            private val irregular: Map<Int, String> = emptyMap(),
        ) {
            val size get() = offsets.size - 1
            val byteLength get() = offsets[offsets.size - 1]
            val hasIrregularText get() = irregular.isNotEmpty()

            operator fun get(index: Int): String {
                irregular[index]?.let { return it }
                val start = offsets[index]
                val length = offsets[index + 1] - start
                val page = start ushr PAGE_SHIFT
                val at = start and PAGE_MASK
                if (at + length <= PAGE_SIZE) return pages[page].decodeToString(at, at + length)
                val bytes = ByteArray(length)
                copyBytes(start, bytes, length)
                return bytes.decodeToString()
            }

            fun optional(index: Int): String? = if (index < 0) null else get(index)

            private fun byteAt(position: Int) = pages[position ushr PAGE_SHIFT][position and PAGE_MASK]

            /** The text before the first [mark] in the first [maxBytes] bytes of [index], or null. */
            fun prefixBefore(index: Int, mark: Char, maxBytes: Int): String? {
                irregular[index]?.let { text ->
                    val at = text.indexOf(mark)
                    return if (at in 1..maxBytes) text.substring(0, at) else null
                }
                val start = offsets[index]
                val length = min(offsets[index + 1] - start, maxBytes + 1)
                for (offset in 1 until length) {
                    if (byteAt(start + offset) != mark.code.toByte()) continue
                    val bytes = ByteArray(offset)
                    copyBytes(start, bytes, offset)
                    return bytes.decodeToString()
                }
                return null
            }

            private fun copyBytes(start: Int, target: ByteArray, length: Int) {
                var copied = 0
                while (copied < length) {
                    val position = start + copied
                    val at = position and PAGE_MASK
                    val count = min(length - copied, PAGE_SIZE - at)
                    pages[position ushr PAGE_SHIFT].copyInto(target, copied, at, at + count)
                    copied += count
                }
            }

            fun hash(index: Int, skipSpaces: Boolean): Long {
                var hash = FNV_OFFSET
                for (position in offsets[index] until offsets[index + 1]) {
                    val value = byteAt(position)
                    if (skipSpaces && value == SPACE) continue
                    hash = (hash xor (value.toLong() and 255)) * FNV_PRIME
                }
                return finishHash(hash)
            }

            fun sameBytes(index: Int, other: ByteArray, skipSpaces: Boolean): Boolean {
                var left = offsets[index]
                val leftEnd = offsets[index + 1]
                if (!skipSpaces) {
                    if (leftEnd - left != other.size) return false
                    for (i in other.indices) if (byteAt(left + i) != other[i]) return false
                    return true
                }
                var right = 0
                while (true) {
                    while (left < leftEnd && byteAt(left) == SPACE) left++
                    while (right < other.size && other[right] == SPACE) right++
                    if (left == leftEnd || right == other.size) return left == leftEnd && right == other.size
                    if (byteAt(left++) != other[right++]) return false
                }
            }

            fun write(output: SnapshotOutput) {
                output.writeInt(byteLength)
                var remaining = byteLength
                for (page in pages) {
                    if (remaining <= 0) break
                    val count = min(remaining, PAGE_SIZE)
                    output.write(page, 0, count)
                    remaining -= count
                }
                writeIntArray(output, offsets)
            }

            /** Logical size: identical for a parsed table and the same table read from a snapshot. */
            fun retainedBytes() = 32L + byteLength + 16L * pages.size + 16L + 4L * offsets.size +
                irregular.values.sumOf { 64L + 2L * it.length }

            companion object {
                const val PAGE_SHIFT = 16
                const val PAGE_SIZE = 1 shl PAGE_SHIFT
                const val PAGE_MASK = PAGE_SIZE - 1

                fun pageCount(length: Int) = (length + PAGE_SIZE - 1) / PAGE_SIZE
            }
        }

        private class TextTableBuilder {
            private val pages = ArrayList<ByteArray>()
            private var length = 0
            private var offsets = IntArray(1024)
            var size = 0
                private set
            private val irregular = HashMap<Int, String>()

            fun add(value: String): Int {
                if (size + 1 >= offsets.size) offsets = offsets.copyOf(offsets.size * 2)
                if (isWellFormedText(value)) {
                    val encoded = value.encodeToByteArray()
                    require(length.toLong() + encoded.size <= Int.MAX_VALUE - TextTable.PAGE_SIZE) { "Oyun çeviri paketi çok büyük." }
                    var copied = 0
                    while (copied < encoded.size) {
                        val at = length and TextTable.PAGE_MASK
                        if (at == 0 && (length ushr TextTable.PAGE_SHIFT) == pages.size) pages.add(ByteArray(TextTable.PAGE_SIZE))
                        val count = min(encoded.size - copied, TextTable.PAGE_SIZE - at)
                        encoded.copyInto(pages[length ushr TextTable.PAGE_SHIFT], at, copied, copied + count)
                        copied += count
                        length += count
                    }
                } else {
                    irregular[size] = value
                }
                offsets[++size] = length
                return size - 1
            }

            operator fun get(index: Int): String {
                irregular[index]?.let { return it }
                val start = offsets[index]
                val bytes = ByteArray(offsets[index + 1] - start)
                var copied = 0
                while (copied < bytes.size) {
                    val position = start + copied
                    val at = position and TextTable.PAGE_MASK
                    val count = min(bytes.size - copied, TextTable.PAGE_SIZE - at)
                    pages[position ushr TextTable.PAGE_SHIFT].copyInto(bytes, copied, at, at + count)
                    copied += count
                }
                return bytes.decodeToString()
            }

            /** Hands the pages over; only the last partial page is trimmed. The builder is empty afterwards. */
            fun build(): TextTable {
                val count = TextTable.pageCount(length)
                val used = Array(count) { pages[it] }
                val tail = length and TextTable.PAGE_MASK
                if (count > 0 && tail != 0) used[count - 1] = used[count - 1].copyOf(tail)
                val table = TextTable(used, offsets.copyOf(size + 1), HashMap(irregular))
                pages.clear()
                offsets = IntArray(1)
                length = 0
                size = 0
                irregular.clear()
                return table
            }
        }

        /** Distinct optional values (chapter, kind, speaker) stored once, referenced by index. */
        private class ValueTableBuilder {
            private val indices = HashMap<String, Int>()
            val table = TextTableBuilder()
            fun ref(value: String?): Int = if (value == null) -1 else indices.getOrPut(value) { table.add(value) }
        }

        private class IntArrayBuilder(capacity: Int = 1024) {
            private var values = IntArray(capacity)
            var size = 0
                private set
            fun add(value: Int) {
                if (size == values.size) values = values.copyOf(size * 2)
                values[size++] = value
            }
            operator fun get(index: Int) = values[index]
            operator fun set(index: Int, value: Int) { values[index] = value }
            /** Hands the values over; the builder is empty afterwards. */
            fun build(): IntArray {
                val result = if (size == values.size) values else values.copyOf(size)
                values = IntArray(0)
                size = 0
                return result
            }
        }

        /** Index construction must not box millions of posting IDs as Integers. */
        private class IntPostings {
            private var values = IntArray(4)
            private var size = 0
            fun add(value: Int) {
                if (size == values.size) values = values.copyOf(size * 2)
                values[size++] = value
            }
            fun freeze(): IntArray = if (size == values.size) values else values.copyOf(size)
        }

        private fun varintLength(value: Int): Int {
            var delta = value
            var length = 0
            do { length++; delta = delta ushr 7 } while (delta != 0)
            return length
        }

        /**
         * First pass over the stored texts: exact posting count and encoded size per key.
         * Posting IDs arrive sorted, so most deltas need one byte instead of four.
         */
        private class PostingCounter {
            var counts = IntArray(1024)
                private set
            var lengths = IntArray(1024)
                private set
            private var last = IntArray(1024)
            fun count(slot: Int, index: Int) {
                if (slot >= counts.size) {
                    val capacity = max(slot + 1, counts.size * 2)
                    counts = counts.copyOf(capacity); lengths = lengths.copyOf(capacity); last = last.copyOf(capacity)
                }
                if (counts[slot] > 0 && last[slot] == index) return
                lengths[slot] += varintLength(index - if (counts[slot] == 0) 0 else last[slot])
                counts[slot]++
                last[slot] = index
            }
        }

        /** Second pass: writes each key's deltas at its precomputed position in one exact block. */
        private class PostingWriter(private val data: ByteArray, private val cursor: IntArray) {
            private val last = IntArray(cursor.size)
            private val started = BooleanArray(cursor.size)
            fun write(rank: Int, index: Int) {
                if (started[rank] && last[rank] == index) return
                var delta = index - if (started[rank]) last[rank] else 0
                started[rank] = true
                last[rank] = index
                var at = cursor[rank]
                do {
                    data[at++] = ((delta and 127) or if (delta >= 128) 128 else 0).toByte()
                    delta = delta ushr 7
                } while (delta != 0)
                cursor[rank] = at
            }
        }

        /** Open addressing: trigram code → slot, without boxing millions of keys. */
        private class LongSlots {
            private var keys = LongArray(1 shl 16)
            private var slots = IntArray(1 shl 16) { -1 }
            var codes = LongArray(1024)
                private set
            var size = 0
                private set
            private fun mix(code: Long): Long {
                val value = code * MIX_1
                return value xor (value ushr 29)
            }
            fun slot(code: Long): Int {
                val mask = keys.size - 1
                var at = (mix(code) and mask.toLong()).toInt()
                while (true) {
                    val slot = slots[at]
                    if (slot < 0) break
                    if (keys[at] == code) return slot
                    at = (at + 1) and mask
                }
                val slot = size++
                if (slot == codes.size) codes = codes.copyOf(codes.size * 2)
                codes[slot] = code
                slots[at] = slot
                keys[at] = code
                if (size * 2 > keys.size) grow()
                return slot
            }
            /** Slot of a code already added in the first pass. */
            fun existing(code: Long): Int {
                val mask = keys.size - 1
                var at = (mix(code) and mask.toLong()).toInt()
                while (keys[at] != code || slots[at] < 0) at = (at + 1) and mask
                return slots[at]
            }
            private fun grow() {
                val oldKeys = keys
                val oldSlots = slots
                keys = LongArray(oldKeys.size * 2)
                slots = IntArray(oldKeys.size * 2) { -1 }
                val mask = keys.size - 1
                for (i in oldKeys.indices) {
                    val slot = oldSlots[i]
                    if (slot < 0) continue
                    var at = (mix(oldKeys[i]) and mask.toLong()).toInt()
                    while (slots[at] >= 0) at = (at + 1) and mask
                    keys[at] = oldKeys[i]
                    slots[at] = slot
                }
            }
        }

        /**
         * Sorted 64-bit keys with delta-encoded postings in one block. Trigram keys are
         * their three characters; word keys are hashes verified against [keyText].
         */
        private class PostingTable(
            val keys: LongArray,
            val keyText: TextTable?,
            val offsets: IntArray,
            val counts: IntArray,
            val data: ByteArray,
        ) {
            fun find(key: Long): Int {
                val at = keys.binarySearchOf(key)
                return if (at >= 0) at else -1
            }

            fun find(word: String): Int {
                val text = keyText ?: return -1
                val encoded = word.encodeToByteArray()
                val hash = hash64(encoded, 0, encoded.size, false)
                var at = keys.binarySearchOf(hash)
                if (at < 0) return -1
                while (at > 0 && keys[at - 1] == hash) at--
                while (at < keys.size && keys[at] == hash) {
                    if (text.sameBytes(at, encoded, false)) return at
                    at++
                }
                return -1
            }

            fun count(slot: Int) = counts[slot]

            fun postings(slot: Int): IntIterator = object : IntIterator() {
                private var offset = offsets[slot]
                private val end = offsets[slot + 1]
                private var previous = 0
                override fun hasNext() = offset < end
                override fun nextInt(): Int {
                    if (!hasNext()) throw NoSuchElementException()
                    var delta = 0
                    var shift = 0
                    do {
                        val value = data[offset++].toInt() and 255
                        delta = delta or ((value and 127) shl shift)
                        shift += 7
                    } while (value and 128 != 0)
                    previous += delta
                    return previous
                }
            }

            fun validate(entries: Int) {
                require(offsets.size == keys.size + 1 && counts.size == keys.size && offsets[0] == 0 &&
                    offsets.last() == data.size && (keyText == null || keyText.size == keys.size)) { "Oyun indeksi bozuk." }
                for (i in keys.indices) {
                    require(offsets[i + 1] >= offsets[i] && counts[i] >= 0 && (i == 0 || keys[i] >= keys[i - 1])) {
                        "Oyun indeksi bozuk."
                    }
                }
                // Each posting takes at least one byte and at most five; the CRC covers the bytes themselves.
                for (i in keys.indices) {
                    val length = offsets[i + 1] - offsets[i]
                    require(counts[i] <= length && length <= 5L * counts[i] && (counts[i] == 0 || entries > 0)) {
                        "Oyun indeksi bozuk."
                    }
                }
            }

            fun write(output: SnapshotOutput) {
                writeLongArray(output, keys)
                keyText?.write(output)
                writeIntArray(output, offsets)
                writeIntArray(output, counts)
                writeByteArray(output, data)
            }

            fun retainedBytes() = 64L + 8L * keys.size + (keyText?.retainedBytes() ?: 0L) +
                4L * offsets.size + 4L * counts.size + data.size

            companion object {
                /**
                 * Builds both tables from the stored normalized texts in two passes:
                 * sizes first, then one exactly sized block per table. Nothing grows.
                 */
                fun build(normalized: TextTable, progress: PackProgress? = null): Pair<PostingTable, PostingTable> {
                    val gramSlots = LongSlots()
                    val wordSlots = HashMap<String, Int>()
                    val gramCounter = PostingCounter()
                    val wordCounter = PostingCounter()
                    for (index in 0 until normalized.size) {
                        if (index % PROGRESS_ROWS == 0) progress?.at(PackProgress.Part.COUNT, index.toFloat() / normalized.size)
                        val text = normalized[index]
                        for (at in 0..text.length - 3) gramCounter.count(gramSlots.slot(gramCode(text, at)), index)
                        for (word in text.split(' ')) if (word.length >= 3) {
                            wordCounter.count(wordSlots.getOrPut(word) { wordSlots.size }, index)
                        }
                    }
                    // Trigram keys sort by code; word keys by hash, then text, so a snapshot rebuilds identically.
                    val gramCount = gramSlots.size
                    val gramOrder = (0 until gramCount).sortedBy { gramSlots.codes[it] }
                    val gramRank = IntArray(gramCount).also { rank -> gramOrder.forEachIndexed { at, slot -> rank[slot] = at } }
                    val wordTexts = arrayOfNulls<String>(wordSlots.size)
                    for ((word, slot) in wordSlots) wordTexts[slot] = word
                    val wordHashes = LongArray(wordTexts.size) {
                        val encoded = wordTexts[it]!!.encodeToByteArray()
                        hash64(encoded, 0, encoded.size, false)
                    }
                    val wordOrder = wordTexts.indices.sortedWith(compareBy<Int> { wordHashes[it] }.thenBy { wordTexts[it]!! })
                    val wordRank = IntArray(wordTexts.size).also { rank -> wordOrder.forEachIndexed { at, slot -> rank[slot] = at } }
                    val keyText = TextTableBuilder().also { table -> wordOrder.forEach { table.add(wordTexts[it]!!) } }.build()

                    fun layout(order: List<Int>, counter: PostingCounter): Triple<IntArray, IntArray, ByteArray> {
                        val offsets = IntArray(order.size + 1)
                        val counts = IntArray(order.size)
                        var total = 0L
                        for ((rank, slot) in order.withIndex()) {
                            total += counter.lengths[slot]
                            require(total <= Int.MAX_VALUE - 16) { "Oyun çeviri paketi çok büyük." }
                            offsets[rank + 1] = total.toInt()
                            counts[rank] = counter.counts[slot]
                        }
                        return Triple(offsets, counts, ByteArray(total.toInt()))
                    }
                    val (gramOffsets, gramCounts, gramData) = layout(gramOrder, gramCounter)
                    val (wordOffsets, wordCounts, wordData) = layout(wordOrder, wordCounter)
                    val gramWriter = PostingWriter(gramData, gramOffsets.copyOf(gramCount))
                    val wordWriter = PostingWriter(wordData, wordOffsets.copyOf(wordTexts.size))
                    for (index in 0 until normalized.size) {
                        if (index % PROGRESS_ROWS == 0) progress?.at(PackProgress.Part.WRITE, index.toFloat() / normalized.size)
                        val text = normalized[index]
                        for (at in 0..text.length - 3) gramWriter.write(gramRank[gramSlots.existing(gramCode(text, at))], index)
                        for (word in text.split(' ')) if (word.length >= 3) wordWriter.write(wordRank[wordSlots.getValue(word)], index)
                    }
                    val grams = PostingTable(LongArray(gramCount) { gramSlots.codes[gramOrder[it]] }, null,
                        gramOffsets, gramCounts, gramData)
                    val words = PostingTable(LongArray(wordTexts.size) { wordHashes[wordOrder[it]] }, keyText,
                        wordOffsets, wordCounts, wordData)
                    return grams to words
                }
            }
        }

        /**
         * Entry indexes sorted by a 40-bit text hash (high bits) and the entry index
         * (low 24 bits). Equal hashes keep ascending entry order, as the former
         * per-text lists did; every hit is verified against the stored bytes.
         */
        private class HashIndex(val keys: LongArray) {
            fun find(texts: TextTable, query: String, skipSpaces: Boolean): List<Int> {
                val encoded = query.encodeToByteArray()
                val prefix = hash64(encoded, 0, encoded.size, skipSpaces) and HASH_MASK
                var low = 0
                var high = keys.size
                while (low < high) {
                    val middle = (low + high) ushr 1
                    if (keys[middle] < prefix) low = middle + 1 else high = middle
                }
                var result: ArrayList<Int>? = null
                while (low < keys.size && (keys[low] and HASH_MASK) == prefix) {
                    val index = (keys[low] and INDEX_MASK).toInt()
                    if (texts.sameBytes(index, encoded, skipSpaces)) {
                        (result ?: ArrayList<Int>(2).also { result = it }).add(index)
                    }
                    low++
                }
                return result ?: emptyList()
            }

            fun retainedBytes() = 16L + 8L * keys.size

            companion object {
                const val INDEX_BITS = 24
                const val INDEX_MASK = (1L shl INDEX_BITS) - 1
                const val HASH_MASK = INDEX_MASK.inv()

                /** Every entry exactly once, in key order; the hashes themselves are covered by the CRC. */
                fun read(keys: LongArray, entries: Int): HashIndex {
                    require(keys.size == entries) { "Oyun indeksi bozuk." }
                    val seen = BooleanArray(entries)
                    for (i in keys.indices) {
                        val index = (keys[i] and INDEX_MASK).toInt()
                        require(index < entries && !seen[index] && (i == 0 || keys[i] > keys[i - 1])) { "Oyun indeksi bozuk." }
                        seen[index] = true
                    }
                    return HashIndex(keys)
                }

                fun build(texts: TextTable, skipSpaces: Boolean): HashIndex {
                    require(texts.size <= INDEX_MASK) { "Oyun çeviri paketi çok büyük." }
                    val keys = LongArray(texts.size) { index ->
                        (texts.hash(index, skipSpaces) and HASH_MASK) or index.toLong()
                    }
                    keys.sort()
                    return HashIndex(keys)
                }
            }
        }

        private const val SPACE = ' '.code.toByte()
        private val FNV_OFFSET = 0xcbf29ce484222325UL.toLong()
        private const val FNV_PRIME = 0x100000001b3L
        private val MIX_1 = 0xff51afd7ed558ccdUL.toLong()
        private val MIX_2 = 0xc4ceb9fe1a85ec53UL.toLong()

        private fun hash64(bytes: ByteArray, from: Int, to: Int, skipSpaces: Boolean): Long {
            var hash = FNV_OFFSET
            for (i in from until to) {
                val value = bytes[i]
                if (skipSpaces && value == SPACE) continue
                hash = (hash xor (value.toLong() and 255)) * FNV_PRIME
            }
            return finishHash(hash)
        }

        private fun finishHash(value: Long): Long {
            var hash = value xor (value ushr 33)
            hash *= MIX_1
            hash = hash xor (hash ushr 33)
            hash *= MIX_2
            return hash xor (hash ushr 33)
        }

        private const val WHOLE_SINGLE = -2
        private const val WHOLE_PARENT = -1

        /** Trigram key: the three UTF-16 code units of normalized text. */
        private fun gramCode(text: String, at: Int): Long =
            (text[at].code.toLong() shl 32) or (text[at + 1].code.toLong() shl 16) or text[at + 2].code.toLong()

        /**
         * Collects records, sentences, entries and spans while the pack streams in.
         * Rows are deduplicated by (normalized source, target, speaker) exactly as
         * before, without keeping a Triple of Strings per row.
         */
        private class StoreBuilder {
            val ids = TextTableBuilder()
            val sources = TextTableBuilder()
            val targets = TextTableBuilder()
            val chapters = ValueTableBuilder()
            val kinds = ValueTableBuilder()
            val speakers = ValueTableBuilder()
            val normalized = TextTableBuilder()
            val recordChapter = IntArrayBuilder()
            val recordKind = IntArrayBuilder()
            val recordSpeaker = IntArrayBuilder()
            val recordSentenceFirst = IntArrayBuilder()
            val recordSentenceCount = IntArrayBuilder()
            val recordEntry = IntArrayBuilder()
            val sentenceSourceStart = IntArrayBuilder()
            val sentenceSourceEnd = IntArrayBuilder()
            val sentenceTargetStart = IntArrayBuilder()
            val sentenceTargetEnd = IntArrayBuilder()
            val entryRecord = IntArrayBuilder()
            val entryLength = IntArrayBuilder()
            val entryWordCount = IntArrayBuilder()
            val entrySentence = IntArrayBuilder()
            val spanRecord = IntArrayBuilder()
            val spanStart = IntArrayBuilder()
            val spanEnd = IntArrayBuilder()
            val spanLength = IntArrayBuilder()

            private var translationKeys = LongArray(1 shl 12)
            private var translationRecords = IntArray(1 shl 12) { -1 }
            private var translationCount = 0

            private fun translationHash(normalized: String, target: String, speaker: String?): Long {
                var hash = FNV_OFFSET
                fun add(value: String) {
                    for (character in value) hash = (hash xor character.code.toLong()) * FNV_PRIME
                    hash = (hash xor 0x10000L) * FNV_PRIME // separator outside the char range
                }
                add(normalized); add(target)
                if (speaker == null) hash = (hash xor 0x20000L) * FNV_PRIME else add(speaker)
                return finishHash(hash)
            }

            private fun sameTranslation(record: Int, normalized: String, target: String, speaker: String?) =
                this.normalized[recordEntry[record]] == normalized && targets[record] == target &&
                    recordSpeaker[record].let { if (it < 0) null else speakers.table[it] } == speaker

            /** Returns the new record, or -1 when the same translation is already indexed. */
            fun addRecord(id: String, chapter: String?, kind: String?, speaker: String?, source: String,
                target: String, normalized: String): Int {
                val hash = translationHash(normalized, target, speaker)
                var mask = translationKeys.size - 1
                var at = (hash and mask.toLong()).toInt()
                while (true) {
                    val record = translationRecords[at]
                    if (record < 0) break
                    if (translationKeys[at] == hash && sameTranslation(record, normalized, target, speaker)) return -1
                    at = (at + 1) and mask
                }
                val record = ids.add(id)
                sources.add(source)
                targets.add(target)
                recordChapter.add(chapters.ref(chapter))
                recordKind.add(kinds.ref(kind))
                recordSpeaker.add(speakers.ref(speaker))
                recordSentenceFirst.add(-1)
                recordSentenceCount.add(0)
                recordEntry.add(entryRecord.size)
                translationKeys[at] = hash
                translationRecords[at] = record
                if (++translationCount * 2 > translationKeys.size) {
                    val oldKeys = translationKeys
                    val oldRecords = translationRecords
                    translationKeys = LongArray(oldKeys.size * 2)
                    translationRecords = IntArray(oldKeys.size * 2) { -1 }
                    mask = translationKeys.size - 1
                    for (i in oldKeys.indices) {
                        if (oldRecords[i] < 0) continue
                        var slot = (oldKeys[i] and mask.toLong()).toInt()
                        while (translationRecords[slot] >= 0) slot = (slot + 1) and mask
                        translationKeys[slot] = oldKeys[i]
                        translationRecords[slot] = oldRecords[i]
                    }
                }
                return record
            }

            /** Normalized text has single spaces between word tokens and none at the ends. */
            fun addEntry(record: Int, normalizedText: String, sentence: Int) {
                entryRecord.add(record)
                normalized.add(normalizedText)
                entryLength.add(normalizedText.length)
                entryWordCount.add(if (normalizedText.isEmpty()) 0 else normalizedText.count { it == ' ' } + 1)
                entrySentence.add(sentence)
            }

            /** Stores the record's aligned sentence ranges; returns the first sentence's global index. */
            fun addSentences(record: Int, sourceRanges: IntArray, targetRanges: IntArray): Int {
                val first = sentenceSourceStart.size
                val count = sourceRanges.size / 2
                for (i in 0 until count) {
                    sentenceSourceStart.add(sourceRanges[2 * i]); sentenceSourceEnd.add(sourceRanges[2 * i + 1])
                    sentenceTargetStart.add(targetRanges[2 * i]); sentenceTargetEnd.add(targetRanges[2 * i + 1])
                }
                recordSentenceFirst[record] = first
                recordSentenceCount[record] = count
                return first
            }

            fun addSpan(record: Int, start: Int, end: Int, normalizedLength: Int) {
                spanRecord.add(record); spanStart.add(start); spanEnd.add(end); spanLength.add(normalizedLength)
            }

            fun build(progress: PackProgress? = null): Store {
                translationKeys = LongArray(0)
                translationRecords = IntArray(0)
                recordEntry.build()
                val normalizedTable = normalized.build()
                val (grams, words) = PostingTable.build(normalizedTable, progress)
                return Store(
                    ids.build(), sources.build(), targets.build(), chapters.table.build(), kinds.table.build(),
                    speakers.table.build(), normalizedTable, recordChapter.build(), recordKind.build(),
                    recordSpeaker.build(), recordSentenceFirst.build(), recordSentenceCount.build(),
                    sentenceSourceStart.build(), sentenceSourceEnd.build(), sentenceTargetStart.build(),
                    sentenceTargetEnd.build(), entryRecord.build(), entryLength.build(), entryWordCount.build(),
                    entrySentence.build(), spanRecord.build(), spanStart.build(), spanEnd.build(), spanLength.build(),
                    grams, words,
                )
            }
        }

        private data class MeaningTokens(val numbers: List<String>, val negated: Boolean)
        private val NUMBER = Regex("""\p{N}+""")
        private val NEGATIONS = setOf("no", "not", "never", "nothing", "nobody", "nowhere", "neither", "nor", "without", "aint",
            "dont", "doesnt", "didnt", "isnt", "arent", "wasnt", "werent", "wont", "wouldnt", "couldnt", "shouldnt",
            "cant", "cannot", "havent", "hasnt", "hadnt", "mustnt")
        private val NEGATION_STEMS = NEGATIONS.filter { it.endsWith("nt") }.map { it.dropLast(1) }.toSet()
        private val APOSTROPHIZED_NEGATION = Regex("""\b([\p{L}]{1,24})['‘’ʼ]t""")
        /**
         * Same result as splitting on ' ' and matching \p{N}+ (kept below as the
         * reference), without a regex or a String per word: it runs for every entry.
         */
        private fun meaningTokens(value: String): MeaningTokens {
            var numbers: ArrayList<String>? = null
            var runStart = -1
            var at = 0
            while (at < value.length) {
                val codePoint = value.codePointAtIndex(at)
                val size = charCountOf(codePoint)
                if (isNumberCodePoint(codePoint)) {
                    if (runStart < 0) runStart = at
                } else if (runStart >= 0) {
                    (numbers ?: ArrayList<String>(2).also { numbers = it }).add(value.substring(runStart, at))
                    runStart = -1
                }
                at += size
            }
            if (runStart >= 0) (numbers ?: ArrayList<String>(1).also { numbers = it }).add(value.substring(runStart))
            return MeaningTokens(numbers ?: emptyList(), hasNegation(value))
        }

        /** A word in [NEGATIONS], or a word followed by a lone "t" that together form one ("don t"). */
        private fun hasNegation(value: String): Boolean {
            var start = 0
            var previousStart = -1
            var previousEnd = -1
            while (start <= value.length) {
                var end = value.indexOf(' ', start)
                if (end < 0) end = value.length
                val length = end - start
                if (length in 2..MAX_NEGATION_LENGTH && value.substring(start, end) in NEGATIONS) return true
                if (length == 1 && value[start] == 't' && previousStart >= 0 &&
                    previousEnd - previousStart + 1 in 2..MAX_NEGATION_LENGTH &&
                    value.substring(previousStart, previousEnd) + "t" in NEGATIONS) return true
                previousStart = start
                previousEnd = end
                start = end + 1
            }
            return false
        }

        private val MAX_NEGATION_LENGTH = NEGATIONS.maxOf { it.length }

        @Suppress("unused") // Reference definition the scanner above must match.
        private fun referenceMeaningTokens(value: String): MeaningTokens {
            val words = value.split(' ')
            val negated = words.any { it in NEGATIONS } ||
                words.zipWithNext().any { (left, right) -> right == "t" && left + right in NEGATIONS }
            return MeaningTokens(NUMBER.findAll(value).map { it.value }.toList(), negated)
        }
        private fun embeddedOcrNumbersOnly(value: String): Boolean {
            val tokens = value.split(' ').filter { it.any(Char::isDigit) }
            return tokens.isNotEmpty() && tokens.all { it.count(Char::isLetter) >= 2 && it.all(Char::isLetterOrDigit) }
        }
        private fun hasOcrNegation(value: String): Boolean = value.split(' ').any { word ->
            word.length in 3..8 && word !in NEGATIONS &&
                (word.any(Char::isDigit) || "ri" in word || "rn" in word) &&
                NEGATIONS.any { negation -> ocrTextDistance(word, negation, 40) <= 40 }
        }
        private const val MIN_PARTIAL_QUERY_LENGTH = 24
        private const val MIN_PARTIAL_WORDS = 5
        private const val MIN_PARTIAL_SIMILARITY = 0.84
        private const val MIN_PARTIAL_TOKEN_COVERAGE = 0.75
        private const val MIN_PARTIAL_SCORE_GAP = 0.055
        private const val MIN_FUZZY_QUERY_LENGTH = 12
        private const val MIN_FUZZY_WORDS = 2
        private const val MIN_FULL_SIMILARITY = 0.86
        private const val MIN_FULL_TOKEN_COVERAGE = 0.70
        private const val MIN_FULL_SCORE_GAP = 0.075

        private fun minimumPartialSourceCoverage(queryLength: Int, wordCount: Int): Double = when {
            queryLength >= 56 && wordCount >= 9 -> 0.38
            queryLength >= 32 && wordCount >= 7 -> 0.48
            else -> 0.58
        }

        fun parse(
            gameId: String,
            sourceLanguage: String,
            targetLanguage: String,
            json: String,
            progress: PackProgress? = null,
        ): GameTranslationMemory = parse(gameId, sourceLanguage, targetLanguage, packJsonReader(json), progress)

        /**
         * Streams the pack: large (also gzip-expanded) JSON never exists as one
         * String or a JSONObject tree, only as the blocks kept for matching.
         */
        fun parse(
            gameId: String,
            sourceLanguage: String,
            targetLanguage: String,
            json: PackJsonReader,
            progress: PackProgress? = null,
        ): GameTranslationMemory {
            val sink = object : RowSink {
                var builder: StoreBuilder? = StoreBuilder()
                private var rows = 0
                override fun add(id: String, chapter: String?, kind: String?, speaker: String?, source: String,
                    target: String, normalized: String) {
                    if (progress != null && rows++ % PROGRESS_ROWS == 0) progress.at(PackProgress.Part.READ, json.readShare)
                    addRow(builder!!, id, chapter, kind, speaker, source, target, normalized)
                }
                override fun reset() { builder = StoreBuilder() }
            }
            val (entryCount, speakerTranslations, gameProfileJson) = readEntries(json, sourceLanguage, targetLanguage, sink)
            val store = sink.builder!!.build(progress)
            sink.builder = null // Let the build scratch go before the indexes are derived.
            return GameTranslationMemory(gameId, sourceLanguage, targetLanguage, entryCount, gameProfileJson,
                store, speakerTranslations, progress = progress)
        }

        /** Rows between two looks at a load's progress. */
        private const val PROGRESS_ROWS = 512

        /** Same rules as before: one translation indexed once, aligned sentences and spans added. */
        private fun addRow(builder: StoreBuilder, id: String, chapter: String?, kind: String?, speaker: String?,
            source: String, target: String, normalized: String) {
            if (normalized.isEmpty() || target.isBlank()) return
            // Localisation tables repeat identical text under different IDs.
            // Keep every file record, but index the same translation once.
            val record = builder.addRecord(id, chapter, kind, speaker, source, target, normalized)
            if (record < 0) return
            val sourceRanges = sentenceRanges(source)
            if (sourceRanges.size / 2 == 1) {
                builder.addEntry(record, normalized, WHOLE_SINGLE)
                return
            }
            builder.addEntry(record, normalized, WHOLE_PARENT)
            val targetRanges = sentenceRanges(target)
            if (sourceRanges.size < 4) return
            // A translation that joins or splits sentences ("Come. Raffaele. Sit." ->
            // "Gel, Raffaele. Otur.") is aligned by length, so each subtitle the game
            // shows of it can still be found (Mafia: The Old Country, 28 Nov log).
            val (sourceSentences, targetSentences) = if (sourceRanges.size == targetRanges.size) sourceRanges to targetRanges
                else alignSentenceGroups(sourceRanges, targetRanges)
                    ?: return addUnsplitParts(builder, record, source, sourceRanges)
            val sourceCount = sourceSentences.size / 2
            val first = builder.addSentences(record, sourceSentences, targetSentences)
            val normalizedSentences = Array(sourceCount) {
                normalize(source.substring(sourceSentences[2 * it], sourceSentences[2 * it + 1]))
            }
            for (sentenceIndex in 0 until sourceCount) {
                val normalizedSentence = normalizedSentences[sentenceIndex]
                if (normalizedSentence.isNotEmpty() &&
                    !isBlankRange(target, targetSentences[2 * sentenceIndex], targetSentences[2 * sentenceIndex + 1])) {
                    builder.addEntry(record, normalizedSentence, first + sentenceIndex)
                }
            }
            // Index only aligned, complete sentences. A visible prefix can
            // resolve without adding a later sentence such as "Ciao, Gaspare."
            for (start in 0 until sourceCount) {
                val last = min(sourceCount - 1, start + 5)
                var normalizedLength = normalizedSentences[start].length
                for (end in start + 1..last) {
                    val added = normalizedSentences[end].length
                    if (added > 0) normalizedLength += added + if (normalizedLength > 0) 1 else 0
                    if (start == 0 && end == sourceCount - 1) continue
                    builder.addSpan(record, start, end, normalizedLength)
                }
            }
        }

        /**
         * A row whose translation cannot be split by sentence (a full dialogue
         * transcript, with no say in which subtitle the game shows each part):
         * each run of its sentences of at least [MIN_UNSPLIT_WORDS] words is
         * indexed to show the whole row's translation. A run several rows share
         * with different translations is found in none; one the pack also has
         * on its own is found there ([ownLinesFirst]).
         */
        private fun addUnsplitParts(builder: StoreBuilder, record: Int, source: String, sourceRanges: IntArray) {
            val count = sourceRanges.size / 2
            if (count < 2 || count > MAX_UNSPLIT_SENTENCES) return
            val runs = ArrayList<Int>()
            for (start in 0 until count) for (end in start until count) {
                if (start == 0 && end == count - 1) continue
                runs += sourceRanges[2 * start]
                runs += sourceRanges[2 * end + 1]
            }
            val ranges = runs.toIntArray()
            val first = builder.addSentences(record, ranges, IntArray(ranges.size) { WHOLE_TARGET })
            for (run in 0 until ranges.size / 2) {
                val normalizedRun = normalize(source.substring(ranges[2 * run], ranges[2 * run + 1]))
                if (normalizedRun.isEmpty() || normalizedRun.count { it == ' ' } + 1 < MIN_UNSPLIT_WORDS) continue
                builder.addEntry(record, normalizedRun, first + run)
            }
        }

        /**
         * Source and target sentence ranges grouped to the same count when one side
         * has more sentences: neighbouring sentences of the longer side are joined
         * (at most [MAX_ALIGN_JOIN] into one) so that each group's length fits its
         * counterpart, as in length-based sentence alignment. Null when fewer than
         * two groups remain or a group's length is far from its counterpart's.
         */
        fun alignSentenceGroups(source: IntArray, target: IntArray): Pair<IntArray, IntArray>? {
            val sourceCount = source.size / 2
            val targetCount = target.size / 2
            val sourceLonger = sourceCount > targetCount
            val long = if (sourceLonger) source else target
            val short = if (sourceLonger) target else source
            val n = long.size / 2
            val k = short.size / 2
            if (k < 2 || n > k * MAX_ALIGN_JOIN) return null
            fun length(ranges: IntArray, index: Int) = (ranges[2 * index + 1] - ranges[2 * index]).toDouble()
            val scale = (0 until k).sumOf { length(short, it) } / (0 until n).sumOf { length(long, it) }
            fun cost(from: Int, to: Int, shortIndex: Int): Double {
                var joined = 0.0
                for (i in from until to) joined += length(long, i) + if (i > from) 1 else 0
                return abs(ln((joined * scale + ALIGN_SMOOTHING) / (length(short, shortIndex) + ALIGN_SMOOTHING)))
            }
            // best[i][j]: the cheapest grouping of the first i long-side sentences into j groups.
            val best = Array(n + 1) { DoubleArray(k + 1) { Double.POSITIVE_INFINITY } }
            val worst = Array(n + 1) { DoubleArray(k + 1) { Double.POSITIVE_INFINITY } }
            val from = Array(n + 1) { IntArray(k + 1) { -1 } }
            best[0][0] = 0.0
            worst[0][0] = 0.0
            for (j in 1..k) for (i in j..n) for (size in 1..min(MAX_ALIGN_JOIN, i)) {
                val previous = best[i - size][j - 1]
                if (previous.isInfinite()) continue
                val step = cost(i - size, i, j - 1)
                if (previous + step < best[i][j]) {
                    best[i][j] = previous + step
                    worst[i][j] = max(worst[i - size][j - 1], step)
                    from[i][j] = i - size
                }
            }
            if (best[n][k].isInfinite() || worst[n][k] > MAX_ALIGN_COST) return null
            val grouped = IntArray(2 * k)
            var i = n
            for (j in k downTo 1) {
                val start = from[i][j]
                grouped[2 * (j - 1)] = long[2 * start]
                grouped[2 * (j - 1) + 1] = long[2 * (i - 1) + 1]
                i = start
            }
            return if (sourceLonger) grouped to target else source to grouped
        }

        private fun isBlankRange(value: String, start: Int, end: Int): Boolean {
            for (i in start until end) if (!value[i].isWhitespace()) return false
            return true
        }

        private fun <K> freezePostings(builders: MutableMap<K, IntPostings>): Map<K, IntArray> {
            val result = HashMap<K, IntArray>(builders.size)
            val iterator = builders.entries.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                result[item.key] = item.value.freeze()
                iterator.remove()
            }
            return result
        }

        /** Index lists per length, ascending; counted first so no index is boxed. */
        private fun lengthPostings(size: Int, length: (Int) -> Int): Map<Int, IntArray> {
            var longest = -1
            for (index in 0 until size) longest = max(longest, length(index))
            if (longest < 0) return emptyMap()
            val counts = IntArray(longest + 1)
            for (index in 0 until size) counts[length(index)]++
            val lists = arrayOfNulls<IntArray>(longest + 1)
            for (value in counts.indices) if (counts[value] > 0) lists[value] = IntArray(counts[value])
            val filled = IntArray(longest + 1)
            for (index in 0 until size) {
                val value = length(index)
                lists[value]!![filled[value]++] = index
            }
            val result = HashMap<Int, IntArray>()
            for (value in lists.indices) lists[value]?.let { result[value] = it }
            return result
        }

        /** A JSON value that is not a string, kept as org.json's optString showed it. */
        private class OtherValue(val text: String)
        private object Missing

        /** Only the fields the format uses; validated after the whole object is read. */
        private class RawEntry {
            val values = arrayOfNulls<Any?>(ENTRY_FIELDS.size).also { it.fill(Missing) }
            fun has(field: String) = values[ENTRY_FIELDS.indexOf(field)] !== Missing
            fun value(field: String) = values[ENTRY_FIELDS.indexOf(field)].takeUnless { it === Missing }
            fun requiredText(field: String): String = (value(field) as? String)?.takeIf(String::isNotBlank)
                ?: throw IllegalArgumentException("Oyun JSON: $field dolu metin olmalı.")
            fun optionalString(field: String): String? = when (val value = value(field)) {
                null -> null
                is OtherValue -> value.text.takeIf(String::isNotBlank)
                else -> (value as String).takeIf(String::isNotBlank)
            }
        }
        private val ENTRY_FIELDS = arrayOf("id", "english", "turkish", "sourceText", "targetText", "speaker", "chapter", "kind")

        private fun PackJsonReader.anyValue(): Any? = when (peek()) {
            PackJsonToken.STRING -> nextString()
            PackJsonToken.NULL -> { nextNull(); null }
            PackJsonToken.NUMBER -> OtherValue(nextString())
            PackJsonToken.BOOLEAN -> OtherValue(nextBoolean().toString())
            else -> OtherValue(nextValueJson())
        }

        /** A gameProfile object, kept as the JSON text Gson's JsonObject printed. */
        private class ProfileJson(val text: String)

        private interface RowSink {
            fun add(id: String, chapter: String?, kind: String?, speaker: String?, source: String, target: String,
                normalized: String)
            /** A repeated "entries" key replaces the earlier list, as it always did. */
            fun reset()
        }

        /** Duplicate-ID detection without one String object per row: IDs live in a UTF-8 block. */
        private class IdSet {
            private val texts = TextTableBuilder()
            private var keys = LongArray(1 shl 12)
            private var slots = IntArray(1 shl 12) { -1 }
            private var count = 0

            private fun hash(value: String): Long {
                var hash = FNV_OFFSET
                for (character in value) hash = (hash xor character.code.toLong()) * FNV_PRIME
                hash = hash xor (hash ushr 33)
                hash *= MIX_1
                return hash xor (hash ushr 33)
            }

            fun add(id: String): Boolean {
                val hash = hash(id)
                var mask = keys.size - 1
                var at = (hash and mask.toLong()).toInt()
                while (slots[at] >= 0) {
                    if (keys[at] == hash && texts[slots[at]] == id) return false
                    at = (at + 1) and mask
                }
                keys[at] = hash
                slots[at] = texts.add(id)
                if (++count * 2 > keys.size) {
                    val oldKeys = keys
                    val oldSlots = slots
                    keys = LongArray(oldKeys.size * 2)
                    slots = IntArray(oldKeys.size * 2) { -1 }
                    mask = keys.size - 1
                    for (i in oldKeys.indices) {
                        if (oldSlots[i] < 0) continue
                        var slot = (oldKeys[i] and mask.toLong()).toInt()
                        while (slots[slot] >= 0) slot = (slot + 1) and mask
                        keys[slot] = oldKeys[i]
                        slots[slot] = oldSlots[i]
                    }
                }
                return true
            }
        }

        /** Per-entry checks shared by the streaming and buffered paths; same order and messages. */
        private class EntryChecks(private val schemaVersion: Int, private val sink: RowSink) {
            private val ids = IdSet()
            // Speakers in first-seen order: putIfAbsent later then matches the earlier per-entry loop.
            val speakers = LinkedHashSet<String>()
            var count = 0
                private set

            fun accept(value: RawEntry) {
                val index = count++
                val id = value.requiredText("id")
                if (!ids.add(id)) {
                    throw IllegalArgumentException("JSON entries[$index]: yinelenen ID $id.")
                }
                require(if (schemaVersion == 2) !value.has("english") && !value.has("turkish") else !value.has("sourceText") && !value.has("targetText")) { "Oyun JSON biçimleri karıştırılamaz." }
                val entrySource = withoutPackMarkup(value.requiredText(if (schemaVersion == 2) "sourceText" else "english"), source = true)
                val entryTarget = withoutPackMarkup(value.requiredText(if (schemaVersion == 2) "targetText" else "turkish"))
                require(!value.has("speaker") || value.value("speaker") == null || value.value("speaker") is String) {
                    "JSON entries[$index]: speaker metin olmalı."
                }
                val speaker = value.optionalString("speaker")
                speaker?.let(speakers::add)
                sink.add(id, value.optionalString("chapter"), value.optionalString("kind"), speaker,
                    entrySource, entryTarget, normalize(entrySource))
            }
        }

        /** Rows checked while reading; the first failure is raised where the buffered loop would raise it. */
        private class StreamedEntries(
            val checks: EntryChecks,
            val failure: IllegalArgumentException?,
            val version: Int,
            val rows: Int,
        )

        private fun readRawEntry(reader: PackJsonReader): RawEntry {
            val raw = RawEntry()
            reader.beginObject()
            while (reader.hasNext()) {
                val field = ENTRY_FIELDS.indexOf(reader.nextName())
                if (field < 0) reader.skipValue() else raw.values[field] = reader.anyValue()
            }
            reader.endObject()
            return raw
        }

        private fun schemaVersionOf(version: Any?): Int = when (val value = if (version === Missing) null else version) {
            null -> if (version === Missing) 1 else 0
            is OtherValue -> value.text.toIntOrNull()?.takeIf { value.text == it.toString() } ?: 0
            else -> 0
        }

        private fun readEntries(
            reader: PackJsonReader,
            sourceLanguage: String,
            targetLanguage: String,
            sink: RowSink,
        ): Triple<Int, Map<String, String>, String?> {
            var version: Any? = Missing
            var game: Any? = Missing
            var source: Any? = Missing
            var target: Any? = Missing
            var entries: ArrayList<RawEntry>? = null
            var streamed: StreamedEntries? = null
            var entriesSeen = false
            var speakers: List<Pair<String, Any?>>? = null
            var speakersSeen = false
            var profile: Any? = Missing

            /**
             * Rows can be checked and stored while they stream in only when a valid
             * header already precedes them (as in every published pack). Otherwise they
             * are buffered and checked afterwards, exactly as before.
             */
            fun streamingVersion(): Int? {
                if (version === Missing || game === Missing || source === Missing || target === Missing) return null
                val schemaVersion = schemaVersionOf(version)
                if (schemaVersion != 1 && schemaVersion != 2) return null
                if (schemaVersion == 1 && !(sourceLanguage == "en" && targetLanguage == "tr")) return null
                if ((game as? String)?.isNotBlank() != true) return null
                if (source != sourceLanguage || target != targetLanguage) return null
                return schemaVersion
            }

            try {
                require(reader.peek() == PackJsonToken.BEGIN_OBJECT) { "Oyun JSON kökü bir nesne olmalı." }
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "schemaVersion" -> version = reader.anyValue()
                        "game" -> game = reader.anyValue()
                        "source" -> source = reader.anyValue()
                        "target" -> target = reader.anyValue()
                        "entries" -> {
                            entriesSeen = true
                            entries = null
                            streamed = null
                            sink.reset()
                            if (reader.peek() != PackJsonToken.BEGIN_ARRAY) { reader.skipValue(); continue }
                            val streamVersion = streamingVersion()
                            reader.beginArray()
                            if (streamVersion != null) {
                                val checks = EntryChecks(streamVersion, sink)
                                var failure: IllegalArgumentException? = null
                                var position = 0
                                while (reader.hasNext()) {
                                    require(reader.peek() == PackJsonToken.BEGIN_OBJECT) { "JSON entries[$position]: nesne olmalı." }
                                    val raw = readRawEntry(reader)
                                    position++
                                    if (failure == null) {
                                        try { checks.accept(raw) } catch (error: IllegalArgumentException) { failure = error }
                                    }
                                }
                                streamed = StreamedEntries(checks, failure, streamVersion, position)
                            } else {
                                val list = ArrayList<RawEntry>()
                                while (reader.hasNext()) {
                                    require(reader.peek() == PackJsonToken.BEGIN_OBJECT) { "JSON entries[${list.size}]: nesne olmalı." }
                                    list.add(readRawEntry(reader))
                                }
                                entries = list
                            }
                            reader.endArray()
                        }
                        "speakers" -> {
                            speakersSeen = true
                            speakers = null
                            if (reader.peek() != PackJsonToken.BEGIN_OBJECT) { reader.skipValue(); continue }
                            val names = ArrayList<Pair<String, Any?>>()
                            reader.beginObject()
                            while (reader.hasNext()) names.add(reader.nextName() to reader.anyValue())
                            reader.endObject()
                            speakers = names
                        }
                        "gameProfile" -> profile = when (reader.peek()) {
                            PackJsonToken.NULL -> { reader.nextNull(); null }
                            PackJsonToken.BEGIN_OBJECT -> ProfileJson(reader.nextValueJson())
                            else -> { reader.skipValue(); OtherValue("") }
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            } catch (error: Exception) {
                // Malformed, cut-off or wrongly nested JSON; the platform names its reader's errors.
                throw packJsonFailure(error) ?: error
            }

            // Same checks, order and messages as the earlier JSONObject reader.
            val schemaVersion = schemaVersionOf(version)
            require(schemaVersion == 1 || schemaVersion == 2) { "Oyun JSON schemaVersion geçersiz." }
            require(schemaVersion == 2 || sourceLanguage == "en" && targetLanguage == "tr") { "english/turkish biçimi yalnızca İngilizce → Türkçe içindir." }
            require((game as? String)?.isNotBlank() == true) { "Oyun JSON: game dolu metin olmalı." }
            require(source == sourceLanguage && target == targetLanguage) { "Oyun JSON dil bilgileri geçersiz." }
            if (!entriesSeen) throw IllegalArgumentException("Oyun JSON: entries listesi bulunamadı.")
            val stream = streamed
            val values = entries
            if (stream == null && values == null) throw IllegalArgumentException("Oyun JSON: entries bir liste olmalı.")
            require(profile === Missing || profile == null || profile is ProfileJson) {
                "Oyun JSON: gameProfile nesne olmalı."
            }
            val checks = if (stream != null) {
                require(stream.rows > 0) { "Oyun JSON entries listesi boş." }
                // A schemaVersion key repeated after the rows would change how they read.
                require(stream.version == schemaVersion) { "Oyun JSON schemaVersion geçersiz." }
                stream.failure?.let { throw it }
                stream.checks
            } else {
                require(values!!.isNotEmpty()) { "Oyun JSON entries listesi boş." }
                EntryChecks(schemaVersion, sink).also { checks ->
                    for (index in values.indices) {
                        checks.accept(values[index])
                        values[index] = EMPTY_ENTRY // Release the raw texts as they move into the blocks.
                    }
                }
            }
            val speakerTranslations = LinkedHashMap<String, String>()
            if (speakersSeen) {
                val names = speakers ?: throw IllegalArgumentException("Oyun JSON: speakers nesne olmalı.")
                for ((name, translated) in names) {
                    require((translated as? String)?.isNotBlank() == true) { "Oyun JSON: $name dolu metin olmalı." }
                    val key = normalize(name)
                    require(name.isNotBlank()) { "Oyun JSON: konuşmacı adı boş olamaz." }
                    // "???" (somebody not known yet: Final Fantasy VII, Resident Evil Requiem) has no letter to look up
                    // by; it must not refuse the whole pack. Its lines carry the name themselves.
                    if (key.isNotEmpty()) speakerTranslations[key] = translated as String
                }
            }
            for (speaker in checks.speakers) {
                // java.util.Map.putIfAbsent: stores when the key is missing (no value here is null).
                val key = normalize(speaker)
                if (key.isNotEmpty() && speakerTranslations[key] == null) speakerTranslations[key] = speaker
            }
            return Triple(stream?.rows ?: values!!.size, speakerTranslations,
                (profile as? ProfileJson)?.text)
        }
        private val EMPTY_ENTRY = RawEntry()

        private fun isApostrophe(character: Char) =
            character == '\'' || character == '\u2018' || character == '\u2019' || character == '\u02bc'

        /** [APOSTROPHIZED_NEGATION] needs an apostrophe directly followed by "t"; without one it changes nothing. */
        private fun mayHaveApostrophizedNegation(value: String): Boolean {
            for (i in 0 until value.length - 1) if (value[i + 1] == 't' && isApostrophe(value[i])) return true
            return false
        }

        private fun normalize(value: String): String {
            if (value.isEmpty()) return ""
            val lower = value.lowercase()
            val raw = if (lower.any { it.code > 127 })
                normalizeNfd(lower).filter { it.category != CharCategory.NON_SPACING_MARK }
                else lower
            val lowered = if (!mayHaveApostrophizedNegation(raw)) raw else APOSTROPHIZED_NEGATION.replace(raw) { match ->
                val stem = match.groupValues[1]
                val suffix = if (stem in NEGATION_STEMS) stem else NEGATION_STEMS
                    .filter { stem.endsWith(it) }.maxByOrNull { it.length }
                val corrected = suffix ?: NEGATION_STEMS
                    .filter { kotlin.math.abs(it.length - stem.length) <= 1 && editDistance(stem, it, 1) <= 1 }
                    .singleOrNull() ?: stem
                val prefix = if (suffix != null && suffix.length < stem.length) stem.dropLast(suffix.length) + " " else ""
                val end = match.range.last + 1
                // "don'thave" is an OCR join, while the apostrophe still proves negation.
                prefix + corrected + "t" + if (end < raw.length && raw[end].isLetter()) " " else ""
            }
            val result = StringBuilder(lowered.length)
            var pendingSpace = false
            for (character in lowered) {
                if (isApostrophe(character) || character == '\u00ad') continue
                if (character.isLetterOrDigit()) {
                    if (pendingSpace && result.isNotEmpty()) result.append(' ')
                    result.append(character)
                    pendingSpace = false
                } else {
                    pendingSpace = true
                }
            }
            return result.toString().trim()
        }

        /**
         * Character ranges [start, end) of the trimmed, non-blank sentences, as pairs.
         * Identical to splitting with substring(...).trim() and dropping blank pieces.
         */
        private fun sentenceRanges(value: String): IntArray {
            val ranges = IntArrayBuilder(8)
            fun add(from: Int, to: Int) {
                var start = from
                var end = to
                while (start < end && value[start].isWhitespace()) start++
                while (end > start && value[end - 1].isWhitespace()) end--
                if (start < end) { ranges.add(start); ranges.add(end) }
            }
            var start = 0
            // A boundary needs one of these characters; most UI strings have none.
            if (value.any { it in SENTENCE_ENDINGS }) {
                for (boundary in SENTENCE_BOUNDARY.findAll(value)) {
                    val end = boundary.range.last + 1
                    add(start, end)
                    start = end
                }
            }
            add(start, value.length)
            return ranges.build()
        }

        private fun substringEditDistance(query: String, source: String): Int {
            var previous = IntArray(source.length + 1)
            var current = IntArray(source.length + 1)
            for (i in query.indices) {
                current[0] = i + 1
                for (j in source.indices) {
                    current[j + 1] = min(
                        min(current[j] + 1, previous[j + 1] + 1),
                        previous[j] + if (query[i] == source[j]) 0 else 1,
                    )
                }
                val swap = previous
                previous = current
                current = swap
            }
            return previous.minOrNull() ?: query.length
        }

        private fun isSafeExactQuery(query: String): Boolean {
            if (query.isEmpty()) return false
            val words = query.split(' ').filter(String::isNotBlank)
            return (query.length >= 8 && words.size >= 2) ||
                (query.length >= 10 && words.size == 1)
        }

        private fun trigrams(value: String): Set<String> {
            if (value.length < 3) return emptySet()
            return (0..value.length - 3).mapTo(HashSet()) { value.substring(it, it + 3) }
        }

        private fun tokenCoverage(queryWords: List<String>, candidateWords: List<String>): Double {
            if (queryWords.isEmpty()) return 0.0
            val exactWords = candidateWords.toHashSet()
            val matched = queryWords.count { queryWord ->
                queryWord in exactWords || candidateWords.indices.any { start ->
                    var joined = ""
                    val last = min(candidateWords.lastIndex, start + 2)
                    (start..last).any { end ->
                        joined += candidateWords[end]
                        wordsAreSimilar(queryWord, joined)
                    }
                }
            }
            return matched.toDouble() / queryWords.size
        }

        private fun wordsAreSimilar(left: String, right: String): Boolean {
            if (left == right) return true
            if (left.length >= 3 && right.length >= 3 && kotlin.math.abs(left.length - right.length) <= 2 &&
                ocrTextDistance(left, right, if (max(left.length, right.length) <= 6) 100 else 200) <=
                    if (max(left.length, right.length) <= 6) 100 else 200) return true
            if (left.length == 2 && right.length == 2 && left[1] == right[1] &&
                ((left[0] == 'i' && right[0] == 'l') || (left[0] == 'l' && right[0] == 'i'))) {
                return true
            }
            if (left.length < 3 || right.length < 3) {
                val shorter = if (left.length <= right.length) left else right
                val longer = if (left.length > right.length) left else right
                return longer.length <= 3 && longer.length - shorter.length == 1 &&
                    longer.contains(shorter)
            }
            val maxDistance = if (max(left.length, right.length) <= 6) 1 else 2
            return kotlin.math.abs(left.length - right.length) <= maxDistance &&
                editDistance(left, right, maxDistance) <= maxDistance ||
                (left.length >= 4 && right.contains(left)) ||
                (right.length >= 4 && left.contains(right))
        }

        private const val MAX_OCR_SPLIT_WORDS = 2
        /** Rows the fingerprint prefilter hands to the exact comparison. */
        private const val PREFILTER_ROWS = 96
        /** Shorter reads keep the three-letter piece count. */
        private const val MIN_PREFILTER_QUERY = 32
        /** Small packs build fingerprints at once; large ones on their own thread. */
        private const val SYNC_PREFILTER_RECORDS = 20_000
        private const val MAX_QUICK_SENTENCES = 8
        private const val MIN_VARIANT_LETTERS = 6
        private const val MAX_VARIANT_LETTERS = 48
        private const val MIN_INSERT_LETTERS = 10
        private const val OCR_VARIANT_SCORE = 0.99
        private val QUICK_SENTENCE_BREAK = Regex("""(?<=[.!?…]["'’”)]?)\s+(?=["'“‘(]?[\p{Lu}\p{N}])""")

        /** Whole sentences of [text]; a break needs a capital (or a digit) after it. */
        private fun quickSentences(text: String): List<String> =
            QUICK_SENTENCE_BREAK.split(text.trim()).map(String::trim).filter { it.any(Char::isLetterOrDigit) }

        /**
         * Letter groups OCR reads for one another in game fonts: what was read,
         * and what it may have been. A plain letter never becomes any other
         * letter ("honey" must not turn into "money").
         */
        private val OCR_CONFUSIONS = listOf(
            "rn" to "m", "m" to "rn", "cl" to "d", "vv" to "w", "ri" to "n", "li" to "h", "ii" to "u",
            "l" to "i", "i" to "l", "1" to "l", "1" to "i", "0" to "o", "5" to "s", "8" to "b", "j" to "i",
            "c" to "e", "e" to "c", "u" to "v", "v" to "u", "f" to "t", "t" to "f", "h" to "b", "b" to "h",
        )

        /**
         * [query] (normalized) with one OCR misreading undone: a confused letter
         * group replaced, one stray character dropped, and with [insertLetters]
         * one lost letter put back.
         */
        private fun ocrVariants(query: String, words: List<IntRange>, insertLetters: Boolean): Set<String> {
            val variants = LinkedHashSet<String>()
            fun add(value: String) {
                if (value.isNotEmpty() && !value.startsWith(' ') && !value.endsWith(' ') && "  " !in value) variants.add(value)
            }
            for (word in words) {
                for (index in word) {
                    for ((read, real) in OCR_CONFUSIONS) {
                        if (index + read.length <= word.last + 1 && query.startsWith(read, index))
                            add(query.substring(0, index) + real + query.substring(index + read.length))
                    }
                    add(query.removeRange(index, index + 1))
                }
                if (insertLetters) for (index in word.first..word.last + 1) for (letter in 'a'..'z') {
                    add(query.substring(0, index) + letter + query.substring(index))
                }
            }
            variants.remove(query)
            return variants
        }
        private const val INLINE_LABEL_BYTES = 48
        private const val CONTEXT_EXACT = "context_exact"
        /** The most words of a label [labelOr] looks up. */
        private const val MAX_LABEL_WORDS = 3
        private const val MAX_CUT_LABEL_WORDS = 7
        private const val MAX_CUT_LABEL_ROWS = 4000
        private const val COMMON_EXACT = "common_exact"
        private const val COMMON_EXACT_SCORE = 0.99
        /** Picked among several translations: not cached, a later scene may pick another. */
        private val UNSETTLED_EXACT = setOf(CONTEXT_EXACT, COMMON_EXACT)
        private fun endMarks(text: String): String {
            val trimmed = text.trimEnd()
            var start = trimmed.length
            while (start > 0 && !trimmed[start - 1].isLetterOrDigit()) start--
            return marksOf(trimmed.substring(start))
        }
        private fun marks(text: String) = marksOf(text)
        private fun marksOf(text: String) = text.replace("…", "...")
            .filter { !it.isLetterOrDigit() && !it.isWhitespace() && it !in "'’\"“”" }
        private const val MIN_CONTEXT_QUERY = 12
        private const val MIN_CONTEXT_WORDS = 3
        private const val MAX_CONTEXT_RECORDS = 64
        private const val RECENT_RECORDS = 8
        private const val MAX_SCRAP_LETTERS = 3
        /** A colonless speaker label: a name of up to three words. */
        private const val MAX_COLONLESS_NAME_WORDS = 3
        private const val SENTENCE_END = ".!?…"
        /** The space after a sentence's end (and a closing quote), where another speaker's turn may start. */
        private val SENTENCE_GAP = Regex("""(?<=[.!?…]["'’”)]?)\s+(?=\p{Lu})""")
        /** A lone stroke before a verb only "I" takes here ("how | do", "|'m"). See [withPronoun]. */
        private val PRONOUN_STROKE = Regex(
            """(?<!\S)\|(?=['’](?:m|ll|ve|d)\b|\s+(?:am|do|don['’]t|did|didn['’]t|was|have|had|can|can['’]t|will|won['’]t|know|think|got|need|want|guess|mean|just)\b)""")
        // A mark or two read before the name ("|Lucia:", 25 Nov log) is the edge of the subtitle box.
        private val SPEAKER_PREFIX = Regex("""^\s*(?:[^\p{L}\p{N}\s]{1,2}\s*)?([\p{L}\p{N}][\p{L}\p{N} .’'&-]{0,23}):\s*""")
        private val NUMBERED_SPEAKER = Regex("""(.*\p{L}) \d{1,2}""")
        private const val MAX_ALIGN_JOIN = 3
        /** Target start of an unsplit part: the whole row's translation. */
        private const val WHOLE_TARGET = -1
        private const val MIN_UNSPLIT_WORDS = 3
        private const val MAX_UNSPLIT_SENTENCES = 6
        /** A group may be at most about 1.8 times longer or shorter than its counterpart. */
        private val MAX_ALIGN_COST = ln(1.8)
        private const val ALIGN_SMOOTHING = 4.0
        private val SENTENCE_BOUNDARY = Regex("""[.!?…؟。！？]+["'’”)]*(?:\s+|$)""")
        private const val SENTENCE_ENDINGS = ".!?…؟。！？"

        /** `internal` for GameTranslationMemoryTest (was `private`; calls are unchanged). */
        internal fun editDistance(left: String, right: String, limit: Int = max(left.length, right.length)): Int {
            if (left == right) return 0
            if (left.isEmpty()) return right.length
            if (right.isEmpty()) return left.length
            if (kotlin.math.abs(left.length - right.length) > limit) return limit + 1
            var start = 0
            val shortest = min(left.length, right.length)
            while (start < shortest && left[start] == right[start]) start++
            var leftEnd = left.length
            var rightEnd = right.length
            while (leftEnd > start && rightEnd > start && left[leftEnd - 1] == right[rightEnd - 1]) {
                leftEnd--; rightEnd--
            }
            val leftLength = leftEnd - start
            val rightLength = rightEnd - start
            if (leftLength == 0) return rightLength
            if (rightLength == 0) return leftLength
            var previous = IntArray(rightLength + 1) { it }
            var current = IntArray(rightLength + 1)
            for (i in 0 until leftLength) {
                current[0] = i + 1
                var rowMinimum = current[0]
                for (j in 0 until rightLength) {
                    current[j + 1] = min(
                        min(current[j] + 1, previous[j + 1] + 1),
                        previous[j] + if (left[start + i] == right[start + j]) 0 else 1,
                    )
                    rowMinimum = min(rowMinimum, current[j + 1])
                }
                if (rowMinimum > limit) return limit + 1
                val swap = previous
                previous = current
                current = swap
            }
            return previous[rightLength]
        }

        private fun splitCompleteSentences(value: String): Pair<List<String>, String> {
            val sentences = ArrayList<String>()
            var start = 0
            for (boundary in SENTENCE_BOUNDARY.findAll(value)) {
                val end = boundary.range.last + 1
                value.substring(start, end).trim().takeIf(String::isNotBlank)?.let(sentences::add)
                start = end
            }
            val trailing = value.substring(start).trim()
            return sentences to trailing
        }

    }
}
