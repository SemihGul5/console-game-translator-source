package com.abrebostudio.consolegametranslator

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import kotlin.math.min

/**
 * A small ADB client for the TV's network debugging port (5555): connect with
 * this phone's RSA key, run shell commands and push a file. Written from the
 * public ADB protocol description (AOSP packages/modules/adb, protocol.txt and
 * SYNC.TXT); no third-party code. Not thread-safe: one caller, one stream at a
 * time.
 */
internal class AdbClient private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    private val output: OutputStream,
) : Closeable {
    /** Largest payload of one message, agreed with the device. */
    var maxData: Int = MAX_DATA_V1
        private set
    private var nextLocalId = 1

    internal class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    /** Runs `shell:<command>` and returns everything it printed. */
    fun shell(command: String): String {
        val stream = open("shell:$command")
        val out = ByteArrayOutputStream()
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
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Pushes [file] to [remotePath] on the device with the sync service.
     * [progress] gets the bytes sent so far.
     */
    fun push(file: File, remotePath: String, mode: Int = REGULAR_FILE_0644, progress: (Long) -> Unit = {}) {
        val stream = open("sync:")
        val writer = StreamWriter(stream)
        val spec = "$remotePath,$mode".toByteArray(Charsets.UTF_8)
        writer.write(syncHeader(SYNC_SEND, spec.size))
        writer.write(spec)
        val buffer = ByteArray(SYNC_DATA_MAX)
        var sent = 0L
        file.inputStream().use { source ->
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                writer.write(syncHeader(SYNC_DATA, count))
                writer.write(buffer, 0, count)
                sent += count
                progress(sent)
            }
        }
        writer.write(syncHeader(SYNC_DONE, (file.lastModified() / 1000).toInt()))
        writer.flush()
        val reply = readSync(stream, 8)
        val id = String(reply, 0, 4, Charsets.US_ASCII)
        val length = ByteBuffer.wrap(reply, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (id != "OKAY") {
            val reason = if (id == "FAIL" && length in 1..4096) String(readSync(stream, length), Charsets.UTF_8) else id
            closeStream(stream)
            throw AdbException(AdbError.PUSH_FAILED, reason)
        }
        writer.write(syncHeader(SYNC_QUIT, 0))
        writer.flush()
        closeStream(stream)
    }

    override fun close() {
        try { socket.close() } catch (_: IOException) {}
    }

    // --- streams -------------------------------------------------------------

    private class Stream(val local: Int) {
        var remote = 0
        var closed = false
        /** Data the device wrote while we were waiting for something else. */
        val pending = ByteArrayOutputStream()
    }

    private fun open(destination: String): Stream {
        val stream = Stream(nextLocalId++)
        write(OPEN, stream.local, 0, (destination + "\u0000").toByteArray(Charsets.UTF_8))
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
        while (stream.pending.size() < count) {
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
                System.arraycopy(bytes, position, buffer, size, count)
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
        output.write(encodeMessage(command, arg0, arg1, data))
        output.flush()
    }

    private fun read(): Message {
        val header = ByteArray(HEADER_SIZE)
        try {
            input.readFully(header)
        } catch (error: EOFException) {
            throw AdbException(AdbError.CLOSED, "the TV closed the connection")
        }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val length = buffer.int
        buffer.int // checksum: not checked (newer devices send 0)
        val magic = buffer.int
        if (magic != command.inv() || length < 0 || length > MAX_MESSAGE) {
            throw AdbException(AdbError.PROTOCOL, "bad message header")
        }
        val data = ByteArray(length)
        try {
            input.readFully(data)
        } catch (error: EOFException) {
            throw AdbException(AdbError.CLOSED, "the TV closed the connection")
        }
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

        /**
         * Connects and authenticates. A TV that does not know this phone's key
         * shows "Allow USB debugging?"; [onApprovalNeeded] is called then and
         * the call waits up to [approvalTimeoutMillis] for the user's answer.
         */
        fun connect(
            host: String,
            port: Int,
            key: AdbKey,
            keyName: String,
            connectTimeoutMillis: Int = 5_000,
            approvalTimeoutMillis: Int = 90_000,
            onApprovalNeeded: () -> Unit = {},
        ): AdbClient {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(host, port), connectTimeoutMillis)
            } catch (error: IOException) {
                try { socket.close() } catch (_: IOException) {}
                throw AdbException(AdbError.UNREACHABLE, "$host:$port ${error.message.orEmpty()}")
            }
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MILLIS
            val client = AdbClient(
                socket,
                DataInputStream(BufferedInputStream(socket.getInputStream())),
                BufferedOutputStream(socket.getOutputStream()),
            )
            try {
                client.write(CNXN, VERSION, OUR_MAX_DATA, "host::\u0000".toByteArray(Charsets.UTF_8))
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
                            socket.soTimeout = TRANSFER_TIMEOUT_MILLIS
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
                                    socket.soTimeout = approvalTimeoutMillis
                                    onApprovalNeeded()
                                }
                                else -> throw AdbException(AdbError.REJECTED, "the TV did not accept the key")
                            }
                        }
                        STLS -> throw AdbException(AdbError.TLS_REQUIRED, "the TV asks for wireless debugging pairing")
                    }
                }
            } catch (error: SocketTimeoutException) {
                client.close()
                throw AdbException(AdbError.APPROVAL_TIMEOUT, "no answer from the TV")
            } catch (error: AdbException) {
                client.close()
                throw error
            } catch (error: IOException) {
                client.close()
                throw AdbException(AdbError.CLOSED, error.message.orEmpty())
            }
        }

        internal fun encodeMessage(command: Int, arg0: Int, arg1: Int, data: ByteArray): ByteArray {
            var checksum = 0
            for (byte in data) checksum += byte.toInt() and 0xff
            return ByteBuffer.allocate(HEADER_SIZE + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command).putInt(arg0).putInt(arg1).putInt(data.size)
                .putInt(checksum).putInt(command.inv()).put(data).array()
        }

        internal fun syncHeader(id: String, value: Int): ByteArray =
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(id.toByteArray(Charsets.US_ASCII)).putInt(value).array()

        private const val HANDSHAKE_TIMEOUT_MILLIS = 10_000
        private const val TRANSFER_TIMEOUT_MILLIS = 60_000
    }
}

internal enum class AdbError { UNREACHABLE, REJECTED, APPROVAL_TIMEOUT, TLS_REQUIRED, CLOSED, PROTOCOL, PUSH_FAILED }

internal class AdbException(val error: AdbError, val detail: String) : IOException("$error: $detail")

/**
 * This phone's ADB key (RSA 2048), kept in the app's private files so the TV
 * asks to trust it only once. [base64] turns bytes into Base64 without line
 * breaks (android.util.Base64 in the app, java.util in tests).
 */
internal class AdbKey(private val key: RSAPrivateCrtKey, private val base64: (ByteArray) -> String) {
    val modulus: BigInteger get() = key.modulus
    val publicExponent: BigInteger get() = key.publicExponent

    /**
     * adbd checks the token as an RSA PKCS#1 v1.5 signature of a SHA-1 digest,
     * with the 20-byte token standing in for the digest.
     */
    fun sign(token: ByteArray): ByteArray {
        val size = (key.modulus.bitLength() + 7) / 8
        val digestInfo = SHA1_DIGEST_INFO + token
        val block = ByteArray(size)
        block[0] = 0
        block[1] = 1
        val padEnd = size - digestInfo.size - 1
        for (index in 2 until padEnd) block[index] = 0xff.toByte()
        block[padEnd] = 0
        System.arraycopy(digestInfo, 0, block, padEnd + 1, digestInfo.size)
        val signature = BigInteger(1, block).modPow(key.privateExponent, key.modulus).toByteArray()
        return toFixedSize(signature, size)
    }

    /** "<base64 of the Android public key struct> <name>\0", as AUTH(RSAPUBLICKEY) carries it. */
    fun publicKeyPayload(name: String): ByteArray =
        (base64(androidPublicKey()) + " " + name.replace(' ', '_') + "\u0000").toByteArray(Charsets.UTF_8)

    /**
     * The key in the layout adbd reads (android_pubkey): modulus size in
     * words, n0inv = -1/n mod 2^32, the modulus and R^2 mod n (R = 2^bits),
     * both little-endian, then the exponent.
     */
    fun androidPublicKey(): ByteArray {
        val n = key.modulus
        val size = (n.bitLength() + 7) / 8
        val words = size / 4
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(size * 8 * 2).mod(n)
        return ByteBuffer.allocate(4 + 4 + size + size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(words)
            .putInt(n0inv)
            .put(toFixedSize(n.toByteArray(), size).reversedArray())
            .put(toFixedSize(rr.toByteArray(), size).reversedArray())
            .putInt(key.publicExponent.toInt())
            .array()
    }

    companion object {
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )
        private const val FILE_NAME = "tv_adb_key.pk8"

        /** Big-endian [value] cut or left-padded with zeros to [size] bytes. */
        internal fun toFixedSize(value: ByteArray, size: Int): ByteArray = when {
            value.size == size -> value
            value.size > size -> value.copyOfRange(value.size - size, value.size)
            else -> ByteArray(size - value.size) + value
        }

        fun generate(base64: (ByteArray) -> String): AdbKey {
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
            return AdbKey(generator.generateKeyPair().private as RSAPrivateCrtKey, base64)
        }

        /** The key saved in [directory], made on first use. */
        fun loadOrCreate(directory: File, base64: (ByteArray) -> String): AdbKey {
            val file = File(directory, FILE_NAME)
            if (file.isFile) {
                try {
                    val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(file.readBytes()))
                    if (key is RSAPrivateCrtKey) return AdbKey(key, base64)
                } catch (_: Exception) {
                    // A damaged key is replaced; the TV asks to trust the new one once.
                }
            }
            val created = generate(base64)
            val temporary = File(directory, "$FILE_NAME.tmp")
            temporary.writeBytes(created.key.encoded)
            if (!temporary.renameTo(file)) {
                file.writeBytes(created.key.encoded)
                temporary.delete()
            }
            return created
        }
    }
}
