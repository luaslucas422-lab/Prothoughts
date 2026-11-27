package com.prothoughts.app.adb

import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * The RSA key Pro Thoughts uses to authenticate with the headset's own adbd.
 * Generated once and kept in app storage, so "Always allow" in the headset
 * prompt only has to be ticked one time.
 */
class AdbKeys(private val dir: File) {

    private val pair: KeyPair by lazy { load() ?: generate() }

    private fun load(): KeyPair? = try {
        val priv = File(dir, PRIVATE_FILE)
        val pub = File(dir, PUBLIC_FILE)
        if (!priv.exists() || !pub.exists()) {
            null
        } else {
            val kf = KeyFactory.getInstance("RSA")
            KeyPair(
                kf.generatePublic(X509EncodedKeySpec(pub.readBytes())),
                kf.generatePrivate(PKCS8EncodedKeySpec(priv.readBytes())),
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun generate(): KeyPair {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(RSAKeyGenParameterSpec(KEY_BITS, RSAKeyGenParameterSpec.F4))
        val kp = gen.generateKeyPair()
        dir.mkdirs()
        File(dir, PRIVATE_FILE).writeBytes(kp.private.encoded)
        File(dir, PUBLIC_FILE).writeBytes(kp.public.encoded)
        return kp
    }

    /** adbd verifies the 20 byte token as if it were a SHA-1 digest (PKCS#1 v1.5). */
    fun sign(token: ByteArray): ByteArray {
        val s = Signature.getInstance("NONEwithRSA")
        s.initSign(pair.private)
        s.update(SHA1_DIGEST_INFO)
        s.update(token)
        return s.sign()
    }

    fun publicKeyPayload(): ByteArray {
        val encoded = Base64.encodeToString(adbPublicKey(), Base64.NO_WRAP)
        return "$encoded pro-thoughts@quest\u0000".toByteArray(Charsets.UTF_8)
    }

    /** Matches the fingerprint the headset shows in its "Allow debugging?" prompt. */
    fun fingerprint(): String {
        val md5 = MessageDigest.getInstance("MD5").digest(adbPublicKey())
        return md5.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
    }

    /** Android's mincrypt RSAPublicKey layout, little endian. */
    private fun adbPublicKey(): ByteArray {
        val key = pair.public as RSAPublicKey
        val n = key.modulus
        val words = KEY_BITS / 32
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = n.mod(r32).modInverse(r32).negate().mod(r32)
        val rr = BigInteger.ONE.shiftLeft(KEY_BITS * 2).mod(n)

        val buf = ByteBuffer.allocate(4 + 4 + words * 4 + words * 4 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(words)
        buf.putInt(n0inv.toInt())
        for (i in 0 until words) buf.putInt(n.shiftRight(32 * i).mod(r32).toInt())
        for (i in 0 until words) buf.putInt(rr.shiftRight(32 * i).mod(r32).toInt())
        buf.putInt(key.publicExponent.toInt())
        return buf.array()
    }

    private companion object {
        const val KEY_BITS = 2048
        const val PRIVATE_FILE = "adbkey"
        const val PUBLIC_FILE = "adbkey.pub.der"
        val SHA1_DIGEST_INFO: ByteArray = intArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        ).map { it.toByte() }.toByteArray()
    }
}
