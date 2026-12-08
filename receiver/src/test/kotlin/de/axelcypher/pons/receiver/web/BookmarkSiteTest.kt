package de.axelcypher.pons.receiver.web

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.receiver.server.RawRequest
import de.axelcypher.pons.receiver.server.RawResponse
import java.net.InetAddress
import java.net.URLEncoder
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkSiteTest {
    /** Einfache Liste mit kleiner Grenze (3); die echten Regeln prüft `FileBookmarkBookTest`. */
    private class FakeBook : BookmarkBook {
        val rows = mutableListOf<SharedBookmark>()
        private var next = 0
        override val limit = 3

        override fun list() = rows.toList()

        override fun add(title: String, url: String) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) throw ProtocolException(ErrorCode.BAD_REQUEST, "Nur http- und https-Adressen")
            if (rows.size >= limit) throw ProtocolException(ErrorCode.BAD_REQUEST, "Lesezeichen-Liste ist voll")
            rows += SharedBookmark("id${next++}", title, url)
        }

        override fun rename(id: String, title: String) {
            val i = index(id)
            rows[i] = rows[i].copy(title = title)
        }

        override fun remove(id: String) {
            rows.removeAt(index(id))
        }

        override fun move(id: String, delta: Int) {
            val i = index(id)
            val row = rows.removeAt(i)
            rows.add((i + delta).coerceIn(0, rows.size), row)
        }

        private fun index(id: String) = rows.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: throw ProtocolException(ErrorCode.NOT_FOUND, "Unbekanntes Lesezeichen")
    }

    private var now = 1_000_000L
    private val book = FakeBook()
    private var code = "ABCDEFGHJK"
    private val home: InetAddress = InetAddress.getByName("192.168.1.20")
    private val site = BookmarkSite(book, { code }, { now }, SecureRandom())

    private fun request(
        method: String,
        path: String,
        cookies: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        remote: InetAddress? = home,
        extra: Map<String, String> = emptyMap(),
    ): RawResponse {
        val headers = LinkedHashMap<String, String>()
        headers["host"] = "192.168.1.5:47611"
        if (cookies.isNotEmpty()) headers["cookie"] = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val body = form?.entries?.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }?.toByteArray() ?: ByteArray(0)
        if (form != null) headers["content-type"] = "application/x-www-form-urlencoded"
        headers.putAll(extra)
        return site.handle(RawRequest(method, path, "", headers, body, remote))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun RawResponse.text() = body.toString(Charsets.UTF_8)

    private fun RawResponse.header(name: String) = headers.firstOrNull { it.first.equals(name, true) }?.second

    private fun RawResponse.cookie(name: String): String? =
        headers.filter { it.first == "Set-Cookie" }.map { it.second }.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.substringBefore(';')

    private fun hidden(html: String, name: String): String =
        Regex("""name="$name" value="([^"]*)"""").find(html)?.groupValues?.get(1) ?: error("Feld $name fehlt")

    /** Meldet an und liefert Sitzungs-Cookie und CSRF-Token. */
    private fun login(): Pair<String, String> {
        val page = request("GET", "/")
        val token = page.cookie(BookmarkSite.LOGIN_COOKIE)!!
        val done = request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to token), mapOf("token" to token, "code" to "abcde-fghjk"))
        assertEquals(303, done.status)
        val session = done.cookie(BookmarkSite.SESSION_COOKIE)!!
        val list = request("GET", "/", mapOf(BookmarkSite.SESSION_COOKIE to session))
        return session to hidden(list.text(), "csrf")
    }

    @Test
    fun `fremde Adressen sehen nichts`() {
        val outside = request("GET", "/", remote = InetAddress.getByName("203.0.113.7"))
        assertEquals(403, outside.status)
        assertFalse(outside.text().contains("form"))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getByName("10.1.2.3")))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getByName("172.20.0.1")))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getByName("fd12:3456::1")))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getLoopbackAddress()))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getByName("100.64.0.1")))
        assertTrue(ClientPolicy.isAllowed(InetAddress.getByName("100.127.255.254")))
        assertFalse(ClientPolicy.isAllowed(InetAddress.getByName("100.128.0.1")))
        assertFalse(ClientPolicy.isAllowed(InetAddress.getByName("172.32.0.1")))
        assertFalse(ClientPolicy.isAllowed(InetAddress.getByName("2001:db8::1")))
        assertFalse(ClientPolicy.isAllowed(null))
    }

    @Test
    fun `ohne Anmeldung nur das Anmeldeformular, mit Sicherheits-Headern`() {
        val page = request("GET", "/")
        assertEquals(200, page.status)
        assertTrue(page.text().contains("action=\"/login\""))
        assertFalse(page.text().contains("action=\"/add\""))
        assertTrue(page.header("Content-Security-Policy")!!.contains("default-src 'none'"))
        assertEquals("DENY", page.header("X-Frame-Options"))
        val cookie = page.headers.first { it.first == "Set-Cookie" }.second
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"))
    }

    @Test
    fun `Anmeldung mit Code in beliebiger Schreibweise, danach Liste`() {
        val (session, csrf) = login()
        assertEquals(32, csrf.length)
        val list = request("GET", "/", mapOf(BookmarkSite.SESSION_COOKIE to session))
        assertTrue(list.text().contains("action=\"/add\""))
        assertTrue(list.text().contains("0 von 3"))
    }

    @Test
    fun `Anmeldung ohne passendes Formular-Token scheitert`() {
        val page = request("GET", "/")
        val token = page.cookie(BookmarkSite.LOGIN_COOKIE)!!
        val forged = request("POST", "/login", emptyMap(), mapOf("token" to token, "code" to code))
        assertEquals(400, forged.status)
        assertNull(forged.cookie(BookmarkSite.SESSION_COOKIE))
    }

    @Test
    fun `nach fünf Fehlversuchen gesperrt, auch mit richtigem Code, nach 15 Minuten wieder frei`() {
        repeat(5) {
            val token = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
            val wrong = request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to token), mapOf("token" to token, "code" to "XXXXXXXXXX"))
            assertTrue(wrong.status == 401 || wrong.status == 429)
        }
        val token = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
        val locked = request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to token), mapOf("token" to token, "code" to code))
        assertEquals(429, locked.status)
        assertTrue(locked.text().contains("Zu viele Fehlversuche. Bitte in 15 Minuten"))
        // Andere Adresse ist nicht betroffen.
        val other = InetAddress.getByName("192.168.1.21")
        val t2 = request("GET", "/", remote = other).cookie(BookmarkSite.LOGIN_COOKIE)!!
        assertEquals(303, request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to t2), mapOf("token" to t2, "code" to code), remote = other).status)
        now += 15 * 60_000L + 1
        val t3 = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
        assertEquals(303, request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to t3), mapOf("token" to t3, "code" to code)).status)
    }

    @Test
    fun `Gesamtbremse greift bei Versuchen von vielen Adressen`() {
        val throttle = LoginThrottle({ now }, perClient = 5, overall = 20)
        repeat(20) { throttle.failure("10.0.0.$it") }
        assertNotNull(throttle.lockedUntil("10.0.1.1"))
        now += 15 * 60_000L + 1
        assertNull(throttle.lockedUntil("10.0.1.1"))
    }

    @Test
    fun `Hinzufügen, Umbenennen, Verschieben, Löschen`() {
        val (session, csrf) = login()
        val cookies = mapOf(BookmarkSite.SESSION_COOKIE to session)
        assertEquals(303, request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "Nachrichten", "url" to "https://news.example.org/")).status)
        request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "Wetter", "url" to "https://wetter.example.org/"))
        assertEquals(listOf("Nachrichten", "Wetter"), book.rows.map { it.title })
        request("POST", "/move", cookies, mapOf("csrf" to csrf, "id" to "id1", "delta" to "-1"))
        assertEquals(listOf("Wetter", "Nachrichten"), book.rows.map { it.title })
        request("POST", "/rename", cookies, mapOf("csrf" to csrf, "id" to "id0", "title" to "Tagesschau"))
        request("POST", "/remove", cookies, mapOf("csrf" to csrf, "id" to "id1"))
        assertEquals(listOf("Tagesschau"), book.rows.map { it.title })
        val page = request("GET", "/", cookies).text()
        assertTrue(page.contains("Gelöscht."))
        // Hinweis nur einmal.
        assertFalse(request("GET", "/", cookies).text().contains("Gelöscht."))
    }

    @Test
    fun `Fehler der Liste erscheinen als Hinweis`() {
        val (session, csrf) = login()
        val cookies = mapOf(BookmarkSite.SESSION_COOKIE to session)
        request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "Böse", "url" to "javascript:alert(1)"))
        assertTrue(book.rows.isEmpty())
        assertTrue(request("GET", "/", cookies).text().contains("Nur http- und https-Adressen"))
    }

    @Test
    fun `ohne CSRF-Token oder mit fremder Herkunft wird nichts geändert`() {
        val (session, csrf) = login()
        val cookies = mapOf(BookmarkSite.SESSION_COOKIE to session)
        request("POST", "/add", cookies, mapOf("title" to "A", "url" to "https://a.example.org/"))
        request("POST", "/add", cookies, mapOf("csrf" to "0".repeat(32), "title" to "A", "url" to "https://a.example.org/"))
        val foreign = request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "A", "url" to "https://a.example.org/"), extra = mapOf("origin" to "http://evil.example"))
        assertEquals(403, foreign.status)
        val crossSite = request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "A", "url" to "https://a.example.org/"), extra = mapOf("sec-fetch-site" to "cross-site"))
        assertEquals(403, crossSite.status)
        assertTrue(book.rows.isEmpty())
        val nullOrigin = request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "A", "url" to "https://a.example.org/"), extra = mapOf("origin" to "null"))
        assertEquals(403, nullOrigin.status)
        assertTrue(book.rows.isEmpty())
        // Gleiche Herkunft geht, auch mit `Origin: null`, wenn der Browser same-origin meldet.
        request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "A", "url" to "https://a.example.org/"), extra = mapOf("origin" to "http://192.168.1.5:47611", "sec-fetch-site" to "same-origin"))
        request("POST", "/add", cookies, mapOf("csrf" to csrf, "title" to "B", "url" to "https://b.example.org/"), extra = mapOf("origin" to "null", "sec-fetch-site" to "same-origin"))
        assertEquals(2, book.rows.size)
    }

    @Test
    fun `Ausgaben werden escaped`() {
        book.add("<script>alert('x')</script>", "https://example.org/?a=\"><b>")
        val (session, _) = login()
        val page = request("GET", "/", mapOf(BookmarkSite.SESSION_COOKIE to session)).text()
        assertFalse(page.contains("<script>"))
        assertFalse(page.contains("\"><b>"))
        assertTrue(page.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;"))
    }

    @Test
    fun `Sitzung läuft nach 30 Minuten Leerlauf ab, Abmelden und neuer Code beenden sie`() {
        val (session, csrf) = login()
        val cookies = mapOf(BookmarkSite.SESSION_COOKIE to session)
        now += 29 * 60_000L
        assertTrue(request("GET", "/", cookies).text().contains("action=\"/add\""))
        now += 30 * 60_000L
        assertTrue(request("GET", "/", cookies).text().contains("action=\"/login\""))

        val (s2, c2) = login()
        site.changeCode { code = "KJHGFEDCBA" }
        assertTrue(request("GET", "/", mapOf(BookmarkSite.SESSION_COOKIE to s2)).text().contains("action=\"/login\""))
        val old = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
        assertEquals(401, request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to old), mapOf("token" to old, "code" to "ABCDEFGHJK")).status)
        assertEquals(303, request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to old), mapOf("token" to old, "code" to "kjhgf-edcba")).status)
        code = "ABCDEFGHJK"

        val (s3, c3) = login()
        val out = request("POST", "/logout", mapOf(BookmarkSite.SESSION_COOKIE to s3), mapOf("csrf" to c3))
        assertEquals(303, out.status)
        assertTrue(request("GET", "/", mapOf(BookmarkSite.SESSION_COOKIE to s3)).text().contains("action=\"/login\""))
        assertTrue(csrf != c2)
    }

    @Test
    fun `nur über IP-Adresse oder localhost als Host (gegen DNS-Rebinding)`() {
        for (host in listOf("192.168.1.5", "192.168.1.5:47611", "localhost:47611", "[fd12::1]:47611", "[::1]")) {
            assertEquals(host, 200, request("GET", "/", extra = mapOf("host" to host)).status)
        }
        for (host in listOf("evil.example:47611", "evil.example", "192.168.1.5:abc", "192.168.1.5.evil.example", "[fd12::1", "", "999.1.1.1")) {
            assertEquals(host, 403, request("GET", "/", extra = mapOf("host" to host)).status)
        }
        val token = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
        val rebound = request("POST", "/login", mapOf(BookmarkSite.LOGIN_COOKIE to token), mapOf("token" to token, "code" to code), extra = mapOf("host" to "evil.example:47611", "origin" to "http://evil.example:47611"))
        assertEquals(403, rebound.status)
        assertNull(rebound.cookie(BookmarkSite.SESSION_COOKIE))
    }

    @Test
    fun `zweiter Tab macht das offene Anmeldeformular nicht ungültig`() {
        val first = request("GET", "/").cookie(BookmarkSite.LOGIN_COOKIE)!!
        val second = request("GET", "/", mapOf(BookmarkSite.LOGIN_COOKIE to first)).cookie(BookmarkSite.LOGIN_COOKIE)
        assertEquals(first, second)
        // Kein gültiges Token im Cookie: neues.
        assertTrue(request("GET", "/", mapOf(BookmarkSite.LOGIN_COOKIE to "<x>")).cookie(BookmarkSite.LOGIN_COOKIE) != "<x>")
    }

    @Test
    fun `Zugangscodes`() {
        val random = SecureRandom()
        val generated = AccessCodes.generate(random)
        assertTrue(AccessCodes.isValid(generated))
        assertEquals("ABCDE-FGHJK", AccessCodes.format("ABCDEFGHJK"))
        assertTrue(AccessCodes.matches("ABCDEFGHJK", " abcde-fghjk "))
        assertFalse(AccessCodes.matches("ABCDEFGHJK", "ABCDEFGHJ"))
        assertFalse(AccessCodes.isValid("ABCDEFGHI0"))
    }

    @Test
    fun `Formulare und Cookies`() {
        assertEquals(mapOf("a" to "ä b", "c" to ""), Forms.parse("a=%C3%A4+b&c=&a=zweiter".toByteArray()))
        assertEquals(mapOf("x" to "1", "y" to "2=3"), Forms.cookies("x=1; y=2=3; kaputt; x=9"))
    }
}

class LocalAddressesTest {
    @Test
    fun `nur private IPv4-Adressen, sortiert`() {
        val picked = LocalAddresses.pick(
            listOf("192.168.1.9", "10.0.0.2", "127.0.0.1", "203.0.113.4", "fe80::1", "192.168.1.9").map(InetAddress::getByName),
        )
        assertEquals(listOf("10.0.0.2", "192.168.1.9"), picked)
        assertEquals("http://10.0.0.2:47611/", LocalAddresses.url("10.0.0.2", 47611))
    }
}

class BookmarkSiteServerTest {
    @Test
    fun `über echten Socket - Kopfzeilen, Cookies und Weiterleitung`() {
        val book = object : BookmarkBook {
            override val limit = 60
            override fun list() = emptyList<SharedBookmark>()
            override fun add(title: String, url: String) = Unit
            override fun rename(id: String, title: String) = Unit
            override fun remove(id: String) = Unit
            override fun move(id: String, delta: Int) = Unit
        }
        val loopback = InetAddress.getLoopbackAddress()
        val server = de.axelcypher.pons.receiver.server.HttpServer(
            BookmarkSite(book, { "ABCDEFGHJK" }),
            de.axelcypher.pons.receiver.server.HttpServer.Config(port = 0, bindAddress = loopback),
        )
        val port = server.start()
        try {
            fun exchange(raw: String): String =
                java.net.Socket(loopback, port).use { socket ->
                    socket.soTimeout = 5_000
                    socket.getOutputStream().write(raw.toByteArray(Charsets.UTF_8))
                    socket.getInputStream().readBytes().toString(Charsets.UTF_8)
                }
            val page = exchange("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n")
            assertTrue(page.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(page.contains("Content-Type: text/html; charset=utf-8\r\n"))
            assertTrue(page.contains("Content-Security-Policy: default-src 'none'"))
            val token = Regex("Set-Cookie: pc_login=([0-9a-f]{32});").find(page)!!.groupValues[1]
            val body = "token=$token&code=ABCDE-FGHJK"
            val login = exchange(
                "POST /login HTTP/1.1\r\nHost: localhost\r\nCookie: pc_login=$token\r\n" +
                    "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\n\r\n$body",
            )
            assertTrue(login, login.startsWith("HTTP/1.1 303 See Other\r\n"))
            assertTrue(login.contains("Location: /\r\n"))
            assertTrue(Regex("Set-Cookie: pc_session=[0-9a-f]{32}; Path=/; HttpOnly; SameSite=Strict\r\n").containsMatchIn(login))
            assertTrue(login.contains("Set-Cookie: pc_login=; Path=/; Max-Age=0"))
            val broken = exchange("GET / HTTP/9\r\n\r\n")
            assertTrue(broken.startsWith("HTTP/1.1 400"))
            assertTrue(broken.contains("Content-Type: text/plain"))
        } finally {
            server.close()
        }
    }
}
