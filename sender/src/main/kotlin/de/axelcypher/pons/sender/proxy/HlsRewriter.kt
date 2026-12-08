package de.axelcypher.pons.sender.proxy

import java.net.URI
import java.net.URISyntaxException

/**
 * Schreibt eine HLS-Playlist so um, dass alle Adressen (Varianten, Segmente, Schlüssel,
 * Init-Segmente, Tonspuren) über den Proxy des Senders laufen. Relative Adressen werden gegen die
 * endgültige Adresse der Playlist (nach Weiterleitungen) aufgelöst. Was sich nicht als http(s)
 * auflösen lässt (z. B. `skd:`-Schlüssel), bleibt unverändert.
 */
object HlsRewriter {
    private val URI_ATTRIBUTE = Regex("URI=\"([^\"]*)\"")

    /** Ob [text] wie eine HLS-Playlist beginnt (`#EXTM3U`, auch nach BOM oder Leerzeilen). */
    fun isPlaylist(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")

    fun rewrite(playlist: String, base: URI, map: (absoluteUrl: String) -> String): String {
        val out = StringBuilder(playlist.length + playlist.length / 2)
        for (line in playlist.lineSequence()) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> out.append(line)
                trimmed.startsWith("#") -> out.append(
                    URI_ATTRIBUTE.replace(line) { match ->
                        resolve(base, match.groupValues[1])?.let { "URI=\"${map(it)}\"" } ?: match.value
                    },
                )
                else -> out.append(resolve(base, trimmed)?.let(map) ?: line)
            }
            out.append('\n')
        }
        // lineSequence liefert nach einem abschließenden Zeilenumbruch eine leere Zeile; nicht verdoppeln.
        if (playlist.endsWith("\n") && out.endsWith("\n\n")) out.setLength(out.length - 1)
        return out.toString()
    }

    private fun resolve(base: URI, reference: String): String? {
        val resolved = try {
            base.resolve(URI(reference))
        } catch (_: URISyntaxException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        val scheme = resolved.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || resolved.rawAuthority.isNullOrEmpty()) return null
        return resolved.toString()
    }
}
