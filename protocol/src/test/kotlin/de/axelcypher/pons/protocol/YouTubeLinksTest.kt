package de.axelcypher.pons.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinksTest {
    private val id = "dQw4w9WgXcQ"

    @Test
    fun `bekannte Formen liefern die Kennung`() {
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://youtube.com/watch?feature=share&v=$id&t=42",
            "https://m.youtube.com/watch?v=$id",
            "https://music.youtube.com/watch?v=$id&list=RD",
            "http://youtu.be/$id",
            "https://youtu.be/$id?si=abc",
            "https://www.youtube.com/shorts/$id",
            "https://www.youtube.com/embed/$id?autoplay=1",
            "https://www.youtube-nocookie.com/embed/$id",
            "https://www.youtube.com/live/$id",
            "https://WWW.YOUTUBE.COM./watch?v=$id",
        ).forEach { assertEquals(it, id, YouTubeLinks.videoId(it)) }
    }

    @Test
    fun `alles andere liefert null`() {
        listOf(
            "https://www.youtube.com/",
            "https://www.youtube.com/watch",
            "https://www.youtube.com/watch?v=kurz",
            "https://www.youtube.com/watch?vv=$id",
            "https://www.youtube.com/channel/UC1234567890",
            "https://notyoutube.com/watch?v=$id",
            "https://youtube.com.example.org/watch?v=$id",
            "ftp://youtu.be/$id",
            "javascript:alert(1)",
            "kein link",
        ).forEach { assertNull(it, YouTubeLinks.videoId(it)) }
    }

    @Test
    fun `Befehl wird geprüft`() {
        Validation.requireValid(OpenYouTube(id, startMs = 1000))
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireValid(OpenYouTube("zu-kurz")) }
        assertCode(ErrorCode.BAD_REQUEST) { Validation.requireValid(OpenYouTube(id, startMs = -1)) }
        assertEquals(
            """{"type":"youtube","videoId":"$id","startMs":5}""",
            Protocol.json.encodeToString(Command.serializer(), OpenYouTube(id, 5)),
        )
    }
}
