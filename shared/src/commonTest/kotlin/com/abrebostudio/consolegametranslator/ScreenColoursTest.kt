package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScreenColoursTest {
    private val box = intArrayOf(40, 40, 160, 60)

    /** A dark blue panel with yellow letters: every 5th column of the box is a stroke. */
    private fun panel(ground: Int, ink: Int) = { x: Int, y: Int ->
        if (x in box[0]..box[2] && y in box[1]..box[3] && x % 5 == 0) ink else ground
    }

    @Test fun aPanelGivesItsColourAndTheLetters() {
        val colours = ScreenColours.read(200, 100, box, panel(0x102040, 0xF0D020))!!
        assertEquals(0x102040, colours.background)
        assertEquals(0xF0D020, colours.text)
    }

    @Test fun textOverTheGameWorldKeepsTheAreasLook() {
        // An uneven ring: light and dark stripes behind the text (a street, a sky).
        val world = { x: Int, y: Int ->
            if (x in box[0]..box[2] && y in box[1]..box[3] && x % 5 == 0) 0xFFFFFF
            else if ((x / 6) % 2 == 0) 0x202020 else 0xC0C0C0
        }
        assertNull(ScreenColours.read(200, 100, box, world))
    }

    @Test fun faintLettersKeepTheAreasLook() {
        assertNull(ScreenColours.read(200, 100, box, panel(0x404040, 0x585858)))
    }

    @Test fun aWhiteLineWithColouredWordsIsWhite() {
        // GTA V: "Get on Beverly's motorcycle." with the name in blue. The mean of both was a pale blue.
        val mixed = { x: Int, y: Int ->
            if (x in box[0]..box[2] && y in box[1]..box[3] && x % 5 == 0) (if (x < 120) 0xE0E2E4 else 0x66A1C4) else 0x19273A
        }
        assertEquals(0xE0E2E4, ScreenColours.read(200, 100, box, mixed)!!.text)
    }

    @Test fun aBoxAtTheImagesEdgeStillReadsItsPanel() {
        val edge = intArrayOf(0, 0, 120, 20)
        val colours = ScreenColours.read(200, 100, edge) { x, y ->
            if (x <= 120 && y <= 20 && x % 5 == 0) 0xFFFFFF else 0x000000
        }!!
        assertEquals(0x000000, colours.background)
        assertEquals(0xFFFFFF, colours.text)
    }
}
