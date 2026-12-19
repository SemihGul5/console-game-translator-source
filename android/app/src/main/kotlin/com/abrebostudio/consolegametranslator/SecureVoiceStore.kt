package com.abrebostudio.consolegametranslator

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted voice packs on this phone (docs/seslendirme/guvenli-paket.tr.md, "İstemci"): Dart downloads
 * and checks the files into [root]/<packId>/ (no backup), gets the pack key from the server and hands it here.
 * The key is kept encrypted with an Android Keystore key that never leaves the device; recordings are
 * decrypted in memory only.
 */
internal object SecureVoiceStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val WRAP_ALIAS = "voice_pack_keys_v1"
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val PACK_ID = Regex("""^[a-z0-9][a-z0-9-]{0,63}\.[a-z]{2,8}\.voice\.[0-9a-f]{16}$""")

    fun isValidPackId(packId: String?): Boolean = packId != null && PACK_ID.matches(packId)

    /** noBackupFilesDir/voices: not in backups, kept across app updates. */
    fun root(context: Context): File = File(context.noBackupFilesDir, "voices").apply { mkdirs() }

    fun packDir(context: Context, packId: String): File {
        require(isValidPackId(packId)) { "invalid voice pack id" }
        return File(root(context), packId)
    }

    private fun keyFile(context: Context, packId: String): File {
        require(isValidPackId(packId)) { "invalid voice pack id" }
        return File(File(root(context), ".keys").apply { mkdirs() }, "$packId.key")
    }

    private fun wrapKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(WRAP_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(WRAP_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    /** Keeps [key] (32 bytes) for [packId], encrypted with the Keystore key. */
    fun storeKey(context: Context, packId: String, key: ByteArray) {
        require(key.size == 32) { "voice pack key must be 32 bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrapKey())
        cipher.updateAAD(packId.toByteArray(Charsets.UTF_8))
        val sealed = cipher.iv + cipher.doFinal(key)
        val file = keyFile(context, packId)
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeBytes(sealed)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IllegalStateException("voice pack key could not be saved")
        }
    }

    /** [packId]'s key, or null when none is kept (or the Keystore key is gone). */
    fun loadKey(context: Context, packId: String): ByteArray? = runCatching {
        val sealed = keyFile(context, packId).takeIf(File::isFile)?.readBytes() ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
        cipher.updateAAD(packId.toByteArray(Charsets.UTF_8))
        cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }.getOrNull()

    fun hasKey(context: Context, packId: String): Boolean = loadKey(context, packId) != null

    /** Forgets [packId]'s key; every key when null (Premium ended). */
    fun deleteKey(context: Context, packId: String?) {
        if (packId == null) {
            File(root(context), ".keys").listFiles()?.forEach(File::delete)
        } else {
            keyFile(context, packId).delete()
        }
    }

    /** A record of the pack (guvenli-paket.tr.md): nonce (12) | AES-256-GCM ciphertext + tag (16), AAD packId. */
    fun decrypt(key: ByteArray, packId: String, record: ByteArray): ByteArray {
        require(record.size > NONCE_BYTES + TAG_BITS / 8) { "voice pack record too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, record, 0, NONCE_BYTES))
        cipher.updateAAD(packId.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(record, NONCE_BYTES, record.size - NONCE_BYTES)
    }

    /** The pack ready to play: the key and the decrypted index. Null when any is missing or does not open. */
    class Opened(val packId: String, val dir: File, val key: ByteArray, val pack: VoicePack) {
        /** [clip]'s recording (an Ogg/Opus file) decrypted in memory; never written to disk. */
        fun recording(clip: VoiceClip): ByteArray {
            val record = ByteArray(clip.length)
            RandomAccessFile(File(dir, VoicePack.partFileName(clip.part)), "r").use { file ->
                require(clip.offset + clip.length <= file.length()) { "voice pack record outside its part" }
                file.seek(clip.offset)
                file.readFully(record)
            }
            return decrypt(key, packId, record)
        }
    }

    fun open(context: Context, packId: String): Opened? = runCatching {
        val dir = packDir(context, packId)
        val key = loadKey(context, packId) ?: return null
        val index = File(dir, "index.bin").takeIf(File::isFile)?.readBytes() ?: return null
        val json = decrypt(key, packId, index).toString(Charsets.UTF_8)
        Opened(packId, dir, key, VoicePack.parse(json, packId))
    }.getOrNull()
}
