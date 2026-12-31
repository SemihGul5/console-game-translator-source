package com.abrebostudio.consolegametranslator

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel

/**
 * Usage statistics (Firebase Analytics) and crash reports (Crashlytics), both only after the user said yes. The manifest
 * keeps them off until then, together with the advertising ID. Never game text, translations, names, e-mails or
 * addresses: the events are listed in lib/services/usage_statistics.dart.
 *
 * Debug builds ask and store the answer too, but only write the events to logcat.
 */
internal object UsageStatistics {
    private const val PREFS = "usage_statistics"
    private const val ALLOWED = "allowed"
    private const val MAX_TEXT = 100
    private const val MAX_FRAMES = 60

    /** Sending is on right now. */
    @Volatile private var sending = false
    private val name = Regex("[a-z][a-z0-9_]{0,39}")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun firebase(context: Context) = !BuildConfig.DEBUG && FirebaseApp.getApps(context).isNotEmpty()

    fun configure(context: Context, messenger: BinaryMessenger) {
        val app = context.applicationContext
        if (prefs(app).getBoolean(ALLOWED, false)) {
            apply(app, true)
        } else if (firebase(app)) {
            // A crash from before the yes stays on the phone; a later yes must not send it.
            runCatching { FirebaseCrashlytics.getInstance().deleteUnsentReports() }
        }
        MethodChannel(messenger, "com.abrebostudio.consolegametranslator/usage").setMethodCallHandler { call, result ->
            when (call.method) {
                "status" -> result.success(status(app))
                "setAllowed" -> {
                    val allowed = call.arguments == true
                    prefs(app).edit().putBoolean(ALLOWED, allowed).apply()
                    apply(app, allowed)
                    result.success(status(app))
                }
                "event" -> {
                    log(app, call.argument<String>("name").orEmpty(), call.argument<Map<String, Any?>>("values").orEmpty())
                    result.success(null)
                }
                "error" -> {
                    recordDartError(app, call.argument<String>("text").orEmpty(), call.argument<String>("stack").orEmpty())
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }

    /** allowed is missing until the user has answered. */
    private fun status(context: Context): Map<String, Any?> = mapOf(
        "available" to (BuildConfig.DEBUG || firebase(context)),
        "allowed" to prefs(context).takeIf { it.contains(ALLOWED) }?.getBoolean(ALLOWED, false),
    )

    private fun apply(context: Context, allowed: Boolean) {
        val before = sending
        sending = allowed
        if (!firebase(context)) return
        // Counting must never stop the app from starting.
        runCatching {
            val analytics = FirebaseAnalytics.getInstance(context)
            analytics.setAnalyticsCollectionEnabled(allowed)
            if (!allowed) analytics.resetAnalyticsData()
        }.onFailure { Log.w(TAG, "Analytics unavailable", it) }
        runCatching {
            val crashes = FirebaseCrashlytics.getInstance()
            if (!allowed) {
                // What was kept on the phone without a yes is not sent later either.
                crashes.isCrashlyticsCollectionEnabled = false
                crashes.deleteUnsentReports()
            } else if (!before) {
                crashes.isCrashlyticsCollectionEnabled = true
            }
        }.onFailure { Log.w(TAG, "Crashlytics unavailable", it) }
    }

    private fun log(context: Context, event: String, values: Map<String, Any?>) {
        if (!sending || !name.matches(event)) return
        val clean = values(values)
        if (!firebase(context)) {
            Log.i(TAG, "$event $clean")
            return
        }
        runCatching {
            FirebaseAnalytics.getInstance(context).logEvent(event, Bundle().apply {
                clean.forEach { (key, value) -> if (value is Long) putLong(key, value) else putString(key, value.toString()) }
            })
        }
    }

    /** Whole numbers and short texts only, cleaned like the problem report's lines. */
    fun values(values: Map<String, Any?>): Map<String, Any> = buildMap {
        values.forEach { (key, value) ->
            if (!name.matches(key)) return@forEach
            when (value) {
                null -> Unit
                is Boolean -> put(key, if (value) 1L else 0L)
                is Number -> put(key, value.toLong())
                else -> put(key, SessionLog.clean(value.toString()).take(MAX_TEXT))
            }
        }
    }

    /** The last technical steps before a crash ([SessionLog], already cleaned). */
    fun crashStep(line: String) {
        if (!sending || BuildConfig.DEBUG) return
        runCatching { FirebaseCrashlytics.getInstance().log(line) }
    }

    /** An error the Flutter side did not expect; the app usually goes on. */
    private fun recordDartError(context: Context, text: String, stack: String) {
        if (!sending) return
        val error = DartError(SessionLog.clean(text).take(200)).apply { stackTrace = dartFrames(stack).toTypedArray() }
        if (firebase(context)) runCatching { FirebaseCrashlytics.getInstance().recordException(error) }
        else Log.i(TAG, "error ${error.message}, ${error.stackTrace.size} frames")
    }

    class DartError(message: String) : Exception(message)

    private val dartFrame = Regex("""^#\d+\s+(.+?) \((.+?)(?::(\d+))?(?::\d+)?\)$""")

    /** Dart's stack trace text as frames, so Crashlytics can group equal errors. */
    fun dartFrames(stack: String): List<StackTraceElement> = stack.lineSequence()
        .mapNotNull { dartFrame.find(it.trim()) }
        .take(MAX_FRAMES)
        .map { match ->
            val (call, file, line) = match.destructured
            StackTraceElement(call.substringBeforeLast('.', "dart"), call.substringAfterLast('.'), file, line.toIntOrNull() ?: 0)
        }
        .toList()

    private const val TAG = "GameTranslateUsage"
}
