package com.abrebostudio.consolegametranslator

import kotlin.random.Random
import kotlin.test.*

class ScreenMapPanelTest {
    private val w = ScreenScan.WIDTH
    private val h = ScreenScan.HEIGHT

    /** GTA 6's map page: a dark list over nine tiles at the left, a detailed light map beside it, moved by [shift]. */
    private fun mapPage(shift: Int = 0, map: Int = 150, panel: Int = 30, rows: Int = 7) = IntArray(w * h) { at ->
        val x = at % w
        val y = at / w
        if (x < 180) {
            val line = (y - 20) / 45
            if (y >= 20 && line < rows && (y - 20) % 45 < 14 && x in 16 until 130) (if (x / 2 % 2 == 0) 230 else panel) else panel
        } else map + (if (((x + shift) / 26 + y / 26) % 2 == 0) 22 else -22)
    }

    private fun ScreenMapPanel.looks(vararg frames: IntArray) = frames.map { observe(ScreenScan.look(it)) }

    @Test fun theMapPageIsKnownFromItsSecondLookOn() {
        val panel = ScreenMapPanel()
        assertEquals(listOf(null, ScreenMapPanel.Panel(true, 9)), panel.looks(mapPage(), mapPage()))
    }

    @Test fun itStaysWhileTheMapIsDraggedAndDarkens() {
        val panel = ScreenMapPanel()
        panel.looks(mapPage(), mapPage())
        assertTrue(panel.looks(mapPage(shift = 13), mapPage(shift = 30), mapPage(shift = 47, map = 60), mapPage(map = 60)).all { it != null })
    }

    @Test fun onlyAListReadInThePanelMakesItAMap() {
        val panel = ScreenMapPanel.Panel(left = true, width = 9)
        fun line(left: Float, row: Int) = CoverBox(left, 0.1f + row * 0.05f, left + 0.15f, 0.13f + row * 0.05f)
        assertTrue(ScreenMapPanel.listIn(panel, listOf(line(0.05f, 0), line(0.052f, 2), line(0.05f, 5), line(0.4f, 6))))
        // A subtitle over a scene, and scraps read on a wall.
        assertFalse(ScreenMapPanel.listIn(panel, listOf(CoverBox(0.13f, 0.9f, 0.86f, 0.95f))))
        assertFalse(ScreenMapPanel.listIn(panel, listOf(line(0.01f, 0), line(0.05f, 2), line(0.09f, 5))))
    }

    @Test fun itEndsWithThePage() {
        val panel = ScreenMapPanel()
        panel.looks(mapPage(), mapPage())
        val random = Random(3)
        val scene = IntArray(w * h) { 90 + random.nextInt(90) }
        assertNull(panel.looks(scene).last())
    }

    @Test fun aMovingSceneBesideADarkWallAndAnEmptyPanelAreNoMap() {
        val moving = ScreenMapPanel()
        // The light part changes from look to look: a camera, no map.
        assertTrue(moving.looks(mapPage(map = 130), mapPage(map = 160), mapPage(map = 130), mapPage(map = 160)).all { it == null })
        assertTrue(ScreenMapPanel().looks(mapPage(rows = 1), mapPage(rows = 1)).all { it == null })
        assertTrue(ScreenMapPanel().looks(mapPage(panel = 120), mapPage(panel = 120)).all { it == null })
    }
}
