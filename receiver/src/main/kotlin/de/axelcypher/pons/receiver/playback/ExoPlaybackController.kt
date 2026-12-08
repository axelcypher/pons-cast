package de.axelcypher.pons.receiver.playback

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Reply
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.receiver.BuildConfig
import de.axelcypher.pons.receiver.ForegroundTracker
import de.axelcypher.pons.receiver.PlayerActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * [PlaybackControl] mit ExoPlayer. Nur im Main-Thread benutzen. Der Player lebt hier (nicht in der
 * Activity), damit Befehle und `status` unabhängig vom Bildschirm funktionieren; [PlayerActivity]
 * zeigt ihn nur an. Jede Wiedergabe ist eine Sitzung ([session]); 0 heißt: Player zu.
 */
@OptIn(UnstableApi::class)
class ExoPlaybackController(
    private val context: Context,
    private val foreground: ForegroundTracker,
    private val policy: AddressPolicy = PlayerHttp.systemPolicy,
    private val baseClient: OkHttpClient = PlayerHttp.baseClient(policy),
) : PlaybackControl {
    private val playerFlow = MutableStateFlow<ExoPlayer?>(null)
    private val sessionFlow = MutableStateFlow(0L)
    private var sessionCounter = 0L
    private var title: String? = null
    private var errorMessage: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Ende oder Fehler der letzten Wiedergabe, auch nachdem der Player schon zu ist (bis zum nächsten Befehl). */
    private var outcome: Status? = null

    val player: StateFlow<ExoPlayer?> = playerFlow.asStateFlow()
    val session: StateFlow<Long> = sessionFlow.asStateFlow()

    override fun play(command: Play): Reply {
        if (!mayShowPlayer()) return Failed(ErrorCode.UNSUPPORTED, NEED_OVERLAY)
        val exo = playerFlow.value ?: createPlayer().also { playerFlow.value = it }
        val headers = HeaderPlan.from(command.headers)
        val url = command.url.toHttpUrlOrNull()
        val client = PlayerHttp.forVideo(baseClient, policy, url?.host, headers.cookie, cookieHttpsOnly = url?.isHttps != false)
        val dataSource = OkHttpDataSource.Factory(client)
            .setUserAgent(headers.userAgent ?: DEFAULT_USER_AGENT)
            .setDefaultRequestProperties(headers.common)
        val item = MediaItem.Builder()
            .setUri(command.url)
            .setMimeType(MediaKind.mimeTypeHint(command.mimeType, command.url))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(command.title).build())
            .build()
        exo.setMediaSource(DefaultMediaSourceFactory(dataSource).createMediaSource(item), command.startMs)
        exo.prepare()
        exo.playWhenReady = true
        title = command.title
        errorMessage = null
        outcome = null
        sessionCounter++
        sessionFlow.value = sessionCounter
        showPlayer(sessionCounter)
        return status()
    }

    override fun openYouTube(videoId: String, startMs: Long): Reply {
        if (!mayShowPlayer()) return Failed(ErrorCode.UNSUPPORTED, NEED_OVERLAY)
        return YouTubeOpener.open(videoId, startMs) { pkg, url ->
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) return@open false
            // Eigenen Player erst stoppen, wenn es eine YouTube-App gibt.
            stop()
            try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }

    override fun pause() {
        playerFlow.value?.pause()
    }

    override fun resume() {
        val exo = playerFlow.value ?: return
        if (exo.playerError != null) {
            errorMessage = null
            exo.prepare()
        }
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        exo.play()
    }

    /** Für die Fernbedienung: Pause, wenn es läuft oder lädt, sonst weiter. */
    fun togglePause() {
        val exo = playerFlow.value ?: return
        val running = exo.playWhenReady && exo.playerError == null && exo.playbackState != Player.STATE_ENDED
        if (running) pause() else resume()
    }

    override fun stop() {
        outcome = null
        release()
    }

    override fun seekTo(positionMs: Long) {
        playerFlow.value?.seekTo(positionMs)
    }

    override fun status(): Status {
        val exo = playerFlow.value ?: return outcome ?: Status(PlaybackState.IDLE)
        val error = exo.playerError
        val state = PlaybackStates.of(exo.playbackState, exo.playWhenReady, error != null)
        return Status(
            state = state,
            positionMs = exo.currentPosition.coerceAtLeast(0),
            durationMs = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 },
            title = title,
            message = if (error != null) errorMessage else null,
        )
    }

    /** Die Player-Activity ist weg (Zurück, Home, Ende): Wiedergabe beenden, Ende oder Fehler merken. */
    fun onPlayerHidden(session: Long) {
        if (session == 0L || session != sessionFlow.value) return
        val last = status()
        outcome = last.takeIf { it.state == PlaybackState.ENDED || it.state == PlaybackState.ERROR }
        release()
    }

    private fun release() {
        playerFlow.value?.release()
        playerFlow.value = null
        sessionFlow.value = 0L
        title = null
        errorMessage = null
    }

    private fun createPlayer(): ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            addListener(
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        errorMessage = PlaybackErrors.message(error.errorCode, httpStatus(error))
                    }
                },
            )
        }

    private fun httpStatus(error: PlaybackException): Int? =
        generateSequence(error.cause) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode

    private fun mayShowPlayer(): Boolean {
        val overlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)
        return ReceiverPolicy.mayShowPlayer(overlay, foreground.inForeground)
    }

    /**
     * Öffnet den Player. Blockiert das System den Start aus dem Hintergrund still (z. B. neuere
     * Android-Versionen trotz Overlay-Freigabe), endet die Sitzung nach [PLAYER_START_TIMEOUT_MS]
     * mit Fehler, statt ohne Bild weiterzuspielen.
     */
    private fun showPlayer(session: Long) {
        context.startActivity(
            Intent(context, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        mainHandler.postDelayed({
            if (sessionFlow.value == session && !foreground.playerVisible.value) {
                release()
                outcome = Status(PlaybackState.ERROR, message = PLAYER_BLOCKED)
            }
        }, PLAYER_START_TIMEOUT_MS)
    }

    companion object {
        const val NEED_OVERLAY: String =
            "Der Fernseher darf den Player noch nicht selbst öffnen. Bitte Pons Cast am Fernseher öffnen und es noch einmal versuchen."
        const val PLAYER_BLOCKED: String =
            "Der Fernseher hat den Player nicht geöffnet. Bitte Pons Cast am Fernseher öffnen und es noch einmal versuchen."
        private const val PLAYER_START_TIMEOUT_MS = 8_000L
        private val DEFAULT_USER_AGENT = "PonsCast/${BuildConfig.VERSION_NAME} (Linux; Android ${Build.VERSION.RELEASE})"
    }
}
