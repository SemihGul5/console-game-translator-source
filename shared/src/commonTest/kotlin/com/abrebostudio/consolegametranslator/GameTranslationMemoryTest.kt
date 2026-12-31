package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

class GameTranslationMemoryTest {
    @Test fun newFormatMatchesEnglishToThaiIndonesianAndArabic() {
        for ((target, text) in mapOf("th" to "มานี่!", "id" to "Kemarilah!", "ar" to "تعال إلى هنا!")) {
            val json = json(mapOf("schemaVersion" to 2, "game" to "test-game", "source" to "en", "target" to target,
                "entries" to listOf(mapOf("id" to "1", "sourceText" to "Come here!", "targetText" to text))))
            val memory = GameTranslationMemory.parse("test-game", "en", target, json)
            assertEquals(text, memory.find("Come here!")?.target)
            try {
                GameTranslationMemory.parse("test-game", "en", "tr", json)
                fail("wrong target accepted")
            } catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun aStrokeReadForThePronounFindsTheExactLine() {
        val memory = memory("Get my money right, you know how I do." to "Bilirsin beni.", "I'm coming with you." to "Seninle geliyorum.",
            "Stop the car right now." to "Arabayı hemen durdur.")
        memory.warmUp()
        assertEquals("exact", memory.find("Get my money right, you know how | do.")?.matchType)
        assertEquals("Seninle geliyorum.", memory.findExact("|'m coming with you.")?.target)
        // Any other stroke is still a speck, not the pronoun.
        assertEquals("Arabayı hemen durdur.", memory.find("Stop the | car right now.")?.target)
    }

    @Test fun oneCompletelyUnreadableWordUsesUniqueSurroundingJsonContext() {
        val memory = memory("Please open the northern gate." to "Lütfen kuzey kapısını aç.")
        val match = requireNotNull(memory.find("Please open the qzxvzz gate."))
        assertEquals("Lütfen kuzey kapısını aç.", match.target)
        assertEquals("one_word_context", match.matchType)
        val sequence = memory("We blocked in! Damn!" to "Sıkıştık! Hay aksi!")
        assertEquals("Sıkıştık! Hay aksi!", sequence.find("We blocked in! qzxvzz")?.target)
    }

    @Test fun unreadableWordCannotChooseBetweenDifferentTranslationsOrEraseMeaning() {
        val memory = memory("Place the heavy box outside." to "Ağır kutuyu dışarı koy.",
            "Place the small box outside." to "Küçük kutuyu dışarı koy.")
        assertNull(memory.find("Place the qzxvzz box outside."))
        assertNull(memory("Please do not open the gate." to "Lütfen kapıyı açma.")
            .find("Please do qzxvzz open the gate."))
        assertNull(memory("Please do not open the gate." to "Lütfen kapıyı açma.",
            "Please do always open the gate." to "Lütfen kapıyı hep aç.")
            .find("Please do qzxvzz open the gate."))
        assertNull(memory("Bring 15 boxes to the northern gate." to "Kuzey kapısına 15 kutu getir.")
            .find("Bring 16 boxes to the qzxvzz gate."))
    }

    @Test fun completelyWrongKnownWordCanUseFourExactNeighboursButCannotGuessBetweenRows() {
        val memory = memory("Please open the northern gate." to "Lütfen kuzey kapısını aç.",
            "Coffee is ready." to "Kahve hazır.")
        assertEquals("Lütfen kuzey kapısını aç.", memory.find("Please open the coffee gate.")?.target)
        assertNull(memory("Please open the northern gate." to "Kuzey kapısını aç.",
            "Please open the southern gate." to "Güney kapısını aç.",
            "Coffee is ready." to "Kahve hazır.").find("Please open the coffee gate."))
        assertNull(memory("Please never open the northern gate." to "Kuzey kapısını asla açma.",
            "Coffee is ready." to "Kahve hazır.").find("Please coffee open the northern gate."))
    }

    @Test fun inlineSpeakerRowsWorkWithoutAnUnlabelledDuplicate() {
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", """{
          "game":"test-game","source":"en","target":"tr","speakers":{"Isabella":"Isabella"},
          "entries":[{"id":"1","english":"Isabella: We should leave this place.",
             "turkish":"Isabella: Buradan gitmeliyiz."}]}""")
        for (label in listOf("ISABELLA", "1sabella")) {
            val match = requireNotNull(memory.find("$label: We should leave this place."))
            assertEquals("Isabella: Buradan gitmeliyiz.", subtitleTextEvent(0, match.target, "game_memory", match)["text"])
            assertNotNull(memory.findExact("$label: We should leave this place."))
        }
    }

    @Test fun aSpeakerNameWithAnAmpersandIsALabel() {
        // GTA 6: "Kolt & Associates: Where's the doctor?" went to MLKit with the row in the pack.
        val memory = memory("Where's the doctor?" to "Doktor nerede?",
            "Keep the window down." to "Camı açık tut.",
            "Kolt & Associates" to "Kolt & Associates")
        val line = requireNotNull(memory.findQuick("Kolt & Associates: Where's the doctor?"))
        assertEquals("Doktor nerede?", line.target)
        assertEquals("Kolt & Associates", line.speaker)
        assertEquals("Camı açık tut.", memory.find("70 65 Kolt & Associates: Keep the window down.")?.target)
        assertEquals("Kolt & Associates", memory.findQuick("Kolt & Associates")?.target)
        assertEquals("Kolt & Associates", splitSpeakerLabel("Kolt & Associates: Where's the doctor?").label)
    }

    @Test fun oneRowWithTheLabelInItsTextDoesNotHideTheSpeakersOtherLines() {
        // GTA 6: "Moses: All good." is written with its label; Moses's other lines are not.
        val memory = memory("Moses: All good." to "Moses: Her şey yolunda.",
            "But you still gotta stay smart." to "Ama yine de akıllı davranmalısın.",
            "Follow Moses" to "Moses'ı takip edin")
        assertEquals("Moses: Her şey yolunda.", memory.findQuick("Moses: All good.")?.target)
        val line = requireNotNull(memory.findQuick("Moses: but you still gotta stay smart."))
        assertEquals("Ama yine de akıllı davranmalısın.", line.target)
        assertEquals("Moses", line.speaker)
        assertNotNull(memory.find("Moses: but you stil gotta stay smart."))
    }

    @Test fun engineTimingDirectivesAreNotVisibleTextOrConflictingTranslations() {
        val memory = memory("Please open [delay:-1.3]the northern gate." to "Lütfen [delay:-1.3]kuzey kapısını aç.",
            "Please open the northern gate." to "Lütfen kuzey kapısını aç.")
        assertEquals("Lütfen kuzey kapısını aç.", memory.findExact("Please open the northern gate.")?.target)
    }

    @Test fun aCachedFuzzyHitCannotMasqueradeAsAnExactOcrBlock() {
        val memory = memory("Secure northern window." to "Kuzey penceresini koru.")
        assertNotNull(memory.find("Secvre northerm windov."))
        assertNull(memory.findExact("Secvre northerm windov."))
        assertNotNull(memory.findExact("Secure northern window."))
    }

    @Test fun rootSpeakerDictionaryWorksWithoutPerEntrySpeakersAndCorrectsOcrLabels() {
        val json = """{"game":"test-game","source":"en","target":"tr",
          "speakers":{"Michael":"Michael","Trevor":"Trevor","Isabella":"Isabella"},
          "entries":[{"id":"1","english":"We should leave this place.","turkish":"Buradan gitmeliyiz."}]}"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        for ((label, canonical) in listOf("MICHAEL" to "Michael", "Trev0r" to "Trevor", "1sabella" to "Isabella")) {
            val match = requireNotNull(memory.find("$label: We should leave this place."))
            assertEquals("Buradan gitmeliyiz.", match.target)
            assertEquals(canonical, match.speaker)
        }
    }

    @Test fun aSpeakerLabelReadWithoutItsColonFindsThatSpeakersLine() {
        val json = """{"game":"test-game","source":"en","target":"tr",
          "speakers":{"Alan":"Alan","Saga":"Saga","Logan":"Logan","Mr Door":"Bay Kapı"},
          "entries":[
            {"id":"1","english":"We should head back to the lake.","turkish":"Göle dönmeliyiz.","speaker":"Alan"},
            {"id":"2","english":"Keep the light on the door.","turkish":"Işığı kapıda tut.","speaker":"Saga"},
            {"id":"3","english":"Everyone waits for the morning.","turkish":"Herkes sabahı bekler."},
            {"id":"4","english":"Welcome back to the show.","turkish":"Programa tekrar hoş geldiniz.","speaker":"Mr Door"},
            {"id":"5","english":"Right.","turkish":"Doğru."},
            {"id":"6","english":"Wake","turkish":"Uyan"}
          ]}"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        val alan = requireNotNull(memory.findExact("Alan We should head back to the lake."))
        assertEquals("Göle dönmeliyiz.", alan.target)
        assertEquals("Alan", alan.speaker)
        assertEquals("exact", alan.matchType)
        assertEquals("Bay Kapı", memory.find("Mr Door Welcome back to the show.")?.speaker)
        // A row without a speaker (the Alan Wake 2 pack has none), one word that ends a sentence.
        val saga = requireNotNull(memory.findExact("Saga Everyone waits for the morning."))
        assertEquals("Herkes sabahı bekler.", saga.target)
        assertEquals("Saga", saga.speaker)
        assertEquals("Logan", memory.findExact("Logan Right.")?.speaker)
        // The full search too, as for "Saga: …": a misread letter in the line.
        val misread = requireNotNull(memory.find("Saga Everyone waits for the mornlng."))
        assertEquals("Herkes sabahı bekler.", misread.target)
        assertEquals("Saga", misread.speaker)
        // Another speaker's line, a lower-case line or name, one word that ends no sentence: left as read.
        assertNull(memory.findExact("Alan Keep the light on the door."))
        assertNull(memory.findExact("Alan we should head back to the lake."))
        assertNull(memory.findExact("alan We should head back to the lake."))
        assertNull(memory.findExact("Alan Wake"))
        // The colon still works, and a line without any name is unchanged.
        assertEquals("Alan", memory.findExact("Alan: We should head back to the lake.")?.speaker)
        assertEquals("Herkes sabahı bekler.", memory.findExact("Everyone waits for the morning.")?.target)
    }

    @Test fun aLaterSpeakerReadWithoutTheColonStartsATurn() {
        val json = """{"game":"test-game","source":"en","target":"tr",
          "speakers":{"Alan":"Alan","Saga":"Saga"},
          "entries":[
            {"id":"1","english":"Hey, kid.","turkish":"Selam, ufaklık.","speaker":"Saga"},
            {"id":"2","english":"We should head back to the lake.","turkish":"Göle dönmeliyiz.","speaker":"Alan"}
          ]}"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        assertEquals(listOf("Hey, kid.", "Alan: We should head back to the lake."),
            memory.colonlessSpeakerTurns("Hey, kid. Alan We should head back to the lake."))
        assertEquals(listOf("Saga: Hey, kid.", "Alan: Go.", "Saga: Wait!"),
            memory.colonlessSpeakerTurns("Saga: Hey, kid. Alan Go. Saga Wait!"))
        // A sentence that only starts with a name, a colon already there, or no name: no turns.
        assertEquals(emptyList(), memory.colonlessSpeakerTurns("I'm sorry. Alan is late."))
        assertEquals(emptyList(), memory.colonlessSpeakerTurns("Hey, kid. Alan: Go."))
        assertEquals(emptyList(), memory.colonlessSpeakerTurns("Hey, kid. We should go."))
        // Both lines found: shown one under the other, each speaker's match kept for the voice pack.
        val raw = "Saga Hey, kid. Alan We should head back to the lake."
        val read = selectSubtitleSource(raw, 0.9f, memory) { SubtitleOcrRead(raw, 0.9f) }
        val match = requireNotNull(read.memoryMatch)
        assertEquals("Saga: Selam, ufaklık.\nAlan: Göle dönmeliyiz.", match.target)
        assertEquals("exact 1\nexact 2", match.turns)
    }

    @Test fun theShownSpeakersOwnRowWinsOverRowsWithoutASpeaker() {
        val json = """{"game":"test-game","source":"en","target":"tr",
          "speakers":{"Tammy":"Tammy","Saga":"Saga"},
          "entries":[
            {"id":"1","english":"Get out now!","turkish":"Hemen çık!"},
            {"id":"2","english":"Get out now!","turkish":"Hemen çık!"},
            {"id":"3","english":"Get out now!","turkish":"Hemen çık!","speaker":"Tammy"},
            {"id":"4","english":"Get out now!","turkish":"Çık dışarı!","speaker":"Tammy"}
          ]}"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        // The translation is chosen as before (most rows); the row is Tammy's own, with her recording.
        val tammy = requireNotNull(memory.find("Tammy: Get out now!"))
        assertEquals("Hemen çık!", tammy.target)
        assertEquals("3", tammy.entryId)
        // A speaker with no row of their own, or none shown: the same translation from a row without a speaker.
        val saga = requireNotNull(memory.find("Saga: Get out now!"))
        assertEquals("Hemen çık!", saga.target)
        assertTrue(saga.entryId in setOf("1", "2"))
        assertEquals("Hemen çık!", memory.find("Get out now!")?.target)
    }

    @Test fun theShownSpeakersOwnTranslationWinsOverTheCommonOne() {
        // "Luca: Andiamo." (16 Dec Mafia log): most rows say "Hadi gidelim.", Luca's own row "Andiamo." —
        // and his recording says his own.
        val json = """{"game":"test-game","source":"en","target":"tr",
          "entries":[
            {"id":"1","english":"Andiamo.","turkish":"Hadi gidelim.","speaker":"Enzo"},
            {"id":"2","english":"Andiamo.","turkish":"Hadi gidelim.","speaker":"Tino"},
            {"id":"3","english":"Andiamo.","turkish":"Andiamo.","speaker":"Luca"}
          ]}"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        val luca = requireNotNull(memory.find("Luca: Andiamo."))
        assertEquals("3", luca.entryId)
        assertEquals("Andiamo.", luca.target)
        assertEquals("exact", luca.matchType)
        assertEquals("Hadi gidelim.", memory.find("Andiamo.")?.target)
    }

    @Test fun shortCompleteJsonLinesAreImmediateButShortFuzzyGuessesRemainForbidden() {
        val memory = memory("Go!" to "Git!", "Come on!" to "Hadi!", "Yes." to "Evet.")
        assertEquals("Git!", memory.find("Go!")?.target)
        assertEquals("Hadi!", memory.find("Come on!")?.target)
        assertEquals("Evet.", memory.findExact("Yes.")?.target)
        assertNull(memory.find("G0!"))
        assertNull(memory.find("Corn on!"))
    }

    @Test fun identicalStandaloneAndAlignedSentenceOutputsAreNotFalseAmbiguities() {
        val memory = memory("We should leave now." to "Hemen gitmeliyiz.",
            "We should leave now. Get in the car." to "Hemen gitmeliyiz. Arabaya bin.")
        assertEquals("Hemen gitmeliyiz.", memory.find("We should leave now.")?.target)
    }

    @Test fun nearbySpellingsWithTheSameTurkishOutputDoNotCreateFalseFuzzyAmbiguity() {
        val memory = memory("Come here I wanna show you something." to "Buraya gel, sana bir şey göstereyim.",
            "Come here, I want to show you something." to "Buraya gel, sana bir şey göstereyim.")
        assertEquals("Buraya gel, sana bir şey göstereyim.", memory.find("Come here I wanna seow you something.")?.target)
    }

    @Test fun jsonObjectiveEntriesAreIndexedAndSpeakerMetadataSurvives() {
        val json = """{
          "game":"test-game","source":"en","target":"tr",
          "speakers":{"Sweet":"Sweet","Isabella":"Isabella"},
          "entries":[
            {"id":"objective-01","english":"Reach the old warehouse.","turkish":"Eski depoya ulaş."},
            {"id":"dialogue-01","english":"We should leave this place.","turkish":"Buradan gitmeliyiz.",
             "speaker":"Sweet","chapter":"I","kind":"dialogue"}
          ]
        }"""
        val memory = GameTranslationMemory.parse("test-game", "en", "tr", json)
        assertEquals(2, memory.entryCount)
        assertEquals("Eski depoya ulaş.", memory.find("Reach the old warehouse.")?.target)
        val dialogue = requireNotNull(memory.find("Sweet: We should leave this place."))
        assertEquals("Sweet", dialogue.speaker)
        assertEquals("dialogue-01", dialogue.entryId)
        assertEquals("I", dialogue.chapter)
        assertEquals("dialogue", dialogue.kind)
    }

    @Test fun malformedJsonEntriesCannotBeSilentlySkipped() {
        val base = mapOf("game" to "test-game", "source" to "en", "target" to "tr")
        val entry = mapOf("id" to "1", "english" to "Reach the old warehouse.", "turkish" to "Eski depoya ulaş.")
        val lastEntries = listOf(entry + ("turkish" to ""))
        for (entries in listOf(listOf(), listOf(entry, entry), listOf(entry + ("english" to 1)), lastEntries)) {
            assertFailsWith<Exception> {
                GameTranslationMemory.parse("test-game", "en", "tr", json(base + ("entries" to entries)))
            }
        }
        // As before with org.json, the pack still carries the last entries.
        assertFailsWith<Exception> {
            GameTranslationMemory.parse("test-game", "tr", "en", json(base + ("entries" to lastEntries)))
        }
    }

    private fun memory(vararg rows: Pair<String, String>): GameTranslationMemory =
        GameTranslationMemory.parse("test-game", "en", "tr", testPack(*rows))

    @Test fun aLabelIsNotSomebodyAskingTheSameWord() {
        fun label(memory: GameTranslationMemory, read: String) = memory.labelOr(memory.findExact(read) ?: memory.find(read), read)?.target
        // "FISHING" on Red Dead Redemption 2's page took Jack's "Fishing?".
        val both = memory("Fishing?" to "Balığa mı?", "Fishing" to "Balık Avı")
        assertEquals("Balık Avı", label(both, "FISHING"))
        val asked = memory("Horses?" to "At mı?", "Come here." to "Buraya gel.")
        assertNull(label(asked, "HORSES"))
        assertEquals("At mı?", label(asked, "Horses?"))
        assertEquals("Buraya gel.", label(asked, "Come here"))
    }

    @Test fun omittedNegationCannotSelectOppositeMeaning() {
        val memory = memory("You must not open the northern gate." to "Kuzey kapısını açmamalısın.")
        assertNull(memory.find("You must open the northern gate."))
        assertNotNull(memory.find("You must not open the northern gate."))
    }

    @Test fun addedNegationCannotSelectPositiveMeaning() {
        assertNull(memory("You must open the northern gate." to "Kuzey kapısını açmalısın.")
            .find("You must not open the northern gate."))
    }

    @Test fun contractionsAreProtectedEvenWhenOcrSplitsTheApostrophe() {
        val memory = memory("You don't have to stay in this room." to "Bu odada kalmak zorunda değilsin.")
        assertNull(memory.find("You do have to stay in this room."))
        assertNotNull(memory.find("You don t have to stay in this room."))
        assertNotNull(memory.find("You don’thave to stay in this room."))
        assertNotNull(memory("What about your cousin? Doesn't she take photographs?" to
            "Kuzenin ne olacak? O fotoğraf çekmiyor mu?").find("What about your cousin? Doeen't she take photographs?"))
        assertNotNull(memory("This can't be right." to "Bu doğru olamaz.").find("Thiscan’t be right."))
        assertNotNull(memory.find("You doe’t have to stay in this room."))
    }

    @Test fun changedNumbersCannotMatchButOtherOcrTyposWithTheSameNumberCan() {
        val memory = memory("Bring 15 fuel cans to the northern camp." to "Kuzey kampına 15 yakıt bidonu getir.")
        assertNull(memory.find("Bring 16 fuel cans to the northern camp."))
        assertNotNull(memory.find("Bring 15 fuel cans to the northem camp."))
    }

    @Test fun alignedSentenceNeverRevealsLaterSentences() {
        val memory = memory("Open the heavy northern gate. Wait for me at the tower." to
            "Kuzeydeki ağır kapıyı aç. Kulede beni bekle.")
        val match = requireNotNull(memory.find("Open the heavy northern gate. Wait for me"))
        assertEquals("Kuzeydeki ağır kapıyı aç.", match.target)
        assertFalse(match.target.contains("bekle"))
    }

    @Test fun aShownPartCarriesItsShareOfTheRowsTranslation() {
        // "Kuzeydeki ağır kapıyı aç." is 25 of the 43 characters of the two sentences.
        val memory = memory("Open the heavy northern gate. Wait for me at the tower." to
            "Kuzeydeki ağır kapıyı aç. Kulede beni bekle.")
        val first = requireNotNull(memory.find("Open the heavy northern gate."))
        assertEquals(0, first.segmentIndex)
        assertEquals(0.0, first.segmentFrom)
        assertEquals(25.0 / 43.0, first.segmentTo!!, 1e-9)
        assertEquals("0.581395", first.segmentCuts)
        val second = requireNotNull(memory.find("Wait for me at the tower."))
        assertEquals(25.0 / 43.0, second.segmentFrom!!, 1e-9)
        assertEquals(1.0, second.segmentTo)
        // The whole row read at once is the whole recording: no share.
        val whole = requireNotNull(memory.find("Open the heavy northern gate. Wait for me at the tower."))
        assertNull(whole.segmentFrom)
        // A row that cannot be split has none either.
        val unsplit = memory("Open the heavy northern gate. Wait for me at the tower." to
            "Kuzey kapısını açıp kulede beni bekle.")
        assertNull(unsplit.find("Open the heavy northern gate.")?.segmentFrom)
    }

    // 26 Dec, Innocence: "Lion! Where did he go?" took the row's first "Lion!" and the whole recording played.
    @Test fun aSentenceTheRowRepeatsIsTheOneBeforeTheNextPart() {
        val memory = memory("Lion! Wait for me at the gate. Lion! Where did he go now?" to
            "Lion! Beni kapıda bekle. Lion! Nereye gitti şimdi?")
        val match = requireNotNull(memory.find("Lion! Where did he go now?"))
        assertEquals("Lion! Nereye gitti şimdi?", match.target)
        // 5 + 18 of the 47 letters come before it.
        assertEquals(23.0 / 47.0, match.segmentFrom!!, 1e-9)
        assertEquals(1.0, match.segmentTo!!, 1e-9)
    }

    @Test fun rowsReadTogetherSayWhichPartOfEachIsShown() {
        val memory = memory("Come with me right now." to "Hemen benimle gel.",
            "Open the heavy northern gate. Wait for me at the tower." to "Kuzeydeki ağır kapıyı aç. Kulede beni bekle.")
        val match = requireNotNull(memory.findQuick("Come with me right now. Open the heavy northern gate."))
        assertEquals("Hemen benimle gel. Kuzeydeki ağır kapıyı aç.", match.target)
        val turns = requireNotNull(match.turns).lines()
        assertEquals(2, turns.size)
        assertFalse('-' in turns[0])
        assertTrue(turns[1].endsWith(" 0.000000-0.581395:0.581395"), turns[1])
        // Whole rows need no places.
        assertNull(memory.findQuick("Come with me right now. Open the heavy northern gate. Wait for me at the tower.")?.turns)
    }

    @Test fun aRowThatCannotBeSplitShowsItsWholeTranslationForAShownPart() {
        // Full dialogue transcripts: the game shows the row in parts we cannot foresee.
        val memory = memory("Open the heavy northern gate. Wait for me at the tower." to
            "Kuzey kapısını açıp kulede beni bekle.")
        assertEquals("Kuzey kapısını açıp kulede beni bekle.", memory.find("Open the heavy northern gate.")?.target)
        assertEquals("Kuzey kapısını açıp kulede beni bekle.", memory.findQuick("Wait for me at the tower.")?.target)
        assertNull(memory.find("Open the heavy northern gate.")?.segmentCount)
    }

    @Test fun anUnsplitPartNeedsThreeWordsOneRowAndYieldsToTheLineOfItsOwn() {
        val memory = memory(
            "Go. Open the heavy northern gate and wait." to "Kuzey kapısını açıp bekle.",
            "Stay here. Keep your head down." to "Burada kal, başını eğ.",
            "Fine. Keep your head down." to "Peki, eğil.",
            "Wait for me at the tower. Do it now." to "Hemen kulede beni bekle.",
            "Do it now." to "Yap şunu hemen.")
        // Too short to be sure which row it is.
        assertNull(memory.findQuick("Go."))
        // Two rows, two translations: neither.
        assertNull(memory.find("Keep your head down."))
        // The pack has the line on its own.
        assertEquals("Yap şunu hemen.", memory.find("Do it now.")?.target)
        assertEquals("Hemen kulede beni bekle.", memory.find("Wait for me at the tower.")?.target)
    }

    @Test fun aTranslationThatJoinsSentencesStillFindsEachShownSubtitle() {
        val memory = memory(
            "Baron Fontanella. Please. This way." to "Baron Fontanella. Buyurun, bu taraftan.",
            "Come. Raffaele. Sit. You said it was urgent so, please." to
                "Gel, Raffaele. Otur. Acil olduğunu söyledin, anlat bakalım.")
        assertEquals("Buyurun, bu taraftan.", memory.find("Please. This way.")?.target)
        assertEquals("Acil olduğunu söyledin, anlat bakalım.",
            memory.find("You said it was urgent so, please.")?.target)
        assertEquals("Gel, Raffaele. Otur.", memory.find("Come. Raffaele. Sit.")?.target)
    }

    @Test fun sentenceGroupsOfVeryDifferentLengthsAreNotAligned() {
        val memory = memory("Go. Now. Open the heavy northern gate and wait for me." to
            "Kuzey kapısını açıp beni bekle. Hemen git.")
        assertNull(memory.find("Go. Now."))
    }

    @Test fun contradictoryVariantsAreRejectedRatherThanChosenBySessionRandomness() {
        assertNull(memory("Open the northern gate." to "Kuzey kapısını aç.",
            "Open the northern gate." to "Kuzey kapısını açma.").find("Open the northern gate."))
    }

    @Test fun repeatedLocalisationIdsWithTheSameTranslationStillResolve() {
        val memory = memory("Vehicle Wrecked" to "Araç Hurdaya Döndü",
            "Vehicle Wrecked" to "Araç Hurdaya Döndü")
        assertEquals(2, memory.entryCount)
        assertEquals("Araç Hurdaya Döndü", memory.find("Vehicle Wrecked")?.target)
    }

    @Test fun characterIndexRecoversQueriesWhoseEveryWordHasAnOcrTypo() {
        assertNotNull(memory("Secure northern window." to "Kuzey penceresini emniyete al.")
            .find("Secvre northerm windov."))
    }

    @Test fun fuzzyIndexesKeepDistantRecordsReachableInLargeDictionaries() {
        val rows = listOf("Secure southern doorway." to "Güneydeki girişi koru.") +
            (1..400).map { "Open storage compartment number $it." to "$it numaralı depoyu aç." } +
            listOf("Secure northern window." to "Kuzey penceresini emniyete al.")
        assertEquals("Kuzey penceresini emniyete al.",
            memory(*rows.toTypedArray()).find("Secvre northerm windov.")?.target)
    }

    @Test fun softHyphensAndCurlyApostrophesDoNotBreakExactMatching() {
        val memory = memory("Don't open the blue gateway." to "Mavi geçidi açma.")
        assertEquals("exact", memory.find("Don’t open the blue gate\u00adway.")?.matchType)
    }

    @Test fun joinedOcrWordsStillPreferJsonWithoutRevealingTheNextSentence() {
        assertEquals("spacing_exact", memory("Come, stay a while." to "Gel, biraz kal.").find("Come, staya while.")?.matchType)
        val memory = memory("Open the heavy northern gate. Wait for me at the tower." to
            "Kuzeydeki ağır kapıyı aç. Kulede beni bekle.")
        val match = requireNotNull(memory.find("Open theheavy northern gate."))
        assertEquals("Kuzeydeki ağır kapıyı aç.", match.target)
        assertEquals("spacing_exact", match.matchType)
    }

    @Test fun ambiguousWordJoinsAreNotResolvedByGuessing() {
        assertNull(memory("Watch the man." to "Adamı izle.", "Watch them an." to "Diğer kaydı izle.")
            .find("Watch theman."))
    }

    @Test fun optimizedDistanceHasTheSameResultsAsAnIndependentMatrixReference() {
        fun reference(left: String, right: String): Int {
            val grid = Array(left.length + 1) { IntArray(right.length + 1) }
            for (i in 0..left.length) grid[i][0] = i
            for (j in 0..right.length) grid[0][j] = j
            for (i in 1..left.length) for (j in 1..right.length) grid[i][j] = minOf(
                grid[i - 1][j] + 1, grid[i][j - 1] + 1,
                grid[i - 1][j - 1] + if (left[i - 1] == right[j - 1]) 0 else 1)
            return grid[left.length][right.length]
        }
        val random = Random(91)
        repeat(300) {
            val left = (0 until random.nextInt(1, 16)).map { "abcde"[random.nextInt(5)] }.joinToString("")
            val right = (0 until random.nextInt(1, 16)).map { "abcde"[random.nextInt(5)] }.joinToString("")
            val expected = reference(left, right)
            for (limit in 0..maxOf(left.length, right.length)) {
                val actual = GameTranslationMemory.editDistance(left, right, limit)
                if (expected <= limit) assertEquals(expected, actual, "$left / $right / $limit")
                else assertTrue(actual > limit)
            }
        }
    }

    @Test fun capitalsOfAListedNameAreNoScrap() {
        val pack = GameTranslationMemory.parse("g", "en", "ar", """{"schemaVersion":2,"game":"g","source":"en","target":"ar","entries":[
            {"id":"1","sourceText":"One of ours. Self-ignites if opened wrong.","targetText":"أحد أجهزتنا."}],
            "speakers":{"MI6 Handler":"مشغّل","Lucia":"لوسيا"}}""")
        assertEquals("مشغّل", pack.find("O MI6 Handler: One of ours. Self-ignites if opened wrong.")?.speaker)
        assertEquals("مشغّل", pack.find("M16 Handler: One of ours. Self-ignites if opened wrong.")?.speaker)
        assertEquals("لوسيا", pack.find("AYHO A Lucia: One of ours. Self-ignites if opened wrong.")?.speaker)
    }

    @Test fun aNumberedExtraIsTheListedNameWithoutItsNumber() {
        val pack = GameTranslationMemory.parse("g", "en", "ar", """{"schemaVersion":2,"game":"g","source":"en","target":"ar","entries":[
            {"id":"1","sourceText":"It's got to be something big.","targetText":"كبير"}],"speakers":{"MI6 Captive":"أسير"}}""")
        val read = normalizeOcrText("MI6 Captive 3: It's got to be something big.", "en")
        assertEquals("MI6 Captive 3: It's got to be something big.", read)
        assertEquals("أسير", pack.find(read)?.speaker)
        assertEquals("كبير", pack.find(read)?.target)
        // A lone digit anywhere else is still an OCR speck.
        assertEquals("What is it?", normalizeOcrText("What 3 is 3: it?", "en"))
    }

    @Test fun aLabelIsNotSomebodyShoutingTheSameWord() {
        val pack = memory("Exit!" to "Dışarı!", "Exit" to "Çık", "Stop!" to "Dur!")
        assertEquals("Çık", pack.labelOr(pack.find("Exit!"), "Exit")?.target)
        assertEquals("Dur!", pack.labelOr(pack.find("Stop!"), "Stop")?.target)
    }
}
