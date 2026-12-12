package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.PairedSender
import de.axelcypher.pons.protocol.PairedSenderStore
import de.axelcypher.pons.protocol.Protocol
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Verpackt Kanalschlüssel für die Ablage. In der App AES-GCM mit einem Schlüssel aus dem Android
 * Keystore (`KeystoreKeyWrapper`), in Tests eine Attrappe.
 */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray

    /** @throws Exception wenn der Schlüssel nicht (mehr) zu öffnen ist, z. B. nach Löschen des Keystores. */
    fun unwrap(wrapped: ByteArray): ByteArray
}

/** Was die Oberfläche von einem gekoppelten Sender zeigt (ohne Schlüssel). */
data class SenderSummary(val id: String, val name: String, val pairedAtMs: Long)

/**
 * Gekoppelte Sender als JSON-Datei (in der App unter `noBackupFilesDir`), Schlüssel nur verpackt
 * ([KeyWrapper]). Threadsicher; schreibt atomar (temporäre Datei, dann umbenennen). Einträge, deren
 * Schlüssel sich beim Laden nicht öffnen lässt, bleiben unverändert in der Datei und in [list]
 * (zum Entfernen), werden aber nicht als gekoppelt erkannt; nach einem Neustart wird erneut
 * versucht. Ein Sender, der mit derselben ID neu koppelt, ersetzt den Eintrag. Ist die Datei
 * kaputt, wird sie als `<name>.bad` beiseitegelegt; lässt sie sich gerade nicht lesen, wird bei
 * jedem Zugriff erneut gelesen und nie über sie geschrieben.
 */
class FileSenderStore(private val file: File, private val wrapper: KeyWrapper) : PairedSenderStore {
    @Serializable
    private data class Entry(val id: String, val name: String, val key: String, val pairedAtMs: Long)

    @Serializable
    private data class Content(val version: Int = FORMAT_VERSION, val senders: List<Entry> = emptyList())

    private val lock = Any()
    private val senders = LinkedHashMap<String, PairedSender>()
    private val locked = LinkedHashMap<String, Entry>()
    private var unreadable = false
    private val summaries = MutableStateFlow<List<SenderSummary>>(emptyList())

    /** Gekoppelte Sender für die Anzeige, neueste zuletzt. */
    val list: StateFlow<List<SenderSummary>> = summaries.asStateFlow()

    init {
        synchronized(lock) {
            load()
            publish()
        }
    }

    override fun find(id: String): PairedSender? =
        synchronized(lock) {
            retryLoad()
            senders[id]
        }

    override fun save(sender: PairedSender) {
        require(sender.key.size == KEY_BYTES) { "Kanalschlüssel muss $KEY_BYTES Bytes haben" }
        synchronized(lock) {
            change {
                locked.remove(sender.id)
                senders.remove(sender.id)
                senders[sender.id] = sender
            }
        }
    }

    override fun remove(id: String) {
        synchronized(lock) {
            if (senders.containsKey(id) || locked.containsKey(id)) {
                change {
                    senders.remove(id)
                    locked.remove(id)
                }
            }
        }
    }

    /** Ändert die Liste und speichert; scheitert das Speichern, bleibt der alte Stand (auch im Speicher). */
    private inline fun change(block: () -> Unit) {
        retryLoad()
        if (unreadable) throw IOException("Gekoppelte Geräte konnten nicht gelesen werden")
        val before = LinkedHashMap(senders)
        val lockedBefore = LinkedHashMap(locked)
        block()
        try {
            persist()
        } catch (e: Exception) {
            senders.clear()
            senders.putAll(before)
            locked.clear()
            locked.putAll(lockedBefore)
            throw e
        }
        publish()
    }

    private fun publish() {
        summaries.value = (senders.values.map { SenderSummary(it.id, it.name, it.pairedAtMs) } +
            locked.values.map { SenderSummary(it.id, it.name, it.pairedAtMs) })
            .sortedBy { it.pairedAtMs }
    }

    private fun retryLoad() {
        if (!unreadable) return
        unreadable = false
        load()
        publish()
    }

    private fun load() {
        if (!file.exists()) return
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            unreadable = true
            return
        }
        val content = try {
            Protocol.json.decodeFromString(Content.serializer(), text)
        } catch (_: SerializationException) {
            quarantine()
            return
        } catch (_: IllegalArgumentException) {
            quarantine()
            return
        }
        for (entry in content.senders) {
            val key = try {
                wrapper.unwrap(Hex.decode(entry.key)).takeIf { it.size == KEY_BYTES }
            } catch (_: Exception) {
                null
            }
            if (key != null) senders[entry.id] = PairedSender(entry.id, entry.name, key, entry.pairedAtMs) else locked[entry.id] = entry
        }
    }

    /** Kaputte Datei beiseitelegen statt beim nächsten Speichern überschreiben. */
    private fun quarantine() {
        val bad = File(file.parentFile, "${file.name}.bad")
        bad.delete()
        if (!file.renameTo(bad)) unreadable = true
    }

    private fun persist() {
        val content = Content(
            senders = locked.values.toList() +
                senders.values.map { Entry(it.id, it.name, Hex.encode(wrapper.wrap(it.key)), it.pairedAtMs) },
        )
        val bytes = Protocol.json.encodeToString(Content.serializer(), content).toByteArray(Charsets.UTF_8)
        AtomicFiles.write(file, bytes, "Gekoppelte Geräte konnten nicht gespeichert werden")
    }

    private companion object {
        const val FORMAT_VERSION = 1
        const val KEY_BYTES = 32
    }
}

/** Schreibt atomar: temporäre Datei, `fsync`, umbenennen. Scheitert es, bleibt die alte Datei. */
internal object AtomicFiles {
    fun write(file: File, bytes: ByteArray, failure: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException(failure)
        }
    }
}

/** Hex statt Base64: `java.util.Base64` gibt es erst ab API 26, `android.util.Base64` nicht in JVM-Tests. */
internal object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append(DIGITS[v ushr 4]).append(DIGITS[v and 0x0F])
            }
        }

    fun decode(text: String): ByteArray {
        require(text.length % 2 == 0) { "Hex-Länge ungerade" }
        return ByteArray(text.length / 2) { i ->
            val hi = Character.digit(text[2 * i], 16)
            val lo = Character.digit(text[2 * i + 1], 16)
            require(hi >= 0 && lo >= 0) { "Kein Hex" }
            ((hi shl 4) or lo).toByte()
        }
    }
}
