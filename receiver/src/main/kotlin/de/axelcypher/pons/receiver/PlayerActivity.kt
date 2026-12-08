package de.axelcypher.pons.receiver

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.receiver.playback.SeekMath
import kotlinx.coroutines.delay

/**
 * Vollbild-Player. Zeigt nur den Player aus [de.axelcypher.pons.receiver.playback.ExoPlaybackController];
 * eigener Task, damit „Zurück“ zur vorherigen App (z. B. Fernsehen) führt. Fernbedienung: OK bzw.
 * Play/Pause schaltet um, links/rechts springen 10 s, Zurück stoppt und schließt.
 */
class PlayerActivity : ComponentActivity() {
    private val controller get() = runtime.playback
    private var shownSession = 0L
    private var lastKeyAt by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        lastKeyAt = SystemClock.elapsedRealtime()
        setContent { PonsTheme { PlayerScreen() } }
    }

    override fun onStart() {
        super.onStart()
        shownSession = controller.session.value
        if (shownSession == 0L) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shownSession = controller.session.value
        lastKeyAt = SystemClock.elapsedRealtime()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) controller.onPlayerHidden(shownSession)
    }

    /** Tasten kommen über Compose ([PlayerScreen]) und, falls dort nichts den Fokus hat, über diese Rückfälle. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyUp(keyCode, event)

    /** Liefert `true`, wenn die Taste zum Player gehört (Drücken und Loslassen werden beide verbraucht). */
    private fun handleKey(event: KeyEvent): Boolean {
        val action = PlayerKeys.actionFor(event.keyCode) ?: return false
        // Zurück erst beim Loslassen, sonst landet das Loslassen in der App darunter.
        val fire = if (action == PlayerKeys.Action.CLOSE) event.action == KeyEvent.ACTION_UP else event.action == KeyEvent.ACTION_DOWN
        if (fire) {
            lastKeyAt = SystemClock.elapsedRealtime()
            perform(action, event.repeatCount)
        }
        return true
    }

    private fun perform(action: PlayerKeys.Action, repeatCount: Int) {
        when (action) {
            PlayerKeys.Action.TOGGLE -> if (repeatCount == 0) controller.togglePause()
            PlayerKeys.Action.PLAY -> controller.resume()
            PlayerKeys.Action.PAUSE -> controller.pause()
            PlayerKeys.Action.BACK_10 -> seekBy(-SEEK_STEP_MS)
            PlayerKeys.Action.FORWARD_10 -> seekBy(SEEK_STEP_MS)
            PlayerKeys.Action.SHOW -> Unit
            PlayerKeys.Action.CLOSE -> {
                controller.stop()
                finish()
            }
        }
    }

    private fun seekBy(deltaMs: Long) {
        val status = controller.status()
        if (status.state == PlaybackState.IDLE) return
        controller.seekTo(SeekMath.clamp(status.positionMs + deltaMs, status.durationMs))
    }

    @OptIn(UnstableApi::class)
    @Composable
    private fun PlayerScreen() {
        val player by controller.player.collectAsState()
        val session by controller.session.collectAsState()
        var status by remember { mutableStateOf(controller.status()) }
        LaunchedEffect(Unit) {
            while (true) {
                status = controller.status()
                delay(STATUS_POLL_MS)
            }
        }
        LaunchedEffect(session) { if (session == 0L) finish() }
        // Am Ende bzw. bei Fehlern nicht ewig ein Standbild zeigen; bei langer Pause darf der
        // Fernseher wieder in seinen Bildschirmschoner bzw. Standby (Bildschirm bleibt sonst an).
        LaunchedEffect(status.state) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            when (status.state) {
                PlaybackState.PAUSED -> {
                    delay(SCREEN_ON_WHILE_PAUSED_MS)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                PlaybackState.ENDED -> {
                    delay(CLOSE_AFTER_END_MS)
                    finish()
                }
                PlaybackState.ERROR -> {
                    delay(CLOSE_AFTER_ERROR_MS)
                    finish()
                }
                else -> Unit
            }
        }
        val focus = remember { FocusRequester() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { handleKey(it.nativeKeyEvent) }
                .focusRequester(focus)
                .focusable(),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                update = { view -> view.player = player },
                onRelease = { view -> view.player = null },
            )
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val recentKey = SystemClock.elapsedRealtime() - lastKeyAt < OVERLAY_AFTER_KEY_MS
            if (status.state != PlaybackState.PLAYING || recentKey) {
                PlayerOverlay(status, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    companion object {
        private const val SEEK_STEP_MS = 10_000L
        private const val STATUS_POLL_MS = 500L
        private const val OVERLAY_AFTER_KEY_MS = 4_000L
        private const val CLOSE_AFTER_END_MS = 10_000L
        private const val CLOSE_AFTER_ERROR_MS = 30_000L
        private const val SCREEN_ON_WHILE_PAUSED_MS = 10 * 60_000L
    }
}

/** Belegung der Fernbedienung im Player; reine Zuordnung, damit testbar. */
object PlayerKeys {
    enum class Action { TOGGLE, PLAY, PAUSE, BACK_10, FORWARD_10, SHOW, CLOSE }

    fun actionFor(keyCode: Int): Action? =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK,
            -> Action.TOGGLE
            KeyEvent.KEYCODE_MEDIA_PLAY -> Action.PLAY
            KeyEvent.KEYCODE_MEDIA_PAUSE -> Action.PAUSE
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> Action.BACK_10
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> Action.FORWARD_10
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_INFO -> Action.SHOW
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_ESCAPE -> Action.CLOSE
            else -> null
        }
}

@Composable
private fun PlayerOverlay(status: Status, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60F0F14))))
            .padding(horizontal = 56.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        status.title?.let {
            Text(it, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(stateText(status), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val duration = status.durationMs
        if (duration != null) {
            LinearProgressIndicator(
                progress = { (status.positionMs.toFloat() / duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val time = if (duration != null) "${TimeText.format(status.positionMs)} / ${TimeText.format(duration)}" else TimeText.format(status.positionMs)
            Text(time, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(stringResource(R.string.player_keys), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun stateText(status: Status): String =
    when (status.state) {
        PlaybackState.LOADING -> stringResource(R.string.player_loading)
        PlaybackState.PLAYING -> stringResource(R.string.player_playing)
        PlaybackState.PAUSED -> stringResource(R.string.player_paused)
        PlaybackState.ENDED -> stringResource(R.string.player_ended)
        PlaybackState.ERROR -> status.message ?: stringResource(R.string.player_error)
        PlaybackState.IDLE -> stringResource(R.string.player_idle)
    }
