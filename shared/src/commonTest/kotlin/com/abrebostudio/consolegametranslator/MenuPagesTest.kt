package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Menu pages of other games on the test bench (22 Dec 2026: Wolverine, COD WWII, Dark Souls III, RDR 1). */
class MenuPagesTest {
    private fun line(text: String, left: Float, top: Float, right: Float = left + 0.1f, height: Float = 0.025f) =
        text to CoverBox(left, top, right, top + height)

    @Test fun aTabBarBetweenShoulderButtonsIsAMenu() {
        assertTrue(menuPlacedHits(listOf(line("L1", 0.03f, 0.03f, 0.05f), line("TECHNIQUES", 0.17f, 0.03f), line("R1", 0.49f, 0.03f, 0.51f))))
        assertTrue(menuPlacedHits(listOf(line("L1 MATCH", 0.05f, 0.05f), line("SETTINGS R1", 0.28f, 0.05f))))
        // Two prompts in the game world, not one bar.
        assertFalse(menuPlacedHits(listOf(line("L1", 0.03f, 0.6f, 0.05f), line("R1", 0.49f, 0.6f, 0.51f))))
    }

    @Test fun aLegendRowIsAMenuAndAStackIsNot() {
        assertTrue(menuPlacedHits(listOf(line("SHOW PREVIEW ) EQUIP", 0.75f, 0.95f, 0.9f), line("O CLOSE", 0.92f, 0.95f))))
        assertTrue(menuPlacedHits(listOf(line("Select", 0.08f, 0.92f), line("Back", 0.91f, 0.92f))))
        // Beside the GTA 6 phone the buttons stand one above the other: a menu would stop the phone's own reads.
        assertFalse(menuPlacedHits(listOf(line("SCROLL @", 0.91f, 0.89f), line("EXIT O)", 0.91f, 0.95f))))
        // A phone call's answers, one label alone, words higher up.
        assertFalse(menuPlacedHits(listOf(line("DECLINE", 0.7f, 0.95f), line("ANSWER", 0.85f, 0.95f))))
        assertFalse(menuPlacedHits(listOf(line("BACK", 0.9f, 0.95f))))
        assertFalse(menuPlacedHits(listOf(line("Select", 0.08f, 0.5f), line("Back", 0.91f, 0.5f))))
    }

    @Test fun aQuestionsAnswersAreAMenu() {
        assertTrue(menuPlacedHits(listOf(line("YES", 0.37f, 0.54f), line("NO", 0.61f, 0.54f))))
        assertFalse(menuPlacedHits(listOf(line("YES", 0.37f, 0.3f), line("NO", 0.61f, 0.54f))))
    }

    @Test fun buttonsAreNoPartOfTheirLabel() {
        assertTrue(isShoulderPair("L2)/(R2"))
        assertFalse(isShoulderPair("L2"))
        assertEquals(uiCommandKey("PREVIOUS/NEXT SECTION"), uiCommandKey("L2)/(R2 PREVIOUS/NEXT SECTION"))
        assertEquals("collapse", uiCommandKey(") COLLAPSE"))
    }

    @Test fun digitsInAGamesLetteringAreLetters() {
        assertEquals("stats", uiCommandKey("5TATS"))
        assertEquals("display", uiCommandKey("DI5PLAY"))
        // One letter off is another word.
        assertFalse(isUiCommand("CHANCE"))
        assertFalse(isUiCommand("charge"))
    }

    @Test fun aLoneInterfaceWordIsNoShop() {
        assertFalse(isPlaceTitle("STORE"))
        assertTrue(isPlaceTitle("PHARMACY"))
        assertTrue(isPlaceTitle("LEROY'S"))
        assertFalse(isPlaceName("1 Technique Point"))
        assertTrue(isPlaceName("Gambit Bay"))
    }

    @Test fun aWiderGapStartsAParagraph() {
        fun at(text: String, top: Float) = text to CoverBox(0.32f, top, 0.55f, top + 0.018f)
        val card = listOf(at("Anti-personnel device that destroys the target", 0.310f), at("with a burst of flying shrapnel.", 0.330f),
            at("6 Meter Blast Radius, Long Throw Distance", 0.362f), at("Hold R1 to cook grenade", 0.394f))
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3)), paragraphs(card, BooleanArray(4)).map { it.toList() })
        // The same sentence goes on in lower case, whatever the gap.
        val sentence = listOf(at("Follow the cargo truck to Port Gellhorn", 0.310f), at("and find out who is buying", 0.330f),
            at("the stolen goods.", 0.360f))
        assertEquals(1, paragraphs(sentence, BooleanArray(3)).size)
    }

    @Test fun regionNamesOnTheMapAreLeftAlone() {
        val legend = line("RECENTER L", 0.89f, 0.76f)
        val card = listOf(line("LEROY'S", 0.77f, 0.40f, 0.83f), line("Nautical-themed souvenir", 0.77f, 0.445f, 0.88f),
            line("Souvenirs", 0.77f, 0.485f, 0.82f), line("treasure.", 0.30f, 0.30f, 0.36f))
        val list = listOf(line("Hardware", 0.10f, 0.30f), line("Clothing", 0.10f, 0.35f), line("Food", 0.10f, 0.40f))
        val names = listOf(line("Ocean", 0.60f, 0.20f), line("Leonida", 0.45f, 0.65f), line("Little Cuba", 0.26f, 0.85f),
            line("srivers", 0.0f, 0.72f, 0.07f), line("Hamlet", 0.62f, 0.90f), line("448 km", 0.62f, 0.93f))
        val page = listOf(legend, line("MAP", 0.48f, 0.04f)) + card + list + names
        assertEquals(setOf("Ocean", "Leonida", "Little Cuba", "srivers", "Hamlet"), mapLabels(page).map { page[it].first }.toSet())
        // Without the map's own buttons a lone word may be anything.
        assertEquals(emptySet(), mapLabels(page - legend))
        // An interface word stays one.
        assertEquals(emptySet(), mapLabels(listOf(legend, line("Settings", 0.4f, 0.4f))))
    }
}
