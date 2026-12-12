package de.axelcypher.pons.sender.browser

import de.axelcypher.pons.protocol.Validation

/**
 * Geteilter Text (Teilen-Ziel der App): Andere Apps teilen oft „Titel https://…“ oder nur die
 * Adresse. Liefert die erste http(s)-Adresse darin, sonst `null`.
 */
object SharedText {
    private val URL = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private const val PUNCTUATION = ".,;:!?"
    private val PAIRS = mapOf(')' to '(', ']' to '[', '}' to '{')
    private const val MAX_TEXT = 16 * 1024

    fun firstUrl(text: String?): String? {
        if (text.isNullOrBlank() || text.length > MAX_TEXT) return null
        val match = URL.find(text)?.value?.let(::trimTrailing) ?: return null
        return match.takeIf { it.length <= Validation.MAX_URL_LENGTH && AddressInput.isWebUrl(it) }
    }

    /**
     * Satzzeichen am Ende gehören zum Text, nicht zur Adresse. Klammern und `'` nur, wenn sie in der
     * Adresse kein Gegenstück haben (`…/Alien_(Film)` bleibt ganz, `(https://…)` verliert die Klammer).
     */
    private fun trimTrailing(url: String): String {
        var end = url.length
        while (end > 0) {
            val c = url[end - 1]
            val part = url.substring(0, end)
            val drop = when {
                c in PUNCTUATION -> true
                c in PAIRS -> part.count { it == PAIRS.getValue(c) } < part.count { it == c }
                c == '\'' -> part.count { it == '\'' } % 2 == 1
                else -> false
            }
            if (!drop) break
            end--
        }
        return url.substring(0, end)
    }
}
