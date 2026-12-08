package de.axelcypher.pons.receiver.playback

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import de.axelcypher.pons.protocol.Done
import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.Reply
import java.net.InetAddress

/** Die Header aus `play`, aufgeteilt für die Datenquelle (Namen schon von `Validation` geprüft). */
class HeaderPlan(
    val userAgent: String?,
    /** Geht nur an den Host der Video-Adresse und seine Subdomains ([CookieScope]). */
    val cookie: String?,
    /** Referer, Origin, Accept, Accept-Language: an jede Anfrage, wie ein Browser. */
    val common: Map<String, String>,
) {
    companion object {
        private val CANONICAL = mapOf(
            "referer" to "Referer",
            "origin" to "Origin",
            "accept" to "Accept",
            "accept-language" to "Accept-Language",
        )

        fun from(headers: Map<String, String>): HeaderPlan {
            var userAgent: String? = null
            var cookie: String? = null
            val common = LinkedHashMap<String, String>()
            for ((name, value) in headers) {
                when (val lower = name.lowercase()) {
                    "user-agent" -> userAgent = value
                    "cookie" -> cookie = value
                    else -> CANONICAL[lower]?.let { common[it] = value }
                }
            }
            return HeaderPlan(userAgent?.takeIf { it.isNotBlank() }, cookie?.takeIf { it.isNotBlank() }, common)
        }
    }
}

/**
 * Cookies sind Zugangsdaten: Der Sender liest sie für die Video-Adresse aus, also bekommt sie nur
 * deren Host samt Subdomains, nicht ein CDN oder eine Weiterleitung auf einen fremden Host. War die
 * Video-Adresse https, geht das Cookie nie über unverschlüsseltes http (Weiterleitung https → http).
 */
object CookieScope {
    fun allows(originHost: String, originHttps: Boolean, requestHost: String, requestHttps: Boolean): Boolean =
        (requestHttps || !originHttps) && allows(originHost, requestHost)

    fun allows(originHost: String, requestHost: String): Boolean {
        val origin = originHost.lowercase().trimEnd('.')
        val host = requestHost.lowercase().trimEnd('.')
        if (origin.isEmpty() || host.isEmpty()) return false
        return host == origin || host.endsWith(".$origin")
    }
}

/** Welche Art Medium; `null` heißt: Media3 entscheidet nach der Endung der Adresse (.m3u8, .mpd). */
object MediaKind {
    private val HLS = setOf("application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "audio/x-mpegurl")
    private const val DASH = "application/dash+xml"

    fun mimeTypeHint(mimeType: String?, url: String): String? {
        val base = mimeType?.substringBefore(';')?.trim()?.lowercase()
        return when {
            base in HLS -> MimeTypes.APPLICATION_M3U8
            base == DASH -> MimeTypes.APPLICATION_MPD
            base == null || base == "application/octet-stream" -> byPath(url)
            else -> null
        }
    }

    private fun byPath(url: String): String? {
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }
}

/** Zustand für `status` aus den Werten von ExoPlayer. */
object PlaybackStates {
    fun of(playerState: Int, playWhenReady: Boolean, hasError: Boolean): PlaybackState =
        when {
            hasError -> PlaybackState.ERROR
            playerState == Player.STATE_BUFFERING -> PlaybackState.LOADING
            playerState == Player.STATE_READY -> if (playWhenReady) PlaybackState.PLAYING else PlaybackState.PAUSED
            playerState == Player.STATE_ENDED -> PlaybackState.ENDED
            else -> PlaybackState.IDLE
        }
}

/**
 * Kurze Meldungen für Menschen. Bei HTTP-Fehlern steht der Code vorn („HTTP 403: …“); der Sender
 * bietet dann den Proxy-Modus an (Absprache mit Schritt 03).
 */
object PlaybackErrors {
    fun message(errorCode: Int, httpStatus: Int?): String {
        if (httpStatus != null) return "HTTP $httpStatus: Der Videoserver lässt den Fernseher nicht zu"
        return when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            -> "Keine Verbindung zum Videoserver"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Video nicht gefunden"
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "Unverschlüsselte Adresse nicht erlaubt"
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "Live-Sendung verpasst, bitte neu starten"
            in IO_RANGE -> "Fehler beim Laden des Videos"
            in PARSING_RANGE -> "Dieses Videoformat wird nicht unterstützt"
            in DECODING_RANGE -> "Der Fernseher kann dieses Video nicht abspielen"
            in AUDIO_RANGE -> "Ton kann nicht wiedergegeben werden"
            in DRM_RANGE -> "Geschützte Videos (DRM) gehen nicht"
            else -> "Wiedergabe fehlgeschlagen"
        }
    }

    private val IO_RANGE = 2000..2999
    private val PARSING_RANGE = 3000..3999
    private val DECODING_RANGE = 4000..4999
    private val AUDIO_RANGE = 5000..5999
    private val DRM_RANGE = 6000..6999
}

/** Regeln, wann der Empfänger etwas darf. */
object ReceiverPolicy {
    /** Updates nur, wenn nichts läuft und der Player zu ist: das Update beendet den Prozess. */
    fun mayInstallUpdate(state: PlaybackState, playerVisible: Boolean): Boolean =
        !playerVisible && (state == PlaybackState.IDLE || state == PlaybackState.ENDED || state == PlaybackState.ERROR)

    /** Ab Android 10 darf ein Dienst nur mit „Über anderen Apps einblenden“ Aktivitäten öffnen. */
    fun mayShowPlayer(overlayAllowed: Boolean, appInForeground: Boolean): Boolean = overlayAllowed || appInForeground
}

/**
 * Adressen, die der Player nie ansprechen darf: der Fernseher selbst (Loopback, Any, Link-Local und
 * jede Adresse einer eigenen Netzwerkschnittstelle). `Validation` sieht nur die Adresse im Befehl, nicht
 * DNS-Namen, Weiterleitungen oder die eigene LAN-Adresse; das prüft der Player beim Verbinden.
 */
class AddressPolicy(private val isLocalInterface: (InetAddress) -> Boolean) {
    fun isSelf(address: InetAddress): Boolean =
        address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress || isLocalInterface(address)
}

/**
 * Öffnet YouTube-Videos in der YouTube-App des Fernsehers: erst die TV-App, dann die normale App,
 * nie einen Browser als Ersatz (docs/protocol.md). [start] startet die Activity und meldet, ob es
 * das Paket gab.
 */
object YouTubeOpener {
    val PACKAGES: List<String> = listOf("com.google.android.youtube.tv", "com.google.android.youtube")

    /** `videoId` ist von `Validation` geprüft (11 Zeichen aus A-Z, a-z, 0-9, - und _). */
    fun url(videoId: String, startMs: Long): String {
        val start = if (startMs >= 1_000) "&t=${startMs / 1_000}s" else ""
        return "https://www.youtube.com/watch?v=$videoId$start"
    }

    fun open(videoId: String, startMs: Long, start: (packageName: String, url: String) -> Boolean): Reply {
        val url = url(videoId, startMs)
        return if (PACKAGES.any { start(it, url) }) Done else Failed(ErrorCode.UNSUPPORTED, "Auf dem Fernseher ist keine YouTube-App installiert")
    }
}
