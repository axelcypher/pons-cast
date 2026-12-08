package de.axelcypher.pons.receiver

import android.app.Application
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.ReceiverEngine
import de.axelcypher.pons.protocol.ReceiverIdentity
import de.axelcypher.pons.receiver.playback.ExoPlaybackController
import de.axelcypher.pons.receiver.playback.PlaybackCommandHandler
import de.axelcypher.pons.receiver.playback.ReceiverPolicy
import de.axelcypher.pons.receiver.server.HttpServer
import de.axelcypher.pons.receiver.store.FileBookmarkBook
import de.axelcypher.pons.receiver.store.FileSenderStore
import de.axelcypher.pons.receiver.store.SenderSummary
import de.axelcypher.pons.receiver.web.BookmarkSite
import de.axelcypher.pons.update.ApkInstaller
import de.axelcypher.pons.update.App
import de.axelcypher.pons.update.Updater
import java.io.File
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Zustand des Steuerservers für die Anzeige. */
sealed interface NetworkStatus {
    data object Starting : NetworkStatus

    /** Server läuft auf [port]; [visibleAs] ist der Name im Netz, `null` solange NSD noch nicht bestätigt hat. */
    data class Ready(val port: Int, val visibleAs: String?) : NetworkStatus

    data class Failed(val message: String) : NetworkStatus

    data object Stopped : NetworkStatus
}

/** Offene Kopplung: PIN und Ablaufzeit (Uhr des Fernsehers). */
data class PairingWindow(val pin: String, val expiresAtMs: Long, val openedAtMs: Long)

/** Wie ein Kopplungsfenster geendet hat, das die Engine von sich aus geschlossen hat. */
sealed interface PairingResult {
    data class Paired(val senderName: String) : PairingResult

    /** Vor Ablauf ohne neuen Sender geschlossen: meist zu viele falsche PINs, selten ein Speicherfehler. */
    data object NotCompleted : PairingResult

    data object Expired : PairingResult

    companion object {
        /**
         * Ein seit dem Öffnen gekoppelter Sender heißt Erfolg; schloss die Engine vor Ablauf ohne
         * neuen Sender, hat es nicht geklappt; sonst ist die PIN abgelaufen.
         */
        fun of(window: PairingWindow, senders: List<SenderSummary>, nowMs: Long): PairingResult {
            val newest = senders.filter { it.pairedAtMs >= window.openedAtMs }.maxByOrNull { it.pairedAtMs }
            return when {
                newest != null -> Paired(newest.name)
                nowMs < window.expiresAtMs -> NotCompleted
                else -> Expired
            }
        }
    }
}

/** Zustand der Lesezeichen-Seite. */
sealed interface WebStatus {
    data class Ready(val port: Int) : WebStatus

    data object Failed : WebStatus

    data object Stopped : WebStatus
}

/** Was das Auto-Update gerade tut (die Installation selbst meldet `ApkInstaller.state`). */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus

    data class Waiting(val versionName: String) : UpdateStatus

    data class Downloading(val versionName: String) : UpdateStatus

    data object NeedsPermission : UpdateStatus

    data class Failed(val message: String) : UpdateStatus
}

/**
 * Objektgraph des Empfängers, einmal je Prozess (in [ReceiverApp]). Dienst und Oberfläche greifen
 * darauf zu; alle Methoden im Main-Thread aufrufen.
 */
class ReceiverRuntime(private val app: Application) {
    val foreground = ForegroundTracker().also(app::registerActivityLifecycleCallbacks)
    val settings = ReceiverSettings(app)
    val store = FileSenderStore(File(app.noBackupFilesDir, "senders.json"), KeystoreKeyWrapper())
    val playback = ExoPlaybackController(app, foreground)
    val versionLabel = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"

    val bookmarks = FileBookmarkBook(File(app.noBackupFilesDir, "bookmarks.json"))
    private val site = BookmarkSite(bookmarks, { settings.webCode })
    private var webServer: HttpServer? = null

    private val webFlow = MutableStateFlow<WebStatus>(WebStatus.Stopped)
    val web: StateFlow<WebStatus> = webFlow.asStateFlow()

    private val webCodeFlow = MutableStateFlow(settings.webCode)
    val webCode: StateFlow<String> = webCodeFlow.asStateFlow()

    private val handler = PlaybackCommandHandler(playback, LooperMainThread(), bookmarks::snapshot)
    private val nsd = NsdAdvertiser(app) { name -> updateVisible(name) }

    @Volatile private var engine = newEngine()
    private var server: HttpServer? = null

    private val networkFlow = MutableStateFlow<NetworkStatus>(NetworkStatus.Stopped)
    val network: StateFlow<NetworkStatus> = networkFlow.asStateFlow()

    private val pairingFlow = MutableStateFlow<PairingWindow?>(null)
    val pairing: StateFlow<PairingWindow?> = pairingFlow.asStateFlow()

    private var closedSeenAtMs = 0L
    private val pairingResultFlow = MutableStateFlow<PairingResult?>(null)
    val pairingResult: StateFlow<PairingResult?> = pairingResultFlow.asStateFlow()

    private val nameFlow = MutableStateFlow(settings.name)
    val name: StateFlow<String> = nameFlow.asStateFlow()

    private val updateFlow = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val update: StateFlow<UpdateStatus> = updateFlow.asStateFlow()

    private fun newEngine(): ReceiverEngine =
        ReceiverEngine(ReceiverIdentity(settings.receiverId, settings.name, versionLabel), store, handler)

    /** Startet Server und NSD-Anmeldung (vom Dienst); doppelt aufrufen schadet nicht. */
    fun startNetwork() {
        if (server != null) return
        networkFlow.value = NetworkStatus.Starting
        val created = HttpServer({ request -> engine.handle(request) })
        val port = try {
            created.start()
        } catch (_: IOException) {
            created.close()
            networkFlow.value = NetworkStatus.Failed("Der Fernseher kann keine Verbindungen annehmen")
            return
        }
        server = created
        networkFlow.value = NetworkStatus.Ready(port, null)
        nsd.register(settings.name, port, settings.receiverId)
        startWeb()
    }

    /** Lesezeichen-Seite auf eigenem Port ([WEB_PORT], sonst ein freier); scheitert sie, läuft der Rest weiter. */
    private fun startWeb() {
        val created = HttpServer(site, HttpServer.Config(port = WEB_PORT, maxConnections = WEB_CONNECTIONS))
        webFlow.value = try {
            WebStatus.Ready(created.start()).also { webServer = created }
        } catch (_: IOException) {
            created.close()
            WebStatus.Failed
        }
    }

    fun stopNetwork() {
        nsd.unregister()
        server?.close()
        server = null
        networkFlow.value = NetworkStatus.Stopped
        webServer?.close()
        webServer = null
        webFlow.value = WebStatus.Stopped
    }

    /** Neuer Zugangscode für die Lesezeichen-Seite; alle Angemeldeten müssen neu anmelden. */
    fun regenerateWebCode() {
        webCodeFlow.value = settings.regenerateWebCode()
        site.endAllSessions()
    }

    /** Neuer Name: Engine neu (offene Kopplung verfällt), im Netz neu anmelden. */
    fun rename(newName: String) {
        settings.name = newName
        nameFlow.value = newName
        engine = newEngine()
        pairingFlow.value = null
        val port = server?.port ?: return
        networkFlow.value = NetworkStatus.Ready(port, null)
        nsd.register(newName, port, settings.receiverId)
    }

    fun openPairing(): PairingWindow {
        pairingResultFlow.value = null
        closedSeenAtMs = 0L
        val now = System.currentTimeMillis()
        val window = PairingWindow(engine.openPairing(), now + Protocol.PIN_LIFETIME_MS, now)
        pairingFlow.value = window
        return window
    }

    fun closePairing() {
        engine.closePairing()
        pairingFlow.value = null
    }

    /**
     * Fragt die Engine, ob die Kopplung noch offen ist (sie schließt nach Erfolg, Ablauf oder
     * Fehlversuchen), und merkt sich dann das Ergebnis für den Hinweis auf dem Startbildschirm.
     * Die Engine schließt vor dem Speichern des Senders; ohne neuen Sender wird deshalb kurz
     * gewartet ([PAIRING_SAVE_GRACE_MS]), bevor „nicht geklappt“ gilt. Nur im Main-Thread.
     */
    fun refreshPairing() {
        val window = pairingFlow.value ?: return
        if (engine.currentPin() != null) return
        val now = System.currentTimeMillis()
        val result = PairingResult.of(window, store.list.value, now)
        if (result == PairingResult.NotCompleted) {
            if (closedSeenAtMs == 0L) closedSeenAtMs = now
            if (now - closedSeenAtMs < PAIRING_SAVE_GRACE_MS) return
        }
        closedSeenAtMs = 0L
        pairingResultFlow.value = result
        pairingFlow.value = null
    }

    fun clearPairingResult() {
        pairingResultFlow.value = null
    }

    private fun updateVisible(name: String?) {
        val current = networkFlow.value
        if (current is NetworkStatus.Ready) networkFlow.value = current.copy(visibleAs = name)
    }

    /**
     * Ein Update-Durchlauf: prüfen, laden, installieren, aber nur, wenn nichts läuft. Wartet dafür
     * in Abständen; die Installation beendet den Prozess, danach startet `BootReceiver` den Dienst neu.
     */
    suspend fun runUpdate(updater: Updater = Updater(app, App.RECEIVER)) {
        val candidate = try {
            updater.check()
        } catch (e: Exception) {
            updateFlow.value = UpdateStatus.Failed("Update-Prüfung fehlgeschlagen: ${e.message ?: e.javaClass.simpleName}")
            return
        } ?: run {
            updateFlow.value = UpdateStatus.Idle
            return
        }
        if (!ApkInstaller.canInstall(app)) {
            updateFlow.value = UpdateStatus.NeedsPermission
            return
        }
        updateFlow.value = UpdateStatus.Waiting(candidate.versionName)
        waitUntilIdle()
        updateFlow.value = UpdateStatus.Downloading(candidate.versionName)
        val apk = try {
            updater.download(candidate)
        } catch (e: Exception) {
            updateFlow.value = UpdateStatus.Failed("Update konnte nicht geladen werden: ${e.message ?: e.javaClass.simpleName}")
            return
        }
        updateFlow.value = UpdateStatus.Waiting(candidate.versionName)
        waitUntilIdle()
        updateFlow.value = UpdateStatus.Idle
        updater.install(apk)
    }

    private suspend fun waitUntilIdle() {
        while (!ReceiverPolicy.mayInstallUpdate(playback.status().state, foreground.playerVisible.value)) {
            delay(IDLE_POLL_MS)
        }
    }

    companion object {
        const val WEB_PORT = 47611
        private const val WEB_CONNECTIONS = 6
        private const val IDLE_POLL_MS = 5 * 60_000L
        private const val PAIRING_SAVE_GRACE_MS = 1_500L
    }
}

/**
 * Meldet den Empfänger per NSD/mDNS an. Der Typ geht ohne Schlusspunkt an `NsdManager`, weil ältere
 * Android-Versionen ihn sonst ablehnen. Scheitert die Anmeldung, versucht es der Advertiser nach
 * [RETRY_MS] erneut. Callbacks kommen auf einem Thread von NsdManager, [onVisible] im Main-Thread.
 */
class NsdAdvertiser(app: Application, private val onVisible: (String?) -> Unit) {
    private val nsd: NsdManager? = app.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var listener: NsdManager.RegistrationListener? = null
    private var retry: Runnable? = null

    fun register(name: String, port: Int, receiverId: String) {
        unregister()
        val manager = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = NsdNames.fit(name)
            serviceType = Protocol.SERVICE_TYPE.removeSuffix(".")
            setPort(port)
            setAttribute("id", receiverId)
            setAttribute("v", Protocol.VERSION.toString())
        }
        val created = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(registered: NsdServiceInfo) {
                main.post { if (listener === this) onVisible(registered.serviceName) }
            }

            override fun onRegistrationFailed(failed: NsdServiceInfo, errorCode: Int) {
                main.post {
                    if (listener !== this) return@post
                    listener = null
                    onVisible(null)
                    val again = Runnable { register(name, port, receiverId) }
                    retry = again
                    main.postDelayed(again, RETRY_MS)
                }
            }

            override fun onServiceUnregistered(unregistered: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(unregistered: NsdServiceInfo, errorCode: Int) = Unit
        }
        listener = created
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, created)
        } catch (_: IllegalArgumentException) {
            listener = null
            onVisible(null)
        }
    }

    fun unregister() {
        retry?.let(main::removeCallbacks)
        retry = null
        val current = listener ?: return
        listener = null
        try {
            nsd?.unregisterService(current)
        } catch (_: IllegalArgumentException) {
            // war nicht (mehr) angemeldet
        }
        onVisible(null)
    }

    private companion object {
        const val RETRY_MS = 30_000L
    }
}
