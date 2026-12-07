package com.abrebostudio.consolegametranslator

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.util.Base64
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * iOS builds the key adbd reads with [AdbPublicKey] (no BigInteger there); it must give the same bytes as Android's
 * AdbKey.androidPublicKey, whose BigInteger code is copied here as the reference.
 */
class AdbPublicKeyJvmTest {
    @Test fun layoutMatchesBigIntegerForRandomKeys() {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        repeat(20) {
            val key = generator.generateKeyPair().public as RSAPublicKey
            val expected = reference(key.modulus, key.publicExponent)
            assertContentEquals(expected, AdbPublicKey.androidLayout(key.modulus.toByteArray(), key.publicExponent.toInt()))
            val (modulus, exponent) = AdbPublicKey.fromPkcs1(pkcs1(key))
            assertContentEquals(expected, AdbPublicKey.androidLayout(modulus, exponent))
            assertEquals(
                Base64.getEncoder().encodeToString(expected) + " OyunCevirmeni@iPad\u0000",
                AdbPublicKey.payload(modulus, exponent, "OyunCevirmeni@iPad").decodeToString(),
            )
        }
    }

    @Test fun layoutMatchesBigIntegerForSmallOddModuli() {
        val random = Random(5)
        repeat(2_000) {
            val size = 4 * (1 + random.nextInt(8))
            val bytes = random.nextBytes(size).also {
                it[0] = (it[0].toInt() or 0x80).toByte()
                it[size - 1] = (it[size - 1].toInt() or 1).toByte()
            }
            val n = BigInteger(1, bytes)
            assertContentEquals(reference(n, BigInteger.valueOf(3)), AdbPublicKey.androidLayout(bytes, 3))
        }
    }

    /** Android's AdbKey.androidPublicKey. */
    private fun reference(n: BigInteger, exponent: BigInteger): ByteArray {
        val size = (n.bitLength() + 7) / 8
        val words = size / 4
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(size * 8 * 2).mod(n)
        return ByteBuffer.allocate(4 + 4 + size + size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(words)
            .putInt(n0inv)
            .put(fixed(n.toByteArray(), size).reversedArray())
            .put(fixed(rr.toByteArray(), size).reversedArray())
            .putInt(exponent.toInt())
            .array()
    }

    private fun fixed(value: ByteArray, size: Int): ByteArray = when {
        value.size == size -> value
        value.size > size -> value.copyOfRange(value.size - size, value.size)
        else -> ByteArray(size - value.size) + value
    }

    /** RSAPublicKey DER, as iOS's SecKeyCopyExternalRepresentation gives it. */
    private fun pkcs1(key: RSAPublicKey): ByteArray =
        der(0x30, der(0x02, key.modulus.toByteArray()) + der(0x02, key.publicExponent.toByteArray()))

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val length = content.size
        val header = when {
            length < 0x80 -> byteArrayOf(length.toByte())
            length < 0x100 -> byteArrayOf(0x81.toByte(), length.toByte())
            else -> byteArrayOf(0x82.toByte(), (length shr 8).toByte(), length.toByte())
        }
        return byteArrayOf(tag.toByte()) + header + content
    }
}
