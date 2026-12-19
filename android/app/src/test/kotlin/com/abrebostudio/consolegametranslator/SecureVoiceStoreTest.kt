package com.abrebostudio.consolegametranslator

import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pack format of server/game-catalog/src/secure-pack.mjs, sealed here with a made-up key. */
class SecureVoiceStoreTest {
    private val packId = "alan-wake-2.tr.voice.0123456789abcdef"
    private val key = ByteArray(32) { it.toByte() }

    private fun seal(plain: ByteArray, aad: String = packId): ByteArray {
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return nonce + cipher.doFinal(plain)
    }

    @Test fun aRecordOpensWithItsKeyAndPackOnly() {
        val ogg = "OggS fake opus".toByteArray()
        val record = seal(ogg)
        assertArrayEquals(ogg, SecureVoiceStore.decrypt(key, packId, record))
        // Another pack's id (the AAD), a changed byte or another key: refused, never garbage audio.
        assertThrows(AEADBadTagException::class.java) {
            SecureVoiceStore.decrypt(key, "alan-wake-2.tr.voice.ffffffffffffffff", record)
        }
        val tampered = record.copyOf().also { it[20] = (it[20] + 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { SecureVoiceStore.decrypt(key, packId, tampered) }
        assertThrows(AEADBadTagException::class.java) { SecureVoiceStore.decrypt(ByteArray(32), packId, record) }
        assertThrows(IllegalArgumentException::class.java) { SecureVoiceStore.decrypt(key, packId, ByteArray(20)) }
    }

    @Test fun theIndexOpensAndARecordIsReadFromItsPart() {
        val first = "OggS first line".toByteArray()
        val second = "OggS second line".toByteArray()
        val sealedFirst = seal(first)
        val sealedSecond = seal(second)
        val part = sealedFirst + sealedSecond
        val index = """
            {"schemaVersion": 1, "packId": "$packId", "game": "alan-wake-2", "lang": "tr", "kind": "voice", "parts": 1,
             "entries": {"aw2:map:1:aaaaaaaaaaaa": "1111111111111111"},
             "lines": {"1111111111111111": {"p": 0, "o": 0, "n": ${sealedFirst.size}, "s": 1.2, "sp": "Alan"},
                       "2222222222222222": {"p": 0, "o": ${sealedFirst.size}, "n": ${sealedSecond.size}, "s": 1.0, "sp": "Saga"}}}
        """.trimIndent()
        val dir = Files.createTempDirectory("voices").toFile()
        try {
            File(dir, VoicePack.partFileName(0)).writeBytes(part)
            val pack = VoicePack.parse(SecureVoiceStore.decrypt(key, packId, seal(index.toByteArray())).toString(Charsets.UTF_8), packId)
            val opened = SecureVoiceStore.Opened(packId, dir, key, pack)
            assertArrayEquals(first, opened.recording(pack.clip("1111111111111111")!!))
            assertArrayEquals(second, opened.recording(pack.clip("2222222222222222")!!))
            assertEquals("1111111111111111", pack.clipsFor("aw2:map:1:aaaaaaaaaaaa", "Göle dönelim.", null)?.single()?.key)
            // A record said to lie past its part's end is refused.
            val outside = VoiceClip("x", 0, part.size.toLong() - 10, 40, 1.0, null)
            assertThrows(IllegalArgumentException::class.java) { opened.recording(outside) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun onlyAPackIdOfTheServersFormIsAccepted() {
        assertTrue(SecureVoiceStore.isValidPackId(packId))
        for (bad in listOf(null, "", "../alan-wake-2.tr.voice.0123456789abcdef", "alan-wake-2.tr.game.0123456789abcdef",
                "alan-wake-2.tr.voice.0123", "Alan.tr.voice.0123456789abcdef", "alan/wake.tr.voice.0123456789abcdef")) {
            assertFalse(bad.toString(), SecureVoiceStore.isValidPackId(bad))
        }
    }
}
