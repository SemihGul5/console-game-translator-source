package com.abrebostudio.consolegametranslator

/** Tells when nothing was going on for [limitMs] without a break. */
internal class IdleLimit(private val limitMs: Long) {
    private var idleSince: Long? = null

    fun reset() {
        idleSince = null
    }

    fun passed(busy: Boolean, now: Long): Boolean {
        if (busy) {
            idleSince = null
            return false
        }
        val since = idleSince ?: now.also { idleSince = it }
        return now - since >= limitMs
    }
}
