package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.receiver.web.BookmarkBook
import de.axelcypher.pons.receiver.web.BookmarkRow
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Die Lesezeichen des Fernsehers als JSON-Datei (in der App `noBackupFilesDir/bookmarks.json`),
 * atomar geschrieben, threadsicher. [revision] zählt bei jeder Änderung hoch. Ist die Datei kaputt,
 * wird sie als `<name>.bad` beiseitegelegt; lässt sie sich nicht lesen, bleibt die Liste leer und
 * wird nicht überschrieben (Änderungen scheitern mit Meldung).
 */
class FileBookmarkBook(
    private val file: File,
    private val newId: () -> String = { Ids.generate(SecureRandom()) },
) : BookmarkBook {
    @Serializable
    private data class Item(val id: String, val title: String, val url: String)

    @Serializable
    private data class Content(val version: Int = FORMAT_VERSION, val revision: Long = 0, val items: List<Item> = emptyList())

    private val lock = Any()
    private var content = Content()
    private var unreadable = false
    private val state = MutableStateFlow<List<BookmarkRow>>(emptyList())

    /** Für die Anzeige am TV. */
    val rows: StateFlow<List<BookmarkRow>> = state.asStateFlow()

    override val limit: Int = MAX_ITEMS

    init {
        synchronized(lock) {
            load()
            publish()
        }
    }

    val revision: Long get() = synchronized(lock) { content.revision }

    override fun list(): List<BookmarkRow> = state.value

    override fun add(title: String, url: String) {
        val cleanTitle = requireTitle(title)
        requireBookmarkUrl(url)
        change { items ->
            val index = items.indexOfFirst { it.url == url }
            if (index >= 0) {
                items.toMutableList().also { it[index] = it[index].copy(title = cleanTitle) }
            } else {
                if (items.size >= MAX_ITEMS) full()
                items + Item(newId(), cleanTitle, url)
            }
        }
    }

    override fun rename(id: String, title: String) {
        val cleanTitle = requireTitle(title)
        change { items ->
            val index = indexOf(items, id)
            items.toMutableList().also { it[index] = it[index].copy(title = cleanTitle) }
        }
    }

    override fun remove(id: String) {
        change { items -> items.toMutableList().also { it.removeAt(indexOf(items, id)) } }
    }

    override fun move(id: String, delta: Int) {
        change { items ->
            val index = indexOf(items, id)
            val target = (index + delta).coerceIn(0, items.lastIndex)
            items.toMutableList().also { it.add(target, it.removeAt(index)) }
        }
    }

    private inline fun change(block: (List<Item>) -> List<Item>) {
        synchronized(lock) {
            if (unreadable) throw ProtocolException(ErrorCode.INTERNAL, "Die Lesezeichen konnten nicht gelesen werden")
            val items = block(content.items)
            if (items == content.items) return
            val next = Content(revision = content.revision + 1, items = items)
            val bytes = Protocol.json.encodeToString(Content.serializer(), next).toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_BYTES) full()
            try {
                AtomicFiles.write(file, bytes, "Lesezeichen konnten nicht gespeichert werden")
            } catch (e: IOException) {
                throw ProtocolException(ErrorCode.INTERNAL, e.message ?: "Lesezeichen konnten nicht gespeichert werden")
            }
            content = next
            publish()
        }
    }

    private fun publish() {
        state.value = content.items.map { BookmarkRow(it.id, it.title, it.url) }
    }

    private fun load() {
        if (!file.exists()) return
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            unreadable = true
            return
        }
        content = try {
            Protocol.json.decodeFromString(Content.serializer(), text)
        } catch (_: SerializationException) {
            quarantine()
            return
        } catch (_: IllegalArgumentException) {
            quarantine()
            return
        }
    }

    private fun quarantine() {
        val bad = File(file.parentFile, "${file.name}.bad")
        bad.delete()
        if (!file.renameTo(bad)) unreadable = true
    }

    private fun indexOf(items: List<Item>, id: String): Int =
        items.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: throw ProtocolException(ErrorCode.NOT_FOUND, "Dieses Lesezeichen gibt es nicht mehr")

    private fun requireTitle(title: String): String {
        val clean = title.trim()
        if (clean.isEmpty()) throw ProtocolException(ErrorCode.BAD_REQUEST, "Bitte einen Titel eingeben")
        if (clean.length > Validation.MAX_TITLE_LENGTH || clean.any(Char::isISOControl)) {
            throw ProtocolException(ErrorCode.BAD_REQUEST, "Der Titel ist zu lang oder enthält Steuerzeichen")
        }
        return clean
    }

    private fun requireBookmarkUrl(url: String) {
        if (url.length > MAX_URL_LENGTH) throw ProtocolException(ErrorCode.BAD_REQUEST, "Die Adresse ist zu lang (höchstens $MAX_URL_LENGTH Zeichen)")
        Validation.requireUrl(url)
    }

    private fun full(): Nothing = throw ProtocolException(ErrorCode.BAD_REQUEST, "Lesezeichen-Liste ist voll")

    private companion object {
        const val FORMAT_VERSION = 1
        const val MAX_ITEMS = 60
        const val MAX_URL_LENGTH = 2048
        const val MAX_BYTES = 40 * 1024
    }
}
