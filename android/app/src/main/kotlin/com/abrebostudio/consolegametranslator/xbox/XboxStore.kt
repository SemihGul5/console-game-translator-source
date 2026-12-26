package com.abrebostudio.consolegametranslator.xbox

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * What the app keeps for the Xbox, apart from everything of the PS5: the Microsoft sign-in (encrypted with a key of the
 * device, never in backups) and the chosen console.
 */
internal class XboxStore(context: Context) {
    private val prefs = context.getSharedPreferences("xbox_remote_play", Context.MODE_PRIVATE)
    private val file = AtomicFile(File(context.noBackupFilesDir, "xbox_sign_in"))

    /** The Xbox tab is the chosen one: translation starts on the Xbox. */
    var selected: Boolean
        get() = prefs.getBoolean("selected", false)
        set(value) = prefs.edit().putBoolean("selected", value).apply()
    var console: XboxConsole?
        get() = XboxConsole.fromJson(prefs.getString("console", null))
        set(value) = prefs.edit().putString("console", value?.toJson()).apply()
    /** The Xbox account's fixed number; only its digest leaves the phone (free trial). */
    var xuid: String?
        get() = prefs.getString("xuid", null)
        set(value) = prefs.edit().putString("xuid", value).apply()
    var openSession: String?
        get() = prefs.getString("open_session", null)
        set(value) = prefs.edit().putString("open_session", value).apply()
    var playAudio: Boolean
        get() = prefs.getBoolean("play_audio", true)
        set(value) = prefs.edit().putBoolean("play_audio", value).apply()
    /** The remote switch (Firestore appConfig/freeTrial, `xboxEnabled`), as last read. */
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()

    @Synchronized fun userToken(): XboxUserToken? {
        if (!file.baseFile.exists()) return null
        // An unreadable key store asks for a new sign-in instead of failing.
        return runCatching {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            XboxUserToken.parse(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        }.getOrNull()
    }

    @Synchronized fun saveUserToken(token: XboxUserToken?) {
        if (token == null) { file.delete(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val bytes = cipher.iv + cipher.doFinal(token.serialize().toByteArray(Charsets.UTF_8))
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private companion object { const val ALIAS = "gametranslate.xbox.sign_in" }
}
