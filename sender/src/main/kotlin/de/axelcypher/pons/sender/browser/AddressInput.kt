package de.axelcypher.pons.sender.browser

import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder

/** Macht aus der Eingabe in der Adressleiste eine Adresse: entweder die Seite selbst oder eine Suche. */
object AddressInput {
    /** Werbearme Suche ohne Konto (DuckDuckGo), Region Deutschland. */
    const val SEARCH_PREFIX: String = "https://duckduckgo.com/?kl=de-de&q="

    private val HOST_LIKE = Regex("^[\\p{L}0-9-]+(\\.[\\p{L}0-9-]+)*\\.[\\p{L}]{2,63}(:\\d{1,5})?([/?#].*)?$")
    private val IPV4_LIKE = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?([/?#].*)?$")

    /** `null` bei leerer Eingabe. */
    fun toUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return if (isWebUrl(text)) text else search(text)
        }
        if (!text.contains(' ') && (HOST_LIKE.matches(text) || IPV4_LIKE.matches(text))) {
            val url = "https://$text"
            if (isWebUrl(url)) return url
        }
        return search(text)
    }

    fun search(text: String): String = SEARCH_PREFIX + URLEncoder.encode(text, Charsets.UTF_8.name())

    /** Ob [url] eine http(s)-Adresse mit Host ist. */
    fun isWebUrl(url: String): Boolean {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
        val scheme = uri.scheme?.lowercase()
        return (scheme == "http" || scheme == "https") && !uri.rawAuthority.isNullOrEmpty()
    }
}
