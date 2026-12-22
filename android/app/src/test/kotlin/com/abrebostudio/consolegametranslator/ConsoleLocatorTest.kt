package com.abrebostudio.consolegametranslator

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pretend consoles on loopback addresses; "the network" is the list of them. */
class ConsoleLocatorTest {
    private val mac = byteArrayOf(0x78, 0xC8.toByte(), 0x01, 0x02, 0x03, 0x04)
    private val sockets = ArrayList<DatagramSocket>()
    private val port = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    @After fun close() = sockets.forEach { it.close() }

    private fun console(address: String, id: String, name: String = "PS5-717", type: String = "PS5"): InetAddress {
        val at = InetAddress.getByName(address)
        val socket = DatagramSocket(port, at).also { sockets += it }
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(512), 512)
            val answer = "HTTP/1.1 200 Ok\nhost-id:$id\nhost-type:$type\nhost-name:$name\nhost-request-port:997\n".toByteArray()
            runCatching {
                while (true) {
                    socket.receive(packet)
                    assertTrue(String(packet.data, 0, packet.length).startsWith("SRCH * HTTP/1.1\n"))
                    socket.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                }
            }
        }
        return at
    }

    private fun find(saved: String, network: List<InetAddress>, mac: ByteArray? = this.mac, name: String = "PS5-717") =
        ConsoleLocator.find(saved, mac, name, network, port, timeoutMs = 700)

    @Test fun aConsoleWithANewAddressIsFoundByItsMac() {
        val other = console("127.0.0.3", "AABBCCDDEEFF")
        val moved = console("127.0.0.4", "78c801020304")
        assertEquals("127.0.0.4", find("127.0.0.9", listOf(other, moved)))
        // Another PS5 now has the old address: it is not taken for the paired one.
        assertEquals("127.0.0.4", find("127.0.0.3", listOf(other, moved)))
    }

    @Test fun aConsoleThatDidNotMoveAnswersWithoutWaiting() {
        console("127.0.0.4", "78C801020304")
        val started = System.nanoTime()
        assertEquals("127.0.0.4", ConsoleLocator.find("127.0.0.4", mac, "PS5-717", emptyList(), port, timeoutMs = 5000))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2500)
    }

    @Test fun nothingIsGuessedWhenThePairedConsoleIsSilent() {
        val other = console("127.0.0.3", "AABBCCDDEEFF")
        assertNull(find("127.0.0.9", listOf(other)))
        assertNull(find("127.0.0.9", emptyList()))
    }

    @Test fun aPairingWithoutMacNeedsOneConsoleOfThatName() {
        val first = console("127.0.0.3", "AABBCCDDEEFF")
        val ps4 = console("127.0.0.5", "112233445566", type = "PS4")
        assertEquals("127.0.0.3", find("127.0.0.9", listOf(first, ps4), mac = null))
        assertNull(find("127.0.0.9", listOf(first), mac = null, name = "Salon"))
        val second = console("127.0.0.4", "78C801020304")
        assertNull(find("127.0.0.9", listOf(first, second), mac = null))
    }
}
