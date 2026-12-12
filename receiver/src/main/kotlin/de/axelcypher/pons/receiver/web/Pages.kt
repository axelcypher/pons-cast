package de.axelcypher.pons.receiver.web

import de.axelcypher.pons.protocol.Bookmarks
import de.axelcypher.pons.protocol.SharedBookmark

/** HTML der Lesezeichen-Seite. Jeder eingesetzte Text läuft durch [esc]; keine Skripte, kein Inline-Stil. */
internal object Pages {
    /** Escaped für Text und Attributwerte in doppelten oder einfachen Anführungszeichen. */
    fun esc(text: String): String =
        buildString(text.length + 16) {
            for (c in text) {
                when (c) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(c)
                }
            }
        }

    private fun page(title: String, body: String): String =
        """
        |<!DOCTYPE html>
        |<html lang="de">
        |<head>
        |<meta charset="utf-8">
        |<meta name="viewport" content="width=device-width, initial-scale=1">
        |<meta name="referrer" content="same-origin">
        |<title>${esc(title)}</title>
        |<link rel="stylesheet" href="/style.css">
        |</head>
        |<body>
        |<main>
        |$body
        |</main>
        |</body>
        |</html>
        |
        """.trimMargin()

    /** Liniensymbole (Lucide-Stil) als Inline-SVG: kein Nachladen, passt zur CSP `default-src 'none'`. */
    private fun icon(vararg paths: String): String =
        """<svg class="ico" viewBox="0 0 24 24" aria-hidden="true" focusable="false">${paths.joinToString("") { """<path d="$it"/>""" }}</svg>"""

    private const val CIRCLE = "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z"
    private val ICON_OK = icon(CIRCLE, "M8 12l3 3 5-6")
    private val ICON_ERROR = icon(CIRCLE, "M9 9l6 6M15 9l-6 6")
    private val ICON_UP = icon("M6 15l6-6 6 6")
    private val ICON_DOWN = icon("M6 9l6 6 6-6")
    private val ICON_PLUS = icon("M12 5v14M5 12h14")
    private val ICON_TRASH = icon("M4 7h16M10 11v6M14 11v6M6 7l1 13a1 1 0 0 0 1 1h8a1 1 0 0 0 1-1l1-13M9 7V4h6v3")

    private fun notice(notice: Notice?): String =
        if (notice == null) {
            ""
        } else {
            val (cls, icon) = if (notice.isError) "notice error" to ICON_ERROR else "notice" to ICON_OK
            """<p class="$cls" role="status">$icon<span>${esc(notice.text)}</span></p>"""
        }

    fun login(token: String, notice: Notice?): String =
        page(
            "Pons Cast – Lesezeichen",
            """
            |<h1>Lesezeichen des Fernsehers</h1>
            |<p class="muted">Den Zugangscode zeigt Pons Cast auf dem Fernseher.</p>
            |${notice(notice)}
            |<form method="post" action="/login" class="card">
            |<input type="hidden" name="token" value="${esc(token)}">
            |<label for="code">Zugangscode</label>
            |<input id="code" name="code" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="32" required autofocus>
            |<button type="submit" class="primary">Anmelden</button>
            |</form>
            """.trimMargin(),
        )

    fun list(rows: List<SharedBookmark>, limit: Int, csrf: String, notice: Notice?): String {
        val token = """<input type="hidden" name="csrf" value="${esc(csrf)}">"""
        val items = rows.mapIndexed { index, row ->
            val id = """<input type="hidden" name="id" value="${esc(row.id)}">"""
            val up = if (index > 0) {
                """<form method="post" action="/move">$token$id<input type="hidden" name="delta" value="-1"><button type="submit" class="icon" title="Nach oben" aria-label="Nach oben">$ICON_UP</button></form>"""
            } else ""
            val down = if (index < rows.lastIndex) {
                """<form method="post" action="/move">$token$id<input type="hidden" name="delta" value="1"><button type="submit" class="icon" title="Nach unten" aria-label="Nach unten">$ICON_DOWN</button></form>"""
            } else ""
            """
            |<li class="card">
            |<a href="${esc(row.url)}" rel="noreferrer noopener" target="_blank">${esc(row.title)}</a>
            |<span class="url">${esc(row.url)}</span>
            |<div class="actions">
            |<form method="post" action="/rename" class="rename">$token$id<input name="title" value="${esc(row.title)}" maxlength="${Bookmarks.MAX_TITLE_LENGTH}" required aria-label="Neuer Titel"><button type="submit">Umbenennen</button></form>
            |$up$down
            |<form method="post" action="/remove">$token$id<button type="submit" class="danger">${ICON_TRASH}Löschen</button></form>
            |</div>
            |</li>
            """.trimMargin()
        }
        val full = rows.size >= limit
        return page(
            "Pons Cast – Lesezeichen",
            """
            |<header>
            |<h1>Lesezeichen des Fernsehers</h1>
            |<form method="post" action="/logout">$token<button type="submit">Abmelden</button></form>
            |</header>
            |<p class="muted">Tablet und Handy zeigen diese Liste auf ihrer Startseite. ${rows.size} von $limit.</p>
            |${notice(notice)}
            |<form method="post" action="/add" class="card add">
            |$token
            |<label for="title">Titel (leer: Name der Seite aus der Adresse)</label>
            |<input id="title" name="title" maxlength="${Bookmarks.MAX_TITLE_LENGTH}"${if (full) " disabled" else ""}>
            |<label for="url">Adresse</label>
            |<input id="url" name="url" type="url" maxlength="${Bookmarks.MAX_URL_LENGTH}" placeholder="https://" required${if (full) " disabled" else ""}>
            |<button type="submit" class="primary"${if (full) " disabled" else ""}>${ICON_PLUS}Hinzufügen</button>
            |</form>
            |<ol class="list">
            |${items.joinToString("\n")}
            |</ol>
            """.trimMargin(),
        )
    }

    fun message(title: String, text: String, back: String): String =
        page(title, """<h1>${esc(title)}</h1><p>${esc(text)}</p><p><a href="${esc(back)}">Zurück</a></p>""")

    /**
     * „Latinum Glas“ (docs/design.md) in den Größen des Senders: Hintergrund #161616, Schrift 15,
     * Felder und Knöpfe 40 hoch mit Ecken 12, primärer Knopf weiß, Karten Ecken 16, Banner in den
     * gedämpften Statusfarben. Keine externen Schriften (CSP).
     */
    const val CSS: String = """
:root { color-scheme: dark; }
* { box-sizing: border-box; }
body { margin: 0; background: #161616; color: #f2f2f2; font: 15px/1.5 Roboto, "Segoe UI", system-ui, sans-serif; }
main { max-width: 860px; margin: 0 auto; padding: 24px 16px 48px; }
h1 { font-size: 20px; line-height: 1.3; font-weight: 600; margin: 0 0 8px; }
p { margin: 8px 0; }
.muted { color: #a6a6a6; }
header { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
a { color: #f2f2f2; text-decoration: underline; text-decoration-color: rgba(255, 255, 255, 0.35); text-underline-offset: 3px; }
.ico { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; flex: none; }
.card { background: rgba(255, 255, 255, 0.04); border: 1px solid rgba(255, 255, 255, 0.08); border-radius: 16px; padding: 16px; margin: 12px 0; }
form.card { display: grid; gap: 8px; }
label { font-size: 12px; font-weight: 600; color: #a6a6a6; }
input { font: inherit; color: #f2f2f2; background: rgba(255, 255, 255, 0.08); border: 1px solid rgba(255, 255, 255, 0.14); border-radius: 12px; padding: 0 14px; min-height: 40px; }
input::placeholder { color: #8b8b8b; }
button { font: inherit; font-size: 14px; font-weight: 500; color: #f2f2f2; background: rgba(255, 255, 255, 0.08); border: 1px solid rgba(255, 255, 255, 0.14); border-radius: 12px; padding: 0 16px; min-height: 40px; display: inline-flex; align-items: center; justify-content: center; gap: 6px; cursor: pointer; }
button.primary { background: #f2f2f2; color: #161616; border-color: #f2f2f2; font-weight: 600; }
button.danger { color: #e07a7a; background: none; border-color: rgba(224, 122, 122, 0.4); }
button.icon { width: 40px; padding: 0; }
button.icon .ico { width: 20px; height: 20px; }
button:disabled, input:disabled { opacity: 0.45; cursor: default; }
input:focus-visible, button:focus-visible, a:focus-visible { outline: 2px solid #f2f2f2; outline-offset: 1px; }
.list { list-style: none; padding: 0; margin: 0; }
.list a { font-size: 15px; font-weight: 600; text-decoration: none; word-break: break-word; }
.url { display: block; color: #a6a6a6; font-size: 14px; word-break: break-all; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.actions form { display: flex; gap: 8px; }
.actions form.rename { flex: 1; min-width: 0; }
.rename input { flex: 1; min-width: 140px; }
.notice { display: flex; gap: 10px; align-items: center; background: rgba(127, 191, 143, 0.12); border: 1px solid rgba(127, 191, 143, 0.30); border-radius: 12px; padding: 10px 14px; font-size: 13px; }
.notice .ico { width: 20px; height: 20px; color: #7fbf8f; }
.notice.error { background: rgba(224, 122, 122, 0.12); border-color: rgba(224, 122, 122, 0.30); }
.notice.error .ico { color: #e07a7a; }
"""
}
