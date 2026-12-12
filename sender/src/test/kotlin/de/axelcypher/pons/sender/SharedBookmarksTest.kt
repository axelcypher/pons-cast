package de.axelcypher.pons.sender

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.sender.cast.BookmarkFetch
import de.axelcypher.pons.sender.cast.SharedBookmarksController
import de.axelcypher.pons.sender.cast.SharedBookmarksState
import de.axelcypher.pons.sender.ui.homeHint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SharedBookmarksTest {
    private val tvA = "A".repeat(22)
    private val tvB = "B".repeat(22)
    private val news = SharedBookmark("NNNNNNNNNNNNNNNN", "Nachrichten", "https://news.example.org/")
    private val shop = SharedBookmark("SSSSSSSSSSSSSSSS", "Einkaufen", "https://shop.example.org/")

    private class Fixture(var result: BookmarkFetch, var saved: String? = null) {
        var fetches = 0
        var saves = 0
        var now = 1_000_000L

        fun TestScope.controller() = SharedBookmarksController(
            fetch = { fetches++; result },
            load = { saved },
            save = { saves++; saved = it },
            scope = this,
            clock = { now },
        )
    }

    @Test
    fun `merkt sich die Liste je Fernseher und zeigt sie nur für diesen`() = runTest {
        val f = Fixture(BookmarkFetch.Loaded(tvA, Bookmarks(1, listOf(news, shop))))
        val shared = with(f) { controller() }
        shared.refresh(tvA)
        advanceUntilIdle()
        f.result = BookmarkFetch.Loaded(tvB, Bookmarks(1, listOf(shop)))
        shared.refresh(tvB)
        advanceUntilIdle()
        assertEquals(listOf(news, shop), shared.state.value.itemsFor(tvA))
        assertEquals(listOf(shop), shared.state.value.itemsFor(tvB))
        assertEquals(emptyList<SharedBookmark>(), shared.state.value.itemsFor(null))

        // Neustart der App: die gemerkten Listen sind sofort da, auch wenn der Fernseher aus ist.
        val restarted = Fixture(BookmarkFetch.Unavailable, f.saved)
        val again = with(restarted) { controller() }
        assertEquals(listOf(news, shop), again.state.value.itemsFor(tvA))
        again.refresh(tvA)
        advanceUntilIdle()
        assertEquals(listOf(news, shop), again.state.value.itemsFor(tvA))
        assertEquals(0, restarted.saves)

        // Fernseher entfernt: seine Liste ist weg, die des anderen bleibt.
        again.forget(tvA)
        assertEquals(emptyList<SharedBookmark>(), again.state.value.itemsFor(tvA))
        assertEquals(listOf(shop), SharedBookmarksState.decode(restarted.saved).itemsFor(tvB))
        assertEquals(emptyList<SharedBookmark>(), SharedBookmarksState.decode(restarted.saved).itemsFor(tvA))
    }

    @Test
    fun `fragt nach Erfolg frühestens nach 30 Sekunden wieder, nach Fehler nach 10`() = runTest {
        val f = Fixture(BookmarkFetch.Unavailable)
        val shared = with(f) { controller() }
        shared.refresh(tvA)
        advanceUntilIdle()
        f.now += SharedBookmarksController.RETRY_INTERVAL_MS - 1
        assertNull(shared.refresh(tvA))
        f.now += 1
        shared.refresh(tvA)
        advanceUntilIdle()
        assertEquals(2, f.fetches)

        f.result = BookmarkFetch.Loaded(tvA, Bookmarks(1, listOf(news)))
        f.now += SharedBookmarksController.RETRY_INTERVAL_MS
        shared.refresh(tvA)
        advanceUntilIdle()
        assertEquals(3, f.fetches)
        f.now += SharedBookmarksController.MIN_INTERVAL_MS - 1
        assertNull(shared.refresh(tvA))
        // Ein anderer Fernseher wird sofort gefragt.
        f.result = BookmarkFetch.Loaded(tvB, Bookmarks(1, listOf(shop)))
        shared.refresh(tvB)
        advanceUntilIdle()
        assertEquals(4, f.fetches)
        assertEquals(listOf(shop), shared.state.value.itemsFor(tvB))
        f.now += SharedBookmarksController.MIN_INTERVAL_MS
        shared.refresh(tvB)
        advanceUntilIdle()
        assertEquals(5, f.fetches)
        assertNull(shared.refresh(null))
        assertEquals(5, f.fetches)
    }

    @Test
    fun `älterer Fernseher ohne Lesezeichen leert die Liste, unverändertes wird nicht neu gespeichert`() = runTest {
        val f = Fixture(BookmarkFetch.Loaded(tvA, Bookmarks(1, listOf(news))))
        val shared = with(f) { controller() }
        shared.refresh(tvA)
        advanceUntilIdle()
        f.now += SharedBookmarksController.MIN_INTERVAL_MS
        shared.refresh(tvA)
        advanceUntilIdle()
        assertEquals(1, f.saves)

        f.result = BookmarkFetch.Unsupported(tvA)
        f.now += SharedBookmarksController.MIN_INTERVAL_MS
        shared.refresh(tvA)
        advanceUntilIdle()
        assertEquals(emptyList<SharedBookmark>(), shared.state.value.itemsFor(tvA))
        assertEquals(2, f.saves)
    }

    @Test
    fun `der Zwischenspeicher verträgt Unsinn und lässt ungültige Einträge weg`() {
        assertEquals(SharedBookmarksState(), SharedBookmarksState.decode(null))
        assertEquals(SharedBookmarksState(), SharedBookmarksState.decode("kein json"))
        assertEquals(SharedBookmarksState(), SharedBookmarksState.decode("""{"lists":"falsch"}"""))
        val text = SharedBookmarksState.encode(
            SharedBookmarksState(
                mapOf(
                    tvA to listOf(news, SharedBookmark("kurz", "Kaputt", "https://x.example.org/"), news.copy(title = "Doppelt")),
                    "keine kennung" to listOf(shop),
                ),
            ),
        )
        assertEquals(SharedBookmarksState(mapOf(tvA to listOf(news))), SharedBookmarksState.decode(text))
    }

    @Test
    fun `der Hinweis passt zu dem, was auf der Startseite steht`() {
        assertTrue(homeHint(hasShared = false, hasOwn = false).contains("Stern"))
        assertTrue(homeHint(hasShared = true, hasOwn = true).contains("lange drücken"))
        assertNotEquals(homeHint(hasShared = true, hasOwn = false), homeHint(hasShared = true, hasOwn = true))
    }
}
