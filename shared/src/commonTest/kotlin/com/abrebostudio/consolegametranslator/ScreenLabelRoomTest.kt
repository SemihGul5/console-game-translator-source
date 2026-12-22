package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenLabelRoomTest {
    /** A 1920x1080 frame of one colour with rectangles on it. */
    private class Frame(val ground: Int, vararg val shapes: Pair<OcrRect, Int>) : OcrPixels {
        override val width = 1920
        override val height = 1080
        override val isRecycled = false
        override fun getPixel(x: Int, y: Int): Int = (shapes.lastOrNull { (box, _) ->
            x in box.left until box.right && y in box.top until box.bottom }?.second ?: ground) or 0xff000000.toInt()
        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) = error("unused")
        override fun pngBase64(left: Int, top: Int, width: Int, height: Int): String = error("unused")
        override fun pngBase64Of(argb: IntArray, width: Int, height: Int): String = error("unused")
    }

    private val whole = floatArrayOf(0f, 0f, 1f, 1f)
    private fun box(left: Int, top: Int, right: Int, bottom: Int) = CoverBox(left / 1920f, top / 1080f, right / 1920f, bottom / 1080f)
    private fun item(id: Int, text: String, box: CoverBox) = CoverItem(id = id, text = text, box = box, lineHeight = box.height)
    private fun colours(room: FreeRoom?) = TextColours(0x101010, 0xEEEEEE).also { it.free = room }
    private fun px(share: Float) = (share * 1920).toInt()

    @Test fun freeGroundEndsAtTheNextShape() {
        // "Hold" between the arrows of a setting.
        val frame = Frame(0x080808, OcrRect(600, 500, 620, 530) to 0xF0F0F0, OcrRect(1000, 500, 1020, 530) to 0xF0F0F0)
        val room = assertNotNull(ScreenLabelRoom.freeAround(box(780, 500, 820, 530), 0x080808, frame, whole))
        assertTrue(px(room.left) in 621..645, "left ${px(room.left)}")
        assertTrue(px(room.right) in 975..999, "right ${px(room.right)}")
    }

    @Test fun lettersPastOcrsBoxAreFound() {
        // The last letter's edge stands 8 px right of the box OCR gave; empty ground follows.
        val frame = Frame(0x080808, OcrRect(300, 500, 408, 530) to 0xF0F0F0)
        val room = assertNotNull(ScreenLabelRoom.freeAround(box(300, 500, 400, 530), 0x080808, frame, whole))
        assertTrue(px(room.lettersRight) in 407..410, "letters ${px(room.lettersRight)}")
        assertTrue(room.right > room.lettersRight)
    }

    @Test fun aFirstLetterBesideAnIconIsFoundAndAButtonBehindIsNot() {
        // "Other Features" from its "t" on: the "O" 26 px wide, 10 px of ground, then the icon.
        val white = 0xF0F0F0
        val frame = Frame(0x080808, OcrRect(230, 500, 264, 530) to white, OcrRect(274, 500, 400, 530) to white, OcrRect(410, 500, 440, 530) to white)
        val room = assertNotNull(ScreenLabelRoom.freeAround(box(300, 500, 400, 530), 0x080808, frame, whole))
        assertTrue(px(room.lettersLeft) in 270..275, "letters ${px(room.lettersLeft)}")
        // At the right the shape so close by is a button, which stays visible.
        assertTrue(px(room.lettersRight + 0.0001f) <= 400, "right ${px(room.lettersRight)}")
    }

    @Test fun anUnevenSceneGivesNoRoom() {
        // Stripes of light and dark right beside the label.
        val stripes = (0 until 60).map { n -> OcrRect(400 + n * 20, 480, 410 + n * 20, 560) to 0xD0D0D0 }.toTypedArray()
        val frame = Frame(0x202020, *stripes)
        val room = assertNotNull(ScreenLabelRoom.freeAround(box(300, 500, 400, 530), 0x202020, frame, whole))
        assertEquals(400, px(room.right + 0.0001f))
    }

    @Test fun aListsLabelGrowsToTheRight() {
        val free = FreeRoom(0.05f, 0.40f, 0.10f, 0.13f)
        val labels = listOf(item(1, "Basılı Tut ve Bırak", box(192, 300, 250, 330)), item(2, "Kapalı", box(192, 360, 290, 390)),
            item(3, "Doygunluk", box(192, 420, 340, 450)))
        val sent = ScreenLabelRoom.widened(labels, mapOf(1 to colours(free)))
        assertEquals(labels[0].box.left, sent[0].box.left)
        assertTrue(sent[0].box.width > labels[0].box.width * 2)
        assertEquals(labels.drop(1), sent.drop(1))
    }

    @Test fun lettersMeasuredOnALongerTextDoNotStretchTheBox() {
        val old = FreeRoom(0.09f, 0.60f, 0.10f, 0.45f)
        val label = item(1, "Hedefler", box(192, 300, 330, 330))
        val sent = ScreenLabelRoom.widened(listOf(label), mapOf(1 to colours(old)))[0].box
        assertTrue(px(sent.right) <= 340, "right ${px(sent.right)}")
    }

    @Test fun aValueInTheMiddleGrowsBothWays() {
        val free = FreeRoom(0.35f, 0.65f, 0.49f, 0.51f)
        val labels = listOf(item(1, "Basılı Tut", box(940, 300, 980, 330)), item(2, "Varsayılan", box(900, 360, 1020, 390)))
        val sent = ScreenLabelRoom.widened(labels, mapOf(1 to colours(free)))[0].box
        assertTrue(sent.width > labels[0].box.width)
        assertEquals(labels[0].box.centerX, sent.centerX, 0.001f)
    }

    @Test fun anotherCoversPlaceIsNotTaken() {
        val free = FreeRoom(0.05f, 0.90f, 0.10f, 0.13f)
        val labels = listOf(item(1, "Çok uzun bir ayar adı burada", box(192, 300, 250, 330)), item(2, "Açık", box(300, 300, 340, 330)))
        val sent = ScreenLabelRoom.widened(labels, mapOf(1 to colours(free)))
        assertTrue(sent[0].box.right < labels[1].box.left)
    }

    @Test fun aTranslationThatFitsAndAParagraphStay() {
        val free = FreeRoom(0.05f, 0.90f, 0.10f, 0.40f)
        val short = item(1, "Kapalı", box(192, 300, 768, 330))
        val paragraph = CoverItem(id = 2, text = "Uzun bir açıklama ".repeat(8), box = box(192, 400, 500, 520), lineHeight = 30 / 1080f)
        val items = listOf(short, paragraph)
        assertEquals(items, ScreenLabelRoom.widened(items, mapOf(1 to colours(free), 2 to colours(free))))
    }

    @Test fun disabledAndDarkRedLettersKeepTheirColours() {
        val text = intArrayOf(40, 40, 160, 60)
        fun panel(ground: Int, ink: Int) = { x: Int, y: Int -> if (x in 40..160 && y in 40..60 && x % 5 == 0) ink else ground }
        assertEquals(0x383838, assertNotNull(ScreenColours.read(200, 100, text, panel(0x060606, 0x383838))).text)
        assertEquals(0x820A05, assertNotNull(ScreenColours.read(200, 100, text, panel(0x000000, 0x820A05))).text)
        assertNull(ScreenColours.read(200, 100, text, panel(0x404040, 0x505050)))
    }
}
