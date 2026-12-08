package de.axelcypher.pons.receiver

import de.axelcypher.pons.protocol.Validation
import java.util.Locale

/** Regeln für den Namen des Fernsehers: wie im Protokoll, aber kürzer, damit er gut lesbar bleibt. */
object NameRules {
    const val MAX_LENGTH = 30

    fun isValid(name: String): Boolean =
        name == name.trim() && name.length in 1..MAX_LENGTH &&
            runCatching { Validation.requireName("name", name) }.isSuccess
}

/** DNS-SD erlaubt für den Dienstnamen höchstens 63 Bytes UTF-8; längere Namen werden gekürzt. */
object NsdNames {
    const val MAX_BYTES = 63

    fun fit(name: String): String {
        if (name.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) return name
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            val chars = Character.charCount(cp)
            val size = name.substring(i, i + chars).toByteArray(Charsets.UTF_8).size
            if (bytes + size > MAX_BYTES) break
            out.append(name, i, i + chars)
            bytes += size
            i += chars
        }
        return out.toString()
    }
}

/** „1:02:03“ bzw. „12:34“ für die Anzeige im Player. */
object TimeText {
    fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
