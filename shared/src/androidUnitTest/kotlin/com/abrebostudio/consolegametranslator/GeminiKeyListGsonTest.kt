package com.abrebostudio.consolegametranslator

import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlin.random.Random
import kotlin.test.*

/**
 * GeminiKeyList moved to the shared module (3e-4) and writes its payload without Gson: on Android the encrypted
 * payload must stay byte for byte what `Gson().toJson(keys)` wrote, and read back as Gson read it.
 */
class GeminiKeyListGsonTest {
    @Test fun theStoredPayloadIsGsonsForEveryPossibleKey() {
        val random = Random(34)
        val printable = (33..126).map { it.toChar() }
        repeat(3_000) {
            val keys = List(1 + random.nextInt(GeminiKeyList.MAX_KEYS)) {
                String(CharArray(1 + random.nextInt(40)) { printable[random.nextInt(printable.size)] })
            }.distinct()
            val payload = GeminiKeyList.encode(keys)
            assertEquals(Gson().toJson(keys), payload, "$keys")
            assertEquals(JsonParser.parseString(payload).asJsonArray.map { it.asString }, GeminiKeyList.decode(payload))
        }
    }

    @Test fun anyCharacterIsEscapedAsGsonDoes() {
        for (code in 0..0xFFFF) {
            val text = "a${code.toChar()}b"
            assertEquals(Gson().toJson(text), GeminiKeyList.gsonString(text), "U+${code.toString(16)}")
        }
    }
}
