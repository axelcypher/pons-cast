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
        |<meta name="referrer" content="no-referrer">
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

    private fun notice(notice: Notice?): String =
        if (notice == null) "" else """<p class="${if (notice.isError) "notice error" else "notice"}" role="status">${esc(notice.text)}</p>"""

    fun login(token: String, notice: Notice?): String =
        page(
            "Pons Cast – Lesezeichen",
            """
            |<h1>Lesezeichen des Fernsehers</h1>
            |<p>Den Zugangscode zeigt Pons Cast auf dem Fernseher.</p>
            |${notice(notice)}
            |<form method="post" action="/login" class="card">
            |<input type="hidden" name="token" value="${esc(token)}">
            |<label for="code">Zugangscode</label>
            |<input id="code" name="code" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="32" required autofocus>
            |<button type="submit">Anmelden</button>
            |</form>
            """.trimMargin(),
        )

    fun list(rows: List<SharedBookmark>, limit: Int, csrf: String, notice: Notice?): String {
        val token = """<input type="hidden" name="csrf" value="${esc(csrf)}">"""
        val items = rows.mapIndexed { index, row ->
            val id = """<input type="hidden" name="id" value="${esc(row.id)}">"""
            val up = if (index > 0) {
                """<form method="post" action="/move">$token$id<input type="hidden" name="delta" value="-1"><button type="submit" title="Nach oben">▲</button></form>"""
            } else ""
            val down = if (index < rows.lastIndex) {
                """<form method="post" action="/move">$token$id<input type="hidden" name="delta" value="1"><button type="submit" title="Nach unten">▼</button></form>"""
            } else ""
            """
            |<li class="card">
            |<a href="${esc(row.url)}" rel="noreferrer noopener" target="_blank">${esc(row.title)}</a>
            |<span class="url">${esc(row.url)}</span>
            |<div class="actions">
            |<form method="post" action="/rename" class="rename">$token$id<input name="title" value="${esc(row.title)}" maxlength="${Bookmarks.MAX_TITLE_LENGTH}" required aria-label="Neuer Titel"><button type="submit">Umbenennen</button></form>
            |$up$down
            |<form method="post" action="/remove">$token$id<button type="submit" class="danger">Löschen</button></form>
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
            |<p>Tablet und Handy zeigen diese Liste auf ihrer Startseite. ${rows.size} von $limit.</p>
            |${notice(notice)}
            |<form method="post" action="/add" class="card add">
            |$token
            |<label for="title">Titel (leer: Name der Seite aus der Adresse)</label>
            |<input id="title" name="title" maxlength="${Bookmarks.MAX_TITLE_LENGTH}"${if (full) " disabled" else ""}>
            |<label for="url">Adresse</label>
            |<input id="url" name="url" type="url" maxlength="${Bookmarks.MAX_URL_LENGTH}" placeholder="https://" required${if (full) " disabled" else ""}>
            |<button type="submit"${if (full) " disabled" else ""}>Hinzufügen</button>
            |</form>
            |<ol class="list">
            |${items.joinToString("\n")}
            |</ol>
            """.trimMargin(),
        )
    }

    fun message(title: String, text: String, back: String): String =
        page(title, """<h1>${esc(title)}</h1><p>${esc(text)}</p><p><a href="${esc(back)}">Zurück</a></p>""")

    /** Dunkel mit Akzent #7c5cff wie die Apps (docs/design.md), gut lesbar am Handy und am PC. */
    const val CSS: String = """
:root { color-scheme: dark; }
body { margin: 0; background: #121216; color: #ececf1; font: 18px/1.5 system-ui, sans-serif; }
main { max-width: 860px; margin: 0 auto; padding: 24px 16px 48px; }
h1 { font-size: 28px; margin: 0 0 8px; }
header { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
a { color: #b9a8ff; }
.card { background: #1d1d24; border: 1px solid #2c2c36; border-radius: 12px; padding: 16px; margin: 12px 0; }
.add, form.card { display: grid; gap: 8px; }
label { font-weight: 600; }
input { font: inherit; color: inherit; background: #121216; border: 1px solid #3a3a46; border-radius: 8px; padding: 10px 12px; }
input:focus, button:focus { outline: 3px solid #7c5cff; outline-offset: 1px; }
button { font: inherit; color: #fff; background: #7c5cff; border: 0; border-radius: 8px; padding: 10px 16px; cursor: pointer; }
button:disabled { opacity: 0.5; cursor: default; }
button.danger { background: #8a2d3b; }
.list { list-style: none; padding: 0; }
.list a { font-size: 20px; font-weight: 600; word-break: break-word; }
.url { display: block; color: #9a9aa8; font-size: 14px; word-break: break-all; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.actions form { display: flex; gap: 8px; }
.rename input { min-width: 0; width: 16em; max-width: 60vw; }
.notice { background: #233024; border: 1px solid #2f5a34; border-radius: 8px; padding: 10px 12px; }
.notice.error { background: #3a2026; border-color: #7a2f3b; }
"""
}
