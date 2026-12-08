package de.axelcypher.pons.receiver.web

import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Zugangscode der Lesezeichen-Seite: 10 Zeichen aus 31 ohne Verwechsler (kein 0/O, 1/I/L), also
 * knapp 50 Bit. Angezeigt in Fünfergruppen, eingegeben in beliebiger Schreibweise mit oder ohne Trenner.
 */
object AccessCodes {
    const val LENGTH = 10
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun generate(random: SecureRandom): String = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    fun isValid(code: String): Boolean = code.length == LENGTH && code.all { it in ALPHABET }

    fun format(code: String): String = code.chunked(LENGTH / 2).joinToString("-")

    /** Großschreibung, ohne Leerzeichen und Bindestriche. */
    fun normalize(input: String): String = input.uppercase().filterNot { it == ' ' || it == '-' || it == '\t' }

    /** Vergleich in konstanter Zeit, damit die Antwortzeit nichts über den Code verrät. */
    fun matches(expected: String, input: String): Boolean =
        MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), normalize(input).toByteArray(Charsets.UTF_8))
}

/**
 * Wer die Seite überhaupt sieht: Heimnetz und VPN (private IPv4-Bereiche, IPv6 ULA, Link-Local)
 * sowie Loopback (z. B. `adb forward` vom PC). Alles andere bekommt 403, auch wenn ein Router die
 * Seite nach außen weiterleiten würde.
 */
object ClientPolicy {
    fun isAllowed(address: InetAddress?): Boolean {
        if (address == null) return false
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        return address is Inet6Address && (address.address[0].toInt() and 0xFE) == 0xFC
    }
}

/**
 * Bremse gegen Durchprobieren: je Client nach [perClient] Fehlversuchen in [windowMs] gesperrt für
 * [lockMs]; über alle Clients nach [overall] Fehlversuchen im Fenster gesperrt für alle (gegen
 * Versuche von vielen Adressen). Erfolg setzt den Client zurück. Threadsicher.
 */
class LoginThrottle(
    private val clock: () -> Long,
    private val perClient: Int = 5,
    private val overall: Int = 20,
    private val windowMs: Long = 15 * 60_000L,
    private val lockMs: Long = 15 * 60_000L,
    private val maxClients: Int = 256,
) {
    private val failures = LinkedHashMap<String, ArrayDeque<Long>>()
    private val all = ArrayDeque<Long>()
    private var lockedAllUntil = 0L

    /** Bis wann der Client gesperrt ist, oder `null`. */
    @Synchronized
    fun lockedUntil(client: String): Long? {
        val now = clock()
        if (lockedAllUntil > now) return lockedAllUntil
        val mine = failures[client]?.also { prune(it, now) } ?: return null
        if (mine.size < perClient) return null
        val until = mine.last() + lockMs
        return until.takeIf { it > now }
    }

    @Synchronized
    fun failure(client: String) {
        val now = clock()
        val mine = failures.remove(client) ?: ArrayDeque()
        prune(mine, now)
        mine.addLast(now)
        failures[client] = mine // ans Ende: zuletzt aktiv
        while (failures.size > maxClients) failures.remove(failures.keys.first())
        prune(all, now)
        all.addLast(now)
        if (all.size >= overall) {
            lockedAllUntil = now + lockMs
            all.clear()
        }
    }

    @Synchronized
    fun success(client: String) {
        failures.remove(client)
    }

    private fun prune(times: ArrayDeque<Long>, now: Long) {
        while (times.isNotEmpty() && times.first() <= now - windowMs) times.removeFirst()
    }
}

/** Eine angemeldete Sitzung; [csrf] steht in jedem Formular. */
class Session internal constructor(val id: String, val csrf: String, val createdAtMs: Long) {
    @Volatile internal var lastSeenMs: Long = createdAtMs

    /** Hinweis für die nächste Seite (nach einer Änderung), einmal angezeigt. */
    @Volatile var notice: Notice? = null
}

class Notice(val text: String, val isError: Boolean)

/**
 * Sitzungen im Speicher: zufällige 128-Bit-IDs, abgelaufen nach [idleMs] ohne Anfrage oder spätestens
 * nach [maxAgeMs]; höchstens [max] gleichzeitig (die älteste fällt weg). Neustart der App meldet ab.
 */
class Sessions(
    private val clock: () -> Long,
    private val random: SecureRandom,
    private val idleMs: Long = 30 * 60_000L,
    private val maxAgeMs: Long = 8 * 60 * 60_000L,
    private val max: Int = 16,
) {
    private val sessions = LinkedHashMap<String, Session>()

    @Synchronized
    fun create(): Session {
        val session = Session(token(random), token(random), clock())
        sessions[session.id] = session
        while (sessions.size > max) sessions.remove(sessions.keys.first())
        return session
    }

    /** Die gültige Sitzung zur ID; verlängert den Leerlauf. */
    @Synchronized
    fun find(id: String?): Session? {
        if (id == null) return null
        val session = sessions[id] ?: return null
        val now = clock()
        if (now - session.lastSeenMs >= idleMs || now - session.createdAtMs >= maxAgeMs) {
            sessions.remove(id)
            return null
        }
        session.lastSeenMs = now
        return session
    }

    @Synchronized
    fun end(id: String) {
        sessions.remove(id)
    }

    @Synchronized
    fun endAll() {
        sessions.clear()
    }

    companion object {
        private const val HEX = "0123456789abcdef"

        /** 128 Bit als Hex. */
        fun token(random: SecureRandom): String {
            val bytes = ByteArray(16).also(random::nextBytes)
            return buildString(32) {
                for (b in bytes) {
                    val v = b.toInt() and 0xFF
                    append(HEX[v ushr 4]).append(HEX[v and 0x0F])
                }
            }
        }

        fun sameToken(a: String?, b: String?): Boolean =
            a != null && b != null && MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
