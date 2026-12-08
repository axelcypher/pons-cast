package de.axelcypher.pons.receiver.web

import java.net.URLDecoder

/** Formulare (`application/x-www-form-urlencoded`, UTF-8) und Cookies lesen. */
object Forms {
    private const val MAX_FIELDS = 32

    /** Felder des Formulars; doppelte Namen: der erste zählt. @throws IllegalArgumentException bei kaputter Kodierung. */
    fun parse(body: ByteArray): Map<String, String> {
        val text = body.toString(Charsets.UTF_8)
        if (text.isEmpty()) return emptyMap()
        val pairs = text.split('&')
        require(pairs.size <= MAX_FIELDS) { "Zu viele Felder" }
        val fields = LinkedHashMap<String, String>()
        for (pair in pairs) {
            if (pair.isEmpty()) continue
            val name = decode(pair.substringBefore('='))
            val value = decode(pair.substringAfter('=', ""))
            if (name !in fields) fields[name] = value
        }
        return fields
    }

    private fun decode(part: String): String = URLDecoder.decode(part, "UTF-8")

    /** Cookies aus dem `Cookie`-Kopf; doppelte Namen: der erste zählt. */
    fun cookies(header: String?): Map<String, String> {
        if (header.isNullOrEmpty()) return emptyMap()
        val cookies = LinkedHashMap<String, String>()
        for (part in header.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val name = part.substring(0, eq).trim()
            if (name !in cookies) cookies[name] = part.substring(eq + 1).trim()
        }
        return cookies
    }
}
