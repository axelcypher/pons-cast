package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.protocol.Pin
import de.axelcypher.pons.sender.PonsColors
import de.axelcypher.pons.sender.PonsDimens
import de.axelcypher.pons.sender.PonsType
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
    PageColumn {
        PageTitle("Fernseher")

        if (needsLocalNetwork) {
            Panel(highlight = true) {
                CardTitle("Pons Cast muss Geräte im WLAN sehen dürfen, um den Fernseher zu finden.")
                PonsButton("Erlauben", onAllowLocalNetwork, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Wifi)
            }
        }

        when (pairing) {
            PairingState.Idle -> {
                if (paired.isNotEmpty()) PairedList(paired, selectedId, onSelect, onRemove)
                NewReceiver(found, needsLocalNetwork, onBeginPairing)
            }
            is PairingState.Working -> Panel {
                CardTitle("Verbinde mit ${pairing.receiverName} …")
                ProgressBar()
            }
            is PairingState.NeedPin -> Panel(highlight = true) {
                CardTitle("Bitte die Zahl eingeben, die der Fernseher zeigt.")
                pairing.problem?.let { Banner(it) }
                PinField(onPin)
                PonsButton("Abbrechen", onPairingDone, Modifier.fillMaxWidth())
            }
            is PairingState.Paired -> Panel(highlight = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(PonsIcons.Ok, contentDescription = null, tint = PonsColors.Ok, modifier = Modifier.size(PonsDimens.Icon))
                    CardTitle("Verbunden mit ${pairing.receiverName}.", Modifier.weight(1f))
                }
                pairing.warning?.let { Banner(it) }
                PonsButton("Fertig", onPairingDone, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY)
            }
            is PairingState.Problem -> Panel {
                Banner(pairing.message)
                PonsButton("Zurück", onPairingDone, Modifier.fillMaxWidth(), icon = PonsIcons.Back)
            }
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap)) {
                Icon(PonsIcons.App, contentDescription = null, modifier = Modifier.size(24.dp))
                SubText("Pons Cast $versionLabel")
            }
            UpdateInfo(update, onUpdate)
        }
        PonsButton("Zurück", onBack, Modifier.fillMaxWidth(), icon = PonsIcons.Back)
    }
}

@Composable
private fun PairedList(paired: List<PairedReceiver>, selectedId: String?, onSelect: (PairedReceiver) -> Unit, onRemove: (PairedReceiver) -> Unit) {
    val active = paired.firstOrNull { it.id == selectedId } ?: paired.first()
    Panel {
        CardTitle("Verbundene Fernseher")
        paired.forEach { receiver ->
            val isActive = receiver.id == active.id
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider(color = PonsColors.Divider, modifier = Modifier.padding(bottom = 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(PonsIcons.Tv, contentDescription = null, modifier = Modifier.size(PonsDimens.Icon))
                    Text(
                        receiver.name,
                        style = PonsType.Body.copy(fontSize = 16.sp, fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal),
                        modifier = Modifier.weight(1f),
                    )
                    if (isActive) Badge("wird benutzt", PonsColors.Ok)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap)) {
                    if (!isActive) PonsButton("Benutzen", { onSelect(receiver) }, Modifier.weight(1f), kind = ButtonKind.PRIMARY)
                    PonsButton("Entfernen", { onRemove(receiver) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun NewReceiver(found: List<FoundReceiver>, needsLocalNetwork: Boolean, onBeginPairing: (FoundReceiver) -> Unit) {
    Panel {
        CardTitle("Neuen Fernseher verbinden")
        Text("1. Am Fernseher Pons Cast öffnen und „Koppeln“ drücken.\n2. Hier den Namen des Fernsehers antippen.", style = PonsType.Body)
        if (found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap)) {
                if (!needsLocalNetwork) Spinner()
                SubText(if (needsLocalNetwork) "Suche ist erst nach der Erlaubnis möglich." else "Suche Fernseher im WLAN …")
            }
        }
        found.forEach { receiver ->
            PonsButton(receiver.name, { onBeginPairing(receiver) }, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Tv)
        }
    }
}

/** Sechs Ziffernfelder 40 × 48 (passen aufs Handy); meldet die PIN, sobald alle Ziffern da sind. */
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
                            .size(width = PonsDimens.PinWidth, height = PonsDimens.PinHeight)
                            .border(
                                width = if (current) 2.dp else 1.dp,
                                color = if (current) PonsColors.Text else PonsColors.PinLine,
                                shape = RoundedCornerShape(PonsDimens.PinCorner),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(pin.getOrNull(index)?.toString().orEmpty(), style = PonsType.Pin)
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
        is UpdateState.Available ->
            PonsButton("Neue Version ${update.versionName} installieren", onUpdate, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Download)
        is UpdateState.Downloading -> {
            Text("Update wird geladen … ${update.percent} %", style = PonsType.Body)
            ProgressBar(progress = { update.percent / 100f })
        }
        UpdateState.NeedsPermission -> {
            Text("Bitte in den Einstellungen erlauben, dass Pons Cast Updates installiert.", style = PonsType.Body)
            PonsButton("Einstellungen öffnen", onUpdate, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Settings)
        }
        is UpdateState.Failed -> Banner(update.message)
    }
}
