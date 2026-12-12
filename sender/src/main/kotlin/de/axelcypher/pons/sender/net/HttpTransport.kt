package de.axelcypher.pons.sender.net

import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.HttpResponse
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.Transport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URL

/**
 * [Transport] über `HttpURLConnection` zu einem Empfänger im Heimnetz. Klartext-HTTP ist Absicht:
 * Befehle sind auf Protokollebene verschlüsselt (docs/protocol.md). Ein System-Proxy wird nie
 * benutzt, weil der Fernseher nur im Heimnetz erreichbar ist. Netzfehler kommen als [IOException].
 */
class HttpTransport(
    private val baseUrl: String,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
) : Transport {
    override fun exchange(request: HttpRequest): HttpResponse {
        val connection = URL(baseUrl + request.path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.requestMethod = request.method
            connection.setRequestProperty("Accept", HttpResponse.CONTENT_TYPE)
            if (request.method == "POST") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", HttpResponse.CONTENT_TYPE)
                // Kein Streaming-Modus: sonst wirft getResponseCode bei 401 eine HttpRetryException,
                // statt den Fehlerkörper zu liefern. Gepuffert setzt die Verbindung Content-Length selbst.
                connection.outputStream.use { it.write(request.body) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            // Eins mehr als erlaubt lesen, damit SenderClient eine zu große Antwort erkennt.
            val body = stream?.use { readAtMost(it, Protocol.MAX_BODY_BYTES + 1) } ?: ByteArray(0)
            return HttpResponse(status, body)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS: Int = 5_000
        const val READ_TIMEOUT_MS: Int = 10_000

        /** `http://host:port` für eine Adresse aus NSD; IPv6 in eckigen Klammern, ohne Zonenangabe. */
        fun baseUrl(address: InetAddress, port: Int): String {
            require(port in 1..65_535) { "Port außerhalb des Bereichs" }
            val host = if (address is Inet6Address) "[${address.hostAddress.orEmpty().substringBefore('%')}]" else address.hostAddress
            return "http://$host:$port"
        }

        internal fun readAtMost(input: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream(minOf(limit, 8192))
            val buffer = ByteArray(8192)
            while (out.size() < limit) {
                val read = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}
