package de.axelcypher.pons.receiver.web

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference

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
 * Wer die Seite überhaupt sieht: Heimnetz und VPN (private IPv4-Bereiche, 100.64.0.0/10 wie bei
 * manchen VPNs, IPv6 ULA, Link-Local) sowie Loopback (z. B. `adb forward` vom PC). Alles andere
 * bekommt 403, auch wenn ein Router die Seite nach außen weiterleiten würde.
 */
object ClientPolicy {
    fun isAllowed(address: InetAddress?): Boolean {
        if (address == null) return false
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        val bytes = address.address
        return when (address) {
            is Inet4Address -> (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
            is Inet6Address -> (bytes[0].toInt() and 0xFE) == 0xFC
            else -> false
        }
    }
}

/**
 * Gegen DNS-Rebinding: Die Seite antwortet nur, wenn der Browser sie über eine IP-Adresse oder
 * `localhost` aufruft (so zeigt der Fernseher sie an). Eine fremde Seite, deren Name plötzlich auf
 * den Fernseher zeigt, schickt ihren eigenen Namen als `Host` und bekommt 403.
 */
object HostPolicy {
    private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val IPV6 = Regex("^\\[[0-9A-Fa-f:.]{2,45}]$")
    private val PORT = Regex("^:\\d{1,5}$")

    fun isAllowed(host: String?): Boolean {
        if (host == null) return false
        val split = if (host.startsWith("[")) host.indexOf(']') + 1 else host.indexOf(':').let { if (it < 0) host.length else it }
        if (split <= 0) return false
        val name = host.substring(0, split)
        val port = host.substring(split)
        if (port.isNotEmpty() && !PORT.matches(port)) return false
        return name.equals("localhost", ignoreCase = true) || IPV4.matches(name) || IPV6.matches(name)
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
    private class Record {
        val times = ArrayDeque<Long>()
        var lockedUntil = 0L
    }

    private val records = LinkedHashMap<String, Record>()
    private val all = ArrayDeque<Long>()
    private var lockedAllUntil = 0L

    /** Bis wann der Client gesperrt ist, oder `null`. Eine Sperre dauert immer volle [lockMs]. */
    @Synchronized
    fun lockedUntil(client: String): Long? {
        val now = clock()
        if (lockedAllUntil > now) return lockedAllUntil
        return records[client]?.lockedUntil?.takeIf { it > now }
    }

    @Synchronized
    fun failure(client: String) {
        val now = clock()
        val mine = records.remove(client) ?: Record()
        prune(mine.times, now)
        mine.times.addLast(now)
        if (mine.times.size >= perClient) {
            mine.lockedUntil = now + lockMs
            mine.times.clear()
        }
        records[client] = mine // ans Ende: zuletzt aktiv
        while (records.size > maxClients) records.remove(records.keys.first())
        prune(all, now)
        all.addLast(now)
        if (all.size >= overall) {
            lockedAllUntil = now + lockMs
            all.clear()
        }
    }

    @Synchronized
    fun success(client: String) {
        records.remove(client)
    }

    private fun prune(times: ArrayDeque<Long>, now: Long) {
        while (times.isNotEmpty() && times.first() <= now - windowMs) times.removeFirst()
    }
}

/** Eine angemeldete Sitzung; [csrf] steht in jedem Formular. */
class Session internal constructor(val id: String, val csrf: String, val createdAtMs: Long) {
    @Volatile internal var lastSeenMs: Long = createdAtMs

    private val pending = AtomicReference<Notice?>(null)

    /** Hinweis für die nächste Seite (nach einer Änderung). */
    var notice: Notice?
        get() = pending.get()
        set(value) = pending.set(value)

    /** Holt den Hinweis und löscht ihn in einem Schritt, damit er genau einmal erscheint. */
    fun takeNotice(): Notice? = pending.getAndSet(null)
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

        /** Sieht aus wie ein [token] (32 Hex-Zeichen). */
        fun isToken(value: String?): Boolean = value != null && value.length == 32 && value.all { it in HEX }

        fun sameToken(a: String?, b: String?): Boolean =
            a != null && b != null && MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
