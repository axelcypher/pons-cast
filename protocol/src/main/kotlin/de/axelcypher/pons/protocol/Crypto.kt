package de.axelcypher.pons.protocol

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/** Base64url ohne Auffüllzeichen; kotlin.io statt java.util.Base64, das es erst ab API 26 gibt. */
internal object B64 {
    private val codec = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    fun encode(bytes: ByteArray): String = codec.encode(bytes)

    fun decode(text: String): ByteArray =
        try {
            codec.decode(text)
        } catch (_: IllegalArgumentException) {
            fail(ErrorCode.BAD_REQUEST, "Ungültiges Base64url")
        }
}

/**
 * Kryptografische Bausteine (docs/protocol.md, Abschnitt Sicherheit): ECDH auf P-256, HKDF-SHA256,
 * HMAC-SHA256 und AES-256-GCM. Alles aus der Plattform (JDK bzw. Android ab API 24), ohne Bibliothek.
 */
internal object Crypto {
    private const val CURVE = "secp256r1"
    private const val GCM_TAG_BITS = 128
    const val KEY_BYTES = 32
    const val IV_BYTES = 12

    // Parameter von P-256 (SEC 2, secp256r1) für die Prüfung fremder Schlüssel.
    private val P256_P = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    private val P256_A = BigInteger("ffffffff00000001000000000000000000000000fffffffffffffffffffffffc", 16)
    private val P256_B = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)
    private val P256_N = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)

    fun generateKeyPair(random: SecureRandom): KeyPair =
        KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec(CURVE), random)
            generateKeyPair()
        }

    fun encodePublicKey(key: PublicKey): String = B64.encode(key.encoded)

    /** Liest einen öffentlichen Schlüssel (X.509) und lässt nur gültige Punkte auf P-256 zu. */
    fun decodePublicKey(text: String): ECPublicKey {
        if (text.length > 200) fail(ErrorCode.BAD_REQUEST, "Öffentlicher Schlüssel zu lang")
        val key = try {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(B64.decode(text)))
        } catch (_: GeneralSecurityException) {
            fail(ErrorCode.BAD_REQUEST, "Ungültiger öffentlicher Schlüssel")
        }
        if (key !is ECPublicKey || !isP256Point(key)) fail(ErrorCode.BAD_REQUEST, "Schlüssel liegt nicht auf P-256")
        return key
    }

    private fun isP256Point(key: ECPublicKey): Boolean {
        val params = key.params
        val field = params.curve.field as? ECFieldFp ?: return false
        if (field.p != P256_P || params.curve.a != P256_A || params.curve.b != P256_B || params.order != P256_N) {
            return false
        }
        val x = key.w.affineX ?: return false
        val y = key.w.affineY ?: return false
        if (x.signum() < 0 || y.signum() < 0 || x >= P256_P || y >= P256_P) return false
        // y² = x³ + ax + b (mod p); P-256 hat Kofaktor 1, jeder Punkt auf der Kurve liegt in der Gruppe.
        // BigInteger.TWO gibt es auf Android erst ab API 33.
        val left = y.multiply(y).mod(P256_P)
        val right = x.modPow(BigInteger.valueOf(3), P256_P).add(P256_A.multiply(x)).add(P256_B).mod(P256_P)
        return left == right
    }

    fun sharedSecret(own: PrivateKey, peer: PublicKey): ByteArray =
        KeyAgreement.getInstance("ECDH").run {
            init(own)
            doPhase(peer, true)
            generateSecret()
        }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    /** HKDF-SHA256 nach RFC 5869. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..255 * 32) { "HKDF-Länge außerhalb des Bereichs" }
        val prk = hmac(salt.takeIf { it.isNotEmpty() } ?: ByteArray(32), ikm)
        val out = ByteArrayOutputStream(length)
        var block = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            block = hmac(prk, block + info + byteArrayOf(counter.toByte()))
            out.write(block)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }

    fun equalsConstantTime(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun seal(key: ByteArray, iv: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray =
        aesGcm(Cipher.ENCRYPT_MODE, key, iv, aad).doFinal(plaintext)

    /** Entschlüsselt und prüft; `null`, wenn Schlüssel, IV, AAD oder Geheimtext nicht passen. */
    fun open(key: ByteArray, iv: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray? =
        try {
            aesGcm(Cipher.DECRYPT_MODE, key, iv, aad).doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            null
        } catch (_: GeneralSecurityException) {
            null
        }

    private fun aesGcm(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray): Cipher {
        require(key.size == KEY_BYTES) { "AES-Schlüssel muss 32 Bytes haben" }
        require(iv.size == IV_BYTES) { "IV muss 12 Bytes haben" }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(aad)
        }
    }
}
