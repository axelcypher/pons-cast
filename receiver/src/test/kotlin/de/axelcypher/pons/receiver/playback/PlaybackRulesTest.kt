package de.axelcypher.pons.receiver.playback

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import de.axelcypher.pons.protocol.PlaybackState
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlaybackRulesTest {
    @Test
    fun `Header werden aufgeteilt und Namen vereinheitlicht`() {
        val plan = HeaderPlan.from(
            mapOf("user-agent" to "UA", "COOKIE" to "a=b", "referer" to "https://example.org/", "Accept-Language" to "de", "origin" to "https://example.org"),
        )
        assertEquals("UA", plan.userAgent)
        assertEquals("a=b", plan.cookie)
        assertEquals(mapOf("Referer" to "https://example.org/", "Accept-Language" to "de", "Origin" to "https://example.org"), plan.common)
        val empty = HeaderPlan.from(mapOf("User-Agent" to " ", "Cookie" to ""))
        assertNull(empty.userAgent)
        assertNull(empty.cookie)
    }

    @Test
    fun `Cookie nur für den Host und seine Subdomains`() {
        assertTrue(CookieScope.allows("video.example.org", "video.example.org"))
        assertTrue(CookieScope.allows("video.example.org", "VIDEO.example.org."))
        assertTrue(CookieScope.allows("example.org", "cdn.example.org"))
        assertFalse(CookieScope.allows("video.example.org", "cdn.example.org"))
        assertFalse(CookieScope.allows("example.org", "badexample.org"))
        assertFalse(CookieScope.allows("example.org", "example.org.evil.example"))
        assertFalse(CookieScope.allows("", "example.org"))
        // Nach https nie über http, umgekehrt schon.
        assertFalse(CookieScope.allows("video.example.org", true, "video.example.org", false))
        assertTrue(CookieScope.allows("video.example.org", true, "video.example.org", true))
        assertTrue(CookieScope.allows("video.example.org", false, "video.example.org", true))
        assertTrue(CookieScope.allows("video.example.org", false, "video.example.org", false))
    }

    @Test
    fun `MIME-Hinweis für HLS, DASH und sonst nach Endung`() {
        assertEquals(MimeTypes.APPLICATION_M3U8, MediaKind.mimeTypeHint("application/vnd.apple.mpegurl", "https://example.org/x"))
        assertEquals(MimeTypes.APPLICATION_M3U8, MediaKind.mimeTypeHint("Application/X-MpegURL; charset=utf-8", "https://example.org/x"))
        assertEquals(MimeTypes.APPLICATION_MPD, MediaKind.mimeTypeHint("application/dash+xml", "https://example.org/x"))
        assertEquals(MimeTypes.APPLICATION_M3U8, MediaKind.mimeTypeHint(null, "https://example.org/a/master.M3U8?token=1#t"))
        assertEquals(MimeTypes.APPLICATION_MPD, MediaKind.mimeTypeHint("application/octet-stream", "https://example.org/manifest.mpd"))
        assertNull(MediaKind.mimeTypeHint("video/mp4", "https://example.org/a.m3u8"))
        assertNull(MediaKind.mimeTypeHint(null, "https://example.org/video.mp4"))
    }

    @Test
    fun `Zustände aus ExoPlayer`() {
        assertEquals(PlaybackState.IDLE, PlaybackStates.of(Player.STATE_IDLE, true, false))
        assertEquals(PlaybackState.LOADING, PlaybackStates.of(Player.STATE_BUFFERING, true, false))
        assertEquals(PlaybackState.PLAYING, PlaybackStates.of(Player.STATE_READY, true, false))
        assertEquals(PlaybackState.PAUSED, PlaybackStates.of(Player.STATE_READY, false, false))
        assertEquals(PlaybackState.ENDED, PlaybackStates.of(Player.STATE_ENDED, true, false))
        assertEquals(PlaybackState.ERROR, PlaybackStates.of(Player.STATE_IDLE, false, true))
    }

    @Test
    fun `Fehlermeldungen mit HTTP-Code vorn`() {
        assertTrue(PlaybackErrors.message(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403).startsWith("HTTP 403: "))
        assertEquals("Keine Verbindung zum Videoserver", PlaybackErrors.message(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertEquals("Dieses Videoformat wird nicht unterstützt", PlaybackErrors.message(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, null))
        assertEquals("Der Fernseher kann dieses Video nicht abspielen", PlaybackErrors.message(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, null))
        assertEquals("Geschützte Videos (DRM) gehen nicht", PlaybackErrors.message(PlaybackException.ERROR_CODE_DRM_UNSPECIFIED, null))
        assertEquals("Wiedergabe fehlgeschlagen", PlaybackErrors.message(PlaybackException.ERROR_CODE_UNSPECIFIED, null))
    }

    @Test
    fun `Update nur ohne laufende Wiedergabe`() {
        assertTrue(ReceiverPolicy.mayInstallUpdate(PlaybackState.IDLE, playerVisible = false))
        assertTrue(ReceiverPolicy.mayInstallUpdate(PlaybackState.ENDED, playerVisible = false))
        assertTrue(ReceiverPolicy.mayInstallUpdate(PlaybackState.ERROR, playerVisible = false))
        assertFalse(ReceiverPolicy.mayInstallUpdate(PlaybackState.PAUSED, playerVisible = false))
        assertFalse(ReceiverPolicy.mayInstallUpdate(PlaybackState.PLAYING, playerVisible = false))
        assertFalse(ReceiverPolicy.mayInstallUpdate(PlaybackState.LOADING, playerVisible = false))
        assertFalse(ReceiverPolicy.mayInstallUpdate(PlaybackState.IDLE, playerVisible = true))
    }

    @Test
    fun `Player nur mit Freigabe oder aus dem Vordergrund`() {
        assertTrue(ReceiverPolicy.mayShowPlayer(overlayAllowed = true, appInForeground = false))
        assertTrue(ReceiverPolicy.mayShowPlayer(overlayAllowed = false, appInForeground = true))
        assertFalse(ReceiverPolicy.mayShowPlayer(overlayAllowed = false, appInForeground = false))
    }

    @Test
    fun `Sprungziele bleiben im Video`() {
        assertEquals(0L, SeekMath.clamp(-5, 100))
        assertEquals(100L, SeekMath.clamp(500, 100))
        assertEquals(500L, SeekMath.clamp(500, null))
        assertEquals(500L, SeekMath.clamp(500, 0))
    }

    private val lan = InetAddress.getByName("192.0.2.10")
    private val policy = AddressPolicy { it == lan }

    @Test
    fun `Adressen des Fernsehers selbst sind gesperrt`() {
        assertTrue(policy.isSelf(InetAddress.getByName("127.0.0.1")))
        assertTrue(policy.isSelf(InetAddress.getByName("127.8.9.10")))
        assertTrue(policy.isSelf(InetAddress.getByName("::1")))
        assertTrue(policy.isSelf(InetAddress.getByName("0.0.0.0")))
        assertTrue(policy.isSelf(InetAddress.getByName("::")))
        assertTrue(policy.isSelf(InetAddress.getByName("::ffff:127.0.0.1")))
        assertTrue(policy.isSelf(InetAddress.getByName("169.254.10.20")))
        assertTrue(policy.isSelf(InetAddress.getByName("fe80::1")))
        assertTrue(policy.isSelf(lan))
        assertFalse(policy.isSelf(InetAddress.getByName("192.0.2.11")))
        assertFalse(policy.isSelf(InetAddress.getByName("198.51.100.7")))
    }

    @Test
    fun `DNS-Namen, die auf den Fernseher zeigen, werden nicht aufgelöst`() {
        val answers = mapOf(
            "mixed.example.org" to listOf(InetAddress.getByName("127.0.0.1"), InetAddress.getByName("198.51.100.7")),
            "loop.example.org" to listOf(InetAddress.getByName("127.0.0.1"), lan),
        )
        val upstream = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = answers.getValue(hostname)
        }
        val dns = SafeDns(policy, upstream)
        assertEquals(listOf(InetAddress.getByName("198.51.100.7")), dns.lookup("mixed.example.org"))
        try {
            dns.lookup("loop.example.org")
            fail("erwartet UnknownHostException")
        } catch (_: UnknownHostException) {
            // gewollt
        }
    }

    /** Fängt Anfragen ab, bevor sie ins Netz gehen. */
    private class Capture : Interceptor {
        val requests = mutableListOf<Request>()

        override fun intercept(chain: Interceptor.Chain): Response {
            requests += chain.request()
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("".toResponseBody()).build()
        }
    }

    @Test
    fun `Interceptor setzt das Cookie nur für den Video-Host`() {
        val capture = Capture()
        val client = OkHttpClient.Builder()
            .addInterceptor(GuardInterceptor(policy, "video.example.org", "session=1"))
            .addInterceptor(capture)
            .build()
        val urls = listOf(
            "https://video.example.org/a.m3u8",
            "https://seg.video.example.org/1.ts",
            "https://cdn.example.net/2.ts",
            "http://video.example.org/3.ts", // Weiterleitung auf http: Cookie bleibt weg
        )
        for (url in urls) {
            client.newCall(Request.Builder().url(url).header("Cookie", "eingeschleust=1").build()).execute().close()
        }
        assertEquals(listOf("session=1", "session=1", null, null), capture.requests.map { it.header("Cookie") })
    }

    @Test
    fun `YouTube nur in den YouTube-Apps, nie im Browser`() {
        val tried = mutableListOf<Pair<String, String>>()
        val reply = YouTubeOpener.open("dQw4w9WgXcQ", 90_500) { pkg, url ->
            tried += pkg to url
            pkg == "com.google.android.youtube"
        }
        assertEquals(de.axelcypher.pons.protocol.Done, reply)
        assertEquals(
            listOf(
                "com.google.android.youtube.tv" to "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=90s",
                "com.google.android.youtube" to "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=90s",
            ),
            tried,
        )
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", YouTubeOpener.url("dQw4w9WgXcQ", 500))
        val none = YouTubeOpener.open("dQw4w9WgXcQ", 0) { _, _ -> false } as de.axelcypher.pons.protocol.Failed
        assertEquals(de.axelcypher.pons.protocol.ErrorCode.UNSUPPORTED, none.code)
    }

    @Test
    fun `Weiterleitung auf den Fernseher selbst bricht ab, bevor Header gesendet werden`() {
        // Erster Server auf einer Nicht-Loopback-Adresse des Testrechners, die Richtlinie hält sie für fremd.
        val external = java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        org.junit.Assume.assumeTrue("keine Nicht-Loopback-Adresse", external != null)
        val target = java.net.ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val redirect = java.net.ServerSocket(0, 5, external)
        val targetGotBytes = java.util.concurrent.atomic.AtomicBoolean(false)
        val threads = listOf(
            Thread {
                runCatching {
                    target.accept().use { socket ->
                        socket.soTimeout = 1_000
                        if (socket.getInputStream().read() >= 0) targetGotBytes.set(true)
                    }
                }
            },
            Thread {
                runCatching {
                    redirect.accept().use { socket ->
                        socket.soTimeout = 2_000
                        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        do {
                            val line = input.readLine().orEmpty()
                        } while (line.isNotEmpty())
                        socket.getOutputStream().write(
                            "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:${target.localPort}/video\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray(Charsets.ISO_8859_1),
                        )
                    }
                }
            },
        )
        threads.forEach(Thread::start)
        try {
            val foreign = AddressPolicy { false }
            val client = PlayerHttp.forVideo(PlayerHttp.baseClient(foreign), foreign, external!!.hostAddress, "session=1")
            try {
                client.newCall(Request.Builder().url("http://${external.hostAddress}:${redirect.localPort}/start").build()).execute().close()
                fail("erwartet IOException")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("selbst"))
            }
            threads.forEach { it.join(3_000) }
            assertFalse("Ziel hat Bytes bekommen", targetGotBytes.get())
        } finally {
            target.close()
            redirect.close()
        }
    }

    @Test
    fun `Verbindung zum Fernseher selbst bricht ab`() {
        val server = de.axelcypher.pons.receiver.server.HttpServer(
            { de.axelcypher.pons.protocol.HttpResponse.json(200, "{}") },
            de.axelcypher.pons.receiver.server.HttpServer.Config(port = 0, bindAddress = InetAddress.getLoopbackAddress()),
        )
        val port = server.start()
        try {
            val client = PlayerHttp.forVideo(PlayerHttp.baseClient(policy), policy, null, null)
            try {
                client.newCall(Request.Builder().url("http://127.0.0.1:$port/v1/info").build()).execute().close()
                fail("erwartet IOException")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("selbst"))
            }
        } finally {
            server.close()
        }
    }
}
