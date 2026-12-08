package de.axelcypher.pons.sender.browser

import de.axelcypher.pons.protocol.Validation

/**
 * Geteilter Text (Teilen-Ziel der App): Andere Apps teilen oft „Titel https://…“ oder nur die
 * Adresse. Liefert die erste http(s)-Adresse darin, sonst `null`.
 */
object SharedText {
    private val URL = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?)]}'\""
    private const val MAX_TEXT = 16 * 1024

    fun firstUrl(text: String?): String? {
        if (text.isNullOrBlank() || text.length > MAX_TEXT) return null
        val match = URL.find(text)?.value?.trimEnd { it in TRAILING } ?: return null
        return match.takeIf { it.length <= Validation.MAX_URL_LENGTH && AddressInput.isWebUrl(it) }
    }
}
