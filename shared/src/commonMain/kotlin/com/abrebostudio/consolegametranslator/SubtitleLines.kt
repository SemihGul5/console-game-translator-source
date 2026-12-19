package com.abrebostudio.consolegametranslator

// SubtitleOcrController's subtitle line decisions, moved unchanged (3d-2, piece 8): which read is accepted, when a
// line is gone, OCR noise against a new line, and when a translation is asked for.

/**
 * What the line decisions ask of the platform layer (on Android SubtitleOcrController itself): the areas' settings and
 * line states, the selected engine and its caches, and the engines themselves (translation stays on the platform).
 */
interface SubtitleLineHost : CoverHost {
    val regionStates: MutableList<RegionState>
    val regions: List<FloatArray>
    val regionSettings: List<OcrRegionSettings>
    val sampleIntervalMillis: Long
    val translationEngine: String
    val sourceLanguageCode: String
    val translationModelReady: Boolean
    /** Live translations by line key (Android: an access-ordered LinkedHashMap). */
    val translationCache: MutableMap<String, String>
    /** Per area: the line key a live translation was last asked for. */
    val latestMarianKeyByRegion: MutableMap<Int, String>
    val cloudRetry: CloudTranslationRetryPolicy
    fun liveTranslationSupported(): Boolean
    /** The selected cloud engine's stored translation of [key], if loaded. */
    fun cloudCachedTranslation(key: String): String?
    /** Forgets the area's queued cloud request. */
    fun dropPendingCloudRequest(index: Int)
    fun existingPartialHold(index: Int): PartialReadHold?
    fun existingCoverTracker(index: Int): SubtitleCoverTracker?
    fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String)
    fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String)
    fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String)
    fun translate(index: Int, state: RegionState, key: String, sourceText: String)
    fun ensureTranslationModel()
}

/** One area's current line: what is shown, being translated, and the reads that confirm it. */
data class RegionState(
    var sourceText: String? = null,
    var sourceKey: String? = null,
    var sourceConfidence: Float = 0f,
    var lastConfirmedLiveAt: Long = 0L,
    val variantGate: OcrVariantGate = OcrVariantGate(),
    val deepLOcrPolicy: DeepLOcrPolicy = DeepLOcrPolicy(),
    val localOcrPolicy: DeepLOcrPolicy = DeepLOcrPolicy(),
    var translatingKey: String? = null,
    // Retain an unavailable/failed attempt for this reading so OCR frames do not retry it.
    var fallbackPendingKey: String? = null,
    var fallbackVisibleKey: String? = null,
    var memoryMatchedKey: String? = null,
    var visibleSince: Long? = null,
    var emptySince: Long? = null,
    var clearSent: Boolean = false,
)

fun SubtitleLineHost.onRecognized(
    index: Int,
    text: String,
    confidence: Float,
    memoryMatch: GameTranslationMatch? = null,
) {
    while (regionStates.size <= index) regionStates.add(RegionState())
    val state = regionStates[index]
    val now = elapsedRealtime()
    // A HUD area read only in part ("SURFACE" of "DIVE  SURFACE") keeps the
    // whole prompt's translation instead of flipping to the part's.
    val hudArea = regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
    if (hudArea && text.any(Char::isLetter) && state.visibleSince != null &&
        existingPartialHold(index)?.holds(text, now) == true) {
        state.visibleSince = now
        state.emptySince = null
        return
    }
    // A known JSON line is authoritative even if the dialogue filter would
    // reject its position/line count or report zero accepted confidence.
    if (memoryMatch != null) {
        state.deepLOcrPolicy.clear()
        state.localOcrPolicy.clear()
        val matchKey = "${memoryMatch.gameId}:${memoryMatch.entryId}:" +
            canonicalTranslationKey(memoryMatch.source) + ":" + memoryMatch.speaker.orEmpty()
        val sameMatch = state.memoryMatchedKey == matchKey
        latestMarianKeyByRegion.remove(index)
        clearPendingVariant(state)
        state.sourceText = text
        state.sourceKey = matchKey
        state.sourceConfidence = confidence
        state.translatingKey = null
        state.memoryMatchedKey = matchKey
        state.fallbackPendingKey = null
        state.fallbackVisibleKey = null
        state.visibleSince = now
        state.emptySince = null
        state.clearSent = false
        if (!sameMatch) {
            sendEvent(mapOf("type" to "ocrDebug", "text" to text, "regionIndex" to index, "confidence" to confidence))
            emitSubtitleText(index, text, memoryMatch.target, "game_memory", "none", memoryMatch)
        }
        return
    }
    // Punctuation-only detections (for example a subtitle separator ':')
    // behave like an empty OCR result and never reach translation. Clocks
    // and numbers (a video player's "02:59 04:59") take this path for every
    // engine, even with dialogue filtering off, before cache lookup or
    // translation scheduling. JSON already returned above.
    if (text.isEmpty() || text.none { it.isLetterOrDigit() } || isNonLinguisticOcr(text)) {
        state.deepLOcrPolicy.discardPending()
        state.localOcrPolicy.discardPending()
        expireVisibleSubtitleIfNeeded(state, index, now)
        clearPendingVariant(state)
        if (state.sourceText != null) {
            val emptyStart = state.emptySince ?: now.also { state.emptySince = it }
            if (!state.clearSent && now - emptyStart >= (regionSettings.getOrNull(index)?.holdMillis ?: 2500L)) {
                // A single empty OCR frame is often a transient recognition
                // miss. Keep the in-flight translation valid for the whole
                // subtitle hold interval; cancel it only once we actually
                // clear the held subtitle.
                latestMarianKeyByRegion.remove(index)
                state.clearSent = true
                state.sourceText = null
                state.sourceKey = null
                state.fallbackPendingKey = null
                state.fallbackVisibleKey = null
                state.deepLOcrPolicy.clear()
                state.localOcrPolicy.clear()
                state.sourceConfidence = 0f
                clearPendingVariant(state)
                state.translatingKey = null
                state.memoryMatchedKey = null
                state.visibleSince = null
                existingCoverTracker(index)?.setLiveText(null)
                existingPartialHold(index)?.shown(null)
                sendEvent(mapOf("type" to "subtitleCleared", "regionIndex" to index))
            }
        } else if (state.sourceKey != null) {
            latestMarianKeyByRegion.remove(index)
            // The expired text has now left the OCR area, so it may be
            // displayed again if it appears later.
            state.sourceKey = null
            state.fallbackPendingKey = null
            state.fallbackVisibleKey = null
            state.deepLOcrPolicy.clear()
            state.localOcrPolicy.clear()
            state.sourceConfidence = 0f
            clearPendingVariant(state)
            state.translatingKey = null
            state.memoryMatchedKey = null
        }
        return
    }

    state.emptySince = null
    state.clearSent = false
    if (confidence < MIN_CONFIDENT_OCR_THRESHOLD) {
        state.deepLOcrPolicy.discardPending()
        state.localOcrPolicy.discardPending()
        expireVisibleSubtitleIfNeeded(state, index, now)
        clearPendingVariant(state)
        return
    }
    if (!liveTranslationSupported()) {
        expireVisibleSubtitleIfNeeded(state, index, now)
        return
    }
    val deepLRead = if (isCloudEngine()) {
        state.deepLOcrPolicy.observeCloud(text, confidence, sourceLanguageCode,
            regionSettings.getOrNull(index)?.sampleIntervalMillis ?: sampleIntervalMillis,
            engine = translationEngine)
            ?: run {
                if (state.deepLOcrPolicy.requestKey != state.sourceKey) {
                    // OCR has already moved to a different, unconfirmed line.
                    // Do not spend on its predecessor while the API is busy.
                    dropPendingCloudRequest(index)
                    latestMarianKeyByRegion.remove(index)
                    state.translatingKey = null
                    state.fallbackPendingKey = null
                }
                if (state.deepLOcrPolicy.requestKey == state.sourceKey && state.visibleSince != null) {
                    state.visibleSince = now
                } else {
                    expireVisibleSubtitleIfNeeded(state, index, now)
                }
                if (ocrLog.enabled) ocrLog.debug("${translationEngine.uppercase()}_OCR_PENDING area=${index + 1}")
                return
            }
    } else null
    // Use the same corroboration/meaning safeguards for local OCR. A model
    // taking 500 ms cannot finish a separate spelling from every 70 ms frame.
    val localRead = if (translationEngine in setOf("opus", "mlkit") && sourceLanguageCode == "en") {
        val interval = regionSettings.getOrNull(index)?.sampleIntervalMillis ?: sampleIntervalMillis
        state.localOcrPolicy.observe(text, confidence, sourceLanguageCode,
            interval) ?: run {
            if (state.localOcrPolicy.requestKey == state.sourceKey && state.visibleSince != null)
                state.visibleSince = now
            else expireVisibleSubtitleIfNeeded(state, index, now)
            return
        }
    } else null
    val confirmedRead = deepLRead ?: localRead
    val acceptedText = confirmedRead?.text ?: text
    if (deepLRead != null) state.lastConfirmedLiveAt = now
    val acceptedConfidence = confirmedRead?.confidence ?: confidence
    val key = confirmedRead?.key ?: canonicalTranslationKey(acceptedText)
    if (key.isEmpty()) {
        expireVisibleSubtitleIfNeeded(state, index, now)
        return
    }
    // Active cloud/local engines corroborate above; retired comparison engines
    // keep the older variant gate below.
    if (key == state.sourceKey) {
        state.sourceConfidence = maxOf(state.sourceConfidence, acceptedConfidence)
        if (state.visibleSince != null) state.visibleSince = now
        // Returning to the current reading breaks a candidate sequence.
        clearPendingVariant(state)
        if (isCloudEngine() && (state.visibleSince == null ||
                (state.fallbackVisibleKey == key && !cloudRetry.waiting)) && state.translatingKey == null) {
            translateWithDeepL(index, state, key, acceptedText)
        }
        if (localRead != null && state.visibleSince == null && state.translatingKey == null) {
            val cached = translationCache[key]
            if (cached != null) {
                state.visibleSince = now
                emitSubtitleText(index, acceptedText, cached, "live_cache", translationEngine)
            } else if (translationEngine == "opus") translateWithMarian(index, state, key, acceptedText)
            else if (translationModelReady) translate(index, state, key, acceptedText)
            else ensureTranslationModel()
        }
        return
    }
    val previousVisibleText = state.sourceText
    val isVisibleOcrVariant = previousVisibleText != null &&
        isOcrNoiseVariant(previousVisibleText, acceptedText)
    if (isVisibleOcrVariant) {
        if (state.visibleSince != null) state.visibleSince = now
    } else {
        // The old displayed line may expire after a fade-out, but keep the
        // policy's freshly confirmed replacement eligible for delivery.
        expireVisibleSubtitleIfNeeded(state, index, now, resetOcrPolicies = confirmedRead == null)
    }
    val previousText = state.sourceText
    var effectiveText = acceptedText
    var effectiveConfidence = acceptedConfidence
    if (confirmedRead == null && previousText != null && isOcrNoiseVariant(previousText, acceptedText)) {
        val confirmed = state.variantGate.observe(key, acceptedText, acceptedConfidence)
        if (confirmed == null) {
            if (ocrLog.enabled) ocrLog.debug("OCR_VARIANT_PENDING area=${index + 1} confidence=$acceptedConfidence")
            return
        }
        effectiveText = confirmed.text
        effectiveConfidence = confirmed.confidence
    }
    clearPendingVariant(state)
    // A genuinely different line stays immediate. Similar OCR spellings
    // are accepted after the new candidate is repeated, regardless of the old score.
    val effectiveKey = confirmedRead?.key ?: canonicalTranslationKey(effectiveText)
    state.sourceText = effectiveText
    state.sourceKey = effectiveKey
    state.fallbackPendingKey = null
    state.sourceConfidence = effectiveConfidence
    state.memoryMatchedKey = null
    state.visibleSince = null
    state.fallbackVisibleKey = null
    sendEvent(mapOf("type" to "ocrDebug", "text" to effectiveText, "regionIndex" to index, "confidence" to effectiveConfidence))
    latestMarianKeyByRegion.remove(index)
    val cachedTranslation = translationCache[effectiveKey] ?: (if (isCloudEngine())
        cloudCachedTranslation(effectiveKey) else null) ?: similarCachedTranslation(translationCache, effectiveKey)?.let { (known, translated) ->
            // The same line with OCR's misread letters: its translation again, no new request (OcrReadText.kt).
            if (ocrLog.enabled) ocrLog.info("LIVE_SIMILAR_REUSE area=${index + 1} read=${logText(effectiveText)} known=${logText(known)}")
            translated
        }
    cachedTranslation?.let { cached ->
        translationCache[effectiveKey] = cached
        state.fallbackVisibleKey = null
        state.visibleSince = elapsedRealtime()
        emitSubtitleText(index, effectiveText, cached, "live_cache", translationEngine)
        return
    }
    if (translationEngine == "opus") {
        translateWithMarian(index, state, effectiveKey, effectiveText)
        return
    }
    if (isCloudEngine()) {
        translateWithDeepL(index, state, effectiveKey, effectiveText)
        return
    }
    if (translationEngine == "hplt") {
        translateWithHplt(index, state, effectiveKey, effectiveText)
        return
    }
    if (translationEngine == "compare") {
        translateWithMarian(index, state, effectiveKey, effectiveText)
    }
    if (!translationModelReady) {
        ensureTranslationModel()
        return
    }
    translate(index, state, effectiveKey, effectiveText)
}

fun clearPendingVariant(state: RegionState) = state.variantGate.clear()

fun resetState(state: RegionState) {
    state.deepLOcrPolicy.clear()
    state.localOcrPolicy.clear()
    state.sourceText = null
    state.sourceKey = null
    state.sourceConfidence = 0f
    clearPendingVariant(state)
    state.translatingKey = null
    state.fallbackPendingKey = null
    state.fallbackVisibleKey = null
    state.memoryMatchedKey = null
    state.visibleSince = null
    state.emptySince = null
    state.clearSent = false
}

fun SubtitleLineHost.expireVisibleSubtitleIfNeeded(state: RegionState, index: Int, now: Long, resetOcrPolicies: Boolean = true) {
    val shownAt = state.visibleSince ?: return
    if (now - shownAt < (regionSettings.getOrNull(index)?.autoHideMillis ?: 2000L)) return
    latestMarianKeyByRegion.remove(index)
    if (resetOcrPolicies) {
        state.deepLOcrPolicy.clear()
        state.localOcrPolicy.clear()
    }
    state.visibleSince = null
    state.sourceText = null
    state.sourceKey = null
    state.sourceConfidence = 0f
    clearPendingVariant(state)
    state.translatingKey = null
    state.fallbackPendingKey = null
    state.fallbackVisibleKey = null
    state.memoryMatchedKey = null
    state.clearSent = true
    existingCoverTracker(index)?.setLiveText(null)
    existingPartialHold(index)?.shown(null)
    sendEvent(mapOf("type" to "subtitleCleared", "regionIndex" to index))
}

const val MIN_CONFIDENT_OCR_THRESHOLD = 0.35f
