package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.ProtocolException
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileBookmarkBookTest {
    private val dir: File = Files.createTempDirectory("pons-bookmarks").toFile()
    private val file = File(dir, "bookmarks.json")
    private var next = 0

    private fun id(n: Int) = "bookmark-id-%04d".format(n)

    private fun book() = FileBookmarkBook(file) { id(next++) }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun code(block: () -> Unit): ErrorCode =
        try {
            block()
            fail("erwartet ProtocolException")
            error("unerreichbar")
        } catch (e: ProtocolException) {
            e.code
        }

    @Test
    fun `hinzufügen, umbenennen, verschieben, löschen, über Neustart erhalten`() {
        val book = book()
        book.add("Nachrichten", "https://news.example.org/")
        book.add("Wetter", "https://wetter.example.org/")
        book.add("Rezepte", "https://rezepte.example.org/")
        book.move(id(2), -1)
        book.rename(id(0), " Tagesschau ")
        book.remove(id(1))
        assertEquals(listOf("Tagesschau", "Rezepte"), book.list().map { it.title })
        assertEquals(6L, book.snapshot().revision)
        assertEquals(book.list(), book.rows.value)
        val reopened = book()
        assertEquals(book.snapshot(), reopened.snapshot())
    }

    @Test
    fun `Verschieben am Rand ändert nichts und schreibt nicht`() {
        val book = book()
        book.add("A", "https://a.example.org/")
        val before = book.snapshot()
        val modified = file.lastModified()
        file.setLastModified(modified - 10_000)
        book.move(id(0), -1)
        assertSame(before, book.snapshot())
        assertEquals(modified - 10_000, file.lastModified())
    }

    @Test
    fun `Regeln aus dem Protokoll - doppelt, leerer Titel, Grenzen`() {
        val book = book()
        book.add("", "https://www.wetter.example.org/heute")
        assertEquals("wetter.example.org", book.list().single().title)
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("Nochmal", "https://www.wetter.example.org/heute") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "javascript:alert(1)") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "http://localhost/") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "https://example.org/" + "a".repeat(2048)) })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.rename(id(0), "   ") })
        assertEquals(ErrorCode.NOT_FOUND, code { book.remove("fehlt-fehlt-fehlt") })
        book.rename(id(0), "x".repeat(150))
        assertEquals(Bookmarks.MAX_TITLE_LENGTH, book.list().single().title.length)
        repeat(Bookmarks.MAX_ITEMS - 1) { book.add("T$it", "https://example.org/$it") }
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("zu viel", "https://example.org/x") })
        assertEquals(Bookmarks.MAX_ITEMS, book().list().size)
    }

    @Test
    fun `Budget für die Größe der Liste`() {
        val book = book()
        val long = "https://example.org/" + "b".repeat(1900)
        val error = code { repeat(30) { book.add("T$it", "$long$it") } }
        assertEquals(ErrorCode.BAD_REQUEST, error)
        assertTrue(file.length() <= Bookmarks.MAX_SERIALIZED_BYTES + 64)
    }

    @Test
    fun `kaputte oder regelwidrige Datei wird beiseitegelegt`() {
        file.writeText("{kaputt")
        val book = book()
        assertTrue(book.list().isEmpty())
        assertTrue(File(dir, "bookmarks.json.bad").exists())
        book.add("A", "https://a.example.org/")
        assertEquals(1, book().list().size)

        // Gültiges JSON, aber doppelte Kennung: gilt ebenso als kaputt.
        val item = """{"id":"${id(0)}","title":"A","url":"https://a.example.org/"}"""
        file.writeText("""{"version":1,"revision":2,"items":[$item,$item]}""")
        assertTrue(book().list().isEmpty())
        assertTrue(File(dir, "bookmarks.json.bad").readText().contains("revision\":2"))
    }

    @Test
    fun `Datei einer neueren Version bleibt unangetastet`() {
        val text = """{"version":2,"revision":1,"items":[]}"""
        file.writeText(text)
        val book = book()
        assertEquals(ErrorCode.INTERNAL, code { book.add("A", "https://a.example.org/") })
        assertEquals(text, file.readText())
    }
}
