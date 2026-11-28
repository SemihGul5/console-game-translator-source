package com.abrebostudio.consolegametranslator

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

/**
 * One free trial per PSN account, phone and (when known) PS5. Only SHA-256
 * digests leave the device. Firestore rules make every digest create-only,
 * so a fresh Google account on the same console/phone cannot start a new trial.
 */
internal data class TrialClaims(val psn: String?, val device: String?, val console: String?) {
    val all: List<String> get() = listOfNotNull(psn, device, console).distinct()
    /** Rules require the PSN claim; Remote Play cannot connect without that account. */
    val canStart: Boolean get() = psn != null

    companion object {
        private const val DOMAIN = "cgt-trial-claim-v1"
        // Android 2.2 era devices reported this constant for every phone.
        private const val BROKEN_ANDROID_ID = "9774d56d682e549c"
        val NONE = TrialClaims(null, null, null)

        fun digest(kind: String, value: ByteArray): String = MessageDigest.getInstance("SHA-256").run {
            update("$DOMAIN|$kind|".toByteArray(Charsets.UTF_8))
            update(value)
            digest().joinToString("") { "%02x".format(it) }
        }

        @SuppressLint("HardwareIds") // Used only to stop repeated free trials (fraud prevention).
        fun collect(context: Context): TrialClaims {
            val store = RegisteredConsoleStore(context)
            val psn = runCatching { store.loadAccountId() }.getOrNull()
                ?.takeIf { it.size == 8 }?.let { digest("psn", it) }
            val console = runCatching { store.load()?.serverMac }.getOrNull()
                ?.takeIf { mac -> mac.size == 6 && mac.any { it != 0.toByte() } }?.let { digest("ps5", it) }
            val device = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull()?.trim()?.lowercase()
                ?.takeIf { it.isNotEmpty() && it != BROKEN_ANDROID_ID }
                ?.let { digest("android", it.toByteArray(Charsets.UTF_8)) }
            return TrialClaims(psn, device, console)
        }
    }
}
