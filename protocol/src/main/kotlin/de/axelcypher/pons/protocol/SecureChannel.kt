package de.axelcypher.pons.protocol

import java.security.SecureRandom

/** Richtung einer verschlüsselten Nachricht; verhindert, dass eine Anfrage als Antwort durchgeht. */
internal enum class Direction(val label: String) { REQUEST("request"), REPLY("reply") }

/**
 * Verschlüsselt und prüft [Envelope]s mit dem Kopplungsschlüssel (AES-256-GCM, zufälliger IV je
 * Nachricht). Pfad, Sender, Zeit, IV und Richtung sind als AAD gebunden; eine Antwort zusätzlich an
 * den IV ihrer Anfrage.
 */
internal class SecureChannel(private val key: ByteArray, private val random: SecureRandom) {
    init {
        require(key.size == Crypto.KEY_BYTES) { "Kopplungsschlüssel muss 32 Bytes haben" }
    }

    fun seal(
        senderId: String,
        path: String,
        time: Long,
        plaintext: ByteArray,
        direction: Direction,
        requestNonce: String? = null,
    ): Envelope {
        val iv = ByteArray(Crypto.IV_BYTES).also(random::nextBytes)
        val nonce = B64.encode(iv)
        val ciphertext = Crypto.seal(key, iv, aad(direction, path, senderId, time, nonce, requestNonce), plaintext)
        return Envelope(sender = senderId, time = time, nonce = nonce, data = B64.encode(ciphertext))
    }

    fun open(envelope: Envelope, path: String, direction: Direction, requestNonce: String? = null): ByteArray {
        val iv = B64.decode(envelope.nonce)
        if (iv.size != Crypto.IV_BYTES) fail(ErrorCode.UNAUTHORIZED, "Nachricht nicht authentisch")
        val aad = aad(direction, path, envelope.sender, envelope.time, envelope.nonce, requestNonce)
        return Crypto.open(key, iv, aad, B64.decode(envelope.data))
            ?: fail(ErrorCode.UNAUTHORIZED, "Nachricht nicht authentisch")
    }

    private fun aad(
        direction: Direction,
        path: String,
        senderId: String,
        time: Long,
        nonce: String,
        requestNonce: String?,
    ): ByteArray =
        listOf("pons-cast/v1", direction.label, path, senderId, time.toString(), nonce, requestNonce.orEmpty())
            .joinToString("\n")
            .toByteArray(Charsets.UTF_8)
}
