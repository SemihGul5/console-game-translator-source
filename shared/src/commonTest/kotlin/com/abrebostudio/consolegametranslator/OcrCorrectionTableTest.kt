package com.abrebostudio.consolegametranslator

import kotlin.test.*

class OcrCorrectionTableTest {
    private val json = readTestResource(OcrCorrectionTable.ASSET_PATH)
    private val table = OcrCorrectionTable.parse(json)
    private fun correct(text: String, source: String = "en", selected: Boolean = false) = table.correct(text, source, selected)

    @Test fun aSelectedGameWithoutAConfirmedLookupMissBypassesTableRules() {
        val text = "Im guessing th1s is hisroom. l'd come down and waIk."
        assertEquals(OcrCorrectionTable.Result(text), correct(text, selected = true))
        assertNotEquals(text, correct(text).text)
    }

    @Test fun aConfirmedSelectedGameMissGetsTheSameCorrectionsAsNoGame() {
        val text = "Im going to the harbour."
        assertEquals(correct(text).text, table.correct(text, "en", true, gameLookupMiss = true).text)
        assertEquals(text, table.correct(text, "en", true, gameLookupMiss = false).text)
    }

    @Test fun corruptedGlyphsAndContractionsShareOneTextBeforeAnyTranslationEngine() {
        assertEquals("I'm guessing they don't know. I'd come down. I'll call. This is all we need.",
            correct("Irn guessing they dont know. l'd come down. Ill call. Th1s is aIl we need.").text)
        assertEquals("I'd come down. I'll call. I've got this. It's all good.",
            correct("Id come down. \"ll call. l've got this. Jt's all good.").text)
        assertEquals("a drink in his room", correct("a dririk in his roorn").text)
    }

    @Test fun duplicatedPronounsAndBrokenContractionsAreRepairedInOnePass() {
        assertEquals("I'm moving. I've seen it. I'd go. I'll call.",
            correct("lI'm moving. II've seen it. Il'd go. |I'll call.").text)
        assertEquals("I'm looking at it. I'm really sure.", correct("lI'm looklng at it. II'rn reaIIy sure.").text)
        assertEquals("I'm here. I've gone. I'd go. I'll call.", correct("I' m here. I 've gone. l' d go. I' ll call.").text)
        assertEquals("We'll go. THEY'LL go. You'll go.", correct("We'Il go. THEY'1L go. You'lI go.").text)
        assertEquals("He doesn't know. She wasn't here. It isn't true. They couldn't go.",
            correct("He doesnIt know. She wasn1t here. It isnlt true. They couldnIt go.").text)
    }

    @Test fun addedVariantsKeepBoundariesNamesNumbersLanguagesAndOriginalJsonReadings() {
        val protected = "William's O'Il'm Li'm xIl'm Il'm_tag Il'm123 éIl'm 1d 2h gate 12 left not right"
        assertEquals(protected, correct(protected).text)
        val raw = "lI'm moving. We'Il go. It isnIt true."
        assertEquals(raw, correct(raw, selected = true).text)
        for (language in listOf("tr", "ar", "id", "th", "ru", "hi")) assertEquals(raw, correct(raw, language).text)
        val addresses = "https://example.com/lI'm www.we'Il.com isnIt@example.com"
        assertEquals(addresses, correct(addresses).text)
        assertEquals("IsnIt is a name. WasnIt is listed.", correct("IsnIt is a name. WasnIt is listed.").text)
        assertEquals("I'm not going. I am going. We'll wait. Well wait. We're ready. Were ready.",
            correct("lI'm not going. I am going. We'Il wait. Well wait. We're ready. Were ready.").text)
    }

    @Test fun furtherWordAndJoinedPhraseVariantsUseTheirRequiredNeighbours() {
        assertEquals("I remember. We understand. You believe. I listen. We follow.",
            correct("I rememher. We understancl. You beIieve. I Iisten. We foIlow.").text)
        assertEquals("I'm moving. It is important. A minute. The problem.",
            correct("lI'm movlng. It is irnportant. A rninute. The probIem.").text)
        assertEquals("We need to go. I want to wait. I'm going to leave. Don't worry about it.",
            correct("We needto go. I wantto wait. I'm goingto leave. Donttworry aboutit.").text)
        assertEquals("inthe code onthe label alot later", correct("inthe code onthe label alot later").text)
        assertEquals("in the room, on the road, a lot of trouble", correct("inthe room, onthe road, alot of trouble").text)
        assertEquals("Rememher is a name. Corning is a company. The Corning Museum. Gate 12, not 13.",
            correct("Rememher is a name. Corning is a company. The Corning Museum. Gate 12, not 13.").text)
        val text = "I rememher. We needto go. Donttworry aboutit."
        assertEquals(text, correct(text, selected = true).text)
        assertEquals(text, correct(text, source = "tr").text)
    }

    @Test fun ambiguousRealWordsNeedTheWhitelistedContext() {
        assertEquals("I'll call you. I'd come down.", correct("Ill call you. Id come down.").text)
        assertEquals("Ill patients need help. Read the Id field.", correct("Ill patients need help. Read the Id field.").text)
        assertEquals("I can't wait. They won't go.", correct("I cant wait. They wont go.").text)
        assertEquals("The cant is visible. He is wont to wait.", correct("The cant is visible. He is wont to wait.").text)
        assertEquals("I don't have a drink.", correct("Idont have a dririk.").text)
        assertEquals("Dririk named ship", correct("Dririk named ship").text)
    }

    @Test fun namesValidWordsNegationDirectionsAndQuantitiesAreNotGuessed() {
        val text = "Jacgueline and Jaccueline were well. The shell is hot, not cold. " +
            "Turn left, not right; meet at gate 12. An ill person and an ID card. Hell, it's fine."
        assertEquals(OcrCorrectionTable.Result(text), correct(text))
    }

    @Test fun wholeWordBoundariesKeepIdentifiersAndOtherWordsIntact() {
        val text = "notth1s th1s_extra th1s123 éth1s th1s\u0301 TH1S 001 12:30 -5.0"
        assertEquals(text, correct(text).text)
        assertEquals("this, (this)!", correct("th1s, (th1s)!").text)
    }

    @Test fun urlsAndEmailAddressesAreNeverRewritten() {
        val text = "https://example.com/th1s?value=waIk www.th1s.com th1s@example.com + th1s"
        assertEquals("https://example.com/th1s?value=waIk www.th1s.com th1s@example.com + this", correct(text).text)
    }

    @Test fun languageSelectionAndCurlyApostrophesDoNotAlterUnrelatedText() {
        val text = "l’m sure. We’re ready."
        assertEquals("I'm sure. We’re ready.", correct(text, "en-US").text)
        for (language in listOf("tr", "ar", "id", "th", "ru", "hi")) assertEquals(text, correct(text, language).text)
        assertEquals(text, OcrCorrectionTable.EMPTY.correct(text, "en", false).text)
    }

    @Test fun optionalCaseFoldingPreservesSentenceAndUppercaseStyle() {
        assertEquals("Don't worry. DON'T worry. don't worry.", correct("Dont worry. DONT worry. dont worry.").text)
        assertEquals("we'll were well shell hell its", correct("we'll were well shell hell its").text)
    }

    @Test fun everyBundledVariantWorksWithItsContextAndTheResultIsIdempotent() {
        val rules = (parseJsonObject(json)["languages"] as Map<*, *>)["en"] as List<*>
        var variants = 0
        for (index in rules.indices) {
            val row = rules[index] as Map<*, *>
            val prefix = (row["previous"] as List<*>?)?.get(0)?.let { "$it " } ?: ""
            val suffix = (row["next"] as List<*>?)?.get(0)?.let { " $it" } ?: ""
            val from = row["from"] as List<*>
            for (variant in from.indices) {
                val input = prefix + from[variant] + suffix
                val expected = prefix + row["to"] + suffix
                val result = correct(input)
                assertEquals(expected, result.text, "Rule ${row["id"]} variant $variant")
                assertEquals(result.text, correct(result.text).text, "Rule ${row["id"]} cascaded")
                variants++
            }
        }
        assertTrue(rules.size >= 100 && variants >= 200, "Include likely errors beyond one recording")
    }

    @Test fun matchingUsesLiteralStringsAndNeverCascadesWithinOneReading() {
        val literal = parseRules("""{"id":"literal","from":["a+b"],"to":"sum"}""")
        assertEquals("aaab sum", literal.correct("aaab a+b", "en", false).text)
        val chained = parseRules("""{"id":"one","from":["th1s"],"to":"this"},
            {"id":"two","from":["this"],"to":"that"}""")
        assertEquals("this", chained.correct("th1s", "en", false).text)
    }

    @Test fun completeContractionsAreRepairedWithoutReplacingAFragmentInsideAnotherWord() {
        assertEquals("I'll call you. I'll call you.", correct("I'Ill call you. 'Ill call you.").text)
        assertEquals("He said 'I'll call you.'", correct("He said 'Ill call you.'").text)
        assertEquals("D'Ill call you. th1s's name", correct("D'Ill call you. th1s's name").text)
        assertEquals("I'd come down. I'll call.", correct("1d come down. lIl call.").text)
        assertEquals("1d wait, 1d 2h, 1d time", correct("1d wait, 1d 2h, 1d time").text)
    }

    @Test fun followupMissingLettersAndJoinedWordsNeedTheirListedContext() {
        assertEquals("I'm guessing they don't have many people. I liked looking at it.",
            correct("Imguessíng they donlt haye many people. I liked ooking at it.").text)
        assertEquals("I'm guessing they will come.", correct("Im guessíng they will come.").text)
        assertEquals("I'm guessing", correct("Irm guessing").text)
        assertEquals("Haye and Wooking are names. and don't go.", correct("Haye and Wooking are names. and don't go.").text)
    }

    @Test fun followupGameplayRepairsTheActualInputsThatProducedDamagedModelPrompts() {
        val rows = parseJsonArray(readTestResource("ocr-corrections-2026-11-16-followup.json"))
        val rawReadings = mutableSetOf<String>()
        val outputReadings = mutableSetOf<String>()
        var changed = 0
        var timers = 0
        for (index in rows.indices) {
            val row = rows[index] as Map<*, *>
            if ((row["text"] as String).isBlank()) continue
            val raw = row["raw"] as String
            assertEquals(raw, correct(raw, selected = true).text)
            if (isStandaloneOcrTimer(raw)) { timers++; continue }
            val result = correct(raw)
            rawReadings.add(raw); outputReadings.add(result.text)
            if (result.replacements > 0) changed++
            assertEquals(result.text, correct(result.text).text)
        }
        assertEquals(1, timers)
        assertTrue(changed >= 100)
        assertTrue(outputReadings.size < rawReadings.size)
        println("Followup OCR correction replay: changed=$changed uniqueRaw=${rawReadings.size} uniqueOutput=${outputReadings.size} timersRejected=$timers")
    }

    @Test fun badTablesAreRejectedInsteadOfSilentlyGuessingFieldMeanings() {
        val invalid = listOf(
            """{"version":2,"languages":{"en":[]}}""",
            """{"version":1,"languages":{"english":[]}}""",
            """{"version":1,"languages":{"en":[]}}""",
            """{"version":1,"language":{"en":[]}}""",
        )
        invalid.forEach { expectRejected { OcrCorrectionTable.parse(it) } }
        for (row in listOf(
            """{"id":"a","from":["x"],"to":"y","nexxt":["call"]}""",
            """{"id":"a","from":["x"],"to":"y","next":[]}""",
            """{"id":"a","from":["x"],"to":"y","caseSensitive":"false"}""",
            """{"id":"a","from":["x"],"to":"x"}""",
            """{"id":"a","from":[" x"],"to":"y"}""",
        )) expectRejected { parseRules(row) }
    }

    @Test fun overlappingVariantsAndDuplicateIdsFailValidation() {
        expectRejected { parseRules("""{"id":"a","from":["dont","Dont"],"to":"don't","caseSensitive":false}""") }
        expectRejected { parseRules("""{"id":"a","from":["x"],"to":"y"},{"id":"a","from":["z"],"to":"y"}""") }
        expectRejected { parseRules("""{"id":"a","from":["dont"],"to":"don't","caseSensitive":false},
            {"id":"b","from":["Dont"],"to":"Don't"}""") }
    }

    @Test fun malformedOrOversizedInputsDoNotCreateUnboundedWork() {
        val large = "th1s ".repeat(2_000)
        assertEquals(large, correct(large).text)
        assertEquals(OcrCorrectionTable.Result(""), correct(""))
        expectRejected { OcrCorrectionTable.parse(" ".repeat(262_145)) }
    }

    @Test fun gameplayVariantsBecomeMoreConsistentWithoutTouchingSelectedGameReadings() {
        val rows = parseJsonArray(readTestResource("ocr-corrections-2026-11-16.json"))
        val before = mutableSetOf<String>()
        val after = mutableSetOf<String>()
        var changed = 0
        for (index in rows.indices) {
            val text = (rows[index] as Map<*, *>)["text"] as String
            if (text.isEmpty()) continue
            val result = correct(text)
            before.add(text); after.add(result.text)
            if (result.replacements > 0) changed++
            assertEquals(text, correct(text, selected = true).text)
            assertEquals(result.text, correct(result.text).text)
        }
        println("OCR correction replay: readingsChanged=$changed uniqueBefore=${before.size} uniqueAfter=${after.size}")
        assertTrue(changed >= 100, "Observed OCR errors should be repaired")
        assertTrue(after.size < before.size, "Do not create additional spellings")
    }

    private fun parseRules(rows: String) = OcrCorrectionTable.parse("""{"version":1,"languages":{"en":[$rows]}}""")
    // Before the move org.json's JSONException could also reject a table; every rejection is now IllegalArgumentException.
    private fun expectRejected(block: () -> Unit) {
        assertFailsWith<IllegalArgumentException>("Invalid OCR table accepted") { block() }
    }
}
