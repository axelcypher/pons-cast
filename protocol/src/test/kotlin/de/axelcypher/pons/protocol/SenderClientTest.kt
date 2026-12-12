package de.axelcypher.pons.protocol

import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SenderClientTest {
    private val random = SecureRandom()

    /** Ersetzt im JSON der Antwort auf [path] das Feld [field] durch [replace]. */
    private fun tamper(setup: Setup, path: String, field: String, replace: (String) -> String) = Transport { request ->
        val response = setup.engine.handle(request)
        if (request.path != path || response.status != 200) return@Transport response
        val json = Protocol.json.parseToJsonElement(response.bodyText).jsonObject
        val changed = JsonObject(json + (field to JsonPrimitive(replace(json.getValue(field).jsonPrimitive.content))))
        HttpResponse.json(200, changed.toString())
    }

    @Test
    fun `falscher Beweis des Empfängers wird abgelehnt`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val transport = tamper(setup, Protocol.PATH_PAIR_CONFIRM, "proof") { proof ->
            (if (proof[0] == 'A') "B" else "A") + proof.substring(1)
        }
        val sender = SenderClient(setup.senderIdentity, transport, setup.clock::read, random)
        assertCode(ErrorCode.PAIRING_FAILED) { sender.confirmPairing(sender.startPairing(), pin) }
    }

    @Test
    fun `ausgetauschter Schlüssel des Empfängers fällt bei der PIN-Prüfung auf`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val attacker = Crypto.encodePublicKey(Crypto.generateKeyPair(random).public)
        val transport = tamper(setup, Protocol.PATH_PAIR_START, "publicKey") { attacker }
        val sender = SenderClient(setup.senderIdentity, transport, setup.clock::read, random)
        assertCode(ErrorCode.PAIRING_FAILED) { sender.confirmPairing(sender.startPairing(), pin) }
        assertTrue(setup.store.senders.isEmpty())
    }

    @Test
    fun `eine PIN koppelt auch bei gleichzeitigen Bestätigungen genau einen Sender`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val clients = List(4) { SenderClient(SenderIdentity(Ids.generate(random), "Gerät $it"), setup.transport, setup.clock::read, random) }
        val pendings = clients.map { it.startPairing() }
        val start = CountDownLatch(1)
        val paired = AtomicInteger()
        val pool = Executors.newFixedThreadPool(clients.size)
        clients.zip(pendings).forEach { (client, pending) ->
            pool.execute {
                start.await()
                runCatching { client.confirmPairing(pending, pin) }.onSuccess { paired.incrementAndGet() }
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(1, paired.get())
        assertEquals(1, setup.store.senders.size)
    }
}
