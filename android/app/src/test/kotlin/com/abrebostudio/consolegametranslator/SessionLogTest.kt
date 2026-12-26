package com.abrebostudio.consolegametranslator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLogTest {
    @Test
    fun keysAddressesAndMailsNeverStay() {
        val token = "eyJhbGciOiJSU0EtT0FFUCIsImVuYyI6IkEyNTZHQ00iLCJ4NXQiOiJ"
        val line = SessionLog.clean("oturum token=$token kisi@example.com 192.168.1.27 8.8.4.4 fe80:0:0:1:2:3:4:5")
        assertFalse(line, line.contains(token) || line.contains("example.com") || line.contains("1.27") || line.contains("8.8.4.4"))
        assertTrue(line, line.contains("192.168.x.x") && line.contains("<ip>") && line.contains("<ip6>"))
        // What helps us stays.
        assertEquals("ilk kare 1920x1080, kod 0x8007139F", SessionLog.clean("ilk kare 1920x1080,\n kod 0x8007139F"))
    }

    @Test
    fun theReportKeepsTheNewestLinesWithinItsSize() {
        SessionLog.clear()
        repeat(SessionLog.MAX_LINES + 50) { SessionLog.add("test", "satir $it") }
        val all = SessionLog.text(Int.MAX_VALUE)
        assertTrue(all.endsWith("satir ${SessionLog.MAX_LINES + 49}"))
        assertFalse(all.contains("satir 49\n"))
        assertTrue(SessionLog.text(200).length <= 200)
        SessionLog.clear()
    }
}
