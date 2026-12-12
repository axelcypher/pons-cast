package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.sender.PonsColors
import de.axelcypher.pons.sender.PonsDimens
import de.axelcypher.pons.sender.PonsType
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
    PageColumn(gap = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(PonsIcons.Tv, contentDescription = null, tint = PonsColors.Muted, modifier = Modifier.size(PonsDimens.ButtonIcon))
            SubText("Fernseher${receiverName?.let { ": $it" } ?: ""}")
        }
        Text(state.title ?: "Video", style = PonsType.PageTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (state.busy) ProgressBar()

        if (state.mode == CastMode.YOUTUBE) {
            Panel(highlight = true) {
                Text(
                    "Das Video läuft in YouTube auf dem Fernseher. Bitte mit der Fernbedienung des Fernsehers steuern.",
                    style = PonsType.Body,
                )
            }
            Spacer(Modifier.weight(1f))
        } else {
            val (color, text) = stateLine(state)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(color)
                CardTitle(text)
            }
            state.problem?.let { problem ->
                Panel {
                    Banner(problem)
                    if (state.proxyOffered) {
                        Text(
                            "Das Tablet kann das Video selbst an den Fernseher weiterleiten. Dafür muss das Tablet eingeschaltet und im WLAN bleiben.",
                            style = PonsType.Body,
                        )
                        PonsButton("Über das Tablet abspielen", onProxy, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Cast)
                    }
                }
            }
            PositionBar(state, onSeekTo)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("−30 s" to -30_000L, "−10 s" to -10_000L, "+10 s" to 10_000L, "+30 s" to 30_000L).forEach { (label, delta) ->
                    PonsButton(label, { onSeekBy(delta) }, Modifier.weight(1f), horizontalPadding = 4.dp)
                }
            }
            val playing = state.status?.state == PlaybackState.PLAYING
            PonsButton(
                if (playing) "Pause" else "Weiter",
                onTogglePause,
                Modifier.fillMaxWidth(),
                kind = ButtonKind.PRIMARY,
                icon = if (playing) PonsIcons.Pause else PonsIcons.Play,
            )
            PonsButton("Stopp", onStop, Modifier.fillMaxWidth(), icon = PonsIcons.Stop)
        }
        PonsButton("Zurück zur Seite", onBack, Modifier.fillMaxWidth(), icon = PonsIcons.Back)
    }
}

/** Positionsleiste: Spur 6 hoch, weißer Knopf 20 mit Hof (nur mit bekannter Dauer). */
@OptIn(ExperimentalMaterial3Api::class)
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
            modifier = Modifier.fillMaxWidth().height(PonsDimens.Button),
            thumb = {
                Box(Modifier.size(32.dp).clip(CircleShape).background(PonsColors.Surface12), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(PonsColors.Text))
                }
            },
            track = { sliderState ->
                val range = sliderState.valueRange.endInclusive - sliderState.valueRange.start
                val fraction = if (range > 0f) ((sliderState.value - sliderState.valueRange.start) / range).coerceIn(0f, 1f) else 0f
                Canvas(Modifier.fillMaxWidth().height(PonsDimens.ProgressBar)) {
                    val radius = CornerRadius(size.height / 2)
                    drawRoundRect(PonsColors.Surface16, cornerRadius = radius)
                    drawRoundRect(PonsColors.Text, topLeft = Offset.Zero, size = Size(size.width * fraction, size.height), cornerRadius = radius)
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val time = PonsType.Body.copy(fontSize = 14.sp)
            Text(formatTime(position.toLong()), style = time, color = PonsColors.Muted)
            Text(formatTime(duration), style = time, color = PonsColors.Muted)
        }
    }
}

/** Farbe des Punkts und Text zum Zustand. */
private fun stateLine(state: RemoteState): Pair<Color, String> {
    val color = when (state.status?.state) {
        null -> if (state.busy) PonsColors.Info else PonsColors.Muted
        PlaybackState.PLAYING -> PonsColors.Ok
        PlaybackState.LOADING -> PonsColors.Info
        PlaybackState.ERROR -> PonsColors.Error
        PlaybackState.IDLE, PlaybackState.PAUSED, PlaybackState.ENDED -> PonsColors.Muted
    }
    return color to stateText(state)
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
