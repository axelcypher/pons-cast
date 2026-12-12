package de.axelcypher.pons.protocol

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CryptoTest {
    private val random = SecureRandom()

    private fun hex(text: String): ByteArray = BigInteger("01$text", 16).toByteArray().copyOfRange(1, text.length / 2 + 1)

    @Test
    fun `HKDF entspricht RFC 5869 Testfall 1`() {
        val okm = Crypto.hkdf(
            ikm = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),
            salt = hex("000102030405060708090a0b0c"),
            info = hex("f0f1f2f3f4f5f6f7f8f9"),
            length = 42,
        )
        assertArrayEquals(
            hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            okm,
        )
    }

    @Test
    fun `AES-GCM erkennt veränderten Geheimtext, falsche AAD und falschen Schlüssel`() {
        val key = ByteArray(32).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val sealed = Crypto.seal(key, iv, "aad".toByteArray(), "geheim".toByteArray())
        assertEquals("geheim", Crypto.open(key, iv, "aad".toByteArray(), sealed)?.toString(Charsets.UTF_8))
        assertNull(Crypto.open(key, iv, "andere".toByteArray(), sealed))
        assertNull(Crypto.open(ByteArray(32), iv, "aad".toByteArray(), sealed))
        sealed[0] = (sealed[0].toInt() xor 1).toByte()
        assertNull(Crypto.open(key, iv, "aad".toByteArray(), sealed))
    }

    @Test
    fun `ECDH ergibt auf beiden Seiten dasselbe Geheimnis`() {
        val a = Crypto.generateKeyPair(random)
        val b = Crypto.generateKeyPair(random)
        val bPublic = Crypto.decodePublicKey(Crypto.encodePublicKey(b.public))
        val aPublic = Crypto.decodePublicKey(Crypto.encodePublicKey(a.public))
        assertArrayEquals(Crypto.sharedSecret(a.private, bPublic), Crypto.sharedSecret(b.private, aPublic))
    }

    @Test
    fun `Schlüssel anderer Kurven und Unsinn werden abgelehnt`() {
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        assertCode(ErrorCode.BAD_REQUEST) { Crypto.decodePublicKey(Crypto.encodePublicKey(p384.public)) }
        assertCode(ErrorCode.BAD_REQUEST) { Crypto.decodePublicKey("AAAA") }
        assertCode(ErrorCode.BAD_REQUEST) { Crypto.decodePublicKey("kein base64!") }
    }

    @Test
    fun `Punkt außerhalb der Kurve wird abgelehnt`() {
        val encoded = Crypto.generateKeyPair(random).public.encoded
        // Das letzte Byte gehört zur y-Koordinate; verändert liegt der Punkt nicht mehr auf P-256.
        encoded[encoded.size - 1] = (encoded[encoded.size - 1].toInt() xor 1).toByte()
        assertCode(ErrorCode.BAD_REQUEST) { Crypto.decodePublicKey(B64.encode(encoded)) }
    }

    @Test
    fun `PIN hat sechs Ziffern`() {
        repeat(200) { assert(Pin.isWellFormed(Pin.generate(random))) }
        assert(!Pin.isWellFormed("12345"))
        assert(!Pin.isWellFormed("12a456"))
    }
}
