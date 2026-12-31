package com.abrebostudio.consolegametranslator

import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.os.PowerManager
import android.provider.Settings
import android.net.Uri
import java.lang.ref.WeakReference
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.Surface
import android.net.wifi.WifiManager
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.Locale
import java.util.UUID
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformViewFactory
import com.abrebostudio.consolegametranslator.xbox.XboxRemotePlay
import com.metallic.chiaki.lib.ChiakiLog
import com.metallic.chiaki.lib.Codec
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.lib.ConnectVideoProfile
import com.metallic.chiaki.lib.DiscoveryService
import com.metallic.chiaki.lib.DiscoveryServiceOptions
import com.metallic.chiaki.lib.Event
import com.metallic.chiaki.lib.ConnectedEvent
import com.metallic.chiaki.lib.LoginPinRequestEvent
import com.metallic.chiaki.lib.QuitEvent
import com.metallic.chiaki.lib.RumbleEvent
import com.metallic.chiaki.lib.CreateError
import com.metallic.chiaki.lib.Regist
import com.metallic.chiaki.lib.RegistEvent
import com.metallic.chiaki.lib.RegistEventCanceled
import com.metallic.chiaki.lib.RegistEventFailed
import com.metallic.chiaki.lib.RegistEventSuccess
import com.metallic.chiaki.lib.RegistInfo
import com.metallic.chiaki.lib.Target
import com.metallic.chiaki.lib.Session
import com.metallic.chiaki.lib.VideoFPSPreset
import com.metallic.chiaki.lib.VideoResolutionPreset

internal class RemotePlayController private constructor(context: Context) : ContextWrapper(context.applicationContext) {
    companion object {
        @Volatile private var instance: RemotePlayController? = null

        fun get(context: Context): RemotePlayController =
            instance ?: synchronized(this) {
                instance ?: RemotePlayController(context).also { instance = it }
            }

        /** [byItself]: stopped from its notification or for want of a session, not by the app's screens. */
        fun onServiceStopped(byItself: Boolean) {
            instance?.screenDimmer?.wake()
            instance?.stopSession(fromService = byItself)
        }

        /** A session runs, or one is being started or stopped. */
        fun hasSession(): Boolean = instance?.run {
            activeSession != null || sessionStartPending || sessionStopPending || xbox.running
        } == true
        private const val CHANNEL = "com.abrebostudio.consolegametranslator/ps5_registration"
        private const val EVENTS = "com.abrebostudio.consolegametranslator/ps5_events"
        private const val VIDEO_VIEW = "com.abrebostudio.consolegametranslator/chiaki_video"
        private const val NOTIFICATION_PERMISSION_REQUEST = 812
        private val REPORTED_EVENTS = setOf("connecting", "connected", "disconnected", "stopped", "error", "xboxProblem",
            "videoRecoveryUnavailable", "loginPinRequired", "accessDenied")
        /** Longer than the TV message (trialNoticeOnTv in ps5_stream_screen.dart). */
        private const val TRIAL_ENDED_MESSAGE_MS = 12_000L
        const val ACTION_STOP_TRANSLATION = "com.abrebostudio.consolegametranslator.NOTIFICATION_STOP_TRANSLATION"
        const val ACTION_OPEN_HOME_FROM_TRANSLATION_NOTIFICATION =
            "com.abrebostudio.consolegametranslator.OPEN_HOME_FROM_TRANSLATION_NOTIFICATION"
    }

    private val worker = Executors.newSingleThreadExecutor()
    /** Updates the Android TV app over the TV's network debugging port. */
    private val tvAppInstaller by lazy { TvAppInstaller(this) }
    /** "Samsung TV'ye telefondan kur (Beta)". */
    private val samsungTvAppInstaller by lazy { SamsungTvAppInstaller(this) { activityReference.get() } }
    /** "LG TV uygulaması (Beta)": installs our webOS app and opens it with the pairing code. */
    private val lgTvAppInstaller by lazy { LgTvAppInstaller(this) }
    private val gameMemoryWorker = Executors.newSingleThreadExecutor()
    private val gameMemoryIndexWriter = Executors.newSingleThreadExecutor()
    private val psnAuthWorker = Executors.newSingleThreadExecutor()
    private var psnTurnstileDialog: PsnTurnstileDialog? = null
    private var psnSignInDialog: PsnSignInDialog? = null
    private var psnExchangeInFlight = false
    private val opusModelWorker = Executors.newSingleThreadExecutor()
    private val hpltStatusWorker = Executors.newSingleThreadExecutor()
    private val deepLWorker = Executors.newSingleThreadExecutor()
    private val deepLCredentials by lazy { DeepLCredentialStore(applicationContext) }
    private val geminiCredentials by lazy { GeminiCredentialStore(applicationContext) }
    private val subtitleSettingsPrefs by lazy {
        getSharedPreferences("subtitle_presentation_settings", MODE_PRIVATE).also {
            FreshInstall.applyDefaults(this, it)
        }
    }
    private val personalizationPrefs by lazy {
        getSharedPreferences("personalization_settings", MODE_PRIVATE)
    }
    private lateinit var consoleStore: RegisteredConsoleStore
    private var activeRegistration: Regist? = null
    private var pendingRegistrationResult: MethodChannel.Result? = null
    private var pendingTranslationNotificationResult: MethodChannel.Result? = null
    @Volatile private var activeSession: Session? = null
    /** Xbox (Beta) lives in its own package; only its start, stop and picture meet this class. */
    private val xbox by lazy { XboxRemotePlay(applicationContext) }
    @Volatile private var sessionStartPending = false
    @Volatile private var sessionCancellationRequested = false
    @Volatile private var sessionStopPending = false
    @Volatile private var sessionConnected = false
    private var activeDiscovery: DiscoveryService? = null
    private var eventSink: EventChannel.EventSink? = null
    /** For telling Dart how far a game pack is prepared ("gameMemoryProgress"). */
    private var ps5Channel: MethodChannel? = null
    @Volatile private var selectedGameMemory: GameTranslationMemory? = null
    private var selectedGameMemoryKey: GameTranslationMemoryKey? = null
    private val gameMemoryCache = GameTranslationMemoryCache()
    private val gameMemoryIndexStore by lazy {
        // Every install/update gets fresh indexes, so parser changes never meet old files.
        val installed = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        GameTranslationMemoryIndexStore(File(cacheDir, "game_memory_index"), "${BuildConfig.VERSION_CODE}-$installed")
            .also { store -> gameMemoryIndexWriter.execute { store.deleteStale() } }
    }
    @Volatile private var gameMemoryLoadGeneration = 0
    @Volatile private var latestSurface: Surface? = null
    @Volatile private var latestSurfaceOwner: Int? = null
    @Volatile private var decoderSurface: Surface? = null
    private var activityVisible = false
    private val videoOutputLock = Any()
    @Volatile private var videoFrames: BackgroundVideoFrameReader? = null
    private val backgroundVideoFrames: BackgroundVideoFrameReader
        get() = synchronized(videoOutputLock) {
            videoFrames ?: BackgroundVideoFrameReader().also { videoFrames = it }
        }

    private fun releaseVideoOutput() {
        val output = synchronized(videoOutputLock) {
            videoFrames.also { videoFrames = null }
        }
        runCatching { output?.close() }
            .onFailure { Log.w("GameTranslateRemotePlay", "Could not release video output", it) }
    }
    private val surfaceLock = Any()
    private val subtitleOcrDelegate = lazy {
        SubtitleOcrController(applicationContext, { videoFrames?.captureLatestBitmap() }, ::emit,
            croppedFrameProvider = { regions -> videoFrames?.captureLatestCrop(regions) }).also {
            it.setGameTranslationMemory(selectedGameMemory)
        }
    }
    private val subtitleOcr by subtitleOcrDelegate
    /**
     * Dublaj (yalnız debug, [TURKISH_VOICE_AVAILABLE]): çeviriyi başlatırken seçilen mod ve oyunun şifreli ses
     * paketi (SecureVoiceStore). Satır başına karar altyazı gönderilmeden verilir. Ana iş parçacığında.
     */
    private val dubbing = DubbingDirector { android.os.SystemClock.elapsedRealtime() }
    private val voicePlayer = VoicePackPlayer().also {
        // Her oyunun öğrenilen konuşma hızı (DubbingPace), sonraki oturum oradan başlar.
        it.rates = getSharedPreferences("dubbing_pace", MODE_PRIVATE)
    }
    /** Dart'ın etkinleştirdiği paket; açılana kadar satırlar sessiz ve görünür. */
    private var voicePackId: String? = null
    /** Dart'ın şu an kullandığı mod (setVoicePack): kullanıcının seçimi ya da indirilmiş paketin varsayılanı. */
    @Volatile private var dubbingModeFromDart: DubbingMode? = null
    private var normalizedOcrRegions = listOf(floatArrayOf(0.21f, 0.76f, 0.58f, 0.24f))
    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationHost: String = ""
    @Volatile private var videoPlatformView: ChiakiVideoPlatformView? = null

    private var activityReference = WeakReference<MainActivity>(null)
    private val cacheDocuments by lazy { TranslationCacheDocuments(applicationContext,
        { activityReference.get() }, { translationAccess.isTranslationRequested },
        { if (subtitleOcrDelegate.isInitialized()) subtitleOcr.awaitCloudWorkBeforeCacheChange() },
        { if (subtitleOcrDelegate.isInitialized()) subtitleOcr.onManagedCacheChanged() }) }

    fun onCacheDocumentResult(requestCode: Int, resultCode: Int, data: Intent?) {
        cacheDocuments.onActivityResult(requestCode, resultCode, data)
    }
    private var backgroundPowerDialog: AlertDialog? = null
    private val screenDimmer = ScreenDimmer()
    private val mainHandler = Handler(Looper.getMainLooper())
    /** Not when a plan was bought and translation started again meanwhile. */
    private val stopAfterTrial = Runnable { if (!translationAccess.isTranslationRequested) stopSession() }
    private val translationAccess by lazy { TranslationAccessController.get(applicationContext) }
    private var engineConfigured = false
    val flutterEngine by lazy { FlutterEngine(applicationContext) }

    fun attach(activity: MainActivity) {
        activityReference = WeakReference(activity)
    }

    private fun runOnUiThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        if (engineConfigured) return
        engineConfigured = true
        UsageStatistics.configure(applicationContext, flutterEngine.dartExecutor.binaryMessenger)
        translationAccess.configure(flutterEngine.dartExecutor.binaryMessenger)
        xbox.configure(flutterEngine.dartExecutor.binaryMessenger)
        NewGameNotices.configure(applicationContext, flutterEngine.dartExecutor.binaryMessenger) { activityReference.get() }
        ProblemReports { if (xbox.selected) "xbox" else "ps5" }
            .configure(flutterEngine.dartExecutor.binaryMessenger)
        VoiceSamplePlayer(applicationContext).configure(flutterEngine.dartExecutor.binaryMessenger)
        translationAccess.onChanged = {
            configureSubtitleOcr()
            TranslationForegroundService.refreshAccessNotification()
            if (!translationAccess.hasAccess()) emit(mapOf("type" to "subtitleCleared"))
            emit(mapOf("type" to "accessChanged"))
        }
        translationAccess.onDenied = {
            emit(mapOf("type" to "accessDenied"))
            stopSession()
        }
        translationAccess.onTrialEnding = { minutes ->
            TrialNotifications.showEnding(this, minutes)
            emit(mapOf("type" to "trialEnding", "minutes" to minutes))
        }
        translationAccess.onTrialEnded = {
            TrialNotifications.showEnded(this)
            emit(mapOf("type" to "accessDenied", "reason" to "trial_ended"))
            // Translation is already off. The session stays a moment, so the app
            // may still send the TV its message and take it down again.
            mainHandler.postDelayed(stopAfterTrial, TRIAL_ENDED_MESSAGE_MS)
        }
        translationAccess.onStatusChanged = { emit(mapOf("type" to "accessChanged")) }
        consoleStore = RegisteredConsoleStore(applicationContext)
        translationEngine() // Migrate retired models to the default Model B.
        worker.execute(::removeRetiredExperimentalModels)
        flutterEngine.platformViewsController.registry.registerViewFactory(
            VIDEO_VIEW,
            object : PlatformViewFactory(StandardMessageCodec.INSTANCE) {
                override fun create(context: android.content.Context, viewId: Int, args: Any?) : ChiakiVideoPlatformView {
                    lateinit var platformView: ChiakiVideoPlatformView
                    platformView = ChiakiVideoPlatformView(
                        context,
                        backgroundFrameProvider = {
                            videoFrames?.captureLatestBitmap()
                        },
                        onSurfaceChanged = { surface ->
                            val ownsSurface = synchronized(surfaceLock) {
                                if (surface != null) {
                                    if (latestSurfaceOwner == null || viewId >= latestSurfaceOwner!!) {
                                        latestSurface = surface
                                        latestSurfaceOwner = viewId
                                        true
                                    } else {
                                        false
                                    }
                                } else if (latestSurfaceOwner == viewId) {
                                    // A delayed destroy from an older PlatformView must not erase
                                    // the newer stream view's surface.
                                    latestSurface = null
                                    latestSurfaceOwner = null
                                    true
                                } else {
                                    false
                                }
                            }
                            if (ownsSurface) recoverVideoOutput()
                        },
                        onDisposed = {
                            if (videoPlatformView === platformView) {
                                videoPlatformView = null
                                synchronized(surfaceLock) {
                                    if (latestSurfaceOwner == viewId) {
                                        latestSurface = null
                                        latestSurfaceOwner = null
                                    }
                                }
                            }
                        },
                    )
                    videoPlatformView = platformView
                    applySavedOcrRegions()
                    configureSubtitleOcr()
                    return platformView
                }
            },
        )
        EventChannel(flutterEngine.dartExecutor.binaryMessenger, EVENTS)
            .setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    eventSink = events
                    if (events != null && sessionConnected && translationAccess.canProcessFrames() && subtitleOcrDelegate.isInitialized()) {
                        subtitleOcr.resendCurrentCachedSubtitles()
                    }
                }
                override fun onCancel(arguments: Any?) { eventSink = null }
            })
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).also { ps5Channel = it }
            .setMethodCallHandler { call, result ->
                if (cacheDocuments.handle(call, result)) return@setMethodCallHandler
                when (call.method) {
                    "getGameCatalogAppCheckDebugToken" -> result.success(
                        if (BuildConfig.DEBUG) BuildConfig.APP_CHECK_DEBUG_TOKEN.takeIf { it.isNotBlank() } else null,
                    )
                    "getGameCatalogCacheDirectory" -> result.success(
                        java.io.File(cacheDir, "game_catalog").absolutePath,
                    )
                    "getAppInfo" -> result.success(mapOf(
                        "version" to BuildConfig.VERSION_NAME,
                        "build" to BuildConfig.VERSION_CODE,
                        "privacyUrl" to BuildConfig.PRIVACY_POLICY_URL,
                        "termsUrl" to BuildConfig.TERMS_OF_USE_URL,
                    ))
                    "registerPs5" -> startRegistration(call, result)
                    "getSavedConsole" -> getSavedConsole(result)
                    "getSubtitleSettings" -> getSubtitleSettings(result)
                    "saveSubtitleSettings" -> saveSubtitleSettings(call, result)
                    "voiceStorageDirectory" -> result.success(SecureVoiceStore.root(applicationContext).absolutePath)
                    "storeVoiceKey" -> storeVoiceKey(call, result)
                    "hasVoiceKey" -> result.success(
                        (call.argument<String>("packId"))?.takeIf(SecureVoiceStore::isValidPackId)
                            ?.let { SecureVoiceStore.hasKey(applicationContext, it) } ?: false,
                    )
                    "deleteVoiceKey" -> deleteVoiceKey(call, result)
                    "setVoicePack" -> setVoicePack(call, result)
                    "voiceRemoteEvent" -> {
                        val event = call.argument<String>("event").orEmpty()
                        val id = call.argument<Number>("id")?.toInt()
                        if (id != null) runOnUiThread { voicePlayer.remoteEvent(event, id) }
                        result.success(null)
                    }
                    "setVoiceOutput" -> {
                        // Dublaj from the TV: recordings go to Dart, which sends them to the TV app.
                        val onTv = call.argument<Boolean>("tv") == true
                        val volume = call.argument<Number>("volume")?.toFloat()
                        val events = call.argument<Boolean>("tvEvents") == true
                        val pcm = call.argument<Boolean>("tvPcm") == true
                        runOnUiThread {
                            volume?.let { voicePlayer.volume = it }
                            voicePlayer.remoteEvents = onTv && events
                            voicePlayer.remotePcm = onTv && events && pcm
                            voicePlayer.remote = if (onTv) { event -> eventSink?.success(event) } else null
                        }
                        result.success(null)
                    }
                    "getSelectedGameId" -> result.success(
                        subtitleSettingsPrefs.getString("selected_game_id", null),
                    )
                    "saveSelectedGameId" -> saveSelectedGameId(call, result)
                    "commitGameTranslationSelection" -> commitGameTranslationSelection(call, result)
                    "getGameLibraryTargetLanguage" -> result.success(subtitleSettingsPrefs.getString("game_library_target", "tr"))
                    "saveGameLibraryTargetLanguage" -> {
                        val target = call.arguments as? String
                        if (target == null || !target.matches(Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})*"))) {
                            result.error("INVALID_GAME_LANGUAGE", "Hedef dil kodu geçersiz.", null)
                        } else if (!subtitleSettingsPrefs.edit().putString("game_library_target", target).commit()) {
                            result.error("GAME_SELECTION_SAVE_FAILED", "Dil seçimi kaydedilemedi.", null)
                        } else result.success(null)
                    }
                    "getPreferredSourceLanguage" -> result.success(
                        subtitleSettingsPrefs.getString("preferred_source_language", null),
                    )
                    "savePreferredSourceLanguage" -> {
                        val source = call.arguments as? String
                        if (source == null || !source.matches(Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})*"))) {
                            result.error("INVALID_SOURCE_LANGUAGE", "Kaynak dil kodu geçersiz.", null)
                        } else if (!subtitleSettingsPrefs.edit().putString("preferred_source_language", source).commit()) {
                            result.error("SOURCE_LANGUAGE_SAVE_FAILED", "Kaynak dil kaydedilemedi.", null)
                        } else result.success(null)
                    }
                    "getPreferredTargetLanguage" -> result.success(
                        subtitleSettingsPrefs.getString("preferred_target_language", null),
                    )
                    "savePreferredTargetLanguage" -> {
                        val target = call.arguments as? String
                        if (target == null || !target.matches(Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})*"))) {
                            result.error("INVALID_TARGET_LANGUAGE", "Hedef dil kodu geçersiz.", null)
                        } else if (!subtitleSettingsPrefs.edit().putString("preferred_target_language", target).commit()) {
                            result.error("TARGET_LANGUAGE_SAVE_FAILED", "Hedef dil kaydedilemedi.", null)
                        } else result.success(null)
                    }
                    "setGameTranslationMemory" -> setGameTranslationMemory(call, result)
                    "reportSubtitlePresentation" -> {
                        if (BuildConfig.DEBUG) {
                            val details = call.arguments as? Map<*, *>
                            Log.i("GameTranslateOCR", "SUBTITLE_PRESENTED area=${details?.get("area")} " +
                                "result=${details?.get("result")} id=${details?.get("id")} chars=${details?.get("chars")}")
                        }
                        result.success(null)
                    }
                    "activateCachedGameTranslationMemory" -> activateCachedGameTranslationMemory(call, result)
                    "forgetGameTranslationMemory" -> forgetGameTranslationMemory(call, result)
                    "startTvAppInstall" -> startTvAppInstall(call, result)
                    "getTvAppInstallStatus" -> result.success(tvAppInstaller.status())
                    "cancelTvAppInstall" -> {
                        tvAppInstaller.cancel()
                        result.success(null)
                    }
                    "startSamsungTvInstall" -> {
                        val arguments = call.arguments as? Map<*, *>
                        val host = (arguments?.get("host") as? String)?.trim().orEmpty()
                        if (!host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))) {
                            result.error("INVALID_ARGUMENT", "TV adresi geçersiz.", null)
                        } else result.success(samsungTvAppInstaller.start(host, arguments?.get("replace") == true,
                            arguments?.get("model") as? String, arguments?.get("resolution") as? String))
                    }
                    "openSamsungTvApp" -> {
                        val arguments = call.arguments as? Map<*, *>
                        val host = (arguments?.get("host") as? String)?.trim().orEmpty()
                        if (!host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))) {
                            result.error("INVALID_ARGUMENT", "TV adresi geçersiz.", null)
                        } else samsungTvAppInstaller.open(host, arguments?.get("restart") == true) { result.success(it) }
                    }
                    "getSamsungTvInstallStatus" -> result.success(samsungTvAppInstaller.status())
                    "cancelSamsungTvInstall" -> {
                        samsungTvAppInstaller.cancel()
                        result.success(null)
                    }
                    "startLgTvInstall" -> {
                        val arguments = call.arguments as? Map<*, *>
                        val host = (arguments?.get("host") as? String)?.trim().orEmpty()
                        val passphrase = (arguments?.get("passphrase") as? String).orEmpty().trim()
                        val address = arguments?.get("address") as? String
                        val code = arguments?.get("code") as? String
                        if (!host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) || passphrase.length > 64 ||
                            address?.matches(Regex("""\d{1,3}(\.\d{1,3}){3}:\d{1,5}""")) == false ||
                            code?.matches(Regex("""\d{6}""")) == false) {
                            result.error("INVALID_ARGUMENT", "TV adresi geçersiz.", null)
                        } else {
                            result.success(lgTvAppInstaller.start(host, passphrase, arguments?.get("replace") == true, address, code))
                        }
                    }
                    "getLgTvInstallStatus" -> result.success(lgTvAppInstaller.status())
                    "getLgTvSavedHost" -> result.success(lgTvAppInstaller.savedHost())
                    "rememberLgTvScreen" -> {
                        val arguments = call.arguments as? Map<*, *>
                        val host = arguments?.get("host") as? String
                        val line = arguments?.get("line") as? String
                        if (host != null && line != null) lgTvAppInstaller.rememberScreen(host, line)
                        result.success(null)
                    }
                    "isWhatsNewPending" -> result.success(
                        (call.arguments as? Number)?.let { WhatsNew.isPending(this, personalizationPrefs, it.toInt()) } ?: false,
                    )
                    "setWhatsNewSeen" -> {
                        (call.arguments as? Number)?.let { WhatsNew.markSeen(personalizationPrefs, it.toInt()) }
                        result.success(null)
                    }
                    "getTvAppUpdatePrompted" -> result.success(
                        personalizationPrefs.getInt("tv_app_update_prompted_code", 0),
                    )
                    "setTvAppUpdatePrompted" -> {
                        val code = (call.arguments as? Number)?.toInt()
                        if (code == null) {
                            result.error("INVALID_ARGUMENT", "Sürüm kodu geçersiz.", null)
                        } else {
                            personalizationPrefs.edit().putInt("tv_app_update_prompted_code", code).apply()
                            result.success(null)
                        }
                    }
                    // StoreReview (Dart): good sessions so far, -1 once the rating window was asked for.
                    "getStoreReviewSessions" -> result.success(personalizationPrefs.getInt("store_review_sessions", 0))
                    "saveStoreReviewSessions" -> {
                        val sessions = (call.arguments as? Number)?.toInt()
                        if (sessions == null) {
                            result.error("INVALID_ARGUMENT", "Oturum sayısı geçersiz.", null)
                        } else {
                            personalizationPrefs.edit().putInt("store_review_sessions", sessions).apply()
                            result.success(null)
                        }
                    }
                    "requestStoreReview" ->
                        requestStoreReview(activityReference.get()?.takeIf { activityVisible }, result::success)
                    "getSubtitleSetupPromptDismissed" -> result.success(
                        subtitleSettingsPrefs.getBoolean("subtitle_setup_prompt_dismissed", false),
                    )
                    "setSubtitleSetupPromptDismissed" -> {
                        val dismissed = call.arguments as? Boolean
                        if (dismissed == null) {
                            result.error("INVALID_ARGUMENT", "Uyarı tercihi geçersiz.", null)
                        } else {
                            subtitleSettingsPrefs.edit()
                                .putBoolean("subtitle_setup_prompt_dismissed", dismissed)
                                .apply()
                            result.success(true)
                        }
                    }
                    "updateSubtitleSettingsRuntime" -> {
                        updateSubtitleSettingsRuntime(call.arguments as? Map<*, *>)
                        result.success(true)
                    }
                    "getTranslationLanguageModels" -> getTranslationLanguageModels(result)
                    "downloadTranslationLanguage" -> downloadTranslationLanguage(call, result)
                    "prepareTranslationModels" -> prepareTranslationModels(result)
                    "getAppLanguage" -> result.success(AppUiLanguage.preference(applicationContext))
                    "setAppLanguage" -> {
                        val preference = call.arguments as? String
                        if (preference !in AppUiLanguage.preferences) {
                            result.error("INVALID_APP_LANGUAGE", "Dil tercihi kaydedilemedi. Tekrar dene.", null)
                        } else if (translationAccess.isTranslationRequested) {
                            result.error("TRANSLATION_RUNNING", "Dili veya oyunu değiştirmek için çeviriyi durdur.", null)
                        } else if (!personalizationPrefs.edit()
                                .putString(AppUiLanguage.preferenceKey, preference).commit()) {
                            result.error("APP_LANGUAGE_SAVE_FAILED", "Dil tercihi kaydedilemedi. Tekrar dene.", null)
                        } else result.success(true)
                    }
                    "getTranslationEngine" -> result.success(translationEngine())
                    "getGeminiSettings" -> withGeminiResult(result) {
                        geminiCredentials.metadata()
                    }
                    "getGeminiRuntimeStatus" -> result.success(if (subtitleOcrDelegate.isInitialized())
                        subtitleOcr.geminiRuntimeStatus() else mapOf("state" to "idle", "remainingMs" to 0L))
                    "saveGeminiApiKey" -> withGeminiResult(result) {
                        val key = GeminiClient.validateKey(call.arguments as? String ?: "")
                        // Reject duplicate/full lists locally before spending a connection-test request.
                        GeminiKeyList.adding(geminiCredentials.readAll(), key)
                        GeminiClient(key).checkConnection()
                        geminiCredentials.save(key)
                        runOnUiThread { configureSubtitleOcr() }
                        true
                    }
                    "testGeminiConnection" -> withGeminiResult(result) {
                        GeminiClient(geminiCredentials.read().orEmpty()).checkConnection()
                        true
                    }
                    "clearGeminiApiKey" -> withGeminiResult(result) {
                        geminiCredentials.clear()
                        runOnUiThread { configureSubtitleOcr() }
                        true
                    }
                    "removeGeminiApiKey" -> withGeminiResult(result) {
                        geminiCredentials.remove(call.arguments as? String ?: "")
                        runOnUiThread { configureSubtitleOcr() }
                        geminiCredentials.metadata()
                    }
                    "getDeepLSettings" -> withDeepLResult(result) {
                        mapOf("hasKey" to !deepLCredentials.read().isNullOrBlank())
                    }
                    "saveDeepLApiKey" -> withDeepLResult(result) {
                        val key = DeepLClient.validateKey(call.arguments as? String ?: "")
                        DeepLClient(key).checkConnection()
                        deepLCredentials.save(key)
                        runOnUiThread { configureSubtitleOcr() }
                        true
                    }
                    "testDeepLConnection" -> withDeepLResult(result) {
                        deepLClient().checkConnection()
                        true
                    }
                    "getDeepLUsage" -> withDeepLResult(result) { deepLClient().usage() }
                    "clearDeepLApiKey" -> withDeepLResult(result) {
                        deepLCredentials.clear()
                        runOnUiThread { configureSubtitleOcr() }
                        true
                    }
                    "getDeepLTranslationLanguages" -> withDeepLResult(result) {
                        val client = deepLClient()
                        mapOf("source" to client.languages(true), "target" to client.languages(false))
                    }
                    "getSetupChecklist" -> {
                        val checklist = runCatching {
                            JSONArray(subtitleSettingsPrefs.getString("setup_checklist_json", "[]"))
                                .let { array -> (0 until array.length()).map { array.optBoolean(it, false) } }
                        }.getOrDefault(emptyList())
                        result.success(checklist)
                    }
                    "saveSetupChecklist" -> {
                        val checks = call.arguments as? List<*>
                        if (checks == null || checks.size > 16 || checks.any { it !is Boolean }) {
                            result.error("INVALID_SETUP_CHECKLIST", "Kurulum işaretleri geçersiz.", null)
                        } else {
                            val array = JSONArray()
                            checks.forEach { array.put(it as Boolean) }
                            subtitleSettingsPrefs.edit().putString("setup_checklist_json", array.toString()).apply()
                            result.success(true)
                        }
                    }
                    "getOfflineTranslationModels" -> result.success(offlineTranslationModels())
                    "selectOfflineTranslationTarget" -> selectOfflineTranslationTarget(call, result)
                    "getHpltModelStatus" -> hpltStatusWorker.execute {
                        val installed = hpltNativeSupported() && hpltModelInstalled()
                        runOnUiThread { result.success(installed) }
                    }
                    "downloadHpltModel" -> downloadHpltModel(result)
                    "setTranslationEngine" -> {
                        val engine = call.arguments as? String
                        if (engine !in setOf("mlkit", "opus", "deepl", "gemini")) {
                            result.error("INVALID_TRANSLATION_ENGINE", "Çeviri motoru seçimi geçersiz.", null)
                        } else {
                            val editor = subtitleSettingsPrefs.edit().putString("translation_engine", engine)
                            if (engine == "opus") {
                                val target = offlineTarget().takeIf { it in OfflineMarianCatalog.targetCodes } ?: "tr"
                                editor.putString("offline_translation_target", target)
                                    .putString("translation_source", "en")
                                    .putString("translation_target", target)
                            }
                            if (engine == "hplt") {
                                editor.putString("translation_source", "en")
                                    .putString("translation_target", "tr")
                            }
                            editor.apply()
                            configureSubtitleOcr()
                            result.success(true)
                        }
                    }
                    "getOpusModelStatus" -> result.success(offlineModelInstalled(offlineTarget()))
                    "downloadOpusModel" -> downloadOpusModel(call, result)
                    "getSmartTvPairing" -> result.success(subtitleSettingsPrefs.getString("smart_tv_pairing", null))
                    "saveSmartTvPairing" -> {
                        val record = call.arguments as? String
                        if (record != null && record.length > 4096) {
                            result.error("TV_PAIRING_SAVE_FAILED", "TV eşleştirme bilgileri geçersiz.", null)
                        } else if (!subtitleSettingsPrefs.edit().putString("smart_tv_pairing", record).commit()) {
                            result.error("TV_PAIRING_SAVE_FAILED", "TV eşleştirmesi kaydedilemedi.", null)
                        } else result.success(true)
                    }
                    "getTvPairing" -> result.success(
                        mapOf(
                            "address" to subtitleSettingsPrefs.getString("tv_pairing_address", null),
                            "sessionToken" to subtitleSettingsPrefs.getString("tv_pairing_session_token", null),
                            "certificateFingerprint" to subtitleSettingsPrefs.getString("tv_pairing_certificate", null),
                        ),
                    )
                    "saveTvPairing" -> {
                        val pairing = call.arguments as? Map<*, *>
                        val address = pairing?.get("address") as? String
                        val sessionToken = pairing?.get("sessionToken") as? String
                        val fingerprint = pairing?.get("certificateFingerprint") as? String
                        if (address.isNullOrBlank() || sessionToken == null ||
                            !Regex("^[A-Za-z0-9_-]{40,64}$").matches(sessionToken) ||
                            (address.startsWith("wss://") &&
                                (fingerprint == null || !Regex("^[a-f0-9]{64}$").matches(fingerprint))) ||
                            (!address.startsWith("wss://") && fingerprint != null)) {
                            result.error("TV_PAIRING_SAVE_FAILED", "TV eşleştirme bilgileri geçersiz.", null)
                        } else if (!subtitleSettingsPrefs.edit()
                                .putString("tv_pairing_address", address)
                                .putString("tv_pairing_session_token", sessionToken)
                                .putString("tv_pairing_certificate", fingerprint)
                                .commit()) {
                            result.error("TV_PAIRING_SAVE_FAILED", "TV eşleştirmesi kaydedilemedi.", null)
                        } else result.success(true)
                    }
                    "clearTvPairing" -> {
                        subtitleSettingsPrefs.edit()
                            .remove("tv_pairing_address")
                            .remove("tv_pairing_session_token")
                            .remove("tv_pairing_certificate")
                            .apply()
                        result.success(true)
                    }
                    "getTvPairingAddress" -> result.success(subtitleSettingsPrefs.getString("tv_pairing_address", null))
                    "saveTvPairingAddress" -> {
                        val address = call.arguments as? String
                        if (address.isNullOrBlank() || !subtitleSettingsPrefs.edit().putString("tv_pairing_address", address).commit()) {
                            result.error("TV_PAIRING_SAVE_FAILED", "TV adresi kaydedilemedi.", null)
                        } else result.success(true)
                    }
                    "clearTvPairingAddress" -> {
                        subtitleSettingsPrefs.edit().remove("tv_pairing_address").apply()
                        result.success(true)
                    }
                    "getSubtitleProfiles" -> getSubtitleProfiles(result)
                    "saveSubtitleProfiles" -> saveSubtitleProfiles(call, result)
                    "captureSubtitleSnapshot" -> captureSubtitleSnapshot(result)
                    "getSubtitleSnapshot" -> getSubtitleSnapshot(call, result)
                    "testOcrSelectedRegion" -> {
                        subtitleOcr.captureOnce((call.arguments as? Number)?.toInt() ?: 0) { text, timings ->
                            emit(mapOf("type" to "ocrDebug", "text" to text, "timings" to timings))
                            runOnUiThread { result.success(mapOf("text" to text, "timings" to timings)) }
                        }
                    }
                    "getPsnAccountIdState" -> getPsnAccountIdState(result)
                    "openPsnSignIn" -> openPsnSignIn(call, result)
                    "exchangePsnCode" -> exchangePsnCode(call, result)
                    "deleteSavedConsole" -> {
                        stopSession { stopError ->
                            if (stopError != null) {
                                result.error("SESSION_STOP_FAILED", stopError, null)
                                return@stopSession
                            }
                            try {
                                consoleStore.clear()
                                result.success(true)
                            } catch (_: Exception) {
                                result.error("SECURE_STORAGE_DELETE_FAILED", "Kayıtlı PSN ve PS5 bilgileri silinemedi.", null)
                            }
                        }
                    }
                    "startDiscovery" -> startDiscovery(result)
                    "stopDiscovery" -> { stopDiscovery(); result.success(true) }
                    "startSession" -> startSession(result)
                    "startTranslationForeground" -> {
                        requestTranslationForeground(result)
                    }
                    "stopTranslationForeground" -> {
                        stopTranslationForeground()
                        result.success(true)
                    }
                    "isTranslationForegroundRunning" -> result.success(
                        TranslationForegroundService.isRunning && translationAccess.isTranslationRequested,
                    )
                    "dimScreen" -> {
                        val activity = activityReference.get()?.takeIf { activityVisible }
                        val texts = call.arguments as? Map<*, *>
                        result.success(activity != null && TranslationForegroundService.isRunning &&
                            screenDimmer.dim(activity, texts?.get("wake") as? String ?: ""))
                    }
                    "isVideoSurfaceReady" -> result.success(true)
                    "recoverVideoOutput" -> {
                        recoverVideoOutput()
                        result.success(true)
                    }
                    "getSessionState" -> result.success(mapOf(
                        "active" to (((activeSession != null || xbox.running) && !sessionStopPending) || sessionStartPending),
                        "connected" to (sessionConnected && !sessionStopPending),
                        "starting" to sessionStartPending,
                        "videoReady" to isVideoOutputReady(),
                    ))
                    "stopSession" -> stopSession { stopError ->
                        if (stopError == null) result.success(true)
                        else result.error("SESSION_STOP_FAILED", stopError, null)
                    }
                    "cancelRegistration" -> {
                        activeRegistration?.stop()
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    fun onResume() {
        activityVisible = true
        translationAccess.onResume()
        recoverVideoOutput()
        if (sessionConnected) showBackgroundPowerExplanation()
    }

    fun onStop() {
        activityVisible = false
        screenDimmer.wake()
        // Preview removal must never reconfigure MediaCodec or stop OCR.
        recoverVideoOutput()
    }

    private fun isVideoOutputReady(): Boolean =
        !sessionStopPending && (activeSession != null || (xbox.running && sessionConnected)) && decoderSurface?.isValid == true

    private fun recoverVideoOutput() {
        if (activeSession == null && !xbox.running) return
        val surface = synchronized(surfaceLock) {
            latestSurface?.takeIf { activityVisible && it.isValid }
        }
        try {
            videoFrames?.setPreviewSurface(surface)
        } catch (error: Exception) {
            Log.w("GameTranslateRemotePlay", "Could not attach video preview; translation continues", error)
        }
    }

    private fun requestTranslationForeground(result: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (pendingTranslationNotificationResult != null) {
                result.error("NOTIFICATION_PERMISSION_PENDING", "Bildirim izni isteği zaten açık.", null)
                return
            }
            pendingTranslationNotificationResult = result
            val activity = activityReference.get()
            if (activity == null) {
                pendingTranslationNotificationResult = null
                startTranslationForeground(result)
            } else activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
            return
        }
        startTranslationForeground(result)
    }

    private fun startTranslationForeground(result: MethodChannel.Result) {
        if (cacheDocuments.isChanging) {
            result.error("CACHE_BUSY", "Önbellek işleminin tamamlanmasını bekle.", null)
            return
        }
        try {
            translationAccess.arm()
            TrialNotifications.cancel(this)
            translationAccess.onRemotePlayConnectionChanged(sessionConnected && !sessionStopPending)
        } catch (error: IllegalStateException) {
            result.error("ACCESS_REQUIRED", error.message, null)
            return
        }
        val intent = Intent(this, TranslationForegroundService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)
            result.success(true)
        } catch (_: Exception) {
            result.error("FOREGROUND_SERVICE_START_FAILED", "Çeviri bildirimi başlatılamadı.", null)
        }
    }

    fun onRequestPermissionsResult(requestCode: Int) {
        if (requestCode != NOTIFICATION_PERMISSION_REQUEST) return
        val result = pendingTranslationNotificationResult ?: return
        pendingTranslationNotificationResult = null
        startTranslationForeground(result)
    }

    private fun showBackgroundPowerExplanation() {
        if (!activityVisible) return
        val activity = activityReference.get() ?: return
        if (activity.isFinishing || activity.isDestroyed || backgroundPowerDialog != null) return
        val power = getSystemService(PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName) ||
            personalizationPrefs.getBoolean("background_power_explanation_shown", false)) return
        runCatching {
            backgroundPowerDialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(AppUiLanguage.text(activity, "Ekran kapalıyken çeviri"))
                .setMessage(AppUiLanguage.localizedContext(activity).getString(R.string.battery_optimization_message, activity.getString(R.string.app_name)))
                .setNegativeButton(AppUiLanguage.text(activity, "Şimdi değil"), null)
                .setPositiveButton(AppUiLanguage.text(activity, "Ayarları aç")) { _, _ ->
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")))
                    }.onFailure { Log.w("GameTranslateRemotePlay", "Battery settings unavailable", it) }
                }
                .setOnDismissListener { backgroundPowerDialog = null }
                .show()
            personalizationPrefs.edit().putBoolean("background_power_explanation_shown", true).apply()
        }.onFailure { Log.w("GameTranslateRemotePlay", "Battery explanation unavailable", it) }
    }

    private fun stopTranslationForeground() {
        TranslationForegroundService.stop(this)
        translationAccess.disarm()
    }

    fun handleNotificationStopIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_HOME_FROM_TRANSLATION_NOTIFICATION) {
            emit(mapOf("type" to "translationNotificationTapped"))
        } else if (intent?.action == MainActivity.ACTION_OPEN_PLANS) {
            // Not again when the app is reopened from the recent apps.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) translationAccess.requestPlans()
        } else if (intent?.action == MainActivity.ACTION_OPEN_NEW_GAMES) {
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)
                NewGameNotices.requestOpen(intent.getStringExtra(NewGameNotices.EXTRA_GAME).orEmpty())
        } else if (intent?.action == ACTION_STOP_TRANSLATION) {
            stopTranslationForeground()
            stopSession()
        } else {
            return
        }
        intent.action = null
    }

    private fun startRegistration(call: MethodCall, result: MethodChannel.Result) {
        if (activeRegistration != null) {
            result.error("REGISTRATION_BUSY", "Bir PS5 kayıt işlemi zaten çalışıyor.", null)
            return
        }

        val host = call.argument<String>("host")?.trim().orEmpty()
        registrationHost = host
        val pinText = call.argument<String>("pin")?.trim().orEmpty()

        if (!isValidIpv4(host)) {
            result.error("INVALID_HOST", "PS5 IPv4 adresini kontrol et.", null)
            return
        }

        val accountId = try {
            consoleStore.loadAccountId()
        } catch (_: Exception) {
            recoverFromKeystoreFailure()
            result.error("PSN_REAUTH_REQUIRED", "Güvenli PSN kaydı açılamadı. PSN hesabını yeniden doğrula.", null)
            return
        }
        if (accountId == null || accountId.size != RegistInfo.ACCOUNT_ID_SIZE) {
            result.error("PSN_AUTH_REQUIRED", "Önce PSN hesabını doğrula.", null)
            return
        }

        if (!pinText.matches(Regex("^\\d{8}$"))) {
            result.error("INVALID_PIN", "PIN kodu 8 rakam olmalı.", null)
            return
        }

        val info = RegistInfo(
            target = Target.PS5_1,
            host = host,
            broadcast = false,
            psnOnlineId = null,
            psnAccountId = accountId,
            pin = pinText.toInt()
        )
        // Chiaki diagnostic messages may contain registration or session data.
        // Keep them out of logcat, where debug/crash tooling can collect them.
        val log = ChiakiLog(0) { _, _ -> }

        pendingRegistrationResult = result
        try {
            activeRegistration = Regist(info, log) { event ->
                runOnUiThread { handleRegistrationEvent(event) }
            }
        } catch (error: CreateError) {
            pendingRegistrationResult = null
            activeRegistration = null
            result.error("REGISTRATION_START_FAILED", "Chiaki kayıt işlemi başlatılamadı.", null)
        } catch (error: Exception) {
            pendingRegistrationResult = null
            activeRegistration = null
            result.error("REGISTRATION_START_FAILED", "Kayıt başlatılırken hata oluştu.", null)
        }
    }

    private fun handleRegistrationEvent(event: RegistEvent) {
        val result = pendingRegistrationResult ?: return
        when (event) {
            is RegistEventSuccess -> {
                val host = event.host
                try {
                    consoleStore.save(
                        RegisteredConsoleStore.Console(
                            host = registrationHost,
                            nickname = host.serverNickname,
                            registrationKey = host.rpRegistKey,
                            morning = host.rpKey,
                            serverMac = host.serverMac,
                        ),
                    )
                    result.success(
                        mapOf(
                            "status" to "success",
                            "host" to registrationHost,
                            "nickname" to host.serverNickname,
                            "accessPointName" to host.apName,
                        ),
                    )
                    emit(mapOf("type" to "registered", "nickname" to host.serverNickname))
                } catch (error: Exception) {
                    result.error("SECURE_STORAGE_FAILED", "PS5 kaydı alındı ancak güvenli depoya yazılamadı.", null)
                } finally {
                    pendingRegistrationResult = null
                    releaseRegistration()
                }
            }
            is RegistEventFailed -> {
                result.error("REGISTRATION_FAILED", "Chiaki-ng PS5 kaydını tamamlayamadı. Host ve PIN bilgilerini kontrol edip yeniden dene.", null)
                pendingRegistrationResult = null
                releaseRegistration()
            }
            is RegistEventCanceled -> {
                result.error("REGISTRATION_CANCELED", "PS5 kayıt işlemi iptal edildi.", null)
                pendingRegistrationResult = null
                releaseRegistration()
            }
        }
    }

    private fun releaseRegistration() {
        val current = activeRegistration
        activeRegistration = null
        try {
            current?.dispose()
        } catch (_: Exception) {
            // Do not send native exception details to logcat.
        }
    }

    private fun getSavedConsole(result: MethodChannel.Result) {
        try {
            val console = consoleStore.load()
            result.success(console?.let {
                mapOf("host" to it.host, "nickname" to it.nickname)
            })
        } catch (_: Exception) {
            recoverFromKeystoreFailure()
            result.error("SAVED_CONSOLE_READ_FAILED", "Kayıtlı PS5 bilgileri çözülemedi. Yeniden eşleştirmen gerekebilir.", null)
        }
    }

    private fun storedSampleRateHz(): Double {
        val prefs = subtitleSettingsPrefs
        return runCatching { prefs.getFloat("sample_rate_hz", 10f).toDouble() }
            .getOrDefault(10.0)
            .coerceIn(0.25, 20.0)
    }

    private fun readRegionSettings(key: String): List<Map<String, Any?>> = try {
        val values = JSONArray(subtitleSettingsPrefs.getString(key, "[]"))
        (0 until values.length().coerceAtMost(12)).map { index ->
            val item = values.optJSONObject(index)
            item?.keys()?.asSequence()?.associateWith { item.opt(it) } ?: emptyMap()
        }
    } catch (_: Exception) { emptyList() }

    private fun getSubtitleSettings(result: MethodChannel.Result) {
        val prefs = subtitleSettingsPrefs
        val fallbackRegion = mapOf(
            "left" to prefs.getFloat("ocr_left", 0.21f).toDouble(),
            "top" to prefs.getFloat("ocr_top", 0.76f).toDouble(),
            "width" to prefs.getFloat("ocr_width", 0.58f).toDouble(),
            "height" to prefs.getFloat("ocr_height", 0.24f).toDouble(),
        )
        val regions = try {
            val parsed = JSONArray(prefs.getString("ocr_regions_json", "[]"))
            (0 until parsed.length()).map { index ->
                val rect = parsed.getJSONObject(index)
                mapOf("left" to rect.optDouble("left", 0.21), "top" to rect.optDouble("top", 0.76),
                    "width" to rect.optDouble("width", 0.58), "height" to rect.optDouble("height", 0.24))
            }.ifEmpty { listOf(fallbackRegion) }
        } catch (_: Exception) { listOf(fallbackRegion) }
        val subtitleRegions = try {
            val parsed = JSONArray(prefs.getString("subtitle_regions_json", "[]"))
            (0 until parsed.length()).map { index ->
                val rect = parsed.getJSONObject(index)
                mapOf(
                    "left" to rect.optDouble("left", 0.10),
                    "top" to rect.optDouble("top", 0.78),
                    "width" to rect.optDouble("width", 0.80),
                    "height" to rect.optDouble("height", 0.22),
                )
            }.take(12)
        } catch (_: Exception) { emptyList() }
        result.success(
            mapOf(
                "ocrRegion" to fallbackRegion,
                "ocrRegions" to regions,
                "subtitleBounds" to mapOf(
                    "left" to prefs.getFloat("subtitle_left", 0.10f).toDouble(),
                    "top" to prefs.getFloat("subtitle_top", 0.78f).toDouble(),
                    "width" to prefs.getFloat("subtitle_width", 0.80f).toDouble(),
                    "height" to prefs.getFloat("subtitle_height", 0.22f).toDouble(),
                ),
                "subtitleRegions" to subtitleRegions,
                "subtitleStyles" to readRegionSettings("subtitle_styles_json"),
                "ocrRegionSettings" to readRegionSettings("ocr_region_settings_json"),
                "enabled" to true,
                "sourceLanguageCode" to prefs.getString("translation_source", "en"),
                "targetLanguageCode" to prefs.getString("translation_target", "tr"),
                "sampleRateHz" to storedSampleRateHz(),
                "ocrPreprocessingMode" to prefs.getInt("ocr_preprocessing_mode", 0),
                "ocrPreprocessingModes" to readOcrPreprocessingModes(prefs, regions.size),
                "ocrDialogueFilter" to prefs.getBoolean("ocr_dialogue_filter", false),
                "ocrDialogueFilters" to readOcrDialogueFilters(prefs, regions.size),
                "ocrCaptureScale" to storedOcrCaptureScale(),
                "holdSeconds" to prefs.getFloat("hold_seconds", 2.5f).toDouble(),
                "autoHideEnabled" to true,
                "autoHideAfterSeconds" to prefs.getFloat("auto_hide_after_seconds", 2f).toDouble(),
                "backgroundColor" to prefs.getLong("background_color", 0xFF000000L),
                // New installs start fully opaque; older installs keep what they saved.
                "backgroundOpacity" to when {
                    prefs.contains("background_opacity") -> prefs.getFloat("background_opacity", 1f).toDouble()
                    prefs.contains("background_color") ->
                        ((prefs.getLong("background_color", 0xFF000000L) ushr 24) and 0xFF).toDouble() / 255.0
                    else -> 1.0
                },
                "textColor" to prefs.getLong("text_color", 0xFFFFFFFFL),
                "fontSize" to prefs.getFloat("font_size", 22f).toDouble(),
                "useGameFont" to prefs.getBoolean("use_game_font", true),
                "centered" to prefs.getBoolean("centered", true),
                "bold" to prefs.getBoolean("bold", false),
                "backgroundFitToText" to prefs.getBoolean("background_fit_text", true),
                "backgroundGlass" to prefs.getBoolean("background_glass", false),
                "backgroundStyle" to prefs.getString("background_style", null),
                "coverVoicedLines" to prefs.getBoolean("cover_voiced_lines", false),
                "dubbingAudioOnTv" to prefs.getBoolean("dubbing_audio_on_tv", true),
                "dubbingVolume" to prefs.getFloat("dubbing_volume", 1f).toDouble(),
                "speakerNames" to prefs.getBoolean("speaker_names", true),
                "speakerColors" to prefs.getBoolean("speaker_colors", false),
                "speakerFixedColor" to prefs.getLong("speaker_fixed_color", 0L),
                // Eski "Türkçe seslendirme" anahtarı yalnız taşıma için okunur (Dart: Altyazı + Dublaj).
                "turkishVoice" to prefs.getBoolean("turkish_voice", false),
                "dubbingMode" to prefs.getString("dubbing_mode", null),
                "gtaPhone" to prefs.getBoolean("gta_phone", true),
                "gtaPhoneChosen" to prefs.getBoolean("gta_phone_chosen", false),
                "gtaPhoneBeside" to prefs.getBoolean("gta_phone_beside", false),
                "screenText" to prefs.getBoolean("screen_text", false),
                "screenTextMission" to prefs.getBoolean("screen_text_mission", true),
                "screenTextHelp" to prefs.getBoolean("screen_text_help", true),
                "screenTextOther" to prefs.getBoolean("screen_text_other", true),
                "screenTextMenu" to prefs.getBoolean("screen_text_menu", true),
                "screenTextMenuBeside" to prefs.getBoolean("screen_text_menu_beside", false),
                "gameOcrState" to prefs.getString("game_ocr_state_json", ""),
            ),
        )
    }

    private fun getSubtitleProfiles(result: MethodChannel.Result) {
        val raw = subtitleSettingsPrefs.getString("profiles_json", null)
        if (raw == null) {
            result.success("[]")
            return
        }
        try {
            val profiles = JSONArray(raw)
            result.success(profiles.toString())
        } catch (_: Exception) {
            result.success("[]")
        }
    }

    private fun saveSubtitleProfiles(call: MethodCall, result: MethodChannel.Result) {
        val profiles = call.arguments as? List<*> ?: run {
            result.error("INVALID_SUBTITLE_PROFILES", "Oyun profilleri okunamadı.", null)
            return
        }
        try {
            val json = JSONArray()
            profiles.take(50).forEach { profile ->
                val map = profile as? Map<*, *> ?: return@forEach
                val name = map["name"] as? String ?: return@forEach
                val settings = map["settings"] as? Map<*, *> ?: return@forEach
                val profile = JSONObject().put("name", name.take(48)).put("settings", JSONObject(settings))
                    .put("isDefault", map["isDefault"] == true)
                (map["snapshotId"] as? String)?.takeIf(::isValidSnapshotId)?.let {
                    profile.put("snapshotId", it)
                }
                json.put(profile)
            }
            if (!subtitleSettingsPrefs.edit().putString("profiles_json", json.toString()).commit()) {
                result.error("SUBTITLE_PROFILES_SAVE_FAILED", "Oyun profilleri kaydedilemedi.", null)
                return
            }
            result.success(true)
        } catch (_: Exception) {
            result.error("SUBTITLE_PROFILES_SAVE_FAILED", "Oyun profilleri kaydedilemedi.", null)
        }
    }

    private fun snapshotDirectory(): File = File(filesDir, "subtitle_snapshots").apply { mkdirs() }

    private fun isValidSnapshotId(value: String): Boolean = try {
        UUID.fromString(value).toString() == value
    } catch (_: Exception) { false }

    private fun captureSubtitleSnapshot(result: MethodChannel.Result) {
        val view = videoPlatformView
        if (view == null) {
            result.error("VIDEO_VIEW_UNAVAILABLE", "PS5 görüntü alanı hazır değil.", null)
            return
        }
        view.captureSnapshot { bytes ->
            if (bytes == null) {
                runOnUiThread {
                    result.error("SNAPSHOT_CAPTURE_FAILED", "PS5 karesini alamadım. Remote Play görüntüsü açıkken yeniden dene.", null)
                }
                return@captureSnapshot
            }
            try {
                val id = UUID.randomUUID().toString()
                File(snapshotDirectory(), "$id.jpg").writeBytes(bytes)
                runOnUiThread { result.success(mapOf("id" to id, "image" to bytes)) }
            } catch (_: Exception) {
                runOnUiThread {
                    result.error("SNAPSHOT_SAVE_FAILED", "PS5 ekran görüntüsü uygulama alanına kaydedilemedi.", null)
                }
            }
        }
    }

    private fun getSubtitleSnapshot(call: MethodCall, result: MethodChannel.Result) {
        val id = call.arguments as? String
        if (id == null || !isValidSnapshotId(id)) {
            result.error("INVALID_SNAPSHOT_ID", "Kayıtlı ekran görüntüsü bulunamadı.", null)
            return
        }
        val file = File(snapshotDirectory(), "$id.jpg")
        if (!file.isFile) {
            result.success(null)
            return
        }
        try {
            result.success(file.readBytes())
        } catch (_: Exception) {
            result.success(null)
        }
    }

    private fun saveSubtitleSettings(call: MethodCall, result: MethodChannel.Result) {
        val settings = call.arguments as? Map<*, *>
        if (settings == null) {
            result.error("INVALID_SUBTITLE_SETTINGS", "Altyazı ayarları okunamadı.", null)
            return
        }

        fun number(value: Any?, fallback: Float): Float =
            (value as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: fallback

        fun saveRect(key: String, prefix: String, defaults: List<Float>, editor: android.content.SharedPreferences.Editor) {
            val value = settings[key] as? Map<*, *>
            val left = number(value?.get("left"), defaults[0]).coerceIn(0f, 0.98f)
            val top = number(value?.get("top"), defaults[1]).coerceIn(0f, 0.98f)
            val width = number(value?.get("width"), defaults[2]).coerceIn(0.02f, 1f - left)
            val height = number(value?.get("height"), defaults[3]).coerceIn(0.02f, 1f - top)
            editor.putFloat("${prefix}_left", left)
            editor.putFloat("${prefix}_top", top)
            editor.putFloat("${prefix}_width", width)
            editor.putFloat("${prefix}_height", height)
        }

        val editor = subtitleSettingsPrefs.edit()
        for ((field, key) in listOf("subtitleStyles" to "subtitle_styles_json", "ocrRegionSettings" to "ocr_region_settings_json")) {
            val values = JSONArray()
            (settings[field] as? List<*>)?.take(12)?.forEach { raw ->
                values.put(JSONObject(raw as? Map<*, *> ?: emptyMap<Any, Any>()))
            }
            editor.putString(key, values.toString())
        }
        val inputRegions = settings["ocrRegions"] as? List<*>
        val regionsJson = JSONArray()
        inputRegions?.take(12)?.forEach { raw ->
            val rect = raw as? Map<*, *> ?: return@forEach
            val normalized = JSONObject()
            normalized.put("left", number(rect["left"], 0.20f).coerceIn(0f, 0.98f).toDouble())
            normalized.put("top", number(rect["top"], 0.78f).coerceIn(0f, 0.98f).toDouble())
            normalized.put("width", number(rect["width"], 0.60f).coerceIn(0.02f, 1f - number(rect["left"], 0.20f).coerceIn(0f, 0.98f)).toDouble())
            normalized.put("height", number(rect["height"], 0.22f).coerceIn(0.02f, 1f - number(rect["top"], 0.78f).coerceIn(0f, 0.98f)).toDouble())
            regionsJson.put(normalized)
        }
        val firstRegion = (inputRegions?.firstOrNull() as? Map<*, *>)
        val firstMap = if (firstRegion != null) mapOf(
            "left" to firstRegion["left"], "top" to firstRegion["top"],
            "width" to firstRegion["width"], "height" to firstRegion["height"],
        ) else settings["ocrRegion"]
        saveRectValue(firstMap, "ocr", listOf(0.21f, 0.76f, 0.58f, 0.24f), editor)
        editor.putString("ocr_regions_json", if (regionsJson.length() == 0) "[]" else regionsJson.toString())
        saveRect("subtitleBounds", "subtitle", listOf(0.21f, 0.76f, 0.58f, 0.24f), editor)
        val subtitleRegions = JSONArray()
        (settings["subtitleRegions"] as? List<*>)?.take(12)?.forEach { raw ->
            val rect = raw as? Map<*, *> ?: return@forEach
            val left = number(rect["left"], 0.10f).coerceIn(0f, 0.98f)
            val top = number(rect["top"], 0.78f).coerceIn(0f, 0.98f)
            val width = number(rect["width"], 0.80f).coerceIn(0.02f, 1f - left)
            val height = number(rect["height"], 0.22f).coerceIn(0.02f, 1f - top)
            subtitleRegions.put(
                JSONObject()
                    .put("left", left.toDouble())
                    .put("top", top.toDouble())
                    .put("width", width.toDouble())
                    .put("height", height.toDouble()),
            )
        }
        editor.putString("subtitle_regions_json", subtitleRegions.toString())
        editor.remove("enabled")
        val supportedLanguages = TranslateLanguage.getAllLanguages()
        fun supportedLanguage(code: String) = if (translationEngine() in setOf("deepl", "gemini"))
            code.matches(Regex("[a-z]{2,3}(?:-[a-z0-9]{2,8})*")) else code in supportedLanguages
        (settings["sourceLanguageCode"] as? String)?.takeIf(::supportedLanguage)?.let {
            editor.putString("translation_source", it)
        }
        (settings["targetLanguageCode"] as? String)?.takeIf(::supportedLanguage)?.let {
            editor.putString("translation_target", it)
        }
        (settings["sampleRateHz"] as? Number)?.let {
            editor.putFloat("sample_rate_hz", it.toDouble().coerceIn(0.25, 20.0).toFloat())
        }
        (settings["ocrPreprocessingMode"] as? Number)?.let {
            editor.putInt("ocr_preprocessing_mode", it.toInt().coerceIn(0, 9))
        }
        val preprocessingModesJson = JSONArray()
        (settings["ocrPreprocessingModes"] as? List<*>)?.take(12)?.forEach { mode ->
            preprocessingModesJson.put(((mode as? Number)?.toInt() ?: 0).coerceIn(0, 9))
        }
        editor.putString("ocr_preprocessing_modes_json", preprocessingModesJson.toString())
        (settings["ocrDialogueFilter"] as? Boolean)?.let {
            editor.putBoolean("ocr_dialogue_filter", it)
        }
        val dialogueFiltersJson = JSONArray()
        (settings["ocrDialogueFilters"] as? List<*>)?.take(12)?.forEach { filter ->
            dialogueFiltersJson.put(filter as? Boolean ?: false)
        }
        editor.putString("ocr_dialogue_filters_json", dialogueFiltersJson.toString())
        (settings["ocrCaptureScale"] as? Number)?.let {
            editor.putInt("ocr_capture_scale_tenths", ocrCaptureScaleTenths(it))
            editor.putBoolean("ocr_capture_scale_tenths_migrated", true)
        }
        (settings["holdSeconds"] as? Number)?.let {
            editor.putFloat("hold_seconds", it.toFloat().coerceIn(0f, 10f))
        }
        editor.putBoolean("auto_hide_enabled", true)
        (settings["autoHideAfterSeconds"] as? Number)?.let {
            editor.putFloat("auto_hide_after_seconds", it.toFloat().coerceIn(0.5f, 30f))
        }
        (settings["backgroundColor"] as? Number)?.let {
            editor.putLong("background_color", it.toLong() and 0xFFFFFFFFL)
        }
        (settings["backgroundOpacity"] as? Number)?.let {
            editor.putFloat("background_opacity", it.toFloat().coerceIn(0f, 1f))
        }
        (settings["textColor"] as? Number)?.let {
            editor.putLong("text_color", it.toLong() and 0xFFFFFFFFL)
        }
        (settings["fontSize"] as? Number)?.let {
            editor.putFloat("font_size", it.toFloat().coerceIn(4f, 64f))
        }
        (settings["useGameFont"] as? Boolean)?.let { editor.putBoolean("use_game_font", it) }
        (settings["centered"] as? Boolean)?.let { editor.putBoolean("centered", it) }
        (settings["bold"] as? Boolean)?.let { editor.putBoolean("bold", it) }
        (settings["backgroundFitToText"] as? Boolean)?.let {
            editor.putBoolean("background_fit_text", it)
        }
        (settings["speakerNames"] as? Boolean)?.let { editor.putBoolean("speaker_names", it) }
        (settings["speakerColors"] as? Boolean)?.let { editor.putBoolean("speaker_colors", it) }
        (settings["backgroundGlass"] as? Boolean)?.let { editor.putBoolean("background_glass", it) }
        (settings["backgroundStyle"] as? String)?.let { editor.putString("background_style", it) }
        (settings["coverVoicedLines"] as? Boolean)?.let { editor.putBoolean("cover_voiced_lines", it) }
        (settings["dubbingAudioOnTv"] as? Boolean)?.let { editor.putBoolean("dubbing_audio_on_tv", it) }
        (settings["dubbingVolume"] as? Number)?.let {
            editor.putFloat("dubbing_volume", it.toFloat().coerceIn(0f, 2f))
        }
        (settings["dubbingMode"] as? String)?.let {
            editor.putString("dubbing_mode", DubbingMode.fromId(it).id)
            // Taşındı: eski seslendirme anahtarları artık okunmaz.
            editor.remove("turkish_voice").remove("turkish_voice_unknown_female").remove("turkish_voice_cast_json")
        }
        (settings["speakerFixedColor"] as? Number)?.let {
            editor.putLong("speaker_fixed_color", it.toLong() and 0xFFFFFFFFL)
        }
        (settings["gtaPhone"] as? Boolean)?.let { editor.putBoolean("gta_phone", it) }
        (settings["gtaPhoneChosen"] as? Boolean)?.let { editor.putBoolean("gta_phone_chosen", it) }
        (settings["gtaPhoneBeside"] as? Boolean)?.let { editor.putBoolean("gta_phone_beside", it) }
        (settings["screenText"] as? Boolean)?.let { editor.putBoolean("screen_text", it) }
        (settings["screenTextMission"] as? Boolean)?.let { editor.putBoolean("screen_text_mission", it) }
        (settings["screenTextHelp"] as? Boolean)?.let { editor.putBoolean("screen_text_help", it) }
        (settings["screenTextOther"] as? Boolean)?.let { editor.putBoolean("screen_text_other", it) }
        (settings["screenTextMenu"] as? Boolean)?.let { editor.putBoolean("screen_text_menu", it) }
        (settings["screenTextMenuBeside"] as? Boolean)?.let { editor.putBoolean("screen_text_menu_beside", it) }
        // Oyunlara göre OCR alanları: yalnız Dart okur (game_ocr_areas.dart).
        (settings["gameOcrState"] as? String)?.let { editor.putString("game_ocr_state_json", it) }

        if (!editor.commit()) {
            result.error("SUBTITLE_SETTINGS_SAVE_FAILED", "Altyazı ayarları kaydedilemedi.", null)
            return
        }
        applySavedOcrRegions()
        configureSubtitleOcr()
        result.success(true)
    }

    private fun saveSelectedGameId(call: MethodCall, result: MethodChannel.Result) {
        val gameId = call.arguments as? String
        val editor = subtitleSettingsPrefs.edit()
        if (gameId.isNullOrBlank()) editor.remove("selected_game_id")
        else editor.putString("selected_game_id", gameId)
        if (editor.commit()) {
            if (subtitleOcrDelegate.isInitialized()) subtitleOcr.setGameSelected(!gameId.isNullOrBlank() || selectedGameMemory != null)
            // The GTA 6 phone's area follows the selected game.
            configureSubtitleOcr()
            result.success(true)
        }
        else result.error("GAME_SELECTION_SAVE_FAILED", "Oyun seçimi kaydedilemedi.", null)
    }

    private fun gameMemoryKey(arguments: Map<*, *>?): GameTranslationMemoryKey? {
        fun text(key: String) = (arguments?.get(key) as? String)?.takeIf { it.isNotBlank() }
        return GameTranslationMemoryKey(
            text("gameId") ?: return null,
            text("sourceLanguage") ?: return null,
            text("targetLanguage") ?: return null,
            text("contentKey") ?: return null,
        )
    }

    private fun commitGameTranslationSelection(call: MethodCall, result: MethodChannel.Result) {
        val arguments = call.arguments as? Map<*, *>
        val key = gameMemoryKey(arguments)
        val packId = arguments?.get("packId") as? String
        if (key == null || key != selectedGameMemoryKey || selectedGameMemory == null ||
            packId == null || !packId.matches(Regex("[a-z0-9][a-z0-9_-]{0,111}"))) {
            result.error("GAME_SELECTION_NOT_READY", "Dil paketi henüz hazır değil.", null)
            return
        }
        if (!subtitleSettingsPrefs.edit().putString("selected_game_id", packId)
                .putString("game_library_target", key.targetLanguage)
                .putString("translation_source", key.sourceLanguage)
                .putString("translation_target", key.targetLanguage).commit()) {
            result.error("GAME_SELECTION_SAVE_FAILED", "Oyun ve dil seçimi kaydedilemedi.", null)
            return
        }
        configureSubtitleOcr()
        result.success(null)
    }

    private fun applyGameMemory(memory: GameTranslationMemory?, key: GameTranslationMemoryKey?) {
        selectedGameMemory = memory
        selectedGameMemoryKey = key
        if (subtitleOcrDelegate.isInitialized()) {
            subtitleOcr.setGameSelected(!subtitleSettingsPrefs.getString("selected_game_id", null).isNullOrBlank() || memory != null)
            subtitleOcr.setGameTranslationMemory(memory)
        }
        // The session's first line does not wait for what the pack prepares on first use.
        if (memory != null) gameMemoryWorker.execute { runCatching { memory.warmUp() } }
    }

    private fun activateCachedGameTranslationMemory(call: MethodCall, result: MethodChannel.Result) {
        val started = System.nanoTime()
        val generation = ++gameMemoryLoadGeneration
        val key = gameMemoryKey(call.arguments as? Map<*, *>)
        val memory = if (key == null) null else
            selectedGameMemory?.takeIf { selectedGameMemoryKey == key } ?: gameMemoryCache.get(key)
        if (memory == null && key != null && gameMemoryIndexStore.exists(key)) {
            activateStoredGameTranslationMemory(key, generation, started, result)
            return
        }
        if (memory != null && (memory !== selectedGameMemory || key != selectedGameMemoryKey)) {
            applyGameMemory(memory, key.takeIf { memory != null })
        }
        if (BuildConfig.DEBUG) Log.i("GameMemory", "ACTIVATE game=${key?.gameId} cacheHit=${memory != null} elapsedMs=${(System.nanoTime() - started) / 1_000_000.0}")
        result.success(mapOf("loaded" to (memory != null), "entryCount" to (memory?.entryCount ?: 0), "cacheHit" to (memory != null),
            "gameProfile" to memory?.gameProfileJson))
    }

    /** A game prepared in an earlier app run opens from its disk index instead of its JSON. */
    private fun activateStoredGameTranslationMemory(
        key: GameTranslationMemoryKey,
        generation: Int,
        started: Long,
        result: MethodChannel.Result,
    ) {
        gameMemoryWorker.execute {
            val memory = if (generation == gameMemoryLoadGeneration) gameMemoryIndexStore.read(key) else null
            runOnUiThread {
                val loaded = memory != null && generation == gameMemoryLoadGeneration
                if (loaded) {
                    gameMemoryCache.put(key, memory!!)
                    applyGameMemory(memory, key)
                }
                if (BuildConfig.DEBUG) Log.i("GameMemory", "ACTIVATE game=${key.gameId} diskHit=$loaded " +
                    "elapsedMs=${(System.nanoTime() - started) / 1_000_000.0}")
                result.success(mapOf("loaded" to loaded, "entryCount" to (if (loaded) memory!!.entryCount else 0),
                    "cacheHit" to loaded, "gameProfile" to (if (loaded) memory!!.gameProfileJson else null)))
            }
        }
    }

    private fun forgetGameTranslationMemory(call: MethodCall, result: MethodChannel.Result) {
        val arguments = call.arguments as? Map<*, *>
        val gameId = (arguments?.get("gameId") as? String) ?: call.arguments as? String
        val source = arguments?.get("sourceLanguage") as? String
        val target = arguments?.get("targetLanguage") as? String
        if (!gameId.isNullOrBlank()) {
            gameMemoryLoadGeneration++
            gameMemoryCache.removeGame(gameId, source, target)
            gameMemoryIndexStore.removeGame(gameId, source, target)
            if (selectedGameMemory?.let { it.gameId == gameId && (source == null || source == it.sourceLanguage) && (target == null || target == it.targetLanguage) } == true) applyGameMemory(null, null)
        }
        result.success(true)
    }

    private fun setGameTranslationMemory(call: MethodCall, result: MethodChannel.Result) {
        val arguments = call.arguments as? Map<*, *>
        val gameId = arguments?.get("gameId") as? String
        val sourceLanguage = arguments?.get("sourceLanguage") as? String
        val targetLanguage = arguments?.get("targetLanguage") as? String
        val json = arguments?.get("json") as? String
        val filePath = arguments?.get("filePath") as? String
        if (gameId.isNullOrBlank() || sourceLanguage.isNullOrBlank() ||
            targetLanguage.isNullOrBlank() || (json == null && filePath == null)) {
            gameMemoryLoadGeneration++
            applyGameMemory(null, null)
            result.success(mapOf("loaded" to false, "entryCount" to 0))
            return
        }
        val key = gameMemoryKey(arguments)
        val cached = if (key == null) null else selectedGameMemory?.takeIf { selectedGameMemoryKey == key } ?: gameMemoryCache.get(key)
        cached?.let { existing ->
            gameMemoryLoadGeneration++
            if (existing !== selectedGameMemory || selectedGameMemoryKey != key) applyGameMemory(existing, key)
            result.success(mapOf("loaded" to true, "entryCount" to existing.entryCount,
                "gameProfile" to existing.gameProfileJson))
            return
        }

        val generation = ++gameMemoryLoadGeneration
        val indexEpoch = gameMemoryIndexStore.epoch(gameId)
        gameMemoryWorker.execute {
            // A newer selection made this request obsolete while it waited in the queue.
            if (generation != gameMemoryLoadGeneration) {
                runOnUiThread { result.success(mapOf("loaded" to false, "entryCount" to 0)) }
                return@execute
            }
            try {
                val started = System.nanoTime()
                val stored = key?.let(gameMemoryIndexStore::read)
                val memory = stored ?: run {
                    val progress = PackProgress { percent -> runOnUiThread {
                        if (generation == gameMemoryLoadGeneration) ps5Channel?.invokeMethod("gameMemoryProgress",
                            mapOf("contentKey" to (key?.contentKey ?: ""), "percent" to percent))
                    } }
                    // Files (plain or .json.gz) are hashed, expanded and parsed in one
                    // streaming pass; the JSON never exists as one String.
                    val prepared = if (json != null) {
                        GameTranslationMemory.parse(gameId, sourceLanguage, targetLanguage, json, progress)
                    } else {
                        GameTranslationPackFile.read(
                            java.io.File(cacheDir, "game_catalog"), filePath!!,
                            arguments?.get("sha256") as? String ?: "", (arguments?.get("bytes") as? Number)?.toLong() ?: 0L,
                        ) { reader, readShare ->
                            GameTranslationMemory.parse(gameId, sourceLanguage, targetLanguage,
                                packJsonReader(reader, readShare), progress)
                        }
                    }
                    if (BuildConfig.DEBUG) Log.i("GameMemory", "PREPARE game=$gameId source=${if (json == null) "file" else "channel"} " +
                        "gzip=${filePath?.endsWith(".gz") == true} parseMs=${(System.nanoTime() - started) / 1_000_000.0} " +
                        "estimatedBytes=${prepared.estimatedRetainedBytes}")
                    prepared
                }
                if (BuildConfig.DEBUG) Log.i("GameMemory", "READY game=$gameId diskHit=${stored != null} " +
                    "elapsedMs=${(System.nanoTime() - started) / 1_000_000.0}")
                if (stored == null && key != null) {
                    // Save after the game is usable; the next app start skips the JSON.
                    gameMemoryIndexWriter.execute {
                        val writeStarted = System.nanoTime()
                        gameMemoryIndexStore.write(key, memory, indexEpoch)
                        if (BuildConfig.DEBUG) Log.i("GameMemory", "INDEX_SAVED game=$gameId " +
                            "elapsedMs=${(System.nanoTime() - writeStarted) / 1_000_000.0}")
                    }
                }
                runOnUiThread {
                    if (generation != gameMemoryLoadGeneration) {
                        result.success(mapOf("loaded" to false, "entryCount" to 0))
                    } else {
                        if (key != null) gameMemoryCache.put(key, memory)
                        applyGameMemory(memory, key)
                        result.success(mapOf("loaded" to true, "entryCount" to memory.entryCount,
                            "gameProfile" to memory.gameProfileJson))
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (generation != gameMemoryLoadGeneration) {
                        result.success(mapOf("loaded" to false, "entryCount" to 0))
                    } else {
                        result.error(
                            "GAME_TRANSLATION_MEMORY_INVALID",
                            error.message ?: "Oyun çeviri dosyası okunamadı.",
                            null,
                        )
                    }
                }
            } catch (error: OutOfMemoryError) {
                // A very large pack must not crash the app; its partial index is unreachable now.
                runOnUiThread {
                    if (generation != gameMemoryLoadGeneration) {
                        result.success(mapOf("loaded" to false, "entryCount" to 0))
                    } else {
                        result.error(
                            "GAME_TRANSLATION_MEMORY_TOO_LARGE",
                            "Bu oyunun çeviri paketi telefonun belleğine sığmadı. Diğer uygulamaları kapatıp tekrar dene.",
                            null,
                        )
                    }
                }
            }
        }
    }

    private fun saveRectValue(value: Any?, prefix: String, defaults: List<Float>, editor: android.content.SharedPreferences.Editor) {
        val rect = value as? Map<*, *>
        fun number(key: String, fallback: Float): Float = (rect?.get(key) as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: fallback
        val left = number("left", defaults[0]).coerceIn(0f, 0.98f)
        val top = number("top", defaults[1]).coerceIn(0f, 0.98f)
        editor.putFloat("${prefix}_left", left)
        editor.putFloat("${prefix}_top", top)
        editor.putFloat("${prefix}_width", number("width", defaults[2]).coerceIn(0.02f, 1f - left))
        editor.putFloat("${prefix}_height", number("height", defaults[3]).coerceIn(0.02f, 1f - top))
    }

    private fun applySavedOcrRegions() {
        val prefs = subtitleSettingsPrefs
        val regions = try {
            val parsed = JSONArray(prefs.getString("ocr_regions_json", "[]"))
            (0 until parsed.length()).map { index ->
                val rect = parsed.getJSONObject(index)
                floatArrayOf(rect.optDouble("left", 0.21).toFloat(), rect.optDouble("top", 0.76).toFloat(),
                    rect.optDouble("width", 0.58).toFloat(), rect.optDouble("height", 0.24).toFloat())
            }
        } catch (_: Exception) { emptyList() }
        normalizedOcrRegions = regions.ifEmpty {
            listOf(floatArrayOf(prefs.getFloat("ocr_left", 0.21f), prefs.getFloat("ocr_top", 0.76f),
                prefs.getFloat("ocr_width", 0.58f), prefs.getFloat("ocr_height", 0.24f)))
        }
    }

    private fun readOcrPreprocessingModes(
        prefs: android.content.SharedPreferences,
        regionCount: Int,
    ): List<Int> {
        val fallback = prefs.getInt("ocr_preprocessing_mode", 0).coerceIn(0, 9)
        val saved = try {
            val parsed = JSONArray(prefs.getString("ocr_preprocessing_modes_json", "[]"))
            (0 until parsed.length()).map { parsed.optInt(it, fallback).coerceIn(0, 9) }
        } catch (_: Exception) {
            emptyList()
        }
        return List(regionCount.coerceIn(1, 12)) { index -> saved.getOrNull(index) ?: fallback }
    }

    private fun readOcrDialogueFilters(
        prefs: android.content.SharedPreferences,
        regionCount: Int,
    ): List<Boolean> {
        val fallback = prefs.getBoolean("ocr_dialogue_filter", false)
        val saved = try {
            val parsed = JSONArray(prefs.getString("ocr_dialogue_filters_json", "[]"))
            (0 until parsed.length()).map { index -> parsed.optBoolean(index, fallback) }
        } catch (_: Exception) {
            emptyList()
        }
        return List(regionCount.coerceIn(1, 12)) { index -> saved.getOrNull(index) ?: fallback }
    }

    private fun storedOcrCaptureScale(): Double {
        val prefs = subtitleSettingsPrefs
        if (!prefs.getBoolean("ocr_capture_scale_tenths_migrated", false)) {
            val legacyScale = if (prefs.contains("ocr_capture_scale")) {
                prefs.getInt("ocr_capture_scale", 2)
            } else {
                1
            }
            val migrated = when (legacyScale) {
                1 -> 10
                15 -> 15
                else -> 20
            }
            prefs.edit()
                .putInt("ocr_capture_scale_tenths", migrated)
                .putBoolean("ocr_capture_scale_tenths_migrated", true)
                .apply()
        }
        val tenths = prefs.getInt("ocr_capture_scale_tenths", 10)
        return when (tenths) {
            15 -> 1.5
            20 -> 2.0
            else -> 1.0
        }
    }

    private fun ocrCaptureScaleTenths(value: Number): Int {
        val scale = value.toDouble()
        return when {
            kotlin.math.abs(scale - 1.0) < 0.01 -> 10
            kotlin.math.abs(scale - 1.5) < 0.01 -> 15
            else -> 20
        }
    }

    private fun configureSubtitleOcr() {
        val prefs = subtitleSettingsPrefs
        applyDubbingMode(dubbingModeFromDart ?: savedDubbingMode(prefs))
        if (!sessionConnected && !subtitleOcrDelegate.isInitialized()) return
        applyGtaPhone(prefs.getBoolean("gta_phone", true), prefs.getBoolean("gta_phone_beside", false))
        applyScreenText(null)
        subtitleOcr.configure(
            normalizedOcrRegions,
            sessionConnected && translationAccess.canProcessFrames(),
            storedSampleRateHz(),
            prefs.getFloat("hold_seconds", 2.5f),
            true,
            prefs.getFloat("auto_hide_after_seconds", 2f),
            prefs.getString("translation_source", "en") ?: "en",
            prefs.getString("translation_target", "tr") ?: "tr",
            readOcrPreprocessingModes(prefs, run {
                val regions = try {
                    JSONArray(prefs.getString("ocr_regions_json", "[]")).length()
                } catch (_: Exception) { 0 }
                regions.coerceAtLeast(1)
            }),
            readOcrDialogueFilters(prefs, run {
                val regions = try {
                    JSONArray(prefs.getString("ocr_regions_json", "[]")).length()
                } catch (_: Exception) { 0 }
                regions.coerceAtLeast(1)
            }),
            storedOcrCaptureScale().toFloat(),
            translationEngine(),
            readRegionSettings("ocr_region_settings_json").map { OcrRegionSettings.fromMap(it) },
            runCatching { deepLCredentials.read() }.getOrNull().orEmpty(),
            selectedGeminiApiKeys = runCatching { geminiCredentials.readAll() }.getOrDefault(emptyList()),
            hasSelectedGame = !prefs.getString("selected_game_id", null).isNullOrBlank() || selectedGameMemory != null,
        )
        subtitleOcr.setSpeakerNamesShown(prefs.getBoolean("speaker_names", true))
        subtitleOcr.setSpeakerColorOptions(
            prefs.getBoolean("speaker_colors", false),
            prefs.getLong("speaker_fixed_color", 0L).takeIf { it != 0L }?.toInt(),
        )
    }

    private fun updateSubtitleSettingsRuntime(settings: Map<*, *>?) {
        if (settings == null) return
        val regions = (settings["ocrRegions"] as? List<*>)?.mapNotNull { raw ->
            val rect = raw as? Map<*, *> ?: return@mapNotNull null
            fun number(key: String, fallback: Float) = (rect[key] as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: fallback
            floatArrayOf(number("left", 0.10f), number("top", 0.78f), number("width", 0.80f), number("height", 0.22f))
        }.orEmpty()
        val fallbackPreprocessingMode =
            ((settings["ocrPreprocessingMode"] as? Number)?.toInt() ?: 0).coerceIn(0, 9)
        val rawPreprocessingModes = settings["ocrPreprocessingModes"] as? List<*>
        val preprocessingModes = List(regions.size.coerceIn(1, 12)) { index ->
            ((rawPreprocessingModes?.getOrNull(index) as? Number)?.toInt()
                ?: fallbackPreprocessingMode).coerceIn(0, 9)
        }
        val fallbackDialogueFilter = settings["ocrDialogueFilter"] as? Boolean ?: false
        val rawDialogueFilters = settings["ocrDialogueFilters"] as? List<*>
        val dialogueFilters = List(regions.size.coerceIn(1, 12)) { index ->
            rawDialogueFilters?.getOrNull(index) as? Boolean ?: fallbackDialogueFilter
        }
        normalizedOcrRegions = regions.ifEmpty { listOf(floatArrayOf(0.21f, 0.76f, 0.58f, 0.24f)) }
        applyGtaPhone(
            settings["gtaPhone"] as? Boolean ?: subtitleSettingsPrefs.getBoolean("gta_phone", true),
            settings["gtaPhoneBeside"] as? Boolean ?: subtitleSettingsPrefs.getBoolean("gta_phone_beside", false),
        )
        applyScreenText(settings)
        subtitleOcr.configure(
            normalizedOcrRegions,
            sessionConnected && translationAccess.canProcessFrames(),
            ((settings["sampleRateHz"] as? Number)?.toDouble() ?: 10.0).coerceIn(0.25, 20.0),
            ((settings["holdSeconds"] as? Number)?.toFloat() ?: 2.5f).coerceIn(0f, 10f),
            true,
            ((settings["autoHideAfterSeconds"] as? Number)?.toFloat() ?: 2f).coerceIn(0.5f, 30f),
            (settings["sourceLanguageCode"] as? String) ?: "en",
            (settings["targetLanguageCode"] as? String) ?: "tr",
            preprocessingModes,
            dialogueFilters,
            (((settings["ocrCaptureScale"] as? Number)?.toDouble() ?: storedOcrCaptureScale())
                .coerceIn(1.0, 2.0).toFloat()),
            translationEngine(),
            (settings["ocrRegionSettings"] as? List<*>)?.take(12)
                ?.map { OcrRegionSettings.fromMap(it as? Map<*, *>) }.orEmpty(),
            runCatching { deepLCredentials.read() }.getOrNull().orEmpty(),
            selectedGeminiApiKeys = runCatching { geminiCredentials.readAll() }.getOrDefault(emptyList()),
            hasSelectedGame = !subtitleSettingsPrefs.getString("selected_game_id", null).isNullOrBlank() || selectedGameMemory != null,
        )
        subtitleOcr.setSpeakerNamesShown(settings["speakerNames"] != false)
        subtitleOcr.setSpeakerColorOptions(
            settings["speakerColors"] == true,
            (settings["speakerFixedColor"] as? Number)?.toLong()?.takeIf { it != 0L }?.toInt(),
        )
        // Mod genel ayarlarla gelmez (Dart'ın eski kopyaları seçimi geri alıyordu); kayıtlısı uygulanır.
        applyDubbingMode(dubbingModeFromDart ?: savedDubbingMode(subtitleSettingsPrefs))
    }

    /** Starts a TV app update; Dart then polls getTvAppInstallStatus. */
    private fun startTvAppInstall(call: MethodCall, result: MethodChannel.Result) {
        val arguments = call.arguments as? Map<*, *>
        val host = (arguments?.get("host") as? String)?.trim().orEmpty()
        val port = (arguments?.get("port") as? Number)?.toInt() ?: AdbClient.DEFAULT_PORT
        val apks = (arguments?.get("apks") as? List<*>).orEmpty().mapNotNull { raw ->
            val apk = raw as? Map<*, *> ?: return@mapNotNull null
            val url = apk["url"] as? String ?: return@mapNotNull null
            val sha256 = (apk["sha256"] as? String)?.takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) } ?: return@mapNotNull null
            val bytes = (apk["bytes"] as? Number)?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
            if (!url.startsWith("https://")) return@mapNotNull null
            TvAppInstaller.Apk((apk["abi"] as? String) ?: "universal", url, sha256, bytes)
        }
        if (host.isEmpty() || host.contains('/') || port !in 1..65535 || apks.isEmpty()) {
            result.error("INVALID_ARGUMENT", "TV adresi veya indirme bilgisi geçersiz.", null)
            return
        }
        result.success(tvAppInstaller.start(host, port, apks))
    }

    /**
     * "GTA 6 telefonunu çevir" works only while GTA 6 is the game selected in
     * the game library; with any other game (or none) the phone is not read.
     */
    private fun applyGtaPhone(enabled: Boolean, beside: Boolean) {
        val active = enabled && GtaPhone.isGta6(subtitleSettingsPrefs.getString("selected_game_id", null))
        subtitleOcr.setGtaPhone(active, beside)
    }

    /** "Ekran yazılarını otomatik çevir" (off by default) and its kinds; [settings] wins over saved values. */
    private fun applyScreenText(settings: Map<*, *>?) {
        val prefs = subtitleSettingsPrefs
        fun flag(key: String, pref: String, default: Boolean) = settings?.get(key) as? Boolean ?: prefs.getBoolean(pref, default)
        subtitleOcr.setScreenText(
            flag("screenText", "screen_text", false),
            ScreenTextOptions(
                mission = flag("screenTextMission", "screen_text_mission", true),
                help = flag("screenTextHelp", "screen_text_help", true),
                menu = flag("screenTextMenu", "screen_text_menu", true),
                other = flag("screenTextOther", "screen_text_other", true),
            ),
            menuBeside = flag("screenTextMenuBeside", "screen_text_menu_beside", false),
        )
    }

    private fun translationEngine(): String {
        val saved = subtitleSettingsPrefs.getString("translation_engine", "mlkit") ?: "mlkit"
        if (saved in setOf("mlkit", "opus", "deepl", "gemini")) return saved
        subtitleSettingsPrefs.edit().putString("translation_engine", "mlkit").apply()
        return "mlkit"
    }

    private fun removeRetiredExperimentalModels() {
        listOf(
            "models/opus-mt-tc-big-en-tr-ct2-4729dd2c",
            "models/nllb-200-distilled-600m-ct2-int8-46858753",
        ).forEach { relativePath ->
            val retiredModel = File(applicationContext.filesDir, relativePath)
            if (retiredModel.exists() && !retiredModel.deleteRecursively()) {
                Log.w("GameTranslate", "Retired model files could not be fully removed: $relativePath")
            }
        }
    }

    private fun hpltModelDirectory(): File = File(
        applicationContext.filesDir,
        "models/${HpltModelCatalog.directoryName}",
    )

    private fun hpltNativeSupported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    private fun hpltModelInstalled(): Boolean = runCatching {
        val dir = hpltModelDirectory()
        val model = File(dir, "model.bin")
        val sourceTokenizer = File(dir, "source.spm")
        val targetTokenizer = File(dir, "target.spm")
        if (!model.isFile || model.length() != HpltModelCatalog.modelBytes ||
            !sha256Matches(model, HpltModelCatalog.modelSha256)) return@runCatching false
        if (!sourceTokenizer.isFile || sourceTokenizer.length() != HpltModelCatalog.sourceTokenizerBytes ||
            !sha256Matches(sourceTokenizer, HpltModelCatalog.sourceTokenizerSha256)) return@runCatching false
        if (!targetTokenizer.isFile || targetTokenizer.length() != HpltModelCatalog.sourceTokenizerBytes ||
            !sha256Matches(targetTokenizer, HpltModelCatalog.sourceTokenizerSha256)) return@runCatching false
        if (File(dir, "config.json").length() != HpltModelCatalog.configBytes ||
            File(dir, "shared_vocabulary.json").length() != HpltModelCatalog.vocabularyBytes) return@runCatching false
        File(dir, ".complete").readText() == HpltModelCatalog.revision
    }.getOrDefault(false)

    private fun downloadHpltModel(result: MethodChannel.Result) {
        if (!hpltNativeSupported()) {
            result.error("HPLT_UNSUPPORTED_ABI", "Model C için 64-bit ARM Android gerekiyor.", null)
            return
        }
        opusModelWorker.execute {
            try {
                val dir = hpltModelDirectory()
                if (!dir.exists() && !dir.mkdirs()) error("Model klasörü oluşturulamadı.")
                val base = "https://huggingface.co/${HpltModelCatalog.repository}/resolve/${HpltModelCatalog.revision}/"
                val expectedSizes = mapOf(
                    "model.bin" to HpltModelCatalog.modelBytes,
                    "source.spm" to HpltModelCatalog.sourceTokenizerBytes,
                    "target.spm" to HpltModelCatalog.sourceTokenizerBytes,
                    "config.json" to HpltModelCatalog.configBytes,
                    "shared_vocabulary.json" to HpltModelCatalog.vocabularyBytes,
                )
                expectedSizes.forEach { (name, expectedSize) ->
                    val destination = File(dir, name)
                    val temporary = File(dir, "$name.part")
                    val expectedHash = when (name) {
                        "model.bin" -> HpltModelCatalog.modelSha256
                        "source.spm", "target.spm" -> HpltModelCatalog.sourceTokenizerSha256
                        else -> null
                    }
                    val currentFileIsValid = destination.isFile &&
                        destination.length() == expectedSize &&
                        (expectedHash == null || sha256Matches(destination, expectedHash))
                    if (currentFileIsValid) return@forEach

                    temporary.delete()
                    val connection = (URL(base + name).openConnection() as javax.net.ssl.HttpsURLConnection).apply {
                        connectTimeout = 20_000
                        readTimeout = 120_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GameTranslate/1.0")
                    }
                    try {
                        connection.inputStream.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
                        if (!temporary.isFile || temporary.length() != expectedSize) {
                            error("$name dosyası eksik veya boyutu doğrulanamadı.")
                        }
                        if (expectedHash != null && !sha256Matches(temporary, expectedHash)) {
                            error("$name dosyasının SHA-256 doğrulaması başarısız.")
                        }
                        if (destination.exists() && !destination.delete()) error("Eski $name dosyası değiştirilemedi.")
                        if (!temporary.renameTo(destination)) error("$name dosyası kaydedilemedi.")
                    } finally {
                        connection.disconnect()
                    }
                }
                File(dir, ".complete").writeText(HpltModelCatalog.revision)
                if (!hpltModelInstalled()) error("HPLT model paketi doğrulanamadı.")
                runOnUiThread {
                    if (subtitleSettingsPrefs.getString("translation_engine", "mlkit") == "hplt") {
                        configureSubtitleOcr()
                    }
                    result.success(true)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    result.error(
                        "HPLT_MODEL_DOWNLOAD_FAILED",
                        error.message ?: "HPLT model paketi indirilemedi.",
                        null,
                    )
                }
            }
        }
    }

    private fun offlinePack(target: String) = OfflineMarianCatalog.pack(target)
        ?: error("Bu çevrimdışı dil modeli henüz desteklenmiyor.")
    private fun offlineTarget() = subtitleSettingsPrefs.getString("offline_translation_target", "tr") ?: "tr"
    private fun offlineModelDirectory(target: String): File {
        val pack = offlinePack(target)
        return File(applicationContext.filesDir, "models/${pack.directoryName}")
    }
    private fun offlineModelInstalled(target: String): Boolean = runCatching {
        val pack = offlinePack(target)
        val dir = offlineModelDirectory(target)
        val model = File(dir, "model.tflite")
        if (!model.isFile || model.length() != pack.bytes || !sha256Matches(model, pack.sha256)) return@runCatching false
        if (!listOf("source.spm", "vocab.json", "config.json").all { File(dir, it).isFile }) return@runCatching false
        File(dir, ".complete").readText() == pack.revision
    }.getOrDefault(false)

    private fun sha256Matches(file: File, expected: String): Boolean {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == expected
    }

    private fun offlineTranslationModels(): List<Map<String, Any>> = OfflineMarianCatalog.packs.map { pack ->
        mapOf("target" to pack.target, "label" to Locale.forLanguageTag(pack.target).getDisplayName(Locale.forLanguageTag(pack.target)), "selected" to (pack.target == offlineTarget()), "installed" to offlineModelInstalled(pack.target))
    }

    private fun selectOfflineTranslationTarget(call: MethodCall, result: MethodChannel.Result) {
        val target = call.arguments as? String
        if (target == null) {
            result.error("OFFLINE_LANGUAGE_UNSUPPORTED", "Dil seçimi okunamadı.", null)
            return
        }
        if (OfflineMarianCatalog.pack(target) == null) {
            result.error("OFFLINE_LANGUAGE_UNSUPPORTED", "Bu çevrimdışı dil henüz sunulmuyor.", null)
            return
        }
        val prefs = subtitleSettingsPrefs
        val editor = prefs.edit().putString("offline_translation_target", target).putString("translation_source", "en").putString("translation_target", target)
        editor.apply()
        configureSubtitleOcr()
        result.success(offlineTranslationModels())
    }

    private fun downloadOpusModel(call: MethodCall, result: MethodChannel.Result) {
        val target = (call.arguments as? String) ?: offlineTarget()
        val pack = runCatching { offlinePack(target) }.getOrElse {
            result.error("OFFLINE_LANGUAGE_UNSUPPORTED", it.message, null)
            return
        }
        opusModelWorker.execute {
            try {
                val dir = offlineModelDirectory(target)
                if (!dir.exists() && !dir.mkdirs()) error("Model klasörü oluşturulamadı.")
                val revision = pack.revision
                val base = "https://huggingface.co/${pack.repository}/resolve/$revision/"
                val files = listOf("model.tflite", "source.spm", "vocab.json", "config.json")
                files.forEach { name ->
                    val dest = File(dir, name)
                    val temp = File(dir, "$name.part")
                    val modelIsTrusted = name != "model.tflite" ||
                        (dest.isFile && dest.length() == pack.bytes && sha256Matches(dest, pack.sha256))
                    if (!dest.isFile || !modelIsTrusted) {
                        temp.delete()
                        val connection = (URL(base + name).openConnection() as javax.net.ssl.HttpsURLConnection).apply {
                            connectTimeout = 20_000
                            readTimeout = 45_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "GameTranslate/1.0")
                        }
                        try {
                            connection.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                            if (!temp.isFile || temp.length() < 100) error("$name indirilemedi.")
                            if (name == "model.tflite") {
                                if (temp.length() != pack.bytes || !sha256Matches(temp, pack.sha256)) {
                                    error("İndirilen model doğrulanamadı.")
                                }
                            }
                            if (!temp.renameTo(dest)) error("$name dosyası kaydedilemedi.")
                        } finally { connection.disconnect() }
                    }
                }
                val configFile = File(dir, "config.json")
                val config = com.google.gson.Gson().fromJson(configFile.readText(), MarianConfig::class.java)
                if (config.dModel != 256 || config.maxPositionEmbeddings != 256 ||
                    config.decoderStartTokenId != 32000 || config.eosTokenId != 0 ||
                    config.vocabSize != 32001 || config.decoderVocabSize != 32001) {
                    error("Çevrimdışı model dosyaları beklenen dil modeliyle uyuşmuyor.")
                }
                File(dir, ".complete").writeText(revision)
                if (!offlineModelInstalled(target)) error("Çevrimdışı model dosyaları eksik veya sürümleri uyuşmuyor.")
                runOnUiThread { configureSubtitleOcr() }
                runOnUiThread { result.success(true) }
            } catch (error: Exception) {
                runOnUiThread { result.error("OFFLINE_MODEL_DOWNLOAD_FAILED", error.message ?: "Çevrimdışı dil modeli indirilemedi.", null) }
            }
        }
    }

    private fun getTranslationLanguageModels(result: MethodChannel.Result) {
        val languages = TranslateLanguage.getAllLanguages().sorted()
        if (languages.isEmpty()) {
            result.success(emptyList<Map<String, Any>>())
            return
        }
        val manager = RemoteModelManager.getInstance()
        val rows = java.util.Collections.synchronizedList(mutableListOf<Map<String, Any>>())
        val remaining = AtomicInteger(languages.size)
        fun finish() {
            if (remaining.decrementAndGet() == 0) {
                val ordered = synchronized(rows) { rows.sortedBy { it["code"].toString() } }
                runOnUiThread { result.success(ordered) }
            }
        }
        languages.forEach { code ->
            val model = TranslateRemoteModel.Builder(code).build()
            manager.isModelDownloaded(model)
                .addOnSuccessListener { downloaded ->
                    rows.add(mapOf(
                        "code" to code,
                        "name" to Locale.forLanguageTag(code).getDisplayName(Locale.forLanguageTag("tr")),
                        "englishName" to Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH),
                        "nativeName" to Locale.forLanguageTag(code).getDisplayName(Locale.forLanguageTag(code)),
                        "downloaded" to downloaded,
                    ))
                    finish()
                }
                .addOnFailureListener {
                    rows.add(mapOf(
                        "code" to code,
                        "name" to Locale.forLanguageTag(code).getDisplayName(Locale.forLanguageTag("tr")),
                        "englishName" to Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH),
                        "nativeName" to Locale.forLanguageTag(code).getDisplayName(Locale.forLanguageTag(code)),
                        "downloaded" to false,
                    ))
                    finish()
                }
        }
    }

    private fun prepareTranslationModels(result: MethodChannel.Result) {
        // A verified game dictionary works offline without a fallback model/key.
        val prepared = selectedGameMemory
        if (prepared != null && prepared.sourceLanguage == subtitleSettingsPrefs.getString("translation_source", "en") &&
            prepared.targetLanguage == subtitleSettingsPrefs.getString("translation_target", "tr")) {
            result.success(true)
            return
        }
        if (translationEngine() == "deepl") {
            withDeepLResult(result) { deepLClient(); true }
            return
        }
        if (translationEngine() == "gemini") {
            // Validate locally. Opening/starting translation does not spend a test request.
            withGeminiResult(result) { GeminiClient.validateKey(geminiCredentials.read().orEmpty()); true }
            return
        }
        val source = subtitleSettingsPrefs.getString("translation_source", "en") ?: "en"
        val target = subtitleSettingsPrefs.getString("translation_target", "tr") ?: "tr"
        if (source == target || source !in TranslateLanguage.getAllLanguages() || target !in TranslateLanguage.getAllLanguages()) {
            result.error("INVALID_LANGUAGE_PAIR", "Kaynak ve hedef dil seçimini kontrol et.", null)
            return
        }
        val translator = Translation.getClient(TranslatorOptions.Builder()
            .setSourceLanguage(source).setTargetLanguage(target).build())
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                translator.close()
                runOnUiThread { result.success(true) }
            }
            .addOnFailureListener {
                translator.close()
                runOnUiThread { result.error("MODEL_PREPARATION_FAILED", "Çeviri dil paketleri indirilemedi. İnternet bağlantını kontrol et.", null) }
            }
    }

    private fun deepLClient() = DeepLClient(deepLCredentials.read().orEmpty())

    private fun withGeminiResult(result: MethodChannel.Result, action: () -> Any?) {
        deepLWorker.execute {
            try {
                val value = action()
                runOnUiThread { result.success(value) }
            } catch (error: GeminiException) {
                runOnUiThread { result.error(error.code, error.message, null) }
            } catch (_: Exception) {
                runOnUiThread { result.error("GEMINI_FAILED", "Gemini işlemi tamamlanamadı. Tekrar dene.", null) }
            }
        }
    }

    private fun withDeepLResult(result: MethodChannel.Result, action: () -> Any?) {
        deepLWorker.execute {
            try {
                val value = action()
                runOnUiThread { result.success(value) }
            } catch (error: DeepLException) {
                runOnUiThread { result.error(error.code, error.message, null) }
            } catch (_: Exception) {
                runOnUiThread { result.error("DEEPL_FAILED", "DeepL işlemi tamamlanamadı. Tekrar dene.", null) }
            }
        }
    }

    private fun downloadTranslationLanguage(call: MethodCall, result: MethodChannel.Result) {
        val code = call.arguments as? String
        if (code == null || code !in TranslateLanguage.getAllLanguages()) {
            result.error("UNSUPPORTED_TRANSLATION_LANGUAGE", "Bu çeviri dili desteklenmiyor.", null)
            return
        }
        val model = TranslateRemoteModel.Builder(code).build()
        RemoteModelManager.getInstance()
            .download(model, DownloadConditions.Builder().build())
            .addOnSuccessListener { runOnUiThread { result.success(true) } }
            .addOnFailureListener { error ->
                runOnUiThread {
                    result.error(
                        "TRANSLATION_MODEL_DOWNLOAD_FAILED",
                        "Dil paketi indirilemedi. İnternet bağlantını kontrol edip yeniden dene.",
                        error.javaClass.simpleName,
                    )
                }
            }
    }

    private fun getPsnAccountIdState(result: MethodChannel.Result) {
        try {
            result.success(consoleStore.loadAccountId() != null)
        } catch (_: Exception) {
            recoverFromKeystoreFailure()
            result.success(false)
        }
    }

    private fun recoverFromKeystoreFailure() {
        try {
            consoleStore.resetAfterDecryptionFailure()
        } catch (_: Exception) {
            // Keep failing closed if Android Keystore is unavailable.
        }
        emit(mapOf("type" to "psnReauthenticationRequired"))
    }

    /** Sony's sign-in page inside the app; the answer is its last address, or why the page was left. */
    private fun openPsnSignIn(call: MethodCall, result: MethodChannel.Result) {
        val url = call.argument<String>("url")
        val activity = activityReference.get()
        if (url == null || !PsnSignInPages.isSignIn(url)) {
            result.error("INVALID_SIGN_IN_URL", "PSN giriş sayfası açılamadı.", null)
            return
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed || psnSignInDialog != null) {
            result.error("ACTIVITY_UNAVAILABLE", "Doğrulama için uygulamayı yeniden aç.", null)
            return
        }
        val page = PsnSignInDialog(activity, url) { end ->
            psnSignInDialog = null
            result.success(when (end) {
                is PsnSignInEnd.Redirect -> mapOf("end" to "redirect", "url" to end.url)
                PsnSignInEnd.Cancelled -> mapOf("end" to "cancelled")
                PsnSignInEnd.Browser -> mapOf("end" to "browser")
                PsnSignInEnd.Google -> mapOf("end" to "google")
            })
        }
        psnSignInDialog = page
        page.show()
    }

    private fun exchangePsnCode(call: MethodCall, result: MethodChannel.Result) {
        val code = call.argument<String>("code")?.trim()
        if (code.isNullOrEmpty() || code.length > 4096 || code.any { it.code <= 0x20 || it.code == 0x7f }) {
            result.error("INVALID_AUTH_CODE", "PSN yönlendirme kodu geçersiz.", null)
            return
        }
        if (psnExchangeInFlight) {
            result.error("PSN_AUTH_BUSY", "PSN hesabı zaten doğrulanıyor.", null)
            return
        }
        val clients = try {
            // The fallback is the same broker on another Cloudflare domain; some operators block one of them.
            listOf(PsnBrokerClient(BuildConfig.PSN_BROKER_URL)) +
                listOfNotNull(runCatching { PsnBrokerClient(BuildConfig.PSN_BROKER_FALLBACK_URL) }.getOrNull())
        } catch (_: Exception) {
            result.error("PSN_BROKER_NOT_CONFIGURED", "PSN hesap doğrulama sunucusu yapılandırılmamış.", null)
            return
        }
        val activity = activityReference.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            result.error("ACTIVITY_UNAVAILABLE", "Doğrulama için uygulamayı yeniden aç.", null)
            return
        }
        psnExchangeInFlight = true
        emit(mapOf("type" to "psnProgress", "stage" to "securityCheck"))
        if (clients.size == 1) {
            startPsnChallenge(activity, clients, 0, code, result)
            return
        }
        psnAuthWorker.execute {
            // Start from the first origin the exchange request can reach; if none answers, try them in order.
            val first = clients.indexOfFirst { it.isReachable() }.coerceAtLeast(0)
            runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) {
                    psnExchangeInFlight = false
                    result.error("ACTIVITY_UNAVAILABLE", "Doğrulama için uygulamayı yeniden aç.", null)
                } else {
                    startPsnChallenge(activity, clients, first, code, result)
                }
            }
        }
    }

    private fun startPsnChallenge(
        activity: MainActivity,
        clients: List<PsnBrokerClient>,
        index: Int,
        code: String,
        result: MethodChannel.Result,
    ) {
        val client = clients[index]
        val hasFallback = index + 1 < clients.size
        try {
            val challenge = PsnTurnstileDialog(
                activity, client.origin, PsnBrokerClient.codeDigest(code),
                maxRetries = if (hasFallback) 0 else PsnTurnstileRetry.MAX_RETRIES,
            ) { proof ->
                psnTurnstileDialog = null
                val token = proof.getOrNull()
                if (token == null && hasFallback && proof.exceptionOrNull() is PsnPageUnreachableException &&
                    !activity.isFinishing && !activity.isDestroyed) {
                    // The proof is bound to the page's host, so the exchange below uses the same client.
                    startPsnChallenge(activity, clients, index + 1, code, result)
                } else if (token == null) {
                    psnExchangeInFlight = false
                    result.error("PSN_SECURITY_CHECK_FAILED", proof.exceptionOrNull()?.message, null)
                } else {
                    emit(mapOf("type" to "psnProgress", "stage" to "broker"))
                    psnAuthWorker.execute {
                        try {
                            val accountId = Base64.decode(client.exchange(code, token), Base64.NO_WRAP)
                            check(accountId.size == 8) { "PSN hesap yanıtı geçersiz." }
                            // Preserve the existing Keystore storage and Remote Play registration format.
                            consoleStore.saveAccountId(accountId)
                            runOnUiThread {
                                psnExchangeInFlight = false
                                emit(mapOf("type" to "psnAuthenticated"))
                                result.success(true)
                            }
                        } catch (error: Exception) {
                            runOnUiThread {
                                psnExchangeInFlight = false
                                val message = when (error) {
                                    is IllegalStateException -> error.message ?: "PSN hesabı doğrulanamadı."
                                    is SocketTimeoutException -> "Hesap doğrulama sunucusundan yanıt alınamadı. Tekrar dene."
                                    is SSLException -> "Hesap doğrulama sunucusunun TLS sertifikası doğrulanamadı."
                                    // The class name (no message, which may hold a URL) tells support what failed.
                                    else -> "PSN hesabı doğrulanamadı. Giriş akışını yeniden başlatıp tekrar dene. (${error.javaClass.simpleName})"
                                }
                                result.error("PSN_AUTH_FAILED", message, null)
                            }
                        }
                    }
                }
            }
            psnTurnstileDialog = challenge
            challenge.show()
        } catch (_: Exception) {
            // WebView may be unavailable on a device. Fail without crashing the app.
            val pending = psnTurnstileDialog
            psnTurnstileDialog = null
            if (pending != null) pending.cancel()
            else {
                psnExchangeInFlight = false
                result.error("PSN_SECURITY_CHECK_FAILED", "Güvenlik doğrulaması açılamadı. Android System WebView'i kontrol edip tekrar dene.", null)
            }
        }
    }

    private fun startSession(result: MethodChannel.Result) {
        if (activeSession != null || sessionStartPending || sessionStopPending || xbox.running) {
            result.error("SESSION_BUSY", "Bir Remote Play oturumu zaten açık.", null)
            return
        }
        if (xbox.selected) {
            startXboxSession(result)
            return
        }
        val console = try {
            consoleStore.load()
        } catch (_: Exception) {
            recoverFromKeystoreFailure()
            result.error("SAVED_CONSOLE_READ_FAILED", "Kayıtlı PS5 bilgileri okunamadı. Yeniden PS5 eşleştirmen gerekebilir.", null)
            return
        }
        if (console == null) {
            result.error("NO_REGISTERED_CONSOLE", "Önce bir PS5'i kaydet.", null)
            return
        }
        try {
            val serviceIntent = Intent(this, TranslationForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (error: Exception) {
            result.error("FOREGROUND_SERVICE_START_FAILED", "Arka plan çeviri servisi başlatılamadı.", null)
            return
        }
        sessionCancellationRequested = false
        sessionStartPending = true
        emit(mapOf("type" to "connecting", "host" to console.host))
        worker.execute {
            var session: Session? = null
            try {
                val host = locateConsole(console)
                if (sessionCancellationRequested) {
                    runOnUiThread { result.error("SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.", null) }
                    return@execute
                }
                val profile = ConnectVideoProfile.preset(
                    VideoResolutionPreset.RES_720P,
                    VideoFPSPreset.FPS_30,
                    Codec.CODEC_H264,
                )
                Log.i(
                    "GameTranslateRemotePlay",
                    "SESSION_VIDEO_PROFILE profile=${profile.width}x${profile.height}@${profile.maxFPS}fps bitrate=${profile.bitrate} codec=${profile.codec}",
                )
                val createdSession = Session(
                    ConnectInfo(true, host, console.registrationKey, console.morning, profile),
                    null,
                    false,
                )
                session = createdSession
                createdSession.eventCallback = { event -> handleSessionEvent(createdSession, event) }
                if (sessionCancellationRequested) {
                    createdSession.dispose()
                    runOnUiThread { result.error("SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.", null) }
                    return@execute
                }
                activeSession = createdSession
                sessionConnected = false
                val surface = backgroundVideoFrames.surface
                createdSession.setSurface(surface)
                decoderSurface = surface
                runOnUiThread { recoverVideoOutput() }
                if (sessionCancellationRequested) {
                    activeSession = null
                    decoderSurface = null
                    createdSession.dispose()
                    runOnUiThread { result.error("SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.", null) }
                    return@execute
                }
                val startResult = createdSession.start()
                if (!startResult.isSuccess) {
                    activeSession = null
                    decoderSurface = null
                    createdSession.dispose()
                    throw IllegalStateException("Chiaki oturumu başlatılamadı: $startResult")
                }
                sessionStartPending = false
                if (sessionCancellationRequested) {
                    activeSession = null
                    decoderSurface = null
                    createdSession.stop()
                    createdSession.dispose()
                    emit(mapOf("type" to "stopped"))
                    runOnUiThread { result.error("SESSION_CANCELLED", "PS5 bağlantısı iptal edildi.", null) }
                    return@execute
                }
                runOnUiThread { result.success(true) }
            } catch (error: Exception) {
                sessionStartPending = false
                if (sessionCancellationRequested) {
                    emit(mapOf("type" to "stopped"))
                    return@execute
                }
                activeSession = null
                decoderSurface = null
                try { session?.dispose() } catch (_: Exception) { }
                emit(mapOf("type" to "error", "message" to "Remote Play oturumu başlatılamadı."))
                runOnUiThread { result.error("SESSION_START_FAILED", "Remote Play oturumu başlatılamadı.", null) }
            } finally {
                sessionStartPending = false
                if (activeSession == null) releaseVideoOutput()
            }
        }
    }

    /**
     * The Xbox session connects and reconnects by itself; the events here are the PS5's, so the app's screens, OCR and
     * the TV work the same. "xboxProblem" tells what went wrong; when it is final the app must not connect again by itself.
     */
    private fun startXboxSession(result: MethodChannel.Result) {
        xbox.missing()?.let { result.error("XBOX_NOT_READY", it.name, null); return }
        try {
            val serviceIntent = Intent(this, TranslationForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (error: Exception) {
            result.error("FOREGROUND_SERVICE_START_FAILED", "Arka plan çeviri servisi başlatılamadı.", null)
            return
        }
        sessionConnected = false
        emit(mapOf("type" to "connecting"))
        try {
            val surface = backgroundVideoFrames.surface
            decoderSurface = surface
            xbox.start(surface, object : XboxRemotePlay.Listener {
                override fun onConnecting() = Unit

                override fun onStreaming() {
                    sessionConnected = true
                    translationAccess.onRemotePlayConnectionChanged(true)
                    configureSubtitleOcr()
                    showBackgroundPowerExplanation()
                    emit(mapOf("type" to "connected"))
                }

                override fun onProblem(problem: String, code: String?, reconnecting: Boolean) {
                    if (sessionStopPending) return
                    if (sessionConnected) {
                        sessionConnected = false
                        translationAccess.onRemotePlayConnectionChanged(false)
                        configureSubtitleOcr()
                        emit(mapOf("type" to "subtitleCleared"))
                    }
                    emit(mapOf("type" to "xboxProblem", "problem" to problem, "code" to code, "final" to !reconnecting))
                    if (!reconnecting) stopXboxSession()
                }
            })
        } catch (error: Exception) {
            Log.w("GameTranslateRemotePlay", "Could not start the Xbox session", error)
            stopXboxSession()
            result.error("SESSION_START_FAILED", "Remote Play oturumu başlatılamadı.", null)
            return
        }
        recoverVideoOutput()
        result.success(true)
    }

    private fun stopXboxSession(
        message: String? = null,
        fromService: Boolean = false,
        onStopped: ((String?) -> Unit)? = null,
    ) {
        sessionStopPending = true
        sessionConnected = false
        translationAccess.onRemotePlayConnectionChanged(false)
        configureSubtitleOcr()
        emit(mapOf("type" to "subtitleCleared"))
        worker.execute {
            xbox.stop()
            decoderSurface = null
            releaseVideoOutput()
            runOnUiThread {
                sessionStopPending = false
                stopTranslationForeground()
                emit(stoppedEvent(message, fromService))
                onStopped?.invoke(null)
            }
        }
    }

    /** Where the paired PS5 is now; a new address is kept. The saved one when it does not answer. */
    private fun locateConsole(console: RegisteredConsoleStore.Console): String {
        val found = runCatching { ConsoleLocator.find(console.host, console.serverMac, console.nickname) }.getOrNull()
        Log.i("GameTranslateRemotePlay", "CONSOLE_LOOKUP answered=${found != null} moved=${found != null && found != console.host}")
        if (found == null || found == console.host) return console.host
        // The session can use the new address even if it cannot be stored now.
        runCatching { consoleStore.updateHost(console, found) }
        return found
    }

    private fun handleSessionEvent(session: Session, event: Event) {
        if (activeSession !== session) return
        when (event) {
            is ConnectedEvent -> {
                sessionConnected = true
                runOnUiThread {
                    translationAccess.onRemotePlayConnectionChanged(
                        activeSession === session && sessionConnected && !sessionStopPending,
                    )
                }
                configureSubtitleOcr()
                runOnUiThread(::showBackgroundPowerExplanation)
                val session = activeSession
                if (session != null) {
                    worker.execute {
                        if (activeSession === session && sessionConnected) {
                            val result = session.requestIdr()
                            if (!result.isSuccess) {
                                emit(mapOf("type" to "videoRecoveryUnavailable"))
                            }
                        }
                    }
                }
                emit(mapOf("type" to "connected"))
            }
            is LoginPinRequestEvent -> emit(mapOf("type" to "loginPinRequired", "incorrect" to event.pinIncorrect))
            is RumbleEvent -> emit(mapOf("type" to "rumble"))
            is QuitEvent -> {
                activeSession = null
                sessionConnected = false
                runOnUiThread { translationAccess.onRemotePlayConnectionChanged(sessionConnected && activeSession != null) }
                decoderSurface = null
                configureSubtitleOcr()
                emit(mapOf("type" to "subtitleCleared"))
                Log.w(
                    "GameTranslateRemotePlay",
                    "Remote Play session ended: reason=${event.reason}, message=${event.reasonString}",
                )
                emit(mapOf(
                    "type" to "disconnected",
                    "reason" to event.reason.toString(),
                    "message" to (event.reasonString ?: event.reason.toString()),
                ))
                worker.execute {
                    try { session.dispose() } finally {
                        if (activeSession == null) releaseVideoOutput()
                    }
                }
            }
        }
    }

    /** [fromService] is told to Dart, which has no screen of its own that ended the translation then. */
    private fun stopSession(
        message: String? = null,
        fromService: Boolean = false,
        onStopped: ((String?) -> Unit)? = null,
    ) {
        mainHandler.removeCallbacks(stopAfterTrial)
        if (sessionStopPending) {
            onStopped?.invoke(null)
            return
        }
        if (xbox.running) {
            runOnUiThread {
                if (xbox.running && !sessionStopPending) stopXboxSession(message, fromService, onStopped)
                else onStopped?.invoke(null)
            }
            return
        }
        sessionCancellationRequested = true
        if (activeSession == null && !sessionStartPending && !sessionStopPending) {
            stopTranslationForeground()
            // The console was switched off first: without this Dart's waiting reconnect starts the service again.
            emit(stoppedEvent(message, fromService))
            onStopped?.invoke(null)
            return
        }
        sessionStopPending = true
        worker.execute {
            val current = activeSession
            val wasConnected = sessionConnected
            val previousSurface = decoderSurface
            activeSession = null
            sessionConnected = false
            runOnUiThread { translationAccess.onRemotePlayConnectionChanged(sessionConnected && activeSession != null) }
            decoderSurface = null
            configureSubtitleOcr()
            emit(mapOf("type" to "subtitleCleared"))
            var stopError: String? = null
            try {
                if (current != null) {
                    val result = current.stopAndDispose()
                    if (!result.isSuccess) {
                        activeSession = current
                        stopError = "Chiaki oturumu kapatılamadı: $result"
                    }
                }
            } catch (error: Exception) {
                activeSession = current
                stopError = "Remote Play oturumu kapatılırken hata oluştu."
            }
            sessionStartPending = false
            sessionStopPending = false
            if (stopError == null) {
                releaseVideoOutput()
                stopTranslationForeground()
                emit(stoppedEvent(message, fromService))
            }
            else {
                sessionConnected = wasConnected
                runOnUiThread { translationAccess.onRemotePlayConnectionChanged(sessionConnected && activeSession != null) }
                decoderSurface = previousSurface
                configureSubtitleOcr()
                emit(mapOf("type" to "error", "message" to stopError))
            }
            runOnUiThread { onStopped?.invoke(stopError) }
        }
    }

    private fun stoppedEvent(message: String?, fromService: Boolean): Map<String, Any?> = buildMap {
        put("type", "stopped")
        put("userInitiated", true)
        if (fromService) put("fromService", true)
        if (message != null) put("message", message)
    }

    private fun startDiscovery(result: MethodChannel.Result) {
        if (activeDiscovery != null) {
            result.success(true)
            return
        }
        try {
            // Devices without Wi-Fi (Ethernet) can still discover without a multicast lock.
            val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("gametranslate-chiaki-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            val options = DiscoveryServiceOptions(
                hostsMax = 32UL,
                hostDropPings = 4UL,
                pingMs = 1500UL,
                sendAddr = InetSocketAddress(InetAddress.getByName("255.255.255.255"), 0),
            )
            activeDiscovery = DiscoveryService(options) { hosts ->
                val items = hosts.filter { it.isPS5 }.map { host ->
                    mapOf(
                        "host" to host.hostAddr,
                        "nickname" to host.hostName,
                        "state" to host.state.name,
                    )
                }
                emit(mapOf("type" to "discovery", "hosts" to items))
            }
            result.success(true)
            emit(mapOf("type" to "discovering"))
        } catch (error: Exception) {
            stopDiscovery()
            result.error("DISCOVERY_FAILED", "Yerel ağ keşfi başlatılamadı: ${error.message}", null)
        }
    }

    private fun stopDiscovery() {
        val service = activeDiscovery
        activeDiscovery = null
        try { service?.dispose() } catch (error: Exception) {
                // Avoid forwarding native exception details to logcat.
        }
        try { multicastLock?.release() } catch (_: Exception) { }
        multicastLock = null
    }

    /** Connection events only, for "Sorun bildir"; no game text. */
    private fun logForReport(event: Map<String, Any?>) {
        val type = event["type"]?.toString() ?: return
        if (type !in REPORTED_EVENTS) return
        val detail = listOf("reason", "message", "problem", "code", "final").mapNotNull { key -> event[key]?.let { "$key=$it" } }
        SessionLog.add("oturum", (listOf(type) + detail).joinToString(" "))
    }

    private fun emit(event: Map<String, Any?>) {
        logForReport(event)
        runOnUiThread {
            // Covers carry the same paid translations as subtitle text.
            val subtitle = event["type"] == "subtitleText" || event["type"] == "subtitleCovers"
            val diagnostics = subtitle && BuildConfig.DEBUG
            val access = !subtitle || translationAccess.hasAccess()
            // Dublaj: whether the line has a pack recording is decided before it is shown, so a line spoken in
            // "Dublaj" mode never flashes on screen or on the TV.
            val decision = if (access) dubbingDecision(event) else DubbingDecision.NONE
            val shown = DubbingDirector.annotate(event, decision)
            val sink = eventSink
            if (diagnostics) Log.i("GameTranslateOCR", "SUBTITLE_DELIVERY area=${(event["regionIndex"] as? Int ?: 0) + 1} " +
                "result=${if (!access) "access_denied" else if (sink == null) "no_listener" else "sent"} " +
                "id=${(event["translationMemory"] as? Map<*, *>)?.get("id") ?: "-"}")
            if (access) sink?.success(if (diagnostics) shown + ("diagnostics" to true) else shown)
            if (access) dub(event, decision)
        }
    }

    /** Ana iş parçacığında: altyazı olayının dublaj kararı (DubbingDirector). */
    private fun dubbingDecision(event: Map<String, Any?>): DubbingDecision {
        if (event["type"] == "subtitleCovers") {
            // Kaplama kipinde çeviri İngilizcenin üstüne de çizilir: gizlenen satırın kaplaması da gizlenir.
            val region = event["regionIndex"] as? Int ?: return DubbingDecision.NONE
            if (!dubbing.voicesRegion(region)) return DubbingDecision.NONE
            return DubbingDecision(true, dubbing.hidesRegion(region), emptyList())
        }
        if (event["type"] != "subtitleText" || !dubbing.active) return DubbingDecision.NONE
        val index = event["regionIndex"] as? Int ?: return DubbingDecision.NONE
        val area = subtitleOcrDelegate.isInitialized() && subtitleOcr.isDubbingArea(index, dubbing)
        return dubbing.decide(event, index, area).also { decision ->
            if (BuildConfig.DEBUG && area && !decision.voiced) logSilent("no recording", event)
            if (BuildConfig.DEBUG && decision.voiced) Log.i("GameTranslateDubbing", "DECIDED area=${index + 1} " +
                "mode=${dubbing.mode.id} hidden=${if (decision.hideSubtitle) "yes" else "no"} " +
                "text=\"${(event["text"] as? String).orEmpty().take(80)}\"")
        }
    }

    /** Ana iş parçacığında: kararın kayıtlarını çalar; silinen altyazı ve biten oturum kuyruğu ayarlar. */
    private fun dub(event: Map<String, Any?>, decision: DubbingDecision) {
        when (event["type"]) {
            "subtitleCleared", "stopped", "disconnected" -> {
                voicePlayer.pace.cleared()
                if (event["type"] == "subtitleCleared") {
                    dubbing.cleared(event["regionIndex"] as? Int)
                    voicePlayer.clear()
                } else {
                    dubbing.reset()
                    voicePlayer.stop()
                    voicePlayer.pace.reset()
                }
            }
            "subtitleText" -> {
                if (!dubbing.active || !decision.voiced && decision.clips.isEmpty()) return
                // Ekranda kalma süresi oyunun konuşma hızını öğretir. Satırın parçası, yeri biliniyorsa
                // (segmentFrom) kendi cümlesiyle ölçülür; bilinmiyorsa kaynağı tüm satır olabilir, ölçülmez.
                val memory = event["translationMemory"] as? Map<*, *>
                val parts = (memory?.get("segmentCount") as? Number)?.toInt() ?: 1
                val ownSource = parts <= 1 || memory?.get("segmentFrom") is Number
                if (decision.clips.isNotEmpty()) voicePlayer.pace.shown(if (ownSource) sourceChars(event) else 0)
                voicePlayer.play(decision.clips, sourceChars(event))
            }
        }
    }

    /** Olayın çeviri hafızası eşleşmesinin İngilizce kaynak uzunluğu; yoksa 0. */
    private fun sourceChars(event: Map<String, Any?>): Int =
        ((event["translationMemory"] as? Map<*, *>)?.get("source") as? String)?.trim()?.length ?: 0

    /** Satırın neden sessiz geçtiği: çeviri hafızası eşleşmesi (id, matchType, score, speaker) ve metin. */
    private fun logSilent(reason: String, event: Map<String, Any?>) {
        if (!BuildConfig.DEBUG) return
        val memory = event["translationMemory"] as? Map<*, *>
        fun field(key: String) = memory?.get(key)?.toString() ?: "-"
        Log.i("GameTranslateDubbing", "SILENT reason=$reason id=${field("id")} matchType=${field("matchType")} " +
            "score=${field("score")} speaker=${field("speaker")} text=\"${(event["text"] as? String).orEmpty().take(200)}\"")
    }

    /**
     * Kayıtlı mod; Dart henüz kaydetmediyse eski "Türkçe seslendirme" anahtarı (açık: Altyazı + Dublaj), Dart'ın
     * SubtitleSettings.fromMap'i gibi. Bu olmadan Dart taşınan modu gösterirken yerel taraf sessiz kalıyordu (10 Ara).
     */
    private fun savedDubbingMode(prefs: android.content.SharedPreferences): DubbingMode =
        prefs.getString("dubbing_mode", null)?.let(DubbingMode::fromId)
            ?: if (prefs.getBoolean("turkish_voice", false)) DubbingMode.SUBTITLE_AND_DUB else DubbingMode.SUBTITLE

    private fun applyDubbingMode(mode: DubbingMode) {
        val effective = if (TURKISH_VOICE_AVAILABLE) mode else DubbingMode.SUBTITLE
        runOnUiThread {
            dubbing.setMode(effective)
            if (!effective.speaks) voicePlayer.stop()
        }
    }

    /** Dart: [packId] (null: none) is the selected game's downloaded pack; it opens in the background. */
    private fun setVoicePack(call: MethodCall, result: MethodChannel.Result) {
        // Dart'ın kullandığı mod paketle gelir; yalnız kullanıcı seçtiyse saklanır.
        call.argument<String>("mode")?.let { id ->
            val mode = DubbingMode.fromId(id)
            dubbingModeFromDart = mode
            if (call.argument<Boolean>("save") == true) {
                subtitleSettingsPrefs.edit().putString("dubbing_mode", mode.id)
                    // Taşındı: eski seslendirme anahtarları artık okunmaz.
                    .remove("turkish_voice").remove("turkish_voice_unknown_female").remove("turkish_voice_cast_json")
                    .apply()
            }
            applyDubbingMode(mode)
        }
        val packId = call.argument<String>("packId")?.takeIf(SecureVoiceStore::isValidPackId)
        voicePackId = packId
        if (packId == null || !TURKISH_VOICE_AVAILABLE) {
            dubbing.setPack(null)
            voicePlayer.pack = null
            result.success(false)
            return
        }
        if (dubbing.selector?.pack?.packId == packId) { result.success(true); return }
        Thread {
            val opened = SecureVoiceStore.open(applicationContext, packId)
            runOnUiThread {
                if (voicePackId != packId) { result.success(false); return@runOnUiThread }
                dubbing.setPack(opened?.pack)
                voicePlayer.pack = opened
                if (BuildConfig.DEBUG) Log.i("GameTranslateDubbing", if (opened == null) "voice pack $packId did not open"
                    else "voice pack $packId lines=${opened.pack.lineCount} entries=${opened.pack.entryCount}")
                result.success(opened != null)
            }
        }.apply { isDaemon = true; name = "voice-pack-open" }.start()
    }

    private fun storeVoiceKey(call: MethodCall, result: MethodChannel.Result) {
        val packId = call.argument<String>("packId")
        val key = runCatching { android.util.Base64.decode(call.argument<String>("key").orEmpty(), android.util.Base64.NO_WRAP) }
            .getOrNull()
        if (!SecureVoiceStore.isValidPackId(packId) || key == null || key.size != 32) {
            result.error("VOICE_KEY_INVALID", "Dublaj anahtarı geçersiz.", null)
            return
        }
        Thread {
            val saved = runCatching { SecureVoiceStore.storeKey(applicationContext, packId!!, key) }.isSuccess
            key.fill(0)
            runOnUiThread {
                if (saved) result.success(true) else result.error("VOICE_KEY_STORE", "Dublaj anahtarı saklanamadı.", null)
            }
        }.apply { isDaemon = true; name = "voice-key-store" }.start()
    }

    /** Dart: [packId]'s key, or every key (Premium ended); a pack in use stops. */
    private fun deleteVoiceKey(call: MethodCall, result: MethodChannel.Result) {
        val packId = call.argument<String>("packId")?.takeIf(SecureVoiceStore::isValidPackId)
        SecureVoiceStore.deleteKey(applicationContext, packId)
        if (packId == null || packId == voicePackId) {
            voicePackId = null
            dubbing.setPack(null)
            voicePlayer.pack = null
        }
        result.success(true)
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return@all false
            val number = part.toIntOrNull() ?: return@all false
            number in 0..255
        }
    }

    fun detach(activity: MainActivity) {
        if (activityReference.get() !== activity) return
        onStop()
        if (activity.isFinishing) cacheDocuments.cancelPicker()
        psnSignInDialog?.cancel()
        psnTurnstileDialog?.cancel()
        samsungTvAppInstaller.closeSignIn()
        psnTurnstileDialog = null
        backgroundPowerDialog?.dismiss()
        backgroundPowerDialog = null
        pendingTranslationNotificationResult?.error("ACTIVITY_DESTROYED", "Bildirim izni isteği tamamlanamadı.", null)
        pendingTranslationNotificationResult = null
        activityReference.clear()
        videoPlatformView = null
        synchronized(surfaceLock) {
            latestSurface = null
            latestSurfaceOwner = null
        }
        stopDiscovery()
        // Session, OCR, Flutter engine and TV delivery belong to this application
        // controller and the foreground service, never to a disposable Activity.
    }
}
