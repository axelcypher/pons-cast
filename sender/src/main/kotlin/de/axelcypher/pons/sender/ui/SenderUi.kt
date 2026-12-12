package de.axelcypher.pons.sender.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.YouTubeLinks
import de.axelcypher.pons.sender.AppGraph
import de.axelcypher.pons.sender.PonsColors
import de.axelcypher.pons.sender.PonsDimens
import de.axelcypher.pons.sender.PonsType
import de.axelcypher.pons.sender.browser.AddressInput
import de.axelcypher.pons.sender.browser.BrowserController
import de.axelcypher.pons.sender.cast.CastMode
import de.axelcypher.pons.sender.cast.PairingState
import de.axelcypher.pons.sender.cast.PlayBuilder
import de.axelcypher.pons.sender.cast.Problems
import de.axelcypher.pons.sender.detect.VideoCandidate
import de.axelcypher.pons.sender.detect.VideoKind
import de.axelcypher.pons.sender.store.Bookmark
import de.axelcypher.pons.sender.store.Bookmarks
import de.axelcypher.pons.sender.update.UpdateState
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bildschirme der App; die Startseite ist Teil des Browsers. */
enum class Screen { HOME, BROWSER, TV, REMOTE }

/** Was die Activity für die Oberfläche bereitstellt (Berechtigungen, Systemdialoge). */
class SenderUiHost(
    val versionLabel: String,
    val needsLocalNetwork: Boolean,
    val requestLocalNetwork: () -> Unit,
    val requestNotifications: () -> Unit,
    val openUpdatePermission: () -> Unit,
    /** Von einer anderen App geteilte Adresse, die noch zu öffnen ist. */
    val sharedLink: StateFlow<String?>,
    val sharedLinkOpened: () -> Unit,
)

@Composable
fun SenderUi(graph: AppGraph, browser: BrowserController, host: SenderUiHost) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var notice by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<List<VideoCandidate>?>(null) }
    var editingBookmark by remember { mutableStateOf<Bookmark?>(null) }
    val scope = graph.scope

    val browserState by browser.state.collectAsState()
    val candidates by graph.detector.candidates.collectAsState()
    val receivers by graph.receivers.state.collectAsState()
    val remote by graph.cast.state.collectAsState()
    val bookmarks by graph.bookmarks.collectAsState()
    val sharedBookmarks by graph.sharedBookmarks.state.collectAsState()
    val found by graph.discovery.receivers.collectAsState()
    val pairing by graph.pairing.state.collectAsState()
    val update by graph.updates.state.collectAsState()

    val youTubeId = browserState.url?.let(YouTubeLinks::videoId)
    val shared by host.sharedLink.collectAsState()

    fun open(url: String) {
        browser.load(url)
        screen = Screen.BROWSER
    }

    // Geteilter Link: im Browser öffnen; bei YouTube erscheint dort der YouTube-Knopf.
    LaunchedEffect(shared) {
        shared?.let {
            open(it)
            host.sharedLinkOpened()
        }
    }

    fun castVideo(candidate: VideoCandidate) {
        if (receivers.selected == null) {
            notice = Problems.NO_RECEIVER
            screen = Screen.TV
            return
        }
        try {
            val start = candidate.positionMs ?: graph.detector.pagePositionMs() ?: 0
            val play = PlayBuilder.build(candidate, browser.page(), browser.cookieFor(candidate.url), start)
            browser.pauseVideos()
            graph.cast.play(play)
            screen = Screen.REMOTE
        } catch (e: ProtocolException) {
            notice = Problems.of(e)
        }
    }

    fun castYouTube(videoId: String) {
        if (receivers.selected == null) {
            notice = Problems.NO_RECEIVER
            screen = Screen.TV
            return
        }
        browser.pauseVideos()
        val page = browser.page()
        graph.cast.openYouTube(videoId, PlayBuilder.youTubeStartMs(page.url, graph.detector.pagePositionMs()), PlayBuilder.cleanTitle(page.title))
        screen = Screen.REMOTE
    }

    BackHandler(enabled = screen != Screen.HOME || browserState.fullscreen != null) {
        when {
            browserState.fullscreen != null -> browser.exitFullscreen()
            screen == Screen.BROWSER && browserState.canGoBack -> browser.back()
            screen == Screen.TV -> {
                graph.pairing.reset()
                screen = if (browserState.url != null) Screen.BROWSER else Screen.HOME
            }
            screen == Screen.REMOTE -> screen = if (browserState.url != null) Screen.BROWSER else Screen.HOME
            else -> screen = Screen.HOME
        }
    }

    // Kein eigener Hintergrund: Das Fenster zeigt das Hintergrundbild unter dem Schleier (MainActivity).
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            when (screen) {
                Screen.HOME, Screen.BROWSER -> Column(Modifier.fillMaxSize()) {
                    TopBar(
                        url = browserState.url.takeIf { screen == Screen.BROWSER },
                        canGoBack = screen == Screen.BROWSER && browserState.canGoBack,
                        canGoForward = screen == Screen.BROWSER && browserState.canGoForward,
                        bookmarked = screen == Screen.BROWSER && Bookmarks.contains(bookmarks, browserState.url),
                        onHome = { screen = Screen.HOME },
                        onBack = { if (screen == Screen.HOME) screen = Screen.BROWSER else browser.back() },
                        onForward = browser::forward,
                        onReload = browser::reload,
                        onSubmit = { input -> AddressInput.toUrl(input)?.let(::open) },
                        onStar = {
                            val url = browserState.url ?: return@TopBar
                            if (Bookmarks.contains(bookmarks, url)) {
                                editingBookmark = bookmarks.firstOrNull { it.url == url }
                            } else {
                                graph.updateBookmarks { Bookmarks.add(it, browserState.title.orEmpty(), url) }
                            }
                        },
                        onTv = { screen = Screen.TV },
                        showBrowserControls = screen == Screen.BROWSER,
                    )
                    if (screen == Screen.BROWSER && browserState.progress < 100) {
                        LinearProgressIndicator(
                            progress = { browserState.progress / 100f },
                            modifier = Modifier.fillMaxWidth().height(PonsDimens.PageProgress),
                            color = PonsColors.Text,
                            trackColor = PonsColors.Line,
                            strokeCap = StrokeCap.Butt,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    } else if (screen == Screen.BROWSER) {
                        Spacer(Modifier.height(PonsDimens.PageProgress))
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // Die WebView bleibt erhalten, auf der Startseite nur unsichtbar (dort scheint der Hintergrund durch).
                        WebViewHost(browser, browserState.generation, visible = screen == Screen.BROWSER)
                        if (screen == Screen.HOME) {
                            val selectedId = receivers.selected?.id
                            // Gemeinsame Lesezeichen beim Öffnen, Zurückkehren und Wechsel des Fernsehers holen.
                            LifecycleResumeEffect(selectedId) {
                                graph.sharedBookmarks.refresh(selectedId)
                                onPauseOrDispose { }
                            }
                            Box(Modifier.fillMaxSize()) {
                                HomeScreen(
                                    bookmarks = bookmarks,
                                    shared = sharedBookmarks.itemsFor(selectedId),
                                    onOpen = ::open,
                                    onRename = { b, title -> graph.updateBookmarks { Bookmarks.rename(it, b.url, title) } },
                                    onDelete = { b -> graph.updateBookmarks { Bookmarks.remove(it, b.url) } },
                                    needsTv = receivers.list.isEmpty(),
                                    onTv = { screen = Screen.TV },
                                )
                            }
                        }
                    }
                    BottomBar(
                        showCast = screen == Screen.BROWSER,
                        youTubeId = youTubeId,
                        candidates = candidates,
                        remoteActive = remote.mode != CastMode.NONE,
                        remoteTitle = remote.title,
                        onCast = { list -> if (list.size == 1) castVideo(list.first()) else choosing = list.take(5) },
                        onYouTube = ::castYouTube,
                        onRemote = { screen = Screen.REMOTE },
                    )
                }
                Screen.TV -> TvScreen(
                    paired = receivers.list,
                    selectedId = receivers.selected?.id,
                    found = found.values.sortedBy { it.name },
                    pairing = pairing,
                    needsLocalNetwork = host.needsLocalNetwork,
                    versionLabel = host.versionLabel,
                    update = update,
                    onAllowLocalNetwork = host.requestLocalNetwork,
                    onSelect = { receiver ->
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { graph.receivers.select(receiver.id) }
                            graph.cast.receiverChanged()
                            if (!saved) notice = Problems.SAVE_FAILED
                        }
                    },
                    onRemove = { receiver ->
                        scope.launch {
                            graph.cast.forget(receiver)
                            graph.sharedBookmarks.forget(receiver.id)
                            val saved = withContext(Dispatchers.IO) { graph.receivers.remove(receiver.id) }
                            graph.cast.receiverChanged()
                            if (!saved) notice = Problems.SAVE_FAILED
                        }
                    },
                    onBeginPairing = graph.pairing::begin,
                    onPin = graph.pairing::confirm,
                    onPairingDone = {
                        val paired = pairing is PairingState.Paired
                        graph.pairing.reset()
                        if (paired) {
                            graph.cast.receiverChanged()
                            screen = if (browserState.url != null) Screen.BROWSER else Screen.HOME
                        }
                    },
                    onUpdate = {
                        if (update == UpdateState.NeedsPermission) host.openUpdatePermission() else graph.updates.installNow()
                    },
                    onBack = {
                        graph.pairing.reset()
                        screen = if (browserState.url != null) Screen.BROWSER else Screen.HOME
                    },
                )
                Screen.REMOTE -> {
                    LifecycleResumeEffect(Unit) {
                        val job = scope.launch {
                            while (true) {
                                graph.cast.refresh()
                                delay(1_000)
                            }
                        }
                        onPauseOrDispose { job.cancel() }
                    }
                    RemoteScreen(
                        state = remote,
                        receiverName = receivers.selected?.name,
                        onTogglePause = { graph.cast.togglePause() },
                        onSeekBy = { graph.cast.seekBy(it) },
                        onSeekTo = { graph.cast.seekTo(it) },
                        onStop = { graph.cast.stop() },
                        onProxy = {
                            host.requestNotifications()
                            graph.cast.playViaProxy()
                        },
                        onBack = { screen = if (browserState.url != null) Screen.BROWSER else Screen.HOME },
                    )
                }
            }
            browserState.fullscreen?.let { view ->
                AndroidView(
                    factory = { context ->
                        FrameLayout(context).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            (view.parent as? ViewGroup)?.removeView(view)
                            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    editingBookmark?.let { bookmark ->
        BookmarkDialog(
            bookmark = bookmark,
            onDismiss = { editingBookmark = null },
            onRename = { title ->
                graph.updateBookmarks { Bookmarks.rename(it, bookmark.url, title) }
                editingBookmark = null
            },
            onDelete = {
                graph.updateBookmarks { Bookmarks.remove(it, bookmark.url) }
                editingBookmark = null
            },
        )
    }

    choosing?.let { list ->
        PonsDialog(
            onDismiss = { choosing = null },
            title = "Welches Video?",
            buttons = { DialogButton("Abbrechen") { choosing = null } },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(PonsDimens.Gap)) {
                list.forEachIndexed { index, candidate ->
                    PonsButton(
                        describe(index, candidate),
                        { choosing = null; castVideo(candidate) },
                        Modifier.fillMaxWidth(),
                        kind = if (index == 0) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
                    )
                }
            }
        }
    }

    notice?.let { text ->
        PonsDialog(onDismiss = { notice = null }, title = text, buttons = { DialogButton("OK") { notice = null } })
    }

    LaunchedEffect(Unit) { graph.updates.checkIfDue() }
}

private fun describe(index: Int, candidate: VideoCandidate): String {
    val kind = when (candidate.kind) {
        VideoKind.HLS, VideoKind.DASH -> "Stream"
        VideoKind.PROGRESSIVE -> "Videodatei"
        VideoKind.GUESS -> "vermutlich Video"
    }
    val host = runCatching { URI(candidate.url).host }.getOrNull()?.removePrefix("www.").orEmpty()
    return "Video ${index + 1}: $kind${if (host.isNotEmpty()) " von $host" else ""}${if (index == 0) " (empfohlen)" else ""}"
}

@Composable
private fun WebViewHost(browser: BrowserController, generation: Int, visible: Boolean) {
    // Neu aufbauen, wenn die WebView nach einem Absturz ersetzt wurde.
    androidx.compose.runtime.key(generation) {
        AndroidView(
            factory = {
                val view = browser.webView
                (view.parent as? ViewGroup)?.removeView(view)
                view
            },
            update = { it.visibility = if (visible) View.VISIBLE else View.INVISIBLE },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Leiste oben. Schmal (Handy): Start/Zurück/Vor und rechts „Fernseher“, darunter das Adressfeld mit
 * Neu laden und Stern. Breit (Tablet): alles in einer Zeile.
 */
@Composable
private fun TopBar(
    url: String?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    bookmarked: Boolean,
    showBrowserControls: Boolean,
    onHome: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onSubmit: (String) -> Unit,
    onStar: () -> Unit,
    onTv: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < PonsDimens.WideLayout
        val nav: @Composable () -> Unit = {
            PonsIconButton(PonsIcons.Home, "Startseite", onHome)
            PonsIconButton(PonsIcons.Back, "Zurück", onBack, enabled = canGoBack || !showBrowserControls)
            PonsIconButton(PonsIcons.Forward, "Vor", onForward, enabled = canGoForward)
        }
        val tv: @Composable () -> Unit = {
            PonsButton("Fernseher", onTv, icon = PonsIcons.Tv, iconSize = PonsDimens.Icon, horizontalPadding = 14.dp)
        }
        val address: @Composable (Modifier) -> Unit = { modifier ->
            AddressField(url, showBrowserControls, bookmarked, onSubmit, onReload, onStar, modifier)
        }
        if (narrow) {
            Column(
                Modifier.padding(start = PonsDimens.Gap, end = PonsDimens.Gap, top = 4.dp, bottom = PonsDimens.Gap),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    nav()
                    Spacer(Modifier.weight(1f))
                    tv()
                }
                address(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                Modifier.padding(start = 8.dp, end = PonsDimens.PageMargin, top = 4.dp, bottom = PonsDimens.Gap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                nav()
                address(Modifier.weight(1f))
                tv()
            }
        }
    }
}

/**
 * Adressfeld 40 hoch. Im Browser stehen Neu laden und Stern im Feld; solange es aktiv ist, blenden
 * sie sich aus und die ganze Adresse ist markiert.
 */
@Composable
private fun AddressField(
    url: String?,
    showBrowserControls: Boolean,
    bookmarked: Boolean,
    onSubmit: (String) -> Unit,
    onReload: () -> Unit,
    onStar: () -> Unit,
    modifier: Modifier,
) {
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(url, focused) {
        if (!focused) text = TextFieldValue(url.orEmpty())
    }
    val shape = RoundedCornerShape(PonsDimens.ControlCorner)
    BasicTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        textStyle = PonsType.Body.copy(color = PonsColors.Text),
        cursorBrush = SolidColor(PonsColors.Text),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = {
            onSubmit(text.text)
            focusManager.clearFocus()
        }),
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused && !focused) text = text.copy(selection = TextRange(0, text.text.length))
            focused = state.isFocused
        },
        decorationBox = { inner ->
            Row(
                Modifier
                    .height(PonsDimens.Field)
                    .clip(shape)
                    .background(PonsColors.Surface8)
                    .border(if (focused) 2.dp else 1.dp, if (focused) PonsColors.Text else PonsColors.FieldLine, shape)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    if (text.text.isEmpty()) Text("Adresse oder Suchwort", style = PonsType.Body, color = PonsColors.Faint, maxLines = 1)
                    inner()
                }
                if (showBrowserControls && !focused) {
                    PonsIconButton(PonsIcons.Refresh, "Neu laden", onReload)
                    PonsIconButton(
                        if (bookmarked) PonsIcons.StarFilled else PonsIcons.Star,
                        if (bookmarked) "Lesezeichen bearbeiten" else "Seite merken",
                        onStar,
                    )
                }
            }
        },
    )
}

/** Unten im Browser: Senden-Knopf und, solange etwas läuft, „Am Fernseher“ mit Fernbedienung. */
@Composable
private fun BottomBar(
    showCast: Boolean,
    youTubeId: String?,
    candidates: List<VideoCandidate>,
    remoteActive: Boolean,
    remoteTitle: String?,
    onCast: (List<VideoCandidate>) -> Unit,
    onYouTube: (String) -> Unit,
    onRemote: () -> Unit,
) {
    val castable = showCast && (youTubeId != null || candidates.isNotEmpty())
    if (!castable && !remoteActive) return
    HorizontalDivider(color = PonsColors.Divider)
    Column(
        Modifier.fillMaxWidth().padding(start = PonsDimens.PageMargin, end = PonsDimens.PageMargin, top = PonsDimens.Gap, bottom = PonsDimens.PageMargin),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (castable) {
            if (youTubeId != null) {
                PonsButton("In YouTube auf dem Fernseher abspielen", { onYouTube(youTubeId) }, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Cast)
            } else {
                PonsButton("Auf dem Fernseher abspielen", { onCast(candidates) }, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Cast)
            }
        }
        if (remoteActive) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap)) {
                Column(Modifier.weight(1f)) {
                    SubText("Am Fernseher")
                    Text(
                        remoteTitle ?: "Video",
                        style = PonsType.Body.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PonsButton("Fernbedienung", onRemote, icon = PonsIcons.Play)
            }
        }
    }
}
