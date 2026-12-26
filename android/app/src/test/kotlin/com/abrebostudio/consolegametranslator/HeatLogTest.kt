package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Test

class HeatLogTest {
    @Test fun aLineSaysHowWarmThePhoneIs() {
        val line = HeatLog.line(12, 384, 71, false, 1, 0.8f, 145, false)
        assertEquals("12 dk, pil 38.4°C, %71, ısı durumu 1, ısı payı 0.80, işlemci %145, ekran kapalı", line)
        assertEquals(line, SessionLog.clean(line))
    }

    @Test fun whatThePhoneDoesNotTellIsLeftOut() {
        assertEquals("0 dk, pil 32.0°C, %49 şarjda, ekran açık", HeatLog.line(0, 320, 49, true, null, null, null, true))
    }

    @Test fun aDimmedScreenIsNotALockedPhone() {
        assertEquals("5 dk, pil 31.0°C, %60, ekran karartılmış", HeatLog.line(5, 310, 60, false, null, null, null, true, true))
        assertEquals("5 dk, pil 31.0°C, %60, ekran kapalı", HeatLog.line(5, 310, 60, false, null, null, null, false, true))
    }
}
