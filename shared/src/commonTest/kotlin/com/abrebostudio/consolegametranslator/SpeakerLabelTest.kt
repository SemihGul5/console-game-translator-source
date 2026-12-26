package com.abrebostudio.consolegametranslator

import kotlin.test.*

class SpeakerLabelTest {
    @Test fun aSpeakerNameStaysOutOfTheMachineTranslation() {
        // The log: "Final Chapter: Uh-huh... hang on." -> "Son Bölüm: Uh-ha ... asılı."
        val split = splitSpeakerLabel("Final Chapter: Uh-huh... hang on.")
        assertEquals("Final Chapter", split.label)
        assertEquals("Uh-huh... hang on.", split.body)
        assertEquals("Final Chapter: Bir saniye.", split.relabel("Bir saniye."))
        assertEquals("Lucia", splitSpeakerLabel("AYHO Lucia: 'Cause they're gonna help us!").label)
        assertEquals("Jason", splitSpeakerLabel("Jason: Why? Why, Lu?").label)
    }

    @Test fun interfaceLabelsAndPlainLinesAreTranslatedWhole() {
        assertNull(splitSpeakerLabel("Tip: Hold the button to sprint.").label)
        assertNull(splitSpeakerLabel("Meet me at 5: the docks").label)
        assertNull(splitSpeakerLabel("No label here.").label)
        assertNull(splitSpeakerLabel("Jason: ...").label)
        assertEquals("No label here.", splitSpeakerLabel("No label here.").relabel("No label here."))
    }

    @Test fun theSendersNameIsLeftOutOfAPhoneMessage() {
        val message = "Hey, I'm back. Sahara put up a good fight"
        assertEquals(message, withoutSenderName("Burned Man $message", "Burned Man"))
        assertEquals(message, withoutSenderName("O Burned Man $message", "Burned Man"))
        // The name elsewhere, or nothing after it: unchanged.
        assertEquals("I met Burned Man today", withoutSenderName("I met Burned Man today", "Burned Man"))
        assertEquals("Burned Man", withoutSenderName("Burned Man", "Burned Man"))
    }

    /** Resident Evil Requiem writes "???:" before somebody Grace does not know yet. */
    @Test
    fun anUnknownSpeakerIsANameToo() {
        for (label in listOf("???:", "?? ?:", "??:", "7??:", "??2 :")) {
            val split = splitSpeakerLabel("$label It hasn’t been easy.")
            assertEquals("???", split.label, label)
            assertEquals("It hasn’t been easy.", split.body, label)
        }
        for (text in listOf("777: It hasn’t been easy.", "??? It hasn’t been easy.", "What?: no way", "Really?? 2: two left"))
            assertNull(splitSpeakerLabel(text).label, text)
        assertEquals("Kolay olmadı.", withoutSpeakerNames("???: Kolay olmadı.", "???: It hasn’t been easy.", null))
        assertEquals(listOf("Grace: Hello?", "???: Rest now, Grace."), speakerTurns("Grace: Hello? ???: Rest now, Grace."))
    }

    @Test
    fun aPackLineOfAnUnknownSpeakerKeepsTheQuestionMarks() {
        val memory = GameTranslationMemory.parse("requiem", "en", "tr", """{"schemaVersion":2,"game":"requiem","source":"en","target":"tr",
            "speakers":{"???":"???","Victor":"Victor"},"entries":[
            {"id":"1","sourceText":"It hasn’t been easy.","targetText":"Kolay olmadı.","speaker":"???"},
            {"id":"2","sourceText":"I’m the one who planted that body.","targetText":"O cesedi oraya ben koydum.","speaker":"Victor"}]}""")
        val own = memory.find("???: It hasn't been easy.")
        assertEquals("???", own?.speaker)
        assertEquals("???: Kolay olmadı.", subtitleTextEvent(0, own!!.target, "x", own)["text"])
        // The pack knows who it is; the game does not say it yet.
        val hidden = memory.find("7??: I'm the one who planted that body.")
        assertEquals("2", hidden?.entryId)
        assertEquals("???", hidden?.speaker)
        val line = DubbingLineTracker({ 0L }).newLines(0, "???: Kolay olmadı.", "???").single()
        assertEquals("Kolay olmadı.", line.text)
        assertEquals("???", line.speaker)
    }
}
