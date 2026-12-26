package com.abrebostudio.consolegametranslator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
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
) : OcrHost {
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
    override val cloudRetry = CloudTranslationRetryPolicy { SystemClock.elapsedRealtime() }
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
        DeepLTranslationEngine(deepLCache, client = { DeepLClient(it) }, diagnostic = { message ->
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, message)
        })
    }
    // Separate provider/model namespace prevents DeepL and Gemini cache mixing.
    private val geminiCache by lazy {
        TranslationCacheManager.get(applicationContext).repository.gemini
    }
    private val geminiTranslationEngine by lazy {
        GeminiTranslationEngine(geminiCache, client = { GeminiClient(it) }, diagnostic = { message ->
            if (diagnosticsEnabled()) Log.i(OCR_LOG_TAG, message)
        })
    }
    override fun isCloudEngine() = translationEngine in setOf("deepl", "gemini")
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
    override val latestMarianKeyByRegion: MutableMap<Int, String> = ConcurrentHashMap()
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
    @Volatile override var sourceLanguageCode = TranslateLanguage.ENGLISH
        private set
    @Volatile override var targetLanguageCode = TranslateLanguage.TURKISH
        private set
    @Volatile private var translator: Translator = createTranslator(sourceLanguageCode, targetLanguageCode)
    private var mlkitSourceLanguage = sourceLanguageCode
    private var mlkitTargetLanguage = targetLanguageCode
    @Volatile override var translationModelReady = false
        private set
    @Volatile override var translationEngine = "opus"
        private set
    @Volatile private var gameTranslationMemory: GameTranslationMemory? = null
    @Volatile private var marianTranslator: MarianOnDeviceTranslator? = null
    @Volatile private var hpltTranslator: HpltCTranslate2? = null
    @Volatile private var marianTargetLanguageCode = "tr"
    @Volatile private var translationModelDownloadInFlight = false
    private var translationModelRetryAfter = 0L
    // One engine's and one language pair's translations only (ScopedTranslationCache).
    override val translationCache: MutableMap<String, String> = ScopedTranslationCache(
        { translationCacheScope(translationEngine, sourceLanguageCode, targetLanguageCode) },
        object : LinkedHashMap<String, String>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) =
                size > if (isCloudEngine()) 1024 else 128
        },
    )
    private val compareResults = LinkedHashMap<String, MutableMap<String, String>>(64, 0.75f, true)
    private val compareInFlight = mutableSetOf<Pair<String, String>>()

    @Volatile override var regions = listOf(floatArrayOf(0.21f, 0.76f, 0.58f, 0.24f))
        private set
    // "GTA 6 telefonunu çevir": an OCR area of its own after the user's areas
    // while GTA 6 is selected and the setting is on (-1: none). See GtaPhone.
    @Volatile private var gtaPhoneWanted = false
    @Volatile override var gtaPhoneBeside = false
        private set
    @Volatile override var phoneIndex = -1
        private set
    // "Ekran yazılarını otomatik çevir": an OCR area over the whole frame after
    // the user's areas (and the phone's) while the setting is on (-1: none). See ScreenText.
    @Volatile private var screenTextWanted = false
    @Volatile override var screenTextOptions = ScreenTextOptions()
        private set
    @Volatile override var screenIndex = -1
        private set
    /** "Menülerde Türkçeyi yanına yaz": menu labels' Turkish next to the English (MenuLayout). */
    @Volatile override var screenMenuBeside = false
        private set
    /** Whether a game menu is up (pause menu, map, settings), from the whole screen's reads. */
    override val screenMenu = MenuState()
    @Volatile override var screenMenuLogged = false
    /** The game's colours of this read's screen units ([ScreenColours]), by box (frame). */
    @Volatile override var screenUnitColours: List<Pair<CoverBox, TextColours>> = emptyList()
    /** Each shown screen cover's game colours, kept while the cover stays. */
    override val screenItemColours: MutableMap<Int, TextColours> = ConcurrentHashMap()
    override val screenColourHold = ScreenColourHold()
    override val areaColours: MutableMap<Int, SteadyCoverColours> = ConcurrentHashMap()
    /** The cheap pixel look before each whole-screen OCR (ScreenScan) and the last OCR result it may reuse. */
    private val screenScan = ScreenScan()
    @Volatile private var screenLastResult: OcrText? = null
    private var screenScanLuma = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT)
    private var screenScanPixels = IntArray(ScreenScan.WIDTH * ScreenScan.HEIGHT)
    @Volatile private var screenScanStatsAt = 0L
    /** Every word's box (frame) of the last whole-screen read: what a label written beside its English must not cover. */
    @Volatile override var screenWordBoxes: List<CoverBox> = emptyList()
    /** The GTA 6 phone's reads (screen, edges, bubbles' sides): GtaPhoneReads.kt. */
    override val phone = GtaPhoneReads(ConcurrentHashMap(), ConcurrentHashMap.newKeySet())
    @Volatile private var phoneCutLogged: Float? = null
    /** Frame heights of certain subtitles this session; short lines there are not signs. */
    override val subtitleBand = SubtitleBand()
    /** "Over the English" covers per OCR area (only the first area offers the mode). */
    private val coverTrackers = ConcurrentHashMap<Int, SubtitleCoverTracker>()
    // Button icons found beside recent OCR reads, per area, keyed by the read's text.
    override val iconReads = IconReads(ConcurrentHashMap())
    // Prompt labels read in the previous frame per area, and labels being translated.
    override val coverLabelsSeen: MutableMap<Int, Set<String>> = ConcurrentHashMap()
    private val coverLabelsInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    // Per area: words of signs just rejected, block positions of the last frame,
    // and the HUD text on screen (partial reads keep it; see PartialReadHold).
    override val sceneWordMemories: MutableMap<Int, SceneWordMemory> = ConcurrentHashMap()
    override val sceneMotion: MutableMap<Int, SceneMotionTracker> = ConcurrentHashMap()
    private val partialHolds = ConcurrentHashMap<Int, PartialReadHold>()
    @Volatile private var enabled = false
    @Volatile override var sampleIntervalMillis = 100L
        private set
    @Volatile override var regionSettings = listOf(OcrRegionSettings())
        private set
    /** PowerManager thermal status; from moderate up it slows every area's OCR ([ocrThermalFloorMillis]). */
    @Volatile private var thermalStatus = 0
    /** OCR 1 (index 0) is the dialogue: it slows later and less than the other areas. */
    private fun thermalFloor(index: Int): Long = ocrThermalFloorMillis(thermalStatus, dialogue = index == 0)
    private val thermalListener: Any? = watchThermal()
    /** The other areas give way while OCR 1's reads are slow (phone's screen off). */
    private val areaRest = OcrAreaRest()
    /** Not in a menu: OCR 1 rests there itself and the areas are what the player reads. */
    private fun areasGiveWay() = areaRest.active && !screenMenuHolds(SystemClock.elapsedRealtime())
    /**
     * Whose turn is next then: an open GTA 6 phone first; during dialogue the whole screen's text (it stays put a
     * while) last. An area whose text went missing or waits for a second read comes sooner.
     */
    private fun areaWeight(index: Int, now: Long): Int = when (index) {
        screenIndex -> if (areaRest.dialogueUp(now)) 1 else 2
        phoneIndex -> if (phone.seenScreen(now) != null) 4 else 2
        else -> 2
    } * (if (coverTrackers[index]?.unsettled == true) 2 else 1)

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
     * One OCR turn. OCR 1 (index 0, the dialogue) has a turn of its own and never waits for the
     * other areas (HUD, the GTA 6 phone, the whole screen), which share the second turn. Each turn
     * copies only its own areas and has its own thread, ML Kit recognizer, schedule, in-flight flag
     * and watchdog; the decisions still run one at a time on [recognitionExecutor]. A [lowPriority]
     * turn (the other areas) runs its thread and its ML Kit work at [AREA_THREAD_PRIORITY].
     */
    private inner class OcrTurn(val name: String, val dialogue: Boolean, val handler: Handler,
        private val lowPriority: Boolean = false) {
        fun owns(index: Int) = (index == 0) == dialogue
        val schedule = OcrRegionSchedule(::owns)
        @Volatile var inFlight = false
        @Volatile var sampling = false
        var startedAt = 0L
        var lastSampleStartedAt = 0L
        /** The visual cache's pixel buffer ([ocrFrameSignature]), used only on this turn's thread. */
        var visualPixels = IntArray(0)
        /** A [lowPriority] recognizer's own ML Kit thread (OCR 1's runs on ML Kit's default threads). */
        private var recognizerThreads: ExecutorService? = null
        // Replaced by [watchdog] when an OCR task never finishes.
        @Volatile var recognizer: TextRecognizer = newRecognizer()

        fun newRecognizer(): TextRecognizer {
            if (!lowPriority) return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val threads = Executors.newSingleThreadExecutor { task ->
                Thread({ Process.setThreadPriority(AREA_THREAD_PRIORITY); task.run() }, "ocr-areas-mlkit")
            }
            recognizerThreads = threads
            return TextRecognition.getClient(TextRecognizerOptions.Builder().setExecutor(threads).build())
        }

        /** Closes [stuck] (its release runs on its own thread, which then ends). */
        private fun closeRecognizer(stuck: TextRecognizer, threads: ExecutorService?) {
            try { stuck.close() } catch (_: Exception) { }
            threads?.shutdown()
        }

        /**
         * An ML Kit task that never calls back would leave [inFlight] set and stop this turn's OCR for
         * the rest of the session. After [CAPTURE_STUCK_MS] the recognizer is replaced and sampling resumes.
         */
        val watchdog: Runnable = object : Runnable {
            override fun run() {
                if (closed || !inFlight) return
                val stuckFor = SystemClock.elapsedRealtime() - startedAt
                if (stuckFor < CAPTURE_STUCK_MS) { handler.postDelayed(this, CAPTURE_STUCK_MS - stuckFor); return }
                Log.w(OCR_LOG_TAG, "OCR_STUCK turn=$name ms=$stuckFor recognizer replaced")
                val stuck = recognizer
                val stuckThreads = recognizerThreads
                recognizer = newRecognizer()
                closeRecognizer(stuck, stuckThreads)
                visualOcrCaches.forEach { (index, cache) -> if (owns(index)) cache.clear() }
                inFlight = false
                handler.removeCallbacks(sampleRunnable)
                scheduleNext(0)
            }
        }

        val sampleRunnable: Runnable = Runnable {
            if (!sampling || closed || inFlight) return@Runnable
            lastSampleStartedAt = SystemClock.elapsedRealtime()
            capture(this, debugOnly = false, completion = null)
            if (!inFlight) scheduleNext(nextOcrSampleDelay(lastSampleStartedAt, SystemClock.elapsedRealtime(), idleInterval()))
        }

        /** The wait when nothing was read: this turn's fastest area (with its heat floor); slow without areas. */
        private fun idleInterval(): Long {
            val settings = regionSettings
            var interval = Long.MAX_VALUE
            for (index in settings.indices) if (owns(index))
                interval = minOf(interval, maxOf(settings[index].sampleIntervalMillis, thermalFloor(index)))
            return if (interval == Long.MAX_VALUE) IDLE_TURN_MILLIS else interval
        }

        fun scheduleNext(delayMillis: Long) {
            if (sampling && !closed) handler.postDelayed(sampleRunnable, delayMillis)
        }

        fun start() {
            if (closed || sampling) return
            sampling = true
            scheduleNext(0)
        }

        fun stop() {
            sampling = false
            handler.removeCallbacks(sampleRunnable)
        }

        fun finishCapture() {
            handler.post {
                inFlight = false
                handler.removeCallbacks(watchdog)
                handler.removeCallbacks(sampleRunnable)
                val now = SystemClock.elapsedRealtime()
                val rest = if (!dialogue && areasGiveWay()) areaRest.restAfter(now - startedAt, now) else 0L
                scheduleNext(maxOf(rest, schedule.nextDelay(now, regionSettings, ::thermalFloor)))
            }
        }

        fun close() {
            handler.removeCallbacksAndMessages(null)
            closeRecognizer(recognizer, recognizerThreads)
        }
    }

    /**
     * OCR 1's turn runs on [thread]; the other areas' turn on a low-priority thread of its own,
     * so a slow area (the whole screen) never holds OCR 1 back, not even for the CPU.
     */
    private val dialogueTurn = OcrTurn("ocr1", dialogue = true, handler)
    private val areaThread = HandlerThread("ocr-areas", AREA_THREAD_PRIORITY).apply { start() }
    private val areaTurn = OcrTurn("areas", dialogue = false, Handler(areaThread.looper), lowPriority = true)
    private fun turnFor(index: Int) = if (index == 0) dialogueTurn else areaTurn

    override val regionStates = mutableListOf<RegionState>()
    override fun cloudCachedTranslation(key: String) = cloudCache().getIfLoaded(sourceLanguageCode, targetLanguageCode, key)
    override fun dropPendingCloudRequest(index: Int) { pendingDeepL.remove(index) }
    override fun existingPartialHold(index: Int) = partialHolds[index]
    override fun existingCoverTracker(index: Int) = coverTrackers[index]
    // Detailed OCR/translation diagnostics are debug-only. A device log property
    // must never enable subtitle text logging in a release build.
    private val lastLoggedOcrByRegion = mutableListOf<String>()
    private val lastLoggedLookupByRegion = mutableMapOf<Int, String>()
    private data class PerformanceWindow(var start: Long, var reads: Int = 0, var hits: Int = 0,
        var copyMs: Long = 0, var ocrMs: Long = 0, var lookupMs: Long = 0, var reused: Int = 0, var intervals: Int = 0, var elapsedMs: Long = 0)
    private val performanceWindows = mutableMapOf<Int, PerformanceWindow>()
    private val lastPerformanceReadAt = mutableMapOf<Int, Long>()
    private val visualOcrCaches = ConcurrentHashMap<Int, OcrChangeGate<OcrText>>()
    @Volatile private var closed = false

    fun setGameTranslationMemory(memory: GameTranslationMemory?) {
        gameTranslationMemory = memory
        lastPackReads.clear()
        speakerColours.speakerColors.clear()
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
    override val screenMenuBackdrop get() = screenScan.menuBackdrop
    override val screenMapPanel get() = screenScan.mapPanel
    override fun screenMenuHolds(now: Long) = screenIndex >= 0 && screenTextOptions.menu && screenMenu.active(now)
    override val screenMenuHoldsAt: (Long) -> Boolean = { now -> screenMenuHolds(now) }
    override val hasGameCheck: () -> Boolean = { selectedGame || gameTranslationMemory != null }
    /** The shared decision code's debug log (OcrSceneBlocks.kt): the same guard and tag as [diagnosticsEnabled]. */
    override val ocrLog = object : OcrLog {
        override val enabled: Boolean get() = diagnosticsEnabled()
        override fun info(message: String) { Log.i(OCR_LOG_TAG, message) }
        override fun debug(message: String) { Log.d(OCR_LOG_TAG, message) }
    }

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
            .ifEmpty { listOf(floatArrayOf(0.21f, 0.76f, 0.58f, 0.24f)) }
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
    override fun ensureTranslationModel() {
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
        val index = regionIndex.coerceIn(0, regions.lastIndex)
        val turn = turnFor(index)
        turn.handler.post { capture(turn, debugOnly = true, completion = completion, compareVariants = true, debugRegionIndex = index) }
    }

    fun close() {
        closed = true
        deepLRevision.incrementAndGet()
        pendingDeepL.clear()
        localTranslationQueue.clear()
        deepLExecutor.shutdownNow()
        visualOcrCaches.clear()
        dialogueTurn.sampling = false
        areaTurn.sampling = false
        dialogueTurn.close()
        areaTurn.close()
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
        try { translator.close() } catch (_: Exception) { }
        thread.quitSafely()
        areaThread.quitSafely()
    }

    private fun startSampling() {
        dialogueTurn.start()
        areaTurn.start()
    }

    private fun stopSampling() {
        dialogueTurn.stop()
        areaTurn.stop()
    }

    private fun capture(
        turn: OcrTurn,
        debugOnly: Boolean,
        completion: ((String, Map<String, Any?>?) -> Unit)?,
        compareVariants: Boolean = false,
        debugRegionIndex: Int = 0,
    ) {
        if (closed || (!debugOnly && (!enabled || !TranslationAccessController.get(applicationContext).hasAccess()))) {
            completion?.invoke("OCR kapalı", null)
            return
        }
        if (turn.inFlight) {
            completion?.invoke("Önceki OCR karesi hâlâ işleniyor", null)
            return
        }
        val copyStartedAt = SystemClock.elapsedRealtime()
        val allRegions = regions
        val settingsSnapshot = regionSettings
        val indices = if (debugOnly) listOf(debugRegionIndex.coerceIn(0, allRegions.lastIndex))
            else turn.schedule.dueIndices(copyStartedAt, settingsSnapshot, ::thermalFloor).filter { it < allRegions.size }
                .let { if (!turn.dialogue && areasGiveWay()) turn.schedule.longestWaiting(it, copyStartedAt) { area -> areaWeight(area, copyStartedAt) } else it }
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
        turn.inFlight = true
        turn.startedAt = SystemClock.elapsedRealtime()
        turn.handler.removeCallbacks(turn.watchdog)
        turn.handler.postDelayed(turn.watchdog, CAPTURE_STUCK_MS)
        try {
            if (!debugOnly) turn.schedule.sampled(indices, copyStartedAt)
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
                compareOcrVariants(turn, raw, copyMillis, cropMillis, completion)
            } else {
                if (debugOnly) {
                    val preprocessingStartedAt = SystemClock.elapsedRealtime()
                    val preprocessingMode = settingsSnapshot.getOrNull(indices.first())?.preprocessingMode ?: 0
                    val processed = preprocessCrop(croppedBitmaps.first(), preprocessingMode)
                    if (processed !== croppedBitmaps.first()) croppedBitmaps.first().recycle()
                    val preprocessMillis = SystemClock.elapsedRealtime() - preprocessingStartedAt
                    recognize(
                        turn, processed, indices.first(), copyMillis, cropMillis, preprocessMillis, true, completion,
                        preprocessingMode = preprocessingMode,
                    )
                    croppedBitmaps.drop(1).forEach { it.recycle() }
                } else recognizeRegions(turn, croppedBitmaps, indices, settingsSnapshot, copyMillis, cropMillis)
            }
        } catch (error: Exception) {
            if (!backgroundFrame.isRecycled) backgroundFrame.recycle()
            turn.inFlight = false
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
        val output = ocrPreprocessPixels(input, width, height, mode)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    /** Compare all preprocessing variants on one copied game frame and one selected crop. */
    private fun compareOcrVariants(
        turn: OcrTurn,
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
            recognize(turn, bitmap, 0, copyMs, cropMs, preprocessMs, true, { text, timings ->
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
        turn: OcrTurn,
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
        reuseResult: OcrText? = null,
        onFreshResult: ((OcrText) -> Unit)? = null,
        // Only this share of [bitmap] is read; the rest keeps [partOf]'s lines ([ScreenPart]).
        part: FloatArray? = null,
        partOf: OcrText? = null,
    ) {
        val ocrStartedAt = SystemClock.elapsedRealtime()
        val frameRevision = deepLRevision.get()
        val recoveryEpoch = recoveryRevision.get()
        val owned = linkedSetOf(bitmap).apply { recoveryRaw?.let { add(it) } }
        // The shared decision code's view of [bitmap] (3d-2 piece 5): one object per read, no copy.
        val pixels = BitmapOcrPixels(bitmap)
        var totalPreprocessMillis = preprocessMillis
        var attempts = 0
        val visualKey = if (!debugOnly && cropRegion == null && reuseResult == null) {
            val count = bitmap.width * bitmap.height
            if (turn.visualPixels.size < count) turn.visualPixels = IntArray(count)
            bitmap.getPixels(turn.visualPixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            ocrFrameSignature(bitmap.width, bitmap.height, turn.visualPixels)
        } else null
        val visualCache = if (!debugOnly) visualOcrCaches.getOrPut(regionIndex) {
            // OCR 1 is the dialogue: never read less often just because it was empty a while.
            OcrChangeGate(idleReadMillis = if (regionIndex == 0) 0L else 200L)
        } else null
        fun evaluate(result: OcrText) = evaluateRead(result, pixels, regionIndex, cropRegion, debugOnly, ocrStartedAt,
            preprocessingMode, dialogueFilter)
        fun release() { owned.forEach { if (!it.isRecycled) it.recycle() } }
        // An area down to the frame's bottom edge (GTA V's objective line on the last rows) is read with a few rows
        // added below it: letters touching the edge were misread ("Beverlv's motorcvcle"). Boxes stay [bitmap]'s.
        val padBelow = ocrPadsBelow(regionIndex, screenIndex, phoneIndex, regions.getOrNull(regionIndex))
        fun ocrInput(source: Bitmap): InputImage =
            InputImage.fromBitmap(if (!padBelow) source
                else runCatching { paddedBelow(source) }.getOrNull()?.also { owned.add(it) } ?: source, 0)
        fun currentFrameContext() = !closed && enabled &&
            recoveryRevision.get() == recoveryEpoch && deepLRevision.get() == frameRevision
        fun currentRecoveryAllowed(value: EvaluatedRead) = currentFrameContext() && canPrepareUnmatchedOcr(
            selectedGame || gameTranslationMemory != null,
            value.memory != null && value.memory === matchingGameMemory(),
            value.selected.memoryMatch != null,
        )
        fun finish(value: EvaluatedRead, chosenMode: Int, visualReuse: Boolean) {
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
                    try { if (drawsCoversOnly(regionIndex)) null else current.memory?.find(text) }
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
                if (releaseCaptureWhenDebugDone) turn.finishCapture()
                completion?.invoke(text.ifEmpty { "Seçili alanda metin bulunamadı" }, details)
                return
            }
            if (regionIndex != 0) coverTrackers[regionIndex]?.sparseReads = areasGiveWay()
            if (!closed && enabled && deepLRevision.get() == frameRevision)
                deliverRead(regionIndex, current, selected, reused = visualReuse)
            completion?.invoke(text, details)
        }
        fun recognized(result: OcrText, visualReuse: Boolean) {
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
                val task = try { turn.recognizer.process(ocrInput(alternative)) }
                    catch (_: Exception) { next(index + 1); return }
                task
                    .addOnSuccessListener(recognitionExecutor) {
                        val evaluated = evaluate(it.toOcrText())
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
        val partAt = if (part == null || partOf == null) null else ScreenPart.pixels(part, bitmap.width, bitmap.height)
        val partBitmap = partAt?.let { (left, top, width, height) ->
            runCatching { Bitmap.createBitmap(bitmap, left, top, width, height) }.getOrNull() }
        if (partBitmap != null && partBitmap !== bitmap) owned.add(partBitmap)
        turn.recognizer.process(if (partBitmap == null) ocrInput(bitmap) else InputImage.fromBitmap(partBitmap, 0))
            .addOnSuccessListener(recognitionExecutor) {
                val text = it.toOcrText()
                if (regionIndex == 0 && !debugOnly) SystemClock.elapsedRealtime().let { now -> areaRest.dialogueRead(now - ocrStartedAt, now, text.text.isNotBlank()) }
                recognized(if (partBitmap == null) text else ScreenPart.merged(partOf!!, text, partAt), false)
            }
            .addOnFailureListener(recognitionExecutor) { error ->
                release()
                if (debugOnly) {
                    if (releaseCaptureWhenDebugDone) turn.finishCapture()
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

    private fun recognizeRegions(turn: OcrTurn, bitmaps: List<Bitmap>, indices: List<Int>, settings: List<OcrRegionSettings>,
        copyMs: Long, cropMs: Long) {
        if (bitmaps.isEmpty() || closed) { turn.finishCapture(); return }
        val remaining = AtomicInteger(bitmaps.size)
        val recoveryRegion = ocrRecovery.region(indices, selectedGame || gameTranslationMemory != null,
            gameLookupReady = matchingGameMemory() != null)
        bitmaps.forEachIndexed { offset, crop ->
            val index = indices[offset]
            // The GTA 6 phone's area cuts out where the phone is (either hand).
            if (index >= 0 && index == phoneIndex) {
                readPhone(turn, crop, index, copyMs, cropMs) { if (remaining.decrementAndGet() == 0) turn.finishCapture() }
                return@forEachIndexed
            }
            // The whole screen's area looks at the pixels first (ScreenScan).
            if (index >= 0 && index == screenIndex) {
                readScreen(turn, crop, index, copyMs, cropMs) { if (remaining.decrementAndGet() == 0) turn.finishCapture() }
                return@forEachIndexed
            }
            if (restsInMenu(index, SystemClock.elapsedRealtime())) {
                recognize(turn, crop, index, copyMs, cropMs, 0L, false,
                    completion = { _, _ -> if (remaining.decrementAndGet() == 0) turn.finishCapture() },
                    reuseResult = OcrText.EMPTY)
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
                turn, bitmap, index, copyMs, cropMs, preprocessMs, false,
                completion = { _, _ ->
                    if (remaining.decrementAndGet() == 0) turn.finishCapture()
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
    private fun readScreen(turn: OcrTurn, crop: Bitmap, index: Int, copyMs: Long, cropMs: Long, done: () -> Unit) {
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
                turn, cropShare(crop, plan.region), index, copyMs, cropMs, 0L, false,
                completion = { _, _ -> done() },
                cropRegion = plan.region, reuseResult = last,
            )
            is ScreenScan.Plan.Read -> {
                val read = plan
                val readWidth = (crop.width * read.region[2]).toInt()
                val readHeight = (crop.height * read.region[3]).toInt()
                recognize(
                    turn, cropShare(crop, read.region), index, copyMs, cropMs, 0L, false,
                    completion = { _, _ -> done() },
                    cropRegion = read.region,
                    onFreshResult = { result ->
                        screenLastResult = result
                        if (look != null) screenScan.ocrDone(look, read, now, ScreenPart.blocksOf(result, readWidth, readHeight))
                    },
                    part = if (last == null) null else read.part,
                    partOf = last,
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
    private fun readPhone(turn: OcrTurn, crop: Bitmap, index: Int, copyMs: Long, cropMs: Long, done: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        val capture = regions.getOrNull(index) ?: GtaPhone.CAPTURE
        // A menu is up: its read would be dropped, and it holds up the screen's own on the same recognizer.
        if (restsInMenu(index, now)) {
            recognize(turn, crop, index, copyMs, cropMs, 0L, false, completion = { _, _ -> done() },
                cropRegion = capture, reuseResult = OcrText.EMPTY)
            return
        }
        // The steady screen's edges, else the text read last: a read of only the right-hand
        // bubbles must not cut the next one through the left-hand ones ("ate. Hold back…", 30 Nov log).
        val seen = phone.seenScreen(now)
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
        val region = phoneCutRegion(seen, found, capture)
        if (diagnosticsEnabled() && (phoneCutLogged == null || kotlin.math.abs(phoneCutLogged!! - region[0]) > 0.05f)) {
            phoneCutLogged = region[0]
            Log.i(OCR_LOG_TAG, "GTA_PHONE_CUT area=${index + 1} by=${if (seen != null) "phone" else if (found != null) "pixels" else "right_hand"} " +
                "left=${"%.2f".format(Locale.ROOT, region[0])} width=${"%.2f".format(Locale.ROOT, region[2])}")
        }
        // The cut-out as a share of the copied area.
        val relative = phoneCutShare(region, capture)
        recognize(
            turn, cropShare(crop, relative), index, copyMs, cropMs, 0L, false,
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
                "partRead=${screenScan.parts} avgPartShare=${"%.2f".format(Locale.ROOT, if (screenScan.parts == 0) 0.0 else screenScan.partShare / screenScan.parts)} " +
                "croppedToText=${screenScan.cropped} avgCropShare=${"%.2f".format(Locale.ROOT, share)} wholeFrame=${screenScan.full}")
        }
        screenScan.resetStats()
        screenScanStatsAt = now
    }

    override fun translateWithDeepL(index: Int, state: RegionState, key: String, text: String) {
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
            val translated = result.text
            if (!translated.isNullOrBlank()) {
                state.visibleSince = SystemClock.elapsedRealtime()
                state.fallbackVisibleKey = key
                emitSubtitleText(index, text, translated, if (result.fromCache) "live_cache" else "live_translation", result.engine)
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

    override fun translate(index: Int, state: RegionState, key: String, sourceText: String) {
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

    override fun translateWithMarian(index: Int, state: RegionState, key: String, sourceText: String) {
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

    override fun translateWithHplt(index: Int, state: RegionState, key: String, sourceText: String) {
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

    override fun matchingGameMemory(): GameTranslationMemory? = gameTranslationMemory?.takeIf {
        it.sourceLanguage == sourceLanguageCode && it.targetLanguage == targetLanguageCode
    }

    override fun liveTranslationSupported(): Boolean = when (translationEngine) {
        "opus" -> sourceLanguageCode == "en" && targetLanguageCode == marianTargetLanguageCode && targetLanguageCode in OfflineMarianCatalog.targetCodes
        "hplt" -> sourceLanguageCode == "en" && targetLanguageCode == "tr"
        "deepl", "gemini" -> deepLApiKey.isNotBlank()
        else -> sourceLanguageCode in TranslateLanguage.getAllLanguages() && targetLanguageCode in TranslateLanguage.getAllLanguages()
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
                } ?: "") + " thermal=$thermalStatus areasGiveWay=${areaRest.active}")
            performanceWindows[index] = PerformanceWindow(now)
        }
    }

    /** Every OCR area can draw its translations over the English it read (its own switch). */
    override fun coverEnabled(index: Int) = regionSettings.getOrNull(index)?.coverEnglish == true

    override fun coverTracker(index: Int) = coverTrackers.getOrPut(index) { SubtitleCoverTracker() }
    override fun elapsedRealtime() = SystemClock.elapsedRealtime()
    override fun showsPackLine(index: Int) = regionStates.getOrNull(index)?.memoryMatchedKey != null
    override fun coverColoursOutdated(index: Int) = coverColorVersions[index] != speakerColours.speakerColors.version
    override fun partialHold(index: Int) = partialHolds.getOrPut(index) { PartialReadHold() }
    override fun sendEvent(event: Map<String, Any?>) = emit(event)

    /** Areas dubbing reads aloud: subtitle strips, when [dubbing]'s pack speaks the target language. */
    fun isDubbingArea(index: Int, dubbing: DubbingDirector) =
        dubbing.speaksLanguage(targetLanguageCode) && !hudCoverArea(index)

    /** An OCR area that is not a subtitle strip (HUD prompts, a phone, a mission box). */
    // The phone's copied area is wide and centred now (either hand) but is no subtitle strip.
    override fun hudCoverArea(index: Int) = (index >= 0 && (index == screenIndex || index == phoneIndex)) ||
        regions.getOrNull(index)?.let { !isSubtitleShapedRegion(it) } == true

    /** A crop-pixel rectangle mapped into the whole frame; [region] is [left, top, width, height]. */
    /** [coverLine] with the boxes of its kept words, for splitting button-prompt rows. */
    override fun targetIsTurkish() = targetLanguageCode.startsWith(TranslateLanguage.TURKISH)

    /**
     * A prompt label's live translation from the caches, or null. When [request]
     * is set and nothing is cached yet, asks the selected engine once; the result
     * lands in the cache and is drawn on a following frame.
     */
    override fun coverLabelTranslation(key: String, text: String, request: Boolean, hudContext: Boolean): String? {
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
    override val hudSettle: MutableMap<Int, HudSettleTracker> = ConcurrentHashMap()

    /** The last read per area that the pack had, for rereads that only OCR spoiled ([PackRead]). */
    override val lastPackReads: MutableMap<Int, PackRead> = ConcurrentHashMap()
    /** Speaker names' colours as the game paints them, and the user's options (OcrSubtitleEvent.kt). */
    override val speakerColours = SpeakerColours()

    /** "Konuşmacı adını göster". */
    fun setSpeakerNamesShown(shown: Boolean) { speakerColours.namesShown = shown }

    /**
     * [enabled] off: no frame is sampled and no name is coloured. [fixedColor]
     * (RGB) colours the names the game writes without a colour; null leaves them.
     */
    fun setSpeakerColorOptions(enabled: Boolean, fixedColor: Int?) = speakerColours.setSpeakerColorOptions(enabled, fixedColor)

    /** Per HUD area: the block texts whose panel measurement was logged last. */
    override val hudPanelLogged: MutableMap<Int, MutableSet<String>> = ConcurrentHashMap()

    private fun resetCovers(only: (Int) -> Boolean = { true }) {
        coverTrackers.keys.filter(only).forEach { index ->
            coverLabelsSeen.remove(index)
            coverTrackers.remove(index)?.reset()?.let { emitCovers(index, it) }
        }
    }

    /** Per area: the speaker colours its covers were last sent with. */
    override val coverColorVersions: MutableMap<Int, Int> = ConcurrentHashMap()
    override fun removeCoverTracker(index: Int): SubtitleCoverTracker? = coverTrackers.remove(index)

    /** A menu is read faster; the whole screen's area takes the menu's settings while one is up. */
    override fun applyScreenMenuSettings(regionIndex: Int, active: Boolean) {
        val current = regionSettings
        if (regionIndex in current.indices) {
            regionSettings = current.toMutableList().also {
                it[regionIndex] = if (active) ScreenText.MENU_SETTINGS else ScreenText.SETTINGS
            }
            sampleIntervalMillis = regionSettings.minOf { it.sampleIntervalMillis }
        }
    }

    /** See [ownedByOtherArea]: the owners are the user's HUD areas (not OCR 1, not the phone's own area). */
    /** The whole screen's area is switched off (setting or areas changed): its covers go. */
    private fun dropScreenCovers(index: Int) {
        coverLabelsSeen.remove(index)
        coverTrackers.remove(index)?.reset()
        screenItemColours.clear()
        screenColourHold.clear()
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
        phone.phoneKinds.clear()
        phone.phoneNotes.clear()
        phone.phoneNoteBoxes = emptyList()
        phone.phoneSurfaces = emptyList()
        phone.phoneBlockColours = emptyList()
        phone.phoneGrounds = emptyList()
        phone.colours.clear()
        phone.phoneScreen = null
        phone.phoneSpan = null
        emit(mapOf(
            "type" to "subtitleCovers",
            "regionIndex" to GtaPhone.AREA_INCOMING,
            "items" to emptyList<Map<String, Any?>>(),
        ))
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

    companion object {
        private const val OCR_LOG_TAG = "GameTranslateOCR"
        private const val RECENT_COVER_TRANSLATIONS = 24
        private const val SIMILAR_COVER_WORDS = 0.85
        private const val MAX_COPY_WIDTH = 1600
        private const val MODEL_RETRY_DELAY_MS = 10000L
        private const val CAPTURE_STUCK_MS = 8_000L
        /** A turn without areas (only OCR 1 is on: the other areas' turn) looks again this often. */
        private const val IDLE_TURN_MILLIS = 500L
        /**
         * The other areas' threads: just under [Process.THREAD_PRIORITY_BACKGROUND] (nice 9), a small CPU
         * share next to OCR 1 (nice 0). From BACKGROUND on, Android also moves the thread into the
         * background group (the slow cores on many TV boxes); these areas must still read about once a second.
         */
        private const val AREA_THREAD_PRIORITY = Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE
        // Diagnostics area number and local-queue slots of prompt-label translations.
        private const val COVER_LABEL_AREA = 99
        private const val COVER_LABEL_QUEUE = 1000
        private const val SCREEN_SCAN_STATS_MILLIS = 10_000L
        /** The phone's area shrunk to this for [GtaPhone.locate]. */
        private const val PHONE_LOOK_WIDTH = 168
        private const val PHONE_LOOK_HEIGHT = 90
        private const val COVER_LABEL_CONTEXT = "A short label from a video game's on-screen HUD, such as a " +
            "controller button prompt or a menu option (for example SELECT, BACK, TALK). Translate it as a short UI command."
    }
}
