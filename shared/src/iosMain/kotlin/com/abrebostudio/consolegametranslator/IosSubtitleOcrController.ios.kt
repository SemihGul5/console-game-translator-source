package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSLock
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.thermalState
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_queue_t
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_sync
import platform.darwin.dispatch_time

/** A cut-out OCR area (Swift: OcrCrop): its pixels and how long cutting it took. */
interface IosOcrCropHandle {
    val pixels: BgraOcrPixels
    val copyMs: Int
    val cropMs: Int
}

/**
 * What the iOS controller needs from the app (Swift, OcrReader.swift): the frame, Apple Vision, ML Kit translation
 * and the event channel. The controller calls [crop] and [recognize] on its turn queues and waits for them; the
 * translation callbacks may come on any thread.
 */
interface IosOcrPlatform {
    /** The area (shares of the frame) of the latest decoded frame at Android's crop size, or null (no frame yet). */
    fun crop(left: Float, top: Float, width: Float, height: Float, captureScale: Float): IosOcrCropHandle?
    /** [pixels] (a part of a crop, or an enhanced crop) as a crop Vision can read (Swift OcrFrameReader.image). */
    fun image(pixels: BgraOcrPixels): IosOcrCropHandle?
    /**
     * The text of [crop] (Apple Vision), or null when reading failed. [padBelow]: read with a few rows added below
     * it ([ocrPadsBelow]: letters touching the frame's bottom edge were misread).
     */
    fun recognize(crop: IosOcrCropHandle, sourceLanguage: String, padBelow: Boolean): OcrText?
    /** The OCR correction table bundled with the app (`ocr/ocr_corrections.v1.json`, as on Android), or null. */
    fun ocrCorrections(): String?
    /** ML Kit's language codes for on-device translation. */
    fun translationLanguages(): Set<String>
    /** Downloads (once) the ML Kit model for [source] → [target]; [done] tells whether it is ready. */
    fun ensureTranslationModel(source: String, target: String, done: (Boolean) -> Unit)
    /** ML Kit's translation of [text], or null on failure. Never downloads a model. */
    fun translate(source: String, target: String, text: String, done: (String?) -> Unit)
    /** Apple Çeviri's languages (app codes) on this device: empty below iOS 26 (Semih, 2026-12-05: iOS 26+ only). */
    fun appleTranslationLanguages(): Set<String>
    /** Whether Apple Çeviri's packs for [source] → [target] are installed (never downloads: Apple's sheet does). */
    fun ensureAppleTranslation(source: String, target: String, done: (Boolean) -> Unit)
    /** Apple Çeviri's translation of [text] with installed packs, or null on failure. */
    fun appleTranslate(source: String, target: String, text: String, done: (String?) -> Unit)
    /** Whether ML Kit's model for [language] is on the device (the Gemini fallback uses only installed models). */
    fun isTranslationModelDownloaded(language: String): Boolean
    /** The folder of the DeepL/Gemini translation caches (Android: the TranslationCacheRepository directory). */
    fun cloudCacheDirectory(): String
    /** Translation is allowed (subscription or trial): AccessController. */
    fun hasAccess(): Boolean
    /** An event for Dart (`ps5_events`), as RemotePlayController.kt emits it. */
    fun emit(event: Map<String, Any?>)
    /** A diagnostics line (debug builds). */
    fun log(message: String)
}

/**
 * The iOS SubtitleOcrController (stage 3e-3): the shared decision code ([OcrHost]: evaluateRead → deliverRead,
 * covers, line decisions) driven by Apple Vision reads of the latest frame, as Android drives it with ML Kit.
 *
 * Threads: every decision runs on one serial queue ([decisions], Android's `recognitionExecutor`), so the shared
 * classes' `@Synchronized` (no lock on iOS) is never needed. OCR 1 has a turn of its own and the other areas share
 * a second one ([Turn]), each on its own serial queue with its own schedule: a slow area never holds OCR 1 back.
 * A turn cuts and reads its areas (Vision is synchronous), hands each read to [decisions] and starts its next round
 * only after those decisions ran.
 *
 * 3e-3a: the user's areas and ML Kit translation. 3e-3b: the GTA 6 phone's and the whole screen's areas (in the
 * second turn, after the user's areas: [configure]), the image enhancement modes and OCR recovery
 * ([ocrPreprocessPixels], shared with Android) and the OCR correction table. 3e-4b: DeepL and Gemini (the shared
 * clients and caches; routing as SubtitleOcrController: one queued line per area, cooldowns, Gemini key failover and
 * its local fallback with installed ML Kit models). Also as on Android: the watchdog (a hung round restarts its turn),
 * PIPELINE_PERF and the three-mode area test (captureOnce). Not yet: OPUS (stage 5).
 */
@OptIn(ExperimentalForeignApi::class)
class IosSubtitleOcrController(
    private val platform: IosOcrPlatform,
    diagnostics: Boolean,
    private val deepLTransport: DeepLTransport = IosDeepLTransport(),
    private val geminiTransport: GeminiTransport = IosGeminiTransport(),
    /** The DeepL/Gemini caches shared with the cache screen (stage 4); by default its own, with default limits. */
    caches: IosTranslationCaches? = null,
) : OcrHost {
    private val decisions: dispatch_queue_t = dispatch_queue_create("ocr-decisions", null)
    @kotlin.concurrent.Volatile private var closed = false
    @kotlin.concurrent.Volatile private var enabled = false
    /** Bumped by every configuration change; reads and translations of an older one are dropped. */
    @kotlin.concurrent.Volatile private var revision = 0
    @kotlin.concurrent.Volatile private var gameTranslationMemory: GameTranslationMemory? = null
    @kotlin.concurrent.Volatile private var selectedGame = false
    /** Bumped when a game is selected or deselected (Android: recoveryRevision); a recovery of before is dropped. */
    @kotlin.concurrent.Volatile private var recoveryRevision = 0
    private var supportedLanguages: Set<String> = emptySet()
    /**
     * OCR recovery (other enhancement modes for a doubtful read). Its `@Synchronized` does not lock on iOS:
     * [withRecovery] does (the turns pick the area, [decisions] the rest), so a turn never waits for the decisions.
     */
    private val ocrRecovery = OcrRecoveryPolicy { elapsedRealtime() }
    private val recoveryLock = NSLock()
    private fun <T> withRecovery(work: OcrRecoveryPolicy.() -> T): T {
        recoveryLock.lock()
        try { return ocrRecovery.work() } finally { recoveryLock.unlock() }
    }
    /** The bundled OCR correction table (Android: assets/ocr/ocr_corrections.v1.json), read on the first miss. */
    private val ocrCorrections by lazy {
        platform.ocrCorrections()?.let { json ->
            try { OcrCorrectionTable.parse(json) } catch (_: Exception) { null }
        } ?: OcrCorrectionTable.EMPTY.also { if (ocrLog.enabled) platform.log("OCR_CORRECTIONS_DISABLED") }
    }

    // OcrHost state, as SubtitleOcrController keeps it; touched only on [decisions].
    override val cloudRetry = CloudTranslationRetryPolicy { elapsedRealtime() }

    // DeepL/Gemini (SubtitleOcrController's deepL* and gemini* state). The requests run one at a time on
    // [cloudQueue] (Android: deepLExecutor); [cloudRetry], [geminiKeyPool], [pendingCloud] and the flags below are
    // touched only on [decisions]; the Gemini fallback only on [fallbackQueue].
    private val cloudQueue: dispatch_queue_t = dispatch_queue_create("ocr-cloud", null)
    private val fallbackQueue: dispatch_queue_t = dispatch_queue_create("ocr-gemini-fallback", null)
    /** DeepL's key, or Gemini's first key (Android: deepLApiKey). */
    @kotlin.concurrent.Volatile private var cloudApiKey = ""
    private var geminiConfiguredKeys = emptyList<String>()
    private var cloudConfigSource = ""
    private var cloudConfigTarget = ""
    private val geminiKeyPool = GeminiKeyPool { elapsedRealtime() }
    private var geminiPoolRevision = -1
    private var cloudRetryTick = 0
    private var cloudDraining = false
    private class CloudRequest(val engine: String, val index: Int, val state: RegionState, val key: String,
        val text: String, val source: String, val target: String, val apiKey: String, val revision: Int)
    private val pendingCloud = LinkedHashMap<Int, CloudRequest>()
    private var geminiFallbackStatus = "idle"
    private var geminiLocalFallback = createGeminiLocalFallback()
    /**
     * Android's file names (TranslationCacheRepository): DeepL and Gemini never share a cache. The caches are used
     * on [cloudQueue] and read on [decisions], and by the cache screen: they hold a real lock (`@Synchronized` is
     * none on iOS).
     */
    private val caches by lazy { caches ?: IosTranslationCaches(platform.cloudCacheDirectory(), null) }
    private val deepLCache get() = caches.repository.deepL
    private val geminiCache get() = caches.repository.gemini
    private val deepLEngine by lazy {
        DeepLTranslationEngine(deepLCache, client = { DeepLClient(it, deepLTransport) },
            diagnostic = { if (ocrLog.enabled) platform.log(it) })
    }
    private val geminiEngine by lazy {
        GeminiTranslationEngine(geminiCache, client = { GeminiClient(it, geminiTransport) },
            diagnostic = { if (ocrLog.enabled) platform.log(it) })
    }
    private fun cloudCache() = if (translationEngine == "gemini") geminiCache else deepLCache
    override val latestMarianKeyByRegion: MutableMap<Int, String> = HashMap()
    @kotlin.concurrent.Volatile override var sourceLanguageCode = "en"
        private set
    override var targetLanguageCode = "tr"
        private set
    override var translationModelReady = false
        private set
    override var translationEngine = "mlkit"
        private set
    private var translationModelDownloadInFlight = false
    private var translationModelRetryAfter = 0L
    // One engine's and one language pair's translations only (ScopedTranslationCache).
    override val translationCache: MutableMap<String, String> = ScopedTranslationCache(
        { translationCacheScope(translationEngine, sourceLanguageCode, targetLanguageCode) },
        boundedLinkedMap(128, 16, true),
    )
    @kotlin.concurrent.Volatile override var regions = listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f))
        private set
    // "GTA 6 telefonunu çevir": an area of its own after the user's areas while GTA 6 is selected (-1: none).
    private var gtaPhoneWanted = false
    @kotlin.concurrent.Volatile override var gtaPhoneBeside = false
        private set
    @kotlin.concurrent.Volatile override var phoneIndex = -1
        private set
    // "Ekran yazılarını otomatik çevir": the whole frame after the user's areas and the phone's (-1: none).
    private var screenTextWanted = false
    @kotlin.concurrent.Volatile override var screenTextOptions = ScreenTextOptions()
        private set
    @kotlin.concurrent.Volatile override var screenIndex = -1
        private set
    @kotlin.concurrent.Volatile override var screenMenuBeside = false
        private set
    override val screenMenu = MenuState()
    override var screenMenuLogged = false
    override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
    override val screenItemColours: MutableMap<Int, TextColours> = HashMap()
    override val screenColourHold = ScreenColourHold()
    override val areaColours: MutableMap<Int, SteadyCoverColours> = HashMap()
    override var screenWordBoxes: List<CoverBox> = emptyList()
    /** The cheap pixel look before each whole-screen read and the last result it may reuse; on [decisions]. */
    private val screenScan = ScreenScan()
    private var screenLastResult: OcrText? = null
    private var screenScanStatsAt = 0L
    override val phone = GtaPhoneReads(HashMap(), HashSet())
    override val subtitleBand = SubtitleBand()
    override val iconReads = IconReads(HashMap())
    override val coverLabelsSeen: MutableMap<Int, Set<String>> = HashMap()
    private val coverLabelsInFlight = HashSet<String>()
    override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = HashMap()
    override val sceneMotion: MutableMap<Int, SceneMotionTracker> = HashMap()
    private val partialHolds = HashMap<Int, PartialReadHold>()
    private val coverTrackers = HashMap<Int, SubtitleCoverTracker>()
    @kotlin.concurrent.Volatile override var sampleIntervalMillis = 100L
        private set
    @kotlin.concurrent.Volatile override var regionSettings = listOf(OcrRegionSettings())
        private set
    override val regionStates = mutableListOf<RegionState>()
    override val hudSettle: MutableMap<Int, HudSettleTracker> = HashMap()
    override val lastPackReads: MutableMap<Int, PackRead> = HashMap()
    override val speakerColours = SpeakerColours()
    override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = HashMap()
    override val coverColorVersions: MutableMap<Int, Int> = HashMap()
    private val visualOcrCaches = HashMap<Int, OcrChangeGate<OcrText>>()
    private val recentCoverTranslations = ArrayDeque<Pair<String, String>>()
    private val lastLoggedLookupByRegion = HashMap<Int, String>()
    private val performanceWindows = HashMap<Int, PerformanceWindow>()
    private val lastPerformanceReadAt = HashMap<Int, Long>()

    override val ocrLog = object : OcrLog {
        override val enabled: Boolean = diagnostics
        override fun info(message: String) = platform.log(message)
        override fun debug(message: String) = platform.log(message)
    }

    // MARK: - Configuration (RemotePlayController.kt configureSubtitleOcr → SubtitleOcrController.configure)

    /**
     * The saved subtitle settings ([settings]: SettingsChannel.swift `subtitleSettings()`: `ocrRegions`,
     * `ocrRegionSettings`, `sampleRateHz`, `ocrDialogueFilters`, `ocrCaptureScale`, `holdSeconds`,
     * `autoHideAfterSeconds`, `sourceLanguageCode`, `targetLanguageCode`, `ocrPreprocessingModes`, `gtaPhone`,
     * `gtaPhoneBeside`, `screenText…`), the selected [engine], whether OCR runs ([isEnabled]: a Remote Play session
     * is up), whether a game is selected and its id ([gameId]: the GTA 6 phone is read only with GTA 6), and the
     * speaker names (`speakerNames`) and their colours (`speakerColors`, `speakerFixedColor`).
     */
    fun configure(settings: Map<Any?, *>, engine: String, isEnabled: Boolean, hasSelectedGame: Boolean,
        gameId: String? = null) {
        val config = parse(settings, gameId)
        dispatch_async(decisions) { apply(config, engine, isEnabled, hasSelectedGame) }
    }

    private class Config(
        val regions: List<FloatArray>, val settings: List<OcrRegionSettings>, val source: String, val target: String,
        val gtaPhone: Boolean, val gtaPhoneBeside: Boolean, val screenText: Boolean, val screenOptions: ScreenTextOptions,
        val screenMenuBeside: Boolean, val speakerColors: Boolean, val speakerFixedColor: Int?,
        val speakerNames: Boolean,
        val deepLApiKey: String, val geminiApiKeys: List<String>,
    )

    private fun parse(settings: Map<Any?, *>, gameId: String?): Config {
        fun number(key: String, fallback: Double) = (settings[key] as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: fallback
        val regions = (settings["ocrRegions"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }.take(12).map { rect ->
            fun side(name: String, fallback: Float) = (rect[name] as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: fallback
            floatArrayOf(side("left", 0.21f), side("top", 0.78f), side("width", 0.58f), side("height", 0.22f))
        }.ifEmpty { listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)) }
        val saved = (settings["ocrRegionSettings"] as? List<*>).orEmpty().map { it as? Map<*, *> ?: emptyMap<Any?, Any?>() }
        val filters = (settings["ocrDialogueFilters"] as? List<*>).orEmpty().map { it as? Boolean ?: false }
        val modes = (settings["ocrPreprocessingModes"] as? List<*>).orEmpty().map { (it as? Number)?.toInt() }
        val rate = number("sampleRateHz", 10.0).coerceIn(0.25, 20.0)
        val scale = number("ocrCaptureScale", 1.0)
        val hold = number("holdSeconds", 2.5).coerceIn(0.0, 10.0)
        val autoHide = number("autoHideAfterSeconds", 2.0).coerceIn(0.5, 30.0)
        val regionSettings = List(regions.size) { index ->
            saved.getOrNull(index)?.let { OcrRegionSettings.fromMap(it) } ?: OcrRegionSettings(
                sampleRateHz = rate,
                preprocessingMode = modes.getOrNull(index)?.coerceIn(0, 9) ?: modes.firstOrNull()?.coerceIn(0, 9) ?: 0,
                dialogueFilter = filters.getOrNull(index) ?: filters.firstOrNull() ?: false,
                captureScale = OcrRegionSettings.fromMap(mapOf("ocrCaptureScale" to scale)).captureScale,
                holdMillis = (hold * 1000).toLong(), autoHideMillis = (autoHide * 1000).toLong(),
            )
        }
        fun flag(key: String, fallback: Boolean) = settings[key] as? Boolean ?: fallback
        // RemotePlayController.kt applyGtaPhone / applyScreenText.
        return Config(regions, regionSettings, settings["sourceLanguageCode"] as? String ?: "en",
            settings["targetLanguageCode"] as? String ?: "tr",
            gtaPhone = flag("gtaPhone", true) && GtaPhone.isGta6(gameId),
            gtaPhoneBeside = flag("gtaPhoneBeside", false),
            screenText = flag("screenText", false),
            screenOptions = ScreenTextOptions(mission = flag("screenTextMission", true), help = flag("screenTextHelp", true),
                menu = flag("screenTextMenu", true), other = flag("screenTextOther", true)),
            screenMenuBeside = flag("screenTextMenuBeside", false),
            // RemotePlayController.kt configureSubtitleOcr → setSpeakerColorOptions; 0 is "no fixed colour".
            speakerColors = flag("speakerColors", false),
            speakerFixedColor = (settings["speakerFixedColor"] as? Number)?.toLong()?.takeIf { it != 0L }?.toInt(),
            speakerNames = flag("speakerNames", true),
            // Read from the Keychain by Swift for each configuration (Android: the credential stores).
            deepLApiKey = settings["deepLApiKey"] as? String ?: "",
            geminiApiKeys = (settings["geminiApiKeys"] as? List<*>).orEmpty().mapNotNull { it as? String }
                .filter { it.isNotBlank() }.distinct().take(GeminiKeyList.MAX_KEYS))
    }

    private fun apply(config: Config, engine: String, isEnabled: Boolean, hasSelectedGame: Boolean) {
        if (closed) return
        if (selectedGame != hasSelectedGame) {
            // SubtitleOcrController.setGameSelected.
            selectedGame = hasSelectedGame
            recoveryRevision++
            visualOcrCaches.clear()
            withRecovery { reset() }
        }
        // SubtitleOcrController.setGtaPhone / setScreenText.
        gtaPhoneWanted = config.gtaPhone
        if (gtaPhoneBeside != config.gtaPhoneBeside) {
            gtaPhoneBeside = config.gtaPhoneBeside
            phoneIndex.takeIf { it >= 0 }?.let { index -> coverTrackers[index]?.current()?.let { emitCovers(index, it) } }
        }
        screenTextOptions = config.screenOptions
        screenMenuBeside = config.screenMenuBeside
        screenTextWanted = config.screenText && config.screenOptions.any
        if (!screenTextWanted || !config.screenOptions.menu) screenMenu.clear()
        // OPUS (Model A) comes to iOS in stage 5: until then ML Kit translates for it.
        // Apple Çeviri (3e-6) only where the device offers it (iOS 26+).
        val safeEngine = engine.takeIf { it in setOf("mlkit", "deepl", "gemini") ||
            (it == "apple" && platform.appleTranslationLanguages().isNotEmpty()) } ?: "mlkit"
        // SubtitleOcrController.configure: a new key, key list, language pair, engine or on/off drops queued
        // cloud requests and starts a new revision.
        val selectedCloudKey = if (safeEngine == "gemini") config.geminiApiKeys.firstOrNull().orEmpty() else config.deepLApiKey
        val cloudChanged = cloudApiKey != selectedCloudKey ||
            (safeEngine == "gemini" && geminiConfiguredKeys != config.geminiApiKeys) ||
            cloudConfigSource != config.source || cloudConfigTarget != config.target ||
            translationEngine != safeEngine || enabled != isEnabled
        val changed = cloudChanged || sourceLanguageCode != config.source || targetLanguageCode != config.target
        if (changed) revision++
        if (cloudChanged) pendingCloud.clear()
        cloudApiKey = selectedCloudKey
        geminiConfiguredKeys = config.geminiApiKeys
        cloudConfigSource = config.source
        cloudConfigTarget = config.target
        val previousRegions = regions
        val userRegions = config.regions
        // The GTA 6 phone's own area comes after the user's areas (SubtitleOcrController.configure).
        val previousPhone = phoneIndex
        val nextPhone = if (gtaPhoneWanted && userRegions.size <= GtaPhone.MAX_USER_REGIONS) userRegions.size else -1
        if (previousPhone >= 0 && previousPhone != nextPhone) dropPhoneCovers(previousPhone)
        // The whole screen's area comes last; it needs a free style slot (ScreenText.AREA).
        val previousScreen = screenIndex
        val nextScreen = if (screenTextWanted && userRegions.size <= ScreenText.MAX_USER_REGIONS)
            userRegions.size + (if (nextPhone >= 0) 1 else 0) else -1
        if (previousScreen >= 0 && previousScreen != nextScreen) dropScreenCovers(previousScreen)
        regions = userRegions + (if (nextPhone >= 0) listOf(GtaPhone.CAPTURE) else emptyList()) +
            (if (nextScreen >= 0) listOf(ScreenText.REGION) else emptyList())
        phoneIndex = nextPhone
        screenIndex = nextScreen
        val regionsChanged = previousRegions.size != regions.size ||
            previousRegions.zip(regions).any { (old, new) -> !old.contentEquals(new) }
        if (regionsChanged) {
            screenScan.reset()
            screenLastResult = null
            subtitleBand.clear()
            iconReads.clear()
            sceneWordMemories.clear()
            sceneMotion.clear()
            hudSettle.clear()
            lastPackReads.clear()
            hudPanelLogged.clear()
            partialHolds.clear()
            visualOcrCaches.clear()
        }
        while (regionStates.size < regions.size) regionStates.add(RegionState())
        while (regionStates.size > regions.size) regionStates.removeAt(regionStates.lastIndex)
        val turnedOn = isEnabled && !enabled
        enabled = isEnabled
        regionSettings = List(regions.size) { index ->
            when (index) {
                nextPhone -> GtaPhone.SETTINGS
                nextScreen -> ScreenText.SETTINGS
                else -> config.settings[index]
            }
        }
        sampleIntervalMillis = regionSettings.minOf { it.sampleIntervalMillis }
        if (regionsChanged || !isEnabled) resetCovers() else resetCovers { index -> !coverEnabled(index) }
        if (translationEngine != safeEngine) {
            translationEngine = safeEngine
            // ML Kit and Apple Çeviri each check their own packs.
            translationModelReady = false
            translationModelDownloadInFlight = false
            translationModelRetryAfter = 0L
            translationCache.clear()
            regionStates.forEach { resetState(it) }
            latestMarianKeyByRegion.clear()
        }
        if (sourceLanguageCode != config.source || targetLanguageCode != config.target) {
            sourceLanguageCode = config.source
            targetLanguageCode = config.target
            translationModelReady = false
            translationModelDownloadInFlight = false
            translationModelRetryAfter = 0L
            translationCache.clear()
            regionStates.forEach { resetState(it) }
        }
        if (turnedOn) regionStates.forEach { resetState(it) }
        speakerColours.namesShown = config.speakerNames
        speakerColours.setSpeakerColorOptions(config.speakerColors, config.speakerFixedColor)
        if (cloudChanged) {
            cloudRetry.clear()
            // A cancelled request must not leave the same reading marked as translating after a revision change.
            regionStates.forEach { it.translatingKey = null; it.fallbackPendingKey = null }
            geminiKeyPool.configure(config.geminiApiKeys)
            geminiPoolRevision = revision
            geminiFallbackStatus = "idle"
            geminiLocalFallback = createGeminiLocalFallback()
            cloudRetryTick++
            if (isCloudEngine()) {
                translationCache.clear()
                regionStates.forEach { resetState(it) }
            }
        }
        if (supportedLanguages.isEmpty()) supportedLanguages = platform.translationLanguages()
        if (enabled && translationEngine in LOCAL_ENGINES) ensureTranslationModel()
        if (enabled) turns.forEach { it.start() } else turns.forEach { it.stop() }
    }

    fun setGameTranslationMemory(memory: GameTranslationMemory?) {
        gameTranslationMemory = memory
        dispatch_async(decisions) {
            lastPackReads.clear()
            speakerColours.speakerColors.clear()
            visualOcrCaches.clear()
            revision++
            translationCache.clear()
            regionStates.forEachIndexed { index, state ->
                val currentText = state.sourceText ?: return@forEachIndexed
                val currentConfidence = state.sourceConfidence
                state.sourceKey = null
                state.translatingKey = null
                state.fallbackPendingKey = null
                state.fallbackVisibleKey = null
                state.memoryMatchedKey = null
                onRecognized(index, currentText, currentConfidence, matchingGameMemory()?.find(currentText))
            }
        }
    }

    fun close() {
        closed = true
        turns.forEach { it.stop() }
        dispatch_async(decisions) { cloudRetryTick++; pendingCloud.clear() }
    }

    /**
     * Before the cache screen changes the caches (Android: awaitCloudWorkBeforeCacheChange): the request being sent
     * finishes first. Blocks up to 30 s; never call it on the main thread or the queues of this controller.
     */
    fun awaitCloudWorkBeforeCacheChange() {
        if (closed) return
        val done = dispatch_semaphore_create(0)
        dispatch_async(cloudQueue) { dispatch_semaphore_signal(done) }
        dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 30L * 1_000_000_000))
    }

    /** The cache screen changed the caches (Android: onManagedCacheChanged): lines are looked up again. */
    fun onManagedCacheChanged() {
        if (closed) return
        dispatch_async(decisions) {
            translationCache.clear()
            regionStates.forEach { resetState(it) }
            latestMarianKeyByRegion.clear()
        }
    }

    /**
     * Replays the shown subtitles for a reattached `ps5_events` listener, without translating again
     * (SubtitleOcrController.resendCurrentCachedSubtitles): the pack's line, else the engine's cached translation, else
     * the Gemini fallback's.
     */
    fun resendCurrentCachedSubtitles() {
        if (closed) return
        dispatch_async(decisions) {
            if (closed || !enabled) return@dispatch_async
            regionStates.forEachIndexed { index, state ->
                val text = state.sourceText ?: return@forEachIndexed
                val key = state.sourceKey ?: return@forEachIndexed
                val match = matchingGameMemory()?.find(text)
                if (match != null) {
                    state.memoryMatchedKey = null
                    onRecognized(index, text, state.sourceConfidence, match)
                    return@forEachIndexed
                }
                val cached = translationCache[key] ?: if (isCloudEngine())
                    cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key) else null
                if (cached != null && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                    state.visibleSince = elapsedRealtime()
                    state.fallbackVisibleKey = null
                    emitSubtitleText(index, text, cached, "live_cache", translationEngine)
                } else if (translationEngine == "gemini" && state.fallbackVisibleKey == key) {
                    // The fallback's cache is used only on its own queue.
                    val local = geminiLocalFallback
                    val source = sourceLanguageCode
                    val target = targetLanguageCode
                    dispatch_async(fallbackQueue) {
                        val result = local.cached(source, target, key) ?: return@dispatch_async
                        dispatch_async(decisions) {
                            if (!closed && enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key))
                                emitSubtitleText(index, text, result.text.orEmpty(), "live_cache", result.engine)
                        }
                    }
                }
            }
        }
    }

    /** `getGeminiRuntimeStatus` (SubtitleOcrController.geminiRuntimeStatus), answered from [decisions]. */
    fun geminiRuntimeStatus(reply: (Map<String, Any?>) -> Unit) {
        dispatch_async(decisions) {
            reply(if (translationEngine == "gemini")
                cloudRetry.snapshot() + geminiKeyPool.snapshot() +
                    ("fallback" to if (cloudRetry.allowsGeminiFallback) geminiFallbackStatus else "idle")
            else mapOf("state" to "idle", "remainingMs" to 0L))
        }
    }

    // MARK: - Turns (Android: SubtitleOcrController.OcrTurn)

    private inner class Turn(val name: String, val dialogue: Boolean) {
        /** Replaced by the watchdog when a round never finishes (a Vision read that hangs). */
        @kotlin.concurrent.Volatile var queue: dispatch_queue_t = dispatch_queue_create("ocr-$name", null)
        @kotlin.concurrent.Volatile private var roundCount = 0
        /** The round under way (0: none) and when it began; read by the watchdog. */
        @kotlin.concurrent.Volatile private var activeRound = 0
        @kotlin.concurrent.Volatile private var roundStartedAt = 0L
        fun owns(index: Int) = (index == 0) == dialogue
        val schedule = OcrRegionSchedule(::owns)
        @kotlin.concurrent.Volatile var sampling = false
        /** Bumped by [start]/[stop]: a round of an earlier run does not schedule another one. */
        @kotlin.concurrent.Volatile var generation = 0
        // Touched only on [queue].
        var visualPixels = IntArray(0)
        val screenLuma = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT)
        val phoneLuma = IntArray(PHONE_LOOK_WIDTH * PHONE_LOOK_HEIGHT)
        var phoneCutLogged: Float? = null

        fun start() {
            if (closed || sampling) return
            sampling = true
            val run = ++generation
            dispatch_async(queue) { round(run) }
        }

        fun stop() {
            sampling = false
            generation++
        }

        private fun later(delayMillis: Long, run: Int) {
            if (!sampling || closed || run != generation) return
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMillis * 1_000_000), queue) { round(run) }
        }

        /** SubtitleOcrController.capture + recognizeRegions: cut and read every due area, one after another. */
        private fun round(run: Int) {
            if (!sampling || closed || run != generation) return
            val startedAt = elapsedRealtime()
            val settings = regionSettings
            val areas = regions
            val phoneAt = phoneIndex
            val screenAt = screenIndex
            val due = if (platform.hasAccess()) schedule.dueIndices(startedAt, settings, ::thermalFloor)
                .filter { it < areas.size } else emptyList()
            if (due.isEmpty()) {
                later(nextOcrSampleDelay(startedAt, elapsedRealtime(), idleInterval(settings)), run)
                return
            }
            schedule.sampled(due, startedAt)
            val round = ++roundCount
            roundStartedAt = startedAt
            activeRound = round
            watch(round, run)
            val recoveryRegion = withRecovery {
                region(due, selectedGame || gameTranslationMemory != null, gameLookupReady = matchingGameMemory() != null)
            }
            for (index in due) {
                val area = settings.getOrNull(index) ?: OcrRegionSettings()
                val crop = platform.crop(areas[index][0], areas[index][1], areas[index][2], areas[index][3],
                    area.captureScale) ?: continue
                when (index) {
                    // The GTA 6 phone's area cuts out where the phone is (either hand).
                    phoneAt -> readPhone(crop, index, areas, run)
                    // The whole screen's area looks at the pixels first (ScreenScan).
                    screenAt -> readScreen(crop, index, phoneAt, run)
                    else -> readArea(crop, index, area, recoveryRegion == index, run)
                }
                // The watchdog restarted this turn while a read hung: this round's work is dropped.
                if (run != generation) return
            }
            if (activeRound == round) activeRound = 0
            // Next round after this round's decisions ran (Android: finishCapture after every read finished).
            dispatch_async(decisions) {
                dispatch_async(queue) { later(schedule.nextDelay(elapsedRealtime(), regionSettings, ::thermalFloor), run) }
            }
        }

        /**
         * SubtitleOcrController.OcrTurn.watchdog: a round still under way after [CAPTURE_STUCK_MS] (a Vision read that
         * never returns) would stop this turn for the rest of the session. The turn starts again on a new queue; the
         * hung read's result is dropped ([generation]), and this turn's visual caches are cleared.
         */
        private fun watch(round: Int, run: Int, delayMillis: Long = CAPTURE_STUCK_MS) {
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMillis * 1_000_000), watchdogQueue) {
                if (closed || !sampling || run != generation || activeRound != round) return@dispatch_after
                val stuckFor = elapsedRealtime() - roundStartedAt
                if (stuckFor < CAPTURE_STUCK_MS) { watch(round, run, CAPTURE_STUCK_MS - stuckFor); return@dispatch_after }
                platform.log("OCR_STUCK turn=$name ms=$stuckFor turn restarted")
                dispatch_async(decisions) { visualOcrCaches.forEach { (index, cache) -> if (owns(index)) cache.clear() } }
                activeRound = 0
                queue = dispatch_queue_create("ocr-$name", null)
                val next = ++generation
                dispatch_async(queue) { round(next) }
            }
        }

        private fun idleInterval(settings: List<OcrRegionSettings>): Long {
            var interval = Long.MAX_VALUE
            for (index in settings.indices) if (owns(index))
                interval = minOf(interval, maxOf(settings[index].sampleIntervalMillis, thermalFloor(index)))
            return if (interval == Long.MAX_VALUE) IDLE_TURN_MILLIS else interval
        }

        /** A user's area (recognizeRegions): its enhancement mode, and the raw crop kept when it may be recovered. */
        private fun readArea(crop: IosOcrCropHandle, index: Int, settings: OcrRegionSettings, recoverable: Boolean, run: Int) {
            if (restsInMenu(index, elapsedRealtime())) {
                recognize(Read(index, crop.pixels, crop.copyMs.toLong(), 0, false, null, null, reuseResult = OcrText.EMPTY), null, run)
                return
            }
            val mode = settings.preprocessingMode
            val processed = if (mode == 0) crop else enhance(crop.pixels, mode) ?: return
            val recoveryRaw = crop.pixels.takeIf { recoverable && it.width.toLong() * it.height <= 1_500_000 }
            recognize(Read(index, processed.pixels, crop.copyMs.toLong(), mode, settings.dialogueFilter, recoveryRaw,
                null), processed, run)
        }

        /**
         * The GTA 6 phone's area (SubtitleOcrController.readPhone): [crop] is the wide [GtaPhone.CAPTURE]; OCR runs
         * on the part around the phone: where it was just read, else where the pixels show a light screen with
         * text ([GtaPhone.locate]: also a phone in the left hand), else the right-hand area.
         */
        private fun readPhone(crop: IosOcrCropHandle, index: Int, areas: List<FloatArray>, run: Int) {
            val now = elapsedRealtime()
            val capture = areas.getOrNull(index) ?: GtaPhone.CAPTURE
            // A menu is up: its read would be dropped, and it holds up the screen's own.
            if (restsInMenu(index, now)) {
                recognize(Read(index, crop.pixels, crop.copyMs.toLong(), 0, false, null, capture, reuseResult = OcrText.EMPTY), null, run)
                return
            }
            var seen: CoverBox? = null
            dispatch_sync(decisions) { seen = phone.seenScreen(now) }
            val found = if (seen != null) null else try {
                crop.pixels.nearestLuma(PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, phoneLuma)
                GtaPhone.locate(phoneLuma, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, capture)
            } catch (_: Exception) { null }
            val region = phoneCutRegion(seen, found, capture)
            if (ocrLog.enabled && (phoneCutLogged == null || kotlin.math.abs(phoneCutLogged!! - region[0]) > 0.05f)) {
                phoneCutLogged = region[0]
                platform.log("GTA_PHONE_CUT area=${index + 1} by=${if (seen != null) "phone" else if (found != null) "pixels" else "right_hand"} " +
                    "left=${formatFixed(region[0], 2)} width=${formatFixed(region[2], 2)}")
            }
            // The cut-out as a share of the copied area.
            val (pixels, image) = cropShare(crop, phoneCutShare(region, capture))
            recognize(Read(index, pixels, crop.copyMs.toLong(), 0, false, null, region), image, run)
        }

        /**
         * The whole screen's area (SubtitleOcrController.readScreen): a cheap look at the pixels decides between no
         * OCR (nothing like text outside the user's areas), the last result again (same frame) and OCR over the box
         * around the text (or the whole frame).
         */
        private fun readScreen(crop: IosOcrCropHandle, index: Int, phoneAt: Int, run: Int) {
            val now = elapsedRealtime()
            val look = try {
                crop.pixels.nearestLuma(ScreenScan.WIDTH, ScreenScan.HEIGHT, screenLuma)
                ScreenScan.look(screenLuma)
            } catch (_: Exception) { null }
            val whole = floatArrayOf(0f, 0f, 1f, 1f)
            var plan: ScreenScan.Plan = ScreenScan.Plan.NoText
            var last: OcrText? = null
            dispatch_sync(decisions) {
                val owned = if (screenMenuHolds(now)) null
                    else ScreenScan.owned(regions.filterIndexed { area, _ -> area != index && area != phoneAt })
                val planned = if (look == null) ScreenScan.Plan.Read(whole, BooleanArray(ScreenScan.TILES) { true })
                    else screenScan.plan(look, owned, now)
                last = screenLastResult
                plan = if (planned is ScreenScan.Plan.Reuse && last == null)
                    ScreenScan.Plan.Read(whole, BooleanArray(ScreenScan.TILES) { true }) else planned
                logScreenScan(index, now)
                if (plan is ScreenScan.Plan.NoText) {
                    screenScan.cleared()
                    screenLastResult = null
                    if (!closed && enabled) {
                        observeScreenMenu(index, emptyList(), 1, 1, whole, now)
                        updateCovers(index, emptyList(), null, emptyList(), null)
                    }
                }
            }
            when (val chosen = plan) {
                is ScreenScan.Plan.NoText -> Unit
                is ScreenScan.Plan.Reuse -> {
                    val (pixels, image) = cropShare(crop, chosen.region)
                    recognize(Read(index, pixels, crop.copyMs.toLong(), 0, false, null, chosen.region,
                        reuseResult = last), image, run)
                }
                is ScreenScan.Plan.Read -> {
                    val (pixels, image) = cropShare(crop, chosen.region)
                    recognize(Read(index, pixels, crop.copyMs.toLong(), 0, false, null, chosen.region,
                        onFreshResult = { result ->
                            screenLastResult = result
                            if (look != null) screenScan.ocrDone(look, chosen, now,
                                ScreenPart.blocksOf(result, pixels.width, pixels.height))
                        }, part = if (last == null) null else chosen.part, partOf = last), image, run)
                }
            }
        }

        /**
         * SubtitleOcrController.recognize: the visual cache (user areas), the Vision read and the decisions; for the
         * area OCR recovery may help ([Read.recoveryRaw]) the other enhancement modes, read here one after another
         * while [decisions] judges each read. [image] is [Read.pixels] as Vision reads them (made only when needed).
         */
        fun recognize(read: Read, image: IosOcrCropHandle?, run: Int) {
            val visualKey = if (read.cropRegion == null && read.reuseResult == null) {
                val pixels = read.pixels
                val count = pixels.width * pixels.height
                if (visualPixels.size < count) visualPixels = IntArray(count)
                pixels.getPixels(visualPixels, 0, pixels.width, 0, 0, pixels.width, pixels.height)
                ocrFrameSignature(pixels.width, pixels.height, visualPixels)
            } else null
            read.visualKey = visualKey
            var cached = read.reuseResult
            if (cached == null && visualKey != null) dispatch_sync(decisions) {
                cached = visualCache(read.index).reuse(visualKey, elapsedRealtime())
            }
            val visualReuse = cached != null
            val result = cached ?: readPart(read)
                ?: (image ?: platform.image(read.pixels))?.let { platform.recognize(it, sourceLanguageCode, padsBelow(read.index)) }
            if (run != generation) return
            if (result == null) {
                dispatch_async(decisions) {
                    if (!closed && enabled) emit(mapOf("type" to "subtitleOcrStatus", "status" to "OCR hatası"))
                }
                return
            }
            val raw = read.recoveryRaw
            if (raw == null) {
                dispatch_async(decisions) { recognized(read, result, visualReuse) }
                return
            }
            var started: Recovery? = null
            dispatch_sync(decisions) { started = recognized(read, result, visualReuse) }
            val recovery = started ?: return
            for (mode in recovery.alternatives) {
                var go = false
                dispatch_sync(decisions) {
                    go = recoveryAllowed(read, recovery.primary) && ocrRecovery.withinBudget(recovery.startedAt)
                }
                if (!go) break
                val alternative = try { enhance(raw, mode) } catch (_: Exception) { null } ?: continue
                read.attempts++
                val alternativeResult = platform.recognize(alternative, sourceLanguageCode, padsBelow(read.index)) ?: continue
                if (run != generation) return
                var finished = false
                dispatch_sync(decisions) { finished = recovery.offer(alternativeResult, mode) }
                if (finished) return
            }
            dispatch_async(decisions) { recovery.finishBest() }
        }

        /** The menu page of which only a part changed: that part's text among the last read's lines, or null. */
        private fun readPart(read: Read): OcrText? {
            val part = read.part ?: return null
            val last = read.partOf ?: return null
            val at = ScreenPart.pixels(part, read.pixels.width, read.pixels.height)
            val image = platform.image(read.pixels.part(at[0], at[1], at[2], at[3])) ?: return null
            return platform.recognize(image, sourceLanguageCode, false)?.let { ScreenPart.merged(last, it, at) }
        }

        /**
         * `testOcrSelectedRegion` (SubtitleOcrController.captureOnce → compareOcrVariants): area [index] read raw, in
         * grayscale contrast (mode 1) and adaptive threshold (mode 2), each through the shared evaluation as a test
         * read (as Android, evaluated as area 1 without the dialogue filter). On this turn's queue.
         */
        fun captureOnce(index: Int, area: FloatArray, settings: OcrRegionSettings,
            completion: (String, Map<String, Any?>?) -> Unit) {
            val crop = platform.crop(area[0], area[1], area[2], area[3], settings.captureScale)
                ?: return completion("Video karesi henüz hazır değil", null)
            val copyMs = crop.copyMs.toLong()
            val cropMs = crop.cropMs.toLong()
            val grayStartedAt = elapsedRealtime()
            val gray = enhance(crop.pixels, 1)
            val grayMs = elapsedRealtime() - grayStartedAt
            val thresholdStartedAt = elapsedRealtime()
            val threshold = enhance(crop.pixels, 2)
            val thresholdMs = elapsedRealtime() - thresholdStartedAt
            val results = linkedMapOf<String, String>()
            val measurements = linkedMapOf<String, Map<String, Any?>>()
            for ((name, mode, image, preprocessMs) in listOf(Variant("ham", 0, crop, 0L),
                    Variant("kontrast", 1, gray, grayMs), Variant("adaptif", 2, threshold, thresholdMs))) {
                val (text, timings) = testRead(image, mode, copyMs, cropMs, preprocessMs)
                results[name] = text
                if (timings != null) measurements[name] = timings
            }
            fun row(name: String, label: String) = "$label (${measurements[name]?.get("ocrMs") ?: "?"} ms, güven " +
                "${measurements[name]?.get("ocrConfidence") ?: "?"}): ${results[name]}"
            completion("${row("ham", "Ham")}\n${row("kontrast", "Kontrast")}\n${row("adaptif", "Adaptif")}",
                mapOf("copyMs" to copyMs, "cropMs" to cropMs, "preprocessMs" to (grayMs + thresholdMs),
                    "cropWidth" to crop.pixels.width, "cropHeight" to crop.pixels.height, "variants" to measurements))
        }

        private inner class Variant(val name: String, val mode: Int, val image: IosOcrCropHandle?, val preprocessMs: Long) {
            operator fun component1() = name
            operator fun component2() = mode
            operator fun component3() = image
            operator fun component4() = preprocessMs
        }

        /** Area [index] is read with rows added below it (a user's area down to the frame's bottom edge). */
        private fun padsBelow(index: Int) = ocrPadsBelow(index, screenIndex, phoneIndex, regions.getOrNull(index))

        /** One test read (SubtitleOcrController.recognize with debugOnly): its text and its details. */
        private fun testRead(image: IosOcrCropHandle?, mode: Int, copyMs: Long, cropMs: Long, preprocessMs: Long):
            Pair<String, Map<String, Any?>?> {
            val ocrStartedAt = elapsedRealtime()
            val result = image?.let { platform.recognize(it, sourceLanguageCode, padsBelow(0)) }
                ?: return "OCR işlenemedi: Vision" to null
            var evaluated: EvaluatedRead? = null
            dispatch_sync(decisions) {
                evaluated = evaluateRead(result, image.pixels, 0, null, true, ocrStartedAt, mode, false)
            }
            val current = evaluated!!
            val selected = current.selected
            return selected.text.ifEmpty { "Seçili alanda metin bulunamadı" } to mapOf(
                "copyMs" to copyMs, "cropMs" to cropMs, "preprocessMs" to preprocessMs,
                "preprocessingMode" to mode, "preprocessingModeName" to preprocessingModeName(mode),
                "dialogueFilter" to false, "ocrMs" to elapsedRealtime() - ocrStartedAt,
                "jsonLookupMs" to current.lookupMillis, "visualReuse" to false,
                "cropWidth" to image.pixels.width, "cropHeight" to image.pixels.height,
                "ocrConfidence" to selected.confidence, "recoveryAttempts" to 0, "ocrCorrections" to 0)
        }

        /**
         * The part [region] (crop share) of [crop] (SubtitleOcrController.cropShare): its pixels, and [crop] itself
         * as the image when the part is the whole crop (else [recognize] makes the image if Vision reads it).
         */
        private fun cropShare(crop: IosOcrCropHandle, region: FloatArray): Pair<BgraOcrPixels, IosOcrCropHandle?> {
            val part = iosCropShare(crop.pixels.width, crop.pixels.height, region) ?: return crop.pixels to crop
            return crop.pixels.part(part[0], part[1], part[2], part[3]) to null
        }
    }

    private val turns = listOf(Turn("ocr1", dialogue = true), Turn("areas", dialogue = false))
    private val watchdogQueue: dispatch_queue_t = dispatch_queue_create("ocr-watchdog", null)

    /** `testOcrSelectedRegion`: three reads of area [regionIndex] of the latest frame on its turn (captureOnce). */
    fun captureOnce(regionIndex: Int, completion: (String, Map<String, Any?>?) -> Unit) {
        dispatch_async(decisions) {
            val areas = regions
            val settings = regionSettings
            val index = regionIndex.coerceIn(0, areas.lastIndex)
            val turn = turns.first { it.owns(index) }
            dispatch_async(turn.queue) { turn.captureOnce(index, areas[index], settings.getOrNull(index) ?: OcrRegionSettings(), completion) }
        }
    }

    /** [pixels] in enhancement [mode] (SubtitleOcrController.preprocessCrop) as a crop Vision can read. */
    private fun enhance(pixels: BgraOcrPixels, mode: Int): IosOcrCropHandle? {
        if (mode == 0) return platform.image(pixels)
        val output = ocrPreprocessPixels(pixels.argbCopy(), pixels.width, pixels.height, mode)
        return platform.image(BgraOcrPixels(pixels.width, pixels.height, output))
    }

    /** OCR 1 slows later and less than the other areas when the device heats up (Android: PowerManager status). */
    private fun thermalFloor(index: Int): Long = ocrThermalFloorMillis(thermalStatus(), dialogue = index == 0)

    /** iOS `thermalState` as Android's PowerManager status (fair 1, serious 3, critical 4). */
    private fun thermalStatus(): Int = when (NSProcessInfo.processInfo.thermalState) {
        NSProcessInfoThermalState.NSProcessInfoThermalStateFair -> 1
        NSProcessInfoThermalState.NSProcessInfoThermalStateSerious -> 3
        NSProcessInfoThermalState.NSProcessInfoThermalStateCritical -> 4
        else -> 0
    }

    // MARK: - One read's decisions (SubtitleOcrController.recognize's callbacks; on [decisions])

    /** One OCR read of an area: what SubtitleOcrController.recognize takes and keeps while it runs. */
    private inner class Read(
        val index: Int,
        /** The pixels read (enhanced, or the phone's/screen's part): the shared code's view of them. */
        val pixels: BgraOcrPixels,
        val copyMillis: Long,
        val preprocessingMode: Int,
        val dialogueFilter: Boolean,
        /** The raw crop, kept for OCR recovery (the area [OcrRecoveryPolicy.region] chose this round). */
        val recoveryRaw: BgraOcrPixels?,
        /** The phone's and the screen's areas: the part of the frame [pixels] show (no visual cache). */
        val cropRegion: FloatArray?,
        val reuseResult: OcrText? = null,
        val onFreshResult: ((OcrText) -> Unit)? = null,
        /** Only this share of [pixels] is read; the rest keeps [partOf]'s lines ([ScreenPart]). */
        val part: FloatArray? = null,
        val partOf: OcrText? = null,
    ) {
        val ocrStartedAt = elapsedRealtime()
        val frameRevision = revision
        val recoveryEpoch = recoveryRevision
        @kotlin.concurrent.Volatile var visualKey: OcrFrameSignature? = null
        @kotlin.concurrent.Volatile var attempts = 0

        fun evaluate(result: OcrText) = evaluateRead(result, pixels, index, cropRegion, false, ocrStartedAt,
            preprocessingMode, dialogueFilter)
    }

    /** Recovery under way: the reads so far ([values], [modes]) and the modes still to try. */
    private inner class Recovery(val read: Read, val primary: EvaluatedRead, val visualReuse: Boolean) {
        val values = mutableListOf(primary)
        val modes = mutableListOf(read.preprocessingMode)
        val startedAt = elapsedRealtime()
        val alternatives = ocrRecovery.modes(read.preprocessingMode)

        /** An alternative mode's read; true when it found the game's line (and was delivered). */
        fun offer(result: OcrText, mode: Int): Boolean {
            val evaluated = read.evaluate(result)
            if (evaluated.selected.memoryMatch != null) {
                finish(read, evaluated, mode, visualReuse)
                return true
            }
            values.add(evaluated)
            modes.add(mode)
            return false
        }

        fun finishBest() {
            val chosen = if (recoveryAllowed(read, primary))
                withRecovery { best(values.map { it.recoveryRead() }, sourceLanguageCode) } else 0
            finish(read, values[chosen], modes[chosen], visualReuse)
        }
    }

    private fun visualCache(index: Int) = visualOcrCaches.getOrPut(index) {
        // OCR 1 is the dialogue: never read less often just because it was empty a while.
        OcrChangeGate(idleReadMillis = if (index == 0) 0L else 200L)
    }

    private fun currentFrameContext(read: Read) = !closed && enabled &&
        recoveryRevision == read.recoveryEpoch && revision == read.frameRevision

    private fun recoveryAllowed(read: Read, value: EvaluatedRead) = currentFrameContext(read) && canPrepareUnmatchedOcr(
        selectedGame || gameTranslationMemory != null,
        value.memory != null && value.memory === matchingGameMemory(),
        value.selected.memoryMatch != null,
    )

    /** A new (or reused) result of [read]: finished at once, or the start of a recovery the caller runs. */
    private fun recognized(read: Read, result: OcrText, visualReuse: Boolean): Recovery? {
        val visualKey = read.visualKey
        if (visualKey != null && !visualReuse)
            visualCache(read.index).remember(visualKey, elapsedRealtime(), result, result.text.isBlank())
        if (!visualReuse) read.onFreshResult?.invoke(result)
        val primary = read.evaluate(result)
        if (read.recoveryRaw == null || !recoveryAllowed(read, primary) || !withRecovery { begin(primary.recoveryRead(),
                gameSelected = selectedGame || gameTranslationMemory != null, visualReuse = visualReuse,
                debugOnly = false, gameLookupMiss = primary.memory != null) }) {
            finish(read, primary, read.preprocessingMode, visualReuse)
            return null
        }
        return Recovery(read, primary, visualReuse)
    }

    /** The end of a read (recognize's finish): prepare a miss (OCR corrections), log and deliver. */
    private fun finish(read: Read, value: EvaluatedRead, chosenMode: Int, visualReuse: Boolean) {
        val index = read.index
        // A game selected while this read (or an alternative) ran keeps JSON priority.
        val current = if (value.memory !== matchingGameMemory()) read.evaluate(value.result) else value
        val hasGame = selectedGame || gameTranslationMemory != null
        var extraLookupMillis = 0L
        val prepared = if (!currentFrameContext(read)) PreparedOcrRead(current.selected)
        else prepareUnmatchedOcr(current.selected, hasGame, current.memory != null,
            correct = { text -> ocrCorrections.correct(text, sourceLanguageCode, gameSelected = hasGame,
                gameLookupMiss = current.memory != null) },
            findGameTranslation = { text ->
                val startedAt = elapsedRealtime()
                try { if (drawsCoversOnly(index)) null else current.memory?.find(text) } finally { extraLookupMillis += elapsedRealtime() - startedAt }
            })
        val selected = prepared.read
        val ocrMillis = elapsedRealtime() - read.ocrStartedAt
        // Also retain a recovery result which found JSON, without adding work to primary JSON hits.
        val visualKey = read.visualKey
        if (visualKey != null && !visualReuse && currentFrameContext(read) &&
            (recoveryAllowed(read, current) || (read.attempts > 0 && selected.memoryMatch != null)))
            visualCache(index).remember(visualKey, elapsedRealtime(), current.result, current.result.text.isBlank())
        if (ocrLog.enabled) {
            logLookup(index, selected.text, current.memory, selected.memoryMatch, read.copyMillis, ocrMillis,
                current.lookupMillis + extraLookupMillis, visualReuse)
            if (read.attempts > 0) platform.log("OCR_RECOVERY area=${index + 1} attempts=${read.attempts} " +
                "primaryMode=${read.preprocessingMode} chosenMode=$chosenMode latencyMs=$ocrMillis")
            if (prepared.corrections > 0) platform.log("OCR_CORRECTION area=${index + 1} " +
                "replacements=${prepared.corrections} tableVersion=1")
        }
        if (!closed && enabled && revision == read.frameRevision)
            deliverRead(index, current, selected, reused = visualReuse)
    }

    private fun logLookup(index: Int, text: String, memory: GameTranslationMemory?, match: GameTranslationMatch?,
        copyMs: Long, ocrMs: Long, lookupMs: Long, visualReuse: Boolean) {
        val reason = when {
            gameTranslationMemory == null -> "no_game_selected"
            // Both pairs, so a log shows why the pack was not used.
            memory == null -> "language_mismatch(pack=${gameTranslationMemory?.sourceLanguage}-${gameTranslationMemory?.targetLanguage}" +
                " app=$sourceLanguageCode-$targetLanguageCode)"
            match != null -> "hit"
            else -> memory.rejectionReason(text)
        }
        val key = "${memory?.gameId}:$reason:$text"
        if (lastLoggedLookupByRegion[index] != key) {
            lastLoggedLookupByRegion[index] = key
            platform.log("JSON_LOOKUP area=${index + 1} game=${gameTranslationMemory?.gameId ?: "-"} " +
                "entries=${memory?.entryCount ?: 0} result=$reason lookupMs=$lookupMs " +
                "id=${match?.entryId ?: "-"} matchType=${match?.matchType ?: "-"} ocr=${logText(text)}")
        }
        // SubtitleOcrController's PIPELINE_PERF: each area's reads over about a second.
        val now = elapsedRealtime()
        val window = performanceWindows.getOrPut(index) { PerformanceWindow(now) }
        lastPerformanceReadAt.put(index, now)?.let { previous ->
            window.intervals++
            window.elapsedMs += now - previous
        }
        window.reads++
        if (match != null) window.hits++
        if (visualReuse) window.reused++
        window.copyMs += copyMs; window.ocrMs += ocrMs; window.lookupMs += lookupMs
        if (now - window.start >= 1000) {
            val count = window.reads.toDouble()
            platform.log("PIPELINE_PERF area=${index + 1} requestedHz=${1000.0 / sampleIntervalMillis} " +
                "actualHz=${window.intervals * 1000.0 / window.elapsedMs.coerceAtLeast(1L)} reads=${window.reads} jsonHits=${window.hits} visualReuse=${window.reused} " +
                "copyMsAvg=${window.copyMs / count} ocrMsAvg=${window.ocrMs / count} lookupMsAvg=${window.lookupMs / count}" +
                (visualOcrCaches[index]?.takeStats()?.let { gate ->
                    " gateOcr=${gate.reads} gateSame=${gate.same} gateIdle=${gate.idle} legacyExactSkip=${gate.legacyWouldSkip}"
                } ?: "") + " thermal=${thermalStatus()}")
            performanceWindows[index] = PerformanceWindow(now)
        }
    }

    private class PerformanceWindow(var start: Long, var reads: Int = 0, var hits: Int = 0,
        var copyMs: Long = 0, var ocrMs: Long = 0, var lookupMs: Long = 0, var reused: Int = 0, var intervals: Int = 0,
        var elapsedMs: Long = 0)

    private fun preprocessingModeName(mode: Int): String = when (mode) {
        0 -> "raw"
        1 -> "grayscale_contrast"
        2 -> "adaptive_threshold"
        3 -> "sharpen"
        4 -> "local_contrast"
        5 -> "threshold_light_text"
        6 -> "threshold_dark_text"
        7 -> "threshold_auto_polarity"
        8 -> "yellow_text"
        9 -> "auto_color_channel"
        else -> "unknown"
    }

    // MARK: - Translation (ML Kit; Android: SubtitleOcrController.translate / ensureTranslationModel)

    override fun isCloudEngine() = translationEngine in setOf("deepl", "gemini")

    override fun liveTranslationSupported(): Boolean = when (translationEngine) {
        "deepl", "gemini" -> cloudApiKey.isNotBlank()
        "apple" -> platform.appleTranslationLanguages().let { sourceLanguageCode in it && targetLanguageCode in it }
        else -> sourceLanguageCode in supportedLanguages && targetLanguageCode in supportedLanguages
    }

    override fun ensureTranslationModel() {
        if (closed || translationModelReady || translationModelDownloadInFlight) return
        if (elapsedRealtime() < translationModelRetryAfter) return
        translationModelDownloadInFlight = true
        val source = sourceLanguageCode
        val target = targetLanguageCode
        val engine = translationEngine
        val check: (String, String, (Boolean) -> Unit) -> Unit =
            if (engine == "apple") platform::ensureAppleTranslation else platform::ensureTranslationModel
        check(source, target) { ready ->
            dispatch_async(decisions) {
                if (source != sourceLanguageCode || target != targetLanguageCode || engine != translationEngine) return@dispatch_async
                translationModelDownloadInFlight = false
                if (ready) {
                    translationModelReady = true
                    regionStates.forEachIndexed { index, state ->
                        val text = state.sourceText
                        val key = state.sourceKey
                        if (text != null && key != null && enabled) translate(index, state, key, text)
                    }
                } else {
                    translationModelRetryAfter = elapsedRealtime() + MODEL_RETRY_DELAY_MS
                    // Apple's packs download only through Apple's sheet (settings), never from here.
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to if (engine == "apple")
                        "Apple Çeviri dil paketleri yüklü değil. Ayarlardan indir." else "Çeviri modeli hazır değil"))
                }
            }
        }
    }

    override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {
        if (!canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        if (state.translatingKey == key || translationCache.containsKey(key)) return
        state.translatingKey = key
        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri hazırlanıyor"))
        val source = sourceLanguageCode
        val target = targetLanguageCode
        val startedAt = elapsedRealtime()
        val labelled = splitSpeakerLabel(sourceText)
        val engine = translationEngine
        localTranslate(engine, source, target, labelled.body) { raw ->
            dispatch_async(decisions) {
                if (source != sourceLanguageCode || target != targetLanguageCode || engine != translationEngine) return@dispatch_async
                if (state.translatingKey == key) state.translatingKey = null
                if (raw == null) {
                    if (state.sourceKey == key) emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri başarısız"))
                    return@dispatch_async
                }
                val translated = labelled.relabel(raw)
                if (translated.isBlank()) return@dispatch_async
                translationCache[key] = translated
                if (ocrLog.enabled) platform.log("TRANSLATION_RESULT model=${if (engine == "apple") "Apple" else "MLKit"} " +
                    "area=${index + 1} $source->$target latencyMs=${elapsedRealtime() - startedAt} " +
                    "source=${logText(sourceText)} translated=${logText(translated)}")
                if (enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                    state.visibleSince = elapsedRealtime()
                    emitSubtitleText(index, sourceText, translated, "live_translation", engine)
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çevrildi"))
                }
            }
        }
    }

    /** The on-device engines: ML Kit, or Apple Çeviri (never downloads). */
    private fun localTranslate(engine: String, source: String, target: String, text: String, done: (String?) -> Unit) =
        if (engine == "apple") platform.appleTranslate(source, target, text, done) else platform.translate(source, target, text, done)

    override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) = Unit
    override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) = Unit

    // MARK: - DeepL and Gemini (SubtitleOcrController.translateWithDeepL … translateWithGeminiFallback)

    override fun cloudCachedTranslation(key: String): String? = cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key)

    override fun dropPendingCloudRequest(index: Int) { pendingCloud.remove(index) }

    override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {
        if (closed || !enabled || !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key) ||
            state.translatingKey == key) return
        if (translationEngine == "gemini" && geminiPoolRevision != revision) return
        // A provider cooldown forbids new HTTP requests, never local cache hits.
        val cached = translationCache[key] ?: cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key)
        if (cached != null) {
            translationCache[key] = cached
            state.fallbackVisibleKey = null
            state.visibleSince = elapsedRealtime()
            emitSubtitleText(index, text, cached, "live_cache", translationEngine)
            return
        }
        if (cloudRetry.waiting) {
            if (translationEngine == "gemini" && cloudRetry.allowsGeminiFallback)
                translateWithGeminiFallback(index, state, key, text)
            return
        }
        if (cloudApiKey.isBlank()) {
            cloudRetry.fail("KEY_REQUIRED", "", Long.MAX_VALUE)
            emit(mapOf("type" to "subtitleOcrStatus", "status" to if (translationEngine == "gemini")
                "Geçerli bir Gemini API anahtarı gir." else "Geçerli bir DeepL API anahtarı gir."))
            return
        }
        val requestKey = if (translationEngine == "gemini") geminiKeyPool.acquire() else cloudApiKey
        if (requestKey == null) {
            applyGeminiPoolWait()
            if (cloudRetry.allowsGeminiFallback) translateWithGeminiFallback(index, state, key, text)
            return
        }
        state.translatingKey = key
        latestMarianKeyByRegion[index] = key
        pendingCloud[index] = CloudRequest(translationEngine, index, state, key, text, sourceLanguageCode,
            targetLanguageCode, requestKey, revision)
        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri hazırlanıyor"))
        drainCloudRequests()
    }

    /** Keep only the newest queued subtitle per region while a network request is running. On [decisions]. */
    private fun drainCloudRequests() {
        if (closed || cloudDraining) return
        cloudDraining = true
        dispatch_async(cloudQueue) { cloudLoop() }
    }

    /** Android's drain loop, on [cloudQueue]: take, send, apply the answer on [decisions], then the next request. */
    private fun cloudLoop() {
        while (true) {
            var next: CloudRequest? = null
            var current = false
            dispatch_sync(decisions) {
                next = if (closed) null else pendingCloud.keys.firstOrNull()?.let { pendingCloud.remove(it) }
                val request = next
                if (request == null) cloudDraining = false
                else current = enabled && translationEngine == request.engine && request.revision == revision &&
                    latestMarianKeyByRegion[request.index] == request.key
            }
            val request = next ?: return
            if (!current) continue
            var cacheHit = false
            val result = runCatching {
                if (request.engine == "gemini") {
                    geminiEngine.translate(request.source, request.target, request.key, request.text, request.apiKey)
                        .also { cacheHit = it.fromCache }.text
                } else {
                    deepLEngine.translate(request.source, request.target, request.key, request.text, request.apiKey, request.index)
                        .also { cacheHit = it.fromCache }.text
                }
            }
            var stop = false
            // Apply the response/backoff before taking the next queued request.
            dispatch_sync(decisions) {
                if (!closed) applyCloudAnswer(request, result, cacheHit)
                stop = closed || cloudRetry.waiting
                if (stop) {
                    cloudDraining = false
                    if (!closed && pendingCloud.isNotEmpty()) drainCloudRequests()
                }
            }
            if (stop) return
        }
    }

    /** SubtitleOcrController's DeepL/Gemini response handler. On [decisions]. */
    private fun applyCloudAnswer(request: CloudRequest, result: Result<String>, cacheHit: Boolean) {
        if (request.revision != revision || translationEngine != request.engine) return
        val index = request.index
        if (request.state.translatingKey == request.key) request.state.translatingKey = null
        result.fold(onSuccess = { translated ->
            if (!cacheHit) {
                cloudRetry.clear()
                if (request.engine == "gemini") geminiKeyPool.succeeded(request.apiKey)
            }
            translationCache[request.key] = translated
            if (enabled && regionStates.getOrNull(index) === request.state &&
                request.state.deepLOcrPolicy.requestKey == request.key &&
                canUseLiveSubtitle(request.state.sourceKey, request.state.memoryMatchedKey, request.key)) {
                request.state.visibleSince = elapsedRealtime()
                request.state.fallbackVisibleKey = null
                emitSubtitleText(index, request.text, translated, if (cacheHit) "live_cache" else "live_translation", request.engine)
                emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çevrildi"))
            }
        }, onFailure = { error ->
            val failure = when (error) {
                is GeminiException -> DeepLException(error.code, error.message.orEmpty(), error.retryDelayMs)
                is DeepLException -> error
                else -> if (request.engine == "gemini") DeepLException("GEMINI_UNAVAILABLE", "Gemini şu anda yanıt veremiyor. Biraz sonra tekrar dene.", 5_000)
                    else DeepLClient.errorForStatus(503)
            }
            val keyFailure = request.engine == "gemini" && GeminiKeyPool.canFailOver(failure.code)
            val retryDelay = if (keyFailure) {
                geminiKeyPool.failed(request.apiKey, GeminiException(failure.code, failure.message.orEmpty(), failure.retryDelayMs))
                if (geminiKeyPool.acquire() != null) { cloudRetry.clear(); 0L }
                else { applyGeminiPoolWait(); cloudRetry.remainingMs }
            } else cloudRetry.fail(failure.code, failure.message.orEmpty(), failure.retryDelayMs)
            if (ocrLog.enabled) platform.log("${request.engine.uppercase()}_FAILURE code=${failure.code} retryDelayMs=$retryDelay")
            pendingCloud.clear()
            regionStates.forEach { it.translatingKey = null }
            emit(mapOf("type" to "subtitleOcrStatus", "status" to failure.message))
            if (request.engine == "gemini" && (!cloudRetry.waiting || cloudRetry.allowsGeminiFallback)) {
                regionStates.forEachIndexed { area, state ->
                    val key = state.sourceKey ?: return@forEachIndexed
                    val text = state.sourceText ?: return@forEachIndexed
                    if (state.deepLOcrPolicy.requestKey == key && !state.deepLOcrPolicy.hasPendingRead &&
                        cloudRetry.isLatestFresh(state.lastConfirmedLiveAt, sampleIntervalMillis)) {
                        translateWithDeepL(area, state, key, text)
                    }
                }
            }
            if (cloudRetry.waiting) scheduleCloudRetry(request.engine, request.revision)
        })
    }

    private fun applyGeminiPoolWait() {
        val blocked = geminiKeyPool.blockedStatus() ?: return
        cloudRetry.defer(blocked["code"] as? String ?: "GEMINI_RATE_LIMIT",
            blocked["message"] as? String ?: "", blocked["delayMs"] as? Long ?: Long.MAX_VALUE)
    }

    /** Count down locally and resume only current, corroborated text; never replay the backlog. On [decisions]. */
    private fun scheduleCloudRetry(engine: String, revision: Int) {
        val tick = ++cloudRetryTick
        if (cloudRetry.remainingMs == Long.MAX_VALUE) return
        cloudRetryLater(minOf(1000L, cloudRetry.remainingMs)) { cloudRetryStep(tick, engine, revision) }
    }

    private fun cloudRetryLater(delayMillis: Long, work: () -> Unit) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMillis.coerceAtLeast(0) * 1_000_000), decisions, work)
    }

    private fun cloudRetryStep(tick: Int, engine: String, revision: Int) {
        if (tick != cloudRetryTick || closed || !enabled || translationEngine != engine || this.revision != revision) return
        val remaining = cloudRetry.remainingMs
        if (remaining == Long.MAX_VALUE) return
        if (remaining > 0L) {
            if (engine == "gemini") emitGeminiFallbackStatus()
            cloudRetryLater(minOf(1000L, remaining)) { cloudRetryStep(tick, engine, revision) }
            return
        }
        if (cloudRetry.waiting) return
        if (ocrLog.enabled) platform.log("${engine.uppercase()}_RETRY_READY")
        if (engine == "gemini") emit(mapOf("type" to "subtitleOcrStatus", "status" to "Gemini hazır. Güncel altyazı bekleniyor."))
        regionStates.forEachIndexed { index, state ->
            val key = state.sourceKey ?: return@forEachIndexed
            val text = state.sourceText ?: return@forEachIndexed
            val sampleInterval = regionSettings.getOrNull(index)?.sampleIntervalMillis ?: sampleIntervalMillis
            if (state.deepLOcrPolicy.requestKey == key && !state.deepLOcrPolicy.hasPendingRead &&
                (state.visibleSince == null || state.fallbackVisibleKey == key) &&
                cloudRetry.canRetryLatest(state.lastConfirmedLiveAt, sampleInterval)) {
                translateWithDeepL(index, state, key, text)
            }
        }
    }

    /**
     * Only installed ML Kit models, never a download (Android also checks an installed OPUS pack; OPUS comes to iOS in
     * stage 5). English is built in; every other side of the pair needs its own installed model.
     */
    private fun createGeminiLocalFallback() = GeminiLocalFallback(installed = { source, target ->
        val supported = supportedLanguages.ifEmpty { platform.translationLanguages() }
        if (source != target && source in supported && target in supported &&
            listOf(source, target).all { it == "en" || platform.isTranslationModelDownloaded(it) }) setOf("mlkit")
        else emptySet()
    }, translateInstalled = { _, source, target, text ->
        // Android waits up to 15 s for ML Kit (Tasks.await); the fallback queue may wait, never the decisions.
        val done = dispatch_semaphore_create(0)
        var translated: String? = null
        platform.translate(source, target, text) { answer ->
            translated = answer
            dispatch_semaphore_signal(done)
        }
        if (dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, FALLBACK_WAIT_MS * 1_000_000)) != 0L)
            throw IllegalStateException("ML Kit did not answer")
        translated ?: throw IllegalStateException("ML Kit failed")
    })

    private fun emitGeminiFallbackStatus() {
        val status = when (if (cloudRetry.allowsGeminiFallback) geminiFallbackStatus else "idle") {
            "mlkit" -> "Gemini bekliyor. Model B ile yerel çeviri kullanılıyor."
            // iOS has no Model A (OPUS) yet: only Model B's language packs are offered.
            "unavailable" -> "Gemini bekliyor. Bu dil çifti için yerel paket yüklü değil. Model B dil paketini indir. Önbellekteki çeviriler kullanılabilir."
            "failed" -> "Gemini bekliyor. Yerel paket açılamadı. Model B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir."
            else -> if (cloudRetry.remainingMs == Long.MAX_VALUE) "Gemini günlük kotası doldu. Yerel paketler kontrol ediliyor."
                else "Gemini bekliyor. ${(cloudRetry.remainingMs + 999) / 1000} sn sonra güncel altyazıyla yeniden denenecek."
        }
        emit(mapOf("type" to "subtitleOcrStatus", "status" to status))
    }

    private fun translateWithGeminiFallback(index: Int, state: RegionState, key: String, text: String) {
        if (state.fallbackPendingKey == key || !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        state.fallbackPendingKey = key
        latestMarianKeyByRegion[index] = key
        val fallbackRevision = revision
        val source = sourceLanguageCode
        val target = targetLanguageCode
        val local = geminiLocalFallback
        dispatch_async(fallbackQueue) {
            local.cached(source, target, key)?.let { cached ->
                dispatch_async(decisions) { deliverGeminiFallback(index, state, key, text, fallbackRevision, cached) }
                return@dispatch_async
            }
            var current = false
            dispatch_sync(decisions) {
                current = !closed && enabled && fallbackRevision == revision && translationEngine == "gemini" &&
                    cloudRetry.allowsGeminiFallback && latestMarianKeyByRegion[index] == key
                if (current) geminiFallbackStatus = "checking"
            }
            if (!current) return@dispatch_async
            val result = local.translate(source, target, key, text)
            if (!closed) dispatch_async(decisions) { deliverGeminiFallback(index, state, key, text, fallbackRevision, result) }
        }
    }

    private fun deliverGeminiFallback(index: Int, state: RegionState, key: String, text: String, fallbackRevision: Int,
        result: GeminiLocalFallback.Result) {
        if (closed || !enabled || translationEngine != "gemini" || fallbackRevision != revision ||
            !cloudRetry.allowsGeminiFallback || regionStates.getOrNull(index) !== state) return
        if (latestMarianKeyByRegion[index] != key || state.deepLOcrPolicy.hasPendingRead ||
            state.deepLOcrPolicy.requestKey != key ||
            !cloudRetry.isLatestFresh(state.lastConfirmedLiveAt,
                regionSettings.getOrNull(index)?.sampleIntervalMillis ?: sampleIntervalMillis) ||
            !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
            if (state.fallbackPendingKey == key) state.fallbackPendingKey = null
            return
        }
        geminiFallbackStatus = result.engine
        val translated = result.text
        if (!translated.isNullOrBlank()) {
            state.visibleSince = elapsedRealtime()
            state.fallbackVisibleKey = key
            emitSubtitleText(index, text, translated, if (result.fromCache) "live_cache" else "live_translation", result.engine)
        }
        emitGeminiFallbackStatus()
    }

    override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? {
        val stored = translationCache[key]
        val cached = stored ?: if (hudContext) null else similarCoverTranslation(text)
        if (cached != null) return cached.takeUnless { isUntranslatedEcho(text, it) }
        if (request) requestCoverLabel(key, text, hudContext)
        return null
    }

    private fun similarCoverTranslation(text: String): String? {
        val words = coverSimilarityWords(text)
        if (words.size < EARLY_COVER_WORDS) return null
        return recentCoverTranslations.lastOrNull { (source, _) ->
            val other = coverSimilarityWords(source)
            other.isNotEmpty() && words.count { it in other } >= words.size * SIMILAR_COVER_WORDS &&
                other.count { it in words } >= other.size * SIMILAR_COVER_WORDS
        }?.second
    }

    private fun coverSimilarityWords(text: String): Set<String> {
        val words = Regex("""[\p{L}\p{N}]+""").findAll(text.lowercase()).map { it.value }.toList()
        return (words + words.zipWithNext { a, b -> a + b }).toHashSet()
    }

    /** SubtitleOcrController.requestCoverLabel: a prompt label's translation by the selected engine, into the cache. */
    private fun requestCoverLabel(key: String, text: String, hudContext: Boolean) {
        if (closed || !enabled || !liveTranslationSupported() || !coverLabelsInFlight.add(key)) return
        val labelRevision = revision
        val engine = translationEngine
        val source = sourceLanguageCode
        val target = targetLanguageCode
        fun done(translated: String?) {
            dispatch_async(decisions) {
                coverLabelsInFlight.remove(key)
                if (translated.isNullOrBlank() || containsUnknownToken(translated) ||
                    labelRevision != revision || engine != translationEngine) return@dispatch_async
                translationCache[key] = translated
                if (!hudContext) {
                    recentCoverTranslations.removeAll { it.first == text }
                    recentCoverTranslations.addLast(text to translated)
                    while (recentCoverTranslations.size > RECENT_COVER_TRANSLATIONS) recentCoverTranslations.removeFirst()
                }
                if (ocrLog.enabled) platform.log("COVER_LABEL_TRANSLATED engine=$engine source=${logText(text)} output=${logText(translated)}")
            }
        }
        when {
            isCloudEngine() -> {
                val apiKey = when {
                    cloudRetry.waiting || cloudApiKey.isBlank() -> null
                    engine == "gemini" -> geminiKeyPool.acquire()
                    else -> cloudApiKey
                }
                if (apiKey == null) { coverLabelsInFlight.remove(key); return }
                dispatch_async(cloudQueue) {
                    done(runCatching {
                        if (engine == "gemini") geminiEngine.translate(source, target, key, text, apiKey).text
                        else deepLEngine.translate(source, target, key, text, apiKey, COVER_LABEL_AREA,
                            context = if (hudContext) COVER_LABEL_CONTEXT else null).text
                    }.getOrNull())
                }
            }
            engine in LOCAL_ENGINES -> {
                if (!translationModelReady) { coverLabelsInFlight.remove(key); return }
                localTranslate(engine, source, target, text) { done(it) }
            }
            else -> coverLabelsInFlight.remove(key)
        }
    }

    // MARK: - The rest of OcrHost, as SubtitleOcrController gives it

    override fun matchingGameMemory(): GameTranslationMemory? = gameTranslationMemory?.takeIf {
        it.sourceLanguage == sourceLanguageCode && it.targetLanguage == targetLanguageCode
    }
    override fun existingPartialHold(index: Int) = partialHolds[index]
    override fun existingCoverTracker(index: Int) = coverTrackers[index]
    override val screenMenuBackdrop get() = screenScan.menuBackdrop
    override val screenMapPanel get() = screenScan.mapPanel
    override fun screenMenuHolds(now: Long) = screenIndex >= 0 && screenTextOptions.menu && screenMenu.active(now)
    override val screenMenuHoldsAt: (Long) -> Boolean = { now -> screenMenuHolds(now) }
    override val hasGameCheck: () -> Boolean = { selectedGame || gameTranslationMemory != null }
    override fun coverEnabled(index: Int) = regionSettings.getOrNull(index)?.coverEnglish == true
    override fun coverTracker(index: Int) = coverTrackers.getOrPut(index) { SubtitleCoverTracker() }
    override fun elapsedRealtime() = systemNanoTime() / 1_000_000
    override fun showsPackLine(index: Int) = regionStates.getOrNull(index)?.memoryMatchedKey != null
    override fun coverColoursOutdated(index: Int) = coverColorVersions[index] != speakerColours.speakerColors.version
    override fun partialHold(index: Int) = partialHolds.getOrPut(index) { PartialReadHold() }
    override fun sendEvent(event: Map<String, Any?>) = emit(event)
    override fun hudCoverArea(index: Int) = (index >= 0 && (index == screenIndex || index == phoneIndex)) ||
        regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
    override fun targetIsTurkish() = targetLanguageCode.startsWith("tr")

    /** Dublaj bu alanı okur mu (Android SubtitleOcrController.isDubbingArea); VoicePackPlayer.swift. */
    fun isDubbingArea(index: Int, dubbing: DubbingDirector) =
        dubbing.speaksLanguage(targetLanguageCode) && !hudCoverArea(index)
    override fun removeCoverTracker(index: Int): SubtitleCoverTracker? = coverTrackers.remove(index)
    override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) {
        val current = regionSettings
        if (regionIndex in current.indices) {
            regionSettings = current.toMutableList().also {
                it[regionIndex] = if (active) ScreenText.MENU_SETTINGS else ScreenText.SETTINGS
            }
            sampleIntervalMillis = regionSettings.minOf { it.sampleIntervalMillis }
        }
    }

    /** The whole screen's area is switched off (setting or areas changed): its covers go. */
    private fun dropScreenCovers(index: Int) {
        coverLabelsSeen.remove(index)
        coverTrackers.remove(index)?.reset()
        screenItemColours.clear()
        screenColourHold.clear()
        screenUnitColours = emptyList()
        emit(mapOf("type" to "subtitleCovers", "regionIndex" to ScreenText.AREA, "items" to emptyList<Map<String, Any?>>()))
    }

    /** The phone's area is switched off (setting, game or areas changed): its covers go. */
    private fun dropPhoneCovers(index: Int) {
        coverLabelsSeen.remove(index)
        coverTrackers.remove(index)?.reset()
        phone.phoneKinds.clear()
        phone.phoneNotes.clear()
        phone.phoneNoteBoxes = emptyList()
        phone.phoneSurfaces = emptyList()
        phone.phoneBlockColours = emptyList()
        phone.phoneGrounds = emptyList()
        phone.colours.clear()
        phone.phoneScreen = null
        phone.phoneSpan = null
        emit(mapOf("type" to "subtitleCovers", "regionIndex" to GtaPhone.AREA_INCOMING,
            "items" to emptyList<Map<String, Any?>>()))
    }

    /** What the pixel look saved, every 10 s (SCREEN_SCAN_STATS). On [decisions]. */
    private fun logScreenScan(index: Int, now: Long) {
        if (now - screenScanStatsAt < SCREEN_SCAN_STATS_MILLIS) return
        if (screenScanStatsAt != 0L && ocrLog.enabled && screenScan.looks > 0) {
            val share = if (screenScan.cropped == 0) 0.0 else screenScan.croppedShare / screenScan.cropped
            platform.log("SCREEN_SCAN_STATS area=${index + 1} looks=${screenScan.looks} " +
                "reusedSameFrame=${screenScan.reused} noTextSkipped=${screenScan.noText} " +
                "partRead=${screenScan.parts} avgPartShare=${formatFixed(if (screenScan.parts == 0) 0.0 else screenScan.partShare / screenScan.parts, 2)} " +
                "croppedToText=${screenScan.cropped} avgCropShare=${formatFixed(share, 2)} wholeFrame=${screenScan.full}")
        }
        screenScan.resetStats()
        screenScanStatsAt = now
    }

    private fun resetCovers(only: (Int) -> Boolean = { true }) {
        coverTrackers.keys.filter(only).forEach { index ->
            coverLabelsSeen.remove(index)
            coverTrackers.remove(index)?.reset()?.let { emitCovers(index, it) }
        }
    }

    private fun emit(event: Map<String, Any?>) = platform.emit(event)

    private companion object {
        const val IDLE_TURN_MILLIS = 500L
        const val MODEL_RETRY_DELAY_MS = 10_000L
        const val RECENT_COVER_TRANSLATIONS = 24
        const val SIMILAR_COVER_WORDS = 0.85
        const val SCREEN_SCAN_STATS_MILLIS = 10_000L
        /** The Gemini fallback waits this long for ML Kit (Android: Tasks.await 15 s). */
        const val FALLBACK_WAIT_MS = 15_000L
        /** Engines translating on the device with packs checked by [ensureTranslationModel]. */
        val LOCAL_ENGINES = setOf("mlkit", "apple")
        /** A round still under way after this is stuck (Android: CAPTURE_STUCK_MS). */
        const val CAPTURE_STUCK_MS = 8_000L
        // Diagnostics area number of prompt-label translations; DeepL's context for HUD labels (as on Android).
        const val COVER_LABEL_AREA = 99
        const val COVER_LABEL_CONTEXT = "A short label from a video game's on-screen HUD, such as a " +
            "controller button prompt or a menu option (for example SELECT, BACK, TALK). Translate it as a short UI command."
        /** The phone's area shrunk to this for [GtaPhone.locate]. */
        const val PHONE_LOOK_WIDTH = 168
        const val PHONE_LOOK_HEIGHT = 90
    }
}
