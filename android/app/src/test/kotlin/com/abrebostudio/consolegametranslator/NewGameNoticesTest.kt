package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewGameNoticesTest {
    @Test fun eachLanguageHasItsTopicAndDebugBuildsTheirOwn() {
        assertEquals("new_games_tr", NewGameNotices.topicFor(true, "tr", debug = false))
        assertEquals("new_games_pt-br", NewGameNotices.topicFor(true, "pt-BR", debug = false))
        assertEquals("test_new_games_ar", NewGameNotices.topicFor(true, "ar", debug = true))
    }

    @Test fun switchedOffOrWithoutALanguageThereIsNone() {
        assertNull(NewGameNotices.topicFor(false, "tr", debug = false))
        for (bad in listOf(null, "", "t", "tr/../x", "tr ar")) assertNull(NewGameNotices.topicFor(true, bad, debug = false))
    }
}
