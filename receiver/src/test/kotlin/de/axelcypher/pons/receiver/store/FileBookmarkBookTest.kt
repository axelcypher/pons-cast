package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.ProtocolException
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileBookmarkBookTest {
    private val dir: File = Files.createTempDirectory("pons-bookmarks").toFile()
    private val file = File(dir, "bookmarks.json")
    private var next = 0

    private fun book() = FileBookmarkBook(file) { "id${next++}" }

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
        book.move("id2", -1)
        book.rename("id0", " Tagesschau ")
        book.remove("id1")
        assertEquals(listOf("Tagesschau", "Rezepte"), book.list().map { it.title })
        assertEquals(6L, book.revision)
        val reopened = book()
        assertEquals(book.list(), reopened.list())
        assertEquals(6L, reopened.revision)
    }

    @Test
    fun `gleiche Adresse ersetzt den Titel und behält Platz und ID`() {
        val book = book()
        book.add("A", "https://a.example.org/")
        book.add("B", "https://b.example.org/")
        book.add("A neu", "https://a.example.org/")
        assertEquals(listOf("id0" to "A neu", "id1" to "B"), book.list().map { it.id to it.title })
    }

    @Test
    fun `Grenzen und Prüfungen`() {
        val book = book()
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("", "https://a.example.org/") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "javascript:alert(1)") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "http://localhost/") })
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("X", "https://example.org/" + "a".repeat(2048)) })
        assertEquals(ErrorCode.NOT_FOUND, code { book.remove("fehlt") })
        repeat(60) { book.add("T$it", "https://example.org/$it") }
        assertEquals(ErrorCode.BAD_REQUEST, code { book.add("zu viel", "https://example.org/x") })
        assertEquals(60, book.list().size)
    }

    @Test
    fun `Budget für die Größe der Liste`() {
        val book = book()
        val long = "https://example.org/" + "b".repeat(1900)
        val error = code { repeat(30) { book.add("T$it", "$long$it") } }
        assertEquals(ErrorCode.BAD_REQUEST, error)
        assertTrue(file.length() <= 40 * 1024)
    }

    @Test
    fun `kaputte Datei wird beiseitegelegt`() {
        file.writeText("{kaputt")
        val book = book()
        assertTrue(book.list().isEmpty())
        assertTrue(File(dir, "bookmarks.json.bad").exists())
        book.add("A", "https://a.example.org/")
        assertEquals(1, book().list().size)
    }
}
