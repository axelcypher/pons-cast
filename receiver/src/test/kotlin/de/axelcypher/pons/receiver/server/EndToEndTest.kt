package de.axelcypher.pons.receiver.server

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.GetBookmarks
import de.axelcypher.pons.protocol.GetStatus
import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.HttpResponse
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.protocol.Transport
import de.axelcypher.pons.receiver.playback.DirectMainThread
import de.axelcypher.pons.receiver.playback.FakePlayback
import de.axelcypher.pons.receiver.playback.PlaybackCommandHandler
import de.axelcypher.pons.receiver.store.FileBookmarkBook
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Sender und Empfänger über echten Socket: Kopplung, play und status wie im Heimnetz. */
class EndToEndTest {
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

    private val random = SecureRandom()
    private val store = MemoryStore()
    private val player = FakePlayback()
    private val dir: File = Files.createTempDirectory("pons-e2e").toFile()
    private val book = FileBookmarkBook(File(dir, "bookmarks.json"))
    private val engine = ReceiverEngine(
        ReceiverIdentity(Ids.generate(random), "Fernseher", "0.1.0 (build 1)"),
        store,
        PlaybackCommandHandler(player, DirectMainThread, book::snapshot),
    )
    private val server = HttpServer(engine::handle, HttpServer.Config(port = 0, bindAddress = InetAddress.getLoopbackAddress()))
        .also { it.start() }

    /** Wie ein einfacher Sender: HttpURLConnection gegen den Server. */
    private val transport = Transport { request: HttpRequest ->
        val connection = URL("http://127.0.0.1:${server.port}${request.path}").openConnection() as HttpURLConnection
        connection.requestMethod = request.method
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        if (request.method == "POST") {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", HttpResponse.CONTENT_TYPE)
            // Kein Streaming-Modus: Damit wirft HttpURLConnection bei 401 HttpRetryException statt den Status zu liefern.
            connection.outputStream.use { it.write(request.body) }
        }
        val status = connection.responseCode
        val body = (if (status >= 400) connection.errorStream else connection.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        HttpResponse(status, body)
    }
    private val sender = SenderClient(SenderIdentity(Ids.generate(random), "Tablet"), transport)

    @After
    fun tearDown() {
        server.close()
        dir.deleteRecursively()
    }

    @Test
    fun `Lesezeichen des Fernsehers über HTTP holen`() {
        val pin = engine.openPairing()
        val receiver = sender.confirmPairing(sender.startPairing(), pin)
        assertEquals(Bookmarks.EMPTY, sender.send(receiver, GetBookmarks))

        book.add("Nachrichten", "https://news.example.org/")
        book.add("", "https://www.wetter.example.org/")
        val list = sender.send(receiver, GetBookmarks) as Bookmarks
        assertEquals(2L, list.revision)
        assertEquals(listOf("Nachrichten", "wetter.example.org"), list.usableItems().map { it.title })
        assertEquals(book.snapshot(), list)
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun `koppeln, play und status über HTTP`() {
        assertEquals("Fernseher", sender.info().name)
        val pin = engine.openPairing()
        val receiver = sender.confirmPairing(sender.startPairing(), pin)
        assertEquals("Fernseher", receiver.name)
        assertEquals("Tablet", store.senders.values.single().name)

        val headers = mapOf("Referer" to "https://example.org/", "Cookie" to "a=b", "User-Agent" to "Test")
        val played = sender.send(receiver, Play("https://example.org/v.m3u8", headers, "application/vnd.apple.mpegurl", "Film", 0)) as Status
        assertEquals(PlaybackState.LOADING, played.state)
        assertEquals(listOf("play https://example.org/v.m3u8 0"), player.calls)

        player.state = PlaybackState.PLAYING
        player.positionMs = 12_000
        val status = sender.send(receiver, GetStatus) as Status
        assertEquals(PlaybackState.PLAYING, status.state)
        assertEquals(12_000L, status.positionMs)
        assertEquals("Film", status.title)
    }

    @Test
    fun `ohne Kopplung lehnt der Empfänger ab`() {
        val stranger = de.axelcypher.pons.protocol.PairedReceiver(Ids.generate(random), "Fernseher", ByteArray(32))
        try {
            sender.send(stranger, GetStatus)
            fail("erwartet UNAUTHORIZED")
        } catch (e: ProtocolException) {
            assertEquals(ErrorCode.UNAUTHORIZED, e.code)
        }
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun `falsche PIN koppelt nicht`() {
        val pin = engine.openPairing()
        val wrong = if (pin == "000000") "111111" else "000000"
        try {
            sender.confirmPairing(sender.startPairing(), wrong)
            fail("erwartet PAIRING_FAILED")
        } catch (e: ProtocolException) {
            assertEquals(ErrorCode.PAIRING_FAILED, e.code)
        }
        assertTrue(store.senders.isEmpty())
    }
}
