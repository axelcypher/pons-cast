package de.axelcypher.pons.sender

import com.sun.net.httpserver.HttpServer
import de.axelcypher.pons.protocol.CommandHandler
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.HttpRequest
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.sender.net.HttpTransport
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TransportTest {
    private val random = SecureRandom()
    private val servers = mutableListOf<HttpServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop(0) }
    }

    private fun server(handler: (HttpRequest) -> Pair<Int, ByteArray>): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                val body = it.requestBody.readBytes()
                val (status, bytes) = handler(HttpRequest(it.requestMethod, it.requestURI.path, body))
                it.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                it.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) it.responseBody.write(bytes)
            }
        }
        server.start()
        servers += server
        return HttpTransport.baseUrl(InetAddress.getByName("127.0.0.1"), server.address.port)
    }

    @Test
    fun `koppelt und steuert einen Empfänger über echtes HTTP`() {
        val handled = mutableListOf<Any>()
        val store = object : PairedSenderStore {
            val map = ConcurrentHashMap<String, PairedSender>()

            override fun find(id: String) = map[id]

            override fun save(sender: PairedSender) {
                map[sender.id] = sender
            }

            override fun remove(id: String) {
                map.remove(id)
            }
        }
        val engine = ReceiverEngine(
            ReceiverIdentity(Ids.generate(random), "Fernseher", "0.1.0 (build 1)"),
            store,
            CommandHandler { _, command ->
                handled += command
                Status(PlaybackState.LOADING, title = "Film")
            },
        )
        val base = server { request -> engine.handle(request).let { it.status to it.body } }
        val client = SenderClient(SenderIdentity(Ids.generate(random), "Tablet"), HttpTransport(base))
        assertEquals(Protocol.VERSION, client.info().protocol)
        val pin = engine.openPairing()
        val receiver = client.confirmPairing(client.startPairing(), pin)
        val reply = client.send(receiver, Play("https://cdn.example.org/a.mp4", mapOf("Referer" to "https://example.org/")))
        assertEquals(PlaybackState.LOADING, (reply as Status).state)
        assertEquals(Play("https://cdn.example.org/a.mp4", mapOf("Referer" to "https://example.org/")), handled.single())

        // Der Fernseher hat den Sender vergessen: 401 mit Fehlerkörper kommt sauber an.
        store.map.clear()
        try {
            client.send(receiver, de.axelcypher.pons.protocol.GetStatus)
            fail("erwartet UNAUTHORIZED")
        } catch (e: ProtocolException) {
            assertEquals(ErrorCode.UNAUTHORIZED, e.code)
        }
    }

    @Test
    fun `liest höchstens ein Byte mehr als erlaubt`() {
        val big = ByteArray(Protocol.MAX_BODY_BYTES * 2) { 'a'.code.toByte() }
        val base = server { 200 to big }
        val response = HttpTransport(base).exchange(HttpRequest("GET", Protocol.PATH_INFO))
        assertEquals(Protocol.MAX_BODY_BYTES + 1, response.body.size)
    }

    @Test
    fun `Netzfehler kommen als IOException`() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        try {
            HttpTransport("http://127.0.0.1:$port", connectTimeoutMs = 1_000, readTimeoutMs = 1_000).exchange(HttpRequest("GET", Protocol.PATH_INFO))
            fail("erwartet IOException")
        } catch (_: IOException) {
            // erwartet
        }
    }

    @Test
    fun `Basisadresse für IPv4 und IPv6`() {
        assertEquals("http://192.0.2.20:47610", HttpTransport.baseUrl(InetAddress.getByName("192.0.2.20"), 47_610))
        val v6 = Inet6Address.getByName("fe80::1%1")
        assertTrue(HttpTransport.baseUrl(v6, 80).let { it.startsWith("http://[fe80:") && it.endsWith("]:80") && '%' !in it })
    }
}
