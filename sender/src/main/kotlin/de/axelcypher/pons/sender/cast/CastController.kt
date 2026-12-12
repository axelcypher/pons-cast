package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.Command
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.Forget
import de.axelcypher.pons.protocol.GetBookmarks
import de.axelcypher.pons.protocol.GetStatus
import de.axelcypher.pons.protocol.OpenYouTube
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.protocol.Pause
import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Reply
import de.axelcypher.pons.protocol.Resume
import de.axelcypher.pons.protocol.Seek
import de.axelcypher.pons.protocol.SeekBy
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Status
import de.axelcypher.pons.protocol.Stop
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.sender.proxy.ProxySource
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Wie gerade gesendet wird. */
enum class CastMode { NONE, DIRECT, PROXY, YOUTUBE }

/** Zustand der Fernbedienung für die Oberfläche. */
data class RemoteState(
    val mode: CastMode = CastMode.NONE,
    val title: String? = null,
    val status: Status? = null,
    val busy: Boolean = false,
    val problem: String? = null,
    /** Der Fernseher konnte direkt nicht laden; „Über das Tablet abspielen“ anbieten. */
    val proxyOffered: Boolean = false,
)

/**
 * Steuert den gewählten Fernseher: Senden, Fernbedienung, Abfrage des Zustands und Proxy-Modus.
 * Befehle laufen nacheinander (ein [Mutex]); bei einem Netzfehler sucht der Controller die Adresse
 * des Fernsehers einmal neu und wiederholt den Befehl, weil sich IPs im Heimnetz ändern. `seek_by`
 * wird nur wiederholt, wenn er sicher nicht angekommen ist (Verbindung kam nicht zustande), sonst
 * spränge das Video doppelt.
 *
 * Probleme aus Befehlen und dem Proxy bleiben stehen, bis die Nutzerin sie schließt oder einen neuen
 * Befehl gibt; die sekündliche Abfrage ersetzt nur Probleme, die selbst aus dem Status stammen.
 */
class CastController(
    private val identity: SenderIdentity,
    private val selectedReceiver: () -> PairedReceiver?,
    private val locator: ReceiverLocator,
    private val transports: TransportFactory,
    private val proxy: ProxyHost?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private class Session(val receiverId: String, val found: FoundReceiver, val client: SenderClient)

    private val mutex = Mutex()

    /** Geschrieben nur unter [mutex]; [fetchBookmarks] liest die Adresse ohne Sperre. */
    @Volatile private var session: Session? = null
    private var lastPlay: Play? = null

    /** Das angezeigte Problem kam aus einem Befehl oder dem Proxy, nicht aus der Abfrage. */
    private var problemSticky = false

    /** Der Proxy ist für [lastPlay] schon gescheitert; nicht noch einmal anbieten. */
    private var proxyFailed = false
    private val mutableState = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = mutableState.asStateFlow()

    /** Spielt ein Video direkt vom Server der Seite ab. */
    fun play(play: Play): Job =
        scope.launch {
            stopProxy()
            lastPlay = play
            proxyFailed = false
            problemSticky = false
            mutableState.value = RemoteState(mode = CastMode.DIRECT, title = play.title, busy = true)
            apply(send(play))
        }

    /** Rückfall: das zuletzt gesendete Video über den Proxy des Tablets abspielen. */
    fun playViaProxy(): Job =
        scope.launch {
            val original = lastPlay
            val host = proxy
            if (original == null || host == null) return@launch
            mutableState.update { it.copy(busy = true, problem = null, proxyOffered = false) }
            val receiver = selectedReceiver()
            if (receiver == null) {
                fail(Problems.NO_RECEIVER)
                return@launch
            }
            val found = mutex.withLock { currentSession(receiver, fresh = false)?.found }
            if (found == null) {
                fail(Problems.NOT_FOUND)
                return@launch
            }
            val position = mutableState.value.status?.positionMs?.takeIf { it > 0 } ?: original.startMs
            val source = ProxySource(original.url, original.headers.filterKeys { !it.equals("Cookie", ignoreCase = true) })
            val url = try {
                withContext(io) { host.start(source, found.address) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                proxyFailed = true
                fail(Problems.PROXY_FAILED)
                return@launch
            }
            mutableState.update { it.copy(mode = CastMode.PROXY) }
            val viaProxy = Play(url, emptyMap(), original.mimeType, original.title, position.coerceIn(0, Validation.MAX_POSITION_MS))
            apply(send(viaProxy))
        }

    /** Gibt ein YouTube-Video an die YouTube-App des Fernsehers. */
    fun openYouTube(videoId: String, startMs: Long, title: String?): Job =
        scope.launch {
            stopProxy()
            lastPlay = null
            problemSticky = false
            mutableState.value = RemoteState(mode = CastMode.YOUTUBE, title = title, busy = true)
            apply(send(OpenYouTube(videoId, startMs.coerceIn(0, Validation.MAX_POSITION_MS))))
        }

    fun togglePause(): Job =
        scope.launch {
            val playing = mutableState.value.status?.state == PlaybackState.PLAYING
            apply(send(if (playing) Pause else Resume))
        }

    fun seekBy(deltaMs: Long): Job = scope.launch { apply(send(SeekBy(deltaMs))) }

    fun seekTo(positionMs: Long): Job = scope.launch { apply(send(Seek(positionMs.coerceIn(0, Validation.MAX_POSITION_MS)))) }

    fun stop(): Job =
        scope.launch {
            val reply = send(Stop)
            stopProxy()
            lastPlay = null
            problemSticky = reply == null
            mutableState.value = RemoteState(status = reply as? Status, problem = mutableState.value.problem.takeIf { reply == null })
        }

    /** Fragt den Zustand ab (die Oberfläche ruft das jede Sekunde, solange sie sichtbar ist). */
    suspend fun refresh() {
        val mode = mutableState.value.mode
        if (mode == CastMode.NONE || mode == CastMode.YOUTUBE) return
        apply(send(GetStatus, fromPoll = true), fromPoll = true)
    }

    fun dismissProblem() {
        problemSticky = false
        mutableState.update { it.copy(problem = null) }
    }

    /** Ein anderer Fernseher wurde gewählt: Sitzung und Anzeige zurücksetzen. */
    fun receiverChanged() {
        scope.launch {
            mutex.withLock { session = null }
            stopProxy()
            lastPlay = null
            problemSticky = false
            mutableState.value = RemoteState()
        }
    }

    /**
     * Holt die gemeinsamen Lesezeichen des gewählten Fernsehers, ohne die Anzeige der Fernbedienung
     * zu berühren. Läuft neben den Befehlen (nicht unter dem [Mutex]), damit ein ausgeschalteter
     * Fernseher die Fernbedienung nicht aufhält; nutzt die bekannte Adresse der Sitzung und sucht
     * nach einem Netzfehler einmal neu. Andere Fehler (auch Klartext-Hinweise wie `UNAUTHORIZED`,
     * die ein Angreifer vortäuschen kann) gelten als „nicht erreichbar“.
     */
    suspend fun fetchBookmarks(): BookmarkFetch {
        val receiver = selectedReceiver() ?: return BookmarkFetch.NoReceiver
        for (attempt in 0..1) {
            val known = session?.takeIf { attempt == 0 && it.receiverId == receiver.id }?.found
            val found = known ?: locator.locate(receiver.id, fresh = attempt > 0) ?: return BookmarkFetch.Unavailable
            val result = withContext(io) { runCatching { SenderClient(identity, transports.create(found)).send(receiver, GetBookmarks) } }
            val error = result.exceptionOrNull()
            if (error == null) {
                return when (val reply = result.getOrNull()) {
                    is Bookmarks -> BookmarkFetch.Loaded(receiver.id, reply)
                    is Failed -> if (reply.code == ErrorCode.UNSUPPORTED) BookmarkFetch.Unsupported(receiver.id) else BookmarkFetch.Unavailable
                    else -> BookmarkFetch.Unavailable
                }
            }
            if (error is CancellationException) throw error
            if (error !is IOException) return BookmarkFetch.Unavailable
        }
        return BookmarkFetch.Unavailable
    }

    /** Meldet das Tablet beim Fernseher ab (`forget`), so gut es geht; Fehler werden ignoriert. */
    suspend fun forget(receiver: PairedReceiver) {
        mutex.withLock {
            if (session?.receiverId == receiver.id) session = null
            val found = locator.locate(receiver.id, fresh = false) ?: return@withLock
            withContext(io) { runCatching { SenderClient(identity, transports.create(found)).send(receiver, Forget) } }
        }
    }

    private suspend fun send(command: Command, fromPoll: Boolean = false): Reply? =
        mutex.withLock {
            val receiver = selectedReceiver() ?: return@withLock fail(Problems.NO_RECEIVER, sticky = !fromPoll)
            for (attempt in 0..1) {
                val current = currentSession(receiver, fresh = attempt > 0) ?: return@withLock fail(Problems.NOT_FOUND, sticky = !fromPoll)
                val result = withContext(io) { runCatching { current.client.send(receiver, command) } }
                val error = result.exceptionOrNull() ?: return@withLock result.getOrNull()
                if (error is CancellationException) throw error
                if (error is IOException) session = null
                if (attempt == 0 && mayRetry(command, error)) continue
                return@withLock fail(Problems.of(error), sticky = !fromPoll)
            }
            null
        }

    private suspend fun currentSession(receiver: PairedReceiver, fresh: Boolean): Session? {
        session?.takeIf { !fresh && it.receiverId == receiver.id }?.let { return it }
        val found = locator.locate(receiver.id, fresh) ?: return null
        return Session(receiver.id, found, SenderClient(identity, transports.create(found))).also { session = it }
    }

    private fun apply(reply: Reply?, fromPoll: Boolean = false) {
        when (reply) {
            null -> Unit
            is Status -> {
                val problem = if (keepsProblem(fromPoll)) mutableState.value.problem else Problems.ofStatus(reply).also { problemSticky = false }
                mutableState.update {
                    it.copy(
                        status = reply,
                        title = reply.title ?: it.title,
                        busy = false,
                        problem = problem,
                        proxyOffered = reply.state == PlaybackState.ERROR && it.mode == CastMode.DIRECT && proxy != null && lastPlay != null && !proxyFailed,
                    )
                }
            }
            // `bookmarks` kommt auf Steuerbefehle nicht vor; wenn doch, hat der Fernseher geantwortet.
            is Done, is Bookmarks -> {
                problemSticky = false
                mutableState.update { it.copy(busy = false, problem = null) }
            }
            is Failed -> fail(Problems.of(reply), sticky = !fromPoll)
        }
    }

    /** Ein Problem aus einem Befehl bleibt, wenn nur die Abfrage etwas Neues meldet. */
    private fun keepsProblem(fromPoll: Boolean): Boolean = fromPoll && problemSticky && mutableState.value.problem != null

    private fun fail(problem: String, sticky: Boolean = true): Reply? {
        if (keepsProblem(fromPoll = !sticky)) {
            mutableState.update { it.copy(busy = false) }
            return null
        }
        problemSticky = sticky
        mutableState.update { it.copy(busy = false, problem = problem) }
        return null
    }

    /**
     * Wiederholen nach einem Fehler? Nur Netzfehler. `seek_by` nur, wenn die Verbindung gar nicht
     * zustande kam; nach einem Lese-Timeout kann der Fernseher ihn schon ausgeführt haben. Die
     * übrigen Befehle sind wiederholbar (zweimal Pause bleibt Pause, `play` lädt neu).
     */
    private fun mayRetry(command: Command, error: Throwable): Boolean =
        error is IOException && (command !is SeekBy || error.isConnectFailure())

    private fun Throwable.isConnectFailure(): Boolean =
        this is ConnectException || this is NoRouteToHostException || this is UnknownHostException || this is PortUnreachableException

    private fun stopProxy() {
        runCatching { proxy?.stop() }
    }
}
