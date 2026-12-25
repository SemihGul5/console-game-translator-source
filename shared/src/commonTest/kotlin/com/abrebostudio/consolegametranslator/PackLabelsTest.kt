package com.abrebostudio.consolegametranslator

import kotlin.test.*

/** GTA 6's map with a pack: labels read with their icons, names of cars and counties (25 Dec log). */
class PackLabelsTest {
    private val memory = GameTranslationMemory.parse("test-game", "en", "tr", testPack(
        "Steal the Coquette D10" to "Coquette D10'u Çalın", "The Cartel Heist" to "Kartel Soygunu",
        "Join Billy on a Job" to "Bir İşte Billy'ye Katıl", "Randy's Wish List" to "Randy'nin İstek Listesi",
        "Unknown Location" to "Bilinmeyen Konum", "Scope Out the Bank" to "Bankayı İncele",
        "Pfister Growler" to "Pfister Growler", "Benefactor Dubsta" to "Benefactor Dubsta", "Piccia Furia" to "Piccia Furia",
        "Ocelot Jugular" to "Ocelot Jugular", "Waxman Island" to "Waxman Adası", "Go to the bank and wait there." to "Bankaya git ve orada bekle.",
        "North Mariana County" to "Kuzey Mariana County", "SHOP" to "SHOP"))

    private fun line(text: String, left: Float = 0.06f, top: Float = 0.4f, letter: Float = 0.008f): CoverWordLine {
        var x = left
        val words = text.split(' ').map { word -> CoverWord(word, CoverBox(x, top, x + word.length * letter, top + 0.025f)).also { x += (word.length + 1) * letter } }
        return CoverWordLine(CoverLine(text, CoverBox(left, top, x - letter, top + 0.025f)), words)
    }
    private fun label(text: String, mapPage: Boolean = true) = asPackLabel(line(text), memory, mapPage).line.text

    @Test fun aHeadingLosesTheIconReadAsLetters() {
        for (read in listOf("ASTEAL THE COQUETTE DIO", "A STEAL THE COQUETTE DI0", "STEAL THE COQUETTE DIO")) assertEquals("STEAL THE COQUETTE D10", label(read, false))
        assertEquals("THE CARTEL HEIST", label("UTHE CARTEL HEIST"))
        assertEquals("Join Billy on a Job", label("8D Join Billy on a Job"))
        assertEquals("RANDY'S WISH LIST", label("IARANDY'S WISH LIST"))
        val icon = asPackLabel(line("ASTEAL THE COQUETTE DIO"), memory, true).line.box
        assertTrue(icon.left > 0.062f && icon.right == line("ASTEAL THE COQUETTE DIO").line.box.right)
    }

    @Test fun whatTheMapWritesBesideALabelIsNoPartOfIt() {
        assertEquals("Piccia Furia", label("Piccia Furia West Vice Dale County"))
        assertEquals("Piccia Furia", label("Piccia Furia West Vice pale County"))
        assertEquals("Unknown Location", label("Unknown Location VAaCitv"))
        assertEquals("Ocelot Jugular", label("atsonBay AOcelot Jugular"))
        assertEquals("Piccia Furia West Vice Dale County", label("Piccia Furia West Vice Dale County", mapPage = false))
    }

    @Test fun aLineThePackDoesNotKnowStaysWhole() {
        for (read in listOf("Go to Waxman Island", "NO UNKNOWN LOCATION", "Scope Out the Bank", "Go to the bank and wait there.", "My Pfister Growler"))
            assertEquals(read, label(read))
    }

    @Test fun placeNamesOnTheMapAreKnownWhenMisread() {
        for (name in listOf("Salton Memorial lsland", "Salton Memorial island", "North Mariana ounty", "North Mariana County", "Port Viee ty",
            "Atlantic Ocean", "West Vice Dale County", "South Vice-DaleCounty")) assertTrue(isMapPlaceName(name), name)
        for (text in listOf("Steal the Coquette D10", "Scope Out the Bank", "Go to Waxman Island", "Drive to the island", "CLOSE MENU",
            "on Waxman Island.", "THE CARTEL HEIST", "Unknown Location", "Explore Waxman Island")) assertFalse(isMapPlaceName(text), text)
    }

    @Test fun aNameThePackKeepsIsNotTranslated() {
        assertTrue(memory.keepsName("Pfister Growler"))
        for (text in listOf("SHOP", "The Cartel Heist", "Nobody Knows")) assertFalse(memory.keepsName(text), text)
    }

    @Test fun carNamesOnTheMapStayWithAnyPackAndWithoutOne() {
        for (name in listOf("Pfister Growler", "GBenefactor Dubsta", "8Ascot Paragon", "S Pegassi Toros", "GALLIVANTER BALLER ST-D", "Grotti Monster", "Pegasi Tempesta", "Scot Paragon"))
            assertTrue(isVehicleName(name), name)
        for (text in listOf("Steal a Pegassi Tempesta and sell it", "Bravado is here.", "Bravado", "DWNPLY's Car", "Pegassi for the boss", "Rapid Response", "RANDY'S WISH LIST")) assertFalse(isVehicleName(text), text)
    }

    @Test fun aWordOfAPlacesNameIsNoLabel() {
        for (word in listOf("City", "Citv", "ounty", "Beach", "Bay", "Oceen")) assertTrue(isMapNameWord(word), word)
        for (word in listOf("NONE", "LOW", "HIGH", "TARGETS", "Drones", "Security", "Gym", "Style", "GOODS", "Racing")) assertFalse(isMapNameWord(word), word)
    }

    @Test fun businessesOnTheMapKeepTheirNames() {
        val pack = GameTranslationMemory.parse("test-game", "en", "tr", testPack("Fleeca Bank" to "Fleeca Bankası",
            "Ajax Gym Deli/Cafe" to "Ajax Gym Şarküteri/Kafe", "Vice City Hospital" to "Vice City Hastanesi", "Gym" to "Spor Salonu",
            "The Fitz-Gerald Rooftop Bar" to "The Fitz-Gerald Çatı Barı", "Community Center" to "Toplum Merkezi", "Ajax Gym Job" to "Ajax Spor Salonu İşi",
            "Enter Ajax Gym" to "Ajax Gym'e girin", "Scope Out the Bank" to "Bankayı İncele", "Lucia Returns" to "Lucia Dönüyor"))
        for (name in listOf("Fleeca Bank", "FLEECA BANK", "Ajax Gym Deli/Cafe", "Vice City Hospital", "The Fitz-Gerald Rooftop Bar"))
            assertTrue(pack.namesABusiness(name), name)
        for (text in listOf("Gym", "Community Center", "Ajax Gym Job", "Enter Ajax Gym", "Scope Out the Bank", "Lucia Returns")) assertFalse(pack.namesABusiness(text), text)
    }

    @Test fun aDescriptionTranslatedTwoWaysIsStillTranslated() {
        val pack = GameTranslationMemory.parse("test-game", "en", "tr", testPack(
            "Pawn shop that buys collectibles, like cards, doubloons, and meteorites." to "Kart, doblon ve gök taşı satın alan rehinci.",
            "Pawn shop that buys collectibles, like cards, doubloons and meteorites." to "Kart, doblon ve göktaşı gibi eşyaları alan rehinci.",
            "Meditate Around Leonida" to "Leonida Genelinde Meditasyon Yap", "Meditate as Lucia" to "Lucia Olarak Meditasyon Yap"))
        for (read in listOf("Pawn shop that buys collectibles, like cards ! doubloons and meteorites", "Pawn shop that buys collectibles, like cards e doubloons and meteorites"))
            assertEquals("Kart, doblon ve gök taşı satın alan rehinci.", pack.labelOr(pack.findExact(read), read)?.target)
        assertEquals("Meditate Around Leonida", pack.cutLabel("Meditate Around Leor"))
        val row = listOf("Meditate" to 0.10f, "Around" to 0.15f, "Leor" to 0.20f, ">" to 0.24f).map { (text, left) -> CoverWord(text, CoverBox(left, 0.4f, left + 0.03f, 0.425f)) }
        val line = CoverWordLine(CoverLine("Meditate Around Leor >", CoverBox(0.10f, 0.4f, 0.27f, 0.425f)), row)
        assertEquals("Meditate Around Leonida", asPackLabel(line, pack, true).line.text)
        assertEquals(null, pack.cutLabel("Meditate Around Vice"))
        assertEquals(null, pack.cutLabel("Meditate as Lucia"))
    }

    @Test fun aPortraitReadAsALetterIsNoPartOfTheTitlesBox() {
        // "SCOPE" itself starts at 0.577 (as "OUT" and "THE" are spaced); its portrait made the word start at 0.553.
        val high = 0.025f
        val words = listOf(Triple("RScOPE", 0.553f, 0.617f), Triple("OUT", 0.623f, 0.647f), Triple("THE", 0.653f, 0.677f), Triple("BANK", 0.683f, 0.715f))
            .map { (text, left, right) -> CoverWord(text, CoverBox(left, 0.4f, right, 0.4f + high)) }
        val box = asPackLabel(CoverWordLine(CoverLine("RScOPE OUT THE BANK", CoverBox(0.553f, 0.4f, 0.715f, 0.4f + high)), words), memory, true).line.box
        assertTrue(box.left in 0.568f..0.581f, "${box.left}")
    }

    @Test fun headingsOverMissionsAreNoPlaces() {
        for (text in listOf("THE CARTEL HEIST", "RANDY'S WISH LIST")) assertFalse(isPlaceTitle(text), text)
        for (text in listOf("LEROY'S", "THE WONDER WHALE")) assertTrue(isPlaceTitle(text), text)
    }

    @Test fun theMapInFrontOfACardsLineIsCutOff() {
        val above = line("Randy wants the Invetero Coquette stolen from the", left = 0.548f, top = 0.50f, letter = 0.005f)
        val mixed = line("VICE-DALE COL on Waxman Island.", left = 0.408f, top = 0.53f, letter = 0.01f)
        // "on" stands at 0.548 as the line above does.
        assertEquals("on Waxman Island.", withoutMapInFront(listOf(0 to above, 0 to mixed), 16f / 9f)[1].second.line.text)
        assertEquals("on Waxman Island.", withoutMapInFront(listOf(0 to line("on Waxman Island.", left = 0.548f, top = 0.53f), 0 to above), 16f / 9f)[0].second.line.text)
    }

    @Test fun aCardsSentenceStaysOneCoverWhenTheMapStandsInFrontOfItsLastLine() {
        fun words(vararg parts: Triple<String, Int, Int>, top: Int, high: Int) = parts.map { (text, left, right) ->
            OcrElement(text, OcrRect(left, top, right, top + high), 0.9f) }.let { elements ->
            val box = OcrRect(elements.first().boundingBox!!.left, top, elements.last().boundingBox!!.right, top + high)
            OcrLine(elements.joinToString(" ") { it.text }, box, null, elements, 0.9f, 0f) }
        fun block(line: OcrLine) = OcrTextBlock(line.text, line.boundingBox, listOf(line))
        for (glued in listOf(false, true)) {
        val lines = listOf(
            words(Triple("Randy", 1052, 1110), Triple("wants", 1118, 1170), Triple("the", 1178, 1206), Triple("Invetero", 1214, 1290), Triple("Coquette", 1298, 1385), Triple("D10", 1393, 1425), top = 522, high = 24),
            words(Triple("stolen", 1052, 1108), Triple("from", 1116, 1160), Triple("the", 1168, 1196), Triple("Venezuelans", 1204, 1330), Triple("operating", 1338, 1428), top = 552, high = 24),
            // The county's large capitals make the row's box tall.
            if (glued) words(Triple("VICE-DALE", 662, 900), Triple("COLon", 920, 1084), Triple("Waxman", 1092, 1172), Triple("Island.", 1180, 1240), top = 568, high = 48)
            else words(Triple("VICE-DALE", 662, 900), Triple("COL", 920, 1030), Triple("on", 1060, 1084), Triple("Waxman", 1092, 1172), Triple("Island.", 1180, 1240), top = 568, high = 48),
            words(Triple("RECENTER", 1720, 1840), top = 820, high = 24),
            // "Vice City" with only its second word read.
            words(Triple("Citv", 1340, 1540), top = 660, high = 40),
            // Cut off at the frame's edge.
            words(Triple("Cat", 1882, 1910), top = 990, high = 24))
        val units = screenCoverUnits(lines.map(::block), 1920, 1080, floatArrayOf(0f, 0f, 1f, 1f), memory, menu = true).map { it.text }
        assertEquals(setOf("Randy wants the Invetero Coquette D10 stolen from the Venezuelans operating on Waxman Island.", "RECENTER"), units.toSet())
        }
    }

    @Test fun theMapPageKeepsNamesAndCoversTheRest() {
        fun ocr(text: String, left: Int, top: Int): OcrTextBlock {
            var x = left
            val words = text.split(' ').map { word -> OcrElement(word, OcrRect(x, top, x + 14 * word.length, top + 26), 0.9f).also { x += 14 * word.length + 14 } }
            val box = OcrRect(left, top, x - 14, top + 26)
            return OcrTextBlock(text, box, listOf(OcrLine(text, box, null, words, 0.9f, 0f)))
        }
        val blocks = listOf(ocr("UTHE CARTEL HEIST", 40, 200), ocr("Pfister Growler", 160, 300), ocr("GBenefactor Dubsta", 130, 360),
            ocr("Piccia Furia West Vice Dale County", 160, 420), ocr("North Mariana ounty", 900, 900), ocr("etnty", 700, 300),
            ocr("ASTEAL THE COQUETTE DIO", 1050, 480), ocr("RECENTER", 1720, 820))
        val units = screenCoverUnits(blocks, 1920, 1080, floatArrayOf(0f, 0f, 1f, 1f), memory, menu = true)
        assertEquals(setOf("THE CARTEL HEIST", "STEAL THE COQUETTE D10", "RECENTER"), units.map { it.text }.toSet())
    }
}
