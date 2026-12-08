package de.axelcypher.pons.protocol

import java.security.SecureRandom

/** PIN der Kopplung: sechs Ziffern, angezeigt am Empfänger, eingegeben am Sender. */
public object Pin {
    public const val LENGTH: Int = 6

    public fun generate(random: SecureRandom): String = random.nextInt(1_000_000).toString().padStart(LENGTH, '0')

    public fun isWellFormed(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }
}

/** Zufällige Kennungen (16 Bytes, Base64url) für Sender, Empfänger und Kopplungen. */
public object Ids {
    public fun generate(random: SecureRandom): String = B64.encode(ByteArray(16).also(random::nextBytes))
}

/** Alles, was beide Seiten bei der Kopplung gesehen haben; geht in Schlüssel und Beweise ein. */
internal class PairingTranscript(
    private val pairingId: String,
    private val senderId: String,
    private val senderName: String,
    private val senderKey: String,
    private val receiverId: String,
    private val receiverName: String,
    private val receiverKey: String,
) {
    val hash: ByteArray by lazy {
        Crypto.sha256(
            listOf("pons-cast/v1/pair", pairingId, senderId, senderName, senderKey, receiverId, receiverName, receiverKey)
                .joinToString("\n")
                .toByteArray(Charsets.UTF_8),
        )
    }
}

/**
 * Schlüssel einer Kopplung: [channelKey] für AES-GCM aller späteren Befehle, [confirmKey] nur für
 * die beiden Beweise. Abgeleitet aus dem ECDH-Geheimnis, der PIN und dem Transkript.
 */
internal class PairingSecrets(val channelKey: ByteArray, val confirmKey: ByteArray) {
    companion object {
        fun derive(shared: ByteArray, pin: String, transcript: PairingTranscript): PairingSecrets {
            val salt = Crypto.sha256("pons-cast/v1/pin\n$pin".toByteArray(Charsets.UTF_8))
            val info = "pons-cast/v1/keys\n".toByteArray(Charsets.UTF_8) + transcript.hash
            val okm = Crypto.hkdf(shared, salt, info, 2 * Crypto.KEY_BYTES)
            return PairingSecrets(okm.copyOfRange(0, Crypto.KEY_BYTES), okm.copyOfRange(Crypto.KEY_BYTES, okm.size))
        }
    }

    fun senderProof(transcript: PairingTranscript): ByteArray = proof("sender", transcript)

    fun receiverProof(transcript: PairingTranscript): ByteArray = proof("receiver", transcript)

    private fun proof(role: String, transcript: PairingTranscript): ByteArray =
        Crypto.hmac(confirmKey, "pons-cast/v1/proof/$role\n".toByteArray(Charsets.UTF_8) + transcript.hash)
}
