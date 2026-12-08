package de.axelcypher.pons.receiver.playback

import de.axelcypher.pons.protocol.Command
import de.axelcypher.pons.protocol.CommandHandler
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
import de.axelcypher.pons.protocol.Reply
import de.axelcypher.pons.protocol.Resume
import de.axelcypher.pons.protocol.Seek
import de.axelcypher.pons.protocol.SeekBy
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.protocol.Stop
import java.util.concurrent.TimeoutException

/**
 * Was der Player der App können muss. Die App setzt es mit ExoPlayer um (`ExoPlaybackController`),
 * Tests mit einer Attrappe. Alle Aufrufe kommen über [MainThread] im Main-Thread an.
 */
interface PlaybackControl {
    /** Lädt und spielt das Video; liefert den neuen Zustand oder [Failed], wenn der Player nicht aufgehen kann. */
    fun play(command: Play): Reply

    /** Stoppt den eigenen Player und öffnet die YouTube-App; [Done] oder [Failed] mit UNSUPPORTED. */
    fun openYouTube(videoId: String, startMs: Long): Reply

    fun pause()

    fun resume()

    fun stop()

    fun seekTo(positionMs: Long)

    fun status(): Status
}

/** Führt Arbeit im Main-Thread aus und wartet höchstens [call]s `timeoutMs` darauf. */
interface MainThread {
    /** @throws TimeoutException wenn der Main-Thread nicht rechtzeitig dran war. */
    fun <T> call(timeoutMs: Long, block: () -> T): T
}

/**
 * Bildet die geprüften Befehle der Engine auf den Player ab (`CommandHandler` des Protokolls).
 * Läuft in den Server-Threads und wartet mit Timeout auf den Main-Thread, weil ExoPlayer nur dort
 * bedient werden darf. Steuerbefehle antworten mit dem neuen [Status], damit der Sender sofort den
 * Zustand kennt; ohne geladenes Video ändern sie nichts und liefern IDLE.
 */
class PlaybackCommandHandler(
    private val player: PlaybackControl,
    private val mainThread: MainThread,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : CommandHandler {
    override fun handle(sender: PairedSender, command: Command): Reply {
        // Lesezeichen brauchen den Player nicht und sollen nicht auf den Hauptthread warten.
        if (command == GetBookmarks) return NO_BOOKMARKS
        return try {
            mainThread.call(timeoutMs) { execute(command) }
        } catch (_: TimeoutException) {
            Failed(ErrorCode.INTERNAL, "Der Fernseher reagiert gerade nicht, bitte gleich noch einmal versuchen")
        }
    }

    internal fun execute(command: Command): Reply =
        when (command) {
            is Play -> player.play(command)
            is OpenYouTube -> player.openYouTube(command.videoId, command.startMs)
            Pause -> whenLoaded { player.pause() }
            Resume -> whenLoaded { player.resume() }
            is Seek -> whenLoaded { status -> player.seekTo(SeekMath.clamp(command.positionMs, status.durationMs)) }
            is SeekBy -> whenLoaded { status -> player.seekTo(SeekMath.clamp(status.positionMs + command.deltaMs, status.durationMs)) }
            Stop -> {
                player.stop()
                player.status()
            }
            GetStatus -> player.status()
            // Erledigt die Engine selbst, bevor sie den Handler ruft.
            Forget -> Done
            GetBookmarks -> NO_BOOKMARKS
        }

    private inline fun whenLoaded(action: (Status) -> Unit): Status {
        val before = player.status()
        if (before.state == PlaybackState.IDLE) return before
        action(before)
        return player.status()
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 5_000

        // Die Liste am Fernseher kommt mit Schritt 06; bis dahin zeigen Sender nur ihre eigenen.
        private val NO_BOOKMARKS = Failed(ErrorCode.UNSUPPORTED, "Lesezeichen kennt dieser Fernseher noch nicht")
    }
}

/** Rechnet Sprungziele: nie vor den Anfang, nie hinter das bekannte Ende. */
object SeekMath {
    fun clamp(targetMs: Long, durationMs: Long?): Long {
        val atLeastZero = targetMs.coerceAtLeast(0)
        return if (durationMs != null && durationMs > 0) atLeastZero.coerceAtMost(durationMs) else atLeastZero
    }
}
