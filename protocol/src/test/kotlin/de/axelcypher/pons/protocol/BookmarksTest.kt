package de.axelcypher.pons.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class BookmarksTest {
    private val random = SecureRandom()
    private val newId = { Ids.generate(random) }

    private fun list(vararg urls: String): Bookmarks =
        urls.fold(Bookmarks.EMPTY) { acc, url -> acc.add("", url, newId) }

    @Test
    fun `Befehl und Antwort tragen den Typ bookmarks`() {
        assertEquals("""{"type":"bookmarks"}""", Protocol.json.encodeToString(Command.serializer(), GetBookmarks))
        val reply = Bookmarks(3, listOf(SharedBookmark("AAAAAAAAAAAAAAAA", "Mediathek", "https://example.org/")))
        val json = Protocol.json.encodeToString(Reply.serializer(), reply)
        assertEquals(
            """{"type":"bookmarks","revision":3,"items":[{"id":"AAAAAAAAAAAAAAAA","title":"Mediathek","url":"https://example.org/"}]}""",
            json,
        )
        assertEquals(reply, Protocol.json.decodeFromString(Reply.serializer(), json))
        // Neuere Fernseher dürfen Felder ergänzen.
        assertEquals(
            Bookmarks(1),
            Protocol.json.decodeFromString(Reply.serializer(), """{"type":"bookmarks","revision":1,"neu":true}"""),
        )
    }

    @Test
    fun `GetBookmarks ist ein gültiger Befehl`() {
        Validation.requireValid(GetBookmarks)
    }

    @Test
    fun `Anlegen, Umbenennen, Verschieben und Entfernen zählen die Revision hoch`() {
        val one = Bookmarks.EMPTY.add("Nachrichten", "https://news.example.org/", newId)
        assertEquals(1, one.revision)
        val two = one.add("", "https://www.example.org/start", newId)
        assertEquals(listOf("Nachrichten", "example.org"), two.items.map { it.title })

        val renamed = two.rename(two.items[1].id, "  Mein\tBeispiel \n ")
        assertEquals("Mein Beispiel", renamed.items[1].title)
        assertEquals(two.items[1].id, renamed.items[1].id)
        assertEquals(3, renamed.revision)

        val moved = renamed.move(renamed.items[1].id, -1)
        assertEquals(listOf("Mein Beispiel", "Nachrichten"), moved.items.map { it.title })
        assertEquals(4, moved.revision)

        val removed = moved.remove(moved.items[0].id)
        assertEquals(listOf("Nachrichten"), removed.items.map { it.title })
        assertEquals(5, removed.revision)
    }

    @Test
    fun `Verschieben bleibt am Rand und ändert ohne Wirkung nichts`() {
        val bookmarks = list("https://a.example.org/", "https://b.example.org/", "https://c.example.org/")
        val first = bookmarks.items[0].id
        assertSame(bookmarks, bookmarks.move(first, -1))
        assertSame(bookmarks, bookmarks.move(first, 0))
        val last = bookmarks.move(first, Int.MAX_VALUE)
        assertEquals(listOf("b.example.org", "c.example.org", "a.example.org"), last.items.map { it.title })
        val back = last.move(first, Int.MIN_VALUE)
        assertEquals(bookmarks.items, back.items)
    }

    @Test
    fun `unbekannte Kennung meldet NOT_FOUND`() {
        val bookmarks = list("https://example.org/")
        assertCode(ErrorCode.NOT_FOUND) { bookmarks.rename("BBBBBBBBBBBBBBBB", "x") }
        assertCode(ErrorCode.NOT_FOUND) { bookmarks.remove("BBBBBBBBBBBBBBBB") }
        assertCode(ErrorCode.NOT_FOUND) { bookmarks.move("BBBBBBBBBBBBBBBB", 1) }
    }

    @Test
    fun `ungültige Adressen und Titel werden abgelehnt`() {
        val bookmarks = list("https://example.org/")
        listOf(
            "ftp://example.org/",
            "https://localhost/",
            "http://127.0.0.1:8080/",
            "https://user:geheim@example.org/",
            "https://example.org@evil.example.net/",
            "https://example.org/" + "a".repeat(Bookmarks.MAX_URL_LENGTH),
            "keine adresse",
        ).forEach { url ->
            assertCode(ErrorCode.BAD_REQUEST) { bookmarks.add("Titel", url, newId) }
        }
        assertCode(ErrorCode.BAD_REQUEST) { bookmarks.add("Doppelt", " https://example.org/ ", newId) }
        assertCode(ErrorCode.BAD_REQUEST) { bookmarks.rename(bookmarks.items[0].id, " \t ") }
    }

    @Test
    fun `Titel werden bereinigt und ohne geteiltes Zeichenpaar gekürzt`() {
        assertEquals("a b c", Bookmarks.cleanTitle(" a\u0000b \r\n c "))
        val long = "x".repeat(Bookmarks.MAX_TITLE_LENGTH - 1) + "😀" + "y"
        val cut = Bookmarks.cleanTitle(long)
        assertEquals("x".repeat(Bookmarks.MAX_TITLE_LENGTH - 1), cut)
        val added = Bookmarks.EMPTY.add("z".repeat(500), "https://example.org/", newId)
        assertEquals(Bookmarks.MAX_TITLE_LENGTH, added.items[0].title.length)
    }

    @Test
    fun `eine vergebene Kennung wird neu gezogen`() {
        val taken = Ids.generate(random)
        val fresh = Ids.generate(random)
        val first = Bookmarks.EMPTY.add("A", "https://a.example.org/", { taken })
        val ids = ArrayDeque(listOf(taken, taken, fresh))
        val second = first.add("B", "https://b.example.org/", { ids.removeFirst() })
        assertEquals(listOf(taken, fresh), second.items.map { it.id })
        assertCode(ErrorCode.INTERNAL) { first.add("C", "https://c.example.org/", { taken }) }
        // Eine ungültige Kennung ist ein Fehler des Fernsehers, kein Eingabefehler.
        val bad = ArrayDeque(listOf("kurz", fresh))
        assertEquals(fresh, Bookmarks.EMPTY.add("D", "https://d.example.org/", { bad.removeFirst() }).items[0].id)
        assertCode(ErrorCode.INTERNAL) { Bookmarks.EMPTY.add("E", "https://e.example.org/", { "kurz" }) }
    }

    @Test
    fun `unsichtbare Formatzeichen fallen weg, Umlaut-Domains werden lesbar`() {
        assertEquals("evil.txt", Bookmarks.cleanTitle("\u202Eevil\u200B.txt\u2066"))
        val bookmarks = Bookmarks.EMPTY.add("", "https://www.xn--mller-kva.example/", newId)
        assertEquals("müller.example", bookmarks.items[0].title)
        val good = bookmarks.items[0]
        assertCode(ErrorCode.BAD_REQUEST) { Bookmarks.requireValid(bookmarks.copy(items = listOf(good.copy(title = "a\u202Eb")))) }
    }

    @Test
    fun `die Liste ist nach 60 Einträgen voll`() {
        val full = (1..Bookmarks.MAX_ITEMS).fold(Bookmarks.EMPTY) { acc, i -> acc.add("", "https://example.org/$i", newId) }
        assertEquals(Bookmarks.MAX_ITEMS, full.items.size)
        assertCode(ErrorCode.BAD_REQUEST) { full.add("", "https://example.org/neu", newId) }
        Bookmarks.requireValid(full)
    }

    /** Füllt die Liste mit langen Einträgen (Titel aus Umlauten, also 2 Bytes je Zeichen), bis sie voll ist. */
    private fun largestList(): Bookmarks {
        var bookmarks = Bookmarks.EMPTY
        var i = 0
        while (true) {
            bookmarks = try {
                bookmarks.add("Ü".repeat(Bookmarks.MAX_TITLE_LENGTH), "https://example.org/${i++}/" + "a".repeat(1900), newId)
            } catch (e: ProtocolException) {
                assertEquals(ErrorCode.BAD_REQUEST, e.code)
                return bookmarks
            }
        }
    }

    @Test
    fun `die Liste ist voll, bevor sie als JSON zu groß würde`() {
        val bookmarks = largestList()
        assertTrue(bookmarks.items.size < Bookmarks.MAX_ITEMS)
        val size = Protocol.json.encodeToString(Reply.serializer(), bookmarks).toByteArray(Charsets.UTF_8).size
        assertTrue("Größe $size", size <= Bookmarks.MAX_SERIALIZED_BYTES)
        Bookmarks.requireValid(bookmarks)
        // Kürzer machen geht immer, auch bei voller Liste.
        assertEquals("kurz", bookmarks.rename(bookmarks.items[0].id, "kurz").items[0].title)
    }

    @Test
    fun `die größte Liste passt verschlüsselt unter die Körpergrenze`() {
        val bookmarks = largestList()
        val setup = Setup(handler = CommandHandler { _, _ -> bookmarks })
        val receiver = setup.pair()
        assertEquals(bookmarks, setup.sender.send(receiver, GetBookmarks))
        assertTrue(checkNotNull(setup.lastResponse).body.size <= Protocol.MAX_BODY_BYTES)
    }

    @Test
    fun `requireValid lehnt beschädigte Listen ab`() {
        val ok = list("https://a.example.org/", "https://b.example.org/")
        Bookmarks.requireValid(ok)
        val a = ok.items[0]
        listOf(
            ok.copy(revision = -1),
            ok.copy(items = listOf(a, a.copy(url = "https://c.example.org/"))),
            ok.copy(items = listOf(a, a.copy(id = "CCCCCCCCCCCCCCCC"))),
            ok.copy(items = listOf(a.copy(id = "kurz"))),
            ok.copy(items = listOf(a.copy(title = ""))),
            ok.copy(items = listOf(a.copy(title = "a\nb"))),
            ok.copy(items = listOf(a.copy(url = "javascript:alert(1)"))),
        ).forEach { broken -> assertCode(ErrorCode.BAD_REQUEST) { Bookmarks.requireValid(broken) } }
    }

    @Test
    fun `usableItems lässt ungültige und doppelte Einträge weg`() {
        val good = SharedBookmark("AAAAAAAAAAAAAAAA", "Gut", "https://example.org/")
        val bookmarks = Bookmarks(
            7,
            listOf(
                good,
                good.copy(title = "Gleiche Kennung", url = "https://other.example.org/"),
                good.copy(id = "BBBBBBBBBBBBBBBB", title = "Gleiche Adresse"),
                SharedBookmark("CCCCCCCCCCCCCCCC", "Lokal", "http://localhost/"),
                SharedBookmark("DDDDDDDDDDDDDDDD", "", "https://d.example.org/"),
                SharedBookmark("EEEEEEEEEEEEEEEE", "Zweiter", "https://e.example.org/"),
                // Die Kennung des verworfenen Eintrags mit doppelter Adresse bleibt frei.
                SharedBookmark("BBBBBBBBBBBBBBBB", "Dritter", "https://b.example.org/"),
            ),
        )
        assertEquals(listOf("Gut", "Zweiter", "Dritter"), bookmarks.usableItems().map { it.title })
    }
}
