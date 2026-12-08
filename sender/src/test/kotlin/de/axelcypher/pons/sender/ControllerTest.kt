package de.axelcypher.pons.sender

import de.axelcypher.pons.protocol.Command
import de.axelcypher.pons.sender.cast.RemoteState
import de.axelcypher.pons.sender.cast.BookmarkFetch
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.protocol.GetBookmarks
import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.CommandHandler
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.GetStatus
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.OpenYouTube
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.Pause
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.protocol.Reply
import de.axelcypher.pons.protocol.Resume
import de.axelcypher.pons.protocol.SeekBy
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.protocol.Stop
import de.axelcypher.pons.protocol.Transport
import de.axelcypher.pons.sender.cast.CastController
import de.axelcypher.pons.sender.cast.CastMode
import de.axelcypher.pons.sender.cast.FoundReceiver
import de.axelcypher.pons.sender.cast.PairingController
import de.axelcypher.pons.sender.cast.PairingState
import de.axelcypher.pons.sender.cast.Problems
import de.axelcypher.pons.sender.cast.ProxyHost
import de.axelcypher.pons.sender.cast.ReceiverLocator
import de.axelcypher.pons.sender.cast.TransportFactory
import de.axelcypher.pons.sender.proxy.ProxySource
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControllerTest {
    private val random = SecureRandom()

    /** Ein Empfänger im Speicher mit austauschbarer Antwort. */
    private inner class Tv {
        val handled = mutableListOf<Command>()
        var reply: (Command) -> Reply = { Status(PlaybackState.PLAYING, positionMs = 5_000, durationMs = 60_000, title = "Film") }
        var failNetwork = 0
        var networkError: () -> IOException = { IOException("weg") }

        /** Befehl wird ausgeführt, die Antwort geht aber verloren (Lese-Timeout). */
        var failAfterHandle = 0
        var locates = 0
        var freshLocates = 0
        val store = MemoryStore()
        val identity = ReceiverIdentity(Ids.generate(random), "Wohnzimmer", "0.1.0 (build 1)")
        val engine = ReceiverEngine(identity, store, CommandHandler { _, command -> handled += command; reply(command) })
        val found = FoundReceiver(identity.id, identity.name, InetAddress.getByName("192.0.2.30"), 47_610)
        val transports = TransportFactory {
            Transport { request ->
                if (failNetwork > 0) {
                    failNetwork--
                    throw networkError()
                }
                engine.handle(request).also {
                    if (failAfterHandle > 0) {
                        failAfterHandle--
                        throw SocketTimeoutException("Read timed out")
                    }
                }
            }
        }
        val locator = ReceiverLocator { id, fresh ->
            locates++
            if (fresh) freshLocates++
            found.takeIf { it.id == id }
        }
    }

    private class MemoryStore : PairedSenderStore {
        val map = ConcurrentHashMap<String, PairedSender>()

        override fun find(id: String) = map[id]

        override fun save(sender: PairedSender) {
            map[sender.id] = sender
        }

        override fun remove(id: String) {
            map.remove(id)
        }
    }

    private class FakeProxy : ProxyHost {
        var started: Pair<ProxySource, InetAddress>? = null
        var stops = 0
        var fail = false

        override fun start(source: ProxySource, tv: InetAddress): String {
            if (fail) throw IOException("kein Dienst")
            started = source to tv
            return "http://192.0.2.44:40000/p/token/id/master.m3u8"
        }

        override fun stop() {
            stops++
        }
    }

    private val senderIdentity = SenderIdentity(Ids.generate(random), "Tablet")

    private fun pair(tv: Tv): PairedReceiver {
        val client = SenderClient(senderIdentity, tv.transports.create(tv.found))
        val pin = tv.engine.openPairing()
        return client.confirmPairing(client.startPairing(), pin)
    }

    private fun TestScope.controller(tv: Tv, receiver: PairedReceiver?, proxy: ProxyHost? = FakeProxy()) =
        CastController(senderIdentity, { receiver }, tv.locator, tv.transports, proxy, this, StandardTestDispatcher(testScheduler))

    private val play = Play("https://cdn.example.org/master.m3u8", mapOf("Referer" to "https://example.org/", "Cookie" to "sid=1"), "application/x-mpegURL", "Film", 3_000)

    @Test
    fun `sendet play und zeigt den Zustand`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv))
        cast.play(play)
        advanceUntilIdle()
        assertEquals(play, tv.handled.single())
        val state = cast.state.value
        assertEquals(CastMode.DIRECT, state.mode)
        assertEquals(PlaybackState.PLAYING, state.status?.state)
        assertFalse(state.busy)
        assertNull(state.problem)
    }

    @Test
    fun `Fernbedienung schickt Pause, Weiter, Spulen und Stopp`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv))
        cast.play(play)
        advanceUntilIdle()
        cast.togglePause()
        advanceUntilIdle()
        tv.reply = { Status(PlaybackState.PAUSED) }
        cast.seekBy(-10_000)
        advanceUntilIdle()
        cast.togglePause()
        advanceUntilIdle()
        cast.refresh()
        advanceUntilIdle()
        cast.stop()
        advanceUntilIdle()
        assertEquals(listOf(play, Pause, SeekBy(-10_000), Resume, GetStatus, Stop), tv.handled)
        assertEquals(CastMode.NONE, cast.state.value.mode)
    }

    @Test
    fun `Netzfehler sucht den Fernseher einmal neu und wiederholt`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv))
        tv.failNetwork = 1
        cast.play(play)
        advanceUntilIdle()
        assertEquals(1, tv.handled.size)
        assertEquals(2, tv.locates)
        assertEquals(1, tv.freshLocates)
        assertNull(cast.state.value.problem)

        tv.failNetwork = 2
        cast.seekBy(10_000)
        advanceUntilIdle()
        assertEquals(1, tv.handled.size)
        assertTrue(cast.state.value.problem!!.contains("antwortet nicht"))
    }

    @Test
    fun `seek_by wird nur wiederholt, wenn er sicher nicht ankam`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv))
        // Verbindung kam nicht zustande: wiederholen.
        tv.failNetwork = 1
        tv.networkError = { ConnectException("Connection refused") }
        cast.seekBy(30_000)
        advanceUntilIdle()
        assertEquals(listOf<Command>(SeekBy(30_000)), tv.handled)
        assertNull(cast.state.value.problem)

        // Ausgeführt, Antwort verloren: nicht noch einmal springen.
        tv.failAfterHandle = 1
        cast.seekBy(30_000)
        advanceUntilIdle()
        assertEquals(2, tv.handled.size)
        assertTrue(cast.state.value.problem!!.contains("antwortet nicht"))

        // Pause ist wiederholbar, auch nach verlorener Antwort.
        tv.failAfterHandle = 1
        cast.togglePause()
        advanceUntilIdle()
        assertEquals(listOf<Command>(Pause, Pause), tv.handled.drop(2))
    }

    @Test
    fun `Proxy-Fehler bleibt stehen, Meldungen der Abfrage nicht`() = runTest {
        val tv = Tv()
        val proxy = FakeProxy().apply { fail = true }
        val cast = controller(tv, pair(tv), proxy)
        tv.reply = { Status(PlaybackState.ERROR, message = "HTTP 403: Forbidden") }
        cast.play(play)
        advanceUntilIdle()
        assertTrue(cast.state.value.proxyOffered)

        cast.playViaProxy()
        advanceUntilIdle()
        assertEquals(Problems.PROXY_FAILED, cast.state.value.problem)
        cast.refresh()
        advanceUntilIdle()
        assertEquals(Problems.PROXY_FAILED, cast.state.value.problem)
        assertFalse(cast.state.value.proxyOffered)

        cast.dismissProblem()
        cast.refresh()
        advanceUntilIdle()
        assertEquals("Die Seite lässt den Fernseher nicht direkt zu.", cast.state.value.problem)
        // Die Abfrage ersetzt eigene Meldungen: läuft es wieder, verschwindet sie.
        tv.reply = { Status(PlaybackState.PLAYING, positionMs = 1_000) }
        cast.refresh()
        advanceUntilIdle()
        assertNull(cast.state.value.problem)
        assertFalse(cast.state.value.proxyOffered)
    }

    @Test
    fun `ohne Fernseher oder ohne Kopplung klare Meldung`() = runTest {
        val tv = Tv()
        val none = controller(tv, null)
        none.play(play)
        advanceUntilIdle()
        assertEquals(Problems.NO_RECEIVER, none.state.value.problem)

        val stranger = PairedReceiver(Ids.generate(random), "Fremd", ByteArray(32))
        val lost = controller(tv, stranger)
        lost.play(play)
        advanceUntilIdle()
        assertEquals(Problems.NOT_FOUND, lost.state.value.problem)

        val forgotten = controller(tv, pair(tv))
        tv.store.map.clear()
        forgotten.play(play)
        advanceUntilIdle()
        assertTrue(forgotten.state.value.problem!!.contains("neu verbinden"))
    }

    @Test
    fun `Ladefehler bietet den Proxy an, der Proxy-Play kommt ohne Header`() = runTest {
        val tv = Tv()
        val proxy = FakeProxy()
        val cast = controller(tv, pair(tv), proxy)
        tv.reply = { Status(PlaybackState.ERROR, positionMs = 0, message = "HTTP 403: Forbidden") }
        cast.play(play)
        advanceUntilIdle()
        assertTrue(cast.state.value.proxyOffered)
        assertEquals("Die Seite lässt den Fernseher nicht direkt zu.", cast.state.value.problem)

        tv.reply = { Status(PlaybackState.LOADING) }
        cast.playViaProxy()
        advanceUntilIdle()
        val (source, address) = proxy.started!!
        assertEquals(play.url, source.url)
        assertEquals(mapOf("Referer" to "https://example.org/"), source.headers)
        assertEquals(tv.found.address, address)
        val viaProxy = tv.handled.last() as Play
        assertEquals("http://192.0.2.44:40000/p/token/id/master.m3u8", viaProxy.url)
        assertTrue(viaProxy.headers.isEmpty())
        assertEquals(play.startMs, viaProxy.startMs)
        assertEquals("application/x-mpegURL", viaProxy.mimeType)
        assertEquals(CastMode.PROXY, cast.state.value.mode)
        assertFalse(cast.state.value.proxyOffered)

        cast.stop()
        advanceUntilIdle()
        assertTrue(proxy.stops >= 1)
    }

    @Test
    fun `ohne Proxy wird er nicht angeboten`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv), proxy = null)
        tv.reply = { Status(PlaybackState.ERROR, message = "HTTP 403: x") }
        cast.play(play)
        advanceUntilIdle()
        assertFalse(cast.state.value.proxyOffered)
    }

    @Test
    fun `YouTube geht als eigener Befehl an den Fernseher`() = runTest {
        val tv = Tv()
        val cast = controller(tv, pair(tv))
        tv.reply = { Done }
        cast.openYouTube("dQw4w9WgXcQ", 61_000, "Lied")
        advanceUntilIdle()
        assertEquals(OpenYouTube("dQw4w9WgXcQ", 61_000), tv.handled.single())
        assertEquals(CastMode.YOUTUBE, cast.state.value.mode)
        assertNull(cast.state.value.problem)
        // Im YouTube-Modus fragt die Fernbedienung keinen Zustand ab.
        cast.refresh()
        advanceUntilIdle()
        assertEquals(1, tv.handled.size)

        tv.reply = { Failed(ErrorCode.UNSUPPORTED, "YouTube ist auf dem Fernseher nicht installiert.") }
        cast.openYouTube("dQw4w9WgXcQ", 0, null)
        advanceUntilIdle()
        assertEquals("YouTube ist auf dem Fernseher nicht installiert.", cast.state.value.problem)
    }

    @Test
    fun `Kopplung mit falscher und richtiger PIN`() = runTest {
        val tv = Tv()
        val paired = mutableListOf<PairedReceiver>()
        val pairing = PairingController(senderIdentity, tv.transports, { paired += it; true }, this, StandardTestDispatcher(testScheduler))

        pairing.begin(tv.found)
        advanceUntilIdle()
        assertTrue(pairing.state.value is PairingState.Problem)

        val pin = tv.engine.openPairing()
        pairing.begin(tv.found)
        advanceUntilIdle()
        assertEquals(PairingState.NeedPin("Wohnzimmer"), pairing.state.value)

        pairing.confirm("12")
        assertTrue((pairing.state.value as PairingState.NeedPin).problem!!.contains("Ziffern"))

        val wrong = if (pin == "000000") "111111" else "000000"
        pairing.confirm(wrong)
        advanceUntilIdle()
        val retry = pairing.state.value as PairingState.NeedPin
        assertTrue(retry.problem!!.contains("stimmt nicht"))

        pairing.confirm(pin)
        advanceUntilIdle()
        assertEquals(PairingState.Paired("Wohnzimmer"), pairing.state.value)
        assertEquals(tv.identity.id, paired.single().id)
        assertEquals(1, tv.store.map.size)

        pairing.reset()
        assertEquals(PairingState.Idle, pairing.state.value)
    }

    @Test
    fun `Fehlertexte sind verständlich`() {
        assertEquals(403, Problems.httpCode("HTTP 403: Forbidden"))
        assertNull(Problems.httpCode("kein Code"))
        assertEquals("Das Video ist nicht mehr verfügbar.", Problems.ofStatus(Status(PlaybackState.ERROR, message = "HTTP 404: weg")))
        assertNull(Problems.ofStatus(Status(PlaybackState.PLAYING)))
        assertTrue(Problems.of(IOException()).contains("WLAN"))
        assertTrue(Problems.of(IllegalStateException()).isNotBlank())
    }

    @Test
    fun `Kopplung mit Speicherfehler meldet das`() = runTest {
        val tv = Tv()
        val pairing = PairingController(senderIdentity, tv.transports, { false }, this, StandardTestDispatcher(testScheduler))
        val pin = tv.engine.openPairing()
        pairing.begin(tv.found)
        advanceUntilIdle()
        pairing.confirm(pin)
        advanceUntilIdle()
        assertEquals(PairingState.Paired("Wohnzimmer", Problems.SAVE_FAILED), pairing.state.value)
    }

    @Test
    fun `holt die gemeinsamen Lesezeichen leise`() = runTest {
        val tv = Tv()
        val list = Bookmarks(2, listOf(SharedBookmark("AAAAAAAAAAAAAAAA", "Mediathek", "https://example.org/")))
        tv.reply = { if (it == GetBookmarks) list else Done }
        val receiver = pair(tv)
        val cast = controller(tv, receiver)
        assertEquals(BookmarkFetch.Loaded(receiver.id, list), cast.fetchBookmarks())
        assertEquals(RemoteState(), cast.state.value)

        // Älterer Fernseher: UNSUPPORTED, ohne Problem in der Fernbedienung.
        tv.reply = { Failed(ErrorCode.UNSUPPORTED, "Unbekannter oder ungültiger Befehl") }
        assertEquals(BookmarkFetch.Unsupported(receiver.id), cast.fetchBookmarks())
        tv.reply = { Failed(ErrorCode.INTERNAL, "kaputt") }
        assertEquals(BookmarkFetch.Unavailable, cast.fetchBookmarks())
        assertNull(cast.state.value.problem)
        assertEquals(BookmarkFetch.NoReceiver, controller(tv, null).fetchBookmarks())
    }

    @Test
    fun `Lesezeichen nach Netzfehler einmal neu gesucht, sonst still nicht erreichbar`() = runTest {
        val tv = Tv()
        val list = Bookmarks(1, listOf(SharedBookmark("AAAAAAAAAAAAAAAA", "Mediathek", "https://example.org/")))
        tv.reply = { list }
        val receiver = pair(tv)
        val cast = controller(tv, receiver)
        tv.failNetwork = 1
        assertEquals(BookmarkFetch.Loaded(receiver.id, list), cast.fetchBookmarks())
        assertEquals(1, tv.freshLocates)
        tv.failNetwork = 2
        assertEquals(BookmarkFetch.Unavailable, cast.fetchBookmarks())
        assertEquals(RemoteState(), cast.state.value)
    }
}
