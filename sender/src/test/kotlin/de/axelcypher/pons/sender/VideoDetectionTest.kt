package de.axelcypher.pons.sender

import de.axelcypher.pons.sender.detect.VideoDetector
import de.axelcypher.pons.sender.detect.VideoKind
import de.axelcypher.pons.sender.detect.VideoUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDetectionTest {
    private var now = 1_000L
    private val detector = VideoDetector(clock = { now++ })

    @Test
    fun `erkennt Manifeste und Dateien an der Endung, ignoriert Segmente`() {
        assertEquals(VideoKind.HLS, VideoUrls.classifyRequest("https://cdn.example.org/v/master.m3u8?token=1", hasRange = false))
        assertEquals(VideoKind.DASH, VideoUrls.classifyRequest("https://cdn.example.org/v/manifest.MPD", hasRange = false))
        assertEquals(VideoKind.PROGRESSIVE, VideoUrls.classifyRequest("https://cdn.example.org/film.mp4", hasRange = false))
        assertEquals(VideoKind.PROGRESSIVE, VideoUrls.classifyRequest("https://cdn.example.org/film.webm", hasRange = true))
        assertEquals(VideoKind.HLS, VideoUrls.classifyRequest("https://cdn.example.org/play?file=a.m3u8", hasRange = false))
        assertEquals(VideoKind.HLS, VideoUrls.classifyRequest("https://cdn.example.org/play?format=m3u8", hasRange = false))
        assertNull(VideoUrls.classifyRequest("https://cdn.example.org/seg-001.ts", hasRange = true))
        assertNull(VideoUrls.classifyRequest("https://cdn.example.org/chunk.m4s", hasRange = true))
        assertNull(VideoUrls.classifyRequest("https://cdn.example.org/app.js", hasRange = false))
        assertNull(VideoUrls.classifyRequest("ftp://cdn.example.org/a.mp4", hasRange = false))
    }

    @Test
    fun `Range-Anfragen ohne Endung sind eine Vermutung, außer bei Bildern, Skripten und YouTube-Teilen`() {
        assertEquals(VideoKind.GUESS, VideoUrls.classifyRequest("https://cdn.example.org/stream?id=5", hasRange = true))
        assertNull(VideoUrls.classifyRequest("https://cdn.example.org/stream?id=5", hasRange = false))
        assertNull(VideoUrls.classifyRequest("https://cdn.example.org/bild.jpg", hasRange = true))
        assertNull(VideoUrls.classifyRequest("https://r1.googlevideo.com/videoplayback?id=1", hasRange = true))
    }

    @Test
    fun `Quellen eines video-Elements gelten ohne Endung als Datei, type-Attribut zählt`() {
        assertEquals(VideoKind.PROGRESSIVE, VideoUrls.classifyElementSource("https://cdn.example.org/get?id=1", null))
        assertEquals(VideoKind.HLS, VideoUrls.classifyElementSource("https://cdn.example.org/get?id=1", "application/x-mpegURL"))
        assertEquals(VideoKind.DASH, VideoUrls.classifyElementSource("https://cdn.example.org/get", "application/dash+xml"))
        assertNull(VideoUrls.classifyElementSource("https://cdn.example.org/seg.ts", null))
        assertEquals("video/mp4", VideoUrls.progressiveMime("https://cdn.example.org/a.M4V?x=1"))
        assertNull(VideoUrls.progressiveMime("https://cdn.example.org/a"))
    }

    @Test
    fun `Rangfolge Manifest vor Datei vor Vermutung, vom Element bestätigt zuerst`() {
        detector.onRequest("https://cdn.example.org/guess?id=1", mapOf("Range" to "bytes=0-"))
        detector.onRequest("https://cdn.example.org/a.mp4", emptyMap())
        detector.onRequest("https://cdn.example.org/b.mp4", emptyMap())
        detector.onRequest("https://cdn.example.org/master.m3u8", emptyMap())
        detector.onRequest("https://cdn.example.org/variant-720.m3u8", emptyMap())
        detector.onPageReport("""{"currentSrc":"https://cdn.example.org/b.mp4","time":12.5,"frame":"https://player.example.net/embed/1"}""")
        val urls = detector.candidates.value.map { it.url }
        assertEquals(
            listOf(
                "https://cdn.example.org/master.m3u8",
                "https://cdn.example.org/variant-720.m3u8",
                "https://cdn.example.org/b.mp4",
                "https://cdn.example.org/a.mp4",
                "https://cdn.example.org/guess?id=1",
            ),
            urls,
        )
        val b = detector.candidates.value.first { it.url.endsWith("b.mp4") }
        assertEquals(12_500L, b.positionMs)
        assertEquals("https://player.example.net/embed/1", b.referer)
        assertEquals(12_500L, detector.pagePositionMs())
    }

    @Test
    fun `Referer der echten Anfrage schlägt den Rahmen`() {
        detector.onPageReport("""{"src":"https://cdn.example.org/a.mp4","frame":"https://player.example.net/embed"}""")
        detector.onRequest("https://cdn.example.org/a.mp4", mapOf("referer" to "https://player.example.net/"))
        val candidate = detector.candidates.value.single()
        assertEquals("https://player.example.net/", candidate.referer)
        assertTrue(candidate.fromPage)
    }

    @Test
    fun `verwirft blob, data, eigene Adressen und kaputte Meldungen`() {
        detector.onPageReport("""{"currentSrc":"blob:https://example.org/123","src":"data:video/mp4;base64,AAAA","sources":[{"src":"http://127.0.0.1/x.mp4"},{"src":"https://localhost/a.mp4"}],"time":3}""")
        detector.onPageReport("kein json")
        detector.onPageReport("""{"currentSrc": 5}""")
        detector.onPageReport("""{"src":"https://cdn.example.org/a.mp4","frame":"javascript:alert(1)"}""")
        detector.onRequest("https://localhost/a.m3u8", emptyMap())
        detector.onRequest("https://cdn.example.org/" + "x".repeat(9000) + ".mp4", emptyMap())
        val single = detector.candidates.value.single()
        assertEquals("https://cdn.example.org/a.mp4", single.url)
        assertNull(single.referer)
        // Die Position aus der Meldung mit blob: bleibt für Streams über Media Source erhalten.
        assertEquals(3_000L, detector.pagePositionMs())
    }

    @Test
    fun `zu große Meldungen werden nicht gelesen`() {
        val big = """{"src":"https://cdn.example.org/a.mp4","frame":"https://example.org/${"y".repeat(VideoDetector.MAX_REPORT_CHARS)}"}"""
        detector.onPageReport(big)
        assertTrue(detector.candidates.value.isEmpty())
    }

    @Test
    fun `begrenzt die Zahl der Kandidaten und behält die besten`() {
        val small = VideoDetector(clock = { now++ }, maxCandidates = 3)
        repeat(5) { small.onRequest("https://cdn.example.org/guess$it", mapOf("Range" to "bytes=0-")) }
        small.onRequest("https://cdn.example.org/a.m3u8", emptyMap())
        val list = small.candidates.value
        assertEquals(3, list.size)
        assertEquals("https://cdn.example.org/a.m3u8", list.first().url)
    }

    @Test
    fun `neue Seite vergisst alles`() {
        detector.onRequest("https://cdn.example.org/a.mp4", emptyMap())
        detector.onPageReport("""{"src":"https://cdn.example.org/b.mp4","time":4}""")
        detector.reset()
        assertTrue(detector.candidates.value.isEmpty())
        assertNull(detector.pagePositionMs())
    }

    @Test
    fun `Seitenwechsel ohne Neuladen vergisst das alte Video, Neues kurz davor bleibt`() {
        // Übernommen aus dem Review (R1-M1), Erwartung umgedreht.
        detector.onRequest("https://cdn.example.org/folge-1/master.m3u8", emptyMap())
        detector.onPageReport("""{"src":"https://cdn.example.org/folge-1/master.m3u8","time":120}""")
        now += 10_000
        detector.onRequest("https://cdn.example.org/folge-2/master.m3u8", emptyMap())
        now += 500
        detector.navigated()
        detector.onRequest("https://cdn.example.org/folge-2/audio.mp4", emptyMap())
        assertEquals(
            listOf("https://cdn.example.org/folge-2/master.m3u8", "https://cdn.example.org/folge-2/audio.mp4"),
            detector.candidates.value.map { it.url },
        )
        assertNull(detector.pagePositionMs())
    }
}
