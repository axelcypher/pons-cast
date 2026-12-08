package de.axelcypher.pons.protocol

import kotlinx.serialization.Serializable

/** Antwort auf `GET /v1/info`, ohne Anmeldung lesbar. */
@Serializable
public data class Info(
    val protocol: Int,
    val receiverId: String,
    val name: String,
    val appVersion: String,
    val pairingOpen: Boolean,
)

/** `POST /v1/pair/start`: Der Sender meldet sich mit seinem kurzlebigen öffentlichen Schlüssel. */
@Serializable
public data class PairStart(
    val senderId: String,
    val senderName: String,
    val publicKey: String,
)

/** Antwort auf [PairStart] mit dem kurzlebigen öffentlichen Schlüssel des Empfängers. */
@Serializable
public data class PairStarted(
    val pairingId: String,
    val receiverId: String,
    val receiverName: String,
    val publicKey: String,
)

/** `POST /v1/pair/confirm`: Beweis des Senders, dass er die PIN kennt. */
@Serializable
public data class PairConfirm(
    val pairingId: String,
    val proof: String,
)

/** Antwort auf [PairConfirm]: Beweis des Empfängers, dass er dieselbe PIN kennt. */
@Serializable
public data class PairConfirmed(
    val proof: String,
)

/** Fehlerkörper aller unverschlüsselten Antworten mit HTTP-Status außer 200. */
@Serializable
public data class ErrorBody(
    val error: ErrorCode,
    val message: String,
)

/**
 * Verschlüsselte Nachricht für `POST /v1/command` und ihre Antwort (AES-256-GCM).
 * [sender] ist immer der Sender der Sitzung, [nonce] der IV (12 Bytes, Base64url), [data] der Geheimtext.
 */
@Serializable
public data class Envelope(
    val sender: String,
    val time: Long,
    val nonce: String,
    val data: String,
)
