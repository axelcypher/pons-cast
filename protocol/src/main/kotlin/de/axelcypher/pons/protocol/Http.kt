package de.axelcypher.pons.protocol

/** Eine HTTP-Anfrage, unabhängig vom Server oder Client der App; Körper immer JSON. */
public class HttpRequest(
    public val method: String,
    public val path: String,
    public val body: ByteArray = ByteArray(0),
)

/** Eine HTTP-Antwort; Körper immer JSON (`application/json; charset=utf-8`). */
public class HttpResponse(
    public val status: Int,
    public val body: ByteArray,
) {
    public val bodyText: String get() = body.toString(Charsets.UTF_8)

    public companion object {
        public const val CONTENT_TYPE: String = "application/json; charset=utf-8"

        public fun json(status: Int, text: String): HttpResponse = HttpResponse(status, text.toByteArray(Charsets.UTF_8))
    }
}

/**
 * Überträgt eine Anfrage an den Empfänger und liefert seine Antwort. Die Sender-App setzt das mit
 * ihrem HTTP-Client um (Adresse aus NSD); Tests verbinden Sender und Empfänger direkt.
 */
public fun interface Transport {
    public fun exchange(request: HttpRequest): HttpResponse
}
