package de.axelcypher.pons.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverEngineTest {
    @Test
    fun `Kopplung mit richtiger PIN, danach verschlüsselte Befehle`() {
        val setup = Setup()
        val receiver = setup.pair()
        val stored = checkNotNull(setup.store.find(setup.senderIdentity.id))
        assertArrayEquals(stored.key, receiver.key)
        assertEquals("Tablet", stored.name)
        assertEquals(setup.receiverIdentity.id, receiver.id)
        assertNull("Eine PIN koppelt genau einen Sender", setup.engine.currentPin())

        val play = Play("https://video.example.org/a.m3u8", headers = mapOf("Referer" to "https://example.org/"))
        val reply = setup.sender.send(receiver, play)
        assertEquals(Status(PlaybackState.PLAYING, positionMs = 1234, title = "Test"), reply)
        assertEquals(listOf<Command>(play), setup.handled)
        // Auf dem Draht steht weder die Adresse noch der Header im Klartext.
        val wire = setup.lastRequest!!.body.toString(Charsets.UTF_8)
        assertFalse(wire.contains("video.example.org"))
        assertFalse(wire.contains("Referer"))
    }

    @Test
    fun `Info ist ohne Kopplung lesbar und zeigt, ob die Kopplung offen ist`() {
        val setup = Setup()
        assertFalse(setup.sender.info().pairingOpen)
        setup.engine.openPairing()
        val info = setup.sender.info()
        assertTrue(info.pairingOpen)
        assertEquals(Protocol.VERSION, info.protocol)
        assertEquals("Fernseher Wohnzimmer", info.name)
    }

    @Test
    fun `falsche PIN, Sperre nach fünf Versuchen`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val wrong = ((pin.toInt() + 1) % 1_000_000).toString().padStart(6, '0')
        repeat(Protocol.PIN_ATTEMPTS - 1) {
            assertCode(ErrorCode.PAIRING_FAILED) { setup.sender.confirmPairing(setup.sender.startPairing(), wrong) }
        }
        assertCode(ErrorCode.TOO_MANY_ATTEMPTS) { setup.sender.confirmPairing(setup.sender.startPairing(), wrong) }
        assertNull(setup.engine.currentPin())
        assertCode(ErrorCode.PAIRING_CLOSED) { setup.sender.startPairing() }
        assertTrue(setup.store.senders.isEmpty())
    }

    @Test
    fun `ohne geöffnete Kopplung und nach Ablauf der PIN keine Kopplung`() {
        val setup = Setup()
        assertCode(ErrorCode.PAIRING_CLOSED) { setup.sender.startPairing() }
        val pin = setup.engine.openPairing()
        val pending = setup.sender.startPairing()
        setup.clock.now += Protocol.PIN_LIFETIME_MS + 1
        assertCode(ErrorCode.PAIRING_CLOSED) { setup.sender.confirmPairing(pending, pin) }
        assertNull(setup.engine.currentPin())
    }

    @Test
    fun `begonnene Kopplung läuft ab`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val pending = setup.sender.startPairing()
        setup.clock.now += Protocol.PENDING_PAIRING_MS + 1
        assertCode(ErrorCode.PAIRING_FAILED) { setup.sender.confirmPairing(pending, pin) }
    }

    @Test
    fun `Wiederholung, alte Zeit, Manipulation und fremde Sender werden abgelehnt`() {
        val setup = Setup()
        val receiver = setup.pair()
        setup.sender.send(receiver, Pause)
        val captured = setup.lastRequest!!

        val replayed = setup.engine.handle(captured)
        assertEquals(ErrorCode.REPLAYED.httpStatus, replayed.status)
        assertTrue(replayed.bodyText.contains("REPLAYED"))

        val envelope = Protocol.json.decodeFromString(Envelope.serializer(), captured.body.toString(Charsets.UTF_8))
        val flipped = if (envelope.data[5] == 'A') "B" else "A"
        val tampered = envelope.copy(data = envelope.data.replaceRange(5, 6, flipped))
        assertEquals(401, setup.engine.handle(post(tampered)).status)
        val otherTime = envelope.copy(time = envelope.time + 1)
        assertEquals(401, setup.engine.handle(post(otherTime)).status)
        val unknown = envelope.copy(sender = Ids.generate(java.security.SecureRandom()))
        assertEquals(401, setup.engine.handle(post(unknown)).status)

        setup.clock.now += Protocol.CLOCK_SKEW_MS + 1
        val late = SenderClient(setup.senderIdentity, setup.transport, { setup.clock.now - 2 * Protocol.CLOCK_SKEW_MS })
        assertCode(ErrorCode.CLOCK_SKEW) { late.send(receiver, Pause) }
        assertEquals(listOf<Command>(Pause), setup.handled)
    }

    @Test
    fun `Antwort ist an ihre Anfrage gebunden`() {
        val setup = Setup()
        val receiver = setup.pair()
        setup.sender.send(receiver, Pause)
        val firstReply = setup.lastResponse!!
        // Ein Angreifer spielt die alte Antwort auf eine neue Anfrage ein.
        val replaying = SenderClient(setup.senderIdentity, { request ->
            setup.engine.handle(request)
            firstReply
        })
        assertCode(ErrorCode.UNAUTHORIZED) { replaying.send(receiver, Resume) }
    }

    @Test
    fun `ungültige Befehle bekommen eine verschlüsselte Fehlerantwort, Forget entkoppelt`() {
        val setup = Setup()
        val receiver = setup.pair()
        val badPlay = Play("https://e.org/", headers = mapOf("Host" to "x"))
        // Der Sender prüft selbst; an der Prüfung vorbei geschickt antwortet der Empfänger mit Failed.
        assertCode(ErrorCode.BAD_REQUEST) { setup.sender.send(receiver, badPlay) }
        assertEquals(Done, setup.sender.send(receiver, Forget))
        assertNull(setup.store.find(setup.senderIdentity.id))
        assertCode(ErrorCode.UNAUTHORIZED) { setup.sender.send(receiver, Pause) }
    }

    @Test
    fun `Fehler im Player werden zu Failed`() {
        val setup = Setup(handler = { _, _ -> throw IllegalStateException("Player weg") })
        val receiver = setup.pair()
        assertEquals(Failed(ErrorCode.INTERNAL, "Player weg"), setup.sender.send(receiver, Stop))
    }

    @Test
    fun `auch geprüfte Ausnahmen des Players werden zu Failed`() {
        val setup = Setup(handler = { _, _ -> throw java.io.IOException("Quelle nicht erreichbar") })
        val receiver = setup.pair()
        assertEquals(Failed(ErrorCode.INTERNAL, "Quelle nicht erreichbar"), setup.sender.send(receiver, Stop))
    }

    @Test
    fun `Speicherfehler werden zu 500 ohne Details`() {
        val setup = Setup()
        val receiver = setup.pair()
        val broken = object : PairedSenderStore {
            override fun find(id: String): PairedSender = error("Datei kaputt")
            override fun save(sender: PairedSender) = Unit
            override fun remove(id: String) = Unit
        }
        val engine = ReceiverEngine(setup.receiverIdentity, broken, { _, _ -> Done }, setup.clock::read)
        val client = SenderClient(setup.senderIdentity, { engine.handle(it) }, setup.clock::read)
        assertCode(ErrorCode.INTERNAL) { client.send(receiver, Stop) }
    }

    @Test
    fun `höchstens vier offene Kopplungen, derselbe Sender ersetzt seine`() {
        val setup = Setup()
        val pin = setup.engine.openPairing()
        val others = List(4) { SenderClient(SenderIdentity(Ids.generate(java.security.SecureRandom()), "Gerät $it"), setup.transport, setup.clock::read) }
        others.forEach { it.startPairing() }
        assertCode(ErrorCode.PAIRING_FAILED) { setup.sender.startPairing() }
        // Ein erneuter Start desselben Senders verdrängt nur seine eigene offene Kopplung.
        val again = others[0].startPairing()
        others[0].confirmPairing(again, pin)
        assertTrue(setup.store.senders.isNotEmpty())
    }

    @Test
    fun `falsche Methode, unbekannter Pfad, zu großer Körper, kaputtes JSON`() {
        val engine = Setup().engine
        assertEquals(405, engine.handle(HttpRequest("POST", Protocol.PATH_INFO)).status)
        assertEquals(404, engine.handle(HttpRequest("GET", "/v2/info")).status)
        assertEquals(413, engine.handle(HttpRequest("POST", Protocol.PATH_COMMAND, ByteArray(Protocol.MAX_BODY_BYTES + 1))).status)
        assertEquals(400, engine.handle(HttpRequest("POST", Protocol.PATH_PAIR_START, "{".toByteArray())).status)
    }

    private fun post(envelope: Envelope) = HttpRequest(
        "POST",
        Protocol.PATH_COMMAND,
        Protocol.json.encodeToString(Envelope.serializer(), envelope).toByteArray(Charsets.UTF_8),
    )
}
