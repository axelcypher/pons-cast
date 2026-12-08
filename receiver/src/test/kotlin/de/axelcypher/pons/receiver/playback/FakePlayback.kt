package de.axelcypher.pons.receiver.playback

import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Reply
import de.axelcypher.pons.protocol.Status

/** Attrappe des Players: merkt sich Aufrufe und spielt einen einfachen Zustand nach. */
class FakePlayback : PlaybackControl {
    val calls = mutableListOf<String>()
    var state = PlaybackState.IDLE
    var positionMs = 0L
    var durationMs: Long? = null
    var title: String? = null
    var playReply: Reply? = null

    override fun play(command: Play): Reply {
        calls += "play ${command.url} ${command.startMs}"
        playReply?.let { return it }
        state = PlaybackState.LOADING
        positionMs = command.startMs
        title = command.title
        return status()
    }

    override fun openYouTube(videoId: String, startMs: Long): Reply {
        calls += "youtube $videoId $startMs"
        state = PlaybackState.IDLE
        return Done
    }

    override fun pause() {
        calls += "pause"
        state = PlaybackState.PAUSED
    }

    override fun resume() {
        calls += "resume"
        state = PlaybackState.PLAYING
    }

    override fun stop() {
        calls += "stop"
        state = PlaybackState.IDLE
        positionMs = 0
        title = null
    }

    override fun seekTo(positionMs: Long) {
        calls += "seek $positionMs"
        this.positionMs = positionMs
    }

    override fun status(): Status = Status(state, positionMs, durationMs, title)
}

/** Führt sofort im aufrufenden Thread aus. */
object DirectMainThread : MainThread {
    override fun <T> call(timeoutMs: Long, block: () -> T): T = block()
}
