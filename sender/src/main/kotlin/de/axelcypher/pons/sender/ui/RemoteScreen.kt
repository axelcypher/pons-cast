package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.sender.cast.CastMode
import de.axelcypher.pons.sender.cast.RemoteState

/** Fernbedienung: Pause/Weiter, Spulen, Positionsleiste, Stopp, Fehler in klaren Worten. */
@Composable
fun RemoteScreen(
    state: RemoteState,
    receiverName: String?,
    onTogglePause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onStop: () -> Unit,
    onProxy: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Fernseher${receiverName?.let { ": $it" } ?: ""}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            state.title ?: "Video",
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (state.mode == CastMode.YOUTUBE) {
            Panel(highlight = true) {
                Text(
                    "Das Video läuft in YouTube auf dem Fernseher. Bitte mit der Fernbedienung des Fernsehers steuern.",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        } else {
            Text(stateText(state), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            state.problem?.let { problem ->
                Panel {
                    ProblemText(problem)
                    if (state.proxyOffered) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Das Tablet kann das Video selbst an den Fernseher weiterleiten. Dafür muss das Tablet eingeschaltet und im WLAN bleiben.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(12.dp))
                        BigButton("Über das Tablet abspielen", onProxy, Modifier.fillMaxWidth())
                    }
                }
            }
            PositionBar(state, onSeekTo)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("−30 s", { onSeekBy(-30_000) }, Modifier.weight(1f), primary = false, horizontalPadding = 4.dp)
                BigButton("−10 s", { onSeekBy(-10_000) }, Modifier.weight(1f), primary = false, horizontalPadding = 4.dp)
                BigButton("+10 s", { onSeekBy(10_000) }, Modifier.weight(1f), primary = false, horizontalPadding = 4.dp)
                BigButton("+30 s", { onSeekBy(30_000) }, Modifier.weight(1f), primary = false, horizontalPadding = 4.dp)
            }
            val playing = state.status?.state == PlaybackState.PLAYING
            BigButton(if (playing) "Pause" else "Weiter", onTogglePause, Modifier.fillMaxWidth().height(88.dp))
            BigButton("Stopp", onStop, Modifier.fillMaxWidth(), primary = false)
        }
        BigButton("Zurück zur Seite", onBack, Modifier.fillMaxWidth(), primary = false)
    }
}

@Composable
private fun PositionBar(state: RemoteState, onSeekTo: (Long) -> Unit) {
    val status = state.status ?: return
    val duration = status.durationMs?.takeIf { it > 0 } ?: return
    var dragging by remember { mutableStateOf<Float?>(null) }
    val position = dragging ?: status.positionMs.coerceIn(0, duration).toFloat()
    Column {
        Slider(
            value = position,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeekTo(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..duration.toFloat(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(position.toLong()), style = MaterialTheme.typography.titleMedium)
            Text(formatTime(duration), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun stateText(state: RemoteState): String {
    val via = if (state.mode == CastMode.PROXY) " (über das Tablet)" else ""
    return when (state.status?.state) {
        null -> if (state.busy) "Wird gesendet …" else "Bereit"
        PlaybackState.IDLE -> "Nichts läuft"
        PlaybackState.LOADING -> "Lädt …$via"
        PlaybackState.PLAYING -> "Läuft$via"
        PlaybackState.PAUSED -> "Pausiert$via"
        PlaybackState.ENDED -> "Zu Ende"
        PlaybackState.ERROR -> "Fehler"
    }
}
