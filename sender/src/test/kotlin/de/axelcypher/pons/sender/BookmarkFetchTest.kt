package de.axelcypher.pons.sender

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.CommandHandler
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.GetBookmarks
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.protocol.Transport
import de.axelcypher.pons.sender.cast.BookmarkFetch
import de.axelcypher.pons.sender.cast.CastController
import de.axelcypher.pons.sender.cast.FoundReceiver
import de.axelcypher.pons.sender.cast.ReceiverLocator
import de.axelcypher.pons.sender.cast.RemoteState
import de.axelcypher.pons.sender.cast.SharedBookmarksController
import de.axelcypher.pons.sender.cast.TransportFactory
import de.axelcypher.pons.sender.store.Bookmark
import de.axelcypher.pons.sender.ui.ownWithoutShared
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Abfrage der gemeinsamen Lesezeichen gegen eine echte Engine (übernommen aus Review 05, Versuch 1). */
@OptIn(ExperimentalCoroutinesApi::class)
class BookmarkFetchTest {
    private val random = SecureRandom()
    private val senderIdentity = SenderIdentity(Ids.generate(random), "Tablet")
    private val list = Bookmarks(1, listOf(SharedBookmark("AAAAAAAAAAAAAAAA", "Mediathek", "https://example.org/")))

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

    private val store = MemoryStore()
    private val identity = ReceiverIdentity(Ids.generate(random), "Wohnzimmer", "0.1.0 (build 1)")
    private val engine = ReceiverEngine(identity, store, CommandHandler { _, command -> if (command == GetBookmarks) list else Done })
    private val found = FoundReceiver(identity.id, identity.name, InetAddress.getByName("192.0.2.30"), 47_610)
    private val transports = TransportFactory { Transport { engine.handle(it) } }

    private fun pair(): de.axelcypher.pons.protocol.PairedReceiver {
        val client = SenderClient(senderIdentity, transports.create(found))
        val pin = engine.openPairing()
        return client.confirmPairing(client.startPairing(), pin)
    }

    @Test
    fun `Fernseher hat das Tablet vergessen - Abfrage still nicht erreichbar, ohne neue Suche`() = runTest {
        val receiver = pair()
        var fresh = 0
        val cast = CastController(
            senderIdentity, { receiver }, ReceiverLocator { _, f -> if (f) fresh++; found }, transports, null, this,
            StandardTestDispatcher(testScheduler),
        )
        assertEquals(BookmarkFetch.Loaded(receiver.id, list), cast.fetchBookmarks())
        store.map.clear()
        assertEquals(BookmarkFetch.Unavailable, cast.fetchBookmarks())
        assertEquals(0, fresh)
        assertEquals(RemoteState(), cast.state.value)
    }

    @Test
    fun `Abfrage wartet nicht auf einen laufenden Befehl`() = runTest {
        val receiver = pair()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        // Der erste Aufruf (vom Befehl unter der Sperre) hängt, bis das Tor aufgeht.
        val locator = ReceiverLocator { _, _ -> if (calls++ == 0) gate.await(); found }
        val cast = CastController(senderIdentity, { receiver }, locator, transports, null, this, StandardTestDispatcher(testScheduler))
        val play = cast.play(Play("https://example.org/v.mp4"))
        runCurrent()
        assertTrue(play.isActive)
        assertEquals(BookmarkFetch.Loaded(receiver.id, list), cast.fetchBookmarks())
        assertTrue(play.isActive)
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(play.isActive)
    }

    @Test
    fun `Wechsel des Fernsehers bricht die laufende Abfrage ab`() = runTest {
        val tvA = "A".repeat(22)
        val tvB = "B".repeat(22)
        var fetches = 0
        var next: BookmarkFetch = BookmarkFetch.Loaded(tvA, list)
        val shared = SharedBookmarksController({ fetches++; next }, { null }, { }, this, { 1_000_000L })
        shared.refresh(tvA)
        next = BookmarkFetch.Loaded(tvB, list)
        shared.refresh(tvB)
        advanceUntilIdle()
        assertEquals(1, fetches)
        assertEquals(emptyList<SharedBookmark>(), shared.state.value.itemsFor(tvA))
        assertEquals(list.items, shared.state.value.itemsFor(tvB))
    }

    @Test
    fun `nach dem Entfernen schreibt eine laufende Abfrage die Liste nicht zurück`() = runTest {
        val tvA = "A".repeat(22)
        var saved: String? = null
        val shared = SharedBookmarksController({ BookmarkFetch.Loaded(tvA, list) }, { saved }, { saved = it }, this, { 1_000_000L })
        shared.refresh(tvA)
        shared.forget(tvA)
        shared.refresh(null) // einziger Fernseher entfernt: keine Auswahl mehr
        advanceUntilIdle()
        assertEquals(emptyList<SharedBookmark>(), shared.state.value.itemsFor(tvA))
        assertFalse(saved.orEmpty().contains(tvA))
    }

    @Test
    fun `cancel bricht die laufende Abfrage ab, die nächste fragt erneut`() = runTest {
        val tvA = "A".repeat(22)
        var fetches = 0
        val shared = SharedBookmarksController({ fetches++; BookmarkFetch.Loaded(tvA, list) }, { null }, { }, this, { 1_000_000L })
        shared.refresh(tvA)
        shared.cancel()
        advanceUntilIdle()
        assertEquals(emptyList<SharedBookmark>(), shared.state.value.itemsFor(tvA))
        shared.refresh(tvA)
        advanceUntilIdle()
        assertEquals(1, fetches)
        assertEquals(list.items, shared.state.value.itemsFor(tvA))
    }

    @Test
    fun `eigene Lesezeichen mit derselben Adresse wie vom Fernseher erscheinen nur einmal`() {
        val own = listOf(Bookmark("Meins", "https://example.org/"), Bookmark("Anderes", "https://other.example.org/"))
        assertEquals(listOf(Bookmark("Anderes", "https://other.example.org/")), ownWithoutShared(own, list.items))
        assertEquals(own, ownWithoutShared(own, emptyList()))
    }
}
