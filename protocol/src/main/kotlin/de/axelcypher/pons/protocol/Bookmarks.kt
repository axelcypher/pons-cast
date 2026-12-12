package de.axelcypher.pons.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.IDN
import java.net.URI
import java.net.URISyntaxException

/**
 * Ein gemeinsames Lesezeichen aus der Liste am Fernseher. Die [id] vergibt der Fernseher; sie
 * bleibt beim Umbenennen und Verschieben gleich.
 */
@Serializable
public data class SharedBookmark(val id: String, val title: String, val url: String)

/** Fragt die gemeinsame Lesezeichen-Liste des Fernsehers ab; Antwort ist [Bookmarks]. */
@Serializable
@SerialName("bookmarks")
public data object GetBookmarks : Command

/**
 * Die gemeinsame Lesezeichen-Liste des Fernsehers in Anzeigereihenfolge. [revision] zählt jede
 * Änderung hoch; ein neu installierter Fernseher beginnt wieder bei 0, Sender vergleichen deshalb
 * die Einträge, nicht die Revision.
 *
 * Gepflegt wird die Liste nur am Fernseher (Webseite mit Zugangscode, docs/protocol.md). Die
 * Änderungen sind reine Funktionen: Jede liefert eine neue Liste mit `revision + 1` und wirft
 * [ProtocolException] mit [ErrorCode.BAD_REQUEST] (ungültig, doppelt, Liste voll) oder
 * [ErrorCode.NOT_FOUND] (unbekannte [SharedBookmark.id]).
 */
@Serializable
@SerialName("bookmarks")
public data class Bookmarks(val revision: Long = 0, val items: List<SharedBookmark> = emptyList()) : Reply {
    /**
     * Hängt ein Lesezeichen an. Ist [title] leer, wird der Host der Adresse der Titel. [newId]
     * liefert eine neue Kennung (Base64url, 16 bis 64 Zeichen); ist sie vergeben oder ungültig, wird
     * neu gezogen, nach acht Versuchen meldet `add` [ErrorCode.INTERNAL].
     */
    public fun add(title: String, url: String, newId: () -> String): Bookmarks {
        if (items.size >= MAX_ITEMS) bad(FULL)
        val cleanUrl = url.trim()
        requireUrl(cleanUrl)
        if (items.any { it.url == cleanUrl }) bad("Dieses Lesezeichen gibt es schon")
        val cleanTitle = cleanTitle(title).ifEmpty { cleanTitle(hostLabel(cleanUrl)) }
        if (cleanTitle.isEmpty()) bad("Titel fehlt")
        val id = generateSequence(newId).take(ID_ATTEMPTS)
            .firstOrNull { candidate -> Validation.isId(candidate) && items.none { it.id == candidate } }
            ?: fail(ErrorCode.INTERNAL, "Keine freie Kennung gefunden")
        return changed(items + SharedBookmark(id, cleanTitle, cleanUrl))
    }

    /** Gibt dem Lesezeichen [id] den Titel [title] (wird bereinigt, darf nicht leer sein). */
    public fun rename(id: String, title: String): Bookmarks {
        val index = indexOf(id)
        val cleanTitle = cleanTitle(title)
        if (cleanTitle.isEmpty()) bad("Titel fehlt")
        return changed(items.toMutableList().apply { set(index, items[index].copy(title = cleanTitle)) })
    }

    /** Entfernt das Lesezeichen [id]. */
    public fun remove(id: String): Bookmarks {
        val index = indexOf(id)
        return changed(items.toMutableList().apply { removeAt(index) })
    }

    /**
     * Verschiebt das Lesezeichen [id] um [delta] Plätze (negativ = nach oben), höchstens bis an den
     * Rand. Ändert sich die Reihenfolge nicht, kommt diese Liste unverändert zurück.
     */
    public fun move(id: String, delta: Int): Bookmarks {
        val from = indexOf(id)
        val to = (from.toLong() + delta).coerceIn(0, items.lastIndex.toLong()).toInt()
        if (to == from) return this
        return changed(items.toMutableList().apply { add(to, removeAt(from)) })
    }

    /**
     * Die Einträge, die diese Version anzeigen kann. Ein ungültiger oder doppelter Eintrag (etwa
     * von einem neueren Fernseher mit anderen Grenzen) fällt weg, statt die ganze Liste zu verwerfen.
     */
    public fun usableItems(): List<SharedBookmark> {
        val ids = HashSet<String>()
        val urls = HashSet<String>()
        return items.filter { item ->
            val usable = item.id !in ids && item.url !in urls && runCatching { requireItem(item) }.isSuccess
            if (usable) {
                ids += item.id
                urls += item.url
            }
            usable
        }.take(MAX_ITEMS)
    }

    private fun indexOf(id: String): Int {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) fail(ErrorCode.NOT_FOUND, "Lesezeichen nicht gefunden")
        return index
    }

    private fun changed(newItems: List<SharedBookmark>): Bookmarks {
        val next = Bookmarks(revision + 1, newItems)
        if (next.serializedSize() > MAX_SERIALIZED_BYTES) bad(FULL)
        return next
    }

    private fun serializedSize(): Int =
        Protocol.json.encodeToString(Reply.serializer(), this).toByteArray(Charsets.UTF_8).size

    public companion object {
        /** Höchstens so viele Lesezeichen; mehr passt nicht übersichtlich auf die Startseite. */
        public const val MAX_ITEMS: Int = 60

        /** Längste Adresse eines Lesezeichens. */
        public const val MAX_URL_LENGTH: Int = 2048

        /** Längster Titel; längere werden beim Anlegen und Umbenennen gekürzt. */
        public const val MAX_TITLE_LENGTH: Int = 100

        /**
         * Größte Liste als JSON (UTF-8). Verschlüsselt und in Base64 bleibt die Antwort so sicher
         * unter [Protocol.MAX_BODY_BYTES].
         */
        public const val MAX_SERIALIZED_BYTES: Int = 40 * 1024

        /** Leere Liste ohne Änderungen, Ausgangspunkt am Fernseher. */
        public val EMPTY: Bookmarks = Bookmarks()

        private const val ID_ATTEMPTS = 8
        private const val FULL = "Lesezeichen-Liste ist voll"
        private val SPACES = Regex("\\s+")

        /**
         * Prüft eine ganze Liste, etwa nach dem Laden aus dem Speicher: Revision nicht negativ,
         * höchstens [MAX_ITEMS] Einträge und [MAX_SERIALIZED_BYTES], jeder Eintrag gültig,
         * Kennungen und Adressen ohne Doppelte.
         */
        public fun requireValid(bookmarks: Bookmarks) {
            if (bookmarks.revision < 0) bad("revision ist negativ")
            if (bookmarks.items.size > MAX_ITEMS) bad(FULL)
            bookmarks.items.forEach(::requireItem)
            if (bookmarks.items.distinctBy { it.id }.size != bookmarks.items.size) bad("Kennung kommt doppelt vor")
            if (bookmarks.items.distinctBy { it.url }.size != bookmarks.items.size) bad("Dieses Lesezeichen gibt es schon")
            if (bookmarks.serializedSize() > MAX_SERIALIZED_BYTES) bad(FULL)
        }

        /**
         * Titel, wie die Liste ihn speichert: Leer- und Steuerzeichen werden zu einem Leerzeichen,
         * unsichtbare Formatzeichen (etwa Schreibrichtungswechsel U+202E) fallen weg, außen gekürzt,
         * höchstens [MAX_TITLE_LENGTH] Zeichen (ohne ein Zeichenpaar zu teilen).
         */
        public fun cleanTitle(raw: String): String {
            val flat = buildString {
                raw.forEach { if (it.isISOControl()) append(' ') else if (!it.isFormat()) append(it) }
            }.replace(SPACES, " ").trim()
            if (flat.length <= MAX_TITLE_LENGTH) return flat
            val end = if (flat[MAX_TITLE_LENGTH - 1].isHighSurrogate()) MAX_TITLE_LENGTH - 1 else MAX_TITLE_LENGTH
            return flat.substring(0, end).trimEnd()
        }

        private fun requireItem(item: SharedBookmark) {
            Validation.requireId("id", item.id)
            if (item.title.isBlank() || item.title.length > MAX_TITLE_LENGTH || item.title.any { it.isISOControl() || it.isFormat() }) {
                bad("Titel muss 1 bis $MAX_TITLE_LENGTH Zeichen ohne Steuerzeichen haben")
            }
            requireUrl(item.url)
        }

        /** Wie [Validation.requireUrl], dazu höchstens [MAX_URL_LENGTH] Zeichen und keine Zugangsdaten in der Adresse. */
        private fun requireUrl(url: String) {
            if (url.length > MAX_URL_LENGTH) bad("Adresse zu lang (höchstens $MAX_URL_LENGTH Zeichen)")
            Validation.requireUrl(url)
            val authority = try {
                URI(url).rawAuthority.orEmpty()
            } catch (_: URISyntaxException) {
                bad("url ist ungültig")
            }
            if ('@' in authority) bad("Adresse darf keine Zugangsdaten enthalten")
        }

        /**
         * Host lesbar, ohne Port und `www.` (Punycode wird zu Umlauten); `URI.host` fehlt bei Namen
         * mit `_` oder Umlauten, dann aus der Autorität.
         */
        private fun hostLabel(url: String): String {
            val uri = runCatching { URI(url) }.getOrNull() ?: return ""
            val host = uri.host ?: uri.rawAuthority?.substringBefore(':') ?: return ""
            return runCatching { IDN.toUnicode(host, IDN.ALLOW_UNASSIGNED) }.getOrDefault(host).removePrefix("www.")
        }

        private fun Char.isFormat(): Boolean = Character.getType(this) == Character.FORMAT.toInt()

        private fun bad(message: String): Nothing = fail(ErrorCode.BAD_REQUEST, message)
    }
}
