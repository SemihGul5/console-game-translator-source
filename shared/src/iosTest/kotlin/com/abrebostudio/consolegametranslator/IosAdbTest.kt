package com.abrebostudio.consolegametranslator

import platform.Foundation.NSData
import kotlin.test.Test
import kotlin.test.assertEquals

class IosAdbTest {
    private val key = object : IosAdbKey {
        override fun signToken(token: NSData): NSData? = null
        override fun publicKeyPkcs1(): NSData? = null
    }
    private val listener = object : IosAdbListener {
        override fun approvalNeeded() = Unit
        override fun sent(bytes: Long) = Unit
    }

    @Test fun aClosedPortIsUnreachable() {
        val session = IosAdbSession(key, "test", listener)
        val answer = session.connect("127.0.0.1", 1)
        assertEquals("unreachable", answer.code)
        assertEquals("connection_lost", session.shell("id").code)
        session.close()
    }
}
