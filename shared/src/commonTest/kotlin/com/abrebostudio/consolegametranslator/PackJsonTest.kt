package com.abrebostudio.consolegametranslator

import kotlin.test.*

/**
 * The pack reader through [GameTranslationMemory.parse]. On Android these run on Gson, on iOS on the Kotlin
 * reader: the same expectations on both keep the two readers in step.
 */
class PackJsonTest {
    private fun pack(extra: String = "", entries: String = DEFAULT_ENTRIES) =
        """{"schemaVersion":2,"game":"test-game","source":"en","target":"tr"$extra,"entries":$entries}"""

    private fun failure(json: String): String =
        assertFailsWith<IllegalArgumentException> { GameTranslationMemory.parse("test-game", "en", "tr", json) }.message!!

    @Test fun readsEscapesNumbersAndALeadingByteOrderMark() {
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", "﻿" + pack(entries = """[
            {"id":"1","sourceText":"Say \"hi\" \/ wave!","targetText":"Çık\tşimdi","chapter":12,"kind":true},
            {"id":"2","sourceText":"Line\nbreak here, please.","targetText":"Satır sonu.","speaker":null,"extra":[1,{"a":[]}]}
        ]"""))
        assertEquals(2, memory.entryCount)
        val match = assertNotNull(memory.find("Say \"hi\" / wave!"))
        assertEquals("Çık\tşimdi", match.target)
        assertEquals("12", match.chapter)
        assertEquals("true", match.kind)
        assertEquals("Satır sonu.", memory.find("Line break here, please.")?.target)
    }

    @Test fun keepsTheGameProfileAsGsonPrintsIt() {
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", pack(
            extra = ""","gameProfile": { "name" : "A \"q\" / bç\u2028", "n" : [1, 2.50, -0, 1e3, 12345678901234567890],
                "flags":{"t":true,"f":false,"x":null}, "empty":{}, "list":[] }"""))
        // Gson's JsonWriter escapes U+2028 and U+2029, not "/" or non-ASCII letters.
        assertEquals("""{"name":"A \"q\" / bç""" + "\\u2028" + """","n":[1,2.50,-0,1e3,12345678901234567890],""" +
            """"flags":{"t":true,"f":false,"x":null},"empty":{},"list":[]}""", memory.gameProfileJson)
    }

    @Test fun numbersKeepTheirLiteralTextForTheSchemaVersion() {
        assertEquals("Oyun JSON schemaVersion geçersiz.", failure(pack().replace("\"schemaVersion\":2", "\"schemaVersion\":2.0")))
        assertEquals("Oyun JSON schemaVersion geçersiz.", failure(pack().replace("\"schemaVersion\":2", "\"schemaVersion\":\"2\"")))
    }

    @Test fun cutOffJsonIsIncompleteAndBrokenJsonIsMalformed() {
        val incomplete = "Oyun JSON dosyası eksik veya yarım."
        assertEquals(incomplete, failure("""{"schemaVersion":2,"game":"test-game""""))
        assertEquals(incomplete, failure("""{"schemaVersion":2,"game""""))
        assertEquals(incomplete, failure(pack().dropLast(2)))
        assertEquals(incomplete, failure("{"))
        assertEquals(incomplete, failure(""))
        assertEquals(incomplete, failure("  "))
        for (broken in listOf(
            """{"schemaVersion":2,"game":"test""",
            """{"schemaVersion":tru,"game":"x"}""",
            """{"schemaVersion":2 "game":"x"}""",
            """{"schemaVersion":-,"game":"x"}""",
            """{"schemaVersion":2,"game":"a\qb"}""",
            """{schemaVersion:2}""",
        )) assertTrue(failure(broken).startsWith("Oyun JSON dosyası bozuk: "), broken)
    }

    @Test fun theRootAndEntriesMustHaveTheRightShape() {
        assertEquals("Oyun JSON kökü bir nesne olmalı.", failure("[]"))
        assertEquals("JSON entries[0]: nesne olmalı.", failure(pack(entries = "[1]")))
        assertEquals("Oyun JSON: entries bir liste olmalı.", failure(pack(entries = "{}")))
        assertEquals("Oyun JSON: gameProfile nesne olmalı.", failure(pack(extra = ""","gameProfile":[1]""")))
    }

    private companion object {
        const val DEFAULT_ENTRIES = """[{"id":"1","sourceText":"Come here!","targetText":"Buraya gel!"}]"""
    }
}
