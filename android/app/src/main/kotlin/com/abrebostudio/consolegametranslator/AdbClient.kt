package com.abrebostudio.consolegametranslator

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec

/*
 * The ADB protocol is in the shared module (shared/.../AdbClient.kt) since iOS stage 5a; here are Android's socket,
 * key and file parts. The bytes sent to the TV are the same as before the move.
 */

/**
 * Connects to the TV's network debugging port and authenticates (see
 * [AdbClient.handshake]): a TV that does not know this phone's key shows
 * "Allow USB debugging?"; [onApprovalNeeded] is called then.
 */
internal fun AdbClient.Companion.connect(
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
    return handshake(SocketAdbTransport(socket), key, keyName, approvalTimeoutMillis, onApprovalNeeded)
}

/** Pushes [file] to [remotePath] on the device; [progress] gets the bytes sent so far. */
internal fun AdbClient.push(
    file: File,
    remotePath: String,
    mode: Int = AdbClient.REGULAR_FILE_0644,
    progress: (Long) -> Unit = {},
) = file.inputStream().use { source ->
    push(remotePath, { (file.lastModified() / 1000).toInt() }, { source.read(it) }, mode, progress)
}

/** The TV connection over a java.net.Socket. */
private class SocketAdbTransport(private val socket: Socket) : AdbTransport {
    private val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
    private val output = BufferedOutputStream(socket.getOutputStream())

    override fun readFully(buffer: ByteArray) {
        try {
            input.readFully(buffer)
        } catch (error: EOFException) {
            throw AdbException(AdbError.CLOSED, "the TV closed the connection")
        }
    }

    override fun write(bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }

    override fun setReadTimeout(millis: Int) {
        socket.soTimeout = millis
    }

    override fun close() {
        try { socket.close() } catch (_: IOException) {}
    }
}

/**
 * This phone's ADB key (RSA 2048), kept in the app's private files so the TV
 * asks to trust it only once. [base64] turns bytes into Base64 without line
 * breaks (android.util.Base64 in the app, java.util in tests).
 */
internal class AdbKey(private val key: RSAPrivateCrtKey, private val base64: (ByteArray) -> String) : AdbIdentity {
    val modulus: BigInteger get() = key.modulus
    val publicExponent: BigInteger get() = key.publicExponent

    /**
     * adbd checks the token as an RSA PKCS#1 v1.5 signature of a SHA-1 digest,
     * with the 20-byte token standing in for the digest.
     */
    override fun sign(token: ByteArray): ByteArray {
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
    override fun publicKeyPayload(name: String): ByteArray =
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
