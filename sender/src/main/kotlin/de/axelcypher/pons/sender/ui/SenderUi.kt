package de.axelcypher.pons.sender.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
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

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
                        LinearProgressIndicator(progress = { browserState.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // Die WebView bleibt erhalten, auch wenn die Startseite darüber liegt.
                        WebViewHost(browser, browserState.generation)
                        if (screen == Screen.HOME) {
                            val selectedId = receivers.selected?.id
                            // Gemeinsame Lesezeichen beim Öffnen, Zurückkehren und Wechsel des Fernsehers holen.
                            LifecycleResumeEffect(selectedId) {
                                graph.sharedBookmarks.refresh(selectedId)
                                onPauseOrDispose { }
                            }
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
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
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text("Welches Video?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    list.forEachIndexed { index, candidate ->
                        BigButton(
                            describe(index, candidate),
                            { choosing = null; castVideo(candidate) },
                            Modifier.fillMaxWidth(),
                            primary = index == 0,
                        )
                    }
                }
            },
            confirmButton = { FlatButton("Abbrechen", { choosing = null }) },
        )
    }

    notice?.let { text ->
        AlertDialog(
            onDismissRequest = { notice = null },
            text = { Text(text, style = MaterialTheme.typography.titleLarge) },
            confirmButton = { FlatButton("OK", { notice = null }) },
        )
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
private fun WebViewHost(browser: BrowserController, generation: Int) {
    // Neu aufbauen, wenn die WebView nach einem Absturz ersetzt wurde.
    androidx.compose.runtime.key(generation) {
        AndroidView(
            factory = {
                val view = browser.webView
                (view.parent as? ViewGroup)?.removeView(view)
                view
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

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
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp, vertical = 6.dp)) {
        val narrow = maxWidth < 600.dp
        val buttons: @Composable () -> Unit = {
            BarIcon(Icons.Filled.Home, "Startseite", true, onHome)
            BarIcon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", canGoBack || !showBrowserControls, onBack)
            BarIcon(Icons.AutoMirrored.Filled.ArrowForward, "Vor", canGoForward, onForward)
            if (showBrowserControls) {
                BarIcon(Icons.Filled.Refresh, "Neu laden", true, onReload)
                BarIcon(Icons.Filled.Star, if (bookmarked) "Lesezeichen bearbeiten" else "Seite merken", true, onStar, tint = if (bookmarked) MaterialTheme.colorScheme.primary else null)
            }
        }
        val tv: @Composable () -> Unit = {
            FlatButton("Fernseher", onTv, Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.primary)
        }
        if (narrow) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    buttons()
                    Box(Modifier.weight(1f))
                    tv()
                }
                AddressField(url, onSubmit, Modifier.fillMaxWidth())
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                buttons()
                AddressField(url, onSubmit, Modifier.weight(1f))
                tv()
            }
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, tint: Color? = null) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(TouchTarget)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(32.dp), tint = tint ?: if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
    }
}

@Composable
private fun AddressField(url: String?, onSubmit: (String) -> Unit, modifier: Modifier) {
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(url, focused) {
        if (!focused) text = TextFieldValue(url.orEmpty())
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        placeholder = { Text("Adresse oder Suchwort", style = MaterialTheme.typography.titleMedium) },
        textStyle = MaterialTheme.typography.titleMedium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = {
            onSubmit(text.text)
            focusManager.clearFocus()
        }),
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused && !focused) text = text.copy(selection = TextRange(0, text.text.length))
            focused = state.isFocused
        },
    )
}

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
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (castable) {
            if (youTubeId != null) {
                BigButton("In YouTube auf dem Fernseher abspielen", { onYouTube(youTubeId) }, Modifier.fillMaxWidth())
            } else {
                BigButton("Auf dem Fernseher abspielen", { onCast(candidates) }, Modifier.fillMaxWidth())
            }
        }
        if (remoteActive) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Am Fernseher: ${remoteTitle ?: "Video"}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                BigButton("Fernbedienung", onRemote, primary = false)
            }
        }
    }
}
