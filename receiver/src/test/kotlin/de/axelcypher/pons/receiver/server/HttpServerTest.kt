package de.axelcypher.pons.receiver.server

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.HttpResponse
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HttpServerTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val received = CopyOnWriteArrayList<HttpRequest>()
    private var handler: (HttpRequest) -> HttpResponse = { request ->
        received += request
        HttpResponse.json(200, """{"echo":"${request.method} ${request.path} ${request.body.size}"}""")
    }
    private lateinit var server: HttpServer

    private fun config(port: Int = 0, readTimeoutMs: Int = 2_000, deadlineMs: Long = 5_000, maxConnections: Int = 8) =
        HttpServer.Config(
            port = port,
            bindAddress = loopback,
            readTimeoutMs = readTimeoutMs,
            requestDeadlineMs = deadlineMs,
            maxConnections = maxConnections,
        )

    @Before
    fun setUp() {
        server = HttpServer({ handler(it) }, config())
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun connect(): Socket = Socket(loopback, server.port).apply { soTimeout = 5_000 }

    /** Schickt rohe Bytes und liefert Statuszeile und Körper der Antwort. */
    private fun exchange(raw: ByteArray): Pair<String, String> =
        connect().use { socket ->
            socket.getOutputStream().apply {
                write(raw)
                flush()
            }
            parseResponse(socket.getInputStream())
        }

    private fun exchange(raw: String) = exchange(raw.toByteArray(Charsets.ISO_8859_1))

    private fun parseResponse(input: InputStream): Pair<String, String> {
        val text = input.readBytes().toString(Charsets.UTF_8)
        val head = text.substringBefore("\r\n\r\n")
        val body = text.substringAfter("\r\n\r\n")
        val length = head.lines().first { it.startsWith("Content-Length:") }.substringAfter(':').trim().toInt()
        assertEquals("Körperlänge passt zu Content-Length", length, body.toByteArray(Charsets.UTF_8).size)
        assertTrue(head.contains("Connection: close"))
        assertTrue(head.contains("Content-Type: application/json; charset=utf-8"))
        return head.lines().first() to body
    }

    @Test
    fun `GET wird mit Pfad ohne Query an den Handler gereicht`() {
        val (status, body) = exchange("GET /v1/info?x=1 HTTP/1.1\r\nHost: tv\r\n\r\n")
        assertEquals("HTTP/1.1 200 OK", status)
        assertEquals("""{"echo":"GET /v1/info 0"}""", body)
        assertEquals("/v1/info", received.single().path)
    }

    @Test
    fun `POST mit Content-Length liefert den Körper`() {
        val json = """{"a":"ä"}""".toByteArray(Charsets.UTF_8)
        val raw = "POST /v1/command HTTP/1.1\r\ncontent-length: ${json.size}\r\n\r\n".toByteArray(Charsets.ISO_8859_1) + json
        val (status, _) = exchange(raw)
        assertEquals("HTTP/1.1 200 OK", status)
        assertEquals("""{"a":"ä"}""", received.single().body.toString(Charsets.UTF_8))
        assertEquals("POST", received.single().method)
    }

    @Test
    fun `nur LF als Zeilenende wird akzeptiert`() {
        val (status, _) = exchange("GET /v1/info HTTP/1.1\nHost: tv\n\n")
        assertEquals("HTTP/1.1 200 OK", status)
    }

    @Test
    fun `zu großer Körper wird vor dem Lesen abgelehnt`() {
        val (status, body) = exchange("POST /v1/command HTTP/1.1\r\nContent-Length: 70000\r\n\r\n")
        assertEquals("HTTP/1.1 413 Content Too Large", status)
        assertTrue(body.contains("PAYLOAD_TOO_LARGE"))
        assertTrue(received.isEmpty())
    }

    @Test
    fun `zu großer Kopf wird abgelehnt`() {
        val (status, body) = exchange("GET /v1/info HTTP/1.1\r\nX-Pad: ${"a".repeat(9000)}\r\n\r\n")
        assertEquals("HTTP/1.1 413 Content Too Large", status)
        assertTrue(body.contains("Anfragekopf zu groß"))
    }

    @Test
    fun `Chunked und kaputte Anfragen ergeben 400`() {
        val cases = listOf(
            "POST /v1/command HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n",
            "POST /v1/command HTTP/1.1\r\nContent-Length: abc\r\n\r\n",
            "POST /v1/command HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nxx",
            "POST /v1/command HTTP/1.1\r\nContent-Length: -1\r\n\r\n",
            "GET /v1/info\r\n\r\n",
            "GET v1/info HTTP/1.1\r\n\r\n",
            "get /v1/info HTTP/1.1\r\n\r\n",
            "GET /v1/info HTTP/2\r\n\r\n",
            "GET /v1/info HTTP/1.1\r\nKaputt\r\n\r\n",
            "GET /v1/info HTTP/1.1\r\nA: b\r\n folded\r\n\r\n",
            "GET /v1/info HTTP/1.1\r\nBad Name: x\r\n\r\n",
        )
        for (raw in cases) {
            val (status, body) = exchange(raw)
            assertEquals(raw, "HTTP/1.1 400 Bad Request", status)
            assertTrue(raw, body.contains("BAD_REQUEST"))
        }
        assertTrue(received.isEmpty())
    }

    @Test
    fun `Expect 100-continue bekommt ein Zwischen-OK`() {
        connect().use { socket ->
            val out = socket.getOutputStream()
            out.write("POST /v1/command HTTP/1.1\r\nContent-Length: 2\r\nExpect: 100-continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
            val input = socket.getInputStream()
            val interim = ByteArray(25)
            var read = 0
            while (read < interim.size) read += input.read(interim, read, interim.size - read)
            assertEquals("HTTP/1.1 100 Continue\r\n\r\n", interim.toString(Charsets.ISO_8859_1))
            out.write("{}".toByteArray())
            out.flush()
            assertEquals("HTTP/1.1 200 OK", parseResponse(input).first)
        }
    }

    @Test
    fun `Ausnahme im Handler ergibt 500`() {
        handler = { throw IllegalStateException("kaputt") }
        val (status, body) = exchange("GET /v1/info HTTP/1.1\r\n\r\n")
        assertEquals("HTTP/1.1 500 Internal Server Error", status)
        assertTrue(body.contains("INTERNAL"))
        assertTrue("keine Details nach außen", !body.contains("kaputt"))
    }

    @Test
    fun `ungültige Kopfzeile ergibt 500 statt den Thread zu beenden`() {
        server.close()
        val bad = object : RawHandler {
            override fun handle(request: RawRequest) = RawResponse(200, ByteArray(0), headers = listOf("Location" to "/\r\nSet-Cookie: x=y"))

            override fun error(code: ErrorCode, message: String) = RawResponse(code.httpStatus, message.toByteArray())
        }
        assertTrue(!RawResponse(200, ByteArray(0), headers = listOf("A:B" to "c")).headersValid())
        server = HttpServer(bad, config()).also { it.start() }
        repeat(2) {
            val (status, body) = exchange("GET / HTTP/1.1\r\n\r\n")
            assertEquals("HTTP/1.1 500 Internal Server Error", status)
            assertTrue(!body.contains("Set-Cookie"))
        }
    }

    @Test
    fun `stummer Client wird nach dem Lese-Timeout getrennt`() {
        server.close()
        server = HttpServer({ handler(it) }, config(readTimeoutMs = 300))
        server.start()
        connect().use { socket ->
            val started = System.nanoTime()
            assertEquals(-1, socket.getInputStream().read())
            val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("getrennt nach $ms ms", ms in 200..3_000)
        }
    }

    @Test
    fun `tröpfelnder Client scheitert an der Frist für die ganze Anfrage`() {
        server.close()
        server = HttpServer({ handler(it) }, config(readTimeoutMs = 1_000, deadlineMs = 800))
        server.start()
        connect().use { socket ->
            val out = socket.getOutputStream()
            val started = System.nanoTime()
            try {
                for (c in "GET /v1/info HTTP/1.1\r\nX-Slow: aaaaaaaaaaaaaaaaaaaa") {
                    out.write(c.code)
                    out.flush()
                    Thread.sleep(150)
                }
            } catch (_: IOException) {
                // Server hat schon geschlossen.
            }
            val result = try {
                socket.getInputStream().read()
            } catch (_: IOException) {
                -1
            }
            assertEquals(-1, result)
            val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("getrennt nach $ms ms", ms < 5_000)
            assertTrue(received.isEmpty())
        }
    }

    @Test
    fun `mehr als die erlaubten Verbindungen bekommen 429`() {
        server.close()
        val release = CountDownLatch(1)
        handler = { request ->
            release.await(5, TimeUnit.SECONDS)
            HttpResponse.json(200, "{}").also { received += request }
        }
        server = HttpServer({ handler(it) }, config(maxConnections = 2))
        server.start()
        val busy = List(2) { connect().apply { getOutputStream().write("GET /v1/info HTTP/1.1\r\n\r\n".toByteArray()) } }
        Thread.sleep(200)
        val (status, body) = exchange("GET /v1/info HTTP/1.1\r\n\r\n")
        assertEquals("HTTP/1.1 429 Too Many Requests", status)
        assertTrue(body.contains("TOO_MANY_ATTEMPTS"))
        release.countDown()
        busy.forEach { socket -> socket.use { assertEquals("HTTP/1.1 200 OK", parseResponse(it.getInputStream()).first) } }
        // Plätze sind wieder frei. Der Server gibt einen Platz erst nach dem Schließen frei, also
        // kurz nach der Antwort: wiederholen, bis er frei ist (höchstens 3 s).
        assertEquals("HTTP/1.1 200 OK", statusWhenFree())
    }

    private fun statusWhenFree(timeoutMs: Long = 3_000): String {
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val status = exchange("GET /v1/info HTTP/1.1\r\n\r\n").first
            if (!status.contains("429") || System.currentTimeMillis() > until) return status
            Thread.sleep(50)
        }
    }

    /** Aus Review 02 Versuch 1 (R1-M1): Nachlaufendes Tröpfeln nach der Antwort hält den Platz nicht. */
    @Test
    fun `Tröpfeln nach der Antwort gibt den Platz nach kurzer Frist frei`() {
        server.close()
        server = HttpServer({ handler(it) }, config(readTimeoutMs = 1_000, deadlineMs = 1_000, maxConnections = 1))
        server.start()
        connect().use { slow ->
            slow.getOutputStream().apply {
                write("GET /v1/info HTTP/1.1\r\n\r\n".toByteArray())
                flush()
            }
            val start = System.currentTimeMillis()
            try {
                while (System.currentTimeMillis() - start < 3_000) {
                    slow.getOutputStream().write('x'.code)
                    slow.getOutputStream().flush()
                    Thread.sleep(300)
                }
            } catch (_: IOException) {
                // Server hat die Verbindung geschlossen: genau das ist gewollt.
            }
            assertEquals("HTTP/1.1 200 OK", exchange("GET /v1/info HTTP/1.1\r\n\r\n").first)
        }
    }

    @Test
    fun `belegter Port weicht auf einen freien aus`() {
        ServerSocket(0, 1, loopback).use { taken ->
            val other = HttpServer({ handler(it) }, config(port = taken.localPort))
            try {
                val port = other.start()
                assertTrue(port > 0 && port != taken.localPort)
            } finally {
                other.close()
            }
        }
    }

    @Test(expected = IOException::class)
    fun `ohne Ausweichen scheitert ein belegter Port`() {
        ServerSocket(0, 1, loopback).use { taken ->
            val strict = HttpServer({ handler(it) }, HttpServer.Config(port = taken.localPort, fallbackToFreePort = false, bindAddress = loopback))
            try {
                strict.start()
            } finally {
                strict.close()
            }
        }
    }

    @Test
    fun `nach close nimmt der Server nichts mehr an`() {
        val port = server.port
        server.close()
        val refused = try {
            Socket(loopback, port).use { socket ->
                socket.soTimeout = 1_000
                socket.getOutputStream().write("GET /v1/info HTTP/1.1\r\n\r\n".toByteArray())
                socket.getInputStream().read() == -1
            }
        } catch (_: IOException) {
            true
        } catch (_: SocketTimeoutException) {
            true
        }
        assertTrue(refused)
    }

    @Test
    fun `Parser liest Körper genau nach Content-Length`() {
        val input = ByteArrayInputStream("POST /x HTTP/1.1\r\nContent-Length: 3\r\n\r\nabcdef".toByteArray())
        val result = RequestParser(input, 8192, 10).parse() as RequestParser.Result.Ok
        assertEquals("abc", result.request.body.toString(Charsets.UTF_8))
    }

    @Test(expected = IOException::class)
    fun `Parser meldet abgeschnittenen Körper als Netzfehler`() {
        val input = ByteArrayInputStream("POST /x HTTP/1.1\r\nContent-Length: 5\r\n\r\nab".toByteArray())
        RequestParser(input, 8192, 10).parse()
    }
}
