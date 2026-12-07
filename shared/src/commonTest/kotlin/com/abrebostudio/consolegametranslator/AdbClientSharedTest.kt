package com.abrebostudio.consolegametranslator

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The ADB protocol (shared since iOS stage 5a) against an in-memory TV, on
 * Android and iOS. Android's socket test (app AdbClientTest) still runs the
 * same client over a real socket.
 */
class AdbClientSharedTest {
    private val identity = object : AdbIdentity {
        override fun sign(token: ByteArray) = ByteArray(256) { (token[it % token.size] + 1).toByte() }
        override fun publicKeyPayload(name: String) = "KEY $name\u0000".encodeToByteArray()
    }

    @Test fun asksForApprovalRunsShellAndPushes() {
        val content = ByteArray(150_000) { (it % 251).toByte() }
        val tv = FakeTv()
        var approvalAsked = false
        val client = AdbClient.handshake(tv, identity, "test") { approvalAsked = true }
        assertTrue(approvalAsked)
        assertEquals(4096, client.maxData)
        assertEquals(listOf(AdbClient.HANDSHAKE_TIMEOUT_MILLIS, 90_000, AdbClient.TRANSFER_TIMEOUT_MILLIS), tv.timeouts)
        assertContentEquals(identity.sign(ByteArray(20) { 9 }), tv.signature)
        assertEquals("KEY test\u0000", tv.publicKey)
        assertEquals("arm64-v8a,armeabi-v7a", client.shell("getprop ro.product.cpu.abilist").trim())
        var position = 0
        var lastProgress = 0L
        client.push("/data/local/tmp/x.apk", { 1_700_000_000 }, { buffer ->
            if (position == content.size) -1 else {
                val count = minOf(buffer.size, content.size - position, 70_000)
                content.copyInto(buffer, 0, position, position + count)
                position += count
                count
            }
        }) { lastProgress = it }
        assertEquals(content.size.toLong(), lastProgress)
        assertEquals("Success", client.shell("pm install -r \"/data/local/tmp/x.apk\"").trim())
        client.close()
        assertTrue(tv.closed)
        assertEquals("/data/local/tmp/x.apk,33188", tv.pushedSpec)
        assertEquals(1_700_000_000, tv.pushedTime)
        assertContentEquals(content, tv.pushed.toByteArray())
        assertTrue(tv.largestWrite <= 4096)
        assertEquals(listOf("shell:getprop ro.product.cpu.abilist", "sync:", "shell:pm install -r \"/data/local/tmp/x.apk\""), tv.opened)
    }

    @Test fun aKnownKeyNeedsNoApproval() {
        val tv = FakeTv(keyKnown = true, maxData = 1_000_000)
        var approvalAsked = false
        val client = AdbClient.handshake(tv, identity, "test") { approvalAsked = true }
        assertFalse(approvalAsked)
        assertEquals(256 * 1024, client.maxData)
        assertEquals("", tv.publicKey)
    }

    @Test fun aDeniedKeyIsRejected() {
        val tv = FakeTv(deny = true)
        val error = assertFailsWith<AdbException> { AdbClient.handshake(tv, identity, "test") }
        assertEquals(AdbError.REJECTED, error.error)
        assertTrue(tv.closed)
    }

    @Test fun noAnswerIsAnApprovalTimeout() {
        val tv = FakeTv(silentAfterKey = true)
        val error = assertFailsWith<AdbException> { AdbClient.handshake(tv, identity, "test") }
        assertEquals(AdbError.APPROVAL_TIMEOUT, error.error)
        assertTrue(tv.closed)
    }

    @Test fun aSecondTokenAfterTheKeyIsRejected() {
        val tv = FakeTv(tokenAfterKey = true)
        val error = assertFailsWith<AdbException> { AdbClient.handshake(tv, identity, "test") }
        assertEquals(AdbError.REJECTED, error.error)
        assertEquals("the TV did not accept the key", error.detail)
    }

    @Test fun wirelessDebuggingPairingIsTlsRequired() {
        val tv = FakeTv(tls = true)
        assertEquals(AdbError.TLS_REQUIRED, assertFailsWith<AdbException> { AdbClient.handshake(tv, identity, "test") }.error)
    }

    @Test fun aBrokenConnectionDuringTheHandshakeIsClosed() {
        val tv = FakeTv(brokenAfterHello = true)
        val error = assertFailsWith<AdbException> { AdbClient.handshake(tv, identity, "test") }
        assertEquals(AdbError.CLOSED, error.error)
        assertEquals("Connection reset", error.detail)
    }

    @Test fun aRefusedPushReportsTheTvsReason() {
        val tv = FakeTv(keyKnown = true, pushFailure = "No space left on device")
        val client = AdbClient.handshake(tv, identity, "test")
        val error = assertFailsWith<AdbException> {
            client.push("/data/local/tmp/x.apk", { 0 }, { -1 })
        }
        assertEquals(AdbError.PUSH_FAILED, error.error)
        assertEquals("No space left on device", error.detail)
    }

    @Test fun aRefusedStreamIsAProtocolError() {
        val tv = FakeTv(keyKnown = true, refuseOpen = true)
        val client = AdbClient.handshake(tv, identity, "test")
        assertEquals(AdbError.PROTOCOL, assertFailsWith<AdbException> { client.shell("id") }.error)
    }

    @Test fun messagesHaveAdbsLayout() {
        val bytes = AdbClient.encodeMessage(AdbClient.OPEN, 1, 2, byteArrayOf(1, 2, 0xff.toByte()))
        assertContentEquals(
            byteArrayOf(
                0x4f, 0x50, 0x45, 0x4e, 1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0, 0x02, 0x01, 0, 0,
                0xb0.toByte(), 0xaf.toByte(), 0xba.toByte(), 0xb1.toByte(), 1, 2, 0xff.toByte(),
            ),
            bytes,
        )
        assertContentEquals(byteArrayOf(0x44, 0x41, 0x54, 0x41, 0x10, 0x27, 0, 0), AdbClient.syncHeader("DATA", 10_000))
    }

    @Test fun publicKeyLayoutOfASmallKnownModulus() {
        // n = 0x0123456789abcdef_fedcba9876543211 (odd, 16 bytes); R^2 mod n is checked against BigInteger on the JVM
        // (AdbPublicKeyJvmTest).
        val modulus = byteArrayOf(
            0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xab.toByte(), 0xcd.toByte(), 0xef.toByte(),
            0xfe.toByte(), 0xdc.toByte(), 0xba.toByte(), 0x98.toByte(), 0x76, 0x54, 0x32, 0x11,
        )
        val layout = AdbPublicKey.androidLayout(byteArrayOf(0) + modulus, 65537)
        assertEquals(4 + 4 + 16 + 16 + 4, layout.size)
        assertEquals(4, layout[0].toInt())
        // n0inv * n0 == -1 mod 2^32
        val n0 = 0x76543211L
        val n0inv = (layout[4].toLong() and 0xff) or ((layout[5].toLong() and 0xff) shl 8) or
            ((layout[6].toLong() and 0xff) shl 16) or ((layout[7].toLong() and 0xff) shl 24)
        assertEquals(0xffffffffL, (n0 * n0inv) and 0xffffffffL)
        assertContentEquals(modulus.reversedArray(), layout.copyOfRange(8, 24))
        assertContentEquals(byteArrayOf(1, 0, 1, 0), layout.copyOfRange(40, 44))
    }

    @Test fun pkcs1PublicKeyIsRead() {
        val modulus = ByteArray(256) { (it * 3 + 1).toByte() }.also { it[0] = 0xc1.toByte() }
        val der = byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x0a, 0x02, 0x82.toByte(), 0x01, 0x01, 0x00) + modulus +
            byteArrayOf(0x02, 0x03, 0x01, 0x00, 0x01)
        val (read, exponent) = AdbPublicKey.fromPkcs1(der)
        assertContentEquals(byteArrayOf(0) + modulus, read)
        assertEquals(65537, exponent)
        assertFailsWith<IllegalArgumentException> { AdbPublicKey.fromPkcs1(der.copyOf(100)) }
        assertFailsWith<IllegalArgumentException> { AdbPublicKey.fromPkcs1(byteArrayOf(0x02, 0x01, 0x05)) }
    }

    /** Enough of adbd for one session, answering each message the client writes. */
    private class FakeTv(
        private val keyKnown: Boolean = false,
        private val deny: Boolean = false,
        private val silentAfterKey: Boolean = false,
        private val tokenAfterKey: Boolean = false,
        private val tls: Boolean = false,
        private val brokenAfterHello: Boolean = false,
        private val refuseOpen: Boolean = false,
        private val pushFailure: String? = null,
        private val maxData: Int = 4096,
    ) : AdbTransport {
        val timeouts = mutableListOf<Int>()
        var signature = ByteArray(0)
        var publicKey = ""
        val opened = mutableListOf<String>()
        val pushed = ByteSink()
        var pushedSpec = ""
        var pushedTime = 0
        var largestWrite = 0
        var closed = false
        private val token = ByteArray(20) { 9 }
        private val toClient = ArrayDeque<Byte>()
        private var silent = false
        private var broken = false
        private var nextRemote = 100
        private val shells = mutableMapOf<Int, String>()
        private val syncs = mutableMapOf<Int, ByteSink>()
        private val syncPositions = mutableMapOf<Int, Int>()
        private val syncStages = mutableMapOf<Int, String>()

        override fun readFully(buffer: ByteArray) {
            if (broken) throw AdbIoException("Connection reset")
            if (toClient.size < buffer.size) {
                if (silent) throw AdbTimeoutException("Read timed out")
                throw AdbException(AdbError.CLOSED, "the TV closed the connection")
            }
            for (index in buffer.indices) buffer[index] = toClient.removeFirst()
        }

        override fun setReadTimeout(millis: Int) {
            timeouts += millis
        }

        override fun close() {
            closed = true
        }

        override fun write(bytes: ByteArray) {
            val command = int(bytes, 0)
            val arg0 = int(bytes, 4)
            val arg1 = int(bytes, 8)
            val length = int(bytes, 12)
            check(int(bytes, 20) == command.inv() && length == bytes.size - 24)
            check(int(bytes, 16) == bytes.copyOfRange(24, bytes.size).sumOf { it.toInt() and 0xff })
            val data = bytes.copyOfRange(24, bytes.size)
            when (command) {
                AdbClient.CNXN -> {
                    check(arg0 == AdbClient.VERSION && arg1 == 256 * 1024 && data.decodeToString() == "host::\u0000")
                    when {
                        tls -> send(AdbClient.STLS, 0x01000000, 0)
                        brokenAfterHello -> broken = true
                        else -> send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token)
                    }
                }
                AdbClient.AUTH -> when (arg0) {
                    AdbClient.AUTH_SIGNATURE -> {
                        signature = data
                        if (keyKnown) hello() else send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token)
                    }
                    AdbClient.AUTH_RSAPUBLICKEY -> {
                        publicKey = data.decodeToString()
                        when {
                            deny -> Unit
                            silentAfterKey -> silent = true
                            tokenAfterKey -> send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token)
                            else -> hello()
                        }
                    }
                }
                AdbClient.OPEN -> {
                    val destination = data.decodeToString().trimEnd('\u0000')
                    opened += destination
                    if (refuseOpen) return send(AdbClient.CLSE, 0, arg0)
                    val local = nextRemote++
                    send(AdbClient.OKAY, local, arg0)
                    if (destination.startsWith("shell:")) {
                        val text = if (destination.contains("abilist")) "arm64-v8a,armeabi-v7a\n" else "Success\n"
                        shells[local] = text
                        send(AdbClient.WRTE, local, arg0, text.encodeToByteArray())
                    } else {
                        syncs[local] = ByteSink()
                        syncPositions[local] = 0
                        syncStages[local] = "SEND"
                    }
                }
                AdbClient.OKAY -> if (shells.remove(arg1) != null) send(AdbClient.CLSE, arg1, arg0)
                AdbClient.WRTE -> {
                    largestWrite = maxOf(largestWrite, data.size)
                    check(data.size <= maxData.coerceAtMost(256 * 1024))
                    send(AdbClient.OKAY, arg1, arg0)
                    sync(arg1, arg0, data)
                }
                AdbClient.CLSE -> Unit
            }
        }

        private fun hello() = send(AdbClient.CNXN, AdbClient.VERSION, maxData, "device::".encodeToByteArray())

        /** The sync service: SEND spec, DATA chunks, DONE, then QUIT. */
        private fun sync(local: Int, remote: Int, data: ByteArray) {
            val stream = syncs[local] ?: return
            stream.write(data)
            while (true) {
                val all = stream.toByteArray()
                var position = syncPositions.getValue(local)
                if (all.size - position < 8) return
                val id = all.copyOfRange(position, position + 4).decodeToString()
                val value = int(all, position + 4)
                val need = if (id == "SEND" || id == "DATA") value else 0
                if (all.size - position - 8 < need) return
                position += 8
                when (id) {
                    "SEND" -> pushedSpec = all.copyOfRange(position, position + need).decodeToString()
                    "DATA" -> {
                        check(syncStages[local] == "SEND" && value <= 64 * 1024)
                        pushed.write(all, position, need)
                    }
                    "DONE" -> {
                        pushedTime = value
                        if (pushFailure != null) {
                            val reason = pushFailure.encodeToByteArray()
                            send(AdbClient.WRTE, local, remote, AdbClient.syncHeader("FAIL", reason.size) + reason)
                        } else {
                            send(AdbClient.WRTE, local, remote, AdbClient.syncHeader("OKAY", 0))
                        }
                        syncStages[local] = "DONE"
                    }
                    "QUIT" -> syncStages[local] = "QUIT"
                    else -> error("unexpected sync id $id")
                }
                position += need
                syncPositions[local] = position
            }
        }

        private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
            for (byte in AdbClient.encodeMessage(command, arg0, arg1, data)) toClient.addLast(byte)
        }

        private fun int(bytes: ByteArray, at: Int) =
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                ((bytes[at + 2].toInt() and 0xff) shl 16) or ((bytes[at + 3].toInt() and 0xff) shl 24)
    }
}
