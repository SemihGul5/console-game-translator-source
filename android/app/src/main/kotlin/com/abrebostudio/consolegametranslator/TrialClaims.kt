package com.abrebostudio.consolegametranslator

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.abrebostudio.consolegametranslator.xbox.XboxStore
import java.security.MessageDigest

/**
 * One free trial per PSN or Xbox account, phone and (when known) console. Only SHA-256
 * digests leave the device. Firestore rules make every digest create-only,
 * so a fresh Google account on the same console/phone cannot start a new trial.
 */
internal data class TrialClaims(
    /** The game account: PSN, or on the Xbox (Beta) the Xbox account. Firestore calls the field `psnClaim` for both. */
    val psn: String?, val device: String?, val console: String?) {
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

        // Hardware ID: used only to stop repeated free trials (fraud prevention).
        fun collect(context: Context): TrialClaims {
            val xbox = XboxStore(context)
            if (xbox.selected && xbox.enabled) return forXbox(xbox.xuid, xbox.console?.id, device(context))
            val store = RegisteredConsoleStore(context)
            val psn = runCatching { store.loadAccountId() }.getOrNull()
                ?.takeIf { it.size == 8 }?.let { digest("psn", it) }
            val console = runCatching { store.load()?.serverMac }.getOrNull()
                ?.takeIf { mac -> mac.size == 6 && mac.any { it != 0.toByte() } }?.let { digest("ps5", it) }
            return TrialClaims(psn, device(context), console)
        }

        /** The phone's digest is the PS5's too: changing the console does not grant another trial. */
        fun forXbox(account: String?, console: String?, device: String?) = TrialClaims(
            account?.let { digest("xbox", it.toByteArray(Charsets.UTF_8)) },
            device,
            console?.let { digest("xbox-console", it.toByteArray(Charsets.UTF_8)) },
        )

        @SuppressLint("HardwareIds")
        private fun device(context: Context): String? = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim()?.lowercase()
            ?.takeIf { it.isNotEmpty() && it != BROKEN_ANDROID_ID }
            ?.let { digest("android", it.toByteArray(Charsets.UTF_8)) }
    }
}
