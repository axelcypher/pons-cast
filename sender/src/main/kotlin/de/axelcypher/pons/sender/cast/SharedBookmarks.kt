package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.protocol.Validation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Ergebnis einer Abfrage der gemeinsamen Lesezeichen beim gewählten Fernseher. */
sealed interface BookmarkFetch {
    data class Loaded(val receiverId: String, val bookmarks: Bookmarks) : BookmarkFetch

    /** Der Fernseher kennt `bookmarks` nicht (ältere Version): keine gemeinsamen Lesezeichen. */
    data class Unsupported(val receiverId: String) : BookmarkFetch

    data object NoReceiver : BookmarkFetch

    /** Nicht erreichbar oder anderer Fehler; die gemerkte Liste bleibt. */
    data object Unavailable : BookmarkFetch
}

/** Die zuletzt geholte Liste je Fernseher (Kennung des Fernsehers → Einträge). */
@Serializable
data class SharedBookmarksState(val lists: Map<String, List<SharedBookmark>> = emptyMap()) {
    /** Die gemerkten Einträge des Fernsehers [receiverId]. */
    fun itemsFor(receiverId: String?): List<SharedBookmark> = receiverId?.let(lists::get).orEmpty()

    companion object {
        fun encode(state: SharedBookmarksState): String = Protocol.json.encodeToString(serializer(), state)

        /** Liest den Zwischenspeicher; Unlesbares ergibt eine leere Liste, ungültige Einträge fallen weg. */
        fun decode(text: String?): SharedBookmarksState {
            if (text.isNullOrEmpty()) return SharedBookmarksState()
            val state = try {
                Protocol.json.decodeFromString(serializer(), text)
            } catch (_: SerializationException) {
                return SharedBookmarksState()
            } catch (_: IllegalArgumentException) {
                return SharedBookmarksState()
            }
            return SharedBookmarksState(
                state.lists.filterKeys(Validation::isId).mapValues { (_, items) -> Bookmarks(items = items).usableItems() },
            )
        }
    }
}

/**
 * Hält die gemeinsamen Lesezeichen der Fernseher für die Startseite. [refresh] holt sie leise
 * (Fehler erscheinen nicht in der Fernbedienung); die letzte Liste je Fernseher bleibt über [save]
 * gespeichert, damit die Startseite sie auch zeigt, wenn der Fernseher aus ist.
 *
 * Für denselben Fernseher fragt [refresh] nach einer erfolgreichen Abfrage frühestens nach
 * [MIN_INTERVAL_MS] erneut, nach einem Fehler frühestens nach [RETRY_INTERVAL_MS].
 */
class SharedBookmarksController(
    private val fetch: suspend () -> BookmarkFetch,
    load: () -> String?,
    private val save: (String) -> Unit,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(SharedBookmarksState.decode(load()))
    val state: StateFlow<SharedBookmarksState> = mutableState.asStateFlow()

    private var job: Job? = null
    private var jobReceiverId: String? = null

    /** Letzte Abfrage: für welchen Fernseher, wann, und ob sie gelang. */
    private var lastReceiverId: String? = null
    private var lastAt: Long? = null
    private var lastOk = false

    /**
     * Holt die Liste für den gewählten Fernseher [receiverId] (die Oberfläche ruft das beim Öffnen
     * der Startseite, beim Zurückkehren in die App und nach einem Wechsel des Fernsehers).
     */
    fun refresh(receiverId: String?): Job? {
        if (receiverId == null) return null
        if (job?.isActive == true && jobReceiverId == receiverId) return null
        val last = lastAt
        val wait = if (lastOk) MIN_INTERVAL_MS else RETRY_INTERVAL_MS
        if (receiverId == lastReceiverId && last != null && clock() - last in 0 until wait) return null
        job?.cancel()
        jobReceiverId = receiverId
        return scope.launch { apply(receiverId, fetch()) }.also { job = it }
    }

    /** Bricht eine laufende Abfrage ab (die App geht in den Hintergrund). */
    fun cancel() {
        job?.cancel()
    }

    /** Der Fernseher [receiverId] wurde entfernt: laufende Abfrage abbrechen, gemerkte Liste löschen. */
    fun forget(receiverId: String) {
        if (jobReceiverId == receiverId) job?.cancel()
        if (lastReceiverId == receiverId) lastAt = null
        val current = mutableState.value
        if (receiverId !in current.lists) return
        update(SharedBookmarksState(current.lists - receiverId))
    }

    private fun apply(requested: String, result: BookmarkFetch) {
        lastAt = clock()
        lastOk = result is BookmarkFetch.Loaded || result is BookmarkFetch.Unsupported
        lastReceiverId = when (result) {
            is BookmarkFetch.Loaded -> result.receiverId
            is BookmarkFetch.Unsupported -> result.receiverId
            BookmarkFetch.NoReceiver, BookmarkFetch.Unavailable -> requested
        }
        when (result) {
            is BookmarkFetch.Loaded -> store(result.receiverId, result.bookmarks.usableItems())
            is BookmarkFetch.Unsupported -> store(result.receiverId, emptyList())
            BookmarkFetch.NoReceiver, BookmarkFetch.Unavailable -> Unit
        }
    }

    private fun store(receiverId: String, items: List<SharedBookmark>) {
        val current = mutableState.value.lists
        val next = if (items.isEmpty()) current - receiverId else current + (receiverId to items)
        if (next != current) update(SharedBookmarksState(next))
    }

    private fun update(next: SharedBookmarksState) {
        mutableState.value = next
        save(SharedBookmarksState.encode(next))
    }

    companion object {
        const val MIN_INTERVAL_MS: Long = 30_000
        const val RETRY_INTERVAL_MS: Long = 10_000
    }
}
