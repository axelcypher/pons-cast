package de.axelcypher.pons.sender.proxy

import de.axelcypher.pons.sender.browser.NavigationPolicy
import de.axelcypher.pons.sender.net.HttpTransport
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Semaphore

/** Quelle des Proxy-Modus: Video-Adresse und die Header der Seite (ohne Cookie, das kommt je Adresse). */
class ProxySource(val url: String, val headers: Map<String, String>)

/**
 * Proxy-Modus: Der Sender reicht ein Video selbst an den Fernseher durch, wenn der Videoserver den
 * Fernseher nicht direkt zulässt (docs/sender.md, Abschnitt Proxy).
 *
 * - Lauscht nur auf [bindAddress] (WLAN-Adresse des Tablets), zufälliger Port.
 * - Nimmt nur Verbindungen von [allowedClient] (dem Fernseher) an; andere werden sofort geschlossen.
 * - Pfade `/p/<token>/<id>/<name>`: `token` ist geheim je Sitzung, `id` steht für eine Adresse,
 *   die der Proxy selbst vergeben hat (Einstieg oder umgeschriebene Playlist). Fremde Adressen
 *   lassen sich darüber nicht abrufen.
 * - Nur GET und HEAD; `Range` wird durchgereicht, Status und `Content-Type`, `Content-Length`,
 *   `Content-Range`, `Accept-Ranges` kommen zurück. HLS-Playlists werden umgeschrieben
 *   ([HlsRewriter]), damit auch Segmente und Schlüssel über den Proxy laufen. DASH bleibt offen.
 * - Je Anfrage an die Quelle gehen die Header der Seite mit, Cookies ([cookies]) aber nur an
 *   Adressen derselben Website wie die Quelle; eine Playlist kann so keine Cookies anderer Seiten
 *   abrufen lassen. Werte mit Zeichen außerhalb von ASCII werden weggelassen.
 * - Liegt die Quelle im Internet, lehnt der Proxy Ziele im Heimnetz ab (privat, Loopback,
 *   Link-Local; nach Namensauflösung über [resolver]), damit eine Playlist nicht den Router o. Ä.
 *   abfragt. Liegt die Quelle selbst im Heimnetz, gilt das nicht.
 * - Weiterleitungen folgt der Proxy selbst (höchstens [MAX_REDIRECTS]), mit denselben Regeln.
 */
class ProxyServer(
    private val bindAddress: InetAddress,
    private val allowedClient: InetAddress,
    private val source: ProxySource,
    private val cookies: (String) -> String? = { null },
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxConnections: Int = MAX_CONNECTIONS,
    private val opener: (URL) -> HttpURLConnection = { it.openConnection(Proxy.NO_PROXY) as HttpURLConnection },
    private val resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
) : Closeable {
    private val token = hex(ByteArray(16).also(random::nextBytes))
    private val server = ServerSocket(0, BACKLOG, bindAddress)
    private val permits = Semaphore(maxConnections)
    private val open = Collections.synchronizedSet(mutableSetOf<Socket>())
    private val idToUrl = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            val drop = size > MAX_IDS
            if (drop && eldest != null) urlToId.remove(eldest.value)
            return drop
        }
    }
    private val urlToId = HashMap<String, String>()

    @Volatile private var closed = false

    private val sourceHost: String = hostOf(source.url).orEmpty()
    private val sourceSite: String = NavigationPolicy.siteOf(sourceHost)

    /** Quelle im Heimnetz: dann darf der Proxy auch Ziele im Heimnetz abrufen. */
    private val sourceIsLocal: Boolean by lazy { isLocal(sourceHost) }

    /** Zeitpunkt der letzten Anfrage des Fernsehers; der Dienst beendet den Proxy nach langer Ruhe. */
    @Volatile var lastActivity: Long = clock()
        private set

    val port: Int get() = server.localPort

    /** Adresse, die der Sender im `play`-Befehl an den Fernseher schickt. */
    val entryUrl: String = urlFor(source.url)

    fun start(): ProxyServer {
        Thread(::acceptLoop, "pons-proxy-accept").apply { isDaemon = true }.start()
        return this
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
    }

    private fun acceptLoop() {
        while (!closed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            // close() schließt den lauschenden Socket verzögert, solange dieser Thread in accept()
            // hängt; eine Verbindung, die in diesem Fenster ankommt, wird nicht mehr bedient.
            if (closed) {
                runCatching { socket.close() }
                break
            }
            if (socket.inetAddress != allowedClient) {
                runCatching { socket.close() }
                continue
            }
            if (!permits.tryAcquire()) {
                runCatching { socket.use { respond(it.getOutputStream(), 503, "Service Unavailable", emptyMap(), ByteArray(0)) } }
                continue
            }
            open.add(socket)
            Thread({ serve(socket) }, "pons-proxy-conn").apply { isDaemon = true }.start()
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use {
                socket.soTimeout = REQUEST_TIMEOUT_MS
                handle(socket.getInputStream(), socket.getOutputStream())
            }
        } catch (_: IOException) {
            // Fernseher hat abgebrochen (Spulen, Stopp) oder die Quelle ist weg; nichts zu tun.
        } catch (_: RuntimeException) {
            // Fehler der Plattform (z. B. abgelehnter Header-Wert) dürfen die App nicht beenden.
        } finally {
            open.remove(socket)
            permits.release()
        }
    }

    private fun handle(input: InputStream, output: OutputStream) {
        val request: Request? = try {
            readRequest(input)
        } catch (_: SocketTimeoutException) {
            return
        }
        if (request == null) return respond(output, 400, "Bad Request", emptyMap(), ByteArray(0))
        lastActivity = clock()
        if (request.method != "GET" && request.method != "HEAD") {
            return respond(output, 405, "Method Not Allowed", mapOf("Allow" to "GET, HEAD"), ByteArray(0))
        }
        val target = resolvePath(request.path) ?: return respond(output, 404, "Not Found", emptyMap(), ByteArray(0))
        val range = request.headers["range"]?.takeIf { RANGE.matches(it) && !isPlaylistUrl(target) }
        val upstream = try {
            openUpstream(target, request.method, range).let { first ->
                // Playlist ohne .m3u8 in der Adresse, aber mit Range angefragt: ganz holen, sonst
                // ginge ein Stück der Playlist unverändert an den Fernseher.
                if (range != null && first.status == 206 && isHlsType(first.connection.getHeaderField("Content-Type"))) {
                    first.connection.disconnect()
                    openUpstream(target, request.method, null)
                } else {
                    first
                }
            }
        } catch (_: BlockedTarget) {
            return respond(output, 403, "Forbidden", emptyMap(), ByteArray(0))
        } catch (_: IOException) {
            return respond(output, 502, "Bad Gateway", emptyMap(), ByteArray(0))
        } catch (_: RuntimeException) {
            return respond(output, 502, "Bad Gateway", emptyMap(), ByteArray(0))
        }
        try {
            forward(upstream, request.method == "HEAD", output)
        } finally {
            upstream.connection.disconnect()
        }
    }

    private fun forward(upstream: Upstream, head: Boolean, output: OutputStream) {
        val connection = upstream.connection
        val status = upstream.status
        val contentType = connection.getHeaderField("Content-Type")
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        stream.use { body ->
            if (!head && status == 200 && body != null && (isPlaylistUrl(upstream.finalUrl) || isHlsType(contentType))) {
                val bytes = HttpTransport.readAtMost(body, MAX_PLAYLIST_BYTES + 1)
                if (bytes.size > MAX_PLAYLIST_BYTES) return respond(output, 502, "Bad Gateway", emptyMap(), ByteArray(0))
                val text = bytes.toString(Charsets.UTF_8)
                val base = parseUri(upstream.finalUrl)
                if (base != null && HlsRewriter.isPlaylist(text)) {
                    val rewritten = HlsRewriter.rewrite(text, base, ::urlFor).toByteArray(Charsets.UTF_8)
                    val headers = mapOf("Content-Type" to HLS_TYPE, "Cache-Control" to "no-store")
                    return respond(output, 200, "OK", headers, rewritten)
                }
                return respond(output, 200, "OK", passHeaders(connection, bytes.size.toLong()), bytes)
            }
            writeHead(output, status, reason(status), passHeaders(connection, null))
            if (!head && body != null && status != 204 && status != 304) copy(body, output)
            output.flush()
        }
    }

    private fun passHeaders(connection: HttpURLConnection, overrideLength: Long?): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        for (name in PASSED_HEADERS) {
            connection.getHeaderField(name)?.takeIf { value -> value.none { it == '\r' || it == '\n' } }?.let { headers[name] = it }
        }
        if (overrideLength != null) headers["Content-Length"] = overrideLength.toString()
        return headers
    }

    private fun openUpstream(url: String, method: String, range: String?): Upstream {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val host = hostOf(current) ?: throw IOException("Ungültige Adresse")
            if (!sourceIsLocal && isLocal(host)) throw BlockedTarget()
            val connection = opener(URL(current))
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = UPSTREAM_CONNECT_TIMEOUT_MS
            connection.readTimeout = UPSTREAM_READ_TIMEOUT_MS
            connection.requestMethod = method
            source.headers.forEach { (name, value) -> headerValue(value)?.let { connection.setRequestProperty(name, it) } }
            if (NavigationPolicy.siteOf(host) == sourceSite) {
                cookies(current)?.let(::headerValue)?.takeIf { it.isNotBlank() }?.let { connection.setRequestProperty("Cookie", it) }
            }
            range?.let { connection.setRequestProperty("Range", it) }
            // Video nicht komprimieren lassen, sonst stimmen Länge und Bereiche nicht mehr.
            connection.setRequestProperty("Accept-Encoding", "identity")
            val status = connection.responseCode
            if (status in REDIRECTS) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                current = nextLocation(current, location) ?: throw IOException("Ungültige Weiterleitung")
            } else {
                return Upstream(connection, current, status)
            }
        }
        throw IOException("Zu viele Weiterleitungen")
    }

    /** Vergibt (oder findet) die Kennung für eine Adresse und liefert die Proxy-Adresse dafür. */
    internal fun urlFor(absoluteUrl: String): String {
        val id = synchronized(idToUrl) {
            urlToId[absoluteUrl]?.also { idToUrl[it] } ?: hex(ByteArray(12).also(random::nextBytes)).also {
                idToUrl[it] = absoluteUrl
                urlToId[absoluteUrl] = it
            }
        }
        val host = bindAddress.hostAddress.orEmpty().let { if (':' in it) "[${it.substringBefore('%')}]" else it }
        return "http://$host:$port/p/$token/$id/${nameOf(absoluteUrl)}"
    }

    private fun resolvePath(path: String): String? {
        val parts = path.substringBefore('?').split('/')
        // "", "p", token, id, name
        if (parts.size != 5 || parts[0].isNotEmpty() || parts[1] != "p") return null
        if (!MessageDigest.isEqual(parts[2].toByteArray(), token.toByteArray())) return null
        return synchronized(idToUrl) { idToUrl[parts[3]] }
    }

    private fun readRequest(input: InputStream): Request? {
        val head = ByteArrayOutputStream(1024)
        var matched = 0
        while (matched < 4) {
            val b = input.read()
            if (b < 0) return null
            head.write(b)
            if (head.size() > MAX_REQUEST_HEAD) return null
            matched = when {
                b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
        }
        val lines = head.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val requestLine = lines.first().split(' ')
        if (requestLine.size != 3 || !requestLine[2].startsWith("HTTP/1.")) return null
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return null
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return Request(requestLine[0], requestLine[1], headers)
    }

    private fun respond(output: OutputStream, status: Int, reason: String, headers: Map<String, String>, body: ByteArray) {
        writeHead(output, status, reason, headers + ("Content-Length" to body.size.toString()))
        output.write(body)
        output.flush()
    }

    private fun writeHead(output: OutputStream, status: Int, reason: String, headers: Map<String, String>) {
        val head = StringBuilder("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
        headers.forEach { (name, value) -> head.append(name).append(": ").append(value).append("\r\n") }
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun copy(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(COPY_BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            lastActivity = clock()
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    private class Upstream(val connection: HttpURLConnection, val finalUrl: String, val status: Int)

    /** Ziel im Heimnetz bei einer Quelle im Internet. */
    private class BlockedTarget : IOException("Ziel im Heimnetz abgelehnt")

    /** Löst [host] auf; `true`, wenn eine Adresse im Heimnetz liegt. Unbekannte Namen gelten als fremd. */
    private fun isLocal(host: String): Boolean {
        val addresses = try {
            resolver(host.removePrefix("[").removeSuffix("]"))
        } catch (_: IOException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        return addresses.any(::isLocalAddress)
    }

    companion object {
        const val MAX_CONNECTIONS: Int = 8
        const val MAX_REDIRECTS: Int = 5
        const val MAX_PLAYLIST_BYTES: Int = 4 * 1024 * 1024
        const val MAX_IDS: Int = 8192
        const val HLS_TYPE: String = "application/vnd.apple.mpegurl"
        private const val BACKLOG = 16
        private const val MAX_REQUEST_HEAD = 16 * 1024
        private const val REQUEST_TIMEOUT_MS = 15_000
        private const val UPSTREAM_CONNECT_TIMEOUT_MS = 10_000
        private const val UPSTREAM_READ_TIMEOUT_MS = 30_000
        private const val COPY_BUFFER = 64 * 1024
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val RANGE = Regex("^bytes=\\d*-\\d*(,\\s*\\d*-\\d*){0,3}$")
        private val PASSED_HEADERS = listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Last-Modified", "ETag")
        private val NAME_CHARS = Regex("[^A-Za-z0-9._-]")

        /** Ziel einer Weiterleitung, nur http(s); `null` bei kaputter Angabe. */
        internal fun nextLocation(current: String, location: String?): String? {
            if (location.isNullOrBlank()) return null
            val resolved = try {
                URI(current).resolve(URI(location.trim()))
            } catch (_: URISyntaxException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null
            }
            val scheme = resolved.scheme?.lowercase()
            return resolved.toString().takeIf { (scheme == "http" || scheme == "https") && !resolved.rawAuthority.isNullOrEmpty() }
        }

        /** Letzter Pfadteil als lesbarer Name mit Endung (Player erkennen daran den Typ), sonst `v`. */
        internal fun nameOf(url: String): String =
            (parseUri(url)?.rawPath.orEmpty().substringAfterLast('/'))
                .replace(NAME_CHARS, "")
                .take(64)
                .ifEmpty { "v" }

        /** Nur druckbares ASCII (und Tab); sonst `null`, weil `HttpURLConnection` solche Werte ablehnt. */
        internal fun headerValue(value: String): String? = value.takeIf { v -> v.all { it == '\t' || it in ' '..'~' } }

        internal fun isLocalAddress(address: InetAddress): Boolean {
            if (address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
            val bytes = address.address
            // IPv6 Unique Local (fc00::/7) und Carrier-Grade-NAT (100.64.0.0/10) zählen mit.
            return (bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc) ||
                (bytes.size == 4 && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xc0) == 64)
        }

        /** Host über `URL`, weil `URI` Namen mit Unterstrich nicht als Host erkennt. */
        private fun hostOf(url: String): String? =
            try {
                URL(url).host?.takeIf { it.isNotEmpty() }
            } catch (_: java.net.MalformedURLException) {
                null
            }

        private fun isHlsType(contentType: String?): Boolean = contentType.orEmpty().lowercase().contains("mpegurl")

        private fun isPlaylistUrl(url: String): Boolean = parseUri(url)?.rawPath.orEmpty().lowercase().endsWith(".m3u8")

        private fun parseUri(url: String): URI? =
            try {
                URI(url)
            } catch (_: URISyntaxException) {
                null
            }

        private const val HEX = "0123456789abcdef"

        private fun hex(bytes: ByteArray): String =
            buildString(bytes.size * 2) {
                for (b in bytes) {
                    append(HEX[(b.toInt() shr 4) and 0xf])
                    append(HEX[b.toInt() and 0xf])
                }
            }

        private fun reason(status: Int): String =
            when (status) {
                200 -> "OK"
                206 -> "Partial Content"
                304 -> "Not Modified"
                400 -> "Bad Request"
                403 -> "Forbidden"
                404 -> "Not Found"
                416 -> "Range Not Satisfiable"
                else -> if (status in 200..299) "OK" else "Error"
            }
    }
}
