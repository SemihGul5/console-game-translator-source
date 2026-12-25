package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

/**
 * A still menu or map (GTA 6, 13 Dec): its translations stay in place in the same colours while OCR now and then
 * misses or misreads a line; they go when the page changes. CouchSubs' idea (no code taken): a translation goes only
 * when its text is not read and its place no longer looks as it did ([CoverTrace]).
 */
class StillScreenCoversTest {
    /** An image of [width]×[height] ARGB pixels. */
    private class Pixels(override val width: Int, override val height: Int, val data: IntArray = IntArray(width * height) { GROUND }) : OcrPixels {
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int) = data[y * width + x]
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            for (row in 0 until height) for (column in 0 until width)
                pixels[offset + row * stride + column] = data[(y + row) * this.width + x + column]
        }
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int) = ""

        /** Light "letters" (a pattern from [seed]) in the box [left, top, right, bottom] (pixels). */
        fun text(left: Int, top: Int, right: Int, bottom: Int, seed: Int): Pixels {
            val random = Random(seed)
            var x = left
            while (x < right) {
                val stroke = 2 + random.nextInt(4)
                val gap = 2 + random.nextInt(6)
                val from = top + random.nextInt((bottom - top) / 3)
                val to = bottom - random.nextInt((bottom - top) / 3)
                for (column in x until minOf(right, x + stroke)) for (row in from until to) data[row * width + column] = INK
                x += stroke + gap
            }
            return this
        }

        /** Every pixel a little brighter or darker (video noise). */
        fun noisy(seed: Int): Pixels {
            val random = Random(seed)
            val copy = data.copyOf()
            for (i in copy.indices) {
                val shift = random.nextInt(-4, 5)
                val c = copy[i]
                fun ch(v: Int) = (v + shift).coerceIn(0, 255)
                copy[i] = (0xff shl 24) or (ch((c shr 16) and 0xff) shl 16) or (ch((c shr 8) and 0xff) shl 8) or ch(c and 0xff)
            }
            return Pixels(width, height, copy)
        }
    }

    private val whole = floatArrayOf(0f, 0f, 1f, 1f)
    /** "SET DESTINATION" at the map legend's place, as a frame box of a 1280×720 frame. */
    private val legend = CoverBox(1056f / 1280, 618f / 720, 1227f / 1280, 649f / 720)
    private val title = CoverBox(244f / 1280, 138f / 720, 446f / 1280, 170f / 720)

    private fun menuPage() = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 1).text(244, 138, 446, 170, seed = 2)
    private fun otherPage() = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 7).text(244, 138, 446, 170, seed = 8)

    private fun unit(text: String, box: CoverBox) = CoverUnit(text, box, box.height)
    private fun seen(text: String, box: CoverBox, turkish: String) =
        CoverObservation(unit(text, box), CoverMatch("label:$text", turkish, immediate = true))

    @Test fun theSameTextInThePlaceLooksStillAndAnotherTextOrAnEmptyPlaceDoesNot() {
        val page = menuPage()
        val reference = CoverTrace.of(legend, page, whole)
        assertNotNull(reference)
        assertTrue(CoverTrace.still(reference, CoverTrace.of(legend, page.noisy(3), whole)))
        assertFalse(CoverTrace.still(reference, CoverTrace.of(legend, otherPage(), whole)))
        // The text went: a flat place is never "still".
        assertFalse(CoverTrace.still(reference, CoverTrace.of(legend, Pixels(1280, 720), whole)))
        // A crop of the frame: the box is found through the crop's region.
        val crop = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)
        val cropped = Pixels(640, 360).also { c ->
            for (y in 0 until 360) for (x in 0 until 640) c.data[y * 640 + x] = page.data[(y + 360) * 1280 + x + 640]
        }
        assertTrue(CoverTrace.still(reference, CoverTrace.of(legend, cropped, crop)))
        // A box outside the crop has no trace there.
        assertNull(CoverTrace.of(title, cropped, crop))
    }

    @Test fun aRowWhoseHighlightInvertedItsColoursIsStillTheSameText() {
        val page = menuPage()
        val inverted = Pixels(1280, 720, IntArray(page.data.size) { i ->
            val c = page.data[i]
            (0xff shl 24) or ((255 - ((c shr 16) and 0xff)) shl 16) or ((255 - ((c shr 8) and 0xff)) shl 8) or (255 - (c and 0xff))
        })
        assertTrue(CoverTrace.still(CoverTrace.of(legend, page, whole), CoverTrace.of(legend, inverted, whole)))
    }

    @Test fun aCoverOcrMissedOnAStillPageStaysAndGoesWhenThePageChanges() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        val page = menuPage()
        val boxes = listOf(legend, title)
        fun traces(pixels: Pixels) = CoverTraces.measure(boxes, pixels, whole)
        val both = listOf(seen("SET DESTINATION", legend, "Hedef Belirle"), seen("ISLAND DREAMS", title, "ADA HAYALLERİ"))
        assertEquals(2, tracker.observe(both, 0, traces(page))!!.size)
        // Ten seconds of reads that miss the title: the page has not changed, the title stays.
        for (t in 1..30) {
            val changed = tracker.observe(listOf(both[0]), t * 333L, traces(page.noisy(t)))
            assertNull(changed, "covers changed at ${t * 333} ms: $changed")
        }
        // Another page: the title's place looks different; it goes after missMillis like before.
        val other = otherPage()
        var now = 10_000L
        var items: List<CoverItem>? = null
        while (now < 14_000L && items?.size != 1) {
            items = tracker.observe(listOf(both[0]), now, traces(other)) ?: items
            now += 333
        }
        assertEquals(listOf("Hedef Belirle"), items?.map { it.text })
        assertTrue(now - 10_000L in 2_500L..3_400L, "went after ${now - 10_000} ms")
    }

    @Test fun aListThatClosedGoesWithTheFirstReadWithoutIt() {
        // GTA 6's map, 25 Dec: the list on the left closed over the dark map and its covers stood there for up to 7.3 s.
        val rows = (0..4).map { CoverBox(100f / 1280, (100f + 60 * it) / 720, 300f / 1280, (130f + 60 * it) / 720) }
        fun page(list: Boolean, roads: Boolean = false) = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 1).also { p ->
            for ((i, box) in rows.withIndex()) if (list || roads && i % 2 == 0)
                p.text((box.left * 1280).toInt(), (box.top * 720).toInt(), (box.right * 1280).toInt(), (box.bottom * 720).toInt(), seed = if (list) 20 + i else 40 + i)
        }
        fun traces(pixels: Pixels) = CoverTraces.measure(rows + legend, pixels, whole)
        val button = seen("SET DESTINATION", legend, "Hedef Belirle")
        val list = rows.mapIndexed { i, box -> seen("Row number $i", box, "Satır $i") }
        for (roads in listOf(false, true)) {
            val tracker = SubtitleCoverTracker(missMillis = 2_500).apply { reboundPatience = true; onPage = true }
            assertEquals(6, tracker.observe(list + button, 0, traces(page(list = true)))!!.size)
            // OCR misses the whole list on the still page: it stays.
            for (t in 1..12) assertNull(tracker.observe(listOf(button), t * 500L, traces(page(list = true).noisy(t))))
            // The same frame again tells nothing; the next one without the list takes it down.
            assertNull(tracker.observe(listOf(button), 6_400, traces(page(list = false, roads)), fresh = false))
            assertEquals(listOf("Hedef Belirle"), tracker.observe(listOf(button), 6_500, traces(page(list = false, roads)))?.map { it.text })
        }
    }

    @Test fun aCardGoesWithTheFirstReadWithoutItAndTheNextCardTakesItsPlaceAtOnce() {
        // GTA 6's map, 25 Dec: "An abandoned research outpost…" and "Open the safe" stood 2.5 s after their card had closed.
        val safe = CoverBox(735f / 1280, 400f / 720, 852f / 1280, 422f / 720)
        val boxes = listOf(legend, title, safe)
        val card = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 1).text(244, 138, 446, 170, seed = 2).text(735, 400, 852, 422, seed = 3)
        val empty = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 1)
        val next = Pixels(1280, 720).text(1056, 618, 1227, 649, seed = 1).text(244, 138, 446, 170, seed = 12)
        fun traces(pixels: Pixels) = CoverTraces.measure(boxes, pixels, whole)
        val button = seen("SET DESTINATION", legend, "Hedef Belirle")
        val both = listOf(button, seen("An abandoned research outpost", title, "Terk edilmiş istasyon"), seen("Open the safe", safe, "Kasayı açın"))
        fun tracker(page: Boolean = true) = SubtitleCoverTracker(missMillis = 2_500).apply { onPage = page; observe(both, 0, traces(card)) }
        assertEquals(listOf("Hedef Belirle"), tracker().observe(listOf(button), 500, traces(empty))?.map { it.text })
        assertEquals(setOf("Hedef Belirle", "Satılacak eşyalar"),
            tracker().observe(listOf(button, seen("Collectibles to sell", title, "Satılacak eşyalar")), 500, traces(next))?.map { it.text }?.toSet()
                ?.minus("Kasayı açın"))
        // One text alone waits for a second read.
        val one = tracker()
        assertNull(one.observe(both.take(2), 500, traces(card.noisy(4))))
        val alone = SubtitleCoverTracker(missMillis = 2_500).apply { onPage = true; observe(both.take(2), 0, traces(card)) }
        assertNull(alone.observe(listOf(button), 500, traces(empty)))
        assertEquals(listOf("Hedef Belirle"), alone.observe(listOf(button), 1_000, traces(empty))?.map { it.text })
        // Over the running game the scene changes behind a label: only time takes it down.
        assertNull(tracker(page = false).observe(listOf(button), 500, traces(empty)))
    }

    @Test fun theMapsButtonsGoWithTheFirstReadAfterItClosed() {
        // 25 Dec: they stood 1.5 s over the game's picture. While one of them is read, or still looks the same, all stay.
        val rows = listOf("RECENTER", "ADD MARKER", "SET DESTINATION", "EXIT").mapIndexed { i, text ->
            seen(text, CoverBox(1056f / 1280, (500f + 50 * i) / 720, 1227f / 1280, (530f + 50 * i) / 720), "TR $text") }
        fun page(vararg seeds: Int) = Pixels(1280, 720).also { page -> seeds.forEachIndexed { i, seed ->
            if (seed > 0) page.text(1056, 500 + 50 * i, 1227, 530 + 50 * i, seed) } }
        fun traces(pixels: Pixels) = CoverTraces.measure(rows.map { it.unit.box }, pixels, whole)
        fun tracker() = SubtitleCoverTracker(missMillis = 2_500).apply { onPage = true; observe(rows, 0, traces(page(1, 2, 3, 4))) }
        assertEquals(4, tracker().current().size)
        assertEquals(emptyList(), tracker().observe(emptyList(), 400, traces(page(0, 0, 0, 0))))
        assertEquals(emptyList(), tracker().observe(emptyList(), 400, traces(page(11, 12, 13, 14))))
        assertNull(tracker().observe(emptyList(), 400, traces(page(1, 12, 13, 14))))
        assertNull(tracker().observe(rows.take(1), 400, traces(page(1, 12, 13, 14))))
    }

    @Test fun aNameInTheListAndOnItsCardKeepsOneCoverInEachPlace() {
        // GTA 6's map, 22 Dec: "MEET BRIAN" in the list was missed once while its card's title was read. The list's cover
        // went over to the card, a second came to the list, and the two stood on one place, half as large.
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        val page = menuPage()
        fun traces(seed: Int) = CoverTraces.measure(listOf(legend, title), page.noisy(seed), whole)
        val list = seen("MEET BRIAN", title, "Brian'la buluş")
        val card = seen("MEET BRIAN", legend, "Brian'la buluş")
        tracker.observe(listOf(list), 0, traces(1))
        val id = tracker.current().single().id
        tracker.observe(listOf(card), 300, traces(2))
        assertEquals(setOf(title, legend), tracker.current().map { it.box }.toSet())
        assertEquals(id, tracker.current().first { it.box == title }.id)
        for (t in 2..9) {
            tracker.observe(listOf(listOf(list), listOf(card), listOf(card, list))[t % 3], t * 300L, traces(t))
            assertEquals(setOf(title, legend), tracker.current().map { it.box }.toSet())
            assertEquals(2, tracker.current().size)
        }
    }

    @Test fun twoCoversOfOneTextNeverStayOnOnePlace() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        val near = title.copy(left = title.left + 0.002f, bottom = title.bottom + 0.002f)
        val boxes = listOf(legend, title, near)
        // The place itself changed (its page went and another came): the cover moves to the card, then back over the list's.
        tracker.observe(listOf(seen("MEET BRIAN", title, "Brian'la buluş")), 0, CoverTraces.measure(boxes, menuPage(), whole))
        val other = otherPage()
        tracker.observe(listOf(seen("MEET BRIAN", legend, "Brian'la buluş")), 300, CoverTraces.measure(boxes, other, whole))
        tracker.observe(listOf(seen("MEET BRIAN", legend, "Brian'la buluş"), seen("MEET BRIAN", title, "Brian'la buluş")), 600,
            CoverTraces.measure(boxes, other, whole))
        assertEquals(2, tracker.current().size)
        tracker.observe(listOf(seen("MEET BRIAN", near, "Brian'la buluş")), 900, CoverTraces.measure(boxes, menuPage(), whole))
        val placed = tracker.current()
        assertEquals(placed.size, placed.map { it.box.top }.distinct().size, placed.toString())
        assertEquals(1, placed.count { it.box.centerX < 0.5f }, placed.toString())
    }

    @Test fun withoutTracesACoverStillGoesAfterMissMillis() {
        val tracker = SubtitleCoverTracker(missMillis = 800)
        tracker.observe(listOf(seen("EXIT", legend, "Çıkış")), 0)
        assertNull(tracker.observe(emptyList(), 700))
        assertEquals(emptyList(), tracker.observe(emptyList(), 900))
    }

    @Test fun aReusedMisreadIsNoSecondSighting() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        tracker.observe(listOf(seen("SAVE CHANGES", legend, "Değişiklikleri Kaydet")), 0)
        // One fresh read spells it another way, then the same frame is reused (no new OCR) for 2 s.
        val misread = seen("SAVE CHANGE5", legend, "Değişiklikleri Kaydet!")
        assertNull(tracker.observe(listOf(misread), 333))
        for (t in 2..7) assertNull(tracker.observe(listOf(misread), t * 333L, fresh = false), "reuse $t replaced the cover")
        // The next fresh read spells it right again: nothing ever changed on screen.
        assertNull(tracker.observe(listOf(seen("SAVE CHANGES", legend, "Değişiklikleri Kaydet")), 2_600))
        // A real change still wins with two fresh reads.
        tracker.observe(listOf(misread), 2_900)
        assertEquals(listOf("Değişiklikleri Kaydet!"), tracker.observe(listOf(misread), 3_200)?.map { it.text })
    }

    @Test fun anotherReadingOfUnchangedPixelsKeepsTheTranslationAndANewTextReplacesIt() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        val page = menuPage()
        fun traces(pixels: Pixels) = CoverTraces.measure(listOf(legend), pixels, whole)
        tracker.observe(listOf(seen("RECENTER", legend, "Ortala")), 0, traces(page))
        // The button icon read as a letter in every other read: the pixels did not change, the translation stays.
        for (t in 1..12) {
            val reading = if (t % 4 < 2) seen("RECENTER IT", legend, "«RECENTER IT»") else seen("RECENTER", legend, "Ortala")
            assertNull(tracker.observe(listOf(reading), t * 333L, traces(page.noisy(t))), "read $t changed the cover")
        }
        // Half of the label rewritten: a new text, taken after two reads.
        val changed = Pixels(1280, 720).text(1056, 618, 1140, 649, seed = 1).text(1140, 618, 1227, 649, seed = 5)
        assertFalse(CoverTrace.unchanged(CoverTrace.of(legend, page, whole), CoverTrace.of(legend, changed, whole)))
        tracker.observe(listOf(seen("REMOVE MARKER", legend, "İşareti Kaldır")), 5_000, traces(changed))
        assertEquals(listOf("İşareti Kaldır"),
            tracker.observe(listOf(seen("REMOVE MARKER", legend, "İşareti Kaldır")), 5_333, traces(changed))?.map { it.text })
    }

    @Test fun aCoverThatWentAndCameBackMakesTheAreaWaitLonger() {
        val tracker = SubtitleCoverTracker(missMillis = 1_500).apply { reboundPatience = true }
        val exit = seen("EXIT", legend, "Çıkış")
        tracker.observe(listOf(exit), 0)
        assertEquals(emptyList(), tracker.observe(emptyList(), 1_600))
        tracker.observe(listOf(exit), 2_500)
        // It came back within ten seconds: now a 3 s gap (2 × 1.5 s) no longer takes it down…
        assertNull(tracker.observe(emptyList(), 5_400))
        assertEquals(listOf("Çıkış"), tracker.current().map { it.text })
        // …and without the setting it goes as before.
        val plain = SubtitleCoverTracker(missMillis = 1_500)
        plain.observe(listOf(exit), 0); plain.observe(emptyList(), 1_600); plain.observe(listOf(exit), 2_500)
        assertEquals(emptyList(), plain.observe(emptyList(), 4_100))
        // Where the pixels show the place changed (another page), patience does not keep the old cover.
        val page = menuPage()
        fun traces(pixels: Pixels) = CoverTraces.measure(listOf(legend), pixels, whole)
        val patient = SubtitleCoverTracker(missMillis = 1_500).apply { reboundPatience = true }
        patient.observe(listOf(exit), 0)
        patient.observe(emptyList(), 1_600)
        patient.observe(listOf(exit), 2_500, traces(page))
        assertNull(patient.observe(emptyList(), 3_500, traces(otherPage())))
        assertEquals(emptyList(), patient.observe(emptyList(), 4_100, traces(otherPage())))
    }

    @Test fun aMenuWhosePageIsStillStaysUpWhenOneReadMissesItsInterfaceWords() {
        val menu = MenuState()
        assertTrue(menu.observe(3, 0))
        menu.hold(1_900)
        assertTrue(menu.observe(0, 3_000))
        assertFalse(menu.observe(0, 5_000))
        // A menu that is down is not brought up by a still page.
        menu.hold(5_100)
        assertFalse(menu.active(5_100))
    }

    @Test fun nearColoursKeepTheCoversColourAndAClearChangeIsTaken() {
        val dark = TextColours(0x0f2a5c, 0xffffff)
        assertTrue(sameColours(dark, TextColours(0x163363, 0xf2f2f2)))
        assertFalse(sameColours(dark, TextColours(0xffffff, 0x0f2a5c)))
    }

    @Test fun stillTextOfTheScreensAreaIsNotMovingWhenItsCropChanges() {
        // The same line read in two crops of the frame: in crop pixels it jumped, in the frame it stood still.
        fun read(region: FloatArray, now: Long, motion: SceneMotionTracker): List<OcrTextBlock> {
            val w = (region[2] * 1280).toInt()
            val h = (region[3] * 720).toInt()
            val left = ((1056f / 1280 - region[0]) / region[2] * w).toInt()
            val top = ((618f / 720 - region[1]) / region[3] * h).toInt()
            val box = OcrRect(left, top, left + 171, top + 31)
            val line = OcrLine("Keep an eye on the bachelor party", box, null,
                listOf(OcrElement("Keep", box, 0.9f)), 0.9f, 0f)
            return withoutSceneText(OcrText(line.text, listOf(OcrTextBlock(line.text, box, listOf(line)))), w, h, region,
                3, phoneArea = false, screenArea = true, subtitleRegion = false, debugOnly = false, subtitleBand = SubtitleBand(),
                sceneWords = SceneWordMemory(), motion = motion, ocrStartedAt = now, now = now,
                screenMenuHolds = { false }, log = object : OcrLog { override val enabled = false; override fun info(message: String) {} })
        }
        val motion = SceneMotionTracker()
        assertEquals(1, read(whole, 0, motion).size)
        assertEquals(1, read(floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f), 333, motion).size)
    }

    @Test fun theSameTextTwiceOnTheScreenKeepsEachCoverInItsPlace() {
        val tracker = SubtitleCoverTracker(missMillis = 2_500)
        val page = menuPage()
        val upper = title
        val lower = CoverBox(title.left, title.top + 0.1f, title.right, title.bottom + 0.1f)
        fun traces() = CoverTraces.measure(listOf(upper, lower), page, whole)
        tracker.observe(listOf(seen("first slot", upper, "ilk yuva"), seen("first slot", lower, "ilk yuva")), 0, traces())
        val placed = tracker.current().map { it.id to it.box }
        // Reads list the two in either order: neither cover moves.
        for (t in 1..6) {
            val reads = listOf(seen("first slot", upper, "ilk yuva"), seen("first slot", lower, "ilk yuva"))
            assertNull(tracker.observe(if (t % 2 == 0) reads else reads.reversed(), t * 333L, traces()))
        }
        assertEquals(placed, tracker.current().map { it.id to it.box })
    }

    @Test fun visionsLookAlikeLettersBecomeLatinButARealCyrillicWordStays() {
        assertEquals("MAP", latinLetters("MАР"))
        assertEquals("BRIEF PROGRESS", latinLetters("BRIEF PRОGRESS"))
        assertEquals("Карта", latinLetters("Карта"))
        assertEquals("MAP", groupVisionLines(listOf(OcrLine("MАР", OcrRect(0, 0, 50, 20), null,
            listOf(OcrElement("MАР", OcrRect(0, 0, 50, 20), 1f)), 1f, 0f))).textBlocks.single().lines.single().elements.single().text)
    }

    private companion object {
        const val GROUND = 0xff0a3dbf.toInt()
        const val INK = 0xfff0f0f0.toInt()
    }
}
