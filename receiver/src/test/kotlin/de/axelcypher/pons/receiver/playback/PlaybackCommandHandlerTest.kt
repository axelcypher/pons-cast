package de.axelcypher.pons.receiver.playback

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.Forget
import de.axelcypher.pons.protocol.GetBookmarks
import de.axelcypher.pons.protocol.GetStatus
import de.axelcypher.pons.protocol.OpenYouTube
import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.Pause
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Resume
import de.axelcypher.pons.protocol.Seek
import de.axelcypher.pons.protocol.SeekBy
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.protocol.Stop
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCommandHandlerTest {
    private val player = FakePlayback()
    private val list = Bookmarks(3, listOf(SharedBookmark("bookmark-id-0001", "Nachrichten", "https://news.example.org/")))
    private val handler = PlaybackCommandHandler(player, DirectMainThread, bookmarks = { list })
    private val sender = PairedSender("s".repeat(22), "Tablet", ByteArray(32), 0)

    private fun send(command: de.axelcypher.pons.protocol.Command) = handler.handle(sender, command)

    @Test
    fun `play reicht den Befehl durch und liefert den Zustand`() {
        val reply = send(Play("https://example.org/v.mp4", title = "Film", startMs = 5_000)) as Status
        assertEquals(PlaybackState.LOADING, reply.state)
        assertEquals(5_000, reply.positionMs)
        assertEquals("Film", reply.title)
        assertEquals(listOf("play https://example.org/v.mp4 5000"), player.calls)
    }

    @Test
    fun `play kann scheitern, etwa ohne Freigabe zum Öffnen`() {
        player.playReply = Failed(ErrorCode.UNSUPPORTED, "Freigabe fehlt")
        assertEquals(Failed(ErrorCode.UNSUPPORTED, "Freigabe fehlt"), send(Play("https://example.org/v.mp4")))
    }

    @Test
    fun `youtube geht an die YouTube-App`() {
        assertEquals(Done, send(OpenYouTube("dQw4w9WgXcQ", 42_000)))
        assertEquals(listOf("youtube dQw4w9WgXcQ 42000"), player.calls)
    }

    @Test
    fun `Steuerbefehle ohne Video ändern nichts und liefern IDLE`() {
        for (command in listOf(Pause, Resume, Seek(1_000), SeekBy(10_000))) {
            assertEquals(PlaybackState.IDLE, (send(command) as Status).state)
        }
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun `pause, resume und stop liefern den neuen Zustand`() {
        player.state = PlaybackState.PLAYING
        assertEquals(PlaybackState.PAUSED, (send(Pause) as Status).state)
        assertEquals(PlaybackState.PLAYING, (send(Resume) as Status).state)
        assertEquals(PlaybackState.IDLE, (send(Stop) as Status).state)
        assertEquals(listOf("pause", "resume", "stop"), player.calls)
    }

    @Test
    fun `seek und seek_by bleiben zwischen Anfang und Ende`() {
        player.state = PlaybackState.PLAYING
        player.durationMs = 60_000
        player.positionMs = 5_000
        assertEquals(0L, (send(SeekBy(-10_000)) as Status).positionMs)
        assertEquals(10_000L, (send(SeekBy(10_000)) as Status).positionMs)
        assertEquals(60_000L, (send(Seek(90_000)) as Status).positionMs)
        assertEquals(30_000L, (send(Seek(30_000)) as Status).positionMs)
    }

    @Test
    fun `ohne bekannte Dauer nur nach unten begrenzt`() {
        player.state = PlaybackState.PLAYING
        player.positionMs = 1_000
        assertEquals(3_601_000L, (send(SeekBy(3_600_000)) as Status).positionMs)
    }

    @Test
    fun `status fragt nur ab`() {
        player.state = PlaybackState.PAUSED
        assertEquals(PlaybackState.PAUSED, (send(GetStatus) as Status).state)
        assertTrue(player.calls.isEmpty())
        assertEquals(Done, send(Forget))
    }

    @Test
    fun `hängt der Main-Thread, kommt eine klare Absage`() {
        val stuck = object : MainThread {
            override fun <T> call(timeoutMs: Long, block: () -> T): T = throw TimeoutException()
        }
        val stuckHandler = PlaybackCommandHandler(player, stuck, bookmarks = { list })
        val reply = stuckHandler.handle(sender, Pause) as Failed
        assertEquals(ErrorCode.INTERNAL, reply.code)
        assertTrue(reply.message.contains("reagiert"))
        // Lesezeichen warten nicht auf den Main-Thread.
        assertEquals(list, stuckHandler.handle(sender, GetBookmarks))
        assertTrue(player.calls.isEmpty())
    }
}
