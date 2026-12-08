package de.axelcypher.pons.sender.browser

import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * Pop-up- und Weiterleitungssperre für Seitenwechsel (`shouldOverrideUrlLoading`):
 * - nur http und https, keine `intent:`-, `market:`- oder App-Links,
 * - ohne Tippen der Nutzerin kein Wechsel auf eine fremde Website (typische Werbe-Weiterleitung),
 * - Weiterleitungen des Servers und Wechsel innerhalb derselben Website sind erlaubt.
 */
object NavigationPolicy {
    enum class Decision { ALLOW, BLOCK }

    /** Zweistufige Endungen, unter denen Websites eine Ebene tiefer liegen (Auswahl, deckt DE/AT/CH/UK ab). */
    private val SECOND_LEVEL = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "ltd.uk", "plc.uk",
        "co.at", "or.at", "gv.at", "ac.at",
        "com.au", "net.au", "org.au", "co.nz", "co.jp", "ne.jp", "or.jp",
        "com.br", "com.tr", "com.cn", "com.mx", "co.za", "co.in", "com.pl",
    )

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun decide(
        target: String,
        currentPage: String?,
        isMainFrame: Boolean,
        hasGesture: Boolean,
        isRedirect: Boolean,
    ): Decision {
        val (scheme, next) = parse(target) ?: return Decision.BLOCK
        if (scheme != "http" && scheme != "https") return Decision.BLOCK
        if (!isMainFrame || hasGesture || isRedirect) return Decision.ALLOW
        val current = currentPage?.let(::parse)?.second ?: return Decision.ALLOW
        if (next == null) return Decision.BLOCK
        return if (siteOf(current) == siteOf(next)) Decision.ALLOW else Decision.BLOCK
    }

    /** Website eines Hosts: die letzten zwei Labels, bei [SECOND_LEVEL]-Endungen drei; IP-Adressen ganz. */
    fun siteOf(host: String): String {
        if (':' in host || IPV4.matches(host)) return host.lowercase()
        val labels = host.lowercase().trimEnd('.').split('.')
        if (labels.size <= 2) return labels.joinToString(".")
        val lastTwo = labels.takeLast(2).joinToString(".")
        return if (lastTwo in SECOND_LEVEL) labels.takeLast(3).joinToString(".") else lastTwo
    }

    /**
     * Schema (klein) und Host. Chromium lässt Zeichen wie `|` in Adressen stehen, die `URI` ablehnt;
     * dann hilft `URL`, die nachsichtiger ist.
     */
    private fun parse(url: String): Pair<String?, String?>? {
        try {
            val uri = URI(url)
            if (uri.host != null || uri.scheme == null || uri.isOpaque) return uri.scheme?.lowercase() to uri.host
        } catch (_: URISyntaxException) {
            // weiter mit URL
        }
        // Backslash oder Nutzerangabe: Chromium und URL trennen den Host verschieden, also sperren.
        if ('\\' in url) return null
        return try {
            val parsed = URL(url)
            if (parsed.userInfo != null) return null
            parsed.protocol?.lowercase() to parsed.host?.takeIf { it.isNotEmpty() }
        } catch (_: MalformedURLException) {
            null
        }
    }
}
