package com.abrebostudio.consolegametranslator

/** "Your free trial is ending": due once per trial, in its last [NOTICE_MS] while translation runs. */
class TrialEndingNotice {
    private var noticedExpiresAtMs: Long? = null

    /** The whole minutes left when the notice is due now, otherwise null. */
    fun take(expiresAtMs: Long?, remainingMs: Long): Int? {
        if (expiresAtMs == null || expiresAtMs == noticedExpiresAtMs) return null
        // In the last minute the message that it ended follows anyway.
        if (remainingMs !in MINUTE_MS..NOTICE_MS) return null
        noticedExpiresAtMs = expiresAtMs
        return ((remainingMs + MINUTE_MS - 1) / MINUTE_MS).toInt()
    }

    companion object {
        private const val MINUTE_MS = 60_000L
        const val NOTICE_MS = 10 * MINUTE_MS
    }
}
