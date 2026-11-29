package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTextTest {
    @Test
    fun buttonPromptsAreHelp() {
        // couchsubs test frame gta6-n3-ipucu
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf("Hold L2 to aim")))
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf("Press X to open the door")))
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf("Parry"), hasButtonIcon = true))
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf("Open the map (O)")))
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf(
            "Stamina is used when sprinting.", "Rest to refill it.")))
        assertEquals(ScreenTextKind.HELP, screenTextKind(listOf(
            "You can change the radio station", "while driving a vehicle at any time")))
    }

    @Test
    fun objectivesAreMissions() {
        // gta6-20-gorev, rdr2-04-gorev, gta6-854-gorev-2
        assertEquals(ScreenTextKind.MISSION, screenTextKind(listOf("Follow the plane")))
        assertEquals(ScreenTextKind.MISSION, screenTextKind(listOf("Approach the horse")))
        assertEquals(ScreenTextKind.MISSION, screenTextKind(listOf("Get in the Speedboat")))
        assertEquals(ScreenTextKind.MISSION, screenTextKind(listOf("Lose the cops.")))
        assertEquals(ScreenTextKind.MISSION, screenTextKind(listOf("Get a car")))
    }

    @Test
    fun labelsAndSignsAreOther() {
        // elden-n1-hud, gta6-07-tisort, gta6-05-tabela
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("Foot Soldier Cap x1")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("Flask of Crimson Tears")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("BORN TO FISH")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("No Worries")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("GET OUT")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("$1,250")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("Cal: Go now")))
        assertEquals(ScreenTextKind.OTHER, screenTextKind(listOf("A LIBERTY CITY MEMOIR")))
    }

    @Test
    fun optionsFilterKinds() {
        val options = ScreenTextOptions(mission = false, help = true, menu = false, other = true)
        assertFalse(options.allows(ScreenTextKind.MISSION))
        assertTrue(options.allows(ScreenTextKind.HELP))
        assertTrue(options.any)
        assertFalse(ScreenTextOptions(false, false, false, false).any)
    }

    @Test
    fun textInsideUserAreasStaysTheirs() {
        val subtitle = floatArrayOf(0.21f, 0.78f, 0.58f, 0.22f)
        val notice = floatArrayOf(0.79f, 0.72f, 0.21f, 0.28f)
        // "Follow the plane" at the bottom centre is the subtitle area's.
        assertTrue(insideUserArea(CoverBox(0.445f, 0.94f, 0.555f, 0.975f), listOf(subtitle, notice)))
        // "Parry" at the left is not.
        assertFalse(insideUserArea(CoverBox(0.045f, 0.625f, 0.08f, 0.655f), listOf(subtitle, notice)))
        // A label at the right, above the notice area.
        assertFalse(insideUserArea(CoverBox(0.86f, 0.58f, 0.94f, 0.62f), listOf(subtitle, notice)))
    }
}
