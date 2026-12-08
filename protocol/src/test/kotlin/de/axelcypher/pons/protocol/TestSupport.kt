package de.axelcypher.pons.protocol

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

internal class MemoryStore : PairedSenderStore {
    val senders = ConcurrentHashMap<String, PairedSender>()

    override fun find(id: String): PairedSender? = senders[id]

    override fun save(sender: PairedSender) {
        senders[sender.id] = sender
    }

    override fun remove(id: String) {
        senders.remove(id)
    }
}

internal class FakeClock(var now: Long = 1_800_000_000_000) {
    fun read(): Long = now
}

/** Empfänger und Sender, direkt verbunden; [lastRequest]/[lastResponse] für Angriffe in Tests. */
internal class Setup(
    val clock: FakeClock = FakeClock(),
    val handled: MutableList<Command> = mutableListOf(),
    handler: CommandHandler = CommandHandler { _, command ->
        handled += command
        Status(PlaybackState.PLAYING, positionMs = 1234, title = "Test")
    },
) {
    private val random = SecureRandom()
    val store = MemoryStore()
    val receiverIdentity = ReceiverIdentity(Ids.generate(random), "Fernseher Wohnzimmer", "0.1.0 (build 1)")
    val engine = ReceiverEngine(receiverIdentity, store, handler, clock::read, random)
    var lastRequest: HttpRequest? = null
    var lastResponse: HttpResponse? = null
    val transport = Transport { request ->
        lastRequest = request
        engine.handle(request).also { lastResponse = it }
    }
    val senderIdentity = SenderIdentity(Ids.generate(random), "Tablet")
    val sender = SenderClient(senderIdentity, transport, clock::read, random)

    fun pair(): PairedReceiver {
        val pin = engine.openPairing()
        return sender.confirmPairing(sender.startPairing(), pin)
    }
}

internal fun assertCode(expected: ErrorCode, block: () -> Unit) {
    try {
        block()
    } catch (e: ProtocolException) {
        if (e.code != expected) throw AssertionError("erwartet $expected, war ${e.code}: ${e.message}")
        return
    }
    throw AssertionError("erwartet $expected, aber kein Fehler")
}
