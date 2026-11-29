package com.abrebostudio.consolegametranslator

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.concurrent.thread

class AdbClientTest {
    private val base64: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) }
    private val key = AdbKey.generate(base64)

    @Test fun signatureIsPkcs1Sha1OverTheToken() {
        val token = ByteArray(20) { (it * 7).toByte() }
        val signature = key.sign(token)
        assertEquals(256, signature.size)
        val block = AdbKey.toFixedSize(BigInteger(1, signature).modPow(key.publicExponent, key.modulus).toByteArray(), 256)
        assertEquals(0, block[0].toInt())
        assertEquals(1, block[1].toInt())
        assertTrue((2 until 256 - 36).all { block[it] == 0xff.toByte() })
        assertEquals(0, block[256 - 36].toInt())
        assertArrayEquals(token, block.copyOfRange(256 - 20, 256))
    }

    @Test fun publicKeyHasTheLayoutAdbdReads() {
        val encoded = key.androidPublicKey()
        assertEquals(524, encoded.size)
        val buffer = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, buffer.int)
        val n0inv = buffer.int.toLong() and 0xffffffffL
        val modulus = ByteArray(256).also { buffer.get(it) }
        val rr = ByteArray(256).also { buffer.get(it) }
        assertEquals(65537, buffer.int)
        val n = BigInteger(1, modulus.reversedArray())
        assertEquals(key.modulus, n)
        // n0inv * n[0] == -1 mod 2^32
        val n0 = n.mod(BigInteger.ONE.shiftLeft(32)).toLong()
        assertEquals(0xffffffffL, (n0 * n0inv) and 0xffffffffL)
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n), BigInteger(1, rr.reversedArray()))
        val payload = String(key.publicKeyPayload("Oyun Cevirmeni@test"))
        assertTrue(payload.endsWith(" Oyun_Cevirmeni@test\u0000"))
        assertArrayEquals(encoded, Base64.getDecoder().decode(payload.substringBefore(' ')))
    }

    @Test fun connectsAsksForApprovalRunsShellAndPushes() {
        val content = ByteArray(150_000) { (it % 251).toByte() }
        val file = File.createTempFile("tvapp", ".apk").apply { writeBytes(content); deleteOnExit() }
        val adbd = FakeAdbd(key)
        var approvalAsked = false
        val client = AdbClient.connect("127.0.0.1", adbd.port, key, "test") { approvalAsked = true }
        client.use {
            assertTrue(approvalAsked)
            assertEquals(4096, client.maxData)
            assertEquals("arm64-v8a,armeabi-v7a", client.shell("getprop ro.product.cpu.abilist").trim())
            var lastProgress = 0L
            client.push(file, "/data/local/tmp/x.apk") { lastProgress = it }
            assertEquals(content.size.toLong(), lastProgress)
            assertEquals("Success", client.shell("pm install -r \"/data/local/tmp/x.apk\"").trim())
        }
        adbd.join()
        assertEquals("/data/local/tmp/x.apk,33188", adbd.pushedSpec)
        assertArrayEquals(content, adbd.pushed.toByteArray())
        assertEquals(listOf("shell:getprop ro.product.cpu.abilist", "sync:", "shell:pm install -r \"/data/local/tmp/x.apk\""), adbd.opened)
    }

    @Test fun aKnownKeyNeedsNoApproval() {
        val adbd = FakeAdbd(key, keyKnown = true)
        var approvalAsked = false
        AdbClient.connect("127.0.0.1", adbd.port, key, "test") { approvalAsked = true }.use { client ->
            assertEquals("arm64-v8a,armeabi-v7a", client.shell("getprop ro.product.cpu.abilist").trim())
        }
        assertFalse(approvalAsked)
    }

    @Test fun aClosedPortIsUnreachable() {
        val port = ServerSocket(0).use { it.localPort }
        val error = assertThrows(AdbException::class.java) { AdbClient.connect("127.0.0.1", port, key, "test") }
        assertEquals(AdbError.UNREACHABLE, error.error)
    }

    @Test fun aDeniedKeyIsRejected() {
        val adbd = FakeAdbd(key, deny = true)
        val error = assertThrows(AdbException::class.java) { AdbClient.connect("127.0.0.1", adbd.port, key, "test") }
        assertEquals(AdbError.REJECTED, error.error)
        adbd.join()
    }

    /** Enough of adbd for one session: auth, two shell commands and one sync push. */
    private class FakeAdbd(private val key: AdbKey, private val keyKnown: Boolean = false, private val deny: Boolean = false) {
        private val server = ServerSocket(0)
        val port = server.localPort
        val opened = mutableListOf<String>()
        val pushed = ByteArrayOutputStream()
        var pushedSpec = ""
        private val worker = thread { serve() }

        fun join() = worker.join(5_000)

        private fun serve() = server.use {
            server.accept().use { socket ->
                val input = DataInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val hello = read(input)
                check(hello.command == AdbClient.CNXN && hello.arg0 == AdbClient.VERSION)
                val token = ByteArray(20) { 9 }
                send(output, AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token)
                val signature = read(input)
                check(signature.command == AdbClient.AUTH && signature.arg0 == AdbClient.AUTH_SIGNATURE)
                if (!keyKnown) {
                    send(output, AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token)
                    val publicKey = read(input)
                    check(publicKey.command == AdbClient.AUTH && publicKey.arg0 == AdbClient.AUTH_RSAPUBLICKEY)
                    if (deny) return@use
                }
                send(output, AdbClient.CNXN, AdbClient.VERSION, 4096, "device::".toByteArray())
                var nextRemote = 100
                while (true) {
                    val open = try { read(input) } catch (_: Exception) { return@use }
                    if (open.command != AdbClient.OPEN) continue
                    val destination = String(open.data).trimEnd('\u0000')
                    opened += destination
                    val local = nextRemote++
                    val remote = open.arg0
                    send(output, AdbClient.OKAY, local, remote, ByteArray(0))
                    if (destination.startsWith("shell:")) {
                        val text = if (destination.contains("abilist")) "arm64-v8a,armeabi-v7a\n" else "Success\n"
                        send(output, AdbClient.WRTE, local, remote, text.toByteArray())
                        check(read(input).command == AdbClient.OKAY)
                        send(output, AdbClient.CLSE, local, remote, ByteArray(0))
                        check(read(input).command == AdbClient.CLSE)
                    } else {
                        sync(input, output, local, remote)
                    }
                }
            }
        }

        private fun sync(input: DataInputStream, output: OutputStream, local: Int, remote: Int) {
            val stream = ByteArrayOutputStream()
            var position = 0
            fun need(count: Int): ByteArray {
                while (stream.size() - position < count) {
                    val message = read(input)
                    check(message.command == AdbClient.WRTE && message.data.size <= 4096)
                    stream.write(message.data)
                    send(output, AdbClient.OKAY, local, remote, ByteArray(0))
                }
                return stream.toByteArray().copyOfRange(position, position + count).also { position += count }
            }
            fun header(): Pair<String, Int> {
                val bytes = need(8)
                return String(bytes, 0, 4) to ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            }
            val (send, length) = header()
            check(send == "SEND")
            pushedSpec = String(need(length))
            while (true) {
                val (id, value) = header()
                if (id == "DONE") break
                check(id == "DATA" && value <= 64 * 1024)
                pushed.write(need(value))
            }
            send(output, AdbClient.WRTE, local, remote, AdbClient.syncHeader("OKAY", 0))
            check(read(input).command == AdbClient.OKAY)
            val (quit, _) = header()
            check(quit == "QUIT")
            check(read(input).command == AdbClient.CLSE)
        }

        private fun send(output: OutputStream, command: Int, arg0: Int, arg1: Int, data: ByteArray) {
            output.write(AdbClient.encodeMessage(command, arg0, arg1, data))
            output.flush()
        }

        private fun read(input: DataInputStream): AdbClient.Message {
            val header = ByteArray(24).also { input.readFully(it) }
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = buffer.int
            val arg0 = buffer.int
            val arg1 = buffer.int
            val length = buffer.int
            val checksum = buffer.int
            check(buffer.int == command.inv())
            val data = ByteArray(length).also { input.readFully(it) }
            check(checksum == data.sumOf { it.toInt() and 0xff })
            return AdbClient.Message(command, arg0, arg1, data)
        }
    }
}
