package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.Play
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.protocol.YouTubeLinks
import de.axelcypher.pons.sender.detect.VideoCandidate
import de.axelcypher.pons.sender.detect.VideoKind
import de.axelcypher.pons.sender.detect.VideoUrls
import java.net.URI
import java.net.URISyntaxException

/** Was der Browser über die Seite weiß, als die Nutzerin auf „Abspielen“ tippt. */
data class PageContext(val url: String, val title: String?, val userAgent: String?)

/**
 * Baut [Play] aus einem erkannten Video: Referer und Origin der Seite (bzw. des Rahmens), Cookies
 * für die Video-Adresse und User-Agent der WebView, damit der Fernseher das Video so lädt wie der
 * Browser. Das Ergebnis besteht [Validation.requireValid]; sonst wirft die Funktion
 * [de.axelcypher.pons.protocol.ProtocolException].
 */
object PlayBuilder {
    fun build(candidate: VideoCandidate, page: PageContext, cookie: String?, startMs: Long): Play {
        val referer = (candidate.referer ?: page.url).substringBefore('#')
        val headers = linkedMapOf<String, String>()
        if (isHttp(referer)) {
            headers["Referer"] = referer
            originOf(referer)?.let { headers["Origin"] = it }
        }
        page.userAgent?.takeIf { it.isNotBlank() && it.length <= Validation.MAX_HEADER_VALUE && !hasControl(it) }
            ?.let { headers["User-Agent"] = it }
        cookie?.trim()?.takeIf { it.isNotEmpty() && it.length <= Validation.MAX_HEADER_VALUE && !hasControl(it) }
            ?.let { headers["Cookie"] = it }
        // Zu viele Header zusammen: zuerst das Cookie weglassen (der Proxy-Modus schickt es trotzdem).
        if (headers.entries.sumOf { it.key.length + it.value.length } > Validation.MAX_HEADERS_TOTAL) headers.remove("Cookie")
        val play = Play(
            url = candidate.url,
            headers = headers,
            mimeType = mimeTypeOf(candidate),
            title = cleanTitle(page.title),
            startMs = startMs.coerceIn(0, Validation.MAX_POSITION_MS),
        )
        Validation.requireValid(play)
        return play
    }

    fun mimeTypeOf(candidate: VideoCandidate): String? =
        when (candidate.kind) {
            VideoKind.HLS, VideoKind.DASH -> candidate.kind.mimeType
            VideoKind.PROGRESSIVE, VideoKind.GUESS -> VideoUrls.progressiveMime(candidate.url)
        }

    /**
     * Startzeit für `youtube`: die Position des Players in der Seite (auch 0, wenn die Nutzerin an
     * den Anfang gespult hat), ohne Player die Zeitangabe im Link (`?t=90`, geteilte Links), sonst 0.
     */
    fun youTubeStartMs(pageUrl: String, pagePositionMs: Long?): Long =
        (pagePositionMs ?: YouTubeLinks.startMs(pageUrl)).coerceIn(0, Validation.MAX_POSITION_MS)

    /** Titel ohne Steuerzeichen, höchstens [Validation.MAX_TITLE_LENGTH] Zeichen, leer = `null`. */
    fun cleanTitle(title: String?): String? =
        title?.filterNot { it.isISOControl() }?.trim()?.take(Validation.MAX_TITLE_LENGTH)?.trim()?.ifEmpty { null }

    /** `scheme://host[:port]` einer http(s)-Adresse. */
    fun originOf(url: String): String? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        val authority = uri.rawAuthority?.substringAfterLast('@') ?: return null
        if (scheme != "http" && scheme != "https") return null
        return "$scheme://${authority.lowercase()}"
    }

    private fun isHttp(url: String): Boolean = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun hasControl(value: String): Boolean = value.any { it.isISOControl() && it != '\t' }
}
