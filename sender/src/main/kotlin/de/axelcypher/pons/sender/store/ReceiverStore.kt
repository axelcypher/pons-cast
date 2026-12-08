package de.axelcypher.pons.sender.store

import de.axelcypher.pons.protocol.PairedReceiver
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Verschlüsselt und entschlüsselt die gespeicherten Kanalschlüssel (in der App: Android Keystore). */
interface Sealer {
    /** @throws GeneralSecurityException */
    fun seal(plain: ByteArray): ByteArray

    /** @throws GeneralSecurityException bei falschem Schlüssel oder veränderten Daten */
    fun open(sealed: ByteArray): ByteArray
}

/** Gekoppelte Fernseher und der zuletzt gewählte. */
data class Receivers(val list: List<PairedReceiver> = emptyList(), val selectedId: String? = null) {
    val selected: PairedReceiver? get() = list.firstOrNull { it.id == selectedId } ?: list.firstOrNull()
}

/**
 * Gekoppelte Fernseher samt Kanalschlüssel, verschlüsselt mit [sealer] in [file] (in der App unter
 * `noBackupFilesDir`, also ohne Sicherung). Ist die Datei kaputt oder der Keystore-Schlüssel weg
 * (z. B. nach Zurücksetzen), beginnt die Liste leer; die Nutzerin koppelt dann neu. Ein
 * Laufzeitfehler des Keystores beim Laden kann vorübergehend sein: Dann bleibt die Datei für diese
 * Sitzung unangetastet (Änderungen nur im Speicher), der nächste Start versucht es erneut.
 */
class ReceiverStore(private val file: File, private val sealer: Sealer) {
    /** Laden scheiterte vorübergehend; die Datei nicht überschreiben. */
    private var keepFile = false
    private val mutableState = MutableStateFlow(load())
    val state: StateFlow<Receivers> = mutableState.asStateFlow()

    /**
     * Fügt hinzu oder ersetzt (gleiche ID) und wählt ihn aus. Wie [remove] und [select]: wirft nie,
     * die Liste im Speicher gilt immer; `false`, wenn das Speichern scheiterte (dann ist die Änderung
     * nach einem Neustart weg).
     */
    @Synchronized
    fun add(receiver: PairedReceiver): Boolean =
        update(Receivers(mutableState.value.list.filterNot { it.id == receiver.id } + receiver, receiver.id))

    @Synchronized
    fun remove(id: String): Boolean {
        val current = mutableState.value
        return update(Receivers(current.list.filterNot { it.id == id }, current.selectedId?.takeIf { it != id }))
    }

    @Synchronized
    fun select(id: String): Boolean {
        val current = mutableState.value
        return if (current.list.any { it.id == id }) update(current.copy(selectedId = id)) else true
    }

    private fun update(next: Receivers): Boolean {
        mutableState.value = next
        if (keepFile) return false
        return try {
            write(next)
            true
        } catch (_: IOException) {
            false
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: RuntimeException) {
            // Keystore meldet manche Fehler als ProviderException/IllegalStateException.
            false
        }
    }

    private fun load(): Receivers {
        if (!file.exists()) return Receivers()
        return try {
            decode(sealer.open(file.readBytes()))
        } catch (_: IOException) {
            Receivers()
        } catch (_: GeneralSecurityException) {
            Receivers()
        } catch (_: SerializationException) {
            Receivers()
        } catch (_: IllegalArgumentException) {
            Receivers()
        } catch (_: RuntimeException) {
            // Keystore-Laufzeitfehler (ProviderException o. Ä.) beim App-Start: nicht abstürzen und die
            // Datei behalten, sie kann beim nächsten Start wieder lesbar sein.
            keepFile = true
            Receivers()
        }
    }

    private fun write(receivers: Receivers) {
        val sealed = sealer.seal(encode(receivers))
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(sealed)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Speichern fehlgeschlagen")
        }
    }

    @Serializable
    private data class Entry(val id: String, val name: String, val key: String)

    @Serializable
    private data class Content(val version: Int = 1, val receivers: List<Entry> = emptyList(), val selected: String? = null)

    internal companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        fun encode(receivers: Receivers): ByteArray {
            val content = Content(receivers = receivers.list.map { Entry(it.id, it.name, Hex.encode(it.key)) }, selected = receivers.selectedId)
            return JSON.encodeToString(Content.serializer(), content).toByteArray(Charsets.UTF_8)
        }

        fun decode(bytes: ByteArray): Receivers {
            val content = JSON.decodeFromString(Content.serializer(), bytes.toString(Charsets.UTF_8))
            val list = content.receivers.map { PairedReceiver(it.id, it.name, Hex.decode(it.key).also { k -> require(k.size == 32) }) }
            return Receivers(list, content.selected)
        }
    }
}

/** Hex statt Base64, weil `java.util.Base64` erst ab API 26 da ist. */
internal object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            for (b in bytes) {
                append(DIGITS[(b.toInt() shr 4) and 0xf])
                append(DIGITS[b.toInt() and 0xf])
            }
        }

    fun decode(text: String): ByteArray {
        require(text.length % 2 == 0) { "Hex-Länge ungerade" }
        return ByteArray(text.length / 2) { i ->
            val hi = DIGITS.indexOf(text[2 * i].lowercaseChar())
            val lo = DIGITS.indexOf(text[2 * i + 1].lowercaseChar())
            require(hi >= 0 && lo >= 0) { "Kein Hex" }
            ((hi shl 4) or lo).toByte()
        }
    }
}
