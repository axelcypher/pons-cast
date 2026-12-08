package de.axelcypher.pons.receiver.server

import de.axelcypher.pons.protocol.ErrorBody
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.HttpResponse
import de.axelcypher.pons.protocol.Protocol
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger

/**
 * Schlanker HTTP/1.1-Server für das Protokoll (docs/receiver.md): eine Anfrage je Verbindung
 * (`Connection: close`), Körper nur mit `Content-Length`, kein Chunked, kein Keep-Alive. Jede
 * Anfrage geht an [handler] (in der App `ReceiverEngine.handle`), die Antwort ist immer JSON.
 *
 * Grenzen gegen Störer im Heimnetz: Kopf und Körper begrenzt, Lese-Timeout je Lesevorgang und eine
 * Frist für die ganze Anfrage, höchstens [Config.maxConnections] gleichzeitige Verbindungen.
 */
class HttpServer(
    private val handler: (HttpRequest) -> HttpResponse,
    private val config: Config = Config(),
) : Closeable {
    class Config(
        /** Gewünschter Port; ist er belegt und [fallbackToFreePort] an, nimmt der Server einen freien. */
        val port: Int = Protocol.DEFAULT_PORT,
        val fallbackToFreePort: Boolean = true,
        /** `null` = alle Schnittstellen (Heimnetz); Tests binden an Loopback. */
        val bindAddress: InetAddress? = null,
        val maxConnections: Int = 8,
        val maxHeadBytes: Int = 8 * 1024,
        val maxBodyBytes: Int = Protocol.MAX_BODY_BYTES,
        /** Höchstens so lange darf ein einzelner Lesevorgang dauern. */
        val readTimeoutMs: Int = 10_000,
        /** Höchstens so lange darf das Lesen der ganzen Anfrage dauern (gegen tröpfelnde Clients). */
        val requestDeadlineMs: Long = 20_000,
    )

    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var workers: ExecutorService? = null
    private val active: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    private val slots = Semaphore(config.maxConnections)

    @Volatile private var closed = false

    /** Tatsächlicher Port nach [start], sonst -1. */
    @Volatile var port: Int = -1
        private set

    /** Bindet den Port und nimmt Verbindungen an; liefert den tatsächlichen Port. */
    fun start(): Int {
        synchronized(lock) {
            check(serverSocket == null && !closed) { "Server läuft schon oder ist beendet" }
            val socket = bind(config.port) ?: bind(0) ?: throw BindException("Kein freier Port")
            val threadNumber = AtomicInteger()
            val pool = Executors.newFixedThreadPool(config.maxConnections) { runnable ->
                Thread(runnable, "pons-http-${threadNumber.incrementAndGet()}").apply { isDaemon = true }
            }
            serverSocket = socket
            workers = pool
            port = socket.localPort
            Thread({ acceptLoop(socket, pool) }, "pons-http-accept").apply { isDaemon = true }.start()
            return port
        }
    }

    private fun bind(wanted: Int): ServerSocket? {
        val socket = ServerSocket()
        return try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(config.bindAddress, wanted), BACKLOG)
            socket
        } catch (e: IOException) {
            socket.close()
            if (wanted == 0 || !config.fallbackToFreePort) throw e
            null
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            runCatching { serverSocket?.close() }
            workers?.shutdownNow()
            synchronized(active) { active.toList() }.forEach { closeQuietly(it) }
        }
    }

    private fun acceptLoop(server: ServerSocket, pool: ExecutorService) {
        while (!closed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                if (closed) return
                // z. B. zu viele offene Dateien: kurz warten statt im Kreis zu laufen.
                Thread.sleep(ACCEPT_BACKOFF_MS)
                continue
            }
            if (!slots.tryAcquire()) {
                reject(client)
                continue
            }
            active += client
            try {
                pool.execute {
                    try {
                        serve(client)
                    } finally {
                        active -= client
                        closeQuietly(client)
                        slots.release()
                    }
                }
            } catch (_: RejectedExecutionException) {
                active -= client
                closeQuietly(client)
                slots.release()
            }
        }
    }

    /** Alle Plätze belegt: kurze Absage, ohne die Anfrage zu lesen. */
    private fun reject(client: Socket) {
        try {
            client.soTimeout = REJECT_TIMEOUT_MS
            write(client.getOutputStream(), error(ErrorCode.TOO_MANY_ATTEMPTS, "Zu viele Verbindungen, bitte gleich noch einmal versuchen"))
        } catch (_: IOException) {
            // Absage ist nur ein Hinweis.
        } finally {
            closeQuietly(client)
        }
    }

    private fun serve(client: Socket) {
        val response = try {
            client.tcpNoDelay = true
            val input = DeadlineInput(client, config.readTimeoutMs, System.currentTimeMillis() + config.requestDeadlineMs)
            when (val parsed = RequestParser(input, config.maxHeadBytes, config.maxBodyBytes) { sendContinue(client) }.parse()) {
                is RequestParser.Result.Ok -> invoke(parsed.request)
                is RequestParser.Result.Bad -> error(parsed.code, parsed.message)
            }
        } catch (_: SocketTimeoutException) {
            return // zu langsam: Verbindung einfach schließen
        } catch (_: IOException) {
            return // Client weg oder Verbindung kaputt
        }
        try {
            write(client.getOutputStream(), response)
            drain(client)
        } catch (_: IOException) {
            // Client hat schon geschlossen.
        }
    }

    private fun invoke(request: HttpRequest): HttpResponse =
        try {
            handler(request)
        } catch (_: Exception) {
            error(ErrorCode.INTERNAL, "Interner Fehler")
        }

    private fun sendContinue(client: Socket) {
        val out = client.getOutputStream()
        out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    /**
     * Nach der Antwort ungelesene Reste (z. B. ein abgelehnter, zu großer Körper) kurz lesen, damit
     * das Schließen kein RST auslöst, das die Antwort beim Client verwirft. Höchstens
     * [DRAIN_DEADLINE_MS] insgesamt, damit ein tröpfelnder Client den Platz nicht hält.
     */
    private fun drain(client: Socket) {
        client.shutdownOutput()
        val deadline = System.currentTimeMillis() + DRAIN_DEADLINE_MS
        val input = client.getInputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0
        try {
            while (total < MAX_DRAIN_BYTES) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                client.soTimeout = left.coerceAtMost(DRAIN_TIMEOUT_MS.toLong()).toInt()
                val n = input.read(buffer)
                if (n < 0) break
                total += n
            }
        } catch (_: IOException) {
            // Timeout oder Reset: egal, die Antwort ist raus.
        }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
            // schon zu
        }
    }

    companion object {
        private const val BACKLOG = 16
        private const val ACCEPT_BACKOFF_MS = 100L
        private const val REJECT_TIMEOUT_MS = 1_000
        private const val DRAIN_TIMEOUT_MS = 500
        private const val DRAIN_DEADLINE_MS = 1_000L
        private const val MAX_DRAIN_BYTES = 128 * 1024
        private const val BUFFER_SIZE = 8 * 1024

        internal fun error(code: ErrorCode, message: String): HttpResponse =
            HttpResponse.json(code.httpStatus, Protocol.json.encodeToString(ErrorBody.serializer(), ErrorBody(code, message)))

        internal fun write(out: OutputStream, response: HttpResponse) {
            val head = buildString {
                append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
                append("Content-Type: ").append(HttpResponse.CONTENT_TYPE).append("\r\n")
                append("Content-Length: ").append(response.body.size).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            out.write(response.body)
            out.flush()
        }

        private fun reason(status: Int): String =
            when (status) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                405 -> "Method Not Allowed"
                409 -> "Conflict"
                413 -> "Content Too Large"
                422 -> "Unprocessable Content"
                429 -> "Too Many Requests"
                500 -> "Internal Server Error"
                else -> "Status"
            }
    }
}

/**
 * Liest vom Socket mit Lese-Timeout je Vorgang und einer Frist für die ganze Anfrage; danach
 * [SocketTimeoutException]. So hält ein Client, der Byte für Byte tröpfelt, keinen Platz ewig.
 */
internal class DeadlineInput(private val socket: Socket, private val readTimeoutMs: Int, private val deadline: Long) : InputStream() {
    private val input = socket.getInputStream()
    private val buffer = ByteArray(4096)
    private var position = 0
    private var limit = 0

    private fun fill(): Boolean {
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0) throw SocketTimeoutException("Frist für die Anfrage abgelaufen")
        socket.soTimeout = minOf(readTimeoutMs.toLong(), remaining).toInt().coerceAtLeast(1)
        val n = input.read(buffer)
        if (n < 0) return false
        position = 0
        limit = n
        return true
    }

    override fun read(): Int {
        if (position >= limit && !fill()) return -1
        return buffer[position++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (position >= limit && !fill()) return -1
        val n = minOf(len, limit - position)
        System.arraycopy(buffer, position, b, off, n)
        position += n
        return n
    }
}

/** Zerlegt eine HTTP/1.1-Anfrage; reine Logik über einem [InputStream], damit testbar. */
internal class RequestParser(
    private val input: InputStream,
    private val maxHeadBytes: Int,
    private val maxBodyBytes: Int,
    private val onExpectContinue: () -> Unit = {},
) {
    sealed interface Result {
        class Ok(val request: HttpRequest) : Result

        class Bad(val code: ErrorCode, val message: String) : Result
    }

    private class Reject(val code: ErrorCode, message: String) : Exception(message)

    private var headBytes = 0

    /** Liefert die Anfrage oder einen Fehler für die Antwort; wirft nur bei Netzfehlern und Timeouts. */
    fun parse(): Result =
        try {
            Result.Ok(read())
        } catch (e: Reject) {
            Result.Bad(e.code, e.message ?: e.code.name)
        }

    private fun read(): HttpRequest {
        val requestLine = readLine() ?: throw IOException("Verbindung ohne Anfrage geschlossen")
        val parts = requestLine.split(' ')
        if (parts.size != 3) bad("Ungültige Anfragezeile")
        val (method, target, version) = parts
        if (method.isEmpty() || !method.all { it in 'A'..'Z' }) bad("Ungültige Methode")
        if (version != "HTTP/1.1" && version != "HTTP/1.0") bad("Nur HTTP/1.1")
        if (!target.startsWith("/")) bad("Ungültiger Pfad")

        var contentLength: Int? = null
        var expectContinue = false
        while (true) {
            val line = readLine() ?: throw IOException("Verbindung im Kopf geschlossen")
            if (line.isEmpty()) break
            if (line[0] == ' ' || line[0] == '\t') bad("Gefaltete Kopfzeilen werden nicht unterstützt")
            val colon = line.indexOf(':')
            if (colon <= 0) bad("Ungültige Kopfzeile")
            val name = line.substring(0, colon)
            if (!name.all(::isTokenChar)) bad("Ungültiger Name in der Kopfzeile")
            val value = line.substring(colon + 1).trim(' ', '\t')
            when (name.lowercase()) {
                "content-length" -> {
                    val length = value.takeIf { it.isNotEmpty() && it.length <= 10 && it.all(Char::isDigit) }?.toLongOrNull()
                        ?: bad("Ungültige Content-Length")
                    if (contentLength != null && contentLength.toLong() != length) bad("Widersprüchliche Content-Length")
                    if (length > maxBodyBytes) throw Reject(ErrorCode.PAYLOAD_TOO_LARGE, "Anfrage zu groß")
                    contentLength = length.toInt()
                }
                "transfer-encoding" -> bad("Transfer-Encoding wird nicht unterstützt, bitte Content-Length senden")
                "expect" -> if (value.equals("100-continue", ignoreCase = true)) expectContinue = true else bad("Expect wird nicht unterstützt")
            }
        }
        val length = contentLength ?: 0
        if (expectContinue && length > 0) onExpectContinue()
        val body = readBody(length)
        return HttpRequest(method, target.substringBefore('?'), body)
    }

    private fun readBody(length: Int): ByteArray {
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) throw IOException("Körper unvollständig")
            read += n
        }
        return body
    }

    /** Eine Zeile bis LF (CR davor wird entfernt), ISO-8859-1; `null` bei Ende vor dem ersten Byte. */
    private fun readLine(): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (line.size() == 0) return null
                throw IOException("Zeile unvollständig")
            }
            headBytes++
            if (headBytes > maxHeadBytes) throw Reject(ErrorCode.PAYLOAD_TOO_LARGE, "Anfragekopf zu groß")
            if (b == '\n'.code) break
            line.write(b)
        }
        val bytes = line.toByteArray()
        val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
        return String(bytes, 0, end, Charsets.ISO_8859_1)
    }

    private fun isTokenChar(c: Char): Boolean = c.isLetterOrDigit() && c.code < 128 || c in "!#$%&'*+-.^_`|~"

    private fun bad(message: String): Nothing = throw Reject(ErrorCode.BAD_REQUEST, message)
}
