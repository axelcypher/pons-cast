package de.axelcypher.pons.protocol

import kotlinx.serialization.Serializable

/** Fehlerarten des Protokolls mit dem HTTP-Status, unter dem der Empfänger sie meldet. */
@Serializable
public enum class ErrorCode(public val httpStatus: Int) {
    BAD_REQUEST(400),
    UNAUTHORIZED(401),
    PAIRING_CLOSED(403),
    PAIRING_FAILED(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    REPLAYED(409),
    CLOCK_SKEW(409),
    PAYLOAD_TOO_LARGE(413),
    UNSUPPORTED(422),
    TOO_MANY_ATTEMPTS(429),
    INTERNAL(500),
}

/** Fehler im Protokoll; [code] sagt, was schiefging, die Nachricht ist für Protokolle und Anzeige. */
public class ProtocolException(public val code: ErrorCode, message: String) : Exception(message)

internal fun fail(code: ErrorCode, message: String): Nothing = throw ProtocolException(code, message)
