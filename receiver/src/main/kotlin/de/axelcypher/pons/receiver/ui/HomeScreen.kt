package de.axelcypher.pons.receiver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.axelcypher.pons.receiver.NameRules
import de.axelcypher.pons.receiver.NetworkStatus
import de.axelcypher.pons.receiver.PairingResult
import de.axelcypher.pons.receiver.PairingWindow
import de.axelcypher.pons.receiver.R
import de.axelcypher.pons.receiver.ReceiverRuntime
import de.axelcypher.pons.receiver.TimeText
import de.axelcypher.pons.receiver.UpdateStatus
import de.axelcypher.pons.receiver.WebStatus
import de.axelcypher.pons.receiver.store.SenderSummary
import de.axelcypher.pons.receiver.web.AccessCodes
import de.axelcypher.pons.receiver.web.LocalAddresses
import de.axelcypher.pons.update.ApkInstaller
import de.axelcypher.pons.update.InstallState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fehlende Freigaben, die der Startbildschirm erklärt. */
data class Hints(
    val overlayMissing: Boolean = false,
    val installMissing: Boolean = false,
    val localNetworkMissing: Boolean = false,
)

/** Aktionen des Startbildschirms (von [de.axelcypher.pons.receiver.MainActivity] verdrahtet). */
class HomeActions(
    val openPairing: () -> PairingWindow,
    val closePairing: () -> Unit,
    val refreshPairing: () -> Unit,
    val clearPairingResult: () -> Unit,
    val rename: (String) -> Unit,
    val removeSender: (String) -> Unit,
    val openOverlaySettings: () -> Unit,
    val openInstallSettings: () -> Unit,
    val regenerateWebCode: () -> Unit,
)

/** Startbildschirm für 960×540 dp mit Rand gegen Overscan; alles per Steuerkreuz erreichbar. */
@Composable
fun HomeScreen(runtime: ReceiverRuntime, hints: Hints, actions: HomeActions) {
    val name by runtime.name.collectAsState()
    val network by runtime.network.collectAsState()
    val pairing by runtime.pairing.collectAsState()
    val pairingResult by runtime.pairingResult.collectAsState()
    val senders by runtime.store.list.collectAsState()
    val update by runtime.update.collectAsState()
    val install by ApkInstaller.state.collectAsState()
    val web by runtime.web.collectAsState()
    val webCode by runtime.webCode.collectAsState()
    val bookmarks by runtime.bookmarks.rows.collectAsState()
    var renaming by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val window = pairing
        when {
            window != null -> PairingPanel(window, actions)
            renaming -> RenamePanel(name, onSave = { actions.rename(it); renaming = false }, onCancel = { renaming = false })
            else -> Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(name, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(networkText(network), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    val focus = remember { FocusRequester() }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TvButton(stringResource(R.string.pair), onClick = { actions.openPairing() }, primary = true, modifier = Modifier.focusRequester(focus))
                        TvButton(stringResource(R.string.rename), onClick = { renaming = true })
                    }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    pairingResult?.let { PairingNotice(it, actions.clearPairingResult) }
                    HintList(hints, update, install, actions)
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.version_label, runtime.versionLabel), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    WebPanel(web, webCode, bookmarks.size, actions.regenerateWebCode)
                    SenderList(senders, actions.removeSender, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun networkText(network: NetworkStatus): String =
    when (network) {
        is NetworkStatus.Ready -> if (network.visibleAs != null) stringResource(R.string.status_ready) else stringResource(R.string.status_announcing)
        NetworkStatus.Starting, NetworkStatus.Stopped -> stringResource(R.string.status_starting)
        is NetworkStatus.Failed -> network.message
    }

@Composable
private fun HintList(hints: Hints, update: UpdateStatus, install: InstallState, actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hints.overlayMissing) Hint(stringResource(R.string.hint_overlay), stringResource(R.string.open_settings), actions.openOverlaySettings)
        if (hints.installMissing || update == UpdateStatus.NeedsPermission) {
            Hint(stringResource(R.string.hint_install), stringResource(R.string.open_settings), actions.openInstallSettings)
        }
        if (hints.localNetworkMissing) Hint(stringResource(R.string.hint_local_network))
        when (update) {
            is UpdateStatus.Waiting -> Hint(stringResource(R.string.update_waiting, update.versionName))
            is UpdateStatus.Downloading -> Hint(stringResource(R.string.update_downloading, update.versionName))
            is UpdateStatus.Failed -> Hint(update.message)
            UpdateStatus.Idle, UpdateStatus.NeedsPermission -> Unit
        }
        when (install) {
            InstallState.Installing -> Hint(stringResource(R.string.update_installing))
            is InstallState.Failed -> Hint(stringResource(R.string.update_failed, install.message))
            else -> Unit
        }
    }
}

@Composable
private fun Hint(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (action != null) TvButton(action, onClick = onAction)
    }
}

/** Wo und mit welchem Code die Lesezeichen-Seite erreichbar ist. */
@Composable
private fun WebPanel(web: WebStatus, code: String, count: Int, onNewCode: () -> Unit) {
    var addresses by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        // Netzwerkschnittstellen abfragen kann dauern: nicht im Main-Thread.
        while (true) {
            addresses = withContext(Dispatchers.IO) { LocalAddresses.homeIpv4() }
            delay(ADDRESS_REFRESH_MS)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.web_title, count), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        val where = when {
            web !is WebStatus.Ready -> stringResource(R.string.web_unavailable)
            addresses == null -> ""
            addresses.isNullOrEmpty() -> stringResource(R.string.web_no_network)
            else -> addresses.orEmpty().joinToString("  ") { LocalAddresses.url(it, web.port) }
        }
        Text(where, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.web_code, AccessCodes.format(code)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TvButton(stringResource(R.string.web_new_code), onClick = onNewCode)
        }
    }
}

private const val ADDRESS_REFRESH_MS = 30_000L

@Composable
private fun SenderList(senders: List<SenderSummary>, onRemove: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.paired_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        if (senders.isEmpty()) {
            Text(stringResource(R.string.paired_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(senders, key = { it.id }) { sender ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(sender.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TvButton(stringResource(R.string.remove), onClick = { onRemove(sender.id) })
                }
            }
        }
    }
}

/** Ergebnis der letzten Kopplung, einige Sekunden auf dem Startbildschirm. */
@Composable
private fun PairingNotice(result: PairingResult, onTimeout: () -> Unit) {
    LaunchedEffect(result) {
        delay(PAIRING_NOTICE_MS)
        onTimeout()
    }
    val text = when (result) {
        is PairingResult.Paired -> stringResource(R.string.pairing_done, result.senderName)
        PairingResult.NotCompleted -> stringResource(R.string.pairing_not_completed)
        PairingResult.Expired -> stringResource(R.string.pairing_expired)
    }
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

private const val PAIRING_NOTICE_MS = 10_000L

@Composable
private fun PairingPanel(window: PairingWindow, actions: HomeActions) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(window) {
        while (true) {
            now = System.currentTimeMillis()
            actions.refreshPairing()
            delay(1_000)
        }
    }
    val focus = remember { FocusRequester() }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.pairing_title), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        Text(
            window.pin.chunked(3).joinToString("  "),
            fontSize = 96.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 8.sp,
            color = MaterialTheme.colorScheme.primary,
        )
        val remaining = (window.expiresAtMs - now).coerceAtLeast(0)
        Text(stringResource(R.string.pairing_remaining, TimeText.format(remaining)), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TvButton(stringResource(R.string.cancel), onClick = actions.closePairing, modifier = Modifier.focusRequester(focus))
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun RenamePanel(current: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val valid = NameRules.isValid(text.trim())
    val focus = remember { FocusRequester() }
    val save = { if (valid) onSave(text.trim()) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 160.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.rename_title), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(NameRules.MAX_LENGTH) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        Text(stringResource(R.string.rename_hint, NameRules.MAX_LENGTH), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvButton(stringResource(R.string.save), onClick = save, primary = true, enabled = valid)
            TvButton(stringResource(R.string.cancel), onClick = onCancel)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** Knopf mit deutlichem Fokus (Rahmen und Akzentfläche), bedienbar mit OK auf der Fernbedienung. */
@Composable
fun TvButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val background = when {
        focused -> MaterialTheme.colorScheme.primary
        primary -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surface
    }
    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), shape)
            .background(background, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
