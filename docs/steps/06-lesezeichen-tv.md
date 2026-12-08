# 06 – Lesezeichen auf dem Fernseher: Speicher, Befehl und Webseite

Status: bestanden (9.0, Versuch 1)
Abhängig von: 02, 05 (Datentypen, Listenoperationen und Befehl `bookmarks` in `protocol`)
Komplexität: komplex

## Ziel

Der Fernseher hält eine gemeinsame Lesezeichen-Liste. Tablet und Handy holen sie mit dem Befehl
`bookmarks`. Gepflegt wird sie über eine Webseite auf dem Fernseher, die im Heimnetz und über das
VPN erreichbar ist (Entscheidung des Auftraggebers vom 08.12.2026). Schreibbefehle über das
Protokoll gibt es nicht.

## Kontext (nur diese Dateien lesen)

- docs/receiver.md (Steuerserver, Speicher, Oberfläche)
- docs/protocol.md, Abschnitt Lesezeichen (aus 05)
- receiver/src/main/kotlin/de/axelcypher/pons/receiver/server/HttpServer.kt
- receiver/src/main/kotlin/de/axelcypher/pons/receiver/ReceiverRuntime.kt
- receiver/src/main/kotlin/de/axelcypher/pons/receiver/playback/PlaybackCommandHandler.kt

## Umfang

- `HttpServer` allgemein: Anfrage mit Kopfzeilen, Query und Client-Adresse (`RawRequest`), Antwort
  mit Inhaltstyp und Kopfzeilen (`RawResponse`). Das Protokoll läuft unverändert darüber.
- Speicher `FileBookmarkBook` (`noBackupFilesDir/bookmarks.json`, atomar, `revision` zählt hoch);
  Regeln, Grenzen und Änderungen aus `Bookmarks` in `protocol` (60 Einträge, URL ≤ 2048 Zeichen,
  Titel ≤ 100, 40 KiB, doppelte URL abgelehnt; anfangs war „gleiche URL ersetzt den Titel“
  geplant, Schritt 05 hat sich für Ablehnen entschieden).
- Befehl `bookmarks` im Handler, ohne Main-Thread.
- Webseite `BookmarkSite` auf eigenem Port 47611 (sonst ein freier), reines HTML mit Formularen:
  Anmelden, Liste ansehen, hinzufügen, umbenennen, verschieben, löschen, abmelden.
- Absicherung:
  - nur Clients aus privaten Bereichen, IPv6 ULA, Link-Local und Loopback,
  - eigener Zugangscode mit 10 Zeichen (nicht die Kopplungs-PIN), am TV angezeigt und neu erzeugbar,
  - Sperre nach 5 Fehlversuchen je Adresse für 15 Minuten, Gesamtbremse nach 20 Fehlversuchen,
  - Sitzung als Cookie (`HttpOnly`, `SameSite=Strict`), 30 Minuten Leerlauf, höchstens 8 Stunden,
  - CSRF-Token in jedem Formular, POST nur ohne fremde `Origin` bzw. `Sec-Fetch-Site`,
  - alle Ausgaben escaped, CSP ohne Skripte, keine Einbettung.
- Startbildschirm am TV: Adresse(n) der Seite, Zugangscode, Knopf „Neuer Code“ (meldet alle ab).
- Nicht dabei: Schreibbefehle über das Protokoll, HTTPS (im Heimnetz hingenommen, über das VPN
  verschlüsselt), Anzeige im Sender (Schritt 05).

## Akzeptanzkriterien

- Tests für Anmeldung, Sperre, Sitzungsablauf, CSRF und Herkunft, Escaping, Client-Bereiche,
  Speicher (Grenzen, Neustart, kaputte Datei) und einen Durchlauf über echten Socket
- `bookmarks` liefert die Liste mit `revision`; Test über `SenderClient` und echten Socket
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün, keine Warnungen
- docs/receiver.md, docs/architecture.md und docs/install.md aktualisiert
- Code-Review mit Note im PR; unabhängiger Review ≥ 8.5
