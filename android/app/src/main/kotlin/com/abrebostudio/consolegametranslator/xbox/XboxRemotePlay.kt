package com.abrebostudio.consolegametranslator.xbox

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.abrebostudio.consolegametranslator.SessionLog
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.Executors

/**
 * The Xbox half of remote play (Beta): sign-in, the console list and the running session. The PS5's code knows only
 * [selected], [start] and [stop]. Its method channel is separate too, so nothing here can change a PS5 setting.
 */
internal class XboxRemotePlay(context: Context, private val http: XboxHttp = UrlConnectionHttp) {
    /** Called on the main thread, only for the session that is still running. */
    interface Listener {
        fun onConnecting()
        fun onStreaming()
        /** [reconnecting]: the session tries again by itself; else it is over. */
        fun onProblem(problem: String, code: String?, reconnecting: Boolean)
    }

    private val appContext = context.applicationContext
    val store = XboxStore(appContext)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "xbox-account").apply { isDaemon = true } }
    private val auth by lazy {
        XboxAuth(http, userToken = store.userToken(), onUserToken = { token ->
            store.saveUserToken(token)
            if (token == null) notifyChanged()
        })
    }
    private var channel: MethodChannel? = null
    @Volatile private var session: XboxStreamSession? = null
    /** Bumped by every new or cancelled sign-in; an older one stops polling. */
    @Volatile private var signInRound = 0
    private var switchReadAt = 0L

    val selected: Boolean get() = store.selected && store.enabled
    val running: Boolean get() = session != null

    fun configure(messenger: BinaryMessenger) {
        channel = MethodChannel(messenger, "com.abrebostudio.consolegametranslator/xbox").apply {
            setMethodCallHandler(::handle)
        }
    }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "state" -> {
                readSwitch()
                background(result) { state() }
            }
            "select" -> {
                if (running) { result.error("SESSION_BUSY", null, null); return }
                store.selected = call.argument<Boolean>("xbox") == true
                result.success(null)
            }
            "signIn" -> signIn(result)
            "cancelSignIn" -> { signInRound++; result.success(null) }
            "consoles" -> background(result) {
                val found = XboxHome(auth, http).consoles()
                val account = auth.xsts(XboxAuth.RP_XBOXLIVE).let { token -> token.xuid.ifEmpty { token.userHash } }
                val accountChanged = account.isNotEmpty() && store.xuid.let { it != null && it != account }
                if (account.isNotEmpty()) store.xuid = account
                SessionLog.add("xbox", "konsol listesi: ${found.size}, uzaktan oynatması açık ${found.count { it.streamingEnabled }}")
                store.console = chosenAfter(store.console, found, accountChanged)
                found.map(::describe)
            }
            "chooseConsole" -> {
                store.console = XboxConsole(call.argument<String>("id").orEmpty(), call.argument<String>("name").orEmpty(),
                    call.argument<String>("model").orEmpty(), call.argument<Boolean>("ready") == true)
                    .takeIf { it.id.isNotEmpty() }
                result.success(null)
            }
            "signOut" -> {
                if (running) { result.error("SESSION_BUSY", null, null); return }
                signInRound++
                store.console = null
                store.xuid = null
                background(result) { auth.signOut(); null }
            }
            "setPlayAudio" -> {
                store.playAudio = call.argument<Boolean>("on") != false
                session?.setPlayAudio(store.playAudio)
                result.success(null)
            }
            else -> result.notImplemented()
        }
    }

    private fun describe(console: XboxConsole) = mapOf("id" to console.id, "name" to console.name,
        "model" to console.model, "ready" to console.streamingEnabled)

    private fun state(): Map<String, Any?> = mapOf("enabled" to store.enabled, "selected" to selected,
        "signedIn" to auth.signedIn, "console" to store.console?.let(::describe), "playAudio" to store.playAudio)

    private fun background(result: MethodChannel.Result, work: () -> Any?) = worker.execute {
        val answer = runCatching(work)
        answer.exceptionOrNull()?.let { SessionLog.add("xbox", "hesap: ${it.message ?: it.javaClass.simpleName}") }
        main.post {
            answer.fold(result::success) { result.error(kind(it).name, null, null) }
        }
    }

    private fun kind(error: Throwable) = (error as? XboxException)?.kind ?: XboxError.SERVICE

    private fun notifyChanged() = main.post { channel?.invokeMethod("changed", null) }

    /** The code goes back at once; "signInFinished" follows when the user has confirmed it on Microsoft's page. */
    private fun signIn(result: MethodChannel.Result) {
        val round = ++signInRound
        Thread({
            val code = runCatching { auth.startDeviceCode() }
            main.post {
                code.fold({ result.success(mapOf("code" to it.userCode, "url" to it.verificationUri)) },
                    { result.error(kind(it).name, null, null) })
            }
            val shown = code.getOrNull() ?: return@Thread
            val finished = runCatching { auth.pollDeviceCode(shown) { round != signInRound } }
            if (round != signInRound) return@Thread
            finished.exceptionOrNull()?.let { SessionLog.add("xbox", "giriş: ${it.message}") }
            main.post {
                channel?.invokeMethod("signInFinished", mapOf("error" to finished.exceptionOrNull()?.let { kind(it).name }))
            }
        }, "xbox-sign-in").apply { isDaemon = true }.start()
    }

    /**
     * The remote switch hides the Xbox part when it turns out badly: `xboxEnabled: false` in the public
     * appConfig/freeTrial document. A missing field or a failed read changes nothing.
     */
    private fun readSwitch() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (switchReadAt != 0L && now - switchReadAt < SWITCH_EVERY_MS) return
        switchReadAt = now
        runCatching {
            FirebaseFirestore.getInstance().collection("appConfig").document("freeTrial").get(Source.SERVER)
                .addOnSuccessListener { snapshot ->
                    val on = snapshot.get("xboxEnabled") as? Boolean ?: true
                    if (on != store.enabled) { store.enabled = on; notifyChanged() }
                }
        }
    }

    /** What is missing before translation can start on the Xbox, or null. Main thread. */
    fun missing(): XboxError? = when {
        !auth.signedIn -> XboxError.SIGN_IN_REQUIRED
        store.console == null -> XboxError.CONSOLE_UNAVAILABLE
        else -> null
    }

    /** Main thread. The picture goes to [output]; [listener] hears of this session until [stop]. */
    fun start(output: Surface, listener: Listener) {
        check(session == null)
        val console = checkNotNull(store.console)
        lateinit var created: XboxStreamSession
        created = XboxStreamSession(appContext, auth,
            XboxOpenSession(load = { store.openSession }, save = { store.openSession = it }), console, output,
            onState = { state ->
                main.post {
                    if (session !== created) return@post
                    when (state) {
                        XboxSessionState.Connecting -> listener.onConnecting()
                        XboxSessionState.Streaming -> {
                            channel?.invokeMethod("problem", null)
                            listener.onStreaming()
                        }
                        is XboxSessionState.Problem -> {
                            channel?.invokeMethod("problem", mapOf("problem" to state.name(), "code" to state.code,
                                "final" to (state.stop != null)))
                            listener.onProblem(state.name(), state.code, state.stop == null)
                        }
                    }
                }
            }, playAudio = store.playAudio, http = http)
        session = created
        channel?.invokeMethod("problem", null)
        created.start()
    }

    /** Main thread or any other; returns once nothing draws on the output surface any more. */
    fun stop() {
        val ending = session ?: return
        session = null
        ending.dispose()
    }

    companion object {
        private const val SWITCH_EVERY_MS = 10 * 60_000L

        /**
         * The chosen console once the list came: it may have been renamed or its remote features switched on. One that is
         * missing stays (the list can be incomplete) unless another Microsoft account signed in; it cannot reach it.
         */
        fun chosenAfter(chosen: XboxConsole?, found: List<XboxConsole>, accountChanged: Boolean): XboxConsole? =
            found.firstOrNull { it.id == chosen?.id } ?: chosen?.takeUnless { accountChanged }

        /** The app's texts are chosen by this name (lib/services/xbox_service.dart). */
        fun XboxSessionState.Problem.name(): String = when {
            stop == null || stop == XboxSessionMachine.StopKind.OTHER -> kind.name
            else -> "STOPPED_${stop.name}"
        }
    }
}
