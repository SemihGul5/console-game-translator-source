package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** Rows OCR read as one line or cut short, on the test bench (22 Dec 2026: Far Cry 5 and 6, FF7 Remake). */
class MenuRowsTest {
    /** A line of [words] in a 1920x1080 frame, 14 px a letter and 14 px between words. */
    private fun ocrLine(vararg words: String, left: Int, top: Int, high: Int = 26): OcrLine {
        var x = left
        val elements = words.map { word ->
            OcrElement(word, OcrRect(x, top, x + 14 * word.length, top + high), 0.9f).also { x += 14 * word.length + 14 }
        }
        return OcrLine(words.joinToString(" "), OcrRect(left, top, x - 14, top + high), null, elements, 0.9f, 0f)
    }
    private fun block(vararg lines: OcrLine) = OcrTextBlock(lines.joinToString("\n") { it.text },
        lines.map { it.boundingBox!! }.reduce { a, b -> OcrRect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) },
        lines.toList())
    private fun units(vararg blocks: OcrTextBlock) =
        screenCoverUnits(blocks.toList(), 1920, 1080, floatArrayOf(0f, 0f, 1f, 1f), null, menu = true)

    @Test fun tabsReadWithTheirIconsAreCoveredOneByOne() {
        val words = listOf(Triple("O", 60, 88), Triple("0OURNAL", 113, 201), Triple("MAP", 249, 291), Triple("ARSENAL", 341, 420),
            Triple("AMIGOS", 471, 540), Triple("9RIDES", 573, 635), Triple("INVENTORY", 683, 793), Triple("gCOLLECTIONSYSTEM", 828, 1068))
        val row = OcrLine(words.joinToString(" ") { it.first }, OcrRect(59, 25, 1067, 59), null,
            words.map { (text, left, right) -> OcrElement(text, OcrRect(left, 28, right, 56), 0.9f) }, 0.9f, 0f)
        val tabs = units(block(row))
        // "0OURNAL" is known as "Journal" already.
        assertEquals(listOf("0OURNAL", "MAP", "ARSENAL", "RIDES", "INVENTORY"), tabs.map { it.text })
    }

    @Test fun aLongLegendRowGivesALabelPerButton() {
        val row = ocrLine("O", "Full", "View", "Control", "Scheme", "A", "Revert", "Settings", left = 1000, top = 1000)
        assertEquals(listOf("Full View Control Scheme", "Revert Settings"), units(block(row)).map { it.text })
        // Higher up it is a sentence of the page.
        assertNull(bottomLegendUnits(coverWordLine(ocrLine("Full", "View", "Control", "Scheme", "A", "Revert", "Settings", left = 100, top = 500),
            1920, 1080, floatArrayOf(0f, 0f, 1f, 1f))!!))
    }

    private val full = floatArrayOf(0f, 0f, 1f, 1f)
    private fun at(text: String, left: Float, top: Float, right: Float = left + 0.1f, height: Float = 0.025f) =
        text to CoverBox(left, top, right, top + height)

    @Test fun aListOfRowsIsAMenuAndThePhonesChatIsNot() {
        val manual = listOf("Basics", "In the Field", "Battles", "Equipment", "Materia Orbs", "Minigames")
            .mapIndexed { row, text -> at(text, 0.06f, 0.1f + row * 0.05f) }
        assertTrue(menuPlacedHits(manual))
        // Fewer rows, uneven: only with a button's label at the bottom.
        val quests = listOf("Resistance", "Arrest Warrant", "No Way Out", "Guns for Hire")
            .mapIndexed { row, text -> at(text, 0.08f, 0.2f + row * row * 0.03f + row * 0.05f) }
        assertFalse(menuPlacedHits(quests))
        assertTrue(menuPlacedHits(quests + at("® BACK", 0.9f, 0.95f)))
        // The GTA 6 phone: wrapped sentences over its two buttons.
        val chat = listOf("Thx amigo! U find", "anything else AND I", "MEAN ANYTHING u", "Bring it 2 me", "Comprendo?", "New message")
            .mapIndexed { row, text -> at(text, 0.62f, 0.3f + row * 0.05f) }
        assertFalse(menuPlacedHits(chat + at("SCROLL @", 0.915f, 0.89f) + at("EXIT O)", 0.936f, 0.95f)))
    }

    @Test fun headingsOverTheirSentencesAreAMenu() {
        val page = listOf(at("ANCIENT SURVIVOR", 0.1f, 0.26f), at("There's a reason why Guapo's lineage isn't extinct.", 0.1f, 0.29f, 0.4f),
            at("CORNERED BEAST", 0.6f, 0.48f), at("Never one to back down from a fight, Guapo resists.", 0.6f, 0.51f, 0.9f))
        assertTrue(menuPlacedHits(page))
        assertFalse(menuPlacedHits(page.take(2)))
    }

    @Test fun aRegionWithItsRankStaysEnglish() {
        val map = listOf(at("Set Waypoint", 0.8f, 0.94f), at("ESPERANZA", 0.36f, 0.24f, 0.46f, 0.04f), at("RANK 14", 0.385f, 0.29f, 0.435f),
            at("INVENTORY", 0.3f, 0.02f), at("UNIQUE JUAN", 0.535f, 0.47f, 0.62f), at("RANK 1", 0.535f, 0.5f, 0.58f))
        assertEquals(setOf("ESPERANZA", "RANK 14"), mapLabels(map).map { map[it].first }.toSet())
    }

    @Test fun anIconReadAsALetterIsNoPartOfItsLabel() {
        fun bare(vararg words: String) = withoutLeadingIcon(coverWordLine(ocrLine(*words, left = 200, top = 300), 1920, 1080, full)!!, menu = true)
        assertEquals("Set Materia", bare("A", "Set", "Materia").line.text)
        assertEquals("Attack", bare("YAttack").line.text)
        assertEquals("Kids on Patrol", bare("UKids", "on", "Patrol").line.text)
        assertTrue(bare("YAttack").line.box.left > 200 / 1920f)
        // A title's "A" and a name are words.
        assertEquals("A Glimmer of Hope", bare("A", "Glimmer", "of", "Hope").line.text)
        assertEquals("McKenzie Farm", bare("McKenzie", "Farm").line.text)
    }

    @Test fun aFirstWordsCutBoxIsCompleted() {
        fun word(text: String, left: Int, right: Int) = CoverWord(text, CoverBox(left / 1920f, 0.1f, right / 1920f, 0.125f))
        fun line(vararg words: CoverWord) = CoverWordLine(CoverLine(words.joinToString(" ") { it.text },
            words.map { it.box }.reduce(CoverBox::union)), words.toList())
        // "Materia" from its second letter on.
        val cut = line(word("Materia", 220, 290), word("Materia", 300, 390))
        assertTrue(withWholeFirstWord(cut).line.box.left < 210 / 1920f)
        val whole = line(word("Materia", 200, 290), word("Materia", 300, 390))
        assertEquals(whole, withWholeFirstWord(whole))
    }

    @Test fun thePublishersLineAndShortNamesStay() {
        assertTrue(isCopyright("O1997, 2020 SQUARE ENIX CO., LTD. All Rights Reserved."))
        assertFalse(isCopyright("Report 04"))
        assertEquals(listOf("Magic Defense"), units(block(ocrLine("HP", left = 200, top = 300)),
            block(ocrLine("Magic", "Defense", left = 200, top = 400))).map { it.text })
    }

    @Test fun aNumberInASentenceStaysInIt() {
        val card = block(ocrLine("Use", "abilities", "on", "staggered", "enemies", "and", "fill", "the", "gauge", "10", left = 300, top = 400),
            ocrLine("times.", left = 300, top = 432))
        assertEquals(listOf("Use abilities on staggered enemies and fill the gauge 10 times."), units(card).map { it.text })
    }

    @Test fun twoPiecesOfOneRowAreOneLabel() {
        val battle = ocrLine("Battle", left = 300, top = 400)
        val log = ocrLine("Log", left = battle.boundingBox!!.right + 8, top = 402)
        assertEquals(listOf("Battle Log"), units(block(battle, log)).map { it.text })
    }

    @Test fun aLineGoesOnUnderTheTextItIsSetUnder() {
        // Two texts that overlap: each goes on at its own left edge.
        val lines = listOf(at("Don't worry about it. It's", 0.30f, 0.50f, 0.50f), at("I don't have many people to go", 0.32f, 0.505f, 0.55f),
            at("gone. I'll call them.", 0.30f, 0.53f, 0.45f), at("with, you know.", 0.32f, 0.535f, 0.45f))
        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), paragraphs(lines, BooleanArray(4)))
    }

    @Test fun aMapButtonIsKnownHoweverItsIconWasRead() {
        // GTA 6's map: read with half a ring or two letters they passed for places on the map and stayed English.
        for (read in listOf("SET DESTINATION A)", "SET DESTINATION(A", "SET DESTINATION (X)", "SET DESTINATIONA"))
            assertTrue(isMapCommand(read), read)
        assertTrue(isMapCommand("2D VIEW SR"))
        assertTrue(isMapCommand("2D VIEW R3)"))
        assertEquals(listOf("2D VIEW"), units(block(ocrLine("2D", "VIEW", "SR", left = 1760, top = 868))).map { it.text })
        assertFalse(isMapCommand("Vice City"))
    }

    @Test fun invitingThePartnerIsAButton() {
        for (read in listOf("INVITE JASON", "Y INVITE JASON", "( NVITE JASON")) assertEquals("JASON'I ÇAĞIR", uiCommandTurkish(read), read)
        assertEquals("LUCIA'YI ÇAĞIR", uiCommandTurkish("INVITE LUCIA"))
    }

    @Test fun missionTitlesAreNoPlaces() {
        for (title in listOf("HIT RICHARDSON JEWELRY", "DOWN BY THE DOCKS")) assertFalse(isPlaceTitle(title) || isPlaceName(title), title)
        for (name in listOf("HIT 'N' RUN VC - LA PERLE", "LEROY'S", "SUNRISE RV PARK", "THE WONDER WHALE"))
            assertTrue(isPlaceTitle(name) || isPlaceName(name), name)
    }

    @Test fun aCardsSentenceStaysWhole() {
        val card = listOf(at("LEROY'S", 0.548f, 0.397f), at("Nautical-themed souvenir", 0.549f, 0.447f, 0.759f, 0.022f),
            at("store selling accessories and", 0.548f, 0.489f, 0.787f, 0.028f), at("Summer wear.", 0.548f, 0.537f, 0.663f, 0.017f),
            at("STYLE", 0.548f, 0.584f))
        assertEquals(listOf(1, 2, 3), descriptionLines(card).toList().indices.filter { descriptionLines(card)[it] })
        assertEquals(1, paragraphs(card.subList(1, 4), BooleanArray(3)).size)
    }

    @Test fun aPhoneMessageStaysOneText() {
        val message = listOf("Dinners at Effluvia, Vice", "Beach. Rooftop bar. Got", "quite the ambiance, Lori's", "been chewing my arm off",
            "to go since forever. Think", "Lucia will enjoy.").mapIndexed { row, text -> at(text, 0.597f, 0.408f + row * 0.0285f, 0.73f, 0.024f) }
        assertTrue(descriptionLines(message).all { it })
        assertEquals(1, paragraphs(message, BooleanArray(message.size)).size)
        assertFalse(descriptionLines(listOf(at("Burned Man", 0.1f, 0.2f), at("and I don't have many people to go", 0.1f, 0.23f, 0.4f)))[0])
        // A heading over its text stays a label of its own.
        assertFalse(descriptionLines(listOf(at("Kids on Patrol", 0.1f, 0.2f), at("Ms. Folia is having a hard time today.", 0.1f, 0.235f, 0.4f)))[0])
    }

    @Test fun anotherSpeakersLineDoesNotJoinASentenceThatHasEnded() {
        val lines = listOf(at("sit on the dock, pour myself a drink and look at her", 0.3f, 0.80f, 0.7f, 0.03f), at("Eh, so you ahh, do much yachting?", 0.3f, 0.863f, 0.6f, 0.03f))
        assertEquals(2, paragraphs(lines, BooleanArray(2), menu = false).size)
    }

    /** Lines of a card, [pitch] apart: each box as high as its letters are, as OCR returns it. */
    private fun cardLines(vararg texts: String, top: Float = 0.5f, pitch: Float = 0.036f, perLetter: Float = 0.0067f) = texts.mapIndexed { row, text ->
        val base = top + row * pitch
        val high = if (text.any { it.isUpperCase() || it.isDigit() || it in "bdfhklt" }) 0.48f else 0.37f
        text to CoverBox(0.548f, base - pitch * high, 0.548f + text.length * perLetter, base + if (text.any { it in "gjpqy,;" }) pitch * 0.14f else 0f)
    }

    private fun whole(vararg texts: String, pitch: Float = 0.036f): Boolean {
        val card = cardLines(*texts, pitch = pitch)
        return descriptionLines(card).all { it } && paragraphs(card).size == 1
    }

    @Test fun aSentenceGoesOnWhateverItsNextLineStartsWith() {
        // Lines of GTA 6's cards that broke before a name, a number or a last word.
        for (pitch in listOf(0.036f, 0.045f)) {
            assertTrue(whole("Poolside bar at the Beach Rose", "Apartments serving beer,", "cocktails, and other drinks.", pitch = pitch))
            assertTrue(whole("Steal a Benefactor Dubsta and sell it to", "Randy at Leonida Auto World.", pitch = pitch))
            assertTrue(whole("Vice City throwback, Malibu", "Club and all.", pitch = pitch))
            assertTrue(whole("Meet her in town at Los Bollos in", "Peacock Bay.", pitch = pitch))
            assertTrue(whole("An illustrated card featuring Chastity,", "winner of America's Next Top Hooker", "2015.", pitch = pitch))
            assertTrue(whole("Survive a freefall from 40 feet", "20 times.", pitch = pitch))
            assertTrue(whole("Catch a stoplight parrotfish larger than", "2 lbs.", pitch = pitch))
        }
    }

    @Test fun aFactAndACardsRowsStayApartFromItsText() {
        val fact = cardLines("Collectibles to sell there", top = 0.4565f)
        val text = cardLines("Pawn shop that buys collectibles, like", "cards, doubloons, and", "meteorites")
        val rows = cardLines("SECURITY", "TAKE VALUE", top = 0.62f)
        val card = fact + text + rows
        val described = card.indices.filter { descriptionLines(card)[it] }
        assertTrue(described.containsAll(listOf(1, 2, 3)) && 4 !in described && 5 !in described)
        assertEquals(listOf("Pawn shop that buys collectibles, like", "cards, doubloons, and", "meteorites"),
            paragraphs(described.map { card[it] }).last().map { card[described[it]].first })
    }

    @Test fun titlesOfAListAreNotOneSentence() {
        val list = listOf("The Stagger Effect Pt. 1" to CoverBox(0.092f, 0.251f, 0.224f, 0.273f),
            "Report O4" to CoverBox(0.095f, 0.297f, 0.141f, 0.320f), "The Stagger Effect Pt. 2" to CoverBox(0.095f, 0.327f, 0.229f, 0.349f))
        assertFalse(descriptionLines(list)[1])
        // A message whose first sentence fills a line stays one text ("Heard the job went well." / "That Lucia, …").
        val message = listOf("Heard the job went well." to CoverBox(0.597f, 0.614f, 0.734f, 0.637f), "That Lucia, she's a keeper." to CoverBox(0.597f, 0.642f, 0.748f, 0.669f),
            "Wish l'd met Lori when l" to CoverBox(0.596f, 0.671f, 0.733f, 0.696f), "was your age. Don't screw" to CoverBox(0.597f, 0.704f, 0.749f, 0.726f))
        assertEquals(1, paragraphs(message).size)
    }

    @Test fun aRowCutAtItsSymbolsIsRead() {
        // "like / cards ◆ doubloons ◆ and / meteorites": OCR gave the row in two pieces, out of order.
        val lines = listOf(ocrLine("Pawn", "shop", "that", "buys", "collectibles,", "like", left = 1052, top = 470),
            ocrLine("doubloons", "and", left = 1188, top = 508), ocrLine("cards", left = 1052, top = 508),
            ocrLine("meteorites", left = 1052, top = 546))
        assertEquals(listOf("Pawn shop that buys collectibles, like cards doubloons and meteorites"),
            units(*lines.map { block(it) }.toTypedArray()).map { it.text })
    }

    @Test fun aListsIconsAreNotRead() {
        fun row(vararg words: String, left: Int, top: Int) = block(ocrLine(*words, left = left, top = top))
        val read = units(row("Heist", "Planning", left = 157, top = 320), row("Meet", "Bret", left = 157, top = 510), row("Deliver", "Packages", left = 157, top = 640),
            row("Recover", "Pete's", "Plane", left = 157, top = 700), block(OcrLine("BD Join Billy", OcrRect(125, 580, 300, 604), null, listOf(
                OcrElement("BD", OcrRect(125, 580, 149, 604), 1f), OcrElement("Join", OcrRect(157, 580, 200, 604), 1f), OcrElement("Billy", OcrRect(208, 580, 300, 604), 1f)), 1f, 0f)))
        assertTrue(read.any { it.text == "Join Billy" }, read.toString())
    }

    @Test fun streetsAndIslandsKeepTheirNames() {
        for (name in listOf("NW 4th Ave", "Catalan sland", "Catalan Island")) assertTrue(isPlaceName(name), name)
        // An entry of the list beside the map is no name on the map.
        val list = listOf("Heist Planning", "Meet Bret", "Join Billy", "Recover Pete's Plane").mapIndexed { row, text -> at(text, 0.146f, 0.3f + row * 0.06f) }
        val map = list + at("Visit Andy's New House", 0.146f, 0.78f) + at("Bayside", 1.2f, 0.3f) + at("SET DESTINATION", 1.5f, 0.9f)
        assertEquals(listOf("Bayside"), mapLabels(map).map { map[it].first })
    }

    @Test fun aSlidingRowTakesTheCardsTitle() {
        // GTA 6's map: the chosen row is too long and slides, every read has another piece of it.
        fun row(text: String, left: Float, top: Float) = CoverUnit(text, CoverBox(left, top, 0.257f, top + 0.024f), 0.024f)
        val rows = listOf("Dre'Quan's Gift" to 0.18f, "Pawn a Collectible Card" to 0.24f, "Collect Moses' Gift" to 0.36f, "Collect your Grotti Cheetah" to 0.42f)
            .map { (text, top) -> row(text, 0.082f, top) }
        val title = CoverUnit("COLLECT YOUR PEEWEES REWARDS", CoverBox(0.548f, 0.455f, 0.760f, 0.479f), 0.024f)
        for (piece in listOf("(Olect Your Peewees Rewards", "(?)ollect Your Peewees Rewc", "Your Peewees Rewards", "Collect Your Peewees Rew", "ct Your Peewees Rewards")) {
            val seen = withSlidingRows(rows + row(piece, 0.060f, 0.476f) + title)
            assertEquals("Collect Your Peewees Rewards", seen[4].text, piece)
            assertEquals(0.082f, seen[4].box.left, piece)
            assertEquals(rows + title, seen - seen[4])
        }
    }

    @Test fun aListsRowStartsBesideItsIcon() {
        fun row(text: String, left: Float, top: Float) =
            CoverUnit(text, CoverBox(left, top, 0.082f + ScreenLabelRoom.textWidth(text) * 0.0132f, top + 0.024f), 0.024f)
        val list = listOf(row("Pawn a Collectible Card", 0.082f, 0.24f), row("Collect Moses' Gift", 0.081f, 0.36f), row("Find Cars for Wyman", 0.082f, 0.53f))
        assertEquals(0.082f, withListStarts(list + row("Dre'Quan's Gift", 0.055f, 0.18f)).last().box.left)
        // A centred column stays centred ("Strong" over "Hold").
        fun centred(text: String, width: Float, top: Float) = CoverUnit(text, CoverBox(0.489f - width / 2, top, 0.489f + width / 2, top + 0.02f), 0.02f)
        val values = listOf(centred("Hold", 0.018f, 0.5f), centred("Hold", 0.018f, 0.6f), centred("Hold", 0.018f, 0.74f), centred("Strong", 0.029f, 0.42f))
        assertEquals(values, withListStarts(values))
        // A row that is indented less keeps its place.
        val heading = CoverUnit("Stunt spots", CoverBox(0.055f, 0.6f, 0.055f + ScreenLabelRoom.textWidth("Stunt spots") * 0.0132f, 0.624f), 0.024f)
        assertEquals(list + heading, withListStarts(list + heading))
    }

    @Test fun aHeadingWithAZeroIsNoPlate() {
        fun plate(text: String) = isPlateLike(listOf(SceneTextLine(text, 0f, 0f, 1f, 1f, 0f, 1f, emptyList())))
        assertFalse(plate("STUNT SP0TS"))
        assertEquals("STUNT SPOTS", zeroAsLetter("STUNT SP0TS"))
        assertTrue(plate("FX1 73B"))
        assertEquals("AB0CD", zeroAsLetter("AB0CD"))
        assertEquals("set destination", uiCommandKey("SETDESTINATION"))
        assertEquals("set destination", uiCommandKey("STOESTINATON"))
        assertNull(uiCommandKey("SELF DESTRUCTION"))
    }

    @Test fun theMapsButtonsStandStillWhileItIsDragged() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500L)
        fun seen(text: String, turkish: String, box: CoverBox) = CoverObservation(CoverUnit(text, box, box.height, prompt = true), CoverMatch(turkish, turkish, true))
        val add = CoverBox(0.893f, 0.852f, 0.959f, 0.876f)
        val view = CoverBox(0.919f, 0.804f, 0.959f, 0.828f)
        val set = CoverBox(0.872f, 0.901f, 0.959f, 0.924f)
        var now = 0L
        fun read(vararg items: CoverObservation) = tracker.observe(items.toList(), now.also { now += 333 })
        read(seen("ADD MARKER", "İŞARET EKLE", add), seen("3D VIEW", "3B GÖRÜNÜM", view), seen("SET DESTINATION", "HEDEF BELİRLE", set))
        // A road read as part of it, another way each time.
        for (n in 1..12) read(seen("ADD MARKER", "İŞARET EKLE", add.copy(left = add.left - 0.03f * (n % 3), right = add.right + 0.02f * (n % 2))), seen("3D VIEW", "3B GÖRÜNÜM", view))
        // "SET DESTINATION" was not read for four seconds: its neighbours are, so it is there.
        assertEquals(setOf(add, view, set), tracker.current().map { it.box }.toSet())
        // It is a button of the map, however often it was read in another way.
        assertEquals("3d view", CoverItem(1, "", view, 0.02f, source = "D VEW X8\n3D VIEW").commandKey())
    }
}
