package de.axelcypher.pons.sender.detect

/** Art eines erkannten Videos; [rank] bestimmt die Reihenfolge (höher = besser). */
enum class VideoKind(val rank: Int, val mimeType: String?) {
    /** HLS-Playlist (`.m3u8`). */
    HLS(3, "application/x-mpegURL"),

    /** DASH-Manifest (`.mpd`). */
    DASH(3, "application/dash+xml"),

    /** Einzelne Videodatei (`.mp4`, `.webm`, …); den genauen Typ liefert [VideoUrls.progressiveMime]. */
    PROGRESSIVE(2, null),

    /** Vermutung: Medienanfrage mit `Range`, aber ohne bekannte Endung. */
    GUESS(1, null),
}

/**
 * Ein Video, das der Sender an den Fernseher schicken kann. Alles stammt aus der Seite und ist
 * unvertrauenswürdig; [VideoDetector] hat es geprüft und gekürzt.
 *
 * @property referer Referer, den der Browser für die Anfrage geschickt hat, bzw. die Adresse des
 *   Rahmens mit dem `<video>`-Element; `null`, dann nimmt der Sender die Seitenadresse.
 * @property positionMs letzte bekannte Wiedergabeposition im Browser.
 */
data class VideoCandidate(
    val url: String,
    val kind: VideoKind,
    val fromPage: Boolean,
    val referer: String?,
    val firstSeen: Long,
    val positionMs: Long? = null,
)
