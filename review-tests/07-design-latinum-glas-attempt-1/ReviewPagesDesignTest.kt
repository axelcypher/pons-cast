package de.axelcypher.pons.receiver.web

import de.axelcypher.pons.protocol.SharedBookmark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review 07, Versuch 1: Die Lesezeichen-Seite im neuen Look hält die CSP (keine Skripte, kein
 * Inline-Stil, keine externen Quellen) und das Escaping ein; keine alten Farben im CSS.
 * Zum Ausführen nach receiver/src/test/kotlin/de/axelcypher/pons/receiver/web/ kopieren.
 */
class ReviewPagesDesignTest {
    private val evil = "\"><script>alert(1)</script><svg onload=x>"

    private fun allPages(): List<String> {
        val rows = listOf(SharedBookmark("id1", evil, "https://example.org/$evil"), SharedBookmark("id2", "B", "https://example.org/b"))
        return listOf(
            Pages.login("tok", Notice(evil, isError = true)),
            Pages.login("tok", null),
            Pages.list(rows, 50, "tok", Notice(evil, isError = false)),
            Pages.message(evil, evil, "/"),
        )
    }

    @Test
    fun `keine Skripte, kein Inline-Stil, keine externen Quellen`() {
        for (html in allPages()) {
            assertFalse(html, html.contains("<script"))
            assertFalse(html, Regex("""<[^>]*\sstyle\s*=""").containsMatchIn(html))
            assertFalse(html, html.contains("<svg onload") || html.contains("\"><script"))
            assertFalse(html, html.contains("http://") || html.contains("//fonts"))
        }
    }

    @Test
    fun `CSS ohne alte Farben und ohne externe Schriften`() {
        val css = Pages.CSS.lowercase()
        for (old in listOf("7c5cff", "b9a8ff", "121216", "ececf1", "1d1d24", "8a2d3b")) assertFalse(old, css.contains(old))
        assertFalse(css.contains("@import") || css.contains("url("))
        assertTrue(css.contains("#161616"))
    }
}
