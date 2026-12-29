// SPDX-License-Identifier: AGPL-3.0-only
package com.abrebostudio.consolegametranslator.xbox

import com.abrebostudio.consolegametranslator.xbox.XboxRemotePlay.Companion.chosenAfter
import com.abrebostudio.consolegametranslator.xbox.XboxRemotePlay.Companion.name
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What this app adds around the Xbox session: the account of the free trial, the chosen console, the problem's name. */
class XboxAccountTest {
    private val living = XboxConsole("A", "Salon", "XboxSeriesX", true)
    private val bedroom = XboxConsole("B", "Oda", "XboxOneS", false)

    private fun xsts(claims: String) = XboxXstsToken.parse(JSONObject(
        """{"Token":"T","NotAfter":"2026-11-16T10:16:00Z","DisplayClaims":{"xui":[$claims]}}"""))

    @Test fun theAccountNumberOfTheFreeTrialIsRead() {
        val token = xsts("""{"uhs":"H","xid":"2533274812345678"}""")
        assertEquals("2533274812345678", token.xuid)
        assertEquals("H", token.userHash)
        // Only the xboxlive.com token carries it.
        assertEquals("", xsts("""{"uhs":"H"}""").xuid)
    }

    @Test fun theChosenConsoleIsKeptAsItIs() {
        assertEquals(living, XboxConsole.fromJson(living.toJson()))
        assertNull(XboxConsole.fromJson(null))
        assertNull(XboxConsole.fromJson("bozuk"))
        assertNull(XboxConsole.fromJson("""{"name":"Salon"}"""))
    }

    @Test fun theListRenamesTheChosenConsoleAndKeepsAMissingOne() {
        val renamed = living.copy(name = "Yeni ad", streamingEnabled = false)
        assertEquals(renamed, chosenAfter(living, listOf(bedroom, renamed), accountChanged = false))
        assertEquals(living, chosenAfter(living, listOf(bedroom), accountChanged = false))
        assertEquals(living, chosenAfter(living, emptyList(), accountChanged = false))
        assertNull(chosenAfter(null, listOf(living), accountChanged = false))
    }

    @Test fun anotherAccountKeepsOnlyAConsoleItCanReach() {
        assertNull(chosenAfter(living, listOf(bedroom), accountChanged = true))
        assertEquals(living, chosenAfter(living, listOf(bedroom, living), accountChanged = true))
    }

    @Test fun theProblemIsNamedForTheAppsTexts() {
        fun named(kind: XboxError, stop: XboxSessionMachine.StopKind?) = XboxSessionState.Problem(kind, stop, null).name()
        // Still trying, or stopped for a reason that is the error itself (a new sign-in is needed).
        assertEquals("NO_PICTURE", named(XboxError.NO_PICTURE, null))
        assertEquals("SIGN_IN_REQUIRED", named(XboxError.SIGN_IN_REQUIRED, XboxSessionMachine.StopKind.OTHER))
        assertEquals("STOPPED_DROPPED", named(XboxError.NETWORK, XboxSessionMachine.StopKind.DROPPED))
        for (stop in XboxSessionMachine.StopKind.entries - XboxSessionMachine.StopKind.OTHER)
            assertEquals("STOPPED_$stop", named(XboxError.SERVICE, stop))
    }

    /** From CouchSubs' XboxFramePipeTest. */
    @Test fun closeContextNamesLastFrameAndAck() {
        assertEquals("son kare 0.2 sn önce, son onay 3.5 sn önce, onay 1200", XboxCloseContext.describe(10_000, 9_800, 6_500, 1200))
        assertEquals("kare gelmedi, onay gönderilmedi", XboxCloseContext.describe(10_000, 0, 0, 0))
    }

    /** From CouchSubs' XboxNoPictureAdviceTest. */
    @Test fun gameIsClosedBeforeTheXboxRestart() {
        val line = XboxSessionMachine.AUDIO_ONLY_LINE
        assertTrue(line, line.indexOf("Çık") in 1 until line.indexOf("10 sn"))
    }
}
