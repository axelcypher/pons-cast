package de.axelcypher.pons.protocol

import java.net.URI
import java.net.URISyntaxException

/** Erkennt YouTube-Links, damit der Sender sie als [OpenYouTube] an die YouTube-App des Empfängers gibt. */
public object YouTubeLinks {
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val HOSTS = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
        "youtube-nocookie.com", "www.youtube-nocookie.com",
    )
    private val PATH_PREFIXES = listOf("shorts", "embed", "live", "v")

    public fun isVideoId(value: String): Boolean = VIDEO_ID.matches(value)

    /**
     * Die Video-Kennung aus `youtube.com/watch?v=…`, `youtu.be/…`, `/shorts/…`, `/embed/…`, `/live/…`
     * (auch `m.`, `music.`, `www.`, youtube-nocookie.com), sonst `null`.
     */
    public fun videoId(url: String): String? {
        if (url.length > Validation.MAX_URL_LENGTH) return null
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        val segments = uri.path.orEmpty().split('/').filter(String::isNotEmpty)
        val id = when {
            host == "youtu.be" -> segments.firstOrNull()
            host !in HOSTS -> null
            segments.firstOrNull() == "watch" -> queryParameter(uri.rawQuery, "v")
            segments.size >= 2 && segments[0] in PATH_PREFIXES -> segments[1]
            else -> null
        }
        return id?.takeIf(::isVideoId)
    }

    private fun queryParameter(rawQuery: String?, name: String): String? =
        rawQuery?.split('&')?.firstNotNullOfOrNull { part ->
            val key = part.substringBefore('=')
            if (key == name && '=' in part) part.substringAfter('=') else null
        }
}
