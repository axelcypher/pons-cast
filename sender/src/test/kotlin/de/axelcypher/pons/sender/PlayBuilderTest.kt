package de.axelcypher.pons.sender

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.sender.cast.PageContext
import de.axelcypher.pons.sender.cast.PlayBuilder
import de.axelcypher.pons.sender.cast.Problems
import de.axelcypher.pons.sender.detect.VideoCandidate
import de.axelcypher.pons.sender.detect.VideoKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlayBuilderTest {
    private val page = PageContext("https://www.example.org/artikel?id=7#teil", "  Ein\u0007 Video  ", "Mozilla/5.0 (Linux; Android 16; wv)")

    private fun candidate(url: String, kind: VideoKind, referer: String? = null) = VideoCandidate(url, kind, fromPage = false, referer = referer, firstSeen = 0)

    @Test
    fun `Play enthält Referer, Origin, Cookie und User-Agent der Seite`() {
        val play = PlayBuilder.build(candidate("https://cdn.example.net/v/master.m3u8", VideoKind.HLS), page, "sid=abc; consent=1", 42_000)
        assertEquals("https://cdn.example.net/v/master.m3u8", play.url)
        assertEquals("https://www.example.org/artikel?id=7", play.headers["Referer"])
        assertEquals("https://www.example.org", play.headers["Origin"])
        assertEquals("sid=abc; consent=1", play.headers["Cookie"])
        assertEquals("Mozilla/5.0 (Linux; Android 16; wv)", play.headers["User-Agent"])
        assertEquals("application/x-mpegURL", play.mimeType)
        assertEquals("Ein Video", play.title)
        assertEquals(42_000L, play.startMs)
    }

    @Test
    fun `Referer des Rahmens hat Vorrang vor der Seite`() {
        val play = PlayBuilder.build(candidate("https://cdn.example.net/a.mp4", VideoKind.PROGRESSIVE, referer = "https://player.example.net:8443/embed/1"), page, null, 0)
        assertEquals("https://player.example.net:8443/embed/1", play.headers["Referer"])
        assertEquals("https://player.example.net:8443", play.headers["Origin"])
        assertFalse(play.headers.containsKey("Cookie"))
        assertEquals("video/mp4", play.mimeType)
    }

    @Test
    fun `zu langes Cookie fällt weg, Rest bleibt gültig`() {
        val play = PlayBuilder.build(candidate("https://cdn.example.net/a.webm", VideoKind.PROGRESSIVE), page, "c=" + "x".repeat(Validation.MAX_HEADER_VALUE), 0)
        assertFalse(play.headers.containsKey("Cookie"))
        assertEquals("video/webm", play.mimeType)
        val crlf = PlayBuilder.build(candidate("https://cdn.example.net/a.mp4", VideoKind.PROGRESSIVE), page, "a=1\r\nX: y", 0)
        assertFalse(crlf.headers.containsKey("Cookie"))
    }

    @Test
    fun `Titel und Startposition werden begrenzt`() {
        val long = page.copy(title = "t".repeat(500))
        val play = PlayBuilder.build(candidate("https://cdn.example.net/a", VideoKind.GUESS), long, null, -5)
        assertEquals(Validation.MAX_TITLE_LENGTH, play.title?.length)
        assertEquals(0L, play.startMs)
        assertNull(play.mimeType)
        assertNull(PlayBuilder.cleanTitle(" \u0000 "))
        assertEquals(Validation.MAX_POSITION_MS, PlayBuilder.build(candidate("https://cdn.example.net/a.mp4", VideoKind.PROGRESSIVE), page, null, Long.MAX_VALUE).startMs)
    }

    @Test
    fun `ungültige Video-Adresse wirft BAD_REQUEST`() {
        try {
            PlayBuilder.build(candidate("http://127.0.0.1/a.mp4", VideoKind.PROGRESSIVE), page, null, 0)
            fail("erwartet ProtocolException")
        } catch (e: ProtocolException) {
            assertEquals(ErrorCode.BAD_REQUEST, e.code)
            assertTrue(Problems.of(e).isNotBlank())
        }
    }

    @Test
    fun `Origin nur für http und https`() {
        assertEquals("https://example.org", PlayBuilder.originOf("https://user@Example.org/x"))
        assertNull(PlayBuilder.originOf("ftp://example.org/x"))
        assertNull(PlayBuilder.originOf("kaputt url"))
    }

    @Test
    fun `YouTube-Start aus dem Player, sonst aus dem Link`() {
        val link = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=90"
        assertEquals(42_000L, PlayBuilder.youTubeStartMs(link, 42_000))
        assertEquals(90_000L, PlayBuilder.youTubeStartMs(link, null))
        // An den Anfang gespult: 0 gilt, nicht die Zeit im Link.
        assertEquals(0L, PlayBuilder.youTubeStartMs(link, 0))
        assertEquals(0L, PlayBuilder.youTubeStartMs("https://www.youtube.com/watch?v=dQw4w9WgXcQ", null))
        assertEquals(Validation.MAX_POSITION_MS, PlayBuilder.youTubeStartMs(link, Long.MAX_VALUE))
    }
}
