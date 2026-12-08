package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.Command
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.Forget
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
 * des Fernsehers einmal neu und wiederholt den Befehl, weil sich IPs im Heimnetz ändern.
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
    private var session: Session? = null
    private var lastPlay: Play? = null
    private val mutableState = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = mutableState.asStateFlow()

    /** Spielt ein Video direkt vom Server der Seite ab. */
    fun play(play: Play): Job =
        scope.launch {
            stopProxy()
            lastPlay = play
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
            mutableState.value = RemoteState(status = reply as? Status, problem = mutableState.value.problem.takeIf { reply == null })
        }

    /** Fragt den Zustand ab (die Oberfläche ruft das jede Sekunde, solange sie sichtbar ist). */
    suspend fun refresh() {
        val mode = mutableState.value.mode
        if (mode == CastMode.NONE || mode == CastMode.YOUTUBE) return
        apply(send(GetStatus), fromPoll = true)
    }

    fun dismissProblem() {
        mutableState.update { it.copy(problem = null) }
    }

    /** Ein anderer Fernseher wurde gewählt: Sitzung und Anzeige zurücksetzen. */
    fun receiverChanged() {
        scope.launch {
            mutex.withLock { session = null }
            stopProxy()
            lastPlay = null
            mutableState.value = RemoteState()
        }
    }

    /** Meldet das Tablet beim Fernseher ab (`forget`), so gut es geht; Fehler werden ignoriert. */
    suspend fun forget(receiver: PairedReceiver) {
        mutex.withLock {
            if (session?.receiverId == receiver.id) session = null
            val found = locator.locate(receiver.id) ?: return@withLock
            withContext(io) { runCatching { SenderClient(identity, transports.create(found)).send(receiver, Forget) } }
        }
    }

    private suspend fun send(command: Command): Reply? =
        mutex.withLock {
            val receiver = selectedReceiver() ?: return@withLock fail(Problems.NO_RECEIVER)
            for (attempt in 0..1) {
                val current = currentSession(receiver, fresh = attempt > 0) ?: return@withLock fail(Problems.NOT_FOUND)
                val result = withContext(io) { runCatching { current.client.send(receiver, command) } }
                val error = result.exceptionOrNull() ?: return@withLock result.getOrNull()
                if (error is CancellationException) throw error
                if (error is IOException && attempt == 0) {
                    session = null
                    continue
                }
                return@withLock fail(Problems.of(error))
            }
            null
        }

    private suspend fun currentSession(receiver: PairedReceiver, fresh: Boolean): Session? {
        session?.takeIf { !fresh && it.receiverId == receiver.id }?.let { return it }
        val found = locator.locate(receiver.id) ?: return null
        return Session(receiver.id, found, SenderClient(identity, transports.create(found))).also { session = it }
    }

    private fun apply(reply: Reply?, fromPoll: Boolean = false) {
        when (reply) {
            null -> Unit
            is Status -> mutableState.update {
                it.copy(
                    status = reply,
                    title = reply.title ?: it.title,
                    busy = false,
                    problem = Problems.ofStatus(reply) ?: it.problem.takeUnless { fromPoll },
                    proxyOffered = reply.state == PlaybackState.ERROR && it.mode == CastMode.DIRECT && proxy != null && lastPlay != null,
                )
            }
            is Done -> mutableState.update { it.copy(busy = false, problem = null) }
            is Failed -> mutableState.update { it.copy(busy = false, problem = Problems.of(reply)) }
        }
    }

    private fun fail(problem: String): Reply? {
        mutableState.update { it.copy(busy = false, problem = problem) }
        return null
    }

    private fun stopProxy() {
        runCatching { proxy?.stop() }
    }
}
