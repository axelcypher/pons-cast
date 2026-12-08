package de.axelcypher.pons.protocol

import java.security.KeyPair
import java.security.SecureRandom
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

/** Wer der Sender ist; [id] bleibt über Neustarts gleich (von der App gespeichert). */
public class SenderIdentity(public val id: String, public val name: String) {
    init {
        Validation.requireId("senderId", id)
        Validation.requireName("senderName", name)
    }
}

/** Ein gekoppelter Empfänger mit dem Kanalschlüssel (32 Bytes); die App speichert ihn geschützt. */
public class PairedReceiver(public val id: String, public val name: String, public val key: ByteArray)

/** Begonnene Kopplung zwischen [SenderClient.startPairing] und [SenderClient.confirmPairing]. */
public class PendingPairing internal constructor(
    public val receiverId: String,
    public val receiverName: String,
    internal val pairingId: String,
    internal val keyPair: KeyPair,
    internal val senderKey: String,
    internal val receiverKey: String,
)

/**
 * Protokoll-Logik des Senders; [transport] spricht einen bestimmten Empfänger an. Blockiert, also
 * nicht im Main-Thread aufrufen. Protokollfehler kommen als [ProtocolException], Netzfehler des
 * [transport] (z. B. `IOException`) unverändert; der Aufrufer fängt beide. Fehler, die der Empfänger
 * im Klartext meldet (alles außer `Reply.Failed`), sind nur Hinweise und lassen sich fälschen.
 */
public class SenderClient(
    private val identity: SenderIdentity,
    private val transport: Transport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    public fun info(): Info = call(HttpRequest("GET", Protocol.PATH_INFO), Info.serializer())

    /** Schritt 1: Schlüssel tauschen. Danach zeigt der Fernseher die PIN, falls die Kopplung offen ist. */
    public fun startPairing(): PendingPairing {
        val keyPair = Crypto.generateKeyPair(random)
        val senderKey = Crypto.encodePublicKey(keyPair.public)
        val start = PairStart(identity.id, identity.name, senderKey)
        val started = call(post(Protocol.PATH_PAIR_START, PairStart.serializer(), start), PairStarted.serializer())
        Validation.requireId("pairingId", started.pairingId)
        Validation.requireId("receiverId", started.receiverId)
        Validation.requireName("receiverName", started.receiverName)
        Crypto.decodePublicKey(started.publicKey)
        return PendingPairing(started.receiverId, started.receiverName, started.pairingId, keyPair, senderKey, started.publicKey)
    }

    /** Schritt 2: PIN beweisen und den Beweis des Empfängers prüfen; liefert den gekoppelten Empfänger. */
    public fun confirmPairing(pending: PendingPairing, pin: String): PairedReceiver {
        if (!Pin.isWellFormed(pin)) fail(ErrorCode.BAD_REQUEST, "Die PIN hat ${Pin.LENGTH} Ziffern")
        val transcript = PairingTranscript(
            pending.pairingId, identity.id, identity.name, pending.senderKey,
            pending.receiverId, pending.receiverName, pending.receiverKey,
        )
        val shared = Crypto.sharedSecret(pending.keyPair.private, Crypto.decodePublicKey(pending.receiverKey))
        val secrets = PairingSecrets.derive(shared, pin, transcript)
        val confirm = PairConfirm(pending.pairingId, B64.encode(secrets.senderProof(transcript)))
        val confirmed = call(post(Protocol.PATH_PAIR_CONFIRM, PairConfirm.serializer(), confirm), PairConfirmed.serializer())
        if (!Crypto.equalsConstantTime(B64.decode(confirmed.proof), secrets.receiverProof(transcript))) {
            fail(ErrorCode.PAIRING_FAILED, "Der Fernseher konnte die PIN nicht bestätigen")
        }
        return PairedReceiver(pending.receiverId, pending.receiverName, secrets.channelKey)
    }

    /** Schickt einen Befehl verschlüsselt und liefert die geprüfte Antwort des Empfängers. */
    public fun send(receiver: PairedReceiver, command: Command): Reply {
        Validation.requireValid(command)
        val channel = SecureChannel(receiver.key, random)
        val body = Protocol.json.encodeToString(Command.serializer(), command).toByteArray(Charsets.UTF_8)
        val request = channel.seal(identity.id, Protocol.PATH_COMMAND, clock(), body, Direction.REQUEST)
        val response = call(post(Protocol.PATH_COMMAND, Envelope.serializer(), request), Envelope.serializer())
        if (response.sender != identity.id) fail(ErrorCode.UNAUTHORIZED, "Antwort gehört zu einem anderen Sender")
        val plaintext = channel.open(response, Protocol.PATH_COMMAND, Direction.REPLY, requestNonce = request.nonce)
        return decode(Reply.serializer(), plaintext.toString(Charsets.UTF_8))
    }

    private fun <T> post(path: String, serializer: KSerializer<T>, value: T): HttpRequest =
        HttpRequest("POST", path, Protocol.json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8))

    private fun <T> call(request: HttpRequest, serializer: KSerializer<T>): T {
        val response = transport.exchange(request)
        if (response.body.size > Protocol.MAX_BODY_BYTES) fail(ErrorCode.PAYLOAD_TOO_LARGE, "Antwort zu groß")
        if (response.status != 200) {
            val error = runCatching { Protocol.json.decodeFromString(ErrorBody.serializer(), response.bodyText) }.getOrNull()
            throw ProtocolException(error?.error ?: ErrorCode.INTERNAL, error?.message ?: "HTTP ${response.status}")
        }
        return decode(serializer, response.bodyText)
    }

    private fun <T> decode(serializer: KSerializer<T>, text: String): T =
        try {
            Protocol.json.decodeFromString(serializer, text)
        } catch (_: SerializationException) {
            fail(ErrorCode.INTERNAL, "Unerwartete Antwort des Fernsehers")
        } catch (_: IllegalArgumentException) {
            fail(ErrorCode.INTERNAL, "Unerwartete Antwort des Fernsehers")
        }
}
