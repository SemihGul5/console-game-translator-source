package com.abrebostudio.consolegametranslator

import kotlin.test.*

class MenuTextTest {
    /** couchsubs test frame gta6-menu-harita (1920x1080), line by line. */
    private val mapLines = listOf(
        "12:00 pm", "L1", "JASON & LUCIA", "MAP", "BRIEF", "PROGRESS", "R1", "ISLAND DREAMS",
        "Keep an eye on the bachelor party", "while searching Kenton's dive spot for", "treasure.",
        "RECENTER L3", "2D VIEW R3", "ADD MARKER", "SET DESTINATION", "EXIT O",
    )

    @Test
    fun menusAreRecognisedByTheirInterfaceWords() {
        assertTrue(menuCommandHits(mapLines) >= MenuText.MIN_HITS)
        // gta6-menu-gorevler: only the tab bar, read as one line.
        assertTrue(menuCommandHits(listOf("12:00 pm", "L1 JASON & LUCIA MAP BRIEF PROGRESS R1", "ISLAND DREAMS")) >= MenuText.MIN_HITS)
        assertTrue(menuCommandHits(listOf("Subtitles", "On", "Brightness", "Audio", "Back", "Select")) >= MenuText.MIN_HITS)
    }

    @Test
    fun gameplayIsNoMenu() {
        assertEquals(0, menuCommandHits(listOf("Lucia: Could I have another ice water, please?")))
        assertEquals(0, menuCommandHits(listOf("Follow the plane")))
        // A GTA 6 chat (22 Dec log): "options" and "No" in a message beside the phone's own buttons are no menu.
        assertTrue(menuCommandHits(listOf("Dre'Quan", "Don't really have any options, No", "New message", "SCROLL", "SEND", "BACK O")) < MenuText.MIN_HITS)
        assertEquals(0, menuCommandHits(listOf("you got a map or some settings for this")))
        assertTrue(menuCommandHits(listOf("Map Brief Progress Stats")) >= MenuText.MIN_HITS)
        assertEquals(0, menuCommandHits(listOf("BORN TO FISH", "ED TO ORK!")))
        assertEquals(0, menuCommandHits(listOf("Parry", "Bolt x5", "Foot Soldier Cap x1", "Flask of Crimson Tears")))
        // A road sign and a one-word answer are not two menu words.
        assertTrue(menuCommandHits(listOf("EXIT", "Yes.", "OK")) < MenuText.MIN_HITS)
        assertTrue(menuCommandHits(listOf("MAP", "HIGH", "ON")) < MenuText.MIN_HITS)
    }

    @Test
    fun interfaceWordsKeepTheEnglishCase() {
        assertEquals("ÇIK", uiCommandTurkish("EXIT O"))
        assertEquals("HEDEF BELİRLE", uiCommandTurkish("SET DESTINATION"))
        assertEquals("2B GÖRÜNÜM", uiCommandTurkish("2D VIEW R3"))
        assertEquals("ORTALA", uiCommandTurkish("RECENTER L3"))
        assertEquals("Çık", uiCommandTurkish("Exit"))
        assertEquals("İşaret Ekle", uiCommandTurkish("Add Marker"))
        assertEquals("Çok Düşük", uiCommandTurkish("Very Low"))
        assertEquals("Altyazılar", uiCommandTurkish("Subtitles"))
        assertNull(uiCommandTurkish("ISLAND DREAMS"))
        assertNull(uiCommandTurkish("Keep an eye on the bachelor party"))
        assertTrue(isUiCommand("CLOSE MENU"))
    }

    @Test
    fun numbersAndTimesAreNotTranslated() {
        listOf("124 ft", "$233", "12:00 pm", "2:38 pm", "9.33 km", "350 m", "\$2,900 - \$3,500").forEach {
            assertTrue(isMeasureOrTime(it), it)
        }
        listOf("788 m A", "1.2 km A").forEach { assertTrue(isWaypointDistance(it), it) }
        listOf("788 m", "5 m away", "2 mi North", "BOLT 5 A").forEach { assertFalse(isWaypointDistance(it), it) }
        listOf("Bolt x5", "Sunbelt Hwy", "STYLE", "2D VIEW").forEach { assertFalse(isMeasureOrTime(it), it) }
    }

    @Test
    fun labelLinesAndDescriptions() {
        assertTrue(isMenuLabelLine("SET DESTINATION"))
        assertTrue(isMenuLabelLine("HELP KIRK FIND MR. MANGROVE"))
        assertTrue(isMenuLabelLine("Illegal Operations"))
        assertFalse(isMenuLabelLine("Keep an eye on the bachelor party"))
    }

    @Test
    fun menuStaysUpBetweenReadsAndEndsOnce() {
        val state = MenuState(holdMillis = 2_000)
        assertTrue(state.observe(5, 1_000))
        assertFalse(state.ended(1_000))
        assertTrue(state.observe(0, 2_500))
        assertFalse(state.observe(0, 3_100))
        assertTrue(state.ended(3_100))
        assertFalse(state.ended(3_800))
    }

    @Test
    fun theMapPageEndsAtOnceAndASpokenLineEndsAGuess() {
        val state = MenuState(holdMillis = 2_000)
        state.observeMap(up = true, hits = 0, still = false)
        assertTrue(state.observe(2, 1_000))
        // The panel has gone and nothing of another page is there: closed. With the next tab's words it goes on.
        state.observeMap(up = false, hits = 0, still = false)
        assertFalse(state.observe(0, 1_300))
        state.observeMap(up = true, hits = 0, still = false)
        assertTrue(state.observe(2, 1_600))
        state.observeMap(up = false, hits = 5, still = false)
        assertTrue(state.observe(5, 1_900))
        // Many interface words: a spoken line changes nothing. Few: no menu, nor again right after it.
        assertFalse(state.dialogue(2_000))
        assertTrue(state.observe(2, 2_100))
        assertTrue(state.dialogue(2_200))
        assertFalse(state.observe(2, 2_500))
        assertTrue(state.observe(5, 2_600))
    }

    @Test
    fun aSpokenLineIsToldFromAMenusRows() {
        val centre = px(700, 900, 1220, 940)
        assertTrue(isSpokenLine(listOf("Jason: Get in the car." to centre)))
        assertTrue(isSpokenLine(listOf("Lucia: We need to go right now, before" to centre, "they find us." to px(850, 945, 1070, 985))))
        assertFalse(isSpokenLine(listOf("Difficulty: Hard" to centre)))
        assertFalse(isSpokenLine(listOf("Jason: Get in the car." to px(100, 900, 500, 940))))
        assertFalse(isSpokenLine(List(4) { "Jason: Get in the car." to centre }))
        assertFalse(isSpokenLine(listOf("SET DESTINATION" to centre)))
    }

    private fun px(left: Int, top: Int, right: Int, bottom: Int) =
        CoverBox(left / 1920f, top / 1080f, right / 1920f, bottom / 1080f)

    @Test
    fun turkishGoesBesideTheEnglishWhereThereIsRoom() {
        val recenter = px(1672, 778, 1792, 814)
        val view = px(1693, 830, 1792, 866)
        val jasonLucia = listOf(px(980, 62, 1090, 108), px(1105, 62, 1130, 108), px(1135, 62, 1225, 108))
        val map = px(1288, 62, 1357, 108)
        val brief = px(1420, 62, 1512, 108)
        val icons = listOf(px(1805, 780, 1840, 815), px(1805, 832, 1840, 867))
        val words = listOf(recenter, view, map, brief) + jasonLucia + icons
        val placed = MenuLayout.beside(listOf(1 to recenter, 2 to view, 3 to map), words)
        // The legend on the right: the Turkish stands left of each line, the buttons stay free.
        val left = placed[1]!!
        assertTrue(left.right < recenter.left && left.top == recenter.top)
        assertTrue(placed[2]!!.right < view.left)
        // A tab between other tabs: below it.
        assertTrue(placed[3]!!.top > map.bottom)
        assertTrue(placed[3]!!.left == map.left)
    }

    @Test
    fun noRoomMeansTheUsualCover() {
        val title = px(100, 100, 600, 140)
        val words = listOf(title, px(20, 100, 95, 140), px(610, 100, 1900, 140), px(100, 145, 1900, 200))
        assertNull(MenuLayout.beside(listOf(1 to title), words)[1])
    }

    @Test
    fun aDescriptionReadLineByLineStaysOneText() {
        // 29 Nov log: the map card's lines came as separate blocks and were translated one by one.
        val lines = listOf(
            "DONNIE'S TRAILER" to CoverBox(0.27f, 0.336f, 0.43f, 0.370f),
            "\$ No goods to sell" to CoverBox(0.27f, 0.390f, 0.42f, 0.422f),
            "Donnie will pay for any narcotics," to CoverBox(0.27f, 0.439f, 0.52f, 0.471f),
            "jewelry and marked bills dropped off" to CoverBox(0.27f, 0.475f, 0.53f, 0.507f),
            "at his trailer." to CoverBox(0.27f, 0.507f, 0.38f, 0.539f),
            "NARCOTICS" to CoverBox(0.29f, 0.551f, 0.37f, 0.580f),
            "JEWELRY" to CoverBox(0.29f, 0.599f, 0.36f, 0.628f),
        )
        val described = descriptionLines(lines)
        assertEquals(listOf(false, false, true, true, true, false, false), described.toList())
        // "Colorful souvenir store in an artist / Village, selling accessories and summer / wear."
        val shop = descriptionLines(listOf(
            "Wonder Whale" to CoverBox(0.55f, 0.385f, 0.66f, 0.420f),
            "Colorful souvenir store in an artist" to CoverBox(0.55f, 0.429f, 0.80f, 0.464f),
            "Village, selling accessories and summer" to CoverBox(0.55f, 0.467f, 0.81f, 0.502f),
            "wear." to CoverBox(0.55f, 0.510f, 0.59f, 0.545f),
            "STYLE" to CoverBox(0.55f, 0.549f, 0.60f, 0.580f),
        ))
        assertEquals(listOf(false, true, true, true, false), shop.toList())
        // A list of entries stays a list.
        val list = descriptionLines(listOf(
            "Illegal Operations" to CoverBox(0.05f, 0.18f, 0.20f, 0.21f),
            "Donnie's Trailer" to CoverBox(0.05f, 0.24f, 0.19f, 0.27f),
            "Brian's Lockup" to CoverBox(0.05f, 0.30f, 0.18f, 0.33f),
        ))
        assertEquals(listOf(false, false, false), list.toList())
    }

    @Test
    fun namesStayAsTheGameShowsThem() {
        // 29 Nov log: "Key Lento" -> "Anahtar lento", "Maroon Key" -> "Bordo anahtarı".
        listOf(
            "Key Lento", "Maroon Key", "Gambit Bay", "Shoeless Keys", "Cottonmouth Lake", "on Key", "Sunbelt Hwy",
            "Sunset Dr", "Lake Leonida", "Port Gellhorn", "KEY LENTO",
            // 29 Nov second log
            "Pelican Valley Outpost", "O Pelican Valley Outpost", "MARIANA COUNTY", "HAMLET BACKYARD", "SUNRISE RV PARK",
        ).forEach { assertTrue(isPlaceName(it), it) }
        listOf("Meet Brian", "Earn Money", "Illegal Operations", "Key Bindings", "Sound Effects", "Set Destination",
            "Come back at night", "MEET BRIAN", "RETURN TO THE CAMP", "Fishing Shacks", "Stunt Jumps", "Search the Dive Sites",
            "Return to the docks").forEach { assertFalse(isPlaceName(it), it) }
        assertTrue(isNamePair("JASON & LUCIA"))
        assertFalse(isNamePair("JASON & LUCIA MAP BRIEF"))
        listOf("LEROY'S", "THE WONDER WHALE", "PAY 'N' SPRAY - PORT GELLHORN", "DONNIE'S TRAILER").forEach {
            assertTrue(isPlaceTitle(it), it)
        }
        listOf("MEET BRIAN", "HELP KIRK FIND MR. MANGROVE", "EARN MONEY", "Leroy's").forEach { assertFalse(isPlaceTitle(it), it) }
    }

    @Test
    fun aListIconReadAsLettersComesOff() {
        assertEquals("Donnie's Trailer", withoutListIcon("P Donnie's Trailer"))
        assertEquals("Help Kirk Find Mr. Mangrove", withoutListIcon("KA Help Kirk Find Mr. Mangrove"))
        assertEquals("Brian's Lockup", withoutListIcon("a Brian's Lockup"))
        assertEquals("Meet Brian", withoutListIcon("6 Meet Brian"))
        assertNull(withoutListIcon("Meet Brian"))
        assertNull(withoutListIcon("Donnie will pay"))
    }

    @Test
    fun aCardsTextStaysTogetherWithAListBesideIt() {
        // 29 Nov second log: a list entry at the left ("Meditate Around Leor >") stood between
        // the card's lines in reading order and cut the card's text into three covers.
        val lines = listOf(
            "Colorful souvenir store in an artist" to CoverBox(0.55f, 0.433f, 0.80f, 0.463f),
            "Meditate Around Leor > T" to CoverBox(0.05f, 0.440f, 0.22f, 0.470f),
            "village, selling accessories and summer" to CoverBox(0.55f, 0.469f, 0.81f, 0.499f),
            "wear." to CoverBox(0.55f, 0.510f, 0.59f, 0.540f),
        )
        assertEquals(listOf(listOf(0, 2, 3), listOf(1)), paragraphs(lines))
    }

    @Test
    fun theLegendIsKnownAsOcrMisspellsIt() {
        // 29 Nov third log: legend lines dropped as garbled or unsettled made the covers blink.
        mapOf(
            "ADD MARKERO" to "İŞARET EKLE", "ADD HARKER O" to "İŞARET EKLE", "EADD MARKER O" to "İŞARET EKLE",
            "SET DESTINATON" to "HEDEF BELİRLE", "SET DESTINATNON" to "HEDEF BELİRLE", "FSET DESTINATION" to "HEDEF BELİRLE",
            "3D VEW R)" to "3B GÖRÜNÜM", "3D VIEM R3)" to "3B GÖRÜNÜM", "RECENTER L3)" to "ORTALA", "RECENTER 3" to "ORTALA",
            "EXITO" to "ÇIK", "SET DESTINATION )" to "HEDEF BELİRLE",
        ).forEach { (ocr, turkish) -> assertTrue(uiCommandTurkish(ocr) == turkish, "$ocr -> ${uiCommandTurkish(ocr)}") }
        // Short words only exactly: "Bank" is no "Back".
        assertNull(uiCommandTurkish("Bank"))
        assertNull(uiCommandTurkish("Go"))
        assertNull(uiCommandTurkish("Gambit Bay"))
        assertEquals("KARAKTERLER", uiCommandTurkish("CHARACTERS"))
        assertEquals("KOLEKSİYONLAR", uiCommandTurkish("COLLECTIONS"))
        assertNull(uiCommandTurkish("COLLECTORS"))
    }
}
