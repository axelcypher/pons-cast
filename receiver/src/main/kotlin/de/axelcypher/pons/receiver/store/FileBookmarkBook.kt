package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.receiver.web.BookmarkBook
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Die gemeinsamen Lesezeichen des Fernsehers als JSON-Datei (in der App
 * `noBackupFilesDir/bookmarks.json`), atomar geschrieben, threadsicher. Regeln und Änderungen kommen
 * aus [Bookmarks] (`protocol`), dieselbe Liste geht per Befehl `bookmarks` an die Sender
 * ([snapshot]). Ist die Datei kaputt oder verletzt sie die Regeln, wird sie als `<name>.bad`
 * beiseitegelegt; lässt sie sich nicht lesen oder stammt sie von einer neueren Version, bleibt die
 * Liste leer und die Datei unangetastet (Änderungen scheitern mit Meldung).
 */
class FileBookmarkBook(
    private val file: File,
    private val newId: () -> String = { Ids.generate(SecureRandom()) },
) : BookmarkBook {
    @Serializable
    private data class Content(val version: Int = FORMAT_VERSION, val revision: Long = 0, val items: List<SharedBookmark> = emptyList())

    private val lock = Any()

    @Volatile
    private var current: Bookmarks = Bookmarks.EMPTY
    private var locked = false
    private val state = MutableStateFlow<List<SharedBookmark>>(emptyList())

    /** Für die Anzeige am TV. */
    val rows: StateFlow<List<SharedBookmark>> = state.asStateFlow()

    override val limit: Int = Bookmarks.MAX_ITEMS

    init {
        synchronized(lock) {
            load()
            state.value = current.items
        }
    }

    /** Aktueller Stand für den Befehl `bookmarks`; ohne Sperre, also auch aus Server-Threads billig. */
    fun snapshot(): Bookmarks = current

    override fun list(): List<SharedBookmark> = current.items

    override fun add(title: String, url: String) = change { it.add(title, url, newId) }

    override fun rename(id: String, title: String) = change { it.rename(id, title) }

    override fun remove(id: String) = change { it.remove(id) }

    override fun move(id: String, delta: Int) = change { it.move(id, delta) }

    private inline fun change(block: (Bookmarks) -> Bookmarks) {
        synchronized(lock) {
            if (locked) throw ProtocolException(ErrorCode.INTERNAL, "Die Lesezeichen konnten nicht gelesen werden")
            val next = block(current)
            if (next === current) return
            val bytes = Protocol.json.encodeToString(Content.serializer(), Content(revision = next.revision, items = next.items))
                .toByteArray(Charsets.UTF_8)
            try {
                AtomicFiles.write(file, bytes, SAVE_FAILED)
            } catch (_: IOException) {
                // Ohne Pfad: die Meldung erscheint auf der Webseite.
                throw ProtocolException(ErrorCode.INTERNAL, SAVE_FAILED)
            }
            current = next
            state.value = next.items
        }
    }

    private fun load() {
        if (!file.exists()) return
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            locked = true
            return
        }
        val content = try {
            Protocol.json.decodeFromString(Content.serializer(), text)
        } catch (_: SerializationException) {
            return quarantine()
        } catch (_: IllegalArgumentException) {
            return quarantine()
        }
        if (content.version > FORMAT_VERSION) {
            locked = true
            return
        }
        val loaded = Bookmarks(content.revision, content.items)
        try {
            Bookmarks.requireValid(loaded)
        } catch (_: ProtocolException) {
            return quarantine()
        }
        current = loaded
    }

    private fun quarantine() {
        val bad = File(file.parentFile, "${file.name}.bad")
        bad.delete()
        if (!file.renameTo(bad)) locked = true
    }

    private companion object {
        const val FORMAT_VERSION = 1
        const val SAVE_FAILED = "Lesezeichen konnten nicht gespeichert werden"
    }
}
