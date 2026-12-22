package com.abrebostudio.consolegametranslator

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Finds the paired PS5 on the local network before a session starts. Routers hand out new addresses, so the one
 * saved at pairing can lead nowhere ("No route to host") while the console is on.
 */
internal object ConsoleLocator {
    private const val PS5_PORT = 9302
    private const val RESEND_MS = 400L
    private val QUESTION = "SRCH * HTTP/1.1\ndevice-discovery-protocol-version:00030010\n".toByteArray(Charsets.US_ASCII)

    /**
     * The address the console answers from, or null when it does not answer in time. The saved address and the
     * whole network are asked together, so a console that did not move costs no waiting. It is recognised by its
     * MAC; a pairing without one ([mac] null) only by a [nickname] that a single PS5 has.
     */
    fun find(
        savedHost: String,
        mac: ByteArray?,
        nickname: String,
        network: List<InetAddress> = broadcastAddresses(),
        port: Int = PS5_PORT,
        timeoutMs: Long = 2000,
    ): String? {
        val wanted = mac?.takeIf { it.isNotEmpty() }?.joinToString("") { "%02X".format(it) }
        val sameName = LinkedHashSet<String>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val targets = listOfNotNull(runCatching { InetAddress.getByName(savedHost) }.getOrNull()) + network
            val packet = DatagramPacket(ByteArray(2048), 2048)
            val end = System.nanoTime() + timeoutMs * 1_000_000
            var nextQuestion = System.nanoTime()
            while (System.nanoTime() < end) {
                if (System.nanoTime() >= nextQuestion) {
                    // One network may refuse the question (a VPN, mobile data); the others still get it.
                    for (target in targets) runCatching { socket.send(DatagramPacket(QUESTION, QUESTION.size, target, port)) }
                    nextQuestion = System.nanoTime() + RESEND_MS * 1_000_000
                }
                val wait = (minOf(end, nextQuestion) - System.nanoTime()) / 1_000_000
                socket.soTimeout = wait.coerceAtLeast(1).toInt()
                packet.length = 2048
                try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                val answer = fields(String(packet.data, 0, packet.length, Charsets.UTF_8))
                if (answer["host-type"] != "PS5") continue
                val address = packet.address.hostAddress ?: continue
                if (wanted != null) {
                    if (answer["host-id"].equals(wanted, ignoreCase = true)) return address
                } else if (nickname.isNotBlank() && answer["host-name"] == nickname) {
                    if (address == savedHost) return address
                    sameName += address
                }
            }
        }
        return sameName.singleOrNull()
    }

    private fun fields(answer: String): Map<String, String> = answer.lineSequence().drop(1).mapNotNull { line ->
        val colon = line.indexOf(':')
        if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
    }.toMap()

    private fun broadcastAddresses(): List<InetAddress> {
        val own = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }
        }.getOrDefault(emptyList())
        return (own + InetAddress.getByName("255.255.255.255")).distinct()
    }
}
