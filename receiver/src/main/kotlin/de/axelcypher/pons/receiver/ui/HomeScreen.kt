package de.axelcypher.pons.receiver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.axelcypher.pons.receiver.NameRules
import de.axelcypher.pons.receiver.NetworkStatus
import de.axelcypher.pons.receiver.PairingResult
import de.axelcypher.pons.receiver.PairingWindow
import de.axelcypher.pons.receiver.PonsColors
import de.axelcypher.pons.receiver.PonsShapes
import de.axelcypher.pons.receiver.PonsSizes
import de.axelcypher.pons.receiver.PonsType
import de.axelcypher.pons.receiver.R
import de.axelcypher.pons.receiver.ReceiverRuntime
import de.axelcypher.pons.receiver.TimeText
import de.axelcypher.pons.receiver.Tone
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
    /** Liefert `false`, wenn das Entfernen gescheitert ist (der Startbildschirm meldet es). */
    val removeSender: (String) -> Boolean,
    val openOverlaySettings: () -> Unit,
    val openInstallSettings: () -> Unit,
    val regenerateWebCode: () -> Unit,
)

/**
 * Startbildschirm für 960×540 dp mit Rand gegen Overscan (48 seitlich, 32 oben/unten); alles per
 * Steuerkreuz erreichbar. Links Name, Status, Knöpfe und Version, rechts Lesezeichen-Seite und
 * gekoppelte Geräte, Hinweise als Leisten über die volle Breite unten.
 */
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
    var removeFailures by remember { mutableIntStateOf(0) }
    var toastVisible by remember { mutableStateOf(false) }
    LaunchedEffect(removeFailures) {
        if (removeFailures > 0) {
            toastVisible = true
            delay(TOAST_MS)
            toastVisible = false
        }
    }

    Backdrop {
        val window = pairing
        when {
            window != null -> PairingPanel(window, actions)
            renaming -> RenamePanel(name, onSave = { actions.rename(it); renaming = false }, onCancel = { renaming = false })
            else -> Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = PonsSizes.EdgeX, vertical = PonsSizes.EdgeY),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        AppLine()
                        Text(name, style = PonsType.Title, color = PonsColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            networkText(network),
                            style = PonsType.Text,
                            color = if (network is NetworkStatus.Failed) PonsColors.Error else PonsColors.Muted,
                        )
                        val focus = remember { FocusRequester() }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            TvButton(
                                stringResource(R.string.pair),
                                onClick = { actions.openPairing() },
                                primary = true,
                                icon = PonsIcons.Plus,
                                modifier = Modifier.focusRequester(focus),
                            )
                            TvButton(stringResource(R.string.rename), onClick = { renaming = true }, icon = PonsIcons.Edit)
                        }
                        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                        Text(stringResource(R.string.version_label, runtime.versionLabel), style = PonsType.Text, color = PonsColors.Muted)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        WebPanel(web, webCode, bookmarks.size, actions.regenerateWebCode)
                        SenderList(senders, onRemove = { if (!actions.removeSender(it)) removeFailures++ }, Modifier.weight(1f))
                    }
                }
                NoticeStrip(pairingResult, hints, update, install, actions)
            }
        }
        if (toastVisible) TvToast(stringResource(R.string.remove_failed))
    }
}

private const val TOAST_MS = 3_500L
private val NOTICE_MAX_HEIGHT = 190.dp

/** App-Zeile: Zeichen und Name der App, gedämpft. */
@Composable
private fun AppLine() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(PonsIcons.App, contentDescription = null, tint = PonsColors.Muted, modifier = Modifier.size(30.dp))
        Text(stringResource(R.string.app_name), style = PonsType.Text, color = PonsColors.Muted)
    }
}

@Composable
private fun networkText(network: NetworkStatus): String =
    when (network) {
        is NetworkStatus.Ready -> if (network.visibleAs != null) stringResource(R.string.status_ready) else stringResource(R.string.status_announcing)
        NetworkStatus.Starting, NetworkStatus.Stopped -> stringResource(R.string.status_starting)
        is NetworkStatus.Failed -> network.message
    }

/** Kopplungs-Ergebnis und Hinweise als Leisten über die volle Breite unten. */
@Composable
private fun NoticeStrip(result: PairingResult?, hints: Hints, update: UpdateStatus, install: InstallState, actions: HomeActions) {
    // Höchstens etwa drei Leisten sichtbar, der Rest rollt (Fokus auf einem Knopf holt ihn ins Bild),
    // damit Name, Knöpfe und Version links nie verdeckt werden.
    Column(
        Modifier.heightIn(max = NOTICE_MAX_HEIGHT).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        result?.let { PairingNotice(it, actions.clearPairingResult) }
        if (hints.overlayMissing) TvBanner(Tone.WARN, stringResource(R.string.hint_overlay), stringResource(R.string.open_settings), actions.openOverlaySettings)
        if (hints.installMissing || update == UpdateStatus.NeedsPermission) {
            TvBanner(Tone.INFO, stringResource(R.string.hint_install), stringResource(R.string.open_settings), actions.openInstallSettings)
        }
        if (hints.localNetworkMissing) TvBanner(Tone.WARN, stringResource(R.string.hint_local_network))
        when (update) {
            is UpdateStatus.Waiting -> TvBanner(Tone.INFO, stringResource(R.string.update_waiting, update.versionName))
            is UpdateStatus.Downloading -> TvBanner(Tone.INFO, stringResource(R.string.update_downloading, update.versionName))
            is UpdateStatus.Failed -> TvBanner(Tone.ERROR, update.message)
            UpdateStatus.Idle, UpdateStatus.NeedsPermission -> Unit
        }
        when (install) {
            InstallState.Installing -> TvBanner(Tone.INFO, stringResource(R.string.update_installing))
            is InstallState.Failed -> TvBanner(Tone.ERROR, stringResource(R.string.update_failed, install.message))
            else -> Unit
        }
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
            .panel()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.web_title, count), style = PonsType.Text, color = PonsColors.Text)
        val reachable = web is WebStatus.Ready && !addresses.isNullOrEmpty()
        val where = when {
            web !is WebStatus.Ready -> stringResource(R.string.web_unavailable)
            addresses == null -> ""
            addresses.isNullOrEmpty() -> stringResource(R.string.web_no_network)
            else -> addresses.orEmpty().joinToString("  ") { LocalAddresses.url(it, web.port) }
        }
        Text(where, style = PonsType.TextStrong, color = if (reachable || where.isEmpty()) PonsColors.Text else PonsColors.Warn)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val formatted = AccessCodes.format(code)
            val line = stringResource(R.string.web_code, formatted)
            val at = line.lastIndexOf(formatted)
            Text(
                buildAnnotatedString {
                    append(line)
                    if (at >= 0 && formatted.isNotEmpty()) addStyle(SpanStyle(fontWeight = FontWeight.Bold), at, at + formatted.length)
                },
                style = PonsType.Text,
                color = PonsColors.Text,
                maxLines = 1,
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
        Text(stringResource(R.string.paired_title), style = PonsType.TextStrong, color = PonsColors.Text)
        if (senders.isEmpty()) {
            Text(stringResource(R.string.paired_empty), style = PonsType.Text, color = PonsColors.Muted)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(senders, key = { it.id }) { sender ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .panel()
                        .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(PonsIcons.Tablet, contentDescription = null, tint = PonsColors.Text, modifier = Modifier.size(PonsSizes.Icon))
                    Text(sender.name, style = PonsType.Text, color = PonsColors.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TvButton(stringResource(R.string.remove), onClick = { onRemove(sender.id) })
                }
            }
        }
    }
}

/** Ergebnis der letzten Kopplung, einige Sekunden als Leiste unten. */
@Composable
private fun PairingNotice(result: PairingResult, onTimeout: () -> Unit) {
    LaunchedEffect(result) {
        delay(PAIRING_NOTICE_MS)
        onTimeout()
    }
    when (result) {
        is PairingResult.Paired -> TvBanner(Tone.OK, stringResource(R.string.pairing_done, result.senderName))
        PairingResult.NotCompleted -> TvBanner(Tone.WARN, stringResource(R.string.pairing_not_completed))
        PairingResult.Expired -> TvBanner(Tone.WARN, stringResource(R.string.pairing_expired))
    }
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
        modifier = Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Icon(PonsIcons.App, contentDescription = null, tint = PonsColors.Text, modifier = Modifier.size(48.dp))
        Text(stringResource(R.string.pairing_title), style = PonsType.Title, color = PonsColors.Text, textAlign = TextAlign.Center)
        Text(window.pin.chunked(3).joinToString("  "), style = PonsType.Pin, color = PonsColors.Text)
        val remaining = (window.expiresAtMs - now).coerceAtLeast(0)
        Text(stringResource(R.string.pairing_remaining, TimeText.format(remaining)), style = PonsType.Text, color = PonsColors.Muted)
        TvButton(stringResource(R.string.cancel), onClick = actions.closePairing, modifier = Modifier.focusRequester(focus))
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun RenamePanel(current: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val valid = NameRules.isValid(text.trim())
    val focus = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    val save = { if (valid) onSave(text.trim()) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 160.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.rename_title), style = PonsType.Title, color = PonsColors.Text)
        // Eingabefeld: Weiß 8 %, Rand 14 %; im Fokus 3 px weißer Rand.
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(NameRules.MAX_LENGTH) },
            singleLine = true,
            textStyle = PonsType.Text.copy(color = PonsColors.Text),
            cursorBrush = SolidColor(PonsColors.Text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .onFocusChanged { fieldFocused = it.isFocused },
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PonsSizes.FieldHeight)
                        .background(PonsColors.Fill, PonsShapes.Control)
                        .border(
                            if (fieldFocused) 3.dp else 1.dp,
                            if (fieldFocused) PonsColors.Text else PonsColors.FillBorder,
                            PonsShapes.Control,
                        )
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { inner() }
            },
        )
        Text(stringResource(R.string.rename_hint, NameRules.MAX_LENGTH), style = PonsType.Text, color = PonsColors.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvButton(stringResource(R.string.save), onClick = save, primary = true, enabled = valid, icon = PonsIcons.Check)
            TvButton(stringResource(R.string.cancel), onClick = onCancel)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
