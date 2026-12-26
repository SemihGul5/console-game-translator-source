package com.abrebostudio.consolegametranslator

import android.content.Context
import android.content.SharedPreferences

/**
 * "Ekran yazıları" and "Oyundaki renkler" start switched on for people who install the app from now on. An update
 * changes nothing: without a saved choice both stay off there, as they always were.
 */
internal object FreshInstall {
    private val onForNewUsers = listOf("screen_text", "speaker_colors")

    fun applyDefaults(context: Context, settings: SharedPreferences) {
        @Suppress("DEPRECATION")
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() ?: return
        val missing = switchOn(settings.all.keys, info.firstInstallTime, info.lastUpdateTime)
        if (missing.isEmpty()) return
        settings.edit().apply { missing.forEach { putBoolean(it, true) } }.apply()
    }

    /** The settings to switch on; a restored backup or an own choice stays. */
    fun switchOn(saved: Set<String>, firstInstallTime: Long, lastUpdateTime: Long): List<String> =
        if (firstInstallTime != lastUpdateTime) emptyList() else onForNewUsers - saved
}
