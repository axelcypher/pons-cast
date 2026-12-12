package de.axelcypher.pons.protocol

import kotlinx.serialization.json.Json

/** Feste Werte des Protokolls, Version 1 (docs/protocol.md). */
public object Protocol {
    /** Protokollversion; steht in [Info.protocol] und in jedem Pfad. */
    public const val VERSION: Int = 1

    /** Diensttyp für NSD/mDNS, unter dem der Empfänger sich im Netz anmeldet. */
    public const val SERVICE_TYPE: String = "_ponscast._tcp."

    /** Vorgabe-Port des Empfängers; maßgeblich ist der Port aus der NSD-Anmeldung. */
    public const val DEFAULT_PORT: Int = 47_610

    public const val PATH_INFO: String = "/v1/info"
    public const val PATH_PAIR_START: String = "/v1/pair/start"
    public const val PATH_PAIR_CONFIRM: String = "/v1/pair/confirm"
    public const val PATH_COMMAND: String = "/v1/command"

    /** Größter erlaubter Anfrage- und Antwortkörper in Bytes. */
    public const val MAX_BODY_BYTES: Int = 64 * 1024

    /** Erlaubte Abweichung der Uhren von Sender und Empfänger; zugleich Fenster der Replay-Sperre. */
    public const val CLOCK_SKEW_MS: Long = 120_000

    /** So lange gilt eine PIN, nachdem der Empfänger die Kopplung geöffnet hat. */
    public const val PIN_LIFETIME_MS: Long = 5 * 60_000

    /** So lange darf zwischen `pair/start` und `pair/confirm` vergehen. */
    public const val PENDING_PAIRING_MS: Long = 2 * 60_000

    /** Falsche PIN-Eingaben je geöffneter Kopplung; danach schließt der Empfänger sie. */
    public const val PIN_ATTEMPTS: Int = 5

    /** JSON-Format aller Nachrichten: Typ-Feld `type`, unbekannte Felder werden ignoriert. */
    public val json: Json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }
}
