package de.axelcypher.pons.sender.store

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Lesezeichen als Kachel auf der Startseite. */
@Serializable
data class Bookmark(val title: String, val url: String)

/** Reine Regeln für die Lesezeichenliste; gespeichert wird sie in der App als JSON ([encode]/[decode]). */
object Bookmarks {
    const val MAX_BOOKMARKS: Int = 60
    const val MAX_TITLE: Int = 60
    private const val MAX_URL = 2048
    private val JSON = Json { ignoreUnknownKeys = true }

    /** Fügt hinzu oder benennt um, wenn die Adresse schon da ist; neue Einträge kommen ans Ende. */
    fun add(list: List<Bookmark>, title: String, url: String): List<Bookmark> {
        if (url.length > MAX_URL) return list
        val clean = cleanTitle(title, url)
        val existing = list.indexOfFirst { it.url == url }
        if (existing >= 0) return list.toMutableList().also { it[existing] = Bookmark(clean, url) }
        if (list.size >= MAX_BOOKMARKS) return list
        return list + Bookmark(clean, url)
    }

    fun rename(list: List<Bookmark>, url: String, title: String): List<Bookmark> =
        list.map { if (it.url == url) Bookmark(cleanTitle(title, url), url) else it }

    fun remove(list: List<Bookmark>, url: String): List<Bookmark> = list.filterNot { it.url == url }

    fun contains(list: List<Bookmark>, url: String?): Boolean = url != null && list.any { it.url == url }

    /** Titel ohne Steuerzeichen, gekürzt; leer = Host der Adresse. */
    fun cleanTitle(title: String, url: String): String =
        title.filterNot { it.isISOControl() }.trim().take(MAX_TITLE).trim().ifEmpty {
            url.substringAfter("://").substringBefore('/').removePrefix("www.").take(MAX_TITLE)
        }

    fun encode(list: List<Bookmark>): String = JSON.encodeToString(ListSerializer(Bookmark.serializer()), list)

    fun decode(text: String?): List<Bookmark> {
        if (text.isNullOrEmpty()) return emptyList()
        return try {
            JSON.decodeFromString(ListSerializer(Bookmark.serializer()), text).take(MAX_BOOKMARKS)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }
}
