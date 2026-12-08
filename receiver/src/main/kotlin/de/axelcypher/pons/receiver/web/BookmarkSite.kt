package de.axelcypher.pons.receiver.web

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.receiver.server.RawHandler
import de.axelcypher.pons.receiver.server.RawRequest
import de.axelcypher.pons.receiver.server.RawResponse
import java.net.InetAddress
import java.security.SecureRandom

/**
 * Die Lesezeichen-Seite des Fernsehers (docs/receiver.md, „Lesezeichen-Seite“): reines HTML mit
 * Formularen, ohne Skripte. Absicherung:
 * - nur Clients aus [clientAllowed] (Heimnetz, VPN, Loopback) und nur über eine IP-Adresse als
 *   `Host` ([HostPolicy], gegen DNS-Rebinding), sonst 403,
 * - Anmeldung mit dem Zugangscode ([code]), Bremse gegen Durchprobieren ([LoginThrottle]); Prüfen,
 *   Zählen und Anlegen der Sitzung laufen unter einer Sperre, auch gegen [changeCode],
 * - Sitzung als Cookie (`HttpOnly`, `SameSite=Strict`), CSRF-Token in jedem Formular, POST nur
 *   ohne fremde `Origin` bzw. `Sec-Fetch-Site`,
 * - alle Ausgaben escaped, CSP ohne Skripte, keine Einbettung in fremde Seiten.
 */
class BookmarkSite(
    private val book: BookmarkBook,
    private val code: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val clientAllowed: (InetAddress?) -> Boolean = ClientPolicy::isAllowed,
) : RawHandler {
    private val sessions = Sessions(clock, random)
    private val throttle = LoginThrottle(clock)
    private val loginLock = Any()

    /**
     * Neuer Zugangscode: [change] setzt ihn, danach sind alle abgemeldet. Eine Anmeldung, die gerade
     * noch den alten Code geprüft hat, kann so keine Sitzung mehr dahinter anlegen.
     */
    fun changeCode(change: () -> Unit) {
        synchronized(loginLock) {
            change()
            sessions.endAll()
        }
    }

    override fun handle(request: RawRequest): RawResponse {
        if (!clientAllowed(request.remote)) return text(403, "Nur im Heimnetz erreichbar.")
        if (!HostPolicy.isAllowed(request.header("host"))) {
            return text(403, "Bitte die Adresse benutzen, die der Fernseher anzeigt (mit Zahlen).")
        }
        val cookies = Forms.cookies(request.header("cookie"))
        val session = sessions.find(cookies[SESSION_COOKIE])
        return when (request.method) {
            "GET" -> when (request.path) {
                "/" -> if (session != null) listPage(session) else loginPage(request, null, 200)
                "/style.css" -> RawResponse(200, Pages.CSS.toByteArray(Charsets.UTF_8), "text/css; charset=utf-8", SECURITY_HEADERS)
                else -> html(404, Pages.message("Nicht gefunden", "Diese Seite gibt es nicht.", "/"))
            }
            "POST" -> post(request, cookies, session)
            else -> html(405, Pages.message("Nicht erlaubt", "Diese Anfrage kennt die Seite nicht.", "/"))
        }
    }

    override fun error(code: ErrorCode, message: String): RawResponse = text(code.httpStatus, message)

    private fun post(request: RawRequest, cookies: Map<String, String>, session: Session?): RawResponse {
        if (!sameOrigin(request)) return html(403, Pages.message("Abgelehnt", "Anfrage von einer fremden Seite.", "/"))
        val type = request.header("content-type")?.substringBefore(';')?.trim()?.lowercase()
        if (type != FORM_TYPE) return html(400, Pages.message("Ungültige Anfrage", "Bitte das Formular benutzen.", "/"))
        val form = try {
            Forms.parse(request.body)
        } catch (_: IllegalArgumentException) {
            return html(400, Pages.message("Ungültige Anfrage", "Das Formular war nicht lesbar.", "/"))
        }
        if (request.path == "/login") return login(request, cookies, form)
        if (session == null || !Sessions.sameToken(session.csrf, form["csrf"])) {
            // Abgelaufen oder ohne gültiges Token: neu anmelden, nichts ändern.
            return redirect("/")
        }
        when (request.path) {
            "/logout" -> {
                sessions.end(session.id)
                return redirect("/", listOf("Set-Cookie" to expired(SESSION_COOKIE)))
            }
            "/add" -> change(session, "Hinzugefügt.") { book.add(form["title"].orEmpty().trim(), form["url"].orEmpty().trim()) }
            "/rename" -> change(session, "Umbenannt.") { book.rename(form["id"].orEmpty(), form["title"].orEmpty().trim()) }
            "/remove" -> change(session, "Gelöscht.") { book.remove(form["id"].orEmpty()) }
            "/move" -> {
                val delta = form["delta"]?.toIntOrNull()?.takeIf { it == -1 || it == 1 }
                if (delta == null) session.notice = Notice("Ungültige Richtung.", true)
                else change(session, null) { book.move(form["id"].orEmpty(), delta) }
            }
            else -> return html(404, Pages.message("Nicht gefunden", "Diese Seite gibt es nicht.", "/"))
        }
        return redirect("/")
    }

    private inline fun change(session: Session, done: String?, block: () -> Unit) {
        session.notice = try {
            block()
            done?.let { Notice(it, false) }
        } catch (e: ProtocolException) {
            Notice(e.message ?: "Das ging nicht.", true)
        }
    }

    private fun login(request: RawRequest, cookies: Map<String, String>, form: Map<String, String>): RawResponse {
        if (!Sessions.sameToken(cookies[LOGIN_COOKIE], form["token"])) {
            return loginPage(request, Notice("Die Seite war zu lange offen. Bitte noch einmal eingeben.", true), 400)
        }
        val client = request.remote?.hostAddress ?: "?"
        val session = synchronized(loginLock) {
            throttle.lockedUntil(client)?.let { return loginPage(request, lockedNotice(it), 429) }
            if (!AccessCodes.matches(code(), form["code"].orEmpty())) {
                throttle.failure(client)
                val locked = throttle.lockedUntil(client)
                return loginPage(request, locked?.let(::lockedNotice) ?: Notice("Der Code stimmt nicht.", true), if (locked != null) 429 else 401)
            }
            throttle.success(client)
            sessions.create()
        }
        return redirect(
            "/",
            listOf(
                "Set-Cookie" to "$SESSION_COOKIE=${session.id}; Path=/; HttpOnly; SameSite=Strict",
                "Set-Cookie" to expired(LOGIN_COOKIE),
            ),
        )
    }

    private fun lockedNotice(untilMs: Long): Notice {
        val minutes = ((untilMs - clock() + 59_999L) / 60_000L).coerceAtLeast(1)
        return Notice("Zu viele Fehlversuche. Bitte in $minutes Minuten noch einmal versuchen.", true)
    }

    private fun loginPage(request: RawRequest, notice: Notice?, status: Int): RawResponse {
        val client = request.remote?.hostAddress ?: "?"
        val shown = notice ?: throttle.lockedUntil(client)?.let(::lockedNotice)
        // Vorhandenes Token weiterverwenden, damit ein zweiter Tab das offene Formular nicht ungültig macht.
        val token = Forms.cookies(request.header("cookie"))[LOGIN_COOKIE]?.takeIf(Sessions::isToken) ?: Sessions.token(random)
        return html(
            status,
            Pages.login(token, shown),
            listOf("Set-Cookie" to "$LOGIN_COOKIE=$token; Path=/; Max-Age=$LOGIN_COOKIE_SECONDS; HttpOnly; SameSite=Strict"),
        )
    }

    private fun listPage(session: Session): RawResponse {
        return html(200, Pages.list(book.list(), book.limit, session.csrf, session.takeNotice()))
    }

    /**
     * Fremde Seiten dürfen nichts abschicken: Ein `Origin` muss zum `Host` passen, `Sec-Fetch-Site`
     * darf nicht `cross-site`/`same-site` sein. `Origin: null` (schicken Browser bei strenger
     * Referrer-Regel) gilt nur zusammen mit `Sec-Fetch-Site: same-origin`, das keine Seite fälschen
     * kann. Fehlen beide (alte Browser), schützen Cookie und Token.
     */
    private fun sameOrigin(request: RawRequest): Boolean {
        val site = request.header("sec-fetch-site")
        if (site != null && site != "same-origin" && site != "none") return false
        val origin = request.header("origin") ?: return true
        if (origin == "null") return site == "same-origin"
        val host = request.header("host") ?: return false
        return origin == "http://$host"
    }

    private fun redirect(location: String, extra: List<Pair<String, String>> = emptyList()): RawResponse =
        RawResponse(303, ByteArray(0), "text/plain; charset=utf-8", listOf("Location" to location) + extra + SECURITY_HEADERS)

    private fun html(status: Int, body: String, extra: List<Pair<String, String>> = emptyList()): RawResponse =
        RawResponse(status, body.toByteArray(Charsets.UTF_8), "text/html; charset=utf-8", extra + SECURITY_HEADERS)

    private fun text(status: Int, body: String): RawResponse =
        RawResponse(status, body.toByteArray(Charsets.UTF_8), "text/plain; charset=utf-8", SECURITY_HEADERS)

    private fun expired(name: String) = "$name=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict"

    companion object {
        const val SESSION_COOKIE = "pc_session"
        const val LOGIN_COOKIE = "pc_login"
        private const val LOGIN_COOKIE_SECONDS = 1800
        private const val FORM_TYPE = "application/x-www-form-urlencoded"

        val SECURITY_HEADERS: List<Pair<String, String>> = listOf(
            "Content-Security-Policy" to
                "default-src 'none'; style-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
            "X-Content-Type-Options" to "nosniff",
            "X-Frame-Options" to "DENY",
            // Nicht `no-referrer`: dann schicken Browser bei Formularen `Origin: null`.
            "Referrer-Policy" to "same-origin",
        )
    }
}
