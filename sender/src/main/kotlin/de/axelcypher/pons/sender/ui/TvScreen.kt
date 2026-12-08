package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.protocol.Pin
import de.axelcypher.pons.sender.cast.FoundReceiver
import de.axelcypher.pons.sender.cast.PairingState
import de.axelcypher.pons.sender.update.UpdateState

/** Fernseher verwalten und koppeln, dazu Version und Update. */
@Composable
fun TvScreen(
    paired: List<PairedReceiver>,
    selectedId: String?,
    found: List<FoundReceiver>,
    pairing: PairingState,
    needsLocalNetwork: Boolean,
    versionLabel: String,
    update: UpdateState,
    onAllowLocalNetwork: () -> Unit,
    onSelect: (PairedReceiver) -> Unit,
    onRemove: (PairedReceiver) -> Unit,
    onBeginPairing: (FoundReceiver) -> Unit,
    onPin: (String) -> Unit,
    onPairingDone: () -> Unit,
    onUpdate: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Fernseher", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)

        if (needsLocalNetwork) {
            Panel(highlight = true) {
                Text("Pons Cast muss Geräte im WLAN sehen dürfen, um den Fernseher zu finden.", style = MaterialTheme.typography.titleLarge)
                BigButton("Erlauben", onAllowLocalNetwork, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        }

        when (pairing) {
            PairingState.Idle -> {
                if (paired.isNotEmpty()) PairedList(paired, selectedId, onSelect, onRemove)
                NewReceiver(found, needsLocalNetwork, onBeginPairing)
            }
            is PairingState.Working -> Panel {
                Text("Verbinde mit ${pairing.receiverName} …", style = MaterialTheme.typography.titleLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            is PairingState.NeedPin -> Panel(highlight = true) {
                Text("Bitte die Zahl eingeben, die der Fernseher zeigt.", style = MaterialTheme.typography.titleLarge)
                pairing.problem?.let { ProblemText(it, Modifier.padding(top = 8.dp)) }
                PinField(onPin, Modifier.padding(top = 16.dp))
                BigButton("Abbrechen", onPairingDone, Modifier.fillMaxWidth().padding(top = 16.dp), primary = false)
            }
            is PairingState.Paired -> Panel(highlight = true) {
                Text("Verbunden mit ${pairing.receiverName}.", style = MaterialTheme.typography.titleLarge)
                pairing.warning?.let { ProblemText(it, Modifier.padding(top = 8.dp)) }
                BigButton("Fertig", onPairingDone, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            is PairingState.Problem -> Panel {
                ProblemText(pairing.message)
                BigButton("Zurück", onPairingDone, Modifier.fillMaxWidth().padding(top = 12.dp), primary = false)
            }
        }

        Panel {
            Text("Pons Cast $versionLabel", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            UpdateInfo(update, onUpdate)
        }
        BigButton("Zurück", onBack, Modifier.fillMaxWidth(), primary = false)
    }
}

@Composable
private fun PairedList(paired: List<PairedReceiver>, selectedId: String?, onSelect: (PairedReceiver) -> Unit, onRemove: (PairedReceiver) -> Unit) {
    val active = paired.firstOrNull { it.id == selectedId } ?: paired.first()
    Panel {
        Text("Verbundene Fernseher", style = MaterialTheme.typography.titleLarge)
        paired.forEach { receiver ->
            Column(Modifier.padding(top = 16.dp)) {
                Text(
                    receiver.name + if (receiver.id == active.id) " (wird benutzt)" else "",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (receiver.id == active.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (receiver.id != active.id) BigButton("Benutzen", { onSelect(receiver) }, Modifier.weight(1f))
                    BigButton("Entfernen", { onRemove(receiver) }, Modifier.weight(1f), primary = false)
                }
            }
        }
    }
}

@Composable
private fun NewReceiver(found: List<FoundReceiver>, needsLocalNetwork: Boolean, onBeginPairing: (FoundReceiver) -> Unit) {
    Panel {
        Text("Neuen Fernseher verbinden", style = MaterialTheme.typography.titleLarge)
        Text(
            "1. Am Fernseher Pons Cast öffnen und „Koppeln“ drücken.\n2. Hier den Namen des Fernsehers antippen.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (found.isEmpty()) {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!needsLocalNetwork) CircularProgressIndicator(Modifier.size(28.dp))
                Text(
                    if (needsLocalNetwork) "Suche ist erst nach der Erlaubnis möglich." else "Suche Fernseher im WLAN …",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        found.forEach { receiver ->
            BigButton(receiver.name, { onBeginPairing(receiver) }, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

/** Sechs große Ziffernfelder; meldet die PIN, sobald alle Ziffern da sind. */
@Composable
private fun PinField(onComplete: (String) -> Unit, modifier: Modifier = Modifier) {
    var pin by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = pin,
        onValueChange = { value ->
            val digits = value.filter(Char::isDigit).take(Pin.LENGTH)
            pin = digits
            if (digits.length == Pin.LENGTH) {
                onComplete(digits)
                pin = ""
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = modifier.focusRequester(focus),
        decorationBox = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(Pin.LENGTH) { index ->
                    val current = index == pin.length
                    Box(
                        Modifier
                            .size(width = 52.dp, height = 72.dp)
                            .border(
                                width = if (current) 3.dp else 2.dp,
                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(pin.getOrNull(index)?.toString().orEmpty(), style = MaterialTheme.typography.headlineMedium)
                    }
                }
            }
        },
    )
}

@Composable
private fun UpdateInfo(update: UpdateState, onUpdate: () -> Unit) {
    when (update) {
        UpdateState.None -> Unit
        is UpdateState.Available -> BigButton("Neue Version ${update.versionName} installieren", onUpdate, Modifier.fillMaxWidth().padding(top = 12.dp))
        is UpdateState.Downloading -> {
            Text("Update wird geladen … ${update.percent} %", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            LinearProgressIndicator(progress = { update.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        UpdateState.NeedsPermission -> {
            Text("Bitte in den Einstellungen erlauben, dass Pons Cast Updates installiert.", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            BigButton("Einstellungen öffnen", onUpdate, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        is UpdateState.Failed -> ProblemText(update.message, Modifier.padding(top = 12.dp))
    }
}
