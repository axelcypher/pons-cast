package de.axelcypher.pons.sender.filter

import java.io.BufferedReader

/**
 * Werbe- und Tracker-Hosts aus einer Hosts-Datei (Asset `blocklist/hosts.txt`, docs/sender.md).
 * Gesperrt ist ein Host, wenn er selbst oder eine übergeordnete Domain in der Liste steht
 * (`ads.example.org` sperrt auch `x.ads.example.org`). Der Abgleich prüft je Label einen Eintrag im
 * HashSet, kostet also O(Länge der Domain). Unveränderlich und damit aus jedem Thread nutzbar.
 */
class HostBlocklist private constructor(private val hosts: Set<String>) {
    val size: Int get() = hosts.size

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrEmpty() || hosts.isEmpty()) return false
        var candidate = host.lowercase().trimEnd('.')
        // IP-Literale stehen nicht in der Liste; ein Abgleich mit Teilen davon wäre sinnlos.
        if (candidate.startsWith("[") || candidate.contains(':')) return false
        while (candidate.isNotEmpty()) {
            if (candidate in hosts) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
        return false
    }

    companion object {
        val EMPTY: HostBlocklist = HostBlocklist(emptySet())

        /** Höchstzahl der Einträge; schützt vor einer kaputten oder riesigen Datei. */
        const val MAX_ENTRIES: Int = 500_000

        private val WHITESPACE = Regex("\\s+")
        private val HOST = Regex("^[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?(\\.[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?)+$")
        private val IGNORED = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "0.0.0.0", "ip6-localhost", "ip6-loopback")

        /** Liest Zeilen im Hosts-Format (`0.0.0.0 host`) oder nur Hostnamen; Kommentare mit `#`. */
        fun parse(lines: Sequence<String>): HostBlocklist {
            val set = HashSet<String>(131_072)
            for (raw in lines) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val parts = line.split(WHITESPACE)
                val name = when {
                    parts.size == 1 -> parts[0]
                    isSinkAddress(parts[0]) -> parts[1]
                    else -> continue
                }.lowercase().trimEnd('.')
                if (name in IGNORED || name.length > 253 || !HOST.matches(name)) continue
                // Reine IPv4-Adressen sind keine Hostnamen.
                if (name.all { it.isDigit() || it == '.' }) continue
                set.add(name)
                if (set.size >= MAX_ENTRIES) break
            }
            return HostBlocklist(set)
        }

        fun parse(reader: BufferedReader): HostBlocklist = reader.useLines { parse(it) }

        private fun isSinkAddress(value: String): Boolean = value == "0.0.0.0" || value == "127.0.0.1" || value == "::" || value == "::1"
    }
}
