package de.axelcypher.pons.protocol

import java.net.IDN
import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.UnknownHostException

/** Prüfregeln für alles, was über das Netz kommt (docs/protocol.md, Abschnitt Prüfungen). */
public object Validation {
    /** Header, die ein [Play]-Befehl mitgeben darf (Kleinschreibung). */
    public val ALLOWED_HEADERS: Set<String> =
        setOf("referer", "origin", "cookie", "user-agent", "accept", "accept-language")

    public const val MAX_URL_LENGTH: Int = 8192
    public const val MAX_HEADER_VALUE: Int = 8192
    public const val MAX_HEADERS_TOTAL: Int = 16_384
    public const val MAX_TITLE_LENGTH: Int = 300
    public const val MAX_NAME_LENGTH: Int = 64
    public const val MAX_POSITION_MS: Long = 30L * 24 * 60 * 60 * 1000
    public const val MAX_SEEK_DELTA_MS: Long = 24L * 60 * 60 * 1000

    private val ID = Regex("^[A-Za-z0-9_-]{16,64}$")
    private val MIME = Regex("^[A-Za-z0-9][A-Za-z0-9!#$&^_.+-]{0,63}/[A-Za-z0-9][A-Za-z0-9!#$&^_.+-]{0,63}$")
    private val NUMERIC_LABEL = Regex("^(0x[0-9a-f]*|[0-9]+)$")
    private val DOTTED_QUAD = Regex("""^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$""")
    private const val SELF = "url zeigt auf den Empfänger selbst"

    /** Kennungen von Sender, Empfänger, Kopplung und Lesezeichen: Base64url, 16 bis 64 Zeichen. */
    public fun isId(value: String): Boolean = ID.matches(value)

    /** Wie [isId], wirft sonst [ProtocolException] mit [ErrorCode.BAD_REQUEST]. */
    public fun requireId(field: String, value: String) {
        if (!isId(value)) bad("$field ist keine gültige Kennung")
    }

    /** Anzeigenamen von Geräten: 1 bis 64 Zeichen, keine Steuerzeichen. */
    public fun requireName(field: String, value: String) {
        if (value.isBlank() || value.length > MAX_NAME_LENGTH || value.any(Char::isISOControl)) {
            bad("$field muss 1 bis $MAX_NAME_LENGTH Zeichen ohne Steuerzeichen haben")
        }
    }

    /** Prüft einen Befehl; wirft [ProtocolException] mit [ErrorCode.BAD_REQUEST]. */
    public fun requireValid(command: Command) {
        when (command) {
            is Play -> requirePlay(command)
            is OpenYouTube -> {
                if (!YouTubeLinks.isVideoId(command.videoId)) bad("videoId ist keine YouTube-Kennung")
                if (command.startMs !in 0..MAX_POSITION_MS) bad("startMs außerhalb des Bereichs")
            }
            is Seek -> if (command.positionMs !in 0..MAX_POSITION_MS) bad("positionMs außerhalb des Bereichs")
            is SeekBy -> if (command.deltaMs !in -MAX_SEEK_DELTA_MS..MAX_SEEK_DELTA_MS) bad("deltaMs außerhalb des Bereichs")
            Pause, Resume, Stop, GetStatus, Forget, GetBookmarks -> Unit
        }
    }

    private fun requirePlay(play: Play) {
        requireUrl(play.url)
        requireHeaders(play.headers)
        play.mimeType?.let { if (!MIME.matches(it)) bad("mimeType ist kein gültiger Medientyp") }
        play.title?.let {
            if (it.length > MAX_TITLE_LENGTH || it.any(Char::isISOControl)) bad("title zu lang oder mit Steuerzeichen")
        }
        if (play.startMs !in 0..MAX_POSITION_MS) bad("startMs außerhalb des Bereichs")
    }

    /**
     * Nur http(s) mit Host; keine Adressen des Empfängers selbst: `localhost`, 127.0.0.0/8,
     * 0.0.0.0/8, `::1`, `::` und deren IPv4-gemappte Formen, auch mit Punkt am Ende. Ungewöhnliche
     * IPv4-Schreibweisen (`127.1`, `2130706433`, `0x7f.0.0.1`, führende Nullen) werden abgelehnt,
     * weil Netzwerkbibliotheken sie unterschiedlich auslegen. Adressen im Heimnetz sind erlaubt
     * (Proxy-Modus des Senders).
     */
    public fun requireUrl(url: String) {
        if (url.length > MAX_URL_LENGTH) bad("url zu lang")
        if (url.any { it.isISOControl() || it.isWhitespace() }) bad("url enthält Leer- oder Steuerzeichen")
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            bad("url ist ungültig")
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") bad("url muss mit http:// oder https:// beginnen")
        val host = normalizedHost(uri)
        if (host == "localhost" || host.endsWith(".localhost")) bad(SELF)
        if (host.startsWith("[")) {
            requirePublicIpv6(host)
            return
        }
        // Endet der Name auf eine Zahl, ist es eine IPv4-Adresse (wie im WHATWG-URL-Standard).
        if (NUMERIC_LABEL.matches(host.substringAfterLast('.'))) {
            if (!DOTTED_QUAD.matches(host)) bad("url hat eine ungewöhnliche IP-Schreibweise")
            if (isSelfV4(host.split('.').map(String::toInt).toIntArray())) bad(SELF)
        }
    }

    /**
     * Host in der Form, die Netzwerkbibliotheken tatsächlich ansprechen: per IDNA nach ASCII
     * (Umlaute → Punycode, Vollbreiten-Zeichen wie `１` oder `ｌ` → ASCII), klein, ohne Punkt am Ende.
     * Danach sind nur `a-z`, `0-9`, `-`, `_` und `.` erlaubt, also auch keine Prozentkodierung
     * (`%31` → `1`). IPv6-Literale bleiben in Klammern.
     */
    private fun normalizedHost(uri: URI): String {
        val raw = hostOf(uri)?.trimEnd('.')
        if (raw.isNullOrEmpty()) bad("url hat keinen Host")
        if (raw.startsWith("[")) return raw.lowercase()
        val ascii = try {
            IDN.toASCII(raw, 0).lowercase().trimEnd('.')
        } catch (_: IllegalArgumentException) {
            bad("url hat unzulässige Zeichen im Host")
        }
        if (ascii.isEmpty()) bad("url hat keinen Host")
        if (!ascii.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' || it == '.' }) {
            bad("url hat unzulässige Zeichen im Host")
        }
        // Ein xn--Label, das nicht zu echtem Unicode dekodiert, lesen Bibliotheken nach UTS 46
        // unterschiedlich (xn--localhost- → localhost); solche Labels sind nie echte Domains.
        if (ascii.split('.').any { it.startsWith("xn--") && !decodesToUnicode(it) }) {
            bad("url hat ein ungültiges xn--Label im Host")
        }
        return ascii
    }

    private fun decodesToUnicode(label: String): Boolean =
        runCatching { IDN.toUnicode(label, 0) }.getOrNull()?.let { decoded -> decoded.any { it.code > 0x7f } } == true

    /** Host aus der URL; `java.net.URI` liefert für Namen mit `_` oder Umlauten keinen, dann aus der Autorität. */
    private fun hostOf(uri: URI): String? {
        uri.host?.let { return it }
        val authority = uri.rawAuthority?.substringAfterLast('@') ?: return null
        return if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
    }

    private fun requirePublicIpv6(host: String) {
        val literal = host.removePrefix("[").removeSuffix("]").substringBefore('%')
        // Enthält ':' und ist damit ein Literal; InetAddress fragt dafür kein DNS.
        if (!literal.contains(':')) bad("url ist ungültig")
        val address = try {
            InetAddress.getByName(literal)
        } catch (_: UnknownHostException) {
            bad("url ist ungültig")
        }
        val bytes = address.address
        val self = when {
            address.isLoopbackAddress || address.isAnyLocalAddress -> true
            bytes.size == 4 -> isSelfV4(bytes.toUnsigned())
            // ::a.b.c.d (IPv4-kompatibel) und ::ffff:a.b.c.d (IPv4-gemappt)
            (0 until 10).all { bytes[it].toInt() == 0 } &&
                ((bytes[10].toInt() == 0 && bytes[11].toInt() == 0) || (bytes[10].toInt() == -1 && bytes[11].toInt() == -1)) ->
                isSelfV4(bytes.copyOfRange(12, 16).toUnsigned())
            else -> false
        }
        if (self) bad(SELF)
    }

    private fun ByteArray.toUnsigned(): IntArray = IntArray(size) { this[it].toInt() and 0xff }

    private fun isSelfV4(octets: IntArray): Boolean = octets[0] == 127 || octets[0] == 0

    private fun requireHeaders(headers: Map<String, String>) {
        val names = mutableSetOf<String>()
        var total = 0
        for ((name, value) in headers) {
            val lower = name.lowercase()
            if (lower !in ALLOWED_HEADERS) bad("Header $name ist nicht erlaubt")
            if (!names.add(lower)) bad("Header $name kommt doppelt vor")
            if (value.length > MAX_HEADER_VALUE) bad("Header $name zu lang")
            if (value.any { it.isISOControl() && it != '\t' }) bad("Header $name enthält Steuerzeichen")
            total += name.length + value.length
        }
        if (total > MAX_HEADERS_TOTAL) bad("Header zusammen zu lang")
    }

    private fun bad(message: String): Nothing = fail(ErrorCode.BAD_REQUEST, message)
}
