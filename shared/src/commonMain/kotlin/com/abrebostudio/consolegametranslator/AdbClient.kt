package com.abrebostudio.consolegametranslator

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.min

/**
 * A small ADB client for the TV's network debugging port (5555): connect with
 * this phone's RSA key, run shell commands and push a file. Written from the
 * public ADB protocol description (AOSP packages/modules/adb, protocol.txt and
 * SYNC.TXT); no third-party code. Not thread-safe: one caller, one stream at a
 * time. The socket ([AdbTransport]) and the key ([AdbIdentity]) belong to the
 * platform (Android: java.net.Socket and BigInteger, app/AdbSocket.kt; iOS:
 * posix socket and the Keychain, IosAdb.ios.kt).
 */
class AdbClient private constructor(private val transport: AdbTransport) : AutoCloseable {
    /** Largest payload of one message, agreed with the device. */
    var maxData: Int = MAX_DATA_V1
        private set
    private var nextLocalId = 1

    class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    /** Runs `shell:<command>` and returns everything it printed. */
    fun shell(command: String): String {
        val stream = open("shell:$command")
        val out = ByteSink()
        out.write(stream.pending.toByteArray())
        stream.pending.reset()
        while (!stream.closed) {
            val message = readFor(stream)
            when (message.command) {
                WRTE -> { out.write(message.data); write(OKAY, stream.local, stream.remote, EMPTY) }
                CLSE -> stream.closed = true
            }
        }
        write(CLSE, stream.local, stream.remote, EMPTY)
        return out.toByteArray().decodeToString()
    }

    /**
     * Pushes a file to [remotePath] on the device with the sync service. [read]
     * fills the buffer like InputStream.read (count, or -1 at the end);
     * [progress] gets the bytes sent so far; [modifiedSeconds] is the file's
     * time (seconds since 1970).
     */
    fun push(
        remotePath: String,
        modifiedSeconds: () -> Int,
        read: (ByteArray) -> Int,
        mode: Int = REGULAR_FILE_0644,
        progress: (Long) -> Unit = {},
    ) {
        val stream = open("sync:")
        val writer = StreamWriter(stream)
        val spec = "$remotePath,$mode".encodeToByteArray()
        writer.write(syncHeader(SYNC_SEND, spec.size))
        writer.write(spec)
        val buffer = ByteArray(SYNC_DATA_MAX)
        var sent = 0L
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count == 0) continue
            writer.write(syncHeader(SYNC_DATA, count))
            writer.write(buffer, 0, count)
            sent += count
            progress(sent)
        }
        writer.write(syncHeader(SYNC_DONE, modifiedSeconds()))
        writer.flush()
        val reply = readSync(stream, 8)
        val id = ascii(reply, 0, 4)
        val length = littleEndianInt(reply, 4)
        if (id != "OKAY") {
            val reason = if (id == "FAIL" && length in 1..4096) readSync(stream, length).decodeToString() else id
            closeStream(stream)
            throw AdbException(AdbError.PUSH_FAILED, reason)
        }
        writer.write(syncHeader(SYNC_QUIT, 0))
        writer.flush()
        closeStream(stream)
    }

    override fun close() = transport.close()

    // --- streams -------------------------------------------------------------

    private class Stream(val local: Int) {
        var remote = 0
        var closed = false
        /** Data the device wrote while we were waiting for something else. */
        val pending = ByteSink()
    }

    private fun open(destination: String): Stream {
        val stream = Stream(nextLocalId++)
        write(OPEN, stream.local, 0, (destination + "\u0000").encodeToByteArray())
        while (stream.remote == 0) {
            val message = readFor(stream)
            when (message.command) {
                OKAY -> stream.remote = message.arg0
                CLSE -> throw AdbException(AdbError.PROTOCOL, "the TV refused \"$destination\"")
            }
        }
        return stream
    }

    /** The next message for [stream] (others are ignored). */
    private fun readFor(stream: Stream): Message {
        while (true) {
            val message = read()
            if (message.command == CNXN || message.command == AUTH) continue
            if (message.arg1 != stream.local) continue
            return message
        }
    }

    /** Waits for the device's OKAY to our last WRTE; data written meanwhile is kept. */
    private fun awaitOkay(stream: Stream) {
        while (true) {
            val message = readFor(stream)
            when (message.command) {
                OKAY -> return
                WRTE -> { stream.pending.write(message.data); write(OKAY, stream.local, stream.remote, EMPTY) }
                CLSE -> { stream.closed = true; throw AdbException(AdbError.PUSH_FAILED, "the TV closed the transfer") }
            }
        }
    }

    private fun readSync(stream: Stream, count: Int): ByteArray {
        while (stream.pending.size < count) {
            val message = readFor(stream)
            when (message.command) {
                WRTE -> { stream.pending.write(message.data); write(OKAY, stream.local, stream.remote, EMPTY) }
                CLSE -> { stream.closed = true; throw AdbException(AdbError.PUSH_FAILED, "the TV closed the transfer") }
            }
        }
        val all = stream.pending.toByteArray()
        stream.pending.reset()
        stream.pending.write(all, count, all.size - count)
        return all.copyOf(count)
    }

    private fun closeStream(stream: Stream) {
        if (!stream.closed) write(CLSE, stream.local, stream.remote, EMPTY)
    }

    /** Collects stream bytes into WRTE messages of at most [maxData], one in flight at a time. */
    private inner class StreamWriter(private val stream: Stream) {
        private val buffer = ByteArray(maxData)
        private var size = 0

        fun write(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
            var position = offset
            var left = length
            while (left > 0) {
                val count = min(left, buffer.size - size)
                bytes.copyInto(buffer, size, position, position + count)
                size += count
                position += count
                left -= count
                if (size == buffer.size) flush()
            }
        }

        fun flush() {
            if (size == 0) return
            write(WRTE, stream.local, stream.remote, buffer.copyOf(size))
            size = 0
            awaitOkay(stream)
        }
    }

    // --- framing -------------------------------------------------------------

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        transport.write(encodeMessage(command, arg0, arg1, data))
    }

    private fun read(): Message {
        val header = ByteArray(HEADER_SIZE)
        transport.readFully(header)
        val command = littleEndianInt(header, 0)
        val arg0 = littleEndianInt(header, 4)
        val arg1 = littleEndianInt(header, 8)
        val length = littleEndianInt(header, 12)
        // 16: checksum, not checked (newer devices send 0)
        val magic = littleEndianInt(header, 20)
        if (magic != command.inv() || length < 0 || length > MAX_MESSAGE) {
            throw AdbException(AdbError.PROTOCOL, "bad message header")
        }
        val data = ByteArray(length)
        transport.readFully(data)
        return Message(command, arg0, arg1, data)
    }

    companion object {
        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val STLS = 0x534c5453
        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3
        const val VERSION = 0x01000001
        const val DEFAULT_PORT = 5555
        private const val MAX_DATA_V1 = 4 * 1024
        private const val OUR_MAX_DATA = 256 * 1024
        private const val MAX_MESSAGE = 1024 * 1024
        private const val HEADER_SIZE = 24
        private const val SYNC_DATA_MAX = 64 * 1024
        /** 0100644 in octal: a regular file, rw-r--r--. */
        const val REGULAR_FILE_0644 = 33188
        private val EMPTY = ByteArray(0)
        private const val SYNC_SEND = "SEND"
        private const val SYNC_DATA = "DATA"
        private const val SYNC_DONE = "DONE"
        private const val SYNC_QUIT = "QUIT"
        const val HANDSHAKE_TIMEOUT_MILLIS = 10_000
        const val TRANSFER_TIMEOUT_MILLIS = 60_000

        /**
         * Authenticates over a connected [transport]. A TV that does not know
         * this phone's key shows "Allow USB debugging?"; [onApprovalNeeded] is
         * called then and the call waits up to [approvalTimeoutMillis] for the
         * user's answer. The transport is closed when this fails.
         */
        fun handshake(
            transport: AdbTransport,
            key: AdbIdentity,
            keyName: String,
            approvalTimeoutMillis: Int = 90_000,
            onApprovalNeeded: () -> Unit = {},
        ): AdbClient {
            val client = AdbClient(transport)
            try {
                transport.setReadTimeout(HANDSHAKE_TIMEOUT_MILLIS)
                client.write(CNXN, VERSION, OUR_MAX_DATA, "host::\u0000".encodeToByteArray())
                var signed = false
                var keySent = false
                while (true) {
                    val message = try {
                        client.read()
                    } catch (error: AdbException) {
                        // A TV that was asked to trust the key and drops the connection said no.
                        throw if (keySent && error.error == AdbError.CLOSED) AdbException(AdbError.REJECTED, error.detail) else error
                    }
                    when (message.command) {
                        CNXN -> {
                            client.maxData = message.arg1.coerceIn(MAX_DATA_V1, OUR_MAX_DATA)
                            transport.setReadTimeout(TRANSFER_TIMEOUT_MILLIS)
                            return client
                        }
                        AUTH -> if (message.arg0 == AUTH_TOKEN) {
                            when {
                                !signed -> {
                                    client.write(AUTH, AUTH_SIGNATURE, 0, key.sign(message.data))
                                    signed = true
                                }
                                !keySent -> {
                                    client.write(AUTH, AUTH_RSAPUBLICKEY, 0, key.publicKeyPayload(keyName))
                                    keySent = true
                                    transport.setReadTimeout(approvalTimeoutMillis)
                                    onApprovalNeeded()
                                }
                                else -> throw AdbException(AdbError.REJECTED, "the TV did not accept the key")
                            }
                        }
                        STLS -> throw AdbException(AdbError.TLS_REQUIRED, "the TV asks for wireless debugging pairing")
                    }
                }
            } catch (error: AdbTimeoutException) {
                client.close()
                throw AdbException(AdbError.APPROVAL_TIMEOUT, "no answer from the TV")
            } catch (error: AdbException) {
                client.close()
                throw error
            } catch (error: AdbIoException) {
                client.close()
                throw AdbException(AdbError.CLOSED, error.message.orEmpty())
            }
        }

        fun encodeMessage(command: Int, arg0: Int, arg1: Int, data: ByteArray): ByteArray {
            var checksum = 0
            for (byte in data) checksum += byte.toInt() and 0xff
            val out = ByteArray(HEADER_SIZE + data.size)
            putLittleEndianInt(out, 0, command)
            putLittleEndianInt(out, 4, arg0)
            putLittleEndianInt(out, 8, arg1)
            putLittleEndianInt(out, 12, data.size)
            putLittleEndianInt(out, 16, checksum)
            putLittleEndianInt(out, 20, command.inv())
            data.copyInto(out, HEADER_SIZE)
            return out
        }

        fun syncHeader(id: String, value: Int): ByteArray {
            val out = ByteArray(8)
            id.encodeToByteArray().copyInto(out, 0, 0, 4)
            putLittleEndianInt(out, 4, value)
            return out
        }

        private fun littleEndianInt(bytes: ByteArray, at: Int): Int =
            (bytes[at].toInt() and 0xff) or
                ((bytes[at + 1].toInt() and 0xff) shl 8) or
                ((bytes[at + 2].toInt() and 0xff) shl 16) or
                ((bytes[at + 3].toInt() and 0xff) shl 24)

        private fun putLittleEndianInt(bytes: ByteArray, at: Int, value: Int) {
            bytes[at] = value.toByte()
            bytes[at + 1] = (value ushr 8).toByte()
            bytes[at + 2] = (value ushr 16).toByte()
            bytes[at + 3] = (value ushr 24).toByte()
        }

        /** Like Java's US-ASCII decoding: bytes over 127 become U+FFFD. */
        private fun ascii(bytes: ByteArray, from: Int, count: Int): String = buildString {
            for (index in from until from + count) {
                val value = bytes[index].toInt() and 0xff
                append(if (value < 128) value.toChar() else '�')
            }
        }
    }
}

/**
 * The connection to the TV. [readFully] fills the whole buffer; at the end of
 * the stream it throws [AdbException] ([AdbError.CLOSED], "the TV closed the
 * connection"), when the read timeout passes [AdbTimeoutException], and other
 * failures [AdbIoException] (Android: the socket's IOException).
 */
interface AdbTransport : AutoCloseable {
    fun readFully(buffer: ByteArray)
    fun write(bytes: ByteArray)
    fun setReadTimeout(millis: Int)
}

/** This phone's ADB key: [sign] signs the device's token, [publicKeyPayload] is what AUTH(RSAPUBLICKEY) carries. */
interface AdbIdentity {
    fun sign(token: ByteArray): ByteArray
    fun publicKeyPayload(name: String): ByteArray
}

enum class AdbError { UNREACHABLE, REJECTED, APPROVAL_TIMEOUT, TLS_REQUIRED, CLOSED, PROTOCOL, PUSH_FAILED }

class AdbException(val error: AdbError, val detail: String) : AdbIoException("$error: $detail")

/** A failed read or write (Android: java.io.IOException, which this is there). */
expect open class AdbIoException(message: String?) : Exception

/** The read timeout passed (Android: java.net.SocketTimeoutException, which this is there). */
expect class AdbTimeoutException(message: String?) : AdbIoException

/**
 * The public key in the layout adbd reads (android_pubkey) and the AUTH
 * payload, for a platform whose key library gives only the modulus and
 * exponent (iOS). Android computes the same bytes with BigInteger (AdbKey).
 */
object AdbPublicKey {
    /**
     * Modulus size in words, n0inv = -1/n mod 2^32, the modulus and R^2 mod n
     * (R = 2^bits), both little-endian, then the exponent. [modulus] is
     * big-endian, leading zeros allowed.
     */
    fun androidLayout(modulus: ByteArray, exponent: Int): ByteArray {
        var start = 0
        while (start < modulus.size - 1 && modulus[start] == 0.toByte()) start++
        val n = modulus.copyOfRange(start, modulus.size)
        val size = n.size
        require(size % 4 == 0 && (n.last().toInt() and 1) == 1) { "unusual RSA modulus" }
        val words = size / 4
        // Little-endian 32-bit limbs.
        val limbs = LongArray(words) { word ->
            var value = 0L
            for (byte in 0 until 4) value = value or ((n[size - 1 - word * 4 - byte].toLong() and 0xff) shl (8 * byte))
            value
        }
        // Newton's iteration for 1/n0 mod 2^32 (n0 odd): each step doubles the correct bits.
        val n0 = limbs[0].toUInt()
        var inverse = n0
        repeat(5) { inverse *= 2u - n0 * inverse }
        val n0inv = (0u - inverse).toInt()
        // R^2 mod n by doubling 1 (2 * bits times), subtracting n whenever it is reached.
        val r = LongArray(words).also { it[0] = 1 }
        repeat(size * 8 * 2) {
            var carry = 0L
            for (index in 0 until words) {
                val value = (r[index] shl 1) or carry
                r[index] = value and 0xffffffffL
                carry = value ushr 32
            }
            if (carry != 0L || !less(r, limbs)) subtract(r, limbs)
        }
        val out = ByteArray(4 + 4 + size + size + 4)
        putInt(out, 0, words)
        putInt(out, 4, n0inv)
        for (index in 0 until size) out[8 + index] = n[size - 1 - index]
        for (word in 0 until words) putInt(out, 8 + size + word * 4, r[word].toInt())
        putInt(out, 8 + size + size, exponent)
        return out
    }

    /** "<base64 of [androidLayout]> <name>\0", as AUTH(RSAPUBLICKEY) carries it. */
    @OptIn(ExperimentalEncodingApi::class)
    fun payload(modulus: ByteArray, exponent: Int, name: String): ByteArray =
        (Base64.Default.encode(androidLayout(modulus, exponent)) + " " + name.replace(' ', '_') + "\u0000").encodeToByteArray()

    /** Modulus and exponent of a PKCS#1 RSAPublicKey (DER: SEQUENCE { INTEGER n, INTEGER e }). */
    fun fromPkcs1(der: ByteArray): Pair<ByteArray, Int> {
        val body = DerReader(der).element(0x30)
        val reader = DerReader(body)
        val modulus = reader.element(0x02)
        val exponentBytes = reader.element(0x02)
        require(exponentBytes.size in 1..4) { "unusual RSA exponent" }
        var exponent = 0
        for (byte in exponentBytes) exponent = (exponent shl 8) or (byte.toInt() and 0xff)
        return modulus to exponent
    }

    private class DerReader(private val der: ByteArray) {
        private var position = 0

        /** The content of the next element, which must have [tag]. */
        fun element(tag: Int): ByteArray {
            require(position + 2 <= der.size && der[position].toInt() and 0xff == tag) { "not an RSA public key" }
            position++
            var length = der[position++].toInt() and 0xff
            if (length >= 0x80) {
                val count = length and 0x7f
                require(count in 1..3 && position + count <= der.size) { "not an RSA public key" }
                length = 0
                repeat(count) { length = (length shl 8) or (der[position++].toInt() and 0xff) }
            }
            require(position + length <= der.size) { "not an RSA public key" }
            return der.copyOfRange(position, position + length).also { position += length }
        }
    }

    private fun less(a: LongArray, b: LongArray): Boolean {
        for (index in a.indices.reversed()) if (a[index] != b[index]) return a[index] < b[index]
        return false
    }

    private fun subtract(a: LongArray, b: LongArray) {
        var borrow = 0L
        for (index in a.indices) {
            val value = a[index] - b[index] - borrow
            borrow = if (value < 0) 1 else 0
            a[index] = value and 0xffffffffL
        }
    }

    private fun putInt(bytes: ByteArray, at: Int, value: Int) {
        bytes[at] = value.toByte()
        bytes[at + 1] = (value ushr 8).toByte()
        bytes[at + 2] = (value ushr 16).toByte()
        bytes[at + 3] = (value ushr 24).toByte()
    }
}

/** A growing byte buffer (java.io.ByteArrayOutputStream's part the client uses). */
internal class ByteSink {
    private var bytes = ByteArray(256)
    var size = 0
        private set

    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size) {
        if (size + length > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + length))
        data.copyInto(bytes, size, offset, offset + length)
        size += length
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)

    fun reset() {
        size = 0
    }
}
