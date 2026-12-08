package de.axelcypher.pons.sender

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import de.axelcypher.pons.sender.proxy.HlsRewriter
import de.axelcypher.pons.sender.proxy.ProxyServer
import de.axelcypher.pons.sender.proxy.ProxySource
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.Collections
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProxyServerTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val video = ByteArray(100_000) { (it % 251).toByte() }
    private val seen = Collections.synchronizedList(mutableListOf<Map<String, String?>>())
    private lateinit var upstream: HttpServer
    private lateinit var base: String
    private var proxy: ProxyServer? = null

    @Before
    fun setUp() {
        upstream = HttpServer.create(InetSocketAddress(loopback, 0), 0)
        upstream.createContext("/") { exchange -> exchange.use { serve(it) } }
        upstream.start()
        base = "http://127.0.0.1:${upstream.address.port}"
    }

    @After
    fun tearDown() {
        proxy?.close()
        upstream.stop(0)
    }

    private fun serve(exchange: HttpExchange) {
        val h = exchange.requestHeaders
        seen += mapOf(
            "path" to exchange.requestURI.toString(),
            "referer" to h.getFirst("Referer"),
            "cookie" to h.getFirst("Cookie"),
            "range" to h.getFirst("Range"),
            "ua" to h.getFirst("User-Agent"),
        )
        when (exchange.requestURI.path) {
            "/video.mp4" -> {
                val range = h.getFirst("Range")
                exchange.responseHeaders.add("Content-Type", "video/mp4")
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                if (range != null) {
                    val (from, to) = range.removePrefix("bytes=").split('-').map(String::toInt)
                    exchange.responseHeaders.add("Content-Range", "bytes $from-$to/${video.size}")
                    exchange.sendResponseHeaders(206, (to - from + 1).toLong())
                    exchange.responseBody.write(video, from, to - from + 1)
                } else {
                    exchange.sendResponseHeaders(200, video.size.toLong())
                    exchange.responseBody.write(video)
                }
            }
            "/redirect" -> {
                exchange.responseHeaders.add("Location", "/video.mp4")
                exchange.sendResponseHeaders(302, -1)
            }
            "/hls/master.m3u8" -> text(
                exchange,
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow/index.m3u8\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"audio.m3u8\"\n",
                "application/vnd.apple.mpegurl",
            )
            "/hls/low/index.m3u8" -> text(
                exchange,
                "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"/keys/k1\"\n#EXTINF:4.0,\nseg0.ts\n#EXTINF:4.0,\n$base/abs/seg1.ts\n#EXT-X-ENDLIST\n",
                "application/x-mpegURL",
            )
            "/hls/low/seg0.ts" -> text(exchange, "SEGMENT0", "video/mp2t")
            "/forbidden.mp4" -> {
                exchange.sendResponseHeaders(403, 2)
                exchange.responseBody.write("no".toByteArray())
            }
            else -> exchange.sendResponseHeaders(404, -1)
        }
    }

    private fun text(exchange: HttpExchange, body: String, type: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", type)
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    private fun start(url: String, allowed: InetAddress = loopback): ProxyServer {
        val source = ProxySource(url, mapOf("Referer" to "https://www.example.org/seite", "User-Agent" to "TestAgent"))
        return ProxyServer(loopback, allowed, source, cookies = { u -> if (u.contains("/hls/") || u.contains("video")) "sid=42" else null })
            .start()
            .also { proxy = it }
    }

    private fun get(url: String, range: String? = null, method: String = "GET"): Triple<Int, Map<String, String>, ByteArray> {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.requestMethod = method
        range?.let { c.setRequestProperty("Range", it) }
        val status = c.responseCode
        val headers = c.headerFields.filterKeys { it != null }.mapValues { it.value.first() }
        val body = (if (status >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return Triple(status, headers, body)
    }

    @Test
    fun `reicht die ganze Datei mit Headern der Seite und Cookie durch`() {
        val p = start("$base/video.mp4")
        assertTrue(p.entryUrl.startsWith("http://127.0.0.1:${p.port}/p/"))
        assertTrue(p.entryUrl.endsWith("/video.mp4"))
        val (status, headers, body) = get(p.entryUrl)
        assertEquals(200, status)
        assertEquals("video/mp4", headers["Content-Type"])
        assertEquals(video.size.toString(), headers["Content-Length"])
        assertArrayEquals(video, body)
        val request = seen.last()
        assertEquals("https://www.example.org/seite", request["referer"])
        assertEquals("sid=42", request["cookie"])
        assertEquals("TestAgent", request["ua"])
    }

    @Test
    fun `Range wird durchgereicht, Content-Range kommt zurück`() {
        val p = start("$base/video.mp4")
        val (status, headers, body) = get(p.entryUrl, range = "bytes=10-19")
        assertEquals(206, status)
        assertEquals("bytes 10-19/${video.size}", headers["Content-Range"])
        assertEquals("bytes", headers["Accept-Ranges"])
        assertArrayEquals(video.copyOfRange(10, 20), body)
        assertEquals("bytes=10-19", seen.last()["range"])
    }

    @Test
    fun `ungültiger Range-Header wird nicht weitergegeben`() {
        val p = start("$base/video.mp4")
        val (status, _, _) = get(p.entryUrl, range = "bytes=1-2\r\nX: y".replace("\r\n", ""))
        assertEquals(200, status)
        assertEquals(null, seen.last()["range"])
    }

    @Test
    fun `folgt Weiterleitungen der Quelle`() {
        val p = start("$base/redirect")
        val (status, _, body) = get(p.entryUrl)
        assertEquals(200, status)
        assertArrayEquals(video, body)
    }

    @Test
    fun `Fehler der Quelle kommen mit Status zurück`() {
        val p = start("$base/forbidden.mp4")
        assertEquals(403, get(p.entryUrl).first)
    }

    @Test
    fun `falsches Token, unbekannte Kennung und fremde Pfade ergeben 404, POST 405`() {
        val p = start("$base/video.mp4")
        val parts = p.entryUrl.split('/')
        val token = parts[4]
        val id = parts[5]
        assertEquals(404, get(p.entryUrl.replace(token, "0".repeat(token.length))).first)
        assertEquals(404, get(p.entryUrl.replace(id, "f".repeat(id.length))).first)
        assertEquals(404, get("http://127.0.0.1:${p.port}/etc/passwd").first)
        assertEquals(405, get(p.entryUrl, method = "POST").first)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `HEAD liefert Kopf ohne Körper`() {
        val p = start("$base/video.mp4")
        val (status, headers, body) = get(p.entryUrl, method = "HEAD")
        assertEquals(200, status)
        assertEquals("video/mp4", headers["Content-Type"])
        assertEquals(0, body.size)
    }

    @Test
    fun `fremde IP wird ohne Antwort getrennt`() {
        val p = start("$base/video.mp4", allowed = InetAddress.getByName("127.0.0.2"))
        Socket(loopback, p.port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().write("GET ${URI(p.entryUrl).rawPath} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            val read = try {
                socket.getInputStream().read()
            } catch (_: IOException) {
                -1
            }
            assertEquals(-1, read)
        }
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `HLS-Playlists werden umgeschrieben, alle Teile laufen über den Proxy`() {
        val p = start("$base/hls/master.m3u8")
        val (status, headers, body) = get(p.entryUrl)
        assertEquals(200, status)
        assertEquals(ProxyServer.HLS_TYPE, headers["Content-Type"])
        val master = body.toString(Charsets.UTF_8)
        val proxyPrefix = "http://127.0.0.1:${p.port}/p/"
        val variant = master.lines().first { it.endsWith("index.m3u8") }
        assertTrue(variant, variant.startsWith(proxyPrefix))
        assertTrue(master, Regex("URI=\"${Regex.escape(proxyPrefix)}[^\"]+/audio\\.m3u8\"").containsMatchIn(master))

        val media = get(variant).third.toString(Charsets.UTF_8)
        val lines = media.lines()
        assertTrue(media, lines.first { it.startsWith("#EXT-X-KEY") }.contains("URI=\"$proxyPrefix"))
        val segments = lines.filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(2, segments.size)
        assertTrue(segments.all { it.startsWith(proxyPrefix) })
        assertEquals("SEGMENT0", get(segments[0]).third.toString(Charsets.UTF_8))
        assertTrue(seen.any { it["path"] == "/hls/low/seg0.ts" && it["cookie"] == "sid=42" })
        // Playlists bekommen keinen Range-Header, auch wenn der Fernseher einen schickt.
        get(variant, range = "bytes=0-10")
        assertEquals(null, seen.last()["range"])
    }

    @Test
    fun `nach close ist der Proxy nicht mehr erreichbar`() {
        val p = start("$base/video.mp4")
        p.close()
        val refused = try {
            Socket(loopback, p.port).use { false }
        } catch (_: IOException) {
            true
        }
        assertTrue(refused)
    }

    @Test
    fun `Namen und Weiterleitungsziele werden bereinigt`() {
        assertEquals("index.m3u8", ProxyServer.nameOf("https://cdn.example.org/a/index.m3u8?t=1"))
        assertEquals("v", ProxyServer.nameOf("https://cdn.example.org/"))
        assertEquals("a20b.mp4", ProxyServer.nameOf("https://cdn.example.org/a%20b.mp4"))
        assertEquals("https://cdn.example.org/b", ProxyServer.nextLocation("https://cdn.example.org/a/x", "/b"))
        assertEquals(null, ProxyServer.nextLocation("https://cdn.example.org/a", "file:///etc/passwd"))
        assertEquals(null, ProxyServer.nextLocation("https://cdn.example.org/a", null))
        assertFalse(ProxyServer.nextLocation("https://cdn.example.org/a", "http://other.example.net/c").isNullOrEmpty())
    }

    @Test
    fun `HlsRewriter löst relative Adressen auf und lässt Fremdes stehen`() {
        val text = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\"\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:2,\n../seg 1.ts\nseg2.ts\n"
        val out = HlsRewriter.rewrite(text, URI("https://cdn.example.org/v/low/index.m3u8")) { "P(" + it + ")" }
        assertEquals(
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\"\n#EXT-X-MAP:URI=\"P(https://cdn.example.org/v/low/init.mp4)\"\n#EXTINF:2,\n../seg 1.ts\nP(https://cdn.example.org/v/low/seg2.ts)\n",
            out,
        )
        assertTrue(HlsRewriter.isPlaylist("\uFEFF\n#EXTM3U\n"))
        assertFalse(HlsRewriter.isPlaylist("<html>"))
    }
}
