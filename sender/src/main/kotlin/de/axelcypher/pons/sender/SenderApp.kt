package de.axelcypher.pons.sender

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.SenderIdentity
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.sender.cast.CastController
import de.axelcypher.pons.sender.cast.PairingController
import de.axelcypher.pons.sender.cast.SharedBookmarksController
import de.axelcypher.pons.sender.cast.TransportFactory
import de.axelcypher.pons.sender.detect.VideoDetector
import de.axelcypher.pons.sender.discovery.ReceiverDiscovery
import de.axelcypher.pons.sender.filter.HostBlocklist
import de.axelcypher.pons.sender.net.HttpTransport
import de.axelcypher.pons.sender.proxy.AndroidProxyHost
import de.axelcypher.pons.sender.store.Bookmark
import de.axelcypher.pons.sender.store.Bookmarks
import de.axelcypher.pons.sender.store.KeystoreSealer
import de.axelcypher.pons.sender.store.ReceiverStore
import de.axelcypher.pons.sender.update.UpdateController
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Hält die Teile der App, die länger leben als eine Activity. */
class SenderApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

/** Verdrahtung der App (ohne DI-Bibliothek). */
class AppGraph(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("sender", Context.MODE_PRIVATE)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val identity = SenderIdentity(senderId(), deviceName())
    val receivers = ReceiverStore(File(app.noBackupFilesDir, "receivers.bin"), KeystoreSealer())
    val discovery = ReceiverDiscovery(app)
    private val transports = TransportFactory { HttpTransport(HttpTransport.baseUrl(it.address, it.port)) }

    val cast = CastController(identity, { receivers.state.value.selected }, discovery, transports, AndroidProxyHost(app), scope)
    val sharedBookmarks = SharedBookmarksController(
        cast::fetchBookmarks,
        { prefs.getString(KEY_SHARED_BOOKMARKS, null) },
        { prefs.edit { putString(KEY_SHARED_BOOKMARKS, it) } },
        scope,
    )
    val pairing = PairingController(identity, transports, { receivers.add(it) }, scope)
    val updates = UpdateController(app, scope)
    val detector = VideoDetector()

    private val mutableBlocklist = MutableStateFlow(HostBlocklist.EMPTY)
    val blocklist: StateFlow<HostBlocklist> = mutableBlocklist.asStateFlow()

    private val mutableBookmarks = MutableStateFlow(Bookmarks.decode(prefs.getString(KEY_BOOKMARKS, null)))
    val bookmarks: StateFlow<List<Bookmark>> = mutableBookmarks.asStateFlow()

    /** Skript für die Videoerkennung aus den Assets. */
    val videoScript: String = app.assets.open("video-detect.js").bufferedReader().use { it.readText() }

    init {
        // Die Liste hat rund 80 000 Einträge; im Hintergrund laden, bis dahin ist nichts gesperrt.
        scope.launch(Dispatchers.IO) {
            try {
                mutableBlocklist.value = app.assets.open(BLOCKLIST).bufferedReader().use(HostBlocklist::parse)
            } catch (_: IOException) {
                // Ohne Liste läuft der Browser ungefiltert weiter.
            }
        }
    }

    fun updateBookmarks(change: (List<Bookmark>) -> List<Bookmark>) {
        val next = change(mutableBookmarks.value)
        mutableBookmarks.value = next
        prefs.edit { putString(KEY_BOOKMARKS, Bookmarks.encode(next)) }
    }

    private fun senderId(): String {
        prefs.getString(KEY_ID, null)?.let { return it }
        val id = Ids.generate(SecureRandom())
        prefs.edit { putString(KEY_ID, id) }
        return id
    }

    /** Name, unter dem der Fernseher das Gerät listet. */
    private fun deviceName(): String {
        val model = Build.MODEL.orEmpty().filterNot { it.isISOControl() }.trim().take(Validation.MAX_NAME_LENGTH)
        return model.ifEmpty { "Tablet" }
    }

    private companion object {
        const val KEY_ID = "sender_id"
        const val KEY_BOOKMARKS = "bookmarks"
        const val KEY_SHARED_BOOKMARKS = "shared_bookmarks"
        const val BLOCKLIST = "blocklist/hosts.txt"
    }
}
