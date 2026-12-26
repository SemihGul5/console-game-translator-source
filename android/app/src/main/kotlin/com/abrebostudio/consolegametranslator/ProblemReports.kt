package com.abrebostudio.consolegametranslator

import android.os.Build
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel

/**
 * "Sorun bildir": the facts and technical lines of this run ([SessionLog]) for the e-mail the user sends us. Nothing
 * leaves the phone from here; the user sees the whole e-mail before sending it.
 */
internal class ProblemReports(private val console: () -> String) {
    fun configure(messenger: BinaryMessenger) {
        MethodChannel(messenger, "com.abrebostudio.consolegametranslator/problem_report").setMethodCallHandler { call, result ->
            when (call.method) {
                "details" -> result.success(mapOf(
                    "app" to "${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}",
                    "device" to "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
                    "console" to console(),
                    "log" to SessionLog.text(MAX_LOG_CHARS),
                ))
                // The connection to the TV lives in Dart (TvLinkLog).
                "note" -> {
                    SessionLog.add(call.argument<String>("source").orEmpty(), call.argument<String>("text").orEmpty())
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }

    companion object {
        /** Enough for a whole Samsung install or Xbox start, and still short enough for an e-mail link. */
        const val MAX_LOG_CHARS = 12_000
    }
}
