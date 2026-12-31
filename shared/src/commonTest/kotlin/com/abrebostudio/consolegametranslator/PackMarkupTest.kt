package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PackMarkupTest {
    private fun check(expected: String, text: String) = assertEquals(expected, withoutPackMarkup(text))

    @Test fun theGameFilesCodesAreNotShown() {
        check("Lola'nın Karaborsasında yeni eşyalar var!",
            "Lola'nın [FORMAT_TETRA_GOLD_BOLD]Karaborsasında[FORMAT_TETRA_GOLD_BOLD_END] yeni eşyalar var!")
        check("Harika! Ben Yagoro.", "Harika! [beat]Ben Yagoro.")
        check("Hey! Dur!", "[&scream]Hey![/&scream] [&scream]Dur![/&scream]")
        check("Keşke yükünü paylaşsaydı...", "[&breath)Keşke yükünü paylaşsaydı...")
        check("Sand Island Hunters", "<color =\"FFFFFF00\">Sand Island<br><size=\"0.015\">Hunters")
        check("Biraz kibirli.", "<li>Biraz kibirli.")
        check("Bir yüzük.\n\nBu gerçek", "Bir yüzük.\n\n<HiddenLore req=“chaos,faith”>Bu gerçek</>")
        check("Anahtar Kartlar:", "Anahtar Kartlar: <count=0>")
        check("Lütfen kapıyı aç.", "Lütfen [delay:-1.3]kapıyı aç.")
    }

    @Test fun aButtonsCodeBecomesThisButton() {
        check("Koşarken bu tuşu basılı tut.", "Koşarken [BUTTON] tuşunu basılı tut.")
        check("Yeryüzüne dönmek için bu tuşa bas.", "Yeryüzüne dönmek için <button=show-status> tuşuna bas.")
        check("Tuzakları yanındayken bu tuşa basarak boz.", "Tuzakları yanındayken ilgili tuş tuşuna basarak boz.")
        check("İptal", "[DÜĞME] İptal")
        check("Sil", "ilgili tuş Sil")
        check("Hold to return aboveground.", "Hold <button=show-status> to return aboveground.")
        check("Yalnızca ilgili tuşa bas.", "Yalnızca ilgili tuşa bas.")
    }

    @Test fun wordsAGameShowsInBracketsStay() {
        for (text in listOf("[güler] Geliyorum.", "<telsizden> Onaylandı.", "[Er Park], acele et!", "Altın Rün [1]", "<daniel@haxx.se>",
            "Havan için [ekipman 4] tuşuna bas.", "< > - nesne değiştir", "Gelişmiş takip cihazı , tetiklenmek", "[beat]", "I <3 you"))
            check(text, text)
    }

    @Test fun aPackIsReadWithoutCodesOnBothSides() {
        val memory = GameTranslationMemory.parse("g", "en", "tr", """{"game":"g","source":"en","target":"tr","entries":[
            {"id":"1","english":"Wonderful, my friend! [beat]I'm Yagoro.","turkish":"Harika dostum! [beat]Ben Yagoro."}]}""")
        assertEquals("Harika dostum! Ben Yagoro.", assertNotNull(memory.find("Wonderful, my friend! I'm Yagoro.")).target)
    }

    @Test fun aGamesActionCodeIsThePlaceOfItsButton() {
        // 007 First Light: players saw "{ES_SilentTakedown}" in the translation.
        val memory = GameTranslationMemory.parse("g", "en", "ar", """{"schemaVersion":2,"game":"g","source":"en","target":"ar","entries":[
            {"id":"1","sourceText":"{ES_SilentTakedown} to do a takedown from behind an enemy.","targetText":"{ES_SilentTakedown} لتنفيذ عملية"},
            {"id":"2","sourceText":"{ES_MoveForward} and press {ES_Agility/NoGesture} to climb.","targetText":"{ES_MoveForward} ثم اضغط على {ES_Agility/NoGesture} للصعود"}]}""")
        val takedown = assertNotNull(memory.find("Press O to do a takedown from behind an enemy.")).target
        assertEquals("لتنفيذ عملية", withoutButtonMarks(takedown))
        assertEquals("$ICON_PLACEHOLDER لتنفيذ عملية", insertButtonIcons(takedown, 1, turkish = false))
        val climb = assertNotNull(memory.find("Hold and press X to climb.")).target
        assertEquals("$ICON_PLACEHOLDER ثم اضغط على $ICON_PLACEHOLDER للصعود", insertButtonIcons(climb, 2, turkish = false))
        assertEquals("$ICON_PLACEHOLDER ثم اضغط على للصعود", insertButtonIcons(climb, 1, turkish = false))
        // A number the game fills in is no button.
        check("{0} مرتبط بـ {1}", "{0} مرتبط بـ {1}")
    }
}
