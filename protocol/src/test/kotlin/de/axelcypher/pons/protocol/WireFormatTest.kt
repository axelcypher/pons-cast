package de.axelcypher.pons.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

/** Hält das JSON-Format fest, das in docs/protocol.md beschrieben ist. */
class WireFormatTest {
    @Test
    fun `Befehle tragen ihren Typ im Feld type`() {
        assertEquals(
            """{"type":"play","url":"https://e.org/a.mp4","headers":{"Referer":"https://e.org/"},"title":"A","startMs":0}""",
            Protocol.json.encodeToString(Command.serializer(), Play("https://e.org/a.mp4", mapOf("Referer" to "https://e.org/"), title = "A")),
        )
        assertEquals("""{"type":"pause"}""", Protocol.json.encodeToString(Command.serializer(), Pause))
        assertEquals("""{"type":"seek_by","deltaMs":-10000}""", Protocol.json.encodeToString(Command.serializer(), SeekBy(-10_000)))
        assertEquals(
            """{"type":"status","state":"PAUSED","positionMs":5,"durationMs":10}""",
            Protocol.json.encodeToString(Reply.serializer(), Status(PlaybackState.PAUSED, 5, 10)),
        )
    }

    @Test
    fun `unbekannte Felder neuerer Versionen werden ignoriert`() {
        val play = Protocol.json.decodeFromString(Command.serializer(), """{"type":"play","url":"https://e.org/","neu":1}""")
        assertEquals(Play("https://e.org/"), play)
    }
}
