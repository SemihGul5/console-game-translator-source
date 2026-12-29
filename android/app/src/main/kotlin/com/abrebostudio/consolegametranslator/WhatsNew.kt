package com.abrebostudio.consolegametranslator

import android.content.Context
import android.content.SharedPreferences

/**
 * "Yenilikler" is for people who update the app. A first install counts the news it came with as seen, so the first
 * update after it does not show old news.
 */
internal object WhatsNew {
    private const val KEY = "whats_new_seen"

    enum class Answer { SEEN, FIRST_INSTALL, SHOW }

    fun isPending(context: Context, prefs: SharedPreferences, news: Int): Boolean {
        @Suppress("DEPRECATION")
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() ?: return false
        val answer = answer(prefs.getInt(KEY, 0), news, info.firstInstallTime, info.lastUpdateTime)
        if (answer == Answer.FIRST_INSTALL) markSeen(prefs, news)
        return answer == Answer.SHOW
    }

    fun markSeen(prefs: SharedPreferences, news: Int) = prefs.edit().putInt(KEY, news).apply()

    fun answer(seen: Int, news: Int, firstInstallTime: Long, lastUpdateTime: Long): Answer = when {
        seen >= news -> Answer.SEEN
        firstInstallTime == lastUpdateTime -> Answer.FIRST_INSTALL
        else -> Answer.SHOW
    }
}
