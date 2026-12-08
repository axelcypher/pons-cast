package de.axelcypher.pons.protocol

import org.junit.Test

class ValidationTest {
    private fun ok(command: Command) = Validation.requireValid(command)

    private fun bad(command: Command) = assertCode(ErrorCode.BAD_REQUEST) { Validation.requireValid(command) }

    @Test
    fun `gültige Wiedergabe mit erlaubten Headern`() {
        ok(
            Play(
                url = "https://video.example.org/stream/master.m3u8?token=abc",
                headers = mapOf("Referer" to "https://example.org/", "Cookie" to "a=1; b=2", "User-Agent" to "Mozilla/5.0"),
                mimeType = "application/x-mpegURL",
                title = "Erklärvideo",
                startMs = 5000,
            ),
        )
        ok(Play(url = "http://[2001:db8::1]:8080/a.mp4"))
    }

    @Test
    fun `nur http und https mit Host`() {
        bad(Play(url = "file:///sdcard/a.mp4"))
        bad(Play(url = "content://media/1"))
        bad(Play(url = "javascript:alert(1)"))
        bad(Play(url = "https:///ohne-host"))
        bad(Play(url = "https://example.org/mit leerzeichen"))
    }

    @Test
    fun `keine Adressen des Empfängers selbst`() {
        bad(Play(url = "http://localhost:8080/"))
        bad(Play(url = "http://127.0.0.1/"))
        bad(Play(url = "http://127.1.2.3/"))
        bad(Play(url = "http://[::1]/"))
        bad(Play(url = "http://0.0.0.0/"))
        bad(Play(url = "http://foo.localhost/"))
    }

    @Test
    fun `Header nur aus der Liste, ohne Zeilenumbruch und nicht doppelt`() {
        bad(Play(url = "https://e.org/", headers = mapOf("Host" to "evil")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "a=1\r\nX-Evil: 1")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "a", "cookie" to "b")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "x".repeat(Validation.MAX_HEADER_VALUE + 1))))
    }

    @Test
    fun `Titel, Medientyp und Positionen werden begrenzt`() {
        bad(Play(url = "https://e.org/", title = "a\u0007b"))
        bad(Play(url = "https://e.org/", title = "x".repeat(Validation.MAX_TITLE_LENGTH + 1)))
        bad(Play(url = "https://e.org/", mimeType = "video"))
        bad(Play(url = "https://e.org/", startMs = -1))
        bad(Seek(-5))
        bad(SeekBy(Validation.MAX_SEEK_DELTA_MS + 1))
        ok(SeekBy(-30_000))
        ok(Pause)
    }

    @Test
    fun `Kennungen und Namen`() {
        Validation.requireId("id", "AAAAAAAAAAAAAAAAAAAAAA")
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireId("id", "kurz") }
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireId("id", "AAAAAAAAAAAAAAAA/AAAAA") }
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireName("name", " ") }
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireName("name", "a\nb") }
    }
}
