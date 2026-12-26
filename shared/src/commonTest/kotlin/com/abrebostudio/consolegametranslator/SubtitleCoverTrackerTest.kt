package com.abrebostudio.consolegametranslator

import kotlin.test.*

class SubtitleCoverTrackerTest {
    private val calLong = CoverMatch("gta6:cal-long", "Cal: Bak, özür dilerim. Tamam mı? Aklıma ne gelirse söylüyorum işte.", true)
    private val calShort = CoverMatch("gta6:cal-short", "Cal: Bak, özür dilerim, tamam mı?", true)
    private val jason = CoverMatch("gta6:jason", "Jason: Ben de ona hep söylüyorum.", true)

    @Test fun speakersTalkingOneAfterAnotherBecomeSeparateSubtitles() {
        val units = groupCoverUnits(listOf(
            line("Cal: Look, I'm sorry. Okay?", .80f),
            line("I just say whatever comes into my head.", .845f),
            line("Jason: I keep telling him.", .89f),
        ))
        assertEquals(2, units.size)
        assertEquals("Cal: Look, I'm sorry. Okay? I just say whatever comes into my head.", units[0].text)
        assertEquals("Jason: I keep telling him.", units[1].text)
        assertEquals(.80f, units[0].box.top, 1e-4f)
        assertEquals(.885f, units[0].box.bottom, 1e-4f)
    }

    @Test fun aClearGapOrAnotherColumnStartsANewSubtitle() {
        val gap = groupCoverUnits(listOf(line("First subtitle here", .50f), line("Second one far below", .70f)))
        assertEquals(2, gap.size)
        val columns = groupCoverUnits(listOf(line("Left text", .80f, left = .05f, right = .30f),
            line("Right text", .82f, left = .60f, right = .90f)))
        assertEquals(2, columns.size)
        val dashSpeaker = groupCoverUnits(listOf(line("- Lucia: Come on.", .80f), line("- Jason: Okay.", .845f)))
        assertEquals(2, dashSpeaker.size)
    }

    @Test fun twoSpeakersOnScreenAreCoveredSeparately() {
        val tracker = SubtitleCoverTracker()
        val items = requireNotNull(tracker.observe(listOf(seen(calUnit(), calLong), seen(jasonUnit(), jason)), 0))
        assertEquals(listOf(calLong.text, jason.text), items.map { it.text })
        assertEquals(.80f, items[0].box.top, 1e-4f)
        assertEquals(.89f, items[1].box.top, 1e-4f)
    }

    @Test fun readsAlternatingBetweenTwoMatchesNeverFlicker() {
        // The logged GTA 6 case: "I just" (long line) and "T just" (only the opening
        // matches a shorter entry) alternate frame after frame at the same place.
        val tracker = SubtitleCoverTracker()
        assertNotNull(tracker.observe(listOf(seen(calUnit(), calLong)), 0))
        var changes = 0
        for (frame in 1..40) {
            val match = if (frame % 2 == 0) calLong else calShort
            if (tracker.observe(listOf(seen(calUnit(), match)), frame * 100L) != null) changes++
        }
        assertEquals(0, changes)
    }

    @Test fun anAreaReadSeldomKeepsItsTextThroughOneMissedRead() {
        // Reads 1.2 s apart (the phone's screen is off): 800 ms had passed with the first miss and the box blinked.
        fun run(sparse: Boolean, vararg reads: Boolean) = SubtitleCoverTracker(missMillis = 800).run {
            sparseReads = sparse
            reads.mapIndexed { i, found -> observe(if (found) listOf(seen(calUnit(), calLong)) else emptyList(), i * 1_200L)?.size to unsettled }
        }
        assertEquals(listOf(1 to false, 0 to false, 1 to false), run(false, true, false, true))
        assertEquals(listOf(1 to false, null to true, null to false), run(true, true, false, true))
        // Really gone: down with the second read, which the area gets first.
        assertEquals(listOf(1 to false, null to true, 0 to false), run(true, true, false, false))
    }

    @Test fun aRealNextLineReplacesTheCoverAfterTwoFrames() {
        val tracker = SubtitleCoverTracker()
        tracker.observe(listOf(seen(calUnit(), calLong)), 0)
        val next = CoverMatch("gta6:cal-next", "Cal: Düşünmeden konuşuyorum!", true)
        assertNull(tracker.observe(listOf(seen(calUnit(), next)), 100))
        val replaced = requireNotNull(tracker.observe(listOf(seen(calUnit(), next)), 200))
        assertEquals(listOf(next.text), replaced.map { it.text })
    }

    @Test fun ocrJitterDoesNotMoveTheCoverButARealMoveDoes() {
        val tracker = SubtitleCoverTracker()
        tracker.observe(listOf(seen(calUnit(), calLong)), 0)
        assertNull(tracker.observe(listOf(seen(calUnit(top = .805f), calLong)), 100))
        assertNull(tracker.observe(listOf(seen(calUnit(top = .797f), calLong)), 200))
        val moved = requireNotNull(tracker.observe(listOf(seen(calUnit(top = .60f), calLong)), 300))
        assertEquals(.60f, moved.single().box.top, 1e-4f)
    }

    @Test fun aCoverKeepsTheRecentReadsOfItsEnglishWithoutBeingSentAgain() {
        // GTA 6: the cover came up with "IInspect the chemicals"; its colour settled on "Inspect the chemicals".
        val tracker = SubtitleCoverTracker()
        val match = CoverMatch("gta6:4f9d", "Kimyasalları inceleyin", immediate = true)
        fun unit(text: String) = CoverUnit(text, CoverBox(.45f, .945f, .58f, .97f), .025f)
        tracker.observe(listOf(CoverObservation(unit("IInspect the chemicals"), match)), 0)
        assertNull(tracker.observe(listOf(CoverObservation(unit("Inspect the chemicals"), match)), 100))
        val sources = tracker.current().single().source!!.lines()
        assertEquals(listOf("IInspect the chemicals", "Inspect the chemicals"), sources)
    }

    @Test fun aPieceOfTheShownPackLineKeepsTheCover() {
        // iPad, GTA 6 (21 Dec 2026): "Press ◯ to use your phone" read now and then without the button and the verb,
        // and matched to the pack's own "to use your phone" ("tuşuna basın").
        val tracker = SubtitleCoverTracker()
        val box = CoverBox(.40f, .94f, .60f, .97f)
        val whole = CoverMatch("gta6:acqb:-1", "Telefonunuzu kullanmak için ￼ basın", true, listOf("png"), line = "Press to use your phone")
        val piece = CoverMatch("gta6:ae69:-1", "tuşuna basın", true, line = "to use your phone")
        tracker.observe(listOf(CoverObservation(CoverUnit("Press • to use your phone", box, .03f), whole)), 0)
        repeat(4) { frame ->
            assertNull(tracker.observe(listOf(CoverObservation(CoverUnit("to use your phone", box, .03f), piece)), 100L * (frame + 1)))
        }
        assertEquals("Telefonunuzu kullanmak için ￼ basın", tracker.current().single().text)
        assertTrue(isPieceOfLine("to use your phone", "Press to use your phone"))
        assertFalse(isPieceOfLine("phone", "Press to use your phone"))
        assertFalse(isPieceOfLine("Press to use your phone", "to use your phone"))
    }

    @Test fun aScrapReadWithTheLineInOneFrameDoesNotMoveTheCover() {
        // GTA 6 in a car: a speedometer needle read with the objective now and then.
        val tracker = SubtitleCoverTracker()
        tracker.observe(listOf(seen(calUnit(), calLong)), 0)
        assertNull(tracker.observe(listOf(seen(calUnit(top = .775f), calLong)), 100))
        assertNull(tracker.observe(listOf(seen(calUnit(), calLong)), 200))
        // Read there twice in a row, it moves.
        assertNull(tracker.observe(listOf(seen(calUnit(top = .775f), calLong)), 300))
        assertEquals(.775f, requireNotNull(tracker.observe(listOf(seen(calUnit(top = .775f), calLong)), 400)).single().box.top, 1e-4f)
    }

    @Test fun missedReadsKeepTheCoverUntilTheSubtitleIsReallyGone() {
        val tracker = SubtitleCoverTracker(missMillis = 800)
        tracker.observe(listOf(seen(calUnit(), calLong)), 0)
        assertNull(tracker.observe(emptyList(), 300))
        assertNull(tracker.observe(emptyList(), 700))
        assertNull(tracker.observe(listOf(seen(calUnit(), calLong)), 800))
        assertNull(tracker.observe(emptyList(), 1500))
        assertEquals(emptyList<CoverItem>(), tracker.observe(emptyList(), 1700))
    }

    @Test fun anUncertainNewSubtitleWaitsForASecondFrame() {
        val tracker = SubtitleCoverTracker()
        val fuzzy = CoverMatch("gta6:fuzzy", "Belki.", immediate = false)
        assertNull(tracker.observe(listOf(seen(calUnit(), fuzzy)), 0))
        assertEquals(listOf("Belki."), tracker.observe(listOf(seen(calUnit(), fuzzy)), 100)?.map { it.text })
        // A one-frame glimpse never appears.
        val glimpse = SubtitleCoverTracker()
        assertNull(glimpse.observe(listOf(seen(calUnit(), fuzzy)), 0))
        assertNull(glimpse.observe(emptyList(), 100))
        assertNull(glimpse.observe(listOf(seen(calUnit(), fuzzy)), 200))
        assertNull(glimpse.observe(emptyList(), 300))
    }

    @Test fun withoutAPackMatchTheLiveTranslationCoversAllOfTheEnglish() {
        val tracker = SubtitleCoverTracker()
        assertNull(tracker.observe(listOf(seen(calUnit(), null), seen(jasonUnit(), null)), 0))
        tracker.setLiveText("Canlı çeviri")
        val items = requireNotNull(tracker.observe(listOf(seen(calUnit(), null), seen(jasonUnit(), null)), 100))
        assertEquals("Canlı çeviri", items.single().text)
        assertEquals(.80f, items.single().box.top, 1e-4f)
        assertEquals(.93f, items.single().box.bottom, 1e-4f)
        // A newer live translation replaces it at once: it was already corroborated.
        tracker.setLiveText("Yeni çeviri")
        assertEquals("Yeni çeviri", tracker.observe(listOf(seen(calUnit(), null), seen(jasonUnit(), null)), 200)?.single()?.text)
    }

    @Test fun aLiveTranslationIsNeverDrawnOverUnrelatedTextLeftOnScreen() {
        val tracker = SubtitleCoverTracker()
        val jasonLive = CoverUnit("Jason: What- they're comin' here?", CoverBox(.30f, .89f, .70f, .93f), .04f)
        val bottle = CoverUnit("AYHO", CoverBox(.60f, .85f, .68f, .88f), .03f)
        tracker.setLiveText("Jason: Burada ne var?", "Jason: What- they're comin' here?")
        val shown = requireNotNull(tracker.observe(listOf(seen(jasonLive, null), seen(bottle, null)), 0)).single()
        assertEquals(.89f, shown.box.top, 1e-4f)
        // The subtitle has gone and only the bottle's brand is read: the old
        // translation stays put until it times out instead of jumping onto it.
        assertNull(tracker.observe(listOf(seen(bottle, null)), 100))
        assertEquals(emptyList<CoverItem>(), tracker.observe(listOf(seen(bottle, null)), 1_000))
    }

    @Test fun aRowSplitAtAButtonIconStaysOneSubtitle() {
        val units = groupCoverUnits(listOf(
            line("to view and adjust your camera.", .80f, left = .30f, right = .80f),
            line("Hold", .801f, left = .20f, right = .25f),
        ))
        assertEquals(listOf("Hold to view and adjust your camera."), units.map { it.text })
    }

    @Test fun aButtonIconFoundLaterIsAddedOnceAndNeverDropped() {
        val tracker = SubtitleCoverTracker()
        val plain = CoverMatch("gta6:hint", "Açmak için basılı tut", true)
        val withIcon = CoverMatch("gta6:hint", "Açmak için \uFFFC basılı tut", true, listOf("png"))
        tracker.observe(listOf(seen(jasonUnit(), plain)), 0)
        val upgraded = requireNotNull(tracker.observe(listOf(seen(jasonUnit(), withIcon)), 100)).single()
        assertEquals(listOf("png"), upgraded.icons)
        assertEquals(withIcon.text, upgraded.text)
        assertNull(tracker.observe(listOf(seen(jasonUnit(), plain)), 200))
    }

    @Test fun packMatchesWinOverTheLiveTranslation() {
        val tracker = SubtitleCoverTracker()
        tracker.setLiveText("Canlı çeviri")
        val items = requireNotNull(tracker.observe(listOf(seen(calUnit(), calLong), seen(jasonUnit(), null)), 0))
        assertEquals(listOf(calLong.text), items.map { it.text })
    }

    @Test fun resetClearsShownCoversOnce() {
        val tracker = SubtitleCoverTracker()
        tracker.observe(listOf(seen(calUnit(), calLong)), 0)
        assertEquals(emptyList<CoverItem>(), tracker.reset())
        assertNull(tracker.reset())
    }

    @Test fun aReadOfOneLineDoesNotShrinkTheCoverOfATwoLineSubtitle() {
        val tracker = SubtitleCoverTracker()
        val whole = requireNotNull(tracker.observe(listOf(seen(calUnit(), calLong)), 0)).single()
        val topLine = CoverUnit("Cal: Look, I'm sorry. Okay?", CoverBox(.30f, .80f, .70f, .84f), .04f)
        // One or two partial frames keep the whole box.
        assertNull(tracker.observe(listOf(seen(topLine, calLong)), 100))
        assertNull(tracker.observe(listOf(seen(calUnit(), calLong)), 200))
        assertNull(tracker.observe(listOf(seen(topLine, calLong)), 300))
        assertNull(tracker.observe(listOf(seen(topLine, calLong)), 400))
        // Only a subtitle that stays smaller gets a smaller cover.
        val shrunk = requireNotNull(tracker.observe(listOf(seen(topLine, calLong)), 500)).single()
        assertEquals(whole.id, shrunk.id)
        assertEquals(.84f, shrunk.box.bottom, 1e-4f)
        // A bigger read grows it at once.
        assertEquals(.88f, tracker.observe(listOf(seen(calUnit(), calLong)), 600)?.single()?.box?.bottom ?: -1f, 1e-4f)
    }

    @Test fun aPieceOfACoveredSubtitleGetsNoSecondCover() {
        val tracker = SubtitleCoverTracker()
        val whole = CoverMatch("gta6:1yly", "Anlaştığımız payı gönderdim, yani... sorun yok, değil mi?", true)
        tracker.observe(listOf(seen(calUnit(), whole)), 0)
        // The same frame also looked up the subtitle's first line on its own.
        val firstLine = CoverUnit("I sent you the cut we agreed on, so..", CoverBox(.22f, .80f, .78f, .84f), .04f)
        val piece = CoverMatch("gta6:1yly:0", "Anlaştığımız payı gönderdim, yani...", true)
        assertNull(tracker.observe(listOf(seen(calUnit(), whole), seen(firstLine, piece)), 100))
    }

    @Test fun twoLiveTranslationsOfAnAlternatingReadDoNotFlicker() {
        val tracker = SubtitleCoverTracker()
        val unit = CoverUnit("I, uh..", CoverBox(.40f, .89f, .60f, .93f), .04f)
        tracker.setLiveText("- - Evet.")
        assertEquals("- - Evet.", tracker.observe(listOf(seen(unit, null)), 0)?.single()?.text)
        tracker.setLiveText("Ben, uh.")
        assertEquals("Ben, uh.", tracker.observe(listOf(seen(unit, null)), 100)?.single()?.text)
        // Back to the replaced one: one frame is not enough.
        tracker.setLiveText("- - Evet.")
        assertNull(tracker.observe(listOf(seen(unit, null)), 200))
        tracker.setLiveText("Ben, uh.")
        assertNull(tracker.observe(listOf(seen(unit, null)), 300))
    }

    @Test fun thePhonesOldScreenGoesAtOnce() {
        fun unit(text: String, top: Float) = CoverUnit(text, CoverBox(.62f, top, .78f, top + .03f), .03f)
        fun read(vararg texts: Pair<String, Float>) = texts.map { (text, top) -> seen(unit(text, top), CoverMatch("k:$text", text, true)) }
        for (drop in listOf(false, true)) {
            val tracker = SubtitleCoverTracker(missMillis = 1300L).apply { dropCovered = drop }
            tracker.observe(read("Harika gidiyorsun" to .20f, "Aklım hep Mattia'da" to .30f), 0)
            // The message list comes up where the chat was: other texts, other places.
            val items = tracker.observe(read("Mesajlar" to .45f, "Evet, iyiyiz." to .55f), 250)!!
            val texts = items.map { it.text }
            if (drop) assertEquals(listOf("Mesajlar", "Evet, iyiyiz."), texts)
            else assertEquals(4, texts.size)
        }
        // The same chat scrolled: what is still read stays, what it scrolled away goes once covered.
        val tracker = SubtitleCoverTracker(missMillis = 1300L).apply { dropCovered = true }
        tracker.observe(read("Bir" to .20f, "İki" to .40f), 0)
        val scrolled = tracker.observe(read("İki" to .21f, "Üç" to .40f), 250)!!
        assertEquals(listOf("İki", "Üç"), scrolled.map { it.text })
    }

    @Test fun aPhoneBubbleReadOtherwiseStaysWhileItsTranslationIsOnItsWay() {
        // 23 Dec log: over a second of misreads with no translation yet took the message down for a moment.
        val unit = CoverUnit("Yo might have something. Hold tight ok", CoverBox(.40f, .46f, .55f, .60f), .02f)
        val misread = unit.copy(text = "Yo might have somethin Don't Hold tight ok")
        val other = unit.copy(text = "Paradise Taxi pickup location")
        val match = CoverMatch("label:yo", "Bir şey bulmuş olabilirim.", true)
        for ((text, stays) in listOf(misread to true, other to false)) {
            val tracker = SubtitleCoverTracker(missMillis = 1300L).apply { dropCovered = true }
            tracker.observe(listOf(seen(unit, match)), 0)
            for (now in 400L..2_000L step 400) tracker.observe(listOf(seen(text, null)), now)
            assertEquals(if (stays) 1 else 0, tracker.current().size, text.text)
        }
    }

    @Test fun aPhoneMessageReadWholeReplacesItsPiecesAtOnce() {
        // GTA 6 on the iPad, 23 Dec log: the phone came up, the message was read in two cut pieces, then whole.
        val top = CoverUnit("Yo might h wanna pro", CoverBox(.396f, .459f, .448f, .524f), .0224f)
        val bottom = CoverUnit("get you set up here. Hold tight on", CoverBox(.394f, .538f, .478f, .596f), .0224f)
        val whole = CoverUnit("Yo might have something. Don't wanna promise too much just yet. You got my word tho. Ima get you set up " +
            "when you get here. Hold tight ok.", CoverBox(.391f, .461f, .549f, .608f), .0224f)
        val pieces = listOf(seen(top, CoverMatch("label:yo", "Profesyonel olmak isteyebilirsin", true)),
            seen(bottom, CoverMatch("g:set", "Burada seni hazırladım.", true, line = "I got you set up here.")))
        val message = CoverMatch("g:msg", "Bak, bir şey bulmuş olabilirim.", true, line = whole.text)
        for (phone in listOf(true, false)) {
            val tracker = SubtitleCoverTracker(missMillis = 1300L).apply { dropCovered = phone }
            tracker.observe(pieces, 0)
            val items = tracker.observe(listOf(seen(whole, message)), 220)
            if (!phone) { assertNull(items); continue }
            assertEquals(listOf("Bak, bir şey bulmuş olabilirim."), items!!.map { it.text })
            // The pieces read once more do not bring their own translation back.
            tracker.observe(pieces.take(1), 450)
            assertEquals(listOf("Bak, bir şey bulmuş olabilirim."), tracker.current().map { it.text })
        }
        // An uncertain match of the whole message still waits for a second read.
        val tracker = SubtitleCoverTracker(missMillis = 1300L).apply { dropCovered = true }
        tracker.observe(pieces.take(1), 0)
        assertNull(tracker.observe(listOf(seen(whole, message.copy(immediate = false))), 220))
    }

    @Test fun aMessageTypedOutGrowsItsCover() {
        // GTA 6 on the iPad, 23 Dec log: one pack line, read sentence by sentence as the game typed it.
        val first = "Selam Lu, bir haber vereyim dedim."
        val second = "$first Keys'teydim."
        val third = "$second Kenton kötü işlere bulaştı, onu kurtarmam gerekti."
        val english = mapOf(first to "ley Lu, checking in.", second to "ley Lu, checking in. Been down in he Keys.",
            third to "ley Lu, checking in. Been down in he Keys. Kenton got caught up in ome bad shit, had to get him out.")
        fun read(text: String, top: Float) = listOf(seen(CoverUnit(english.getValue(text), CoverBox(.03f, top, .22f, .91f), .025f),
            CoverMatch("gta6:4u3d:-1", text, true, line = "Hey Lu, checking in.")))
        val tracker = SubtitleCoverTracker()
        assertEquals(listOf(first), tracker.observe(read(first, .857f), 0)?.map { it.text })
        assertEquals(listOf(second), tracker.observe(read(second, .857f), 200)?.map { it.text })
        assertEquals(listOf(third), tracker.observe(read(third, .805f), 2_000)?.map { it.text })
        // A read that misses its end does not take the end away.
        assertNull(tracker.observe(read(second, .805f), 2_200))
        assertEquals(listOf(third), tracker.current().map { it.text })
    }

    @Test fun hudNumbersBesideAnObjectiveDoNotMoveItsCover() {
        // GTA 6, 30 Nov: a speedometer ("65 70") and a counter ("2") read with "Drive to the office".
        val units = groupCoverUnits(listOf(line("2", .90f, left = .48f, right = .50f), line("Drive to the office", .942f)))
        assertEquals(1, units.size)
        assertEquals(.942f, units[0].box.top, 1e-4f)
        assertEquals(listOf(groupCoverUnits(listOf(line("65", .90f))).single().text), listOf("65"))
        fun word(left: Float, right: Float, top: Float = .942f) = CoverBox(left, top, right, top + .04f)
        val words = listOf("65", "70", "Drive", "to", "the", "office", "2")
        val boxes = listOf(word(.05f, .08f), word(.09f, .12f), word(.40f, .47f), word(.48f, .50f), word(.51f, .55f),
            word(.56f, .63f), word(.90f, .92f))
        assertEquals(2..5, strayNumberEdges(words, boxes))
        // A number beside its words stays ("Call 911").
        assertNull(strayNumberEdges(listOf("Call", "911"), listOf(word(.40f, .46f), word(.47f, .52f))))
        // Another row, though close: ML Kit joined a counter above the line.
        assertEquals(1..1, strayNumberEdges(listOf("3", "Drive"), listOf(word(.38f, .39f, top = .89f), word(.40f, .47f))))
        assertNull(strayNumberEdges(listOf("00:14", "00:29"), listOf(word(.1f, .2f), word(.5f, .6f))))
    }

    @Test fun anObjectiveUnderAFinishedLineIsCoveredOnItsOwn() {
        // GTA 6 in a car: the speaker's line and the objective close under it.
        val units = groupCoverUnits(listOf(line("Dr. Bill: Shut the damn dog up, man!", .89f, .03f, .30f, .70f),
            line("Drive to the office", .935f, .03f, .42f, .58f)))
        assertEquals(listOf("Dr. Bill: Shut the damn dog up, man!", "Drive to the office"), units.map { it.text })
        // A sentence going on to the next line stays one subtitle.
        assertEquals(1, groupCoverUnits(listOf(line("Lucia: We need to", .89f, .03f), line("get in the car", .925f, .03f))).size)
    }

    @Test fun theNextLineOfAConversationReplacesTheShownOneAtOnce() {
        fun at(text: String) = CoverUnit(text, CoverBox(.20f, .89f, .80f, .93f), .04f)
        val tracker = SubtitleCoverTracker()
        assertNotNull(tracker.observe(listOf(seen(at("Jason: Thanks man, this is cool."), CoverMatch("a", "Eyvallah dostum", true))), 0))
        val next = at("Dre'Quan: Aw man, I appreciate you, dog. And yo,")
        // An uncertain match, or the same frame again, still waits for a second read.
        assertNull(tracker.observe(listOf(seen(next, CoverMatch("c", "Belki", false))), 50))
        assertNull(tracker.observe(listOf(seen(next, CoverMatch("b", "Adamsın", true, line = "Aw man"))), 100, fresh = false))
        assertEquals(listOf("Adamsın"), tracker.observe(listOf(seen(next, CoverMatch("b", "Adamsın", true, line = "Aw man"))), 150)?.map { it.text })
        // A piece of the shown line is no next line.
        assertNull(tracker.observe(listOf(seen(at("I appreciate you, dog."), CoverMatch("d", "Sağ ol", true, line = "I appreciate you, dog."))), 250))
    }

    private fun line(text: String, top: Float, height: Float = .04f, left: Float = .20f, right: Float = .80f) =
        CoverLine(text, CoverBox(left, top, right, top + height))

    private fun calUnit(top: Float = .80f) = CoverUnit("Cal: Look, I'm sorry. Okay? I just say whatever comes into my head.",
        CoverBox(.20f, top, .80f, top + .08f), .04f)

    private fun jasonUnit() = CoverUnit("Jason: I keep telling him.", CoverBox(.30f, .89f, .70f, .93f), .04f)

    private fun seen(unit: CoverUnit, match: CoverMatch?) = CoverObservation(unit, match)
}
