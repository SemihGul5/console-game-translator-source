package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Labels of one list look alike (GTA 6's map buttons, Wolverine's settings; Dec 2026). */
class ScreenLabelGroupsTest {
    private fun item(id: Int, text: String, source: String, left: Float, top: Float, right: Float, height: Float) =
        CoverItem(id = id, text = text, box = CoverBox(left, top, right, top + height), lineHeight = height, source = source)

    private val legend = listOf(
        item(1, "ORTALA", "RECENTER", 0.913f, 0.755f, 0.957f, 0.024f),
        item(2, "2B GÖRÜNÜM", "2D VIEW", 0.913f, 0.804f, 0.959f, 0.021f),
        item(3, "İŞARET EKLE", "ADD MARKER", 0.891f, 0.853f, 0.959f, 0.020f),
        item(4, "HEDEF BELİRLE", "SET DESTINATION", 0.871f, 0.901f, 0.960f, 0.023f),
        item(5, "ÇIK", "EXIT", 0.936f, 0.949f, 0.958f, 0.021f),
    )
    private fun colours(ground: Int, text: Int = 0xFFFFFF, light: Int = 0xFFFFFF) = TextColours(ground, text).also { it.light = light }
    private fun font(item: CoverItem) = minOf(item.box.height * 0.95f,
        item.box.height * 0.95f * item.box.width * 1.05f / (ScreenLabelRoom.textWidth(item.text) * item.box.height * 0.95f * 9 / 16))

    @Test fun theMapsButtonsGetOneSizeAndOneRightEdge() {
        // Measured over the map: the letters' dark outline on light streets, white on the sea.
        val grounds = listOf(0x8197B6, 0x8096B4, 0x2D89A5, 0x2D86A4, 0x2F87A4)
        val measured = legend.mapIndexed { i, it -> it.id to
            colours(grounds[i], if (i < 3) 0x000104 else 0xFCFCFC, if (i == 2) 0x8090A0 else 0xFAFAFA) }.toMap()
        val (sent, looks) = ScreenLabelGroups.evened(legend, measured, emptyList())
        assertEquals(1, sent.map { it.box.right }.toSet().size)
        // A short label's box stays short.
        assertTrue(sent[4].box.width < sent[3].box.width * 0.5f, "${sent[4].box}")
        assertTrue(sent.maxOf { it.box.height } - sent.minOf { it.box.height } < 0.0001f)
        assertTrue(sent.maxOf(::font) / sent.minOf(::font) < 1.03f, sent.map(::font).toString())
        // Every English label stays covered.
        for ((old, new) in legend.zip(sent)) assertTrue(new.box.left <= old.box.left && new.box.right >= old.box.right - 0.004f)
        // Each keeps the colour behind it, never black; one letter colour, the disabled button's fainter.
        assertEquals(grounds, sent.map { looks.getValue(it.id).background })
        assertEquals(1, listOf(1, 2, 4, 5).map { looks.getValue(it).text }.toSet().size)
        assertTrue(looks.getValue(3).text != looks.getValue(1).text)
        // Each stands at the right, by its button: no room left over that would move the centred text away from it.
        for (item in sent) {
            val room = item.box.width / (item.box.height * 0.95f * 9 / 16) - ScreenLabelRoom.textWidth(item.text)
            assertTrue(room < 0.7f, "${item.text}: $room")
        }
    }

    @Test fun aLightMapGetsDarkLetters() {
        val (sent, looks) = ScreenLabelGroups.evened(legend, legend.associate { it.id to
            colours(if (it.id == 5) 0x99A0B3 else 0xC8CCD4, 0x101010) }, emptyList())
        for (item in sent) assertTrue(looks.getValue(item.id).text and 0xFF < 0x40)
    }

    @Test fun onAnEvenPanelTheButtonsKeepTheirColours() {
        val panel = legend.associate { it.id to colours(0x141830) }
        val (sent, looks) = ScreenLabelGroups.evened(legend, panel, emptyList())
        assertEquals(panel, looks)
        assertEquals(legend.map { it.text }, sent.map { it.text.trim() })
        // By their buttons too: one right edge, the text at its end.
        assertEquals(1, sent.map { it.box.right }.toSet().size)
        for (item in sent) assertTrue(item.box.width / (item.box.height * 0.95f * 9 / 16) - ScreenLabelRoom.textWidth(item.text) < 0.7f, item.text)
        assertEquals(1, sent.map { (it.box.height * 10_000).toInt() }.toSet().size)
    }

    @Test fun twoLabelsWithTheirButtonsAtTheLeftAreNotMoved() {
        // FF7 Remake: "(R1) Toggle Data" over "(O) Back", which end near each other by chance.
        val pair = listOf(item(1, "Verileri Değiştir", "Toggle Data", 0.90f, 0.85f, 0.955f, 0.022f), item(2, "Geri", "Back", 0.93f, 0.925f, 0.956f, 0.022f))
        val panel = pair.associate { it.id to colours(0x141830) }
        val (sent, _) = ScreenLabelGroups.evened(pair, panel, emptyList())
        assertEquals(pair.map { it.box.left }, sent.map { it.box.left })
        assertEquals("Geri", sent[1].text)
    }

    @Test fun aSettingsListIsWrittenAtOneSizeAndItsHeadingIsNot() {
        val list = listOf(
            item(1, "KONTROLLER", "CONTROLS", 0.041f, 0.060f, 0.183f, 0.042f),
            item(2, "Titreşim Modu", "Vibration Mode", 0.057f, 0.231f, 0.137f, 0.022f),
            item(3, "Titreşim Yoğunluğu", "Vibration Intensity", 0.057f, 0.278f, 0.167f, 0.023f),
            item(4, "Sinematik Titreşimi", "Cinematic Vibration", 0.057f, 0.326f, 0.150f, 0.018f),
            item(5, "Deneyimsel", "Experiential", 0.458f, 0.232f, 0.521f, 0.018f),
        )
        val sent = ScreenLabelGroups.evened(list, emptyMap(), emptyList()).first
        assertEquals(list[0], sent[0])
        val heights = sent.drop(1).map { it.box.height }
        assertTrue(heights.max() - heights.min() < 0.0001f, heights.toString())
        assertTrue(heights[0] in 0.020f..0.024f)
    }

    @Test fun aRowNeverReachesIntoTheNext() {
        val tight = (0 until 5).map { item(it + 1, "Satır", "Row", 0.1f, 0.2f + it * 0.036f, 0.2f, if (it == 2) 0.040f else 0.030f) }
        val sent = ScreenLabelGroups.evened(tight, emptyMap(), emptyList()).first
        assertTrue(sent.zipWithNext().all { (a, b) -> a.box.bottom <= b.box.top + 0.002f })
    }

    @Test fun rightToLeftTextIsNotPushed() {
        assertEquals("خروج", ScreenLabelGroups.endingRight("خروج", 10f))
        assertEquals("ÇIK", ScreenLabelGroups.endingRight("ÇIK", 1.5f))
        assertTrue(ScreenLabelGroups.endingRight("ÇIK", 8f).length > 10)
    }

    private val sea = TextColours(0x2D89A5, 0xFFFFFF)
    private val land = TextColours(0xB0B4C0, 0x101010)

    @Test fun coloursStayWhileTheMapIsDraggedAndChangeOnceWhenItRests() {
        val hold = ScreenColourHold()
        val shown = HashMap<Int, TextColours>()
        assertFalse(hold.update(shown, mapOf(1 to sea, 2 to sea), 0))
        assertEquals(sea, shown[1])
        // Three seconds of dragging: something else behind it at every read.
        var now = 0L
        repeat(9) { n -> now += 333; assertFalse(hold.update(shown, mapOf(1 to if (n % 2 == 0) land else sea, 2 to land), now)) }
        assertEquals(sea, shown[1])
        assertEquals(sea, shown[2])
        // It rests over the land: all of them change together, once.
        val changes = (1..12).filter { now += 333; hold.update(shown, mapOf(1 to land, 2 to land), now) }
        assertEquals(1, changes.size)
        assertTrue(changes[0] * 333 in 1_300..2_000, "after ${changes[0] * 333} ms")
        assertEquals(mapOf(1 to land, 2 to land), shown)
    }

    @Test fun thePanelBesideTheMapKeepsItsColour() {
        val hold = ScreenColourHold()
        val shown = HashMap<Int, TextColours>()
        val panel = TextColours(0x252C34, 0xF0F0F0)
        hold.update(shown, mapOf(1 to sea, 2 to panel), 0)
        val now = TextColours(0x2B2F38, 0xE7E7EB)
        val changes = (1..12).count { hold.update(shown, mapOf(1 to land, 2 to now), it * 333L) }
        assertEquals(1, changes)
        assertEquals(land, shown[1])
        assertEquals(panel, shown[2])
    }

    @Test fun aCrampedCoverGetsItsRoomWithItsColour() {
        val hold = ScreenColourHold()
        fun panel(background: Int, right: Float) = TextColours(background, 0xF0F0F0).also { it.free = FreeRoom(0.04f, right, 0.08f, 0.17f) }
        val shown = HashMap<Int, TextColours>()
        hold.update(shown, mapOf(1 to panel(0x252C34, 0.18f), 2 to panel(0x252C34, 0.18f)), 0)
        val now = mapOf(1 to panel(0x2B2F38, 0.26f), 2 to panel(0x2B2F38, 0.26f))
        assertFalse(hold.update(shown, now, 1_000, setOf(1)))
        assertEquals(true, hold.update(shown, now, 1_300, setOf(1)))
        assertEquals(listOf(0.26f, 0.18f), listOf(1, 2).map { shown.getValue(it).free?.right })
        assertEquals(0x252C34, shown[1]?.background)
        assertFalse(hold.update(shown, now, 2_000, setOf(1)))
    }

    @Test fun aShortStopOrNoiseChangesNothing() {
        val hold = ScreenColourHold()
        val shown = hashMapOf(1 to sea)
        hold.update(shown, mapOf(1 to sea), 0)
        for (now in listOf(300L, 600L, 900L)) assertFalse(hold.update(shown, mapOf(1 to land), now))
        assertFalse(hold.update(shown, mapOf(1 to sea), 1_200))
        for (n in 1..20) assertFalse(hold.update(shown, mapOf(1 to TextColours(0x2D89A5 + (n % 3) * 0x040404, 0xFFFFFF)), 1_200L + n * 333))
        assertEquals(sea, shown[1])
        // A card that opens meanwhile gets its own colour at once.
        hold.update(shown, mapOf(1 to land, 7 to land), 9_000)
        assertEquals(land, shown[7])
        assertEquals(sea, shown[1])
    }

    @Test fun aMenusTextOnANarrowCardTakesTheCardsColour() {
        // A dark card on a map of light streets and blue sea; the ring round the text lies outside the card.
        val text = intArrayOf(60, 60, 340, 140)
        val pixel = { x: Int, y: Int -> when {
            x in 50..350 && y in 50..150 -> if (x in 60..340 && y in 60..140 && y % 40 < 14 && x % 6 < 2) 0xF0F0F0 else 0x222231
            (x / 9 + y / 7) % 3 == 0 -> 0xE8E8E8
            else -> if (x % 2 == 0) 0x2D89A5 else 0x101010
        } }
        assertEquals(0x222231, ScreenColours.read(400, 200, text, menu = true, rgb = pixel)?.background)
        // Outside a menu too, for a text of some lines (a message on GTA 6's phone).
        assertEquals(0x222231, ScreenColours.read(400, 200, text, rgb = pixel)?.background)
    }

    @Test fun aButtonAloneIsNoText() {
        assertTrue(isButtonCode("LB") && isButtonCode("(R3)") && isButtonCode("L1"))
        assertFalse(isButtonCode("LAB") || isButtonCode("L1 MATCH") || isButtonCode("O"))
    }

    @Test fun aButtonGluedToAMapCommandIsNotCovered() {
        fun read(text: String) = CoverWord(text, CoverBox(0.88f, 0.90f, 0.98f, 0.92f)).let { word ->
            withoutGluedMapButton(CoverWordLine(CoverLine(text, word.box), listOf(word))).line }
        val label = read("DESTINATIONA")
        assertEquals("DESTINATION", label.text)
        assertTrue(label.box.right < 0.973f && label.box.left < 0.88f)
        assertEquals("RECENTER", read("RECENTERLic").text)
        assertEquals("MARKERS", read("MARKERS").text)
        assertEquals("DESTINATIONS", read("DESTINATIONS").text)
    }

    @Test fun aLabelReadWithItsButtonEndsWhereTheOthersDo() {
        val glued = legend.map { if (it.id == 4) it.copy(box = it.box.copy(right = 0.973f)) else it }
        val measured = glued.associate { it.id to colours(0x141A32).also { look ->
            look.free = FreeRoom(it.box.left - 0.02f, it.box.right + 0.006f, it.box.left, it.box.right + 0.006f) } }
        val sent = ScreenLabelGroups.evened(glued, measured, emptyList()).first.single { it.id == 4 }
        assertTrue(sent.box.right <= 0.961f, "${sent.box}")
    }

    // Sekiro and Elden Ring Nightreign, Dec 2026.

    @Test fun aLabelOnAThinBarTakesTheBarsColour() {
        val text = intArrayOf(100, 90, 300, 110)
        fun letters(x: Int, y: Int) = x in 100..300 && y in 92..108 && x % 10 < 2
        val thinBar = { x: Int, y: Int -> if (letters(x, y)) 0xD0D0D0 else if (y in 88..112) 0x33332D else 0x5F5E55 }
        assertEquals(0x33332D, ScreenColours.read(400, 200, text, menu = true, rgb = thinBar)?.background)
        // Heavy letters fill most of the box: their ground is still the ring's.
        val heavy = { x: Int, y: Int -> if (x in 100..300 && y in 90..110 && x % 10 < 6) 0xF0F0F0 else 0x202020 }
        assertEquals(0x202020, ScreenColours.read(400, 200, text, menu = true, rgb = heavy)?.background)
        // So it is with an outline round them that hides the ring's colour (GTA 6's map buttons).
        val outlined = { x: Int, y: Int -> if (x in 100..300 && y in 90..110) (if (x % 10 < 6) 0xF8F8F8 else 0x000000) else 0x8197B6 }
        assertEquals(0x8197B6, ScreenColours.read(400, 200, text, menu = true, rgb = outlined)?.background)
        // Dark red with a darker shadow on grey stays red.
        val red = { x: Int, y: Int -> if (letters(x, y)) 0xA02020 else if (letters(x - 2, y)) 0x080808 else 0x45443D }
        val ink = ScreenColours.read(400, 200, text, menu = true, rgb = red)!!.text
        assertTrue((ink shr 16) > (ink and 0xFF) + 60, ink.toString(16))
    }

    // Mafia: The Old Country, 24 Dec 2026.

    @Test fun aDisabledEntryOverAPictureStaysFaint() {
        val text = intArrayOf(100, 90, 300, 110)
        // The ground between the letters is even, the picture right round the box is not.
        val locked = { x: Int, y: Int -> when {
            x in 100..300 && y in 90..110 -> if (y in 92..108 && x % 10 < 2) 0x5A5856 else 0x14110F
            else -> if ((x / 6 + y / 3) % 2 == 0) 0x14110F else 0x4A3830
        } }
        val ink = ScreenColours.read(400, 200, text, menu = true, rgb = locked)!!.text and 0xFF
        assertTrue(ink in 0x50..0x70, ink.toString(16))
    }

    @Test fun paragraphsOfOneTextAreWrittenInOneSize() {
        fun part(id: Int, words: Int, top: Float, height: Float, line: Float, left: Float = 0.694f) = CoverItem(id = id,
            text = "kelime ".repeat(words).trim(), box = CoverBox(left, top, left + 0.254f, top + height), lineHeight = line, source = "text")
        fun lines(vararg items: CoverItem) =
            ScreenLabelGroups.evened(items.toList(), emptyMap(), emptyList()).first.map { it.lineHeight }
        // Room for both at the larger size.
        assertEquals(listOf(0.02f, 0.02f), lines(part(1, 6, 0.326f, 0.042f, 0.02f), part(2, 9, 0.397f, 0.066f, 0.017f)))
        // The second is full at its own size: the first comes down to it.
        val full = lines(part(1, 6, 0.326f, 0.042f, 0.02f), part(2, 40, 0.397f, 0.066f, 0.017f))
        assertEquals(listOf(0.017f, 0.017f), full)
        // A heading's size, or another column, is not evened.
        assertEquals(listOf(0.03f, 0.017f), lines(part(1, 3, 0.316f, 0.052f, 0.03f), part(2, 9, 0.397f, 0.066f, 0.017f)))
        assertEquals(listOf(0.02f, 0.017f), lines(part(1, 6, 0.326f, 0.042f, 0.02f), part(2, 9, 0.397f, 0.066f, 0.017f, left = 0.3f)))
    }

    private val travel = listOf("Important Places", "Ashina Outskirts", "Ashina Castle", "Sunken Valley", "Ashina Depths", "Hirata Estate")

    @Test fun aPlaceInAListIsTranslatedLikeTheRest() {
        val page = travel.mapIndexed { i, text -> text to CoverBox(0.14f, 0.18f + i * 0.08f, 0.14f + text.length * 0.013f, 0.20f + i * 0.08f) }
        assertEquals(setOf(3), listedPlaces(page))
        // On a map page names stay.
        assertEquals(emptySet(), listedPlaces(page + ("RECENTER L" to CoverBox(1.6f, 0.75f, 1.7f, 0.77f))))
        assertEquals(emptySet(), listedPlaces(page.subList(3, 4)))
        assertFalse(isPlaceName("Key Config"))
        assertTrue(isPlaceName("Key Lento"))
    }

    @Test fun aListsLabelsKeepTheirLeftEdge() {
        val items = travel.mapIndexed { i, source ->
            item(i, if (i == 0) "Yerler" else source, source, 0.081f, 0.18f + i * 0.08f, 0.081f + source.length * 0.0065f, 0.022f) }
        val sent = ScreenLabelGroups.evened(items, items.associate { it.id to colours(0x141511) }, emptyList()).first
        assertTrue(sent[0].text.startsWith("Yerler\u00A0"))
        // A centred column's stay in the middle.
        val centred = items.map { it.copy(box = it.box.copy(left = 0.5f - it.source!!.length * 0.00325f, right = 0.5f + it.source!!.length * 0.00325f)) }
        assertEquals("Yerler", ScreenLabelGroups.evened(centred, centred.associate { it.id to colours(0x141511) }, emptyList()).first[0].text)
    }

    @Test fun aCutBoxInACentredColumnIsCompleted() {
        val widths = listOf(0.175f, 0.062f, 0.103f, 0.062f, 0.089f, 0.137f)
        val items = widths.mapIndexed { i, w -> item(i, "Salon", "Main Hall", 0.67f - w / 2, 0.18f + i * 0.055f, 0.67f + w / 2, 0.022f) }
            .map { if (it.id == 3) it.copy(box = it.box.copy(left = it.box.left + 0.011f)) else it }
        val sent = ScreenLabelGroups.evened(items, items.associate { it.id to colours(0x33332D) }, emptyList()).first
        assertTrue(sent[3].box.left <= 0.6395f, "${sent[3].box}")
    }

    @Test fun anOkWithoutRoomStaysTheGames() {
        val ok = item(1, "TAMAM", "OK", 0.707f, 0.908f, 0.726f, 0.025f)
        val back = item(2, "Geri", "Back", 0.751f, 0.908f, 0.780f, 0.025f)
        val looks = mapOf(1 to colours(0x2E2D22), 2 to colours(0x2E2D22))
        assertEquals(listOf(2), ScreenLabelGroups.evened(listOf(ok, back), looks, emptyList()).first.map { it.id })
        val wide = ok.copy(box = ok.box.copy(left = 0.60f, right = 0.70f))
        assertEquals(2, ScreenLabelGroups.evened(listOf(wide, back), looks, emptyList()).first.size)
    }

    @Test fun aLegendsLabelStartsRightAfterItsColon() {
        val word = CoverWord(":Back", CoverBox(0.10f, 0.9f, 0.20f, 0.92f))
        val label = legendUnits(CoverWordLine(CoverLine(":Back", word.box), listOf(word)))!!.single()
        assertEquals("Back", label.text)
        assertTrue(label.box.left in 0.105f..0.115f, "${label.box}")
    }
}
