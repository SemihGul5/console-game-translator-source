package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.dataWithBytes
import platform.Foundation.writeToFile
import kotlin.test.*

/** The iOS pack reader keeps the Android reader's names, limits and checks (GameTranslationPackFile.kt). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosGamePackFileTest {
    private val root = NSTemporaryDirectory() + "game_catalog_test_" + systemNanoTime()

    @BeforeTest fun makeRoot() {
        NSFileManager.defaultManager.createDirectoryAtPath(root, true, null, null)
    }

    @AfterTest fun removeRoot() {
        NSFileManager.defaultManager.removeItemAtPath(root, null)
    }

    private fun write(name: String, bytes: ByteArray): String {
        val path = "$root/$name"
        val data = bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.toULong()) }
        assertTrue(data.writeToFile(path, true))
        return path
    }

    private fun base64(text: String): ByteArray {
        val data = NSData.create(base64EncodedString = text, options = 0u)!!
        return ByteArray(data.length.toInt()).also { out ->
            out.usePinned { platform.posix.memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }

    private fun failure(block: () -> Unit): String = assertFailsWith<IllegalArgumentException> { block() }.message!!

    @Test fun aPlainPackIsReadAndParsed() {
        val path = write("pack-$PLAIN_SHA.json", PACK.encodeToByteArray())
        val json = IosGameTranslationPackFile.readJson(root, path, PLAIN_SHA, PACK.encodeToByteArray().size.toLong())
        assertEquals(PACK, json)
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        assertEquals(2, memory.entryCount)
        assertEquals("Para nerede?", memory.find("Where is the money?")?.target)
    }

    @Test fun aGzipPackIsHashedAsDownloadedAndExpanded() {
        val gz = base64(PACK_GZ)
        assertEquals(GZ_SHA, IosGameTranslationPackFile.sha256Hex(gz))
        val path = write("pack-$GZ_SHA.json.gz", gz)
        assertEquals(PACK, IosGameTranslationPackFile.readJson(root, path, GZ_SHA, gz.size.toLong()))
    }

    @Test fun aChangedOrMisnamedFileIsRefused() {
        val bytes = PACK.encodeToByteArray()
        val path = write("pack-$PLAIN_SHA.json", bytes)
        assertEquals("Oyun çeviri dosyası bulunamadı veya boyutu değişmiş.",
            failure { IosGameTranslationPackFile.readJson(root, path, PLAIN_SHA, bytes.size + 1L) })
        val other = "0".repeat(64)
        val renamed = write("pack-$other.json", bytes)
        assertEquals("Oyun çeviri dosyası doğrulanamadı.",
            failure { IosGameTranslationPackFile.readJson(root, renamed, other, bytes.size.toLong()) })
        val wrongName = write("game.json", bytes)
        assertEquals("Oyun çeviri dosyası bulunamadı veya boyutu değişmiş.",
            failure { IosGameTranslationPackFile.readJson(root, wrongName, PLAIN_SHA, bytes.size.toLong()) })
        assertEquals("Oyun çeviri dosyası bilgileri geçersiz.",
            failure { IosGameTranslationPackFile.readJson(root, path, "ABC", bytes.size.toLong()) })
    }

    @Test fun aFileOutsideTheCacheIsRefused() {
        val outside = NSTemporaryDirectory() + "pack-$PLAIN_SHA.json"
        val bytes = PACK.encodeToByteArray()
        bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.toULong()) }.writeToFile(outside, true)
        try {
            assertEquals("Oyun çeviri dosyası bulunamadı veya boyutu değişmiş.",
                failure { IosGameTranslationPackFile.readJson(root, outside, PLAIN_SHA, bytes.size.toLong()) })
            assertEquals("Oyun çeviri dosyası bulunamadı veya boyutu değişmiş.",
                failure { IosGameTranslationPackFile.readJson(root, "$root/../pack-$PLAIN_SHA.json", PLAIN_SHA, bytes.size.toLong()) })
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(outside, null)
        }
    }

    @Test fun anExpandedPackOverTheLimitIsRefused() {
        val gz = base64(BOMB_GZ)
        val sha = IosGameTranslationPackFile.sha256Hex(gz)
        val path = write("pack-$sha.json.gz", gz)
        // 300 000 spaces against a 100 000-byte limit (the real one is 64 MiB).
        assertEquals("Açılmış oyun çeviri dosyası 64 MiB sınırını aşıyor.",
            failure { IosGameTranslationPackFile.readJson(root, path, sha, gz.size.toLong(), maxExpandedBytes = 100_000) })
        assertEquals(300_000, IosGameTranslationPackFile.readJson(root, path, sha, gz.size.toLong()).length)
    }

    @Test fun aTruncatedGzipIsRefused() {
        val gz = base64(PACK_GZ).copyOf(100)
        val sha = IosGameTranslationPackFile.sha256Hex(gz)
        val path = write("pack-$sha.json.gz", gz)
        assertEquals("Oyun çeviri dosyası eksik veya bozuk.",
            failure { IosGameTranslationPackFile.readJson(root, path, sha, gz.size.toLong()) })
    }

    @Test fun theCacheKeepsTwoGamesAndForgetsByLanguage() {
        val cache = GameMemoryCache()
        fun memory(game: String) = GameTranslationMemory.parse(game, "en", "tr", PACK)
        val a = GameMemoryKey("a", "en", "tr", "1")
        val b = GameMemoryKey("b", "en", "tr", "1")
        val c = GameMemoryKey("c", "en", "tr", "1")
        cache.put(a, memory("a"))
        cache.put(b, memory("b"))
        assertNotNull(cache.get(a)) // a is now the most recent; b goes first.
        cache.put(c, memory("c"))
        assertNull(cache.get(b))
        assertNotNull(cache.get(a))
        cache.removeGame("c", target = "de")
        assertNotNull(cache.get(c))
        cache.removeGame("c", target = "tr")
        assertNull(cache.get(c))
        assertFailsWith<IllegalArgumentException> { cache.put(GameMemoryKey("a", "en", "de", "1"), memory("a")) }
    }

    private companion object {
        const val PACK = """{"game":"test-game","source":"en","target":"tr","entries":[{"id":"1","english":"Where is the money?","turkish":"Para nerede?"},{"id":"2","english":"Get in the car.","turkish":"Arabaya bin."}]}"""
        const val PLAIN_SHA = "4506d892a69fda0deba3e6c598a8be1834937bdb526811c48eb6e047fd4ce836"
        const val PACK_GZ = "H4sIAAAAAAAC/1WMsQ7CMAxEf8XyXCrB2KViYmVjQAxuayUR1JUcd6iq/DtJYOnmd3d+OzqaGTs0jnaqd4NxWXUsIUsmI3VsZaKZWEwDR+yeO4Ypp+cauk+IPtPDszKECOYZ5kV464ti1fevv5MSSN5M3GNq/o7LwXFjgyDVMJK2h/+r0kAbwRCkxfRKX8Z4oFbAAAAA"
        const val GZ_SHA = "46cef7c9ac75cf19d88a546b60ab87a4a7a8fed4629497790a02cecf9fc63a6a"
        const val BOMB_GZ = "H4sIAAAAAAAC/+3BAQ0AAADCoCrvn9IeDigAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAPgx3yofVOCTBAA="
    }
}
