package de.axelcypher.pons.receiver.server

import de.axelcypher.pons.protocol.GetStatus
import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.HttpResponse
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Transport
import de.axelcypher.pons.receiver.playback.DirectMainThread
import de.axelcypher.pons.receiver.playback.FakePlayback
import de.axelcypher.pons.receiver.playback.PlaybackCommandHandler
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review-Tests 02-receiver, Versuch 1 (Claude, high). */
class ReviewHttpServerTest {
    /**
     * R1-M1: Nach der Antwort liest drain() bis 128 KiB mit 500 ms je Lesevorgang, ohne Gesamtfrist.
     * Ein Client, der nach einer (Fehler-)Antwort alle 300 ms ein Byte schickt, hält den Platz weit
     * über requestDeadlineMs hinaus. Der Test belegt das mit maxConnections = 1 und Frist 1 s.
     */
    @Test
    fun `Platz bleibt nach der Antwort ueber die Frist hinaus belegt`() {
        val loopback = InetAddress.getLoopbackAddress()
        val server = HttpServer(
            { HttpResponse.json(200, "{}") },
            HttpServer.Config(port = 0, bindAddress = loopback, maxConnections = 1, readTimeoutMs = 1_000, requestDeadlineMs = 1_000),
        )
        val port = server.start()
        try {
            val slow = Socket(loopback, port)
            slow.getOutputStream().apply {
                write("GET /v1/info HTTP/1.1\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            val start = System.currentTimeMillis()
            // 3 s lang (dreifache Frist) tröpfeln.
            while (System.currentTimeMillis() - start < 3_000) {
                slow.getOutputStream().write('x'.code)
                slow.getOutputStream().flush()
                Thread.sleep(300)
            }
            val second = Socket(loopback, port).apply { soTimeout = 2_000 }
            second.getOutputStream().write("GET /v1/info HTTP/1.1\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            val statusLine = second.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine()
            second.close()
            slow.close()
            // Erwartung laut Doku (20 s bzw. hier 1 s Gesamtfrist): 200. Tatsächlich: 429.
            assertTrue("Statuszeile: $statusLine", statusLine.contains("429"))
        } finally {
            server.close()
        }
    }

    private class MemoryStore : PairedSenderStore {
        val senders = ConcurrentHashMap<String, PairedSender>()

        override fun find(id: String) = senders[id]

        override fun save(sender: PairedSender) {
            senders[sender.id] = sender
        }

        override fun remove(id: String) {
            senders.remove(id)
        }
    }

    /**
     * R1-M2: ReceiverRuntime.rename() ersetzt die Engine und damit den ReplayGuard. Ein mitgeschnittener
     * Befehl, den die alte Engine schon ausgeführt hat, wird von der neuen Engine (gleicher Speicher)
     * innerhalb des Zeitfensters erneut angenommen.
     */
    @Test
    fun `neue Engine nach Umbenennen nimmt mitgeschnittenen Befehl erneut an`() {
        val random = SecureRandom()
        val store = MemoryStore()
        val player = FakePlayback()
        val id = Ids.generate(random)
        fun engine(name: String) = ReceiverEngine(ReceiverIdentity(id, name, "0.1.0 (build 1)"), store, PlaybackCommandHandler(player, DirectMainThread))
        var current = engine("Fernseher")
        val captured = mutableListOf<HttpRequest>()
        val transport = Transport { request -> captured += request; current.handle(request) }
        val sender = SenderClient(SenderIdentity(Ids.generate(random), "Tablet"), transport)
        val pin = current.openPairing()
        val receiver = sender.confirmPairing(sender.startPairing(), pin)
        sender.send(receiver, GetStatus)
        val command = captured.last()
        assertTrue("Wiederholung an dieselbe Engine wird abgelehnt", current.handle(command).status != 200)
        current = engine("Wohnzimmer") // wie rename()
        assertEquals("Wiederholung an die neue Engine wird angenommen", 200, current.handle(command).status)
    }
}
