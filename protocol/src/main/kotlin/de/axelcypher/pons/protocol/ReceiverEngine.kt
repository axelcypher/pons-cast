package de.axelcypher.pons.protocol

import java.security.KeyPair
import java.security.SecureRandom
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer

/** Wer der Empfänger ist; [id] bleibt über Neustarts gleich (von der App gespeichert). */
public class ReceiverIdentity(public val id: String, public val name: String, public val appVersion: String) {
    init {
        Validation.requireId("receiverId", id)
        Validation.requireName("name", name)
    }
}

/** Ein gekoppelter Sender mit seinem Kanalschlüssel (32 Bytes); die App speichert ihn geschützt. */
public class PairedSender(public val id: String, public val name: String, public val key: ByteArray, public val pairedAtMs: Long)

/** Ablage der gekoppelten Sender; muss threadsicher sein, weil der HTTP-Server parallel anfragt. */
public interface PairedSenderStore {
    public fun find(id: String): PairedSender?

    public fun save(sender: PairedSender)

    public fun remove(id: String)
}

/**
 * Führt geprüfte Befehle aus (Player der App). Wird parallel zu anderen Anfragen aufgerufen;
 * [Forget] erledigt die Engine selbst. Eine Ausnahme wird als [Failed] mit INTERNAL beantwortet.
 */
public fun interface CommandHandler {
    public fun handle(sender: PairedSender, command: Command): Reply
}

/**
 * Protokoll-Logik des Empfängers ohne HTTP-Server: Die App reicht jede Anfrage an [handle] und
 * schickt die Antwort zurück. Kopplung per PIN ([openPairing]), danach nur verschlüsselte Befehle.
 */
public class ReceiverEngine(
    private val identity: ReceiverIdentity,
    private val store: PairedSenderStore,
    private val handler: CommandHandler,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private class Pending(
        val senderId: String,
        val senderName: String,
        val transcript: PairingTranscript,
        val secrets: PairingSecrets,
        val expiresAt: Long,
    )

    private class PairingWindow(val pin: String, val expiresAt: Long) {
        var attemptsLeft = Protocol.PIN_ATTEMPTS
        val pending = LinkedHashMap<String, Pending>()
    }

    private val lock = Any()
    private var window: PairingWindow? = null
    private val replay = ReplayGuard()

    /** Öffnet die Kopplung mit neuer PIN (gültig [Protocol.PIN_LIFETIME_MS]) und liefert die PIN zur Anzeige. */
    public fun openPairing(): String =
        synchronized(lock) {
            val pin = Pin.generate(random)
            window = PairingWindow(pin, clock() + Protocol.PIN_LIFETIME_MS)
            pin
        }

    public fun closePairing() {
        synchronized(lock) { window = null }
    }

    /** Die PIN zur Anzeige, oder `null`, wenn die Kopplung zu oder abgelaufen ist. */
    public fun currentPin(): String? = synchronized(lock) { activeWindow()?.pin }

    /** Beantwortet eine Anfrage; wirft nie, Fehler werden zu [ErrorBody] mit passendem HTTP-Status. */
    public fun handle(request: HttpRequest): HttpResponse =
        try {
            if (request.body.size > Protocol.MAX_BODY_BYTES) fail(ErrorCode.PAYLOAD_TOO_LARGE, "Anfrage zu groß")
            when (request.path) {
                Protocol.PATH_INFO -> expect(request, "GET") { info() }
                Protocol.PATH_PAIR_START -> expect(request, "POST") { pairStart(decode(request)) }
                Protocol.PATH_PAIR_CONFIRM -> expect(request, "POST") { pairConfirm(decode(request)) }
                Protocol.PATH_COMMAND -> expect(request, "POST") { command(decode(request)) }
                else -> fail(ErrorCode.NOT_FOUND, "Unbekannter Pfad")
            }
        } catch (e: ProtocolException) {
            error(e.code, e.message ?: e.code.name)
        } catch (_: Exception) {
            // Speicher- oder Kryptofehler: nichts nach außen geben, der Server-Thread läuft weiter.
            error(ErrorCode.INTERNAL, "Interner Fehler")
        }

    private inline fun expect(request: HttpRequest, method: String, block: () -> HttpResponse): HttpResponse {
        if (request.method != method) fail(ErrorCode.METHOD_NOT_ALLOWED, "Nur $method erlaubt")
        return block()
    }

    private inline fun <reified T> decode(request: HttpRequest): T = decode(serializer<T>(), request.body)

    private fun <T> decode(serializer: KSerializer<T>, body: ByteArray): T =
        try {
            Protocol.json.decodeFromString(serializer, body.toString(Charsets.UTF_8))
        } catch (_: SerializationException) {
            fail(ErrorCode.BAD_REQUEST, "Ungültiges JSON")
        } catch (_: IllegalArgumentException) {
            fail(ErrorCode.BAD_REQUEST, "Ungültiges JSON")
        }

    private inline fun <reified T> ok(value: T): HttpResponse =
        HttpResponse.json(200, Protocol.json.encodeToString(serializer<T>(), value))

    private fun error(code: ErrorCode, message: String): HttpResponse =
        HttpResponse.json(code.httpStatus, Protocol.json.encodeToString(ErrorBody.serializer(), ErrorBody(code, message)))

    private fun info(): HttpResponse =
        ok(Info(Protocol.VERSION, identity.id, identity.name, identity.appVersion, pairingOpen = currentPin() != null))

    private fun activeWindow(): PairingWindow? {
        val current = window ?: return null
        if (clock() > current.expiresAt) {
            window = null
            return null
        }
        return current
    }

    private fun pairStart(start: PairStart): HttpResponse {
        Validation.requireId("senderId", start.senderId)
        Validation.requireName("senderName", start.senderName)
        // Erst günstig prüfen, ob gekoppelt werden darf; die Kryptografie kostet auf schwachen TVs spürbar.
        synchronized(lock) { activeWindow() ?: fail(ErrorCode.PAIRING_CLOSED, "Kopplung am Fernseher nicht geöffnet") }
        val senderKey = Crypto.decodePublicKey(start.publicKey)
        val keyPair: KeyPair = Crypto.generateKeyPair(random)
        val receiverKey = Crypto.encodePublicKey(keyPair.public)
        val pairingId = Ids.generate(random)
        val transcript = PairingTranscript(
            pairingId, start.senderId, start.senderName, start.publicKey, identity.id, identity.name, receiverKey,
        )
        val shared = Crypto.sharedSecret(keyPair.private, senderKey)
        synchronized(lock) {
            val current = activeWindow() ?: fail(ErrorCode.PAIRING_CLOSED, "Kopplung am Fernseher nicht geöffnet")
            val now = clock()
            current.pending.entries.removeAll { it.value.expiresAt < now || it.value.senderId == start.senderId }
            // Volle Liste: ablehnen statt verdrängen, sonst könnten Fremde eine laufende Kopplung kippen.
            if (current.pending.size >= MAX_PENDING) {
                fail(ErrorCode.PAIRING_FAILED, "Zu viele Kopplungen gleichzeitig, bitte gleich noch einmal versuchen")
            }
            val secrets = PairingSecrets.derive(shared, current.pin, transcript)
            current.pending[pairingId] =
                Pending(start.senderId, start.senderName, transcript, secrets, now + Protocol.PENDING_PAIRING_MS)
        }
        return ok(PairStarted(pairingId, identity.id, identity.name, receiverKey))
    }

    private fun pairConfirm(confirm: PairConfirm): HttpResponse {
        Validation.requireId("pairingId", confirm.pairingId)
        val proof = B64.decode(confirm.proof)
        val pending = synchronized(lock) {
            val current = activeWindow() ?: fail(ErrorCode.PAIRING_CLOSED, "Kopplung am Fernseher nicht geöffnet")
            val found = current.pending.remove(confirm.pairingId)
            if (found == null || found.expiresAt < clock()) fail(ErrorCode.PAIRING_FAILED, "Kopplung abgelaufen, bitte neu beginnen")
            if (!Crypto.equalsConstantTime(proof, found.secrets.senderProof(found.transcript))) {
                current.attemptsLeft--
                if (current.attemptsLeft <= 0) {
                    window = null
                    fail(ErrorCode.TOO_MANY_ATTEMPTS, "Zu viele falsche PINs, Kopplung am Fernseher neu öffnen")
                }
                fail(ErrorCode.PAIRING_FAILED, "PIN falsch")
            }
            // Eine PIN koppelt genau einen Sender.
            window = null
            found
        }
        store.save(PairedSender(pending.senderId, pending.senderName, pending.secrets.channelKey, clock()))
        return ok(PairConfirmed(B64.encode(pending.secrets.receiverProof(pending.transcript))))
    }

    private fun command(envelope: Envelope): HttpResponse {
        Validation.requireId("sender", envelope.sender)
        val sender = store.find(envelope.sender) ?: fail(ErrorCode.UNAUTHORIZED, "Sender nicht gekoppelt")
        val channel = SecureChannel(sender.key, random)
        val plaintext = channel.open(envelope, Protocol.PATH_COMMAND, Direction.REQUEST)
        when (replay.check(sender.id, envelope.time, envelope.nonce, clock())) {
            ReplayGuard.Result.ACCEPTED -> Unit
            ReplayGuard.Result.STALE -> fail(ErrorCode.CLOCK_SKEW, "Uhrzeit von Sender und Fernseher weicht zu stark ab")
            ReplayGuard.Result.REPLAYED -> fail(ErrorCode.REPLAYED, "Befehl wurde schon ausgeführt")
            ReplayGuard.Result.BUSY -> fail(ErrorCode.TOO_MANY_ATTEMPTS, "Zu viele Befehle, bitte kurz warten")
        }
        val reply = execute(sender, plaintext)
        val sealed = channel.seal(
            sender.id,
            Protocol.PATH_COMMAND,
            clock(),
            Protocol.json.encodeToString(Reply.serializer(), reply).toByteArray(Charsets.UTF_8),
            Direction.REPLY,
            requestNonce = envelope.nonce,
        )
        return ok(sealed)
    }

    private fun execute(sender: PairedSender, plaintext: ByteArray): Reply {
        val command = try {
            Protocol.json.decodeFromString(Command.serializer(), plaintext.toString(Charsets.UTF_8))
        } catch (_: SerializationException) {
            return Failed(ErrorCode.UNSUPPORTED, "Unbekannter oder ungültiger Befehl")
        } catch (_: IllegalArgumentException) {
            return Failed(ErrorCode.UNSUPPORTED, "Unbekannter oder ungültiger Befehl")
        }
        try {
            Validation.requireValid(command)
        } catch (e: ProtocolException) {
            return Failed(e.code, e.message ?: "Ungültiger Befehl")
        }
        if (command == Forget) {
            store.remove(sender.id)
            return Done
        }
        return try {
            handler.handle(sender, command)
        } catch (e: ProtocolException) {
            Failed(e.code, e.message ?: e.code.name)
        } catch (e: Exception) {
            Failed(ErrorCode.INTERNAL, e.message ?: e.javaClass.simpleName)
        }
    }

    private companion object {
        const val MAX_PENDING = 4
    }
}
