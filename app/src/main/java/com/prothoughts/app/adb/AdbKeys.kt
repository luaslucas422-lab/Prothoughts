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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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

    val privateKey: PrivateKey get() = pair.private

    /**
     * Self-signed certificate around the same RSA key. Wireless debugging uses
     * TLS and identifies the client by this certificate's public key.
     */
    fun certificate(): X509Certificate {
        val file = File(dir, CERT_FILE)
        val der = if (file.exists()) file.readBytes() else buildCertificate().also {
            dir.mkdirs()
            file.writeBytes(it)
        }
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    private fun buildCertificate(): ByteArray {
        val algId = seq(oid(SHA256_RSA), byteArrayOf(0x05, 0x00))
        val name = seq(set(seq(oid(COMMON_NAME), der(0x0C, "Pro Thoughts".toByteArray()))))
        val now = System.currentTimeMillis()
        val validity = seq(utcTime(Date(now - 86_400_000L)), utcTime(Date(now + 20L * 365 * 86_400_000L)))
        val tbs = seq(
            der(0xA0, der(0x02, byteArrayOf(2))),
            der(0x02, BigInteger.valueOf(now).toByteArray()),
            algId,
            name,
            validity,
            name,
            pair.public.encoded,
        )
        val s = Signature.getInstance("SHA256withRSA")
        s.initSign(pair.private)
        s.update(tbs)
        return seq(tbs, algId, der(0x03, byteArrayOf(0) + s.sign()))
    }

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = content.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
            else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xFF); out.write(n and 0xFF) }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun seq(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray) = der(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun oid(bytes: IntArray) = der(0x06, bytes.map { it.toByte() }.toByteArray())
    private fun utcTime(d: Date): ByteArray {
        val f = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return der(0x17, f.format(d).toByteArray(Charsets.US_ASCII))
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
        const val CERT_FILE = "adbkey.crt"
        val SHA256_RSA = intArrayOf(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B)
        val COMMON_NAME = intArrayOf(0x55, 0x04, 0x03)
        val SHA1_DIGEST_INFO: ByteArray = intArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        ).map { it.toByte() }.toByteArray()
    }
}
