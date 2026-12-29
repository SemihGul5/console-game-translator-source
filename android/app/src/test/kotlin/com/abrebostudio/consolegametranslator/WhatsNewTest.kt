package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTest {
    @Test fun `an update shows the news until it was seen`() {
        assertEquals(WhatsNew.Answer.SHOW, WhatsNew.answer(0, 1, 5, 9))
        assertEquals(WhatsNew.Answer.SEEN, WhatsNew.answer(1, 1, 5, 9))
        assertEquals(WhatsNew.Answer.SHOW, WhatsNew.answer(1, 2, 5, 9))
    }

    @Test fun `a first install has no news, not after its first update either`() {
        assertEquals(WhatsNew.Answer.FIRST_INSTALL, WhatsNew.answer(0, 1, 5, 5))
        assertEquals(WhatsNew.Answer.SEEN, WhatsNew.answer(1, 1, 5, 9))
    }
}
