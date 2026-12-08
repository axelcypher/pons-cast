package de.axelcypher.pons.sender.detect

import java.net.URI
import java.net.URISyntaxException

/** Ordnet Adressen anhand von Endung und Anfrage einer [VideoKind] zu. */
object VideoUrls {
    private val PROGRESSIVE = mapOf("mp4" to "video/mp4", "m4v" to "video/mp4", "webm" to "video/webm", "mov" to "video/quicktime")

    /** Teile von Streams und Begleitdateien: nie ein eigenes Video. */
    private val SEGMENTS = setOf("ts", "m4s", "m4a", "aac", "mp3", "vtt", "webvtt", "srt", "key", "cmfv", "cmfa", "m4f", "init")

    /** Endungen, die bei einer `Range`-Anfrage sicher kein Video sind. */
    private val NOT_VIDEO = setOf(
        "js", "mjs", "css", "html", "htm", "json", "xml", "txt", "png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico",
        "woff", "woff2", "ttf", "otf", "eot", "wasm", "pdf", "zip", "ogg", "oga", "opus", "wav", "flac",
    )

    /** Hosts, deren Medienanfragen Bruchstücke eines Players sind (YouTube läuft über [de.axelcypher.pons.protocol.YouTubeLinks]). */
    private val FRAGMENT_HOSTS = listOf("googlevideo.com")

    /**
     * Art eines Videos, das der Browser über das Netz lädt, oder `null`. [hasRange] heißt, die
     * Anfrage hatte einen `Range`-Header (so laden `<video>`-Elemente Dateien).
     */
    fun classifyRequest(url: String, hasRange: Boolean): VideoKind? {
        val uri = parse(url) ?: return null
        val host = uri.host?.lowercase() ?: return null
        val ext = extension(uri)
        knownKind(ext)?.let { return it }
        if (ext in SEGMENTS) return null
        queryKind(uri)?.let { return it }
        if (!hasRange || ext in NOT_VIDEO) return null
        if (FRAGMENT_HOSTS.any { host == it || host.endsWith(".$it") }) return null
        return VideoKind.GUESS
    }

    /**
     * Art einer Quelle eines `<video>`/`<source>`-Elements. Ohne bekannte Endung gilt sie als
     * Videodatei, weil das Element sie ausdrücklich als Video nennt; [type] ist das `type`-Attribut.
     */
    fun classifyElementSource(url: String, type: String?): VideoKind? {
        val uri = parse(url) ?: return null
        val t = type?.lowercase().orEmpty()
        when {
            "mpegurl" in t -> return VideoKind.HLS
            "dash" in t -> return VideoKind.DASH
        }
        val ext = extension(uri)
        knownKind(ext)?.let { return it }
        if (ext in SEGMENTS || ext in NOT_VIDEO) return null
        return queryKind(uri) ?: VideoKind.PROGRESSIVE
    }

    /** Medientyp einer Videodatei nach Endung, z. B. `video/mp4`, sonst `null`. */
    fun progressiveMime(url: String): String? = parse(url)?.let { PROGRESSIVE[extension(it)] }

    private fun knownKind(ext: String): VideoKind? =
        when (ext) {
            "m3u8" -> VideoKind.HLS
            "mpd" -> VideoKind.DASH
            in PROGRESSIVE -> VideoKind.PROGRESSIVE
            else -> null
        }

    /** Manche Player tragen das Format nur im Query, z. B. `?file=a.m3u8` oder `format=m3u8`. */
    private fun queryKind(uri: URI): VideoKind? {
        val query = uri.rawQuery?.lowercase() ?: return null
        return when {
            ".m3u8" in query || "=m3u8" in query -> VideoKind.HLS
            ".mpd" in query || "=mpd" in query -> VideoKind.DASH
            else -> null
        }
    }

    private fun extension(uri: URI): String {
        val last = uri.rawPath.orEmpty().substringAfterLast('/')
        return if ('.' in last) last.substringAfterLast('.').lowercase() else ""
    }

    private fun parse(url: String): URI? =
        try {
            URI(url).takeIf { it.scheme?.lowercase() in setOf("http", "https") }
        } catch (_: URISyntaxException) {
            null
        }
}
