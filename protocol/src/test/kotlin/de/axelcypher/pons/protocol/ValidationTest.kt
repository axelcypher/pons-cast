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
        bad(Play(url = "http://localhost./"))
        bad(Play(url = "http://LOCALHOST/"))
        bad(Play(url = "http://[::ffff:127.0.0.1]:47610/v1/info"))
        bad(Play(url = "http://[::127.0.0.1]/"))
        bad(Play(url = "http://[0::1]/"))
        bad(Play(url = "http://[::]/"))
        bad(Play(url = "http://0.1.2.3/"))
        bad(Play(url = "http://127.0.0.1./"))
        bad(Play(url = "http://127.0.0.%31/"))
        bad(Play(url = "http://%6c%6f%63%61%6c%68%6f%73%74:47610/"))
        bad(Play(url = "http://127.0.0.\uFF11/"))
        bad(Play(url = "http://\uFF4C\uFF4F\uFF43\uFF41\uFF4C\uFF48\uFF4F\uFF53\uFF54/"))
        bad(Play(url = "http://\uFF11\uFF12\uFF17.0.0.1/"))
        bad(Play(url = "http://localhost\uFF0E/"))
        bad(Play(url = "http://xn--localhost-/"))
        bad(Play(url = "http://127.0.0.xn--1-/"))
        bad(Play(url = "http://xn--0-.xn--0-.xn--0-.xn--0-/"))
        bad(Play(url = "http://x.xn--localhost-/"))
    }

    @Test
    fun `ungewöhnliche IPv4-Schreibweisen werden abgelehnt`() {
        bad(Play(url = "http://127.1/"))
        bad(Play(url = "http://2130706433/"))
        bad(Play(url = "http://0x7f.0.0.1/"))
        bad(Play(url = "http://017.0.0.1/"))
        bad(Play(url = "http://1.2.3.256/"))
    }

    @Test
    fun `Heimnetz und ungewöhnliche Namen sind erlaubt`() {
        ok(Play(url = "http://192.168.1.20:8080/p/token"))
        ok(Play(url = "http://10.0.0.5/a.mp4"))
        ok(Play(url = "https://cdn_01.example.org/video.m3u8"))
        ok(Play(url = "https://münchen.example/a.mp4"))
        ok(Play(url = "https://xn--mnchen-3ya.example/a.mp4"))
        ok(Play(url = "https://1e100.example/a.mp4"))
        ok(Play(url = "https://user:pw@example.org:8443/a.mp4"))
    }

    @Test
    fun `Header nur aus der Liste, ohne Zeilenumbruch und nicht doppelt`() {
        bad(Play(url = "https://e.org/", headers = mapOf("Host" to "evil")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "a=1\r\nX-Evil: 1")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "a", "cookie" to "b")))
        bad(Play(url = "https://e.org/", headers = mapOf("Cookie" to "a=\u0001")))
        bad(Play(url = "https://e.org/", headers = mapOf("User-Agent" to "x\u007f")))
        ok(Play(url = "https://e.org/", headers = mapOf("Accept" to "text/html,\t*/*")))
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
