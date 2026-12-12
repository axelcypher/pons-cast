package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.Failed
import de.axelcypher.pons.protocol.PlaybackState
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.Status
import java.io.IOException

/** Fehler in klaren Worten für die Nutzerin, ohne Fachbegriffe. */
object Problems {
    const val NOT_FOUND: String = "Der Fernseher wurde nicht gefunden. Ist er eingeschaltet und im selben WLAN?"
    const val NO_RECEIVER: String = "Es ist noch kein Fernseher verbunden."
    const val NO_VIDEO: String = "Auf dieser Seite wurde kein passendes Video gefunden."
    const val PROXY_FAILED: String = "Das Tablet konnte das Video nicht weiterleiten."
    const val SAVE_FAILED: String = "Die Auswahl konnte nicht gespeichert werden. Sie gilt, bis die App geschlossen wird."

    fun of(error: Throwable): String =
        when (error) {
            is ProtocolException -> of(error.code, error.message)
            is IOException -> "Der Fernseher antwortet nicht. Ist er eingeschaltet und im selben WLAN?"
            else -> "Etwas hat nicht geklappt. Bitte noch einmal versuchen."
        }

    fun of(failed: Failed): String = of(failed.code, failed.message)

    private fun of(code: ErrorCode, message: String?): String =
        when (code) {
            ErrorCode.UNAUTHORIZED -> "Der Fernseher kennt dieses Gerät nicht mehr. Bitte neu verbinden."
            ErrorCode.CLOCK_SKEW -> "Die Uhrzeit von Tablet und Fernseher weicht ab. Bitte bei beiden die automatische Uhrzeit einschalten."
            ErrorCode.PAIRING_CLOSED -> "Bitte zuerst am Fernseher auf „Koppeln“ drücken."
            ErrorCode.PAIRING_FAILED -> "Die Zahl stimmt nicht. Bitte noch einmal eingeben."
            ErrorCode.TOO_MANY_ATTEMPTS -> "Zu viele Versuche. Bitte einen Moment warten und dann noch einmal."
            // Meldungen des Fernsehers sind schon für Menschen geschrieben (z. B. „YouTube fehlt“).
            ErrorCode.UNSUPPORTED -> message?.takeIf { it.isNotBlank() } ?: "Das kann der Fernseher nicht abspielen."
            ErrorCode.BAD_REQUEST -> "Dieses Video lässt sich nicht senden."
            else -> "Der Fernseher meldet einen Fehler. Bitte noch einmal versuchen."
        }

    /** Text zu einem Zustand mit Fehler, sonst `null`. */
    fun ofStatus(status: Status): String? {
        if (status.state != PlaybackState.ERROR) return null
        val http = httpCode(status.message)
        return when (http) {
            401, 403 -> "Die Seite lässt den Fernseher nicht direkt zu."
            404, 410 -> "Das Video ist nicht mehr verfügbar."
            else -> "Der Fernseher konnte das Video nicht abspielen."
        }
    }

    /** HTTP-Code am Anfang der Meldung des Fernsehers („HTTP 403: …“), sonst `null`. */
    fun httpCode(message: String?): Int? = message?.let { Regex("^HTTP (\\d{3})\\b").find(it) }?.groupValues?.get(1)?.toIntOrNull()
}
