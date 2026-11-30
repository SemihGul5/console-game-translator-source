package com.abrebostudio.consolegametranslator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Recognizes subtitle crops from the persistent Remote Play decoder output. */
internal class SubtitleOcrController(
    private val applicationContext: Context,
    private val backgroundFrameProvider: () -> Bitmap?,
    private val emit: (Map<String, Any?>) -> Unit,
    private val croppedFrameProvider: ((List<FloatArray>) -> CroppedVideoFrame?)? = null,
) {
    private val thread = HandlerThread("subtitle-pixel-copy").apply { start() }
    private val handler = Handler(thread.looper)
    private val recognitionExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val marianExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val localTranslationQueue = LatestLocalTranslationQueue(marianExecutor)
    private val deepLExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val deepLDraining = AtomicBoolean(false)
    private val deepLRevision = AtomicInteger()
    @Volatile private var deepLApiKey = ""
    private var deepLConfigSource = ""
    private var deepLConfigTarget = ""
    private val cloudRetry = CloudTranslationRetryPolicy { SystemClock.elapsedRealtime() }
    private val geminiKeyPool = GeminiKeyPool { SystemClock.elapsedRealtime() }
    private var geminiConfiguredKeys = emptyList<String>()
    @Volatile private var geminiPoolRevision = -1
    private var cloudRetryTick: Runnable? = null
    private data class DeepLRequest(val engine: String, val index: Int, val state: RegionState, val key: String,
        val text: String, val source: String, val target: String, val apiKey: String, val revision: Int)
    private val pendingDeepL = java.util.Collections.synchronizedMap(LinkedHashMap<Int, DeepLRequest>())
    // Accessed on the network thread; survives session, engine and API-key changes.
    private val deepLCache by lazy {
        TranslationCacheManager.get(applicationContext).repository.deepL
    }
    private val deepLTranslationEngine by lazy {
        DeepLTranslationEngine(deepLCache, diagnostic = { message ->
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, message)
        })
    }
    // Separate provider/model namespace prevents DeepL and Gemini cache mixing.
    private val geminiCache by lazy {
        TranslationCacheManager.get(applicationContext).repository.gemini
    }
    private val geminiTranslationEngine by lazy {
        GeminiTranslationEngine(geminiCache, diagnostic = { message ->
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, message)
        })
    }
    private fun isCloudEngine() = translationEngine in setOf("deepl", "gemini")
    private fun cloudCache() = if (translationEngine == "gemini") geminiCache else deepLCache
    @Volatile private var geminiFallbackStatus = "idle"
    fun geminiRuntimeStatus(): Map<String, Any?> = if (translationEngine == "gemini")
        cloudRetry.snapshot() + geminiKeyPool.snapshot() +
            ("fallback" to if (cloudRetry.allowsGeminiFallback) geminiFallbackStatus else "idle")
        else mapOf("state" to "idle", "remainingMs" to 0L)
    // Separate local instances/cache: a temporary result must never become a Gemini cache hit.
    private var fallbackMarian: MarianOnDeviceTranslator? = null
    private var fallbackMarianTarget = ""
    private var fallbackMlkit: Translator? = null
    private var fallbackMlkitPair: Pair<String, String>? = null
    private var geminiLocalFallback = createGeminiLocalFallback()
    private val latestMarianKeyByRegion = ConcurrentHashMap<Int, String>()
    // Replaced by [captureWatchdog] when an OCR task never finishes.
    @Volatile private var recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val ocrRecovery = OcrRecoveryPolicy { SystemClock.elapsedRealtime() }
    private val ocrCorrections by lazy {
        try {
            applicationContext.assets.open(OcrCorrectionTable.ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                OcrCorrectionTable.parse(it.readText())
            }
        } catch (error: Exception) {
            if (BuildConfig.DEBUG) Log.w(OCR_LOG_TAG, "OCR_CORRECTIONS_DISABLED error=${error.javaClass.simpleName}")
            OcrCorrectionTable.EMPTY
        }
    }
    private val recoveryRevision = AtomicInteger()
    @Volatile private var selectedGame = false
    @Volatile private var sourceLanguageCode = TranslateLanguage.ENGLISH
    @Volatile private var targetLanguageCode = TranslateLanguage.TURKISH
    @Volatile private var translator: Translator = createTranslator(sourceLanguageCode, targetLanguageCode)
    private var mlkitSourceLanguage = sourceLanguageCode
    private var mlkitTargetLanguage = targetLanguageCode
    @Volatile private var translationModelReady = false
    @Volatile private var translationEngine = "opus"
    @Volatile private var gameTranslationMemory: GameTranslationMemory? = null
    @Volatile private var marianTranslator: MarianOnDeviceTranslator? = null
    @Volatile private var hpltTranslator: HpltCTranslate2? = null
    @Volatile private var marianTargetLanguageCode = "tr"
    @Volatile private var translationModelDownloadInFlight = false
    private var translationModelRetryAfter = 0L
    private val translationCache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) =
            size > if (isCloudEngine()) 1024 else 128
    }
    private val compareResults = LinkedHashMap<String, MutableMap<String, String>>(64, 0.75f, true)
    private val compareInFlight = mutableSetOf<Pair<String, String>>()

    @Volatile private var regions = listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f))
    // "GTA 6 telefonunu çevir": an OCR area of its own after the user's areas
    // while GTA 6 is selected and the setting is on (-1: none). See GtaPhone.
    @Volatile private var gtaPhoneWanted = false
    @Volatile private var gtaPhoneBeside = false
    @Volatile private var phoneIndex = -1
    // "Ekran yazılarını otomatik çevir": an OCR area over the whole frame after
    // the user's areas (and the phone's) while the setting is on (-1: none). See ScreenText.
    @Volatile private var screenTextWanted = false
    @Volatile private var screenTextOptions = ScreenTextOptions()
    @Volatile private var screenIndex = -1
    /** "Menülerde Türkçeyi yanına yaz": menu labels' Turkish next to the English (MenuLayout). */
    @Volatile private var screenMenuBeside = false
    /** Whether a game menu is up (pause menu, map, settings), from the whole screen's reads. */
    private val screenMenu = MenuState()
    @Volatile private var screenMenuLogged = false
    /** The game's colours of this read's screen units ([ScreenColours]), by box (frame). */
    @Volatile private var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
    /** Each shown screen cover's game colours, kept while the cover stays. */
    private val screenItemColours = ConcurrentHashMap<Int, TextColours>()
    /** The cheap pixel look before each whole-screen OCR (ScreenScan) and the last OCR result it may reuse. */
    private val screenScan = ScreenScan()
    @Volatile private var screenLastResult: com.google.mlkit.vision.text.Text? = null
    private var screenScanLuma = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT)
    private var screenScanPixels = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT)
    @Volatile private var screenScanStatsAt = 0L
    /** Every word's box (frame) of the last whole-screen read: what a label written beside its English must not cover. */
    @Volatile private var screenWordBoxes: List<CoverBox> = emptyList()
    /** Message boxes (frame) of the last phone read, with whose each is (null: not told) and whether its place told it. */
    @Volatile private var phoneSurfaces: List<Triple<CoverBox, Boolean?, Boolean>> = emptyList()
    /** Each phone cover's side as shown; it changes only after reads agree (GtaPhoneChat.vote). */
    private val phoneKinds = ConcurrentHashMap<Int, PhoneKind>()
    /** Boxes (frame) of the notes ("New messages") in the last phone read. */
    @Volatile private var phoneNoteBoxes: List<CoverBox> = emptyList()
    /** Phone covers that are notes: beside the phone they are drawn as faded, centred text ([GtaPhone.AREA_NOTE]). */
    private val phoneNotes: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    /** Each kept phone block's box (frame) and colour (blue minus red) in the last read. */
    @Volatile private var phoneBlockColours: List<Pair<CoverBox, Int>> = emptyList()
    /**
     * The phone's screen, left and right edge (frame), held steady across reads:
     * its width changes slowly, its middle follows the sway (CouchSubs holds the
     * phone's panel steady too; idea, no code). When it was last measured.
     */
    @Volatile private var phoneSpan: FloatArray? = null
    @Volatile private var phoneSpanAt = 0L
    /** The phone's text area in the frame and when it was last seen. */
    @Volatile private var phoneScreen: CoverBox? = null
    @Volatile private var phoneScreenAt = 0L
    @Volatile private var phoneCutLogged: Float? = null
    /** Frame heights of certain subtitles this session; short lines there are not signs. */
    private val subtitleBand = SubtitleBand()
    /** "Over the English" covers per OCR area (only the first area offers the mode). */
    private val coverTrackers = ConcurrentHashMap<Int, SubtitleCoverTracker>()
    // Button icons found beside recent OCR reads, per area, keyed by the read's text.
    private val iconReads = ConcurrentHashMap<Int, LinkedHashMap<String, List<ButtonIcon>>>()
    // Prompt labels read in the previous frame per area, and labels being translated.
    private val coverLabelsSeen = ConcurrentHashMap<Int, Set<String>>()
    private val coverLabelsInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    // Per area: words of signs just rejected, block positions of the last frame,
    // and the HUD text on screen (partial reads keep it; see PartialReadHold).
    private val sceneWordMemories = ConcurrentHashMap<Int, SceneWordMemory>()
    private val sceneMotion = ConcurrentHashMap<Int, SceneMotionTracker>()
    private val partialHolds = ConcurrentHashMap<Int, PartialReadHold>()
    @Volatile private var enabled = false
    @Volatile private var sampleIntervalMillis = 100L
    @Volatile private var regionSettings = listOf(OcrRegionSettings())
    private val regionSchedule = OcrRegionSchedule()
    @Volatile private var captureInFlight = false
    private var sampling = false
    private var lastSampleStartedAt = 0L
    private var captureStartedAt = 0L
    /** PowerManager thermal status; from moderate up it slows every area's OCR ([ocrThermalFloorMillis]). */
    @Volatile private var thermalStatus = 0
    /** OCR 1 (index 0) is the dialogue: it slows later and less than the other areas. */
    private fun thermalFloor(index: Int): Long = ocrThermalFloorMillis(thermalStatus, dialogue = index == 0)
    private val thermalListener: Any? = watchThermal()

    private fun watchThermal(): Any? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val power = applicationContext.getSystemService(PowerManager::class.java) ?: return null
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            if (status != thermalStatus) Log.i(OCR_LOG_TAG, "OCR_THERMAL status=$status floorMs=${ocrThermalFloorMillis(status)}")
            thermalStatus = status
        }
        return try {
            power.addThermalStatusListener(java.util.concurrent.Executor { handler.post(it) }, listener)
            listener
        } catch (_: Exception) { null }
    }

    /**
     * An ML Kit task that never calls back would leave [captureInFlight] set and stop OCR for the
     * rest of the session. After [CAPTURE_STUCK_MS] the recognizer is replaced and sampling resumes.
     */
    private val captureWatchdog: Runnable = object : Runnable {
        override fun run() {
            if (closed || !captureInFlight) return
            val stuckFor = SystemClock.elapsedRealtime() - captureStartedAt
            if (stuckFor < CAPTURE_STUCK_MS) { handler.postDelayed(this, CAPTURE_STUCK_MS - stuckFor); return }
            Log.w(OCR_LOG_TAG, "OCR_STUCK ms=$stuckFor recognizer replaced")
            val stuck = recognizer
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try { stuck.close() } catch (_: Exception) { }
            visualOcrCaches.values.forEach { it.clear() }
            captureInFlight = false
            handler.removeCallbacks(sampleRunnable)
            scheduleNext(0)
        }
    }
    private data class RegionState(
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
    private var regionStates = mutableListOf<RegionState>()
    // Detailed OCR/translation diagnostics are debug-only. A device log property
    // must never enable subtitle text logging in a release build.
    private val lastLoggedOcrByRegion = mutableListOf<String>()
    private val lastLoggedLookupByRegion = mutableMapOf<Int, String>()
    private data class PerformanceWindow(var start: Long, var reads: Int = 0, var hits: Int = 0,
        var copyMs: Long = 0, var ocrMs: Long = 0, var lookupMs: Long = 0, var reused: Int = 0, var intervals: Int = 0, var elapsedMs: Long = 0)
    private val performanceWindows = mutableMapOf<Int, PerformanceWindow>()
    private val lastPerformanceReadAt = mutableMapOf<Int, Long>()
    private val visualOcrCaches = ConcurrentHashMap<Int, OcrChangeGate<com.google.mlkit.vision.text.Text>>()
    private var visualPixels = IntArray(0)
    @Volatile private var closed = false

    fun setGameTranslationMemory(memory: GameTranslationMemory?) {
        gameTranslationMemory = memory
        lastPackReads.clear()
        speakerColors.clear()
        recoveryRevision.incrementAndGet()
        visualOcrCaches.clear()
        if (closed) return
        recognitionExecutor.execute {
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

    fun setGameSelected(value: Boolean) {
        if (selectedGame == value) return
        selectedGame = value
        recoveryRevision.incrementAndGet()
        visualOcrCaches.clear()
        ocrRecovery.reset()
    }

    /**
     * "GTA 6 telefonunu çevir": [active] when the setting is on and GTA 6 is the
     * selected game; [beside] draws the chat beside the phone instead of over
     * it. The phone's area itself is added or removed by the next [configure].
     */
    fun setGtaPhone(active: Boolean, beside: Boolean) {
        gtaPhoneWanted = active
        if (gtaPhoneBeside == beside) return
        gtaPhoneBeside = beside
        if (closed) return
        recognitionExecutor.execute {
            val index = phoneIndex
            if (index >= 0) coverTrackers[index]?.current()?.let { emitCovers(index, it) }
        }
    }

    /**
     * "Ekran yazılarını otomatik çevir" and the kinds of screen text to translate.
     * The screen's area itself is added or removed by the next [configure];
     * a kind switched off takes its covers down with the next reads.
     */
    fun setScreenText(active: Boolean, options: ScreenTextOptions, menuBeside: Boolean = false) {
        screenTextOptions = options
        screenMenuBeside = menuBeside
        screenTextWanted = active && options.any
        if (!screenTextWanted || !options.menu) screenMenu.clear()
    }

    /** A menu is up and the user wants menus translated: the user's areas wait, the screen's area reads it all. */
    private fun screenMenuHolds(now: Long) = screenIndex >= 0 && screenTextOptions.menu && screenMenu.active(now)

    /** Called only by the cache worker after translation has stopped. */
    fun awaitCloudWorkBeforeCacheChange() {
        if (!closed) deepLExecutor.submit {}.get(30, TimeUnit.SECONDS)
    }

    fun onManagedCacheChanged() {
        if (closed) return
        recognitionExecutor.execute {
            translationCache.clear()
            regionStates.forEach { resetState(it) }
            latestMarianKeyByRegion.clear()
        }
    }

    /** Replay a cached result for a reattached listener, without translating it again. */
    fun resendCurrentCachedSubtitles() {
        if (closed) return
        recognitionExecutor.execute {
            if (closed || !enabled) return@execute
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
                    state.visibleSince = SystemClock.elapsedRealtime()
                    state.fallbackVisibleKey = null
                    emitSubtitleText(index, text, cached, "live_cache", translationEngine)
                } else if (translationEngine == "gemini" && state.fallbackVisibleKey == key) {
                    geminiLocalFallback.cached(sourceLanguageCode, targetLanguageCode, key)?.let { local ->
                        if (canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                            emitSubtitleText(index, text, local.text.orEmpty(), "live_cache", local.engine)
                        }
                    }
                }
            }
        }
    }

    fun configure(
        normalizedRegions: List<FloatArray>,
        isEnabled: Boolean,
        rateHz: Double,
        holdSeconds: Float,
        shouldAutoHide: Boolean,
        autoHideAfterSeconds: Float,
        sourceLanguage: String,
        targetLanguage: String,
        imagePreprocessingModes: List<Int>,
        imageDialogueFilters: List<Boolean>,
        imageCaptureScale: Float,
        selectedTranslationEngine: String = "opus",
        independentRegionSettings: List<OcrRegionSettings> = emptyList(),
        selectedDeepLApiKey: String = "",
        selectedGeminiApiKey: String = "",
        selectedGeminiApiKeys: List<String> = emptyList(),
        hasSelectedGame: Boolean = false,
    ) {
        setGameSelected(hasSelectedGame)
        val geminiKeys = (selectedGeminiApiKeys.ifEmpty { listOf(selectedGeminiApiKey) })
            .filter { it.isNotBlank() }.distinct().take(GeminiKeyList.MAX_KEYS)
        val selectedCloudKey = if (selectedTranslationEngine == "gemini") geminiKeys.firstOrNull().orEmpty() else selectedDeepLApiKey
        val deepLChanged = deepLApiKey != selectedCloudKey ||
            (selectedTranslationEngine == "gemini" && geminiConfiguredKeys != geminiKeys) ||
            deepLConfigSource != sourceLanguage || deepLConfigTarget != targetLanguage ||
            translationEngine != selectedTranslationEngine || enabled != isEnabled
        if (deepLChanged) {
            deepLRevision.incrementAndGet()
            pendingDeepL.clear()
            localTranslationQueue.clear()
        }
        val configurationRevision = deepLRevision.get()
        deepLApiKey = selectedCloudKey
        geminiConfiguredKeys = geminiKeys
        deepLConfigSource = sourceLanguage
        deepLConfigTarget = targetLanguage
        val previousRegions = regions
        val userRegions = normalizedRegions.filter { it.size >= 4 }.take(12).map { it.copyOfRange(0, 4) }
            .ifEmpty { listOf(floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)) }
        // The GTA 6 phone's own area comes after the user's areas.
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
        // Remembered subtitle heights belong to the old OCR areas.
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
        }
        while (regionStates.size < regions.size) regionStates.add(RegionState())
        while (regionStates.size > regions.size) regionStates.removeAt(regionStates.lastIndex)
        val shouldResetRecognizedText = isEnabled && !enabled
        enabled = isEnabled

        val preprocessingModes = List(regions.size) { index ->
            imagePreprocessingModes.getOrNull(index)?.coerceIn(0, 9)
                ?: imagePreprocessingModes.firstOrNull()?.coerceIn(0, 9)
                ?: 0
        }
        val dialogueFilters = List(regions.size) { index ->
            imageDialogueFilters.getOrNull(index) ?: imageDialogueFilters.firstOrNull() ?: false
        }
        regionSettings = List(regions.size) { index ->
            if (index == nextPhone) return@List GtaPhone.SETTINGS
            if (index == nextScreen) return@List ScreenText.SETTINGS
            independentRegionSettings.getOrNull(index) ?: OcrRegionSettings(
                sampleRateHz = rateHz.coerceIn(0.25, 20.0),
                preprocessingMode = preprocessingModes[index],
                dialogueFilter = dialogueFilters[index],
                captureScale = normalizeCaptureScale(imageCaptureScale),
                holdMillis = (holdSeconds.coerceIn(0f, 10f) * 1000).toLong(),
                autoHideMillis = (autoHideAfterSeconds.coerceIn(0.5f, 30f) * 1000).toLong(),
            )
        }
        sampleIntervalMillis = regionSettings.minOf { it.sampleIntervalMillis }
        // Covers belong to the area's current place and mode; stale ones are taken down.
        if (regionsChanged || !isEnabled) resetCovers() else resetCovers { index -> !coverEnabled(index) }
        val safeEngine = selectedTranslationEngine.takeIf { it in setOf("mlkit", "opus", "deepl", "gemini") } ?: "opus"
        val safeMarianTarget = if (safeEngine == "hplt") "tr" else
            targetLanguage.takeIf { it in OfflineMarianCatalog.targetCodes } ?: "tr"
        if (marianTargetLanguageCode != safeMarianTarget) {
            marianTargetLanguageCode = safeMarianTarget
            marianExecutor.execute {
                synchronized(this) {
                    marianTranslator?.close()
                    marianTranslator = null
                }
            }
        }
        if (translationEngine != safeEngine) {
            translationEngine = safeEngine
            translationCache.clear()
            regionStates.forEach { resetState(it) }
            latestMarianKeyByRegion.clear()
            marianExecutor.execute {
                synchronized(this) {
                    if (safeEngine != "opus") {
                        marianTranslator?.close()
                        marianTranslator = null
                    }
                    if (safeEngine != "hplt") {
                        hpltTranslator?.close()
                        hpltTranslator = null
                    }
                }
            }
        }
        if (!closed) {
            recognitionExecutor.execute {
                if (closed || configurationRevision != deepLRevision.get()) return@execute
                if (deepLChanged) {
                    cloudRetry.clear()
                    // A cancelled local job must not leave the same reading
                    // permanently marked as translating after a revision change.
                    regionStates.forEach { it.translatingKey = null; it.fallbackPendingKey = null }
                    geminiKeyPool.configure(geminiKeys)
                    geminiPoolRevision = configurationRevision
                    geminiFallbackStatus = "idle"
                    geminiLocalFallback = createGeminiLocalFallback()
                    marianExecutor.execute { closeGeminiFallbackModels() }
                    cloudRetryTick?.let { handler.removeCallbacks(it) }
                    if (safeEngine in setOf("deepl", "gemini")) {
                        translationCache.clear()
                        regionStates.forEach { resetState(it) }
                    }
                }
                if (translationEngine == "hplt") {
                    setTranslationLanguages(TranslateLanguage.ENGLISH, TranslateLanguage.TURKISH)
                } else {
                    setTranslationLanguages(sourceLanguage, targetLanguage)
                }
                if (enabled && translationEngine == "mlkit") ensureTranslationModel()
                if (enabled && translationEngine == "opus" && liveTranslationSupported()) warmMarianModel()
                if (enabled && translationEngine == "hplt") warmHpltModel()
            }
        }
        if (shouldResetRecognizedText && !closed) {
            recognitionExecutor.execute {
                regionStates.forEach { resetState(it) }
            }
        }
        if (enabled) startSampling() else stopSampling()
    }

    private fun setTranslationLanguages(source: String, target: String) {
        if (isCloudEngine()) {
            sourceLanguageCode = source
            targetLanguageCode = target
            return
        }
        if (source !in TranslateLanguage.getAllLanguages() || target !in TranslateLanguage.getAllLanguages()) {
            // Prepared dictionaries can support targets beyond the live engine.
            sourceLanguageCode = source
            targetLanguageCode = target
            translationCache.clear()
            regionStates.forEach { resetState(it) }
            return
        }
        val safeSource = TranslateLanguage.getAllLanguages().firstOrNull { it == source } ?: TranslateLanguage.ENGLISH
        var safeTarget = TranslateLanguage.getAllLanguages().firstOrNull { it == target } ?: TranslateLanguage.TURKISH
        if (safeSource == safeTarget) {
            safeTarget = if (safeSource == TranslateLanguage.TURKISH) TranslateLanguage.ENGLISH else TranslateLanguage.TURKISH
        }
        if (safeSource == sourceLanguageCode && safeTarget == targetLanguageCode &&
            safeSource == mlkitSourceLanguage && safeTarget == mlkitTargetLanguage) return
        val oldTranslator = translator
        sourceLanguageCode = safeSource
        targetLanguageCode = safeTarget
        mlkitSourceLanguage = safeSource
        mlkitTargetLanguage = safeTarget
        translator = createTranslator(safeSource, safeTarget)
        translationCache.clear()
        translationModelReady = false
        translationModelDownloadInFlight = false
        translationModelRetryAfter = 0L
        regionStates.forEach { resetState(it) }
        try { oldTranslator.close() } catch (_: Exception) { }
    }

    /** Download/check the model once up front instead of adding this task to every subtitle. */
    private fun ensureTranslationModel() {
        if (closed || translationModelReady || translationModelDownloadInFlight) return
        if (SystemClock.elapsedRealtime() < translationModelRetryAfter) return
        translationModelDownloadInFlight = true
        val selectedTranslator = translator
        selectedTranslator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener(recognitionExecutor) {
                if (selectedTranslator !== translator) return@addOnSuccessListener
                translationModelDownloadInFlight = false
                translationModelReady = true
                regionStates.forEachIndexed { index, state ->
                    val text = state.sourceText
                    val key = state.sourceKey
                    if (text != null && key != null && enabled) translate(index, state, key, text)
                }
            }
            .addOnFailureListener(recognitionExecutor) {
                if (selectedTranslator !== translator) return@addOnFailureListener
                translationModelDownloadInFlight = false
                translationModelRetryAfter = SystemClock.elapsedRealtime() + MODEL_RETRY_DELAY_MS
                emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri modeli hazır değil"))
            }
    }

    private fun createTranslator(source: String, target: String): Translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build(),
    )

    fun captureOnce(regionIndex: Int = 0, completion: (String, Map<String, Any?>?) -> Unit) {
        handler.post { capture(debugOnly = true, completion = completion, compareVariants = true, debugRegionIndex = regionIndex) }
    }

    fun close() {
        closed = true
        deepLRevision.incrementAndGet()
        pendingDeepL.clear()
        localTranslationQueue.clear()
        deepLExecutor.shutdownNow()
        visualOcrCaches.clear()
        sampling = false
        handler.removeCallbacksAndMessages(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let {
            try { applicationContext.getSystemService(PowerManager::class.java)?.removeThermalStatusListener(it) } catch (_: Exception) { }
        }
        recognitionExecutor.shutdownNow()
        try {
            marianExecutor.execute {
                closeGeminiFallbackModels()
                try { marianTranslator?.close() } catch (_: Exception) { }
                try { hpltTranslator?.close() } catch (_: Exception) { }
            }
            marianExecutor.shutdown()
        } catch (_: Exception) { marianTranslator?.close() }
        try { recognizer.close() } catch (_: Exception) { }
        try { translator.close() } catch (_: Exception) { }
        thread.quitSafely()
    }

    private fun startSampling() {
        if (closed || sampling) return
        sampling = true
        scheduleNext(0)
    }

    private fun stopSampling() {
        sampling = false
        handler.removeCallbacks(sampleRunnable)
    }

    private val sampleRunnable = Runnable {
        if (!sampling || closed) return@Runnable
        if (captureInFlight) return@Runnable
        lastSampleStartedAt = SystemClock.elapsedRealtime()
        capture(debugOnly = false, completion = null)
        if (!captureInFlight) scheduleNext(nextOcrSampleDelay(lastSampleStartedAt, SystemClock.elapsedRealtime(),
            maxOf(sampleIntervalMillis, thermalFloor(0))))
    }

    private fun scheduleNext(delayMillis: Long) {
        if (sampling && !closed) handler.postDelayed(sampleRunnable, delayMillis)
    }

    private fun finishCapture() {
        handler.post {
            captureInFlight = false
            handler.removeCallbacks(captureWatchdog)
            handler.removeCallbacks(sampleRunnable)
            scheduleNext(regionSchedule.nextDelay(SystemClock.elapsedRealtime(), regionSettings, ::thermalFloor))
        }
    }

    private fun capture(
        debugOnly: Boolean,
        completion: ((String, Map<String, Any?>?) -> Unit)?,
        compareVariants: Boolean = false,
        debugRegionIndex: Int = 0,
    ) {
        if (closed || (!debugOnly && (!enabled || !TranslationAccessController.get(applicationContext).hasAccess()))) {
            completion?.invoke("OCR kapalı", null)
            return
        }
        if (captureInFlight) {
            completion?.invoke("Önceki OCR karesi hâlâ işleniyor", null)
            return
        }
        val copyStartedAt = SystemClock.elapsedRealtime()
        val allRegions = regions
        val settingsSnapshot = regionSettings
        val indices = if (debugOnly) listOf(debugRegionIndex.coerceIn(0, allRegions.lastIndex))
            else regionSchedule.dueIndices(copyStartedAt, settingsSnapshot, ::thermalFloor).filter { it < allRegions.size }
        if (indices.isEmpty()) return
        val regionSnapshot = indices.map { allRegions[it] }
        var captured: CroppedVideoFrame? = null
        val backgroundFrame = try {
            if (croppedFrameProvider != null) {
                captured = croppedFrameProvider.invoke(regionSnapshot)
                captured?.bitmap
            } else backgroundFrameProvider()
        } catch (_: Exception) {
            null
        }
        if (backgroundFrame == null) {
            completion?.invoke("Video karesi henüz hazır değil", null)
            return
        }
        val sourceWidth = captured?.sourceWidth ?: backgroundFrame.width
        val sourceHeight = captured?.sourceHeight ?: backgroundFrame.height
        val selectedBounds = regionSnapshot.map { normalizedCrop(sourceWidth, sourceHeight, it) }
        val bounds = captured?.bounds ?: Rect(
            selectedBounds.minOf { it.left }, selectedBounds.minOf { it.top },
            selectedBounds.maxOf { it.right }, selectedBounds.maxOf { it.bottom },
        )
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            backgroundFrame.recycle()
            completion?.invoke("OCR alanı boş", null)
            return
        }
        captureInFlight = true
        captureStartedAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(captureWatchdog)
        handler.postDelayed(captureWatchdog, CAPTURE_STUCK_MS)
        try {
            if (!debugOnly) regionSchedule.sampled(indices, copyStartedAt)
            val bitmap = backgroundFrame
            val copyMillis = SystemClock.elapsedRealtime() - copyStartedAt
            val cropStartedAt = SystemClock.elapsedRealtime()
            val unionBitmap = if (captured != null) bitmap else cropFallback(bitmap, bounds, sourceWidth, sourceHeight)
            val croppedBitmaps = cropSelectedRegions(unionBitmap, bounds, selectedBounds).mapIndexed { offset, crop ->
                val captureScale = settingsSnapshot.getOrNull(indices[offset])?.captureScale ?: 1f
                val scale = (sourceWidth * captureScale).roundToInt().coerceIn(1, MAX_COPY_WIDTH).toFloat() / sourceWidth
                val scaled = Bitmap.createScaledBitmap(crop,
                    (crop.width * scale).roundToInt().coerceAtLeast(1),
                    (crop.height * scale).roundToInt().coerceAtLeast(1), true)
                if (scaled !== crop) crop.recycle()
                scaled
            }
            val cropMillis = SystemClock.elapsedRealtime() - cropStartedAt
            // Each selected crop is an independent bitmap. Release both source
            // buffers after cropping.
            if (unionBitmap !== bitmap) unionBitmap.recycle()
            bitmap.recycle()
            if (debugOnly && compareVariants) {
                val raw = croppedBitmaps.first()
                croppedBitmaps.drop(1).forEach { it.recycle() }
                compareOcrVariants(raw, copyMillis, cropMillis, completion)
            } else {
                if (debugOnly) {
                    val preprocessingStartedAt = SystemClock.elapsedRealtime()
                    val preprocessingMode = settingsSnapshot.getOrNull(indices.first())?.preprocessingMode ?: 0
                    val processed = preprocessCrop(croppedBitmaps.first(), preprocessingMode)
                    if (processed !== croppedBitmaps.first()) croppedBitmaps.first().recycle()
                    val preprocessMillis = SystemClock.elapsedRealtime() - preprocessingStartedAt
                    recognize(
                        processed, indices.first(), copyMillis, cropMillis, preprocessMillis, true, completion,
                        preprocessingMode = preprocessingMode,
                    )
                    croppedBitmaps.drop(1).forEach { it.recycle() }
                } else recognizeRegions(croppedBitmaps, indices, settingsSnapshot, copyMillis, cropMillis)
            }
        } catch (error: Exception) {
            if (!backgroundFrame.isRecycled) backgroundFrame.recycle()
            captureInFlight = false
            completion?.invoke("Video karesi işlenemedi", null)
            if (diagnosticsEnabled()) {
                Log.w("GameTranslateOcr", "Could not process video frame", error)
            } else {
                Log.w("GameTranslateOcr", "Could not process video frame ${error.javaClass.simpleName}")
            }
        }
    }

    private fun normalizedCrop(width: Int, height: Int, value: FloatArray): Rect {
        val bounds = ocrFrameBounds(width, height, value)
        return Rect(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    /** Combines only user-selected crops; pixels between selected regions never reach OCR. */
    private fun cropSelectedRegions(union: Bitmap, unionBounds: Rect, selected: List<Rect>): List<Bitmap> {
        val scaleX = union.width.toFloat() / unionBounds.width()
        val scaleY = union.height.toFloat() / unionBounds.height()
        val sources = selected.map { rect ->
            Rect(
                ((rect.left - unionBounds.left) * scaleX).toInt().coerceIn(0, union.width - 1),
                ((rect.top - unionBounds.top) * scaleY).toInt().coerceIn(0, union.height - 1),
                ((rect.right - unionBounds.left) * scaleX).toInt().coerceIn(1, union.width),
                ((rect.bottom - unionBounds.top) * scaleY).toInt().coerceIn(1, union.height),
            )
        }.map { it.apply { right = right.coerceAtLeast(left + 1); bottom = bottom.coerceAtLeast(top + 1) } }
        return sources.map { source ->
            val crop = Bitmap.createBitmap(union, source.left, source.top, source.width(), source.height())
            if (crop === union) crop.copy(Bitmap.Config.ARGB_8888, false) else crop
        }
    }

    private fun cropFallback(bitmap: Bitmap, sourceBounds: Rect, sourceWidth: Int, sourceHeight: Int): Bitmap {
        val sx = bitmap.width.toFloat() / sourceWidth
        val sy = bitmap.height.toFloat() / sourceHeight
        val left = (sourceBounds.left * sx).toInt().coerceIn(0, bitmap.width - 1)
        val top = (sourceBounds.top * sy).toInt().coerceIn(0, bitmap.height - 1)
        val right = max(left + 1, (sourceBounds.right * sx).toInt()).coerceAtMost(bitmap.width)
        val bottom = max(top + 1, (sourceBounds.bottom * sy).toInt()).coerceAtMost(bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    /** Applies optional enhancement only after the exact user-selected crop. */
    private fun preprocessCrop(source: Bitmap, mode: Int): Bitmap {
        if (mode == 0) return source
        val width = source.width
        val height = source.height
        val size = width * height
        val input = IntArray(size)
        source.getPixels(input, 0, width, 0, 0, width, height)
        if (mode == 8) return isolateYellowText(input, width, height)
        if (mode == 9) return adaptiveColorChannel(input, width, height)
        // Mode 2 only needs the source pixels for this grayscale conversion;
        // reuse the pixel array to avoid a second full-size allocation.
        val gray = if (mode == 2) input else IntArray(size)
        var sum = 0L
        for (i in input.indices) {
            val pixel = input[i]
            val value = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
            gray[i] = value
            sum += value
        }
        if (mode in 5..7) {
            val brightTextOnDark = when (mode) {
                5 -> true
                6 -> false
                else -> sum / size < 128
            }
            return adaptiveThreshold(gray, width, height, brightTextOnDark, 2)
        }
        // Modes 1, 2 and 4 read only the current gray pixel after their
        // neighborhood/integral data is ready, so the output can reuse gray.
        val output = if (mode == 1 || mode == 2 || mode == 4) gray else IntArray(size)
        if (mode == 1) {
            for (i in gray.indices) {
                val value = (((gray[i] - 128) * 1.65f) + 128f).toInt().coerceIn(0, 255)
                output[i] = Color.rgb(value, value, value)
            }
        } else if (mode == 3) {
            // Mild unsharp mask to restore subtitle edges softened by stream
            // compression. This runs on the already cropped OCR bitmap only.
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var neighborhood = 0
                    var samples = 0
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, width - 1)
                        val ny = (y + dy).coerceIn(0, height - 1)
                        neighborhood += gray[ny * width + nx]
                        samples++
                    }
                    val index = y * width + x
                    val blur = neighborhood / samples
                    val value = (gray[index] + (gray[index] - blur) * 1.5f)
                        .toInt().coerceIn(0, 255)
                    output[index] = Color.rgb(value, value, value)
                }
            }
        } else if (mode == 4) {
            // Local contrast normalization compensates for gradients and glow
            // using one integer integral image and a fixed local gain.
            val integral = buildIntegralImage(gray, width, height)
            val stride = width + 1
            val radius = 12
            for (y in 0 until height) {
                val top = (y - radius).coerceAtLeast(0)
                val bottom = (y + radius + 1).coerceAtMost(height)
                for (x in 0 until width) {
                    val left = (x - radius).coerceAtLeast(0)
                    val right = (x + radius + 1).coerceAtMost(width)
                    val area = (right - left) * (bottom - top)
                    val sumLocal = integral[bottom * stride + right] - integral[top * stride + right] -
                        integral[bottom * stride + left] + integral[top * stride + left]
                    val localMean = sumLocal / area
                    val index = y * width + x
                    val value = (128 + (gray[index] - localMean) * 2)
                        .coerceIn(0, 255)
                    output[index] = Color.rgb(value, value, value)
                }
            }
        } else {
            // Integral image makes adaptive thresholding O(width * height),
            // keeping the optional filter cheap even for 3x crops.
            val stride = width + 1
            val integral = IntArray((width + 1) * (height + 1))
            for (y in 0 until height) {
                var rowSum = 0
                for (x in 0 until width) {
                    rowSum += gray[y * width + x]
                    integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + rowSum
                }
            }
            val radius = 12
            val brightTextOnDark = sum / size < 128
            for (y in 0 until height) {
                val top = (y - radius).coerceAtLeast(0)
                val bottom = (y + radius + 1).coerceAtMost(height)
                for (x in 0 until width) {
                    val left = (x - radius).coerceAtLeast(0)
                    val right = (x + radius + 1).coerceAtMost(width)
                    val area = (right - left) * (bottom - top)
                    val localSum = integral[bottom * stride + right] - integral[top * stride + right] -
                        integral[bottom * stride + left] + integral[top * stride + left]
                    val localMean = localSum / area
                    val glyph = if (brightTextOnDark) gray[y * width + x] > localMean + 8
                        else gray[y * width + x] < localMean - 8
                    val value = if (glyph) 0 else 255
                    output[y * width + x] = Color.rgb(value, value, value)
                }
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    /** Fast color-difference mask for yellow game text over blue/cool backgrounds. */
    private fun isolateYellowText(pixels: IntArray, width: Int, height: Int): Bitmap {
        val output = IntArray(pixels.size)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            // Blue/cyan backgrounds have a large blue channel. Yellow glyphs
            // have both red and green above blue; this simple chroma contrast
            // preserves that distinction instead of flattening it to grayscale.
            val yellowContrast = minOf(red, green) - blue
            val isYellowGlyph = red >= 90 && green >= 75 && yellowContrast >= 18
            output[index] = if (isYellowGlyph) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    /** Picks the RGB channel with the strongest per-crop contrast, then thresholds it. */
    private fun adaptiveColorChannel(pixels: IntArray, width: Int, height: Int): Bitmap {
        val sums = LongArray(3)
        val squaredSums = LongArray(3)
        var sampleCount = 0
        // Estimate channel contrast on a sparse grid to keep this adaptive
        // choice cheap; the selected channel is still applied to every pixel.
        for (y in 0 until height step 8) {
            for (x in 0 until width step 8) {
                val pixel = pixels[y * width + x]
                val red = Color.red(pixel).toLong()
                val green = Color.green(pixel).toLong()
                val blue = Color.blue(pixel).toLong()
                sums[0] += red
                sums[1] += green
                sums[2] += blue
                squaredSums[0] += red * red
                squaredSums[1] += green * green
                squaredSums[2] += blue * blue
                sampleCount++
            }
        }
        val count = sampleCount.toDouble()
        var selectedChannel = 0
        var highestVariance = -1.0
        for (channel in 0..2) {
            val mean = sums[channel] / count
            val variance = squaredSums[channel] / count - mean * mean
            if (variance > highestVariance) {
                highestVariance = variance
                selectedChannel = channel
            }
        }
        val channelPixels = IntArray(pixels.size)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            channelPixels[index] = when (selectedChannel) {
                0 -> Color.red(pixel)
                1 -> Color.green(pixel)
                else -> Color.blue(pixel)
            }
        }
        val brightTextOnDark = sums[selectedChannel] / count < 128.0
        return adaptiveThreshold(
            channelPixels,
            width,
            height,
            brightTextOnDark,
            thresholdOffset = 4,
        )
    }

    /** Local adaptive thresholding with selectable light/dark text polarity. */
    private fun adaptiveThreshold(
        gray: IntArray,
        width: Int,
        height: Int,
        brightTextOnDark: Boolean,
        thresholdOffset: Int,
    ): Bitmap {
        val stride = width + 1
        val integral = buildIntegralImage(gray, width, height)
        // The integral image already contains all neighborhood data, so gray
        // can be overwritten in place as each output pixel is produced.
        val output = gray
        val radius = 12
        for (y in 0 until height) {
            val top = (y - radius).coerceAtLeast(0)
            val bottom = (y + radius + 1).coerceAtMost(height)
            for (x in 0 until width) {
                val left = (x - radius).coerceAtLeast(0)
                val right = (x + radius + 1).coerceAtMost(width)
                val area = (right - left) * (bottom - top)
                val sumLocal = integral[bottom * stride + right] - integral[top * stride + right] -
                    integral[bottom * stride + left] + integral[top * stride + left]
                val localMean = sumLocal / area
                val pixel = gray[y * width + x]
                // A small offset keeps faint strokes while the local mean adapts
                // to gradients. Users can force either text polarity.
                val isGlyph = if (brightTextOnDark) {
                    pixel >= localMean + thresholdOffset
                } else {
                    pixel <= localMean - thresholdOffset
                }
                output[y * width + x] = if (isGlyph) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    private fun buildIntegralImage(gray: IntArray, width: Int, height: Int): IntArray {
        val stride = width + 1
        val integral = IntArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0
            for (x in 0 until width) {
                rowSum += gray[y * width + x]
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + rowSum
            }
        }
        return integral
    }

    /** Compare all preprocessing variants on one copied game frame and one selected crop. */
    private fun compareOcrVariants(
        raw: Bitmap,
        copyMs: Long,
        cropMs: Long,
        completion: ((String, Map<String, Any?>?) -> Unit)?,
    ) {
        val grayStartedAt = SystemClock.elapsedRealtime()
        val gray = preprocessCrop(raw, 1)
        val grayMs = SystemClock.elapsedRealtime() - grayStartedAt
        val thresholdStartedAt = SystemClock.elapsedRealtime()
        val threshold = preprocessCrop(raw, 2)
        val thresholdMs = SystemClock.elapsedRealtime() - thresholdStartedAt
        val results = linkedMapOf<String, String>()
        val measurements = linkedMapOf<String, Map<String, Any?>>()
        fun finishIfReady() {
            if (results.size < 3) return
            fun row(name: String, label: String) = "$label (${measurements[name]?.get("ocrMs") ?: "?"} ms, güven ${measurements[name]?.get("ocrConfidence") ?: "?"}): ${results[name]}"
            val combined = "${row("ham", "Ham")}\n${row("kontrast", "Kontrast")}\n${row("adaptif", "Adaptif")}"
            completion?.invoke(
                combined,
                mapOf("copyMs" to copyMs, "cropMs" to cropMs, "preprocessMs" to (grayMs + thresholdMs),
                    "cropWidth" to raw.width, "cropHeight" to raw.height, "variants" to measurements),
            )
        }
        fun recognizeVariant(
            bitmap: Bitmap,
            name: String,
            mode: Int,
            preprocessMs: Long,
            release: Boolean,
            next: (() -> Unit)? = null,
        ) {
            recognize(bitmap, 0, copyMs, cropMs, preprocessMs, true, { text, timings ->
                results[name] = text
                if (timings != null) measurements[name] = timings
                next?.invoke() ?: finishIfReady()
            }, releaseCaptureWhenDebugDone = release, preprocessingMode = mode)
        }
        recognizeVariant(raw, "ham", 0, 0, false) {
            recognizeVariant(gray, "kontrast", 1, grayMs, false) {
                recognizeVariant(threshold, "adaptif", 2, thresholdMs, true)
            }
        }
    }

    private fun recognize(
        bitmap: Bitmap,
        regionIndex: Int,
        copyMillis: Long,
        cropMillis: Long,
        preprocessMillis: Long,
        debugOnly: Boolean,
        completion: ((String, Map<String, Any?>?) -> Unit)?,
        releaseCaptureWhenDebugDone: Boolean = true,
        preprocessingMode: Int = 0,
        dialogueFilter: Boolean = false,
        recoveryRaw: Bitmap? = null,
        // The whole screen's area: the part of the frame [bitmap] shows (else the area itself),
        // a result to use again instead of OCR, and a hook for each new OCR result.
        cropRegion: FloatArray? = null,
        reuseResult: com.google.mlkit.vision.text.Text? = null,
        onFreshResult: ((com.google.mlkit.vision.text.Text) -> Unit)? = null,
    ) {
        val ocrStartedAt = SystemClock.elapsedRealtime()
        val frameRevision = deepLRevision.get()
        val recoveryEpoch = recoveryRevision.get()
        val owned = linkedSetOf(bitmap).apply { recoveryRaw?.let { add(it) } }
        var totalPreprocessMillis = preprocessMillis
        var attempts = 0
        val visualKey = if (!debugOnly && cropRegion == null) {
            val count = bitmap.width * bitmap.height
            if (visualPixels.size < count) visualPixels = IntArray(count)
            bitmap.getPixels(visualPixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            ocrFrameSignature(bitmap.width, bitmap.height, visualPixels)
        } else null
        val visualCache = if (!debugOnly) visualOcrCaches.getOrPut(regionIndex) {
            // OCR 1 is the dialogue: never read less often just because it was empty a while.
            OcrChangeGate(idleReadMillis = if (regionIndex == 0) 0L else 200L)
        } else null
        data class Evaluated(
            val result: com.google.mlkit.vision.text.Text,
            val rawText: String,
            val rawConfidence: Float,
            val selected: SubtitleOcrRead,
            val memory: GameTranslationMemory?,
            val lookupMillis: Long,
            val coverUnits: List<CoverUnit>? = null,
            val icons: List<ButtonIcon> = emptyList(),
            val coverSender: String? = null,
        ) {
            fun recoveryRead() = OcrRecoveryPolicy.Read(rawText, rawConfidence, selected.text, selected.confidence)
        }
        fun evaluate(result: com.google.mlkit.vision.text.Text): Evaluated {
            // In-world text (licence plates, signs, shirts, posters) is not a subtitle
            // even inside the subtitle area: it never reaches JSON lookup or translation.
            val region = cropRegion ?: regions.getOrNull(regionIndex)
            // Only a wide, centred area holds subtitles; a phone or mission area
            // keeps its short UI lines (plates and tilted text are dropped everywhere).
            val phoneArea = regionIndex == phoneIndex && regionIndex >= 0
            // The whole screen's area is wide and centred but holds no subtitles.
            val screenArea = regionIndex == screenIndex && regionIndex >= 0
            val subtitleRegion = !screenArea && !phoneArea && (region?.let(::isSubtitleShapedRegion) ?: true)
            val sceneBlocks = result.textBlocks.map { block ->
                val sceneLines = block.lines.map { it.toSceneTextLine(bitmap.width, bitmap.height) }
                Triple(block, sceneLines, region?.let { scenePlacement(sceneLines, it) })
            }
            // Learn this frame's certain subtitle heights first, so a short reply
            // beside them in the same frame is judged with them.
            if (!debugOnly && subtitleRegion) sceneBlocks.forEach { (_, sceneLines, placement) ->
                if (placement != null && sceneTextReason(sceneLines) == null && isCertainSubtitle(sceneLines, placement))
                    subtitleBand.remember(placement)
            }
            val shapeReasons = sceneBlocks.map { (_, sceneLines, placement) ->
                sceneTextReason(sceneLines, placement, subtitleBand, subtitleRegion)
            }
            // World text seen moments ago: a straight piece of a tilted sign
            // ("SUIT") and blocks that move with the camera are not subtitles.
            val now = SystemClock.elapsedRealtime()
            val sceneWords = if (debugOnly) null else sceneWordMemories.getOrPut(regionIndex) { SceneWordMemory() }
            val motion = if (debugOnly) null else sceneMotion.getOrPut(regionIndex) { SceneMotionTracker() }
            // Tilt is certain enough to learn from everywhere; plates and signs only in the
            // subtitle strip (a HUD prompt beside its button glyph, "DIVE G1", can look like a
            // plate code). A plate's words are also matched with OCR's look-alike letters
            // later ("DLD LRR" after "D1D LRR"; CouchSubs remembers plate rejects too, idea only).
            sceneBlocks.forEachIndexed { blockIndex, (block, _, _) ->
                val plate = isPlateCode(block.text) || isLetterPlate(block.text)
                when (shapeReasons[blockIndex]) {
                    "tilted" -> if (!phoneArea) sceneWords?.remember(block.text, now, plate = plate)
                    "plate", "sign" -> if (subtitleRegion) sceneWords?.remember(block.text, now, plate = true)
                }
            }
            val sceneKept = sceneBlocks.filterIndexed { blockIndex, (block, sceneLines, placement) ->
                val moved = motion != null && sceneBox(sceneLines, bitmap.width, bitmap.height)
                    ?.let { box -> motion.moved(ocrStartedAt, now, block.text, box) } == true
                // A map legend line ("2D VIEW") looks like a plate code; interface words stay.
                val reason = shapeReasons[blockIndex]?.takeUnless { shape ->
                    (screenArea && shape == "plate" && block.lines.any { line -> isUiCommand(line.text) }) ||
                        // The GTA 6 phone tilts in the hand while walking: its lines are no sign seen
                        // from the side (its own panel test stands in).
                        (phoneArea && shape == "tilted")
                } ?: when {
                    // The phone sways in the hand; its own panel test stands in for these.
                    debugOnly || phoneArea || isSceneExempt(sceneLines, placement) -> null
                    // A menu's legend and panels stay put while the map behind them is dragged.
                    screenArea && screenMenuHolds(now) && block.lines.any { isUiCommand(it.text) } -> null
                    moved -> "moving"
                    sceneWords?.isSceneEcho(block.text, now) == true -> "scene_text_seen"
                    else -> null
                }
                if (reason != null && !debugOnly && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                    "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=$reason text=${logText(block.text)}")
                reason == null
            }.map { it.first }
            // A HUD area translates text the pack does not know only with some
            // evidence that it is the game's interface, not a sign behind it.
            // OCR 1 is the dialogue area whatever its shape: never delayed here.
            // Text on the GTA 6 phone's screen belongs to the phone's own area:
            // other areas (the subtitle strip, a phone or notice area of the
            // user's) leave it out while the phone is up.
            val shielded = (if (debugOnly || phoneArea || region == null) sceneKept
                else withoutPhoneText(regionIndex, sceneKept, bitmap.width, bitmap.height, region, now))
                .let { blocks ->
                    // The subtitle strip leaves text standing wholly inside one of the
                    // user's notice areas to that area (ownedByOtherArea).
                    // The whole screen's area leaves every user area's text to it.
                    // While a menu is up it takes the user's areas' text too.
                    if (screenArea && !debugOnly && region != null) {
                        if (observeScreenMenu(regionIndex, blocks, bitmap.width, bitmap.height, region, now)) blocks
                        else withoutUserAreasText(regionIndex, blocks, bitmap.width, bitmap.height, region)
                    }
                    else if (debugOnly || phoneArea || region == null || !(subtitleRegion || regionIndex == 0)) blocks
                    else withoutOtherAreasText(regionIndex, blocks, bitmap.width, bitmap.height, region)
                }
            val textBlocks = when {
                // A game menu is up: the screen's area translates it; no subtitle, phone or notice reads.
                !debugOnly && !screenArea && screenMenuHolds(now) -> {
                    if (shielded.isNotEmpty() && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                        "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=menu blocks=${shielded.size}")
                    emptyList()
                }
                phoneArea && !debugOnly && region != null -> phoneBlocks(regionIndex, shielded, bitmap, region, now)
                screenArea && !debugOnly && region != null -> screenBlocks(regionIndex, shielded, bitmap, region, now)
                debugOnly || subtitleRegion || regionIndex == 0 || region == null -> shielded
                else -> hudEvidence(regionIndex, shielded, bitmap, region, now)
            }
            // Over-the-English mode: the kept lines, split into one subtitle per
            // speaker; a row of button prompts into one label per button.
            var coverSender: String? = null
            val coverUnits = if (screenArea && !debugOnly && region != null && coverEnabled(regionIndex)) {
                screenCoverUnits(textBlocks, bitmap.width, bitmap.height, region, menu = screenMenuHolds(now))
            } else if (phoneArea && !debugOnly && region != null && coverEnabled(regionIndex)) {
                // A sender's name over a phone message still helps find its pack line ("Donnie, good work…").
                coverSender = senderHeader(shielded.flatMap(::withoutPlateLines)
                    .mapNotNull { line -> coverLine(line, bitmap.width, bitmap.height, region) })?.name
                phoneCoverUnits(regionIndex, textBlocks, bitmap.width, bitmap.height, region, now)
            } else if (!debugOnly && region != null && coverEnabled(regionIndex)) {
                fun wordLinesOf(blocks: List<com.google.mlkit.vision.text.Text.TextBlock>) =
                    blocks.flatMap(::withoutPlateLines).mapNotNull { line -> coverWordLine(line, bitmap.width, bitmap.height, region) }
                val wordLines = wordLinesOf(textBlocks)
                // A sender's name over a phone message stays as the game shows it,
                // even when its contact icon made it look like a button label. The
                // message counts even while it is not translated yet (still settling).
                val sender = if (subtitleRegion) null
                    else senderHeader((if (textBlocks === shielded) wordLines else wordLinesOf(shielded)).map { it.line })
                coverSender = sender?.name
                // A HUD area (not a subtitle strip) covers each short row on its own.
                val split = splitCoverPrompts(if (sender == null) wordLines else wordLines.filterNot { it.line == sender.line },
                    everyRowIsLabel = !subtitleRegion)
                val units = (split.prompts + groupCoverUnits(split.rest))
                    .filter { unit -> unit.text.count(Char::isLetter) >= 2 && !isNonLinguisticOcr(unit.text) }
                // The name may only show as its own unit once the lines are grouped.
                val senderAlone = if (subtitleRegion || sender != null) null else senderUnit(units)
                if (senderAlone != null) coverSender = senderAlone.second
                if (senderAlone == null) units else units.filterNot { it === senderAlone.first }
            } else null
            // The screen's covers take the game's own colours where the English stands on a panel.
            if (screenArea && coverUnits != null && region != null && !bitmap.isRecycled) {
                screenUnitColours = coverUnits.mapNotNull { unit ->
                    screenColoursOf(unit.box, bitmap, region)?.let { unit.box to it }
                }
            }
            // Controller button icons between the kept words ("Hold [L3] to …").
            val icons = if (!debugOnly && region != null) findButtonIcons(textBlocks, bitmap, region) else emptyList()
            val lines = textBlocks.flatMap(::withoutPlateLines).sortedWith(
                compareBy<com.google.mlkit.vision.text.Text.Line> { it.boundingBox?.top ?: 0 }
                    .thenBy { it.boundingBox?.left ?: 0 })
            val rawText = withoutTrailingPlate(lines.joinToString(" ") { it.text })
            val rawConfidenceValues = lines.flatMap { line ->
                line.elements.map { it.confidence }.filter { it > 0f }
            }.ifEmpty { lines.map { it.confidence }.filter { it > 0f } }
            val rawConfidence = if (rawConfidenceValues.isEmpty()) 0f
                else rawConfidenceValues.average().toFloat().coerceIn(0f, 1f)
            val lookupStartedAt = SystemClock.elapsedRealtime()
            val memory = if (debugOnly) null else matchingGameMemory()
            val blocks = textBlocks.sortedBy { it.boundingBox?.top ?: 0 }
                .map { block -> block.lines.joinToString(" ") { it.text } }
            val candidates = (blocks + blocks.zipWithNext { left, right -> "$left $right" })
                .filter { it.length >= 2 && it.any(Char::isLetterOrDigit) }.sortedByDescending(String::length).take(8)
            // A phone message whose pack line starts with its sender ("Donnie, good
            // work…") is that one line in every frame, also while the name line is
            // still settling and missing from the read: otherwise the read was
            // pieced together from other lines and the cover flipped between two
            // translations (24 Nov log).
            val senderMatch = coverSender?.takeIf { sender -> memory != null && !rawText.trimStart().startsWith(sender) }
                ?.let { sender -> memory?.findQuick("$sender $rawText") }?.takeIf { '+' !in it.entryId }
            // The whole screen's read is many separate texts: no lookup of it as one line
            // (a match joined a list entry and a card's text into one cover over half the screen).
            val chosen = if (screenArea && !debugOnly) SubtitleOcrRead(rawText, rawConfidence)
                else if (senderMatch != null) SubtitleOcrRead(rawText, rawConfidence, senderMatch) else selectSubtitleSource(
                rawText, rawConfidence, memory, candidates,
            ) {
                val acceptedLines = if (!debugOnly && dialogueFilter) {
                    val candidates = textBlocks.flatMapIndexed { blockIndex, block ->
                        block.lines.map { line ->
                            val box = line.boundingBox ?: Rect(0, 0, bitmap.width, bitmap.height)
                            val confidenceValues = line.elements.map { it.confidence }.filter { it > 0f }
                                .ifEmpty { listOfNotNull(line.confidence.takeIf { it > 0f }) }
                            OcrLineCandidate(
                                rawText = line.text,
                                text = normalizeOcrText(line.text),
                                blockIndex = blockIndex,
                                confidenceValues = confidenceValues,
                                left = box.left.toFloat() / bitmap.width.coerceAtLeast(1),
                                top = box.top.toFloat() / bitmap.height.coerceAtLeast(1),
                                right = box.right.toFloat() / bitmap.width.coerceAtLeast(1),
                                bottom = box.bottom.toFloat() / bitmap.height.coerceAtLeast(1),
                            )
                        }
                    }
                        .sortedWith(compareBy<OcrLineCandidate> { it.top }.thenBy { it.left })
                    // This callback is reached only after the normal full/block JSON lookup misses.
                    filterDialogueOcrLines(candidates, rejectTimerGlyphs = canPrepareUnmatchedOcr(
                        selectedGame || gameTranslationMemory != null, memory != null, jsonMatched = false))
                } else null
                val text = acceptedLines?.let { accepted ->
                    normalizeOcrText(accepted.joinToString(" ") { it.rawText })
                } ?: normalizeOcrText(rawText)
                val confidenceValues = acceptedLines?.flatMap { it.confidenceValues } ?: rawConfidenceValues
                val confidence = if (confidenceValues.isEmpty()) 0f
                    else confidenceValues.average().toFloat().coerceIn(0f, 1f)
                SubtitleOcrRead(text, confidence)
            }
            // A phone message the pack does not know is translated without its
            // sender's name, which stays in English on screen: one translation,
            // shared with the message's cover, and no "Yanmış adam" in it.
            // A read that differs from the line just found in the pack only by OCR
            // noise ("No, no, -| want you here." for "No, no, I- I want you here.")
            // keeps that line instead of a machine translation flashing over it.
            // So does a read cut short as the line fades ("Jason: Well, that"), and a
            // row that only shows the same translation with other punctuation
            // ("Lucia: Evet." / "Lucia: Evet..", 25 Nov log): the cover stays put.
            val previous = lastPackReads[regionIndex]?.takeIf { now - it.at <= PACK_READ_HOLD_MILLIS }
            val found = chosen.memoryMatch
            val held = when {
                memory == null || previous == null -> null
                found == null -> previous.takeIf { isNoisyRereadOf(it.text, rawText) || isFragmentOf(it.text, rawText) }
                found.entryId == previous.match.entryId -> null
                showsSameLine(previous.match, found) || isCutRereadOf(previous.text, rawText) -> previous
                else -> null
            }
            if (held != null) lastPackReads[regionIndex] = held.copy(at = now)
            else if (found != null) lastPackReads[regionIndex] = PackRead(rawText, found, now)
            val sender = coverSender
            val selected = when {
                held != null -> chosen.copy(memoryMatch = held.match)
                sender == null || chosen.memoryMatch != null -> chosen
                else -> chosen.copy(text = withoutSenderName(chosen.text, sender))
            }
            // Speaker names keep the game's colour on the translation; a pack's own
            // name for the speaker (when it differs from the read) gets it too.
            // Only while the user has the option on; off, no frame is sampled.
            if (!debugOnly && speakerColorsEnabled && preprocessingMode == 0) {
                fun record(name: String, color: Int?) =
                    if (color != null) speakerColors.offer(name, color) else speakerColors.offerColourless(name)
                val samples = sampleSpeakerColors(regionIndex, lines, bitmap)
                samples.forEach { (label, color) -> record(label, color) }
                val shownSpeaker = selected.memoryMatch?.speaker
                // Only a different name: the same one offered twice would pass for two agreeing frames.
                if (shownSpeaker != null && samples.size == 1 && !shownSpeaker.trim().equals(samples[0].first.trim(), ignoreCase = true))
                    record(shownSpeaker, samples[0].second)
            }
            // A tilted phone line's upright box is much taller than its letters (10°: 2-3 times):
            // the translation's size comes from the line's own height (its corners), not from that box.
            val sizedUnits = if (phoneArea && coverUnits != null && region != null)
                withTrueLineHeights(coverUnits, textBlocks, bitmap.width, bitmap.height, region) else coverUnits
            return Evaluated(result, rawText, rawConfidence, selected, memory,
                SystemClock.elapsedRealtime() - lookupStartedAt, sizedUnits, icons, coverSender)
        }
        fun release() { owned.forEach { if (!it.isRecycled) it.recycle() } }
        fun currentFrameContext() = !closed && enabled &&
            recoveryRevision.get() == recoveryEpoch && deepLRevision.get() == frameRevision
        fun currentRecoveryAllowed(value: Evaluated) = currentFrameContext() && canPrepareUnmatchedOcr(
            selectedGame || gameTranslationMemory != null,
            value.memory != null && value.memory === matchingGameMemory(),
            value.selected.memoryMatch != null,
        )
        fun finish(value: Evaluated, chosenMode: Int, visualReuse: Boolean) {
            // A game selected while an alternative was running keeps JSON priority.
            val current = if (!debugOnly && value.memory !== matchingGameMemory()) evaluate(value.result) else value
            val hasGame = selectedGame || gameTranslationMemory != null
            var extraLookupMillis = 0L
            val prepared = if (debugOnly || !currentFrameContext()) PreparedOcrRead(current.selected)
            else prepareUnmatchedOcr(current.selected, hasGame, current.memory != null,
                correct = { text -> ocrCorrections.correct(text, sourceLanguageCode,
                    gameSelected = hasGame, gameLookupMiss = current.memory != null) },
                findGameTranslation = { text ->
                    val startedAt = SystemClock.elapsedRealtime()
                    try { current.memory?.find(text) }
                    finally { extraLookupMillis += SystemClock.elapsedRealtime() - startedAt }
                })
            val selected = prepared.read
            val text = selected.text
            val confidence = selected.confidence
            val ocrMillis = SystemClock.elapsedRealtime() - ocrStartedAt
            val lookupMillis = current.lookupMillis + extraLookupMillis
            // Also retain a recovery result which found JSON, without adding work to primary JSON hits.
            if (visualKey != null && !visualReuse && currentFrameContext() &&
                (currentRecoveryAllowed(current) || (attempts > 0 && selected.memoryMatch != null)))
                visualCache?.remember(visualKey, SystemClock.elapsedRealtime(), current.result, current.result.text.isBlank())
            if (!debugOnly) logLookup(regionIndex, text, current.memory, selected.memoryMatch,
                copyMillis, ocrMillis, lookupMillis, visualReuse)
            if (!debugOnly) logOcrResult(regionIndex, current.rawText, text, confidence, bitmap.width, bitmap.height,
                copyMillis, cropMillis, totalPreprocessMillis, chosenMode, dialogueFilter, ocrMillis)
            val details = mapOf(
                "copyMs" to copyMillis, "cropMs" to cropMillis, "preprocessMs" to totalPreprocessMillis,
                "preprocessingMode" to chosenMode, "preprocessingModeName" to preprocessingModeName(chosenMode),
                "dialogueFilter" to dialogueFilter, "ocrMs" to ocrMillis, "jsonLookupMs" to lookupMillis,
                "visualReuse" to visualReuse, "cropWidth" to bitmap.width, "cropHeight" to bitmap.height,
                "ocrConfidence" to confidence, "recoveryAttempts" to attempts,
                "ocrCorrections" to prepared.corrections,
            )
            if (attempts > 0 && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "OCR_RECOVERY area=${regionIndex + 1} attempts=$attempts primaryMode=$preprocessingMode chosenMode=$chosenMode latencyMs=$ocrMillis")
            if (prepared.corrections > 0 && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "OCR_CORRECTION area=${regionIndex + 1} replacements=${prepared.corrections} tableVersion=1")
            release()
            if (debugOnly) {
                if (releaseCaptureWhenDebugDone) finishCapture()
                completion?.invoke(text.ifEmpty { "Seçili alanda metin bulunamadı" }, details)
                return
            }
            if (!closed && enabled && deepLRevision.get() == frameRevision) {
                rememberIcons(regionIndex, text, current.icons)
                if (current.selected.text != text) rememberIcons(regionIndex, current.selected.text, current.icons)
                // The phone's area only draws covers: no subtitle line, no dubbing.
                // Nor does the whole screen's area.
                if (regionIndex != phoneIndex && regionIndex != screenIndex)
                    onRecognized(regionIndex, text, confidence, selected.memoryMatch)
                // The normal path above runs unchanged; covers only add placement.
                current.coverUnits?.let { units ->
                    updateCovers(regionIndex, units, current.memory, current.icons, selected.memoryMatch, current.coverSender)
                }
            }
            completion?.invoke(text, details)
        }
        fun recognized(result: com.google.mlkit.vision.text.Text, visualReuse: Boolean) {
            if (visualKey != null && !visualReuse) visualCache?.remember(visualKey, SystemClock.elapsedRealtime(), result, result.text.isBlank())
            if (!visualReuse) onFreshResult?.invoke(result)
            val primary = evaluate(result)
            val raw = recoveryRaw
            if (raw == null || !currentRecoveryAllowed(primary) || !ocrRecovery.begin(primary.recoveryRead(),
                    gameSelected = selectedGame || gameTranslationMemory != null, visualReuse = visualReuse,
                    debugOnly = debugOnly, gameLookupMiss = primary.memory != null)) {
                finish(primary, preprocessingMode, visualReuse)
                return
            }
            val values = mutableListOf(primary)
            val modes = mutableListOf(preprocessingMode)
            val recoveryStartedAt = SystemClock.elapsedRealtime()
            val alternatives = ocrRecovery.modes(preprocessingMode)
            fun next(index: Int) {
                if (index >= alternatives.size || !currentRecoveryAllowed(primary) || !ocrRecovery.withinBudget(recoveryStartedAt)) {
                    val chosen = if (currentRecoveryAllowed(primary))
                        ocrRecovery.best(values.map { it.recoveryRead() }, sourceLanguageCode) else 0
                    finish(values[chosen], modes[chosen], visualReuse)
                    return
                }
                val mode = alternatives[index]
                val started = SystemClock.elapsedRealtime()
                val alternative = try { preprocessCrop(raw, mode).also { owned.add(it) } }
                catch (_: Exception) { next(index + 1); return }
                totalPreprocessMillis += SystemClock.elapsedRealtime() - started
                attempts++
                val task = try { recognizer.process(InputImage.fromBitmap(alternative, 0)) }
                    catch (_: Exception) { next(index + 1); return }
                task
                    .addOnSuccessListener(recognitionExecutor) {
                        val evaluated = evaluate(it)
                        if (evaluated.selected.memoryMatch != null) {
                            finish(evaluated, mode, visualReuse)
                        } else {
                            values.add(evaluated); modes.add(mode); next(index + 1)
                        }
                    }
                    .addOnFailureListener(recognitionExecutor) { next(index + 1) }
            }
            next(0)
        }
        val cached = reuseResult ?: if (visualKey == null) null else visualCache?.reuse(visualKey, SystemClock.elapsedRealtime())
        if (cached != null) {
            recognitionExecutor.execute { recognized(cached, true) }
            return
        }
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener(recognitionExecutor) { recognized(it, false) }
            .addOnFailureListener(recognitionExecutor) { error ->
                release()
                if (debugOnly) {
                    if (releaseCaptureWhenDebugDone) finishCapture()
                    completion?.invoke("OCR işlenemedi: ${error.javaClass.simpleName}", null)
                } else {
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to "OCR hatası"))
                    completion?.invoke("", null)
                }
            }
    }

    private fun normalizeCaptureScale(value: Float): Float = when {
        value < 1.25f -> 1f
        value < 1.75f -> 1.5f
        else -> 2f
    }

    private fun recognizeRegions(bitmaps: List<Bitmap>, indices: List<Int>, settings: List<OcrRegionSettings>, copyMs: Long, cropMs: Long) {
        if (bitmaps.isEmpty() || closed) { finishCapture(); return }
        val remaining = AtomicInteger(bitmaps.size)
        val recoveryRegion = ocrRecovery.region(indices, selectedGame || gameTranslationMemory != null,
            gameLookupReady = matchingGameMemory() != null)
        bitmaps.forEachIndexed { offset, crop ->
            val index = indices[offset]
            // The GTA 6 phone's area cuts out where the phone is (either hand).
            if (index >= 0 && index == phoneIndex) {
                readPhone(crop, index, copyMs, cropMs) { if (remaining.decrementAndGet() == 0) finishCapture() }
                return@forEachIndexed
            }
            // The whole screen's area looks at the pixels first (ScreenScan).
            if (index >= 0 && index == screenIndex) {
                readScreen(crop, index, copyMs, cropMs) { if (remaining.decrementAndGet() == 0) finishCapture() }
                return@forEachIndexed
            }
            // Process and submit each crop immediately. A slow enhancement on a
            // later region must not hold back OCR for an earlier raw region.
            val preprocessingMode = settings.getOrNull(index)?.preprocessingMode ?: 0
            val dialogueFilter = settings.getOrNull(index)?.dialogueFilter ?: false
            val preprocessStartedAt = SystemClock.elapsedRealtime()
            val bitmap = preprocessCrop(crop, preprocessingMode)
            val recoveryRaw = crop.takeIf { index == recoveryRegion && index != phoneIndex && index != screenIndex &&
                crop.width.toLong() * crop.height <= 1_500_000 }
            if (bitmap !== crop && recoveryRaw == null) crop.recycle()
            val preprocessMs = SystemClock.elapsedRealtime() - preprocessStartedAt
            recognize(
                bitmap, index, copyMs, cropMs, preprocessMs, false,
                completion = { _, _ ->
                    if (remaining.decrementAndGet() == 0) finishCapture()
                },
                preprocessingMode = preprocessingMode,
                dialogueFilter = dialogueFilter,
                recoveryRaw = recoveryRaw,
            )
        }
    }

    /**
     * The whole screen's area: a cheap look at the pixels decides between no OCR
     * (nothing like text outside the user's areas), the last result again (same
     * frame) and OCR over the box around the text (or the whole frame).
     */
    private fun readScreen(crop: Bitmap, index: Int, copyMs: Long, cropMs: Long, done: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        val look = try { screenLook(crop) } catch (_: Exception) { null }
        val owned = if (screenMenuHolds(now)) null
            else ScreenScan.owned(regions.filterIndexed { area, _ -> area != index && area != phoneIndex })
        val whole = floatArrayOf(0f, 0f, 1f, 1f)
        val planned = if (look == null) ScreenScan.Plan.Read(whole, BooleanArray(ScreenScan.TILES) { true })
            else screenScan.plan(look, owned, now)
        val last = screenLastResult
        val plan = if (planned is ScreenScan.Plan.Reuse && last == null)
            ScreenScan.Plan.Read(whole, BooleanArray(ScreenScan.TILES) { true }) else planned
        logScreenScan(index, now)
        when (plan) {
            is ScreenScan.Plan.NoText -> {
                crop.recycle()
                screenScan.cleared()
                screenLastResult = null
                recognitionExecutor.execute {
                    try {
                        if (!closed && enabled) {
                            observeScreenMenu(index, emptyList(), 1, 1, whole, now)
                            updateCovers(index, emptyList(), null, emptyList(), null)
                        }
                    } finally {
                        done()
                    }
                }
            }
            is ScreenScan.Plan.Reuse -> recognize(
                cropShare(crop, plan.region), index, copyMs, cropMs, 0L, false,
                completion = { _, _ -> done() },
                cropRegion = plan.region, reuseResult = last,
            )
            is ScreenScan.Plan.Read -> {
                val read = plan
                recognize(
                    cropShare(crop, read.region), index, copyMs, cropMs, 0L, false,
                    completion = { _, _ -> done() },
                    cropRegion = read.region,
                    onFreshResult = { result ->
                        screenLastResult = result
                        if (look != null) screenScan.ocrDone(look, read, now)
                    },
                )
            }
        }
    }

    /**
     * The GTA 6 phone's area: [crop] is the wide [GtaPhone.CAPTURE]; OCR runs on
     * the part around the phone — where it was just read (it follows the phone
     * as it sways), else where the pixels show a light screen with text
     * ([GtaPhone.locate]: also a phone in the left hand), else the right-hand
     * area as before.
     */
    private fun readPhone(crop: Bitmap, index: Int, copyMs: Long, cropMs: Long, done: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        val capture = regions.getOrNull(index) ?: GtaPhone.CAPTURE
        // The steady screen's edges, else the text read last: a read of only the right-hand
        // bubbles must not cut the next one through the left-hand ones ("ate. Hold back…", 30 Nov log).
        val seen = phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }?.let { CoverBox(it[0], 0f, it[1], 1f) }
            ?: phoneScreen?.takeIf { now - phoneScreenAt <= PHONE_FOLLOW_MILLIS }
        val found = if (seen != null) null else try {
            val small = Bitmap.createScaledBitmap(crop, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, false)
            val pixels = IntArray(PHONE_LOOK_WIDTH * PHONE_LOOK_HEIGHT)
            try { small.getPixels(pixels, 0, PHONE_LOOK_WIDTH, 0, 0, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT) }
            finally { if (small !== crop) small.recycle() }
            val luma = IntArray(pixels.size) { i ->
                val pixel = pixels[i]
                (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
            }
            GtaPhone.locate(luma, PHONE_LOOK_WIDTH, PHONE_LOOK_HEIGHT, capture)
        } catch (_: Exception) { null }
        val region = when {
            seen != null -> GtaPhone.around(seen.left, seen.right, capture)
            found != null -> found
            else -> GtaPhone.REGION
        }
        if (diagnosticsEnabled() && (phoneCutLogged == null || kotlin.math.abs(phoneCutLogged!! - region[0]) > 0.05f)) {
            phoneCutLogged = region[0]
            Log.i(OCR_LOG_TAG, "GTA_PHONE_CUT area=${index + 1} by=${if (seen != null) "phone" else if (found != null) "pixels" else "right_hand"} " +
                "left=${"%.2f".format(Locale.ROOT, region[0])} width=${"%.2f".format(Locale.ROOT, region[2])}")
        }
        // The cut-out as a share of the copied area.
        val relative = floatArrayOf(
            ((region[0] - capture[0]) / capture[2]).coerceIn(0f, 1f), ((region[1] - capture[1]) / capture[3]).coerceIn(0f, 1f),
            (region[2] / capture[2]).coerceIn(0f, 1f), (region[3] / capture[3]).coerceIn(0f, 1f),
        )
        recognize(
            cropShare(crop, relative), index, copyMs, cropMs, 0L, false,
            completion = { _, _ -> done() },
            cropRegion = region,
        )
    }

    /** The frame [crop] (the whole screen's area) as ScreenScan's 640×360 brightness. */
    private fun screenLook(crop: Bitmap): ScreenScan.Look {
        val small = Bitmap.createScaledBitmap(crop, ScreenScan.WIDTH, ScreenScan.HEIGHT, false)
        try {
            small.getPixels(screenScanPixels, 0, ScreenScan.WIDTH, 0, 0, ScreenScan.WIDTH, ScreenScan.HEIGHT)
        } finally {
            if (small !== crop) small.recycle()
        }
        for (i in screenScanLuma.indices) {
            val pixel = screenScanPixels[i]
            screenScanLuma[i] = (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
        }
        return ScreenScan.look(screenScanLuma)
    }

    /** The part [region] (frame share) of [crop]; [crop] itself for the whole frame. */
    private fun cropShare(crop: Bitmap, region: FloatArray): Bitmap {
        if (region[0] <= 0f && region[1] <= 0f && region[2] >= 1f && region[3] >= 1f) return crop
        val left = (region[0] * crop.width).toInt().coerceIn(0, crop.width - 1)
        val top = (region[1] * crop.height).toInt().coerceIn(0, crop.height - 1)
        val width = (region[2] * crop.width).toInt().coerceIn(1, crop.width - left)
        val height = (region[3] * crop.height).toInt().coerceIn(1, crop.height - top)
        val part = Bitmap.createBitmap(crop, left, top, width, height)
        if (part !== crop) crop.recycle()
        return part
    }

    /** What the pixel look saved, every 10 s (SCREEN_SCAN_STATS). */
    private fun logScreenScan(index: Int, now: Long) {
        if (now - screenScanStatsAt < SCREEN_SCAN_STATS_MILLIS) return
        if (screenScanStatsAt != 0L && diagnosticsEnabled() && screenScan.looks > 0) {
            val share = if (screenScan.cropped == 0) 0.0 else screenScan.croppedShare / screenScan.cropped
            Log.i(OCR_LOG_TAG, "SCREEN_SCAN_STATS area=${index + 1} looks=${screenScan.looks} " +
                "reusedSameFrame=${screenScan.reused} noTextSkipped=${screenScan.noText} " +
                "croppedToText=${screenScan.cropped} avgCropShare=${"%.2f".format(Locale.ROOT, share)} wholeFrame=${screenScan.full}")
        }
        screenScan.resetStats()
        screenScanStatsAt = now
    }

    private fun onRecognized(
        index: Int,
        text: String,
        confidence: Float,
        memoryMatch: GameTranslationMatch? = null,
    ) {
        while (regionStates.size <= index) regionStates.add(RegionState())
        val state = regionStates[index]
        val now = SystemClock.elapsedRealtime()
        // A HUD area read only in part ("SURFACE" of "DIVE  SURFACE") keeps the
        // whole prompt's translation instead of flipping to the part's.
        val hudArea = regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
        if (hudArea && text.any(Char::isLetter) && state.visibleSince != null &&
            partialHolds[index]?.holds(text, now) == true) {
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
                emit(mapOf("type" to "ocrDebug", "text" to text, "regionIndex" to index, "confidence" to confidence))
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
                    coverTrackers[index]?.setLiveText(null)
                    partialHolds[index]?.shown(null)
                    emit(mapOf("type" to "subtitleCleared", "regionIndex" to index))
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
                        pendingDeepL.remove(index)
                        latestMarianKeyByRegion.remove(index)
                        state.translatingKey = null
                        state.fallbackPendingKey = null
                    }
                    if (state.deepLOcrPolicy.requestKey == state.sourceKey && state.visibleSince != null) {
                        state.visibleSince = now
                    } else {
                        expireVisibleSubtitleIfNeeded(state, index, now)
                    }
                    if (diagnosticsEnabled()) Log.d(OCR_LOG_TAG, "${translationEngine.uppercase(Locale.ROOT)}_OCR_PENDING area=${index + 1}")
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
                if (diagnosticsEnabled()) Log.d(OCR_LOG_TAG,
                    "OCR_VARIANT_PENDING area=${index + 1} confidence=$acceptedConfidence")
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
        emit(mapOf("type" to "ocrDebug", "text" to effectiveText, "regionIndex" to index, "confidence" to effectiveConfidence))
        latestMarianKeyByRegion.remove(index)
        val cachedTranslation = translationCache[effectiveKey] ?: if (isCloudEngine())
            cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, effectiveKey) else null
        cachedTranslation?.let { cached ->
            translationCache[effectiveKey] = cached
            state.fallbackVisibleKey = null
            state.visibleSince = SystemClock.elapsedRealtime()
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

    private fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {
        if (closed || !enabled || !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key) ||
            state.translatingKey == key) return
        if (translationEngine == "gemini" && geminiPoolRevision != deepLRevision.get()) return
        // A provider cooldown forbids new HTTP requests, never local cache hits.
        val cached = translationCache[key] ?: cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key)
        if (cached != null) {
            translationCache[key] = cached
            state.fallbackVisibleKey = null
            state.visibleSince = SystemClock.elapsedRealtime()
            emitSubtitleText(index, text, cached, "live_cache", translationEngine)
            return
        }
        if (cloudRetry.waiting) {
            if (translationEngine == "gemini" && cloudRetry.allowsGeminiFallback)
                translateWithGeminiFallback(index, state, key, text)
            return
        }
        if (deepLApiKey.isBlank()) {
            cloudRetry.fail("KEY_REQUIRED", "", Long.MAX_VALUE)
            emit(mapOf("type" to "subtitleOcrStatus", "status" to if (translationEngine == "gemini") "Geçerli bir Gemini API anahtarı gir." else "Geçerli bir DeepL API anahtarı gir."))
            return
        }
        val requestKey = if (translationEngine == "gemini") geminiKeyPool.acquire() else deepLApiKey
        if (requestKey == null) {
            applyGeminiPoolWait()
            if (cloudRetry.allowsGeminiFallback) translateWithGeminiFallback(index, state, key, text)
            return
        }
        state.translatingKey = key
        latestMarianKeyByRegion[index] = key
        pendingDeepL[index] = DeepLRequest(translationEngine, index, state, key, text, sourceLanguageCode,
            targetLanguageCode, requestKey, deepLRevision.get())
        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri hazırlanıyor"))
        drainDeepLRequests()
    }

    /** Keep only the newest queued subtitle per region while a network request is running. */
    private fun drainDeepLRequests() {
        if (closed || !deepLDraining.compareAndSet(false, true)) return
        deepLExecutor.execute {
            try {
                while (!closed) {
                    val request = synchronized(pendingDeepL) {
                        pendingDeepL.keys.firstOrNull()?.let { pendingDeepL.remove(it) }
                    } ?: break
                    val index = request.index
                    if (!enabled || translationEngine != request.engine || request.revision != deepLRevision.get() ||
                        latestMarianKeyByRegion[index] != request.key) continue
                    var cacheHit = false
                    val result = runCatching {
                        if (request.engine == "gemini") {
                            val translated = geminiTranslationEngine.translate(request.source, request.target,
                                request.key, request.text, request.apiKey)
                            cacheHit = translated.fromCache
                            translated.text
                        } else {
                            val translated = deepLTranslationEngine.translate(request.source, request.target,
                                request.key, request.text, request.apiKey, index)
                            cacheHit = translated.fromCache
                            translated.text
                        }
                    }
                    if (closed) break
                    recognitionExecutor.execute response@{
                        if (request.revision != deepLRevision.get() || translationEngine != request.engine) return@response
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
                                request.state.visibleSince = SystemClock.elapsedRealtime()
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
                            if (diagnosticsEnabled()) Log.w(OCR_LOG_TAG, "${request.engine.uppercase(Locale.ROOT)}_FAILURE code=${failure.code} retryDelayMs=$retryDelay")
                            pendingDeepL.clear()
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
                    // Apply the response/backoff before taking the next queued request.
                    val applied = java.util.concurrent.CountDownLatch(1)
                    recognitionExecutor.execute { applied.countDown() }
                    applied.await()
                    if (cloudRetry.waiting) break
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                deepLDraining.set(false)
                if (!closed && pendingDeepL.isNotEmpty()) drainDeepLRequests()
            }
        }
    }

    private fun applyGeminiPoolWait() {
        val blocked = geminiKeyPool.blockedStatus() ?: return
        cloudRetry.defer(blocked["code"] as? String ?: "GEMINI_RATE_LIMIT",
            blocked["message"] as? String ?: "", blocked["delayMs"] as? Long ?: Long.MAX_VALUE)
    }

    /** Count down locally and resume only current, corroborated text; never replay the backlog. */
    private fun scheduleCloudRetry(engine: String, revision: Int) {
        cloudRetryTick?.let { handler.removeCallbacks(it) }
        if (cloudRetry.remainingMs == Long.MAX_VALUE) return
        val tick = object : Runnable {
            override fun run() {
                if (closed || !enabled || translationEngine != engine || deepLRevision.get() != revision) return
                val remaining = cloudRetry.remainingMs
                if (remaining == Long.MAX_VALUE) return
                if (remaining > 0L) {
                    if (engine == "gemini") emitGeminiFallbackStatus()
                    handler.postDelayed(this, minOf(1000L, remaining))
                    return
                }
                recognitionExecutor.execute {
                    if (closed || !enabled || translationEngine != engine || deepLRevision.get() != revision || cloudRetry.waiting) return@execute
                    if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "${engine.uppercase(Locale.ROOT)}_RETRY_READY")
                    if (engine == "gemini") emit(mapOf("type" to "subtitleOcrStatus",
                        "status" to "Gemini hazır. Güncel altyazı bekleniyor."))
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
            }
        }
        cloudRetryTick = tick
        handler.postDelayed(tick, minOf(1000L, cloudRetry.remainingMs))
    }

    /** Only inspects installed files/ML Kit metadata. Never downloads a pack. */
    private fun createGeminiLocalFallback() = GeminiLocalFallback(installed = { source, target ->
        val models = mutableSetOf<String>()
        val pack = OfflineMarianCatalog.pack(target)
        if (source == "en" && pack != null && runCatching {
                val directory = java.io.File(applicationContext.filesDir, "models/${pack.directoryName}")
                val model = java.io.File(directory, "model.tflite")
                val complete = java.io.File(directory, ".complete")
                if (!complete.isFile || complete.readText() != pack.revision ||
                    !model.isFile || model.length() != pack.bytes ||
                    !listOf("source.spm", "vocab.json", "config.json").all { java.io.File(directory, it).isFile }) false
                else {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    model.inputStream().buffered().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                    }
                    digest.digest().joinToString("") { "%02x".format(it) } == pack.sha256
                }
            }.getOrDefault(false)) models.add("opus")
        if (source != target && source in TranslateLanguage.getAllLanguages() && target in TranslateLanguage.getAllLanguages()) {
            val downloaded = runCatching {
                Tasks.await(RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java),
                    5, TimeUnit.SECONDS).map { it.language }.toSet()
            }.getOrDefault(emptySet())
            // English is built in; every other side of the pair needs its own installed pack.
            if (listOf(source, target).all { it == "en" || it in downloaded }) models.add("mlkit")
        }
        models
    }, translateInstalled = { engine, source, target, text ->
        if (engine == "opus") {
            if (fallbackMarianTarget != target) {
                fallbackMarian?.close()
                fallbackMarian = null
                fallbackMarianTarget = target
            }
            val model = fallbackMarian ?: MarianOnDeviceTranslator.load(java.io.File(applicationContext.filesDir,
                "models/${OfflineMarianCatalog.pack(target)!!.directoryName}")).also { fallbackMarian = it }
            model.translate(text)
        } else {
            if (fallbackMlkitPair != (source to target)) {
                fallbackMlkit?.close()
                fallbackMlkit = createTranslator(source, target)
                fallbackMlkitPair = source to target
            }
            // Deliberately no downloadModelIfNeeded: an absent pack must not cause a network request.
            Tasks.await(fallbackMlkit!!.translate(text), 15, TimeUnit.SECONDS)
        }
    })

    private fun closeGeminiFallbackModels() {
        runCatching { fallbackMarian?.close() }
        fallbackMarian = null
        fallbackMarianTarget = ""
        runCatching { fallbackMlkit?.close() }
        fallbackMlkit = null
        fallbackMlkitPair = null
    }

    private fun emitGeminiFallbackStatus() {
        val status = when (if (cloudRetry.allowsGeminiFallback) geminiFallbackStatus else "idle") {
            "opus" -> "Gemini bekliyor. Model A ile yerel çeviri kullanılıyor."
            "mlkit" -> "Gemini bekliyor. Model B ile yerel çeviri kullanılıyor."
            "unavailable" -> "Gemini bekliyor. Bu dil çifti için yerel paket yüklü değil. Model A veya B dil paketini indir. Önbellekteki çeviriler kullanılabilir."
            "failed" -> "Gemini bekliyor. Yerel paket açılamadı. Model A veya B dil paketini yeniden indir. Önbellekteki çeviriler kullanılabilir."
            else -> if (cloudRetry.remainingMs == Long.MAX_VALUE) "Gemini günlük kotası doldu. Yerel paketler kontrol ediliyor."
                else "Gemini bekliyor. ${(cloudRetry.remainingMs + 999) / 1000} sn sonra güncel altyazıyla yeniden denenecek."
        }
        emit(mapOf("type" to "subtitleOcrStatus", "status" to status))
    }

    private fun translateWithGeminiFallback(index: Int, state: RegionState, key: String, text: String) {
        if (state.fallbackPendingKey == key || !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        state.fallbackPendingKey = key
        latestMarianKeyByRegion[index] = key
        val revision = deepLRevision.get()
        val source = sourceLanguageCode
        val target = targetLanguageCode
        val local = geminiLocalFallback
        fun deliver(result: GeminiLocalFallback.Result) {
            if (closed || !enabled || translationEngine != "gemini" || revision != deepLRevision.get() ||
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
            if (!result.text.isNullOrBlank()) {
                state.visibleSince = SystemClock.elapsedRealtime()
                state.fallbackVisibleKey = key
                emitSubtitleText(index, text, result.text, if (result.fromCache) "live_cache" else "live_translation", result.engine)
            }
            emitGeminiFallbackStatus()
        }
        local.cached(source, target, key)?.let { deliver(it); return }
        geminiFallbackStatus = "checking"
        marianExecutor.execute {
            if (closed || !enabled || revision != deepLRevision.get() || translationEngine != "gemini" ||
                !cloudRetry.allowsGeminiFallback || latestMarianKeyByRegion[index] != key) return@execute
            val result = local.translate(source, target, key, text)
            if (!closed) recognitionExecutor.execute { deliver(result) }
        }
    }

    private fun translate(index: Int, state: RegionState, key: String, sourceText: String) {
        if (!canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        if (translationEngine == "compare") {
            val cached = cachedComparison(sourceText, "MLKit")
            if (cached != null) {
                if (enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                    state.visibleSince = SystemClock.elapsedRealtime()
                    emitSubtitleText(index, sourceText, cached, "live_cache", "mlkit")
                }
                return
            }
            if (!reserveComparison(sourceText, "MLKit")) return
        } else if ((state.translatingKey == key) || translationCache.containsKey(key)) return
        state.translatingKey = key
        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri hazırlanıyor"))
        val selectedTranslator = translator
        val selectedSource = sourceLanguageCode
        val selectedTarget = targetLanguageCode
        val startedAt = SystemClock.elapsedRealtime()
        val labelled = splitSpeakerLabel(sourceText)
        selectedTranslator.translate(labelled.body)
            .addOnSuccessListener(recognitionExecutor) { rawTranslated ->
                val translated = labelled.relabel(rawTranslated)
                if (selectedTranslator !== translator) {
                    if (translationEngine == "compare") releaseComparison(sourceText, "MLKit")
                    return@addOnSuccessListener
                }
                if (state.translatingKey == key) state.translatingKey = null
                if (translated.isNotBlank()) {
                    if (translationEngine == "mlkit") translationCache[key] = translated
                    if (diagnosticsEnabled()) {
                        Log.i(
                            OCR_LOG_TAG,
                            "MLKIT_RESULT area=${index + 1} ${selectedSource}->${selectedTarget} " +
                                "latencyMs=${SystemClock.elapsedRealtime() - startedAt} " +
                                "source=${logText(sourceText)} translated=${logText(translated)}",
                        )
                        Log.i(
                            OCR_LOG_TAG,
                            "TRANSLATION_RESULT model=MLKit area=${index + 1} ${selectedSource}->${selectedTarget} " +
                                "latencyMs=${SystemClock.elapsedRealtime() - startedAt} " +
                                "source=${logText(sourceText)} translated=${logText(translated)}",
                        )
                    }
                    if (translationEngine == "compare") recordComparison(sourceText, "MLKit", translated)
                    if (translationEngine in setOf("mlkit", "compare") && enabled &&
                        canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key) &&
                        sourceLanguageCode == selectedSource && targetLanguageCode == selectedTarget) {
                        state.visibleSince = SystemClock.elapsedRealtime()
                        emitSubtitleText(index, sourceText, translated, "live_translation", "mlkit")
                        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çevrildi"))
                    }
                }
                if (translated.isBlank() && translationEngine == "compare") releaseComparison(sourceText, "MLKit")
            }
            .addOnFailureListener(recognitionExecutor) {
                if (selectedTranslator !== translator) {
                    if (translationEngine == "compare") releaseComparison(sourceText, "MLKit")
                    return@addOnFailureListener
                }
                if (translationEngine == "compare") releaseComparison(sourceText, "MLKit")
                if (state.translatingKey == key) state.translatingKey = null
                if (state.sourceKey == key) {
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çeviri başarısız"))
                }
            }
    }

    private fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {
        if (closed || !enabled || !canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        if (translationEngine == "compare") {
            val cached = cachedComparison(sourceText, "OPUS-MT")
            if (cached != null) {
                if (!cached.startsWith("[OPUS-MT") && enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                    state.visibleSince = SystemClock.elapsedRealtime()
                    emitSubtitleText(index, sourceText, cached, "live_cache", "opus")
                }
                return
            }
            if (!reserveComparison(sourceText, "OPUS-MT")) return
        } else if (state.translatingKey == key && translationEngine == "opus") return
        state.translatingKey = key
        latestMarianKeyByRegion[index] = key
        val queuedAt = SystemClock.elapsedRealtime()
        val revision = deepLRevision.get()
        val engine = translationEngine
        val target = marianTargetLanguageCode
        localTranslationQueue.submit(index, "$revision:$target:$key") marianWork@{
            if (closed || !enabled || revision != deepLRevision.get() || translationEngine != engine ||
                latestMarianKeyByRegion[index] != key) return@marianWork
            try {
                val inferenceStartedAt = SystemClock.elapsedRealtime()
                val queueWaitMs = inferenceStartedAt - queuedAt
                val model = marianTranslator ?: synchronized(this) {
                    marianTranslator ?: MarianOnDeviceTranslator.load(
                        java.io.File(
                            applicationContext.filesDir,
                            "models/${OfflineMarianCatalog.pack(target)?.directoryName
                                ?: OfflineMarianCatalog.pack("tr")!!.directoryName}",
                        ),
                    ).also { marianTranslator = it }
                }
                val labelled = splitSpeakerLabel(sourceText)
                val translated = labelled.relabel(model.translate(labelled.body))
                val inferenceMs = SystemClock.elapsedRealtime() - inferenceStartedAt
                if (closed) return@marianWork
                recognitionExecutor.execute {
                    if (closed || revision != deepLRevision.get() || translationEngine != engine ||
                        marianTargetLanguageCode != target || regionStates.getOrNull(index) !== state) return@execute
                    // A completed translation is still useful if this line reappears.
                    // It must not be displayed over a genuinely different current line.
                    val unknownToken = containsUnknownToken(translated)
                    if (translated.isNotBlank() && !unknownToken && engine == "opus") translationCache[key] = translated
                    if (latestMarianKeyByRegion[index] != key || state.sourceKey != key ||
                        (engine == "opus" && state.localOcrPolicy.requestKey != key)) {
                        if (translationEngine == "compare") releaseComparison(sourceText, "OPUS-MT")
                        if (state.translatingKey == key) state.translatingKey = null
                        if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "OPUS_STALE_RESULT_DROPPED area=${index + 1}")
                        return@execute
                    }
                    val safeTranslation = translated.takeIf { it.isNotBlank() }
                        ?: "[OPUS-MT decoder output rejected]"
                    if (translated.isBlank()) {
                        Log.w(OCR_LOG_TAG, "OPUS_INVALID_OUTPUT area=${index + 1} reason=repeated-token-loop")
                    } else if (unknownToken) {
                        Log.w(OCR_LOG_TAG, "OPUS_INVALID_OUTPUT area=${index + 1} reason=unknown-token")
                    }
                    if (diagnosticsEnabled()) {
                        Log.i(OCR_LOG_TAG,
                            "OPUS_RESULT area=${index + 1} en->$marianTargetLanguageCode " +
                                "latencyMs=${SystemClock.elapsedRealtime() - queuedAt} queueWaitMs=$queueWaitMs inferenceMs=$inferenceMs " +
                                "source=${logText(sourceText)} translated=${logText(safeTranslation)}")
                        Log.i(
                            OCR_LOG_TAG,
                            "TRANSLATION_RESULT model=OPUS-MT area=${index + 1} en->$marianTargetLanguageCode " +
                                "latencyMs=${SystemClock.elapsedRealtime() - queuedAt} queueWaitMs=$queueWaitMs inferenceMs=$inferenceMs " +
                                "source=${logText(sourceText)} translated=${logText(safeTranslation)}",
                        )
                    }
                    if (translationEngine == "compare") {
                        if (translated.isNotBlank()) recordComparison(sourceText, "OPUS-MT", safeTranslation)
                        else releaseComparison(sourceText, "OPUS-MT")
                    }
                    if (state.translatingKey == key) state.translatingKey = null
                    if (translated.isNotBlank() && !unknownToken) {
                        if (enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key) &&
                            translationEngine in setOf("opus", "compare")) {
                            state.visibleSince = SystemClock.elapsedRealtime()
                            emitSubtitleText(index, sourceText, translated, "live_translation", "opus")
                            val statusContext = AppUiLanguage.localizedContext(applicationContext)
                            emit(mapOf("type" to "subtitleOcrStatus", "status" to statusContext.getString(
                                R.string.local_translation_status, statusContext.getString(R.string.app_name),
                            )))
                        }
                    }
                }
            } catch (error: Exception) {
                if (closed) return@marianWork
                recognitionExecutor.execute {
                    if (closed || revision != deepLRevision.get() || translationEngine != engine) return@execute
                    if (translationEngine == "compare") releaseComparison(sourceText, "OPUS-MT")
                    if (latestMarianKeyByRegion[index] != key || state.sourceKey != key) return@execute
                    Log.e(OCR_LOG_TAG, "OPUS_TRANSLATION_FAILED ${error.javaClass.simpleName}")
                    if (state.translatingKey == key) state.translatingKey = null
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to "Yerel çeviri paketi açılamadı"))
                }
            }
        }
    }

    private fun hpltModelDirectory() = java.io.File(
        applicationContext.filesDir,
        "models/${HpltModelCatalog.directoryName}",
    )

    /** Load an installed OPUS pack before the first subtitle needs translation. */
    private fun warmMarianModel() {
        if (closed || translationEngine != "opus" || marianTranslator != null) return
        marianExecutor.execute {
            try {
                synchronized(this) {
                    if (closed || translationEngine != "opus" || marianTranslator != null) {
                        return@synchronized
                    }
                    val pack = OfflineMarianCatalog.pack(marianTargetLanguageCode) ?: return@synchronized
                    val modelDirectory = java.io.File(
                        applicationContext.filesDir,
                        "models/${pack.directoryName}",
                    )
                    val marker = java.io.File(modelDirectory, ".complete")
                    if (!marker.isFile || marker.readText() != pack.revision) return@synchronized
                    val loadStartedAt = SystemClock.elapsedRealtime()
                    marianTranslator = MarianOnDeviceTranslator.load(modelDirectory)
                    Log.i(
                        OCR_LOG_TAG,
                        "OPUS_MODEL_READY target=${pack.target} " +
                            "loadMs=${SystemClock.elapsedRealtime() - loadStartedAt}",
                    )
                }
            } catch (error: Exception) {
                Log.e(OCR_LOG_TAG, "OPUS_MODEL_WARMUP_FAILED ${error.javaClass.simpleName}" +
                    if (diagnosticsEnabled()) ": ${error.message}" else "")
                recognitionExecutor.execute {
                    if (translationEngine == "opus" && enabled) {
                        emit(mapOf("type" to "subtitleOcrStatus", "status" to "Yerel çeviri paketi açılamadı"))
                    }
                }
            }
        }
    }

    private fun warmHpltModel() {
        if (closed || translationEngine != "hplt" || hpltTranslator != null) return
        marianExecutor.execute {
            try {
                synchronized(this) {
                    if (closed || translationEngine != "hplt" || hpltTranslator != null) return@synchronized
                    val marker = java.io.File(hpltModelDirectory(), ".complete")
                    if (!marker.isFile || marker.readText() != HpltModelCatalog.revision) return@synchronized
                    hpltTranslator = HpltCTranslate2.load(hpltModelDirectory())
                    Log.i(OCR_LOG_TAG, "HPLT_MODEL_READY model=HPLT-v2-INT8")
                }
            } catch (error: Exception) {
                Log.e(OCR_LOG_TAG, "HPLT_MODEL_LOAD_FAILED ${error.javaClass.simpleName}" +
                    if (diagnosticsEnabled()) ": ${error.message}" else "")
                recognitionExecutor.execute {
                    if (translationEngine == "hplt" && enabled) {
                        emit(mapOf("type" to "subtitleOcrStatus", "status" to "HPLT modeli açılamadı"))
                    }
                }
            }
        }
    }

    private fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {
        if (!canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) return
        if (state.translatingKey == key) return
        state.translatingKey = key
        latestMarianKeyByRegion[index] = key
        val queuedAt = SystemClock.elapsedRealtime()
        emit(mapOf("type" to "subtitleOcrStatus", "status" to "HPLT çevirisi hazırlanıyor"))
        marianExecutor.execute {
            if (latestMarianKeyByRegion[index] != key || translationEngine != "hplt") return@execute
            try {
                val inferenceStartedAt = SystemClock.elapsedRealtime()
                val model = hpltTranslator ?: synchronized(this) {
                    hpltTranslator ?: HpltCTranslate2.load(hpltModelDirectory()).also { hpltTranslator = it }
                }
                val labelled = splitSpeakerLabel(sourceText)
                val translated = labelled.relabel(model.translate(labelled.body))
                val inferenceMs = SystemClock.elapsedRealtime() - inferenceStartedAt
                recognitionExecutor.execute {
                    if (latestMarianKeyByRegion[index] != key || state.sourceKey != key || translationEngine != "hplt") {
                        if (state.translatingKey == key) state.translatingKey = null
                        Log.i(OCR_LOG_TAG, "HPLT_STALE_RESULT_DROPPED area=${index + 1}")
                        return@execute
                    }
                    if (state.translatingKey == key) state.translatingKey = null
                    if (diagnosticsEnabled()) {
                        Log.i(
                            OCR_LOG_TAG,
                            "TRANSLATION_RESULT model=HPLT-v2-INT8 area=${index + 1} en->tr " +
                                "latencyMs=${SystemClock.elapsedRealtime() - queuedAt} " +
                                "queueWaitMs=${inferenceStartedAt - queuedAt} inferenceMs=$inferenceMs " +
                                "source=${logText(sourceText)} translated=${logText(translated)}",
                        )
                    }
                    if (translated.isNotBlank() && !containsUnknownToken(translated)) {
                        translationCache[key] = translated
                        if (enabled && canUseLiveSubtitle(state.sourceKey, state.memoryMatchedKey, key)) {
                            state.visibleSince = SystemClock.elapsedRealtime()
                            emitSubtitleText(index, sourceText, translated, "live_translation", "hplt")
                            emit(mapOf("type" to "subtitleOcrStatus", "status" to "Çevrildi · HPLT"))
                        }
                    }
                }
            } catch (error: Exception) {
                recognitionExecutor.execute {
                    if (latestMarianKeyByRegion[index] != key || state.sourceKey != key) return@execute
                    if (state.translatingKey == key) state.translatingKey = null
                    Log.e(OCR_LOG_TAG, "HPLT_TRANSLATION_FAILED ${error.javaClass.simpleName}" +
                        if (diagnosticsEnabled()) ": ${error.message}" else "")
                    emit(mapOf("type" to "subtitleOcrStatus", "status" to "HPLT çevirisi başarısız"))
                }
            }
        }
    }

    private fun recordComparison(source: String, engine: String, translated: String) {
        val pair = synchronized(compareResults) {
            val cacheKey = comparisonSourceKey(source)
            compareInFlight.remove(cacheKey to engine)
            val results = compareResults.getOrPut(cacheKey) { linkedMapOf() }
            results[engine] = translated
            while (compareResults.size > 64) compareResults.remove(compareResults.keys.first())
            results["MLKit"] to results["OPUS-MT"]
        }
        val mlkit = pair.first
        val opus = pair.second
        if (BuildConfig.DEBUG && mlkit != null && opus != null) {
            Log.i(OCR_LOG_TAG, "TRANSLATION_COMPARE source=${logText(source)} MLKit=${logText(mlkit)} OPUS-MT=${logText(opus)}")
        }
    }

    private fun cachedComparison(source: String, engine: String): String? = synchronized(compareResults) {
        compareResults[comparisonSourceKey(source)]?.get(engine)
    }

    private fun reserveComparison(source: String, engine: String): Boolean = synchronized(compareResults) {
        val cacheKey = comparisonSourceKey(source)
        if (compareResults[cacheKey]?.containsKey(engine) == true || !compareInFlight.add(cacheKey to engine)) false else true
    }

    private fun releaseComparison(source: String, engine: String) {
        synchronized(compareResults) { compareInFlight.remove(comparisonSourceKey(source) to engine) }
    }

    // Ignore unstable trailing OCR punctuation (e.g. "minute.." vs
    // "minute...") while keeping lexical differences such as "Il"/"I'll".
    private fun comparisonSourceKey(source: String): String = source
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")
        .trim()
        .replace(Regex("[.!?…,:;]+$"), "")

    private fun canonicalTranslationKey(text: String): String = text
        .lowercase(Locale.ROOT)
        .replace(Regex("[\\p{Punct}\\s]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun matchingGameMemory(): GameTranslationMemory? = gameTranslationMemory?.takeIf {
        it.sourceLanguage == sourceLanguageCode && it.targetLanguage == targetLanguageCode
    }

    private fun liveTranslationSupported(): Boolean = when (translationEngine) {
        "opus" -> sourceLanguageCode == "en" && targetLanguageCode == marianTargetLanguageCode && targetLanguageCode in OfflineMarianCatalog.targetCodes
        "hplt" -> sourceLanguageCode == "en" && targetLanguageCode == "tr"
        "deepl", "gemini" -> deepLApiKey.isNotBlank()
        else -> sourceLanguageCode in TranslateLanguage.getAllLanguages() && targetLanguageCode in TranslateLanguage.getAllLanguages()
    }

    /**
     * Treat near-identical, long subtitle reads as OCR jitter without waiting
     * for another frame. Short lines remain exact-match only so a real one-word
     * dialogue change is not hidden. Negation changes always trigger translation.
     */
    private fun isOcrNoiseVariant(previous: String, candidate: String): Boolean {
        val left = canonicalTranslationKey(previous)
        val right = canonicalTranslationKey(candidate)
        if (left == right) return true

        val negations = setOf("not", "no", "never", "cannot", "can't", "cant", "don't", "dont", "won't", "wont", "isn't", "isnt", "aren't", "arent")
        fun negationSet(value: String): Set<String> = Regex("(?i)\\b(?:not|no|never|cannot|can’t|can't|cant|don’t|don't|dont|won’t|won't|wont|isn’t|isn't|isnt|aren’t|aren't|arent)\\b")
            .findAll(value)
            .map { it.value.lowercase(Locale.ROOT).replace('’', '\'') }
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
    private fun boundedLevenshteinDistance(left: String, right: String, limit: Int): Int {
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

    // Retained for debug builds: OCR quality plus copy/crop/preprocess/OCR timing.
    // The diagnostics guard runs before snapshots or messages are created.
    private fun logOcrResult(
        index: Int,
        rawText: String,
        normalizedText: String,
        confidence: Float,
        width: Int,
        height: Int,
        copyMillis: Long,
        cropMillis: Long,
        preprocessMillis: Long,
        preprocessingMode: Int,
        dialogueFilter: Boolean,
        ocrMillis: Long,
    ) {
        if (!diagnosticsEnabled()) return
        while (lastLoggedOcrByRegion.size <= index) lastLoggedOcrByRegion.add("")
        val snapshot = "$preprocessingMode\u001f$dialogueFilter\u001f$rawText\u001f$normalizedText"
        if (lastLoggedOcrByRegion[index] == snapshot) return
        lastLoggedOcrByRegion[index] = snapshot
        Log.i(
            OCR_LOG_TAG,
            "OCR area=${index + 1} confidence=${"%.2f".format(Locale.ROOT, confidence)} " +
                "crop=${width}x$height copyMs=$copyMillis cropMs=$cropMillis " +
                "preMode=$preprocessingMode(${preprocessingModeName(preprocessingMode)}) " +
                "dialogueFilter=$dialogueFilter " +
                "preprocessMs=$preprocessMillis ocrMs=$ocrMillis " +
                "raw=${logText(rawText)} normalized=${logText(normalizedText)}",
        )
    }

    private fun diagnosticsEnabled() = BuildConfig.DEBUG

    private fun logLookup(index: Int, text: String, memory: GameTranslationMemory?, match: GameTranslationMatch?,
        copyMs: Long, ocrMs: Long, lookupMs: Long, visualReuse: Boolean) {
        if (!diagnosticsEnabled()) return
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
            Log.i(OCR_LOG_TAG, "JSON_LOOKUP area=${index + 1} game=${gameTranslationMemory?.gameId ?: "-"} " +
                "entries=${memory?.entryCount ?: 0} result=$reason lookupMs=$lookupMs " +
                "id=${match?.entryId ?: "-"} matchType=${match?.matchType ?: "-"} ocr=${logText(text)}")
        }
        val now = SystemClock.elapsedRealtime()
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
            Log.i(OCR_LOG_TAG, "PIPELINE_PERF area=${index + 1} requestedHz=${1000.0 / sampleIntervalMillis} " +
                "actualHz=${window.intervals * 1000.0 / window.elapsedMs.coerceAtLeast(1L)} reads=${window.reads} jsonHits=${window.hits} visualReuse=${window.reused} " +
                "copyMsAvg=${window.copyMs / count} ocrMsAvg=${window.ocrMs / count} lookupMsAvg=${window.lookupMs / count}" +
                (visualOcrCaches[index]?.takeStats()?.let { gate ->
                    " gateOcr=${gate.reads} gateSame=${gate.same} gateIdle=${gate.idle} legacyExactSkip=${gate.legacyWouldSkip}"
                } ?: "") + " thermal=$thermalStatus")
            performanceWindows[index] = PerformanceWindow(now)
        }
    }

    /** Every OCR area can draw its translations over the English it read (its own switch). */
    private fun coverEnabled(index: Int) = regionSettings.getOrNull(index)?.coverEnglish == true

    private fun coverTracker(index: Int) = coverTrackers.getOrPut(index) { SubtitleCoverTracker() }

    /** Areas Turkish dubbing reads aloud: subtitle strips, when the translation is Turkish. */
    fun isDubbingArea(index: Int) = targetIsTurkish() && !hudCoverArea(index)

    /** An OCR area that is not a subtitle strip (HUD prompts, a phone, a mission box). */
    // The phone's copied area is wide and centred now (either hand) but is no subtitle strip.
    private fun hudCoverArea(index: Int) = (index >= 0 && (index == screenIndex || index == phoneIndex)) ||
        regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true

    /** A crop-pixel rectangle mapped into the whole frame; [region] is [left, top, width, height]. */
    /**
     * One OCR line for the cover mode. Scene text glued in front of a speaker
     * label ("YHO Lucia: …") is dropped from both the text and the box, so the
     * translation is not stretched over the bottle or sign next to the subtitle.
     */
    private fun coverLine(line: com.google.mlkit.vision.text.Text.Line, width: Int, height: Int, region: FloatArray): CoverLine? {
        val box = line.boundingBox ?: return null
        val elements = line.elements
        val drop = sceneWordsBeforeSpeaker(elements.map { it.text })
        val afterScene = elements.drop(drop)
        // A speedometer or counter read beside the line ("65 70 Drive to the office")
        // is no part of it: kept in the box it moved the cover left and right (30 Nov log).
        val words = if (afterScene.any { it.boundingBox == null }) null
            else strayNumberEdges(afterScene.map { it.text }, afterScene.map { frameBox(it.boundingBox!!, width, height, region) })
        val kept = if (words == null) afterScene else afterScene.subList(words.first, words.last + 1)
        val keptBoxes = kept.mapNotNull { it.boundingBox }
        if ((drop == 0 && kept.size == elements.size) || keptBoxes.size != kept.size || kept.isEmpty()) {
            return CoverLine(line.text, frameBox(box, width, height, region))
        }
        return CoverLine(
            kept.joinToString(" ") { it.text },
            keptBoxes.map { frameBox(it, width, height, region) }.reduce(CoverBox::union),
        )
    }

    /** [coverLine] with the boxes of its kept words, for splitting button-prompt rows. */
    /** A block's lines without a licence plate read inside a block of other text. */
    private fun withoutPlateLines(block: com.google.mlkit.vision.text.Text.TextBlock) =
        if (block.lines.size < 2) block.lines else block.lines.filterNot { isPlateCode(it.text) }

    private fun coverWordLine(line: com.google.mlkit.vision.text.Text.Line, width: Int, height: Int, region: FloatArray): CoverWordLine? {
        val cover = coverLine(line, width, height, region) ?: return null
        val elements = line.elements
        val afterScene = elements.drop(sceneWordsBeforeSpeaker(elements.map { it.text }))
        val range = if (afterScene.any { it.boundingBox == null }) null
            else strayNumberEdges(afterScene.map { it.text }, afterScene.map { frameBox(it.boundingBox!!, width, height, region) })
        val kept = if (range == null) afterScene else afterScene.subList(range.first, range.last + 1)
        val words = if (kept.any { it.boundingBox == null }) emptyList()
            else kept.map { CoverWord(it.text, frameBox(it.boundingBox!!, width, height, region)) }
        return CoverWordLine(cover, words)
    }

    private fun frameBox(box: Rect, width: Int, height: Int, region: FloatArray): CoverBox {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        return CoverBox(
            region[0] + box.left / w * region[2],
            region[1] + box.top / h * region[3],
            region[0] + box.right / w * region[2],
            region[1] + box.bottom / h * region[3],
        )
    }

    /** Each subtitle is looked up on its own, so two speakers get their own lines. */
    private fun updateCovers(
        index: Int,
        areaUnits: List<CoverUnit>,
        memory: GameTranslationMemory?,
        icons: List<ButtonIcon>,
        areaMatch: GameTranslationMatch?,
        sender: String? = null,
    ) {
        // An area whose whole text matched one pack line with certainty: the pieces
        // it was split into (at an icon, as short label rows, or a subtitle's
        // second line read apart) are covered as that one line, so no piece is
        // looked up on its own and shown with another translation. Several
        // speakers read together are never one cover.
        val hudArea = hudCoverArea(index)
        // The name may also have been read as a short label beside its contact icon.
        val senderName = sender ?: if (!hudArea || index == screenIndex) null else areaUnits.minByOrNull { it.box.top }
            ?.takeIf { it.prompt && it.text.trim().split(' ').size <= 3 }?.text?.trim()
        // The area's own translation decides the grouping even when OCR spelled a
        // word differently in this frame ("so." / "s."): frames that match less
        // certainly must not cut the same message into other pieces.
        // A match joined from several pack lines (entry ids "a+b") is several
        // texts on screen, each keeping its own cover.
        val certainArea = areaMatch?.takeIf {
            speakerTurns(it.source).size < 2 && '+' !in it.entryId &&
                (it.matchType in CERTAIN_COVER_MATCHES || it.score >= JOIN_AREA_SCORE)
        }?.let { match -> if (senderName == null) match else withoutSender(match, senderName) }
        val (units, joinedUnit) = if (certainArea == null) areaUnits to null
            else joinUnitsOfPackLine(areaUnits, certainArea.source)
        // A prompt label (and every line of a HUD area) is translated on its own
        // once it has been read in two frames in a row, so one-frame OCR
        // misspellings cost no request.
        val hud = hudCoverArea(index)
        val labelKeys = units.mapTo(HashSet()) { unit ->
            when {
                unit.prompt -> coverLabelKey(unit.text)
                hud -> canonicalTranslationKey(unit.text)
                else -> canonicalTranslationKey(spokenLine(unit.text).body)
            }
        }
        val labelsBefore = coverLabelsSeen.put(index, labelKeys).orEmpty()
        val screen = index >= 0 && index == screenIndex
        val observations = units.map { unit ->
            // Interface words of the whole screen's area ("EXIT", "SET DESTINATION")
            // read the same everywhere: a fixed Turkish before the pack and the engine.
            if (screen && targetIsTurkish()) uiCommandTurkish(unit.text)?.let { turkish ->
                return@map CoverObservation(unit, CoverMatch("ui:${menuKey(unit.text)}", turkish, immediate = true))
            }
            val alone = unit.prompt || hud
            // A message the area's pack lookup already missed is sent to the
            // on-device engine at once, while the slower pack searches below run.
            val earlyKey = if (hud && !unit.prompt && areaMatch == null && !isCloudEngine() &&
                unit.text.split(' ').count { word -> word.count(Char::isLetter) >= 2 } >= EARLY_COVER_WORDS)
                canonicalTranslationKey(unit.text).also { key ->
                    coverLabelTranslation(key, unit.text, request = true, hudContext = false)
                } else null
            // A pack line that only repeats the English ("SELECT" -> "SELECT")
            // is no translation for a label; ask the live engine instead.
            val match = if (joinedUnit != null && unit === joinedUnit) certainArea
                else memory?.let { it.findExact(unit.text) ?: it.find(unit.text) }
                    ?.takeUnless { alone && isUntranslatedEcho(unit.text, it.target) }
            if (match == null && alone) {
                // A message in a HUD area holding several pack lines is joined
                // sentence by sentence from the pack before any live request.
                if (!unit.prompt) composeFromPack(memory, unit.text)?.let { composed ->
                    return@map CoverObservation(unit, CoverMatch("composed:${composed.key}", composed.text, immediate = true))
                }
                // Short labels get the HUD context; a sentence in a HUD area (a tip,
                // a message) is translated like a subtitle and shares its cache.
                val key = if (unit.prompt) coverLabelKey(unit.text) else canonicalTranslationKey(unit.text)
                return@map CoverObservation(unit, coverLabelTranslation(key, unit.text,
                    request = key in labelsBefore || key == earlyKey, hudContext = unit.prompt)
                    ?.let { translated -> CoverMatch("label:$key", translated,
                        immediate = !(units.size == 1 && isNameLike(unit.text))) })
            }
            if (match == null) return@map CoverObservation(unit, subtitleCoverWithoutWholeMatch(index, unit, memory, labelsBefore))
            CoverObservation(unit, match?.let {
                val text = subtitleTextEvent(index, it.target, "none", it)["text"] as String
                // The game's own buttons stay visible beside a prompt label.
                val unitIcons = if (unit.prompt) emptyList() else icons.filter { icon ->
                    icon.box.centerX in unit.box.left..unit.box.right &&
                        icon.box.centerY in (unit.box.top - unit.lineHeight)..(unit.box.bottom + unit.lineHeight) }
                CoverMatch(
                    key = "${it.gameId}:${it.entryId}:${it.segmentIndex ?: -1}",
                    text = if (unitIcons.isEmpty()) text else insertButtonIcons(text, unitIcons.size, targetIsTurkish()),
                    // A name alone at the top of a phone or notice area may be the sender
                    // of a message read a frame later: it waits for a second frame.
                    immediate = (it.matchType in CERTAIN_COVER_MATCHES || it.score >= CERTAIN_COVER_SCORE) &&
                        !(hud && units.size == 1 && isNameLike(unit.text)),
                    icons = unitIcons.map { icon -> icon.png },
                )
            })
        }
            // A "translation" that only repeats the English (a brand glued above the subtitle,
            // "UAPID", 30 Nov log) covers nothing: no cover for it.
            .map { observation ->
                val match = observation.match
                if (match != null && !screen && isUntranslatedEcho(observation.unit.text, match.text))
                    observation.copy(match = null) else observation
            }
        val tracker = coverTracker(index)
        // A menu read misses a line now and then (a misread, the map dragged): its
        // covers stay longer, so they do not blink; they all go when the menu closes.
        if (screen) tracker.missMillis = if (screenMenuHolds(SystemClock.elapsedRealtime())) SCREEN_MENU_MISS_MILLIS
            else SCREEN_MISS_MILLIS
        // A phone swaying in the hand is missed a frame or two: its bubbles stay (CouchSubs keeps them too),
        // and still go about a second after the phone is put away.
        if (index >= 0 && index == phoneIndex) {
            tracker.missMillis = PHONE_MISS_MILLIS
            // Another screen (the message list after a chat) or a scroll: the old bubbles go at once.
            tracker.dropCovered = true
        }
        val changed = tracker.observe(observations, SystemClock.elapsedRealtime())
        when {
            changed != null -> emitCovers(index, changed)
            // The same bubbles, but reads agreed one of them is on the other side: redraw it.
            index >= 0 && index == phoneIndex && votePhoneSides(tracker.current()) -> emitCovers(index, tracker.current())
            // A speaker's colour settled after the line was put up: paint it now.
            coverColorVersions[index] != speakerColors.version && tracker.current().isNotEmpty() ->
                emitCovers(index, tracker.current())
        }
    }

    private fun targetIsTurkish() = targetLanguageCode.startsWith(TranslateLanguage.TURKISH)

    /**
     * A subtitle box no single pack line matches. Several pack lines shown
     * together are joined sentence by sentence. Otherwise, when the area's own
     * translation came from the pack (it matched just one of the lines, so no
     * live text covers the box), the box is translated live on its own; its
     * speaker label stays as the game shows it.
     */
    private fun subtitleCoverWithoutWholeMatch(
        index: Int,
        unit: CoverUnit,
        memory: GameTranslationMemory?,
        labelsBefore: Set<String>,
    ): CoverMatch? {
        composeFromPack(memory, unit.text)
            ?.let { composed -> return CoverMatch("composed:${composed.key}", composed.text, immediate = true) }
        // Only while the area shows a pack line: a box with no pack line at all is
        // already being translated by the area's own live path (no second request).
        if (coverTracker(index).hasLiveText() || regionStates.getOrNull(index)?.memoryMatchedKey == null) return null
        val line = spokenLine(unit.text)
        val key = canonicalTranslationKey(line.body)
        return coverLabelTranslation(key, line.body, request = key in labelsBefore, hudContext = false)
            ?.let { translated -> CoverMatch("live-box:$key", line.withSpeaker(translated), immediate = true) }
    }

    /** A pack line that starts with the sender's name, without it ("Donnie, az önce …" -> "Az önce …"). */
    private fun withoutSender(match: GameTranslationMatch, sender: String): GameTranslationMatch {
        val source = withoutLeadingName(match.source, sender, Locale.ROOT) ?: return match
        val locale = Locale.forLanguageTag(targetLanguageCode.substringBefore('-'))
        return match.copy(source = source, target = withoutLeadingName(match.target, sender, locale) ?: match.target)
    }

    /** [text]'s sentences each found in the pack with certainty, joined in order; or null. */
    private fun composeFromPack(memory: GameTranslationMemory?, text: String): ComposedCover? {
        if (memory == null) return null
        // Runs of several sentences are only probed exactly (a cheap hash lookup);
        // the slow fuzzy search is spent on one sentence at a time, so a message
        // of n sentences costs at most n fuzzy searches, not one per run.
        return composeFromSentences(text) { piece ->
            (memory.findExact(piece) ?: memory.takeIf { !SENTENCE_GAP.containsMatchIn(piece) }?.find(piece)?.takeIf {
                it.matchType in CERTAIN_COVER_MATCHES || it.score >= CERTAIN_COVER_SCORE
            })?.let { match -> match.target to "${match.gameId}:${match.entryId}:${match.segmentIndex ?: -1}" }
        }
    }

    /**
     * Labels are cached apart from subtitle lines: they are translated with a
     * HUD context, so "SELECT" alone becomes "SEÇ" rather than staying English.
     */
    private fun coverLabelKey(text: String) = COVER_LABEL_KEY_PREFIX + canonicalTranslationKey(text)

    /**
     * A prompt label's live translation from the caches, or null. When [request]
     * is set and nothing is cached yet, asks the selected engine once; the result
     * lands in the cache and is drawn on a following frame.
     */
    private fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean = true): String? {
        val stored = translationCache[key] ?: if (isCloudEngine())
            cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key)?.also { translationCache[key] = it } else null
        // A sentence OCR spells a little differently in this frame ("upa good
        // fight." / "up a good fight,") keeps the translation it already has.
        val cached = stored ?: if (hudContext) null else similarCoverTranslation(text)
        if (cached != null) return cached.takeUnless { isUntranslatedEcho(text, it) }
        if (request) requestCoverLabel(key, text, hudContext)
        return null
    }

    /** Live sentence translations of HUD covers, newest last: (English as read, translation). */
    private val recentCoverTranslations = ArrayDeque<Pair<String, String>>()

    /** The newest live translation whose English has nearly the same words as [text] (both ways), or null. */
    private fun similarCoverTranslation(text: String): String? {
        val words = coverSimilarityWords(text)
        if (words.size < EARLY_COVER_WORDS) return null
        return synchronized(recentCoverTranslations) {
            recentCoverTranslations.lastOrNull { (source, _) ->
                val other = coverSimilarityWords(source)
                other.isNotEmpty() && words.count { it in other } >= words.size * SIMILAR_COVER_WORDS &&
                    other.count { it in words } >= other.size * SIMILAR_COVER_WORDS
            }?.second
        }
    }

    /** Lower-case words with joined/split spellings evened out by also keeping each word pair joined. */
    private fun coverSimilarityWords(text: String): Set<String> {
        val words = Regex("""[\p{L}\p{N}]+""").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
        return (words + words.zipWithNext { a, b -> a + b }).toHashSet()
    }

    private fun requestCoverLabel(key: String, text: String, hudContext: Boolean) {
        if (closed || !enabled || !liveTranslationSupported() || !coverLabelsInFlight.add(key)) return
        val revision = deepLRevision.get()
        val engine = translationEngine
        val source = sourceLanguageCode
        val target = targetLanguageCode
        fun done(translated: String?) {
            recognitionExecutor.execute {
                coverLabelsInFlight.remove(key)
                if (translated.isNullOrBlank() || containsUnknownToken(translated) ||
                    revision != deepLRevision.get() || engine != translationEngine) return@execute
                translationCache[key] = translated
                if (!hudContext) synchronized(recentCoverTranslations) {
                    recentCoverTranslations.removeAll { it.first == text }
                    recentCoverTranslations.addLast(text to translated)
                    while (recentCoverTranslations.size > RECENT_COVER_TRANSLATIONS) recentCoverTranslations.removeFirst()
                }
                if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                    "COVER_LABEL_TRANSLATED engine=$engine source=${logText(text)} output=${logText(translated)}")
            }
        }
        try {
            when {
                isCloudEngine() -> {
                    val apiKey = when {
                        cloudRetry.waiting || deepLApiKey.isBlank() -> null
                        engine == "gemini" -> geminiKeyPool.acquire()
                        else -> deepLApiKey
                    }
                    if (apiKey == null) { coverLabelsInFlight.remove(key); return }
                    deepLExecutor.execute {
                        done(runCatching {
                            if (engine == "gemini") geminiTranslationEngine.translate(source, target, key, text, apiKey).text
                            else deepLTranslationEngine.translate(source, target, key, text, apiKey, COVER_LABEL_AREA,
                                context = if (hudContext) COVER_LABEL_CONTEXT else null).text
                        }.getOrNull())
                    }
                }
                engine == "mlkit" -> {
                    if (!translationModelReady) { coverLabelsInFlight.remove(key); return }
                    translator.translate(text)
                        .addOnSuccessListener(recognitionExecutor) { done(it) }
                        .addOnFailureListener(recognitionExecutor) { done(null) }
                }
                engine == "opus" -> {
                    // Only a model that is already loaded; the subtitle path loads it.
                    val model = marianTranslator ?: run { coverLabelsInFlight.remove(key); return }
                    localTranslationQueue.submit(COVER_LABEL_QUEUE + (key.hashCode() and 0xFF), "label:$key") {
                        done(runCatching { model.translate(text) }.getOrNull())
                    }
                }
                engine == "hplt" -> {
                    val model = hpltTranslator ?: run { coverLabelsInFlight.remove(key); return }
                    marianExecutor.execute { done(runCatching { model.translate(text) }.getOrNull()) }
                }
                else -> coverLabelsInFlight.remove(key)
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            coverLabelsInFlight.remove(key)
        }
    }

    /** Icons cut out of the crop where a wide word gap holds a drawn shape. */
    /** Per HUD area: where its text was seen ([HudSettleTracker]). */
    private val hudSettle = ConcurrentHashMap<Int, HudSettleTracker>()

    /** The last read per area that the pack had, for rereads that only OCR spoiled. */
    private data class PackRead(val text: String, val match: GameTranslationMatch, val at: Long)
    private val lastPackReads = ConcurrentHashMap<Int, PackRead>()
    /** Each speaker's name colour as the game paints it, read from the frames. */
    private val speakerColors = SpeakerColorBook()
    /** The user's choice: names in colour at all, and the colour of names the game writes white. */
    @Volatile private var speakerColorsEnabled = false
    @Volatile private var speakerFixedColor: Int? = null

    /**
     * [enabled] off: no frame is sampled and no name is coloured. [fixedColor]
     * (RGB) colours the names the game writes without a colour; null leaves them.
     */
    fun setSpeakerColorOptions(enabled: Boolean, fixedColor: Int?) {
        val fixed = fixedColor?.and(0xFFFFFF)
        if (enabled == speakerColorsEnabled && fixed == speakerFixedColor) return
        speakerColorsEnabled = enabled
        speakerFixedColor = fixed
        if (!enabled) speakerColors.clear()
        // The covers on screen are sent again with or without their colours.
        speakerColors.touch()
    }

    private fun speakerColorFor(name: String): Int? {
        if (!speakerColorsEnabled) return null
        return speakerColors.colorOf(name) ?: speakerFixedColor?.takeIf { speakerColors.isColourless(name) }
    }

    /**
     * The colour of each speaker name at the start of [lines] ("Lucia: …"), for
     * names whose colour is not settled yet. Only a raw frame has the game's
     * colours; a preprocessed one (grey, thresholded) is not read.
     */
    private fun sampleSpeakerColors(
        regionIndex: Int,
        lines: List<com.google.mlkit.vision.text.Text.Line>,
        bitmap: Bitmap,
    ): List<Pair<String, Int?>> {
        if (bitmap.isRecycled) return emptyList()
        return lines.mapNotNull { line ->
            val label = splitSpeakerLabel(line.text).label ?: return@mapNotNull null
            if (speakerColors.isSettled(label)) return@mapNotNull null
            fun skipped(reason: String): Pair<String, Int?>? {
                if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "SPEAKER_COLOR area=${regionIndex + 1} name=${logText(label)} result=$reason")
                return null
            }
            val elements = line.elements
            val colon = elements.indexOfFirst { it.text.endsWith(":") }
            if (colon < 0 || colon > MAX_LABEL_ELEMENTS) return@mapNotNull skipped("no_colon")
            // "Lucia:" or "Lucia :" — the name's own words, the colon with them.
            val words = label.split(' ').size
            val first = (colon + 1 - words - if (elements[colon].text.any(Char::isLetter)) 0 else 1).coerceAtLeast(0)
            val name = pixelsIn(bitmap, elements.subList(first, colon + 1).mapNotNull { it.boundingBox })
                ?: return@mapNotNull skipped("no_box")
            val body = pixelsIn(bitmap, elements.drop(colon + 1).take(MAX_LABEL_ELEMENTS).mapNotNull { it.boundingBox })
            val read = readLabelInk(name, body)
            if (diagnosticsEnabled()) {
                fun hex(color: Int?) = color?.let { "#%06x".format(Locale.ROOT, it) } ?: "-"
                Log.i(OCR_LOG_TAG, "SPEAKER_COLOR area=${regionIndex + 1} name=${logText(label)} result=${read.reason} " +
                    "ink=${hex(read.ink)} inkChroma=${read.ink?.let(::chroma) ?: -1} body=${hex(read.body)} " +
                    "bodyChroma=${read.body?.let(::chroma) ?: -1} color=${hex(read.color)}")
            }
            // A white or grey name is a colourless one (the fixed colour may apply);
            // other misses (the picture behind it) say nothing.
            when {
                read.color != null -> label to read.color
                read.reason == "white" -> label to null
                else -> null
            }
        }
    }

    private fun pixelsIn(bitmap: Bitmap, boxes: List<Rect>): IntArray? {
        if (boxes.isEmpty()) return null
        val left = boxes.minOf { it.left }.coerceIn(0, bitmap.width - 1)
        val top = boxes.minOf { it.top }.coerceIn(0, bitmap.height - 1)
        val right = boxes.maxOf { it.right }.coerceIn(left + 1, bitmap.width)
        val bottom = boxes.maxOf { it.bottom }.coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top
        if (width * height > MAX_LABEL_PIXELS) return null
        return try {
            IntArray(width * height).also { bitmap.getPixels(it, 0, width, left, top, width, height) }
        } catch (_: RuntimeException) { null }
    }
    /** Per HUD area: the block texts whose panel measurement was logged last. */
    private val hudPanelLogged = ConcurrentHashMap<Int, MutableSet<String>>()

    /**
     * The blocks of a HUD area that may be translated: every block a pack line
     * matches, and others that read as words, are not a stack of sign lines and
     * have stayed in place. The flat-panel check is only measured and logged
     * (HUD_PANEL), not applied yet.
     */
    private fun hudEvidence(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        bitmap: Bitmap,
        region: FloatArray,
        now: Long,
        menu: Boolean = false,
        phone: Boolean = false,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        val memory = matchingGameMemory()
        val settle = hudSettle.getOrPut(regionIndex) { HudSettleTracker() }
        val reads = blocks.map { block ->
            val text = block.lines.joinToString(" ") { it.text }
            Triple(block, text, block.lines.map { it.toSceneTextLine(bitmap.width, bitmap.height) })
        }
        // Every block is seen by the tracker, kept or not, so a sign stays unsettled while it moves.
        val settled = reads.map { (_, text, lines) -> settle.settled(text, lines, now) }
        settle.endFrame(now)
        // A pack line that only repeats its English ("FARMFIX" -> "Farmfix") is a
        // brand or a name the game also paints on signs: no evidence of interface.
        // A one- or two-word read undone into a pack line ("SLAVING" -> "Saving",
        // "FARMFIDX" -> "Farmfix") is too thin to count either.
        // In a menu an interface word is known too ("RECENTER", "BACK").
        val known = reads.map { (block, text, _) ->
            if (menu && block.lines.all { isUiCommand(it.text) }) return@map true
            memory?.findQuick(text)?.takeUnless { match ->
                isUntranslatedEcho(match.source, match.target) ||
                    (match.matchType == "ocr_variant" && text.split(' ').count { it.any(Char::isLetter) } < 3)
            } != null
        }
        // A stack of short capital lines is a sign or billboard unless a button sits beside it.
        val signLines = reads.indices.filter { !known[it] }.flatMap { index -> reads[index].first.lines.filter { isSignLine(it.text) } }
        // A menu is all capital labels: no sign rule there.
        val signs = !menu && signLines.size >= 2 && findButtonIcons(blocks, bitmap, region).isEmpty()
        val logged = hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }
        // Only a large pack's word list stands for the game's English; a small
        // pack lacks too many ordinary words to call one broken.
        val vocabulary = memory?.takeIf { it.entryCount >= HUD_VOCABULARY_ENTRIES }?.let { it::knowsWord }
        return reads.indices.filter { index ->
            val (block, text, _) = reads[index]
            val reason = if (known[index]) {
                // A pack line of one or two words can still be a sign glimpsed in
                // passing ("The Keys" read as "The Reys"): it has to stay put first.
                // A menu does not move on its own: what it shows needs no settling time.
                if (menu || phone || settled[index] || text.split(' ', '\n').count { word -> word.any(Char::isLetter) } >= KNOWN_SETTLE_WORDS) return@filter true
                "unsettled"
            } else when {
                isGarbledRead(text, vocabulary) -> "garbled"
                signs && block.lines.all { isSignLine(it.text) } -> "sign"
                // A sentence (a message, a tip) is no sign: it needs no settling time.
                // In a menu a piece of a description ("at his trailer.") needs no settling time either.
                // The phone sways in the hand: its panel test already shows it is the phone.
                !menu && !phone && !settled[index] && !isSentenceLike(text) -> "unsettled"
                else -> null
            }
            if (reason != null && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=$reason text=${logText(block.text)}")
            // Measurement mode: what a flat-panel rule would say, once per text,
            // also for text the other rules dropped (signs measured for comparison).
            if (diagnosticsEnabled() && logged.add(canonicalTranslationKey(text))) {
                if (logged.size > 64) logged.remove(logged.first())
                val boxes = block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
                val stats = if (bitmap.isRecycled) null else measurePanel(bitmap.width, bitmap.height, boxes) { x, y ->
                    val pixel = bitmap.getPixel(x, y)
                    (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
                }
                Log.i(OCR_LOG_TAG, "HUD_PANEL area=${regionIndex + 1} verdict=" +
                    "${if (stats == null) "unknown" else if (stats.flatPanel) "keep" else "would_reject"} " +
                    "rejected=${reason ?: "-"} ground=${stats?.ground ?: -1} spread=${stats?.spread ?: -1} " +
                    "ink=${stats?.ink ?: 0} text=${logText(text)}")
            }
            reason == null
        }.map { reads[it].first }
    }

    private fun findButtonIcons(
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        bitmap: Bitmap,
        region: FloatArray,
    ): List<ButtonIcon> {
        if (bitmap.isRecycled) return emptyList()
        val words = blocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { element ->
            element.boundingBox?.let { IconWord(it.left, it.top, it.right, it.bottom, element.text) }
        }
        if (words.size < 2) return emptyList()
        return buttonIconGaps(words, bitmap.width, bitmap.height).mapNotNull { area ->
            try {
                val pixels = IntArray(area.width * area.height)
                bitmap.getPixels(pixels, 0, area.width, area.left, area.top, area.width, area.height)
                val ink = iconInk(pixels, area, (area.height / ICON_AREA_LINES).roundToInt()) ?: return@mapNotNull null
                val left = (area.left + ink.left - 1).coerceAtLeast(0)
                val top = (area.top + ink.top - 1).coerceAtLeast(0)
                val right = (area.left + ink.right + 1).coerceAtMost(bitmap.width)
                val bottom = (area.top + ink.bottom + 1).coerceAtMost(bitmap.height)
                val crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                val png = try {
                    ByteArrayOutputStream().use { out ->
                        crop.compress(Bitmap.CompressFormat.PNG, 100, out)
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }
                } finally {
                    if (crop !== bitmap) crop.recycle()
                }
                ButtonIcon(png, frameBox(Rect(left, top, right, bottom), bitmap.width, bitmap.height, region))
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun rememberIcons(index: Int, text: String, icons: List<ButtonIcon>) {
        if (icons.isEmpty() || text.isBlank()) return
        val reads = iconReads.getOrPut(index) { LinkedHashMap() }
        synchronized(reads) {
            reads.remove(text)
            reads[text] = icons
            while (reads.size > MAX_ICON_READS) reads.remove(reads.keys.first())
        }
    }

    /** Icons seen beside [source], also when OCR spelt it slightly differently. */
    private fun iconsFor(index: Int, source: String): List<ButtonIcon> {
        val reads = iconReads[index] ?: return emptyList()
        synchronized(reads) {
            reads[source]?.let { return it }
            val words = iconKeyWords(source)
            if (words.isEmpty()) return emptyList()
            return reads.entries.lastOrNull { (key, _) ->
                val other = iconKeyWords(key)
                other.isNotEmpty() && words.count { it in other } * 5 >= words.size * 4 &&
                    other.count { it in words } * 5 >= other.size * 4
            }?.value ?: emptyList()
        }
    }

    private fun iconKeyWords(text: String): Set<String> =
        ICON_KEY_WORD.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toSet()

    private fun resetCovers(only: (Int) -> Boolean = { true }) {
        coverTrackers.keys.filter(only).forEach { index ->
            coverLabelsSeen.remove(index)
            coverTrackers.remove(index)?.reset()?.let { emitCovers(index, it) }
        }
    }

    /** Per area: the speaker colours its covers were last sent with. */
    private val coverColorVersions = ConcurrentHashMap<Int, Int>()

    private fun emitCovers(index: Int, items: List<CoverItem>) {
        coverColorVersions[index] = speakerColors.version
        if (index >= 0 && index == phoneIndex) {
            emitPhoneCovers(items)
            return
        }
        // The whole screen's covers reach receivers as style area ScreenText.AREA.
        val wire = if (index >= 0 && index == screenIndex) ScreenText.AREA else index
        // "Menülerde Türkçeyi yanına yaz": one-line menu labels go next to their English where there is room.
        val shown = if (wire == ScreenText.AREA && screenMenuBeside && items.isNotEmpty() &&
            screenMenuHolds(SystemClock.elapsedRealtime())) {
            val labels = items.filter { it.box.height <= it.lineHeight * BESIDE_MAX_LINES }
            val beside = MenuLayout.beside(labels.map { it.id to it.box }, screenWordBoxes)
            items.map { item -> beside[item.id]?.let { box -> item.copy(box = box, fit = true) } ?: item }
        } else items
        val colours = if (wire == ScreenText.AREA) screenCoverColours(items) else emptyMap()
        if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "SUBTITLE_COVERS area=${index + 1} items=${shown.size} " +
            shown.joinToString(" | ") { "#${it.id} top=${"%.3f".format(Locale.ROOT, it.box.top)} ${logText(it.text)}" })
        emit(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to wire,
            "items" to shown.map { item ->
                mapOf(
                    // Ids are counted per area; receivers keep one list for all areas.
                    "id" to wire * COVER_ID_STRIDE + item.id,
                    "text" to item.text,
                    "left" to item.box.left.toDouble(),
                    "top" to item.box.top.toDouble(),
                    "width" to item.box.width.toDouble(),
                    "height" to item.box.height.toDouble(),
                    "lineHeight" to item.lineHeight.toDouble(),
                    "area" to wire,
                ) + (if (item.icons.isEmpty()) emptyMap() else mapOf("icons" to item.icons)) +
                    speakerColorSpans(item.text, ::speakerColorFor).let { spans ->
                        if (spans.isEmpty()) emptyMap() else mapOf("speakerColors" to spans) } +
                    // A HUD area's covers (a phone message, a prompt) keep the size of
                    // the English they replace; subtitles use the subtitle font.
                    (if (item.fit || hudCoverArea(index)) mapOf("fit" to true) else emptyMap()) +
                    // The game's own colours (TV app 1.0.9 draws them; older ones keep the area's look).
                    (colours[item.id]?.let { colour ->
                        mapOf("background" to (OPAQUE or colour.background), "textColor" to (OPAQUE or colour.text))
                    } ?: emptyMap())
            },
        ))
    }

    /** The game's colours of the screen's covers: measured this read where a cover's English was read, else kept from before. */
    private fun screenCoverColours(items: List<CoverItem>): Map<Int, TextColours> {
        val measured = screenUnitColours
        for (item in items) {
            val best = measured.maxByOrNull { overlapShare(it.first, item.box) }
                ?.takeIf { overlapShare(it.first, item.box) >= 0.5f } ?: continue
            screenItemColours[item.id] = best.second
        }
        screenItemColours.keys.retainAll(items.mapTo(HashSet()) { it.id })
        return HashMap(screenItemColours)
    }

    /** [ScreenColours] of a frame box, read from [bitmap] (the [region] of the frame). */
    private fun screenColoursOf(box: CoverBox, bitmap: Bitmap, region: FloatArray): TextColours? {
        if (region[2] <= 0f || region[3] <= 0f) return null
        fun x(value: Float) = ((value - region[0]) / region[2] * bitmap.width).toInt()
        fun y(value: Float) = ((value - region[1]) / region[3] * bitmap.height).toInt()
        val pixels = intArrayOf(x(box.left), y(box.top), x(box.right), y(box.bottom))
        return try {
            ScreenColours.read(bitmap.width, bitmap.height, pixels) { px, py -> bitmap.getPixel(px, py) }
        } catch (_: IllegalStateException) {
            null
        }
    }

    /**
     * The GTA 6 phone's area keeps only text on the phone's screen: a flat light
     * panel with dark text ([GtaPhone.isPhoneText]) that also passes the HUD
     * rules (a light shirt or sign behind the phone is garbled, a sign or
     * unsettled). Each kept block's colour, the screen's steady edges and its
     * place are remembered for [phoneCoverUnits], [readPhone] and [withoutPhoneText].
     */
    private fun phoneBlocks(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        bitmap: Bitmap,
        region: FloatArray,
        now: Long,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        if (bitmap.isRecycled) return emptyList()
        fun luma(x: Int, y: Int): Int {
            val pixel = bitmap.getPixel(x, y)
            return (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
        }
        fun boxesOf(block: com.google.mlkit.vision.text.Text.TextBlock) =
            block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
        // Each line's own corners (tilted with the phone), when the recognizer gives all four.
        fun quadsOf(block: com.google.mlkit.vision.text.Text.TextBlock) = block.lines.mapNotNull { line ->
            line.cornerPoints?.takeIf { it.size == 4 }?.let { points -> IntArray(8) { i -> if (i % 2 == 0) points[i / 2].x else points[i / 2].y } }
        }.takeIf { it.size == block.lines.size }
        val logged = hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }
        val onPanel = blocks.filter { block ->
            val quads = quadsOf(block)
            val ink = (if (quads != null) GtaPhone.measureQuads(bitmap.width, bitmap.height, quads) { x, y -> luma(x, y) } else null)
                ?: GtaPhone.measure(bitmap.width, bitmap.height, boxesOf(block)) { x, y -> luma(x, y) }
            val keep = GtaPhone.isPhoneText(ink)
            val text = block.lines.joinToString(" ") { it.text }
            if (diagnosticsEnabled() && logged.add("${if (keep) "panel" else "not_phone"}|${canonicalTranslationKey(text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                Log.i(OCR_LOG_TAG, "GTA_PHONE area=${regionIndex + 1} verdict=${if (keep) "panel" else "not_phone"} " +
                    "ground=${ink?.ground ?: -1} spread=${ink?.spread ?: -1} dark=${ink?.dark ?: 0} text=${logText(text)}")
            }
            keep
        }
        // The bottom-right notification card ("Burned Man / I sent you the cut…")
        // is also a light panel with dark text and pokes into this area. It is
        // read by the user's own notice area; here only the phone held up
        // counts (see GtaPhone.phoneText).
        val phoneText = GtaPhone.phoneText(onPanel.map { block ->
            block.boundingBox?.let { frameBox(it, bitmap.width, bitmap.height, region) }
        }, region)
        val onPhone = onPanel.filterIndexed { index, block ->
            val keep = phoneText[index]
            if (!keep && diagnosticsEnabled() && logged.add("notice|${canonicalTranslationKey(block.text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                Log.i(OCR_LOG_TAG, "GTA_PHONE area=${regionIndex + 1} verdict=not_on_phone text=${logText(block.text)}")
            }
            keep
        }
        // The phone sways in the hand, so its lines need no settling time once it is clearly the phone:
        // read a moment ago, or two bubbles at once. A single light sign with dark text still has to stay put.
        val open = (phoneScreen != null && now - phoneScreenAt <= PHONE_FOLLOW_MILLIS) || onPhone.size >= 2
        val kept = if (onPhone.isEmpty()) onPhone else hudEvidence(regionIndex, onPhone, bitmap, region, now, phone = open)
        val frames = kept.mapNotNull { block ->
            val frame = block.boundingBox?.let { frameBox(it, bitmap.width, bitmap.height, region) } ?: return@mapNotNull null
            val ground = quadsOf(block)?.let { quads ->
                GtaPhone.groundColorQuads(bitmap.width, bitmap.height, quads) { x, y -> bitmap.getPixel(x, y) and 0xffffff }
            } ?: GtaPhone.groundColor(bitmap.width, bitmap.height, boxesOf(block)) { x, y -> bitmap.getPixel(x, y) and 0xffffff }
            Triple(frame, ground, block)
        }
        phoneBlockColours = frames.mapNotNull { (frame, ground, _) -> ground?.let { frame to GtaPhone.blueness(it) } }
        // The screen's edges, measured on this read; a width far from the phone's (a photo, the gallery) is no measure.
        val span = if (bitmap.isRecycled) null else GtaPhone.screenSpan(bitmap.width, bitmap.height,
            kept.flatMap(::boxesOf)) { x, y -> luma(x, y) }
        val measuredSpan = span?.let { floatArrayOf(region[0] + it[0].toFloat() / bitmap.width * region[2],
            region[0] + it[1].toFloat() / bitmap.width * region[2]) }
            ?.takeIf { it[1] - it[0] in GtaPhone.SCREEN_WIDTH * SPAN_MIN_SHARE..GtaPhone.SCREEN_WIDTH * SPAN_MAX_SHARE }
        val previousSpan = phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }
        if (measuredSpan != null) {
            phoneSpan = if (previousSpan == null) measuredSpan else {
                val width = (previousSpan[1] - previousSpan[0]) * (1f - SPAN_WIDTH_WEIGHT) + (measuredSpan[1] - measuredSpan[0]) * SPAN_WIDTH_WEIGHT
                val centre = (measuredSpan[0] + measuredSpan[1]) / 2f
                floatArrayOf(centre - width / 2f, centre + width / 2f)
            }
            phoneSpanAt = now
        }
        frames.map { it.first }.reduceOrNull(CoverBox::union)?.let { phoneScreen = it; phoneScreenAt = now }
        return kept
    }

    /**
     * The phone's kept blocks as messages ([GtaPhoneChat.messages]): one cover
     * per bubble or note ("New messages", "Messages"), a sender's name and the
     * chat's header left as the game shows them. Each message's side is
     * remembered for [emitPhoneCovers]: by its place, else by its colour next to
     * the bubbles whose place told theirs; notes are remembered as notes.
     */
    private fun phoneCoverUnits(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        now: Long,
    ): List<CoverUnit> {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val lines = blocks.flatMap(::withoutPlateLines).mapNotNull { line ->
            val cover = coverLine(line, width, height, region) ?: return@mapNotNull null
            val corners = line.cornerPoints?.takeIf { it.size == 4 }?.let { points ->
                FloatArray(8) { i -> if (i % 2 == 0) region[0] + points[i / 2].x / w * region[2] else region[1] + points[i / 2].y / h * region[3] }
            }
            PhoneLine(cover.text, cover.box, corners)
        }
        val span = phoneSpan?.takeIf { now - phoneSpanAt <= PHONE_FOLLOW_MILLIS }
        val messages = GtaPhoneChat.messages(lines, span?.get(0), span?.get(1), region[0], region[0] + region[2])
        val colours = phoneBlockColours
        val blueness = messages.map { message ->
            colours.maxByOrNull { overlapShare(it.first, message.unit.box) }
                ?.takeIf { overlapShare(it.first, message.unit.box) >= 0.5f }?.second
        }
        val byColour = GtaPhoneChat.byColour(blueness, messages.map { it.outgoing })
        val logged = hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }
        messages.forEachIndexed { index, message ->
            val side = when { message.note -> "note"; message.outgoing == true -> "right"; message.outgoing == false -> "left"
                byColour[index] == true -> "blue"; byColour[index] == false -> "cream"; else -> "-" }
            if (diagnosticsEnabled() && logged.add("side|$side|${canonicalTranslationKey(message.unit.text)}")) {
                if (logged.size > 64) logged.remove(logged.first())
                val box = message.unit.box
                Log.i(OCR_LOG_TAG, "GTA_PHONE_SIDE area=${regionIndex + 1} side=$side " +
                    "box=${"%.3f-%.3f".format(Locale.ROOT, box.left, box.right)} " +
                    "screen=${"%.3f-%.3f".format(Locale.ROOT, span?.get(0) ?: -1f, span?.get(1) ?: -1f)} text=${logText(message.unit.text)}")
            }
        }
        val shown = messages.withIndex().filter { (_, message) ->
            message.unit.text.count(Char::isLetter) >= 2 &&
                !isNonLinguisticOcr(message.unit.text) && !isMeasureOrTime(message.unit.text)
        }
        phoneSurfaces = shown.map { (index, message) ->
            Triple(message.unit.box, message.outgoing ?: byColour[index], message.outgoing != null)
        }
        phoneNoteBoxes = shown.filter { it.value.note }.map { it.value.unit.box }
        return shown.map { it.value.unit }
    }

    /** [units] with each one's line height from its lines' corners (the letters' height), never taller than before. */
    private fun withTrueLineHeights(
        units: List<CoverUnit>,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
    ): List<CoverUnit> {
        val heights = blocks.flatMap { it.lines }.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            val points = line.cornerPoints?.takeIf { it.size == 4 } ?: return@mapNotNull null
            // Top left to bottom left, in frame heights (a frame is 16:9).
            val dx = (points[3].x - points[0].x).toFloat() / width.coerceAtLeast(1) * region[2] * FRAME_ASPECT
            val dy = (points[3].y - points[0].y).toFloat() / height.coerceAtLeast(1) * region[3]
            frameBox(box, width, height, region) to kotlin.math.hypot(dx, dy)
        }
        if (heights.isEmpty()) return units
        return units.map { unit ->
            val inside = heights.filter { (box, _) ->
                box.centerX in unit.box.left..unit.box.right && box.centerY in unit.box.top..unit.box.bottom
            }.map { it.second }.filter { it > 0f }.sorted()
            if (inside.isEmpty()) unit else unit.copy(lineHeight = minOf(unit.lineHeight, inside[inside.size / 2]))
        }
    }

    /** See [ownedByOtherArea]: the owners are the user's HUD areas (not OCR 1, not the phone's own area). */
    private fun withoutOtherAreasText(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        val all = regions
        val phone = phoneIndex
        val screen = screenIndex
        fun owner(index: Int) = index != 0 && index != phone && index != screen && all.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true
        if (all.indices.none { owner(it) }) return blocks
        return blocks.filter { block ->
            val box = block.boundingBox ?: return@filter true
            val owned = ownedByOtherArea(frameBox(box, width, height, region), regionIndex, all, isOwnerArea = { owner(it) })
            if (owned && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=other_area text=${logText(block.text)}")
            !owned
        }
    }

    /** Blocks of another area that stand on the GTA 6 phone's screen (seen moments ago) are left out. */
    private fun withoutPhoneText(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        now: Long,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        val screen = phoneScreen ?: return blocks
        if (phoneIndex < 0 || now - phoneScreenAt > GtaPhone.SHIELD_MILLIS) return blocks
        return blocks.filter { block ->
            val box = block.boundingBox ?: return@filter true
            val frame = frameBox(box, width, height, region)
            val inside = frame.centerX in (screen.left - PHONE_SHIELD_MARGIN)..(screen.right + PHONE_SHIELD_MARGIN) &&
                frame.centerY in (screen.top - PHONE_SHIELD_MARGIN)..(screen.bottom + PHONE_SHIELD_MARGIN)
            if (inside && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=gta_phone text=${logText(block.text)}")
            !inside
        }
    }

    /**
     * The whole screen's area keeps the kinds of screen text the user switched
     * on ([screenTextKind]), and of those only what passes the HUD rules (a sign
     * or a shirt in the world is garbled, a stack of sign lines or moving).
     */
    private fun screenBlocks(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        bitmap: Bitmap,
        region: FloatArray,
        now: Long,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        val options = screenTextOptions
        val menu = screenMenuHolds(now)
        val logged = hudPanelLogged.getOrPut(regionIndex) { LinkedHashSet() }
        fun log(key: String, message: String) {
            if (diagnosticsEnabled() && logged.add(key)) {
                if (logged.size > 96) logged.remove(logged.first())
                Log.i(OCR_LOG_TAG, message)
            }
        }
        val memory = if (menu) matchingGameMemory() else null
        val wanted = blocks.filter { block ->
            val text = block.lines.joinToString(" ") { it.text }
            // Clock, money, distances: never translated.
            if (isMeasureOrTime(text)) return@filter false
            // In a menu everything is the menu's (tabs, lists, cards, legend).
            val kind = if (menu) ScreenTextKind.MENU
                else screenTextKind(block.lines.map { it.text }, findButtonIcons(listOf(block), bitmap, region).isNotEmpty())
            var keep = options.allows(kind)
            // A place name on the map is never translated (word list; the pixel test below too).
            if (keep && menu && block.lines.all { isPlaceName(it.text) }) {
                keep = false
                log("place|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=place_name text=${logText(text)}")
            }
            // A short label on the map itself (a place name: no panel behind it,
            // little contrast) is no menu text unless it is an interface word or a pack line.
            if (keep && menu && text.split(' ').count { word -> word.any(Char::isLetter) } <= MenuText.MAP_LABEL_WORDS &&
                block.lines.none { isUiCommand(it.text) } && memory?.findQuick(text) == null && !bitmap.isRecycled) {
                val boxes = block.lines.mapNotNull { line -> line.boundingBox?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } }
                val stats = measurePanel(bitmap.width, bitmap.height, boxes) { x, y ->
                    val pixel = bitmap.getPixel(x, y)
                    (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
                }
                // Off a flat panel, too little contrast, or on the light, uneven map itself
                // (a selected list row is light too, but perfectly even).
                if (stats != null && (!(stats.spread <= MENU_PANEL_SPREAD && abs(stats.ink) >= ScreenText.MENU_PANEL_INK) ||
                        (stats.ground >= MAP_GROUND && stats.spread > MAP_GROUND_SPREAD))) {
                    keep = false
                    log("map|${canonicalTranslationKey(text)}", "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=map_label " +
                        "ground=${stats.ground} spread=${stats.spread} ink=${stats.ink} text=${logText(text)}")
                }
            }
            log("kind|$kind|$keep|${canonicalTranslationKey(text)}",
                "SCREEN_TEXT area=${regionIndex + 1} kind=$kind keep=$keep text=${logText(text)}")
            keep
        }
        return if (wanted.isEmpty()) wanted else hudEvidence(regionIndex, wanted, bitmap, region, now, menu = menu)
    }

    /**
     * Whether a game menu is up, from the interface words of this whole-screen
     * read ([menuCommandHits]); also keeps every word's place for labels written
     * beside their English. While a menu is up the screen is read faster; when
     * it goes, its covers go at once.
     */
    private fun observeScreenMenu(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        now: Long,
    ): Boolean {
        screenWordBoxes = blocks.flatMap { it.lines }.flatMap { it.elements }
            .mapNotNull { element -> element.boundingBox?.let { frameBox(it, width, height, region) } }
        val active = if (screenTextOptions.menu) {
            screenMenu.observe(menuCommandHits(blocks.flatMap { block -> block.lines.map { it.text } }), now)
        } else {
            screenMenu.clear()
            false
        }
        val ended = screenMenu.ended(now)
        if (active != screenMenuLogged) {
            screenMenuLogged = active
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "SCREEN_MENU area=${regionIndex + 1} active=$active")
            val current = regionSettings
            if (regionIndex in current.indices) {
                regionSettings = current.toMutableList().also {
                    it[regionIndex] = if (active) ScreenText.MENU_SETTINGS else ScreenText.SETTINGS
                }
                sampleIntervalMillis = regionSettings.minOf { it.sampleIntervalMillis }
            }
        }
        if (ended) {
            coverLabelsSeen.remove(regionIndex)
            coverTrackers.remove(regionIndex)?.reset()?.let { emitCovers(regionIndex, it) }
        }
        return active
    }

    /**
     * Cover units of the whole screen's area, block by block: a help box stays
     * one translation, a row of button prompts one label per button, and lines
     * of different places on screen never join into one cover.
     */
    private fun screenCoverUnits(
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
        menu: Boolean = false,
    ): List<CoverUnit> {
        // Every line with its block: a map legend line ("2D VIEW") is no plate in a block of other lines.
        val wordLines = blocks.flatMapIndexed { blockIndex, block ->
            val lines = if (block.lines.size < 2) block.lines
                else block.lines.filterNot { isPlateCode(it.text) && !isUiCommand(it.text) }
            lines.mapNotNull { line -> coverWordLine(line, width, height, region)?.let { blockIndex to it } }
        }
        // A description's lines form one text even when each line came as a block of its own.
        val described = descriptionLines(wordLines.map { (_, wordLine) -> wordLine.line.text to wordLine.line.box })
        val descriptionLines = wordLines.filterIndexed { index, _ -> described[index] }.map { it.second.line }
        val descriptions = paragraphs(descriptionLines.map { it.text to it.box }).map { group ->
            val lines = group.map { descriptionLines[it] }
            CoverUnit(
                text = lines.joinToString(" ") { it.text.trim() },
                box = lines.map { it.box }.reduce(CoverBox::union),
                lineHeight = lines.map { it.box.height }.sorted()[lines.size / 2],
            )
        }
        val labels = wordLines.filterIndexed { index, _ -> !described[index] }
        val labelUnits = if (menu) {
            // Each menu label on its own; a row split at its wide gaps (tabs, "STYLE ... SOUVENIR").
            labels.flatMap { (_, wordLine) ->
                val split = splitCoverPrompts(listOf(wordLine), everyRowIsLabel = true)
                split.prompts + groupCoverUnits(split.rest)
            }
        } else {
            labels.groupBy({ it.first }, { it.second }).values.flatMap { blockLines ->
                val split = splitCoverPrompts(blockLines)
                split.prompts + groupCoverUnits(split.rest)
            }
        }
        val memory = if (menu) matchingGameMemory() else null
        return (labelUnits + descriptions).mapNotNull { unit ->
            if (!menu) return@mapNotNull unit
            fun known(text: String) = isUiCommand(text) || memory?.findQuick(text) != null
            // A list entry's icon read as a letter or two ("P Donnie's Trailer"): the entry alone, when it is known.
            val entry = withoutListIcon(unit.text)?.takeIf { rest -> !known(unit.text) && known(rest) }
                ?.let { rest -> unit.copy(text = rest) } ?: unit
            when {
                // Names stay as the game shows them: map places, "JASON & LUCIA", a shop's or place card's name.
                isPlaceName(entry.text) || isNamePair(entry.text) || isPlaceTitle(entry.text) -> null
                else -> entry
            }
        }.filter { unit ->
            unit.text.count(Char::isLetter) >= 2 && !isNonLinguisticOcr(unit.text) && !isMeasureOrTime(unit.text)
        }
    }

    /** The whole screen's area leaves text standing inside one of the user's areas to that area. */
    private fun withoutUserAreasText(
        regionIndex: Int,
        blocks: List<com.google.mlkit.vision.text.Text.TextBlock>,
        width: Int,
        height: Int,
        region: FloatArray,
    ): List<com.google.mlkit.vision.text.Text.TextBlock> {
        val all = regions
        val phone = phoneIndex
        val others = all.filterIndexed { index, _ -> index != regionIndex && index != phone }
        if (others.isEmpty()) return blocks
        return blocks.filter { block ->
            val box = block.boundingBox ?: return@filter true
            val owned = insideUserArea(frameBox(box, width, height, region), others)
            if (owned && diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "SCENE_TEXT_REJECTED area=${regionIndex + 1} reason=user_area text=${logText(block.text)}")
            !owned
        }
    }

    /** The whole screen's area is switched off (setting or areas changed): its covers go. */
    private fun dropScreenCovers(index: Int) {
        coverLabelsSeen.remove(index)
        coverTrackers.remove(index)?.reset()
        screenItemColours.clear()
        screenUnitColours = emptyList()
        emit(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to ScreenText.AREA,
            "items" to emptyList<Map<String, Any?>>(),
        ))
    }

    /** The phone's area is switched off (setting, game or areas changed): its covers go. */
    private fun dropPhoneCovers(index: Int) {
        coverLabelsSeen.remove(index)
        coverTrackers.remove(index)?.reset()
        phoneKinds.clear()
        phoneNotes.clear()
        phoneNoteBoxes = emptyList()
        phoneSurfaces = emptyList()
        phoneBlockColours = emptyList()
        phoneScreen = null
        phoneSpan = null
        emit(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to GtaPhone.AREA_INCOMING,
            "items" to emptyList<Map<String, Any?>>(),
        ))
    }

    /**
     * The phone's covers: each bubble in its own colour (style area 10 for the
     * other side, 11 for the player), over its English or, with "Telefonun
     * yanında", as a chat left of the phone; there a note is faded, centred text
     * (style area 12; the phone app leaves it out for TV apps before 1.0.9).
     * Over the phone a note keeps the other side's look: its English must be hidden.
     * Receivers keep them under area 10.
     */
    private fun emitPhoneCovers(items: List<CoverItem>) {
        votePhoneSides(items)
        val beside = gtaPhoneBeside
        val bubbles = items.map { item ->
            val note = beside && item.id in phoneNotes
            PhoneBubble(item.id, item.text, item.box, item.lineHeight, !note && phoneKinds[item.id]?.outgoing == true,
                item.icons, note = note)
        }
        val placed = if (gtaPhoneBeside && bubbles.isNotEmpty()) {
            // The chat stays above the subtitle line (OCR 1, a strip at the bottom).
            val subtitleTop = regions.firstOrNull()?.takeIf { isSubtitleShapedRegion(it) }?.get(1)
            val maxBottom = subtitleTop?.let { it - 0.01f } ?: GtaPhoneLayout.DEFAULT_MAX_BOTTOM
            val screen = phoneScreen
            // A phone in the left hand: the chat goes right of it.
            if (screen != null && screen.centerX < 0.5f) {
                val textRight = maxOf(screen.right, bubbles.maxOf { it.box.right })
                GtaPhoneLayout.besideRight(bubbles, textRight + PHONE_BEZEL, maxBottom)
            } else {
                val textLeft = minOf(screen?.left ?: 1f, bubbles.minOf { it.box.left })
                GtaPhoneLayout.beside(bubbles, textLeft - PHONE_BEZEL, maxBottom)
            }
        } else bubbles.map { PlacedBubble(it, it.box) }
        if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, "GTA_PHONE_COVERS beside=$gtaPhoneBeside items=${placed.size} " +
            placed.joinToString(" | ") { "#${it.bubble.id} ${if (it.bubble.note) "note" else if (it.bubble.outgoing) "out" else "in"} " +
                "top=${"%.3f".format(Locale.ROOT, it.box.top)} ${logText(it.bubble.text)}" })
        emit(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to GtaPhone.AREA_INCOMING,
            "items" to placed.map { placedBubble ->
                val bubble = placedBubble.bubble
                val box = placedBubble.box
                mapOf(
                    "id" to GtaPhone.AREA_INCOMING * COVER_ID_STRIDE + bubble.id,
                    "text" to bubble.text,
                    "left" to box.left.toDouble(),
                    "top" to box.top.toDouble(),
                    "width" to box.width.toDouble(),
                    "height" to box.height.toDouble(),
                    "lineHeight" to bubble.lineHeight.toDouble(),
                    "area" to when {
                        bubble.note -> GtaPhone.AREA_NOTE
                        bubble.outgoing -> GtaPhone.AREA_OUTGOING
                        else -> GtaPhone.AREA_INCOMING
                    },
                    "fit" to true,
                ) + (if (bubble.icons.isEmpty()) emptyMap() else mapOf("icons" to bubble.icons))
            },
        ))
    }

    /** This read's sides of the shown phone covers into [phoneKinds]; true when one of them changed sides. */
    private fun votePhoneSides(items: List<CoverItem>): Boolean {
        val surfaces = phoneSurfaces
        val notes = phoneNoteBoxes
        var changed = false
        for (item in items) {
            // A cover read as a note this time is a note; one read as a bubble is not.
            if (notes.any { overlapShare(it, item.box) >= 0.5f }) phoneNotes.add(item.id)
            else if (surfaces.any { overlapShare(it.first, item.box) >= 0.5f }) phoneNotes.remove(item.id)
            val measured = surfaces.maxByOrNull { overlapShare(it.first, item.box) }
                ?.takeIf { overlapShare(it.first, item.box) >= 0.5f }
            val before = phoneKinds[item.id]
            val kind = GtaPhoneChat.vote(before, measured?.second, measured?.third ?: false) ?: continue
            phoneKinds[item.id] = kind
            if (before != null && before.outgoing != kind.outgoing) changed = true
        }
        val ids = items.mapTo(HashSet()) { it.id }
        phoneKinds.keys.retainAll(ids)
        phoneNotes.retainAll(ids)
        return changed
    }

    /** Shared area of [a] and [b] over the smaller of the two. */
    private fun overlapShare(a: CoverBox, b: CoverBox): Float {
        val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (width <= 0f || height <= 0f) return 0f
        val smaller = minOf(a.width * a.height, b.width * b.height)
        return if (smaller <= 0f) 0f else width * height / smaller
    }

    private fun com.google.mlkit.vision.text.Text.Line.toSceneTextLine(width: Int, height: Int): SceneTextLine {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        val box = boundingBox ?: Rect(0, 0, width, height)
        val words = elements.mapNotNull { element ->
            element.boundingBox?.let { SceneTextWord(it.left / w, it.top / h, it.right / w, it.bottom / h) }
        }
        val confidences = elements.map { it.confidence }.filter { it > 0f }
            .ifEmpty { listOfNotNull(confidence.takeIf { it > 0f }) }
        return SceneTextLine(
            text = text,
            left = box.left / w,
            top = box.top / h,
            right = box.right / w,
            bottom = box.bottom / h,
            angle = angle,
            confidence = if (confidences.isEmpty()) -1f else confidences.average().toFloat(),
            words = words,
        )
    }

    private fun logText(value: String): String =
        "\"${value.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").take(1000)}\""

    private fun emitSubtitleText(
        index: Int,
        sourceText: String,
        translatedText: String,
        origin: String,
        engine: String,
        match: GameTranslationMatch? = null,
    ) {
        // Last guard for every live path (fresh, cached, comparison): a decoder's
        // "<unk>" is never shown. Game pack translations are authored text.
        val rejection = when {
            match != null -> null
            containsUnknownToken(translatedText) -> "unknown-token"
            // ", uh." -> ", ...": nothing left to read.
            translatedText.count(Char::isLetter) < 2 -> "no-letters"
            // One Latin letter read alone is a button glyph or a scrap ("A" -> "Bir", 30 Nov log).
            sourceText.count(Char::isLetter) < 2 && sourceText.none { it.isLetter() && it.code > 0x24F } -> "no-letters"
            isUntranslatedEcho(sourceText, translatedText) -> "untranslated"
            else -> null
        }
        if (rejection != null) {
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG,
                "SUBTITLE_REJECTED area=${index + 1} source=$origin reason=$rejection ocr=${logText(sourceText)}")
            // The English on screen changed, so an older live translation must
            // not stay drawn over it in the over-the-English mode.
            if (coverEnabled(index)) coverTracker(index).setLiveText(null)
            return
        }
        val baseEvent = subtitleTextEvent(index, translatedText, engine, match, ::speakerColorFor)
        val speaker = baseEvent["speaker"] as? String
        val displayText = baseEvent["text"] as String
        // Button icons cut from the frame go back into the translation. "text"
        // stays plain for receivers that cannot draw them.
        val icons = iconsFor(index, sourceText)
        val richText = if (icons.isEmpty()) null else insertButtonIcons(displayText, icons.size, targetIsTurkish())
        val event = if (richText == null) baseEvent
            else baseEvent + mapOf("richText" to richText, "icons" to icons.map { it.png }) +
                speakerColorSpans(richText, ::speakerColorFor).let { spans ->
                    if (spans.isEmpty()) emptyMap() else mapOf("richSpeakerColors" to spans) }
        // A live (non-pack) translation covers the whole English when no line is
        // in the pack. A HUD area never gets one stretched box: each of its
        // lines is translated on its own (updateCovers).
        if (coverEnabled(index)) {
            coverTracker(index).setLiveText(
                if (match == null && !hudCoverArea(index)) richText ?: displayText else null,
                sourceText,
                if (match == null) icons.map { it.png } else emptyList(),
            )
        }
        if (diagnosticsEnabled()) {
            val engineName = when (engine) {
                "none" -> "JSON"
                "opus" -> "OPUS-MT"
                "mlkit" -> "MLKit"
                "hplt" -> "HPLT"
                else -> engine
            }
            val score = match?.score?.let { "%.3f".format(Locale.ROOT, it) } ?: "-"
            Log.i(
                OCR_LOG_TAG,
                "SUBTITLE_SOURCE area=${index + 1} source=$origin engine=$engineName " +
                    "game=${match?.gameId ?: "-"} id=${match?.entryId ?: "-"} " +
                    "score=$score matchType=${match?.matchType ?: "-"} " +
                    "speaker=${speaker?.let(::logText) ?: "-"} " +
                    "ocr=${logText(sourceText)} matched=${match?.let { logText(it.source) } ?: "-"} " +
                    "output=${logText(displayText)}" + (if (icons.isEmpty()) "" else " icons=${icons.size}"),
            )
        }
        partialHolds.getOrPut(index) { PartialReadHold() }.shown(sourceText)
        emit(event)
    }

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

    private fun normalizeOcrText(value: String): String {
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
        if (sourceLanguageCode != TranslateLanguage.ENGLISH || cleaned.isEmpty()) {
            return cleaned
        }
        // In English dialogue, isolated OCR specks such as "t" and "e" are
        // not useful words. Keep the valid standalone words I and A.
        return cleaned.split(Regex("\\s+"))
            .filter { token ->
                val word = token.trim { !it.isLetterOrDigit() }.lowercase(Locale.ROOT)
                word.length != 1 || word == "i" || word == "a"
            }
            .joinToString(" ")
    }

    private fun clearPendingVariant(state: RegionState) = state.variantGate.clear()

    private fun resetState(state: RegionState) {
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

    private fun expireVisibleSubtitleIfNeeded(state: RegionState, index: Int, now: Long, resetOcrPolicies: Boolean = true) {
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
        coverTrackers[index]?.setLiveText(null)
        partialHolds[index]?.shown(null)
        emit(mapOf("type" to "subtitleCleared", "regionIndex" to index))
    }

    companion object {
        private const val OCR_LOG_TAG = "GameTranslateOCR"
        private const val MAX_ICON_READS = 6
        private const val ICON_AREA_LINES = 1.6f
        private val ICON_KEY_WORD = Regex("""[\p{L}\p{N}]{2,}""")
        private val CERTAIN_COVER_MATCHES = setOf("exact", "spacing_exact", "full_row_fuzzy", "one_word_context")
        private const val CERTAIN_COVER_SCORE = 0.985
        private const val EARLY_COVER_WORDS = 3
        private const val KNOWN_SETTLE_WORDS = 3
        private const val PACK_READ_HOLD_MILLIS = 2_000L
        /** A speaker label is its first few words ("Devil's Dozen Contact:"). */
        private const val MAX_LABEL_ELEMENTS = 4
        /** A label box larger than this is no name: it is not sampled. */
        private const val MAX_LABEL_PIXELS = 120_000
        private const val HUD_VOCABULARY_ENTRIES = 20_000
        private const val JOIN_AREA_SCORE = 0.9
        private const val RECENT_COVER_TRANSLATIONS = 24
        private const val SIMILAR_COVER_WORDS = 0.85
        private val SENTENCE_GAP = Regex("""[.!?…]["'’”)]?\s+\S""")
        private const val MAX_COPY_WIDTH = 1600
        private const val MIN_CONFIDENT_OCR_THRESHOLD = 0.35f
        private const val MODEL_RETRY_DELAY_MS = 10000L
        private const val CAPTURE_STUCK_MS = 8_000L
        // Diagnostics area number and local-queue slots of prompt-label translations.
        private const val COVER_LABEL_AREA = 99
        private const val COVER_LABEL_QUEUE = 1000
        private const val COVER_ID_STRIDE = 1_000_000
        /** Alpha byte of the game's colours sent with a screen cover. */
        private const val OPAQUE = 0xFF000000.toInt()
        private const val SCREEN_SCAN_STATS_MILLIS = 10_000L
        /** Covers of the whole screen's area stay this long after their text was last read: in a menu… */
        private const val SCREEN_MENU_MISS_MILLIS = 2_500L
        /** …and outside one (a prompt or label read about every 0.7 s). */
        private const val SCREEN_MISS_MILLIS = 1_500L
        /** The GTA 6 phone's bubbles stay this long after their last read (4 reads a second). */
        private const val PHONE_MISS_MILLIS = 1_300L
        /** Frame width / height (Remote Play is 16:9). */
        private const val FRAME_ASPECT = 16f / 9f
        /** The phone's cut-out follows where it was read this recently. */
        private const val PHONE_FOLLOW_MILLIS = 1_500L
        /** A measured screen width outside these shares of the phone's is no measure. */
        private const val SPAN_MIN_SHARE = 0.75f
        private const val SPAN_MAX_SHARE = 1.3f
        /** How much one read moves the steady screen's width. */
        private const val SPAN_WIDTH_WEIGHT = 0.3f
        /** The phone's area shrunk to this for [GtaPhone.locate]. */
        private const val PHONE_LOOK_WIDTH = 168
        private const val PHONE_LOOK_HEIGHT = 90
        /** A menu cover this many English lines tall or less may go beside its English. */
        private const val BESIDE_MAX_LINES = 1.6f
        /** A short menu label's panel: ground no less even than this (as HudEvidence's panel rule). */
        private const val MENU_PANEL_SPREAD = 60
        /** The map behind a place name: light (29 Nov log: ground 167-241)… */
        private const val MAP_GROUND = 150
        /** …and uneven (spread 17-55); a selected list row is light but even (spread 1). */
        private const val MAP_GROUND_SPREAD = 12
        /** Other areas leave out text this close around the GTA 6 phone's text. */
        private const val PHONE_SHIELD_MARGIN = 0.01f
        /** From the phone's leftmost text to its left edge (bubble padding and bezel). */
        private const val PHONE_BEZEL = 0.03f
        private const val COVER_LABEL_KEY_PREFIX = "hud-label:"
        private const val COVER_LABEL_CONTEXT = "A short label from a video game's on-screen HUD, such as a " +
            "controller button prompt or a menu option (for example SELECT, BACK, TALK). Translate it as a short UI command."
    }
}
