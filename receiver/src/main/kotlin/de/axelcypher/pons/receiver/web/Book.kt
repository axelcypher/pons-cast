package de.axelcypher.pons.receiver.web

import de.axelcypher.pons.protocol.SharedBookmark

/**
 * Die Lesezeichen-Liste des Fernsehers, wie die Seite sie braucht. Änderungen prüfen Grenzen und
 * Adressen (Regeln von `Bookmarks` in `protocol`) und werfen bei Verstößen `ProtocolException` mit
 * einer Meldung, die die Seite anzeigt.
 */
interface BookmarkBook {
    /** Höchstzahl der Einträge (für die Anzeige „x von y“). */
    val limit: Int

    fun list(): List<SharedBookmark>

    /** Leerer [title]: der Host der Adresse wird der Titel. */
    fun add(title: String, url: String)

    fun rename(id: String, title: String)

    fun remove(id: String)

    /** Um [delta] Plätze verschieben (−1 nach oben, +1 nach unten). */
    fun move(id: String, delta: Int)
}
