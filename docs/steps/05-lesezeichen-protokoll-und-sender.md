# 05 – Gemeinsame Lesezeichen: Protokoll und Sender

Status: bestanden
Abhängig von: 03
Komplexität: einfach

## Ziel
Der Fernseher hält eine gemeinsame Lesezeichen-Liste, die alle gekoppelten Sender automatisch auf
ihrer Startseite zeigen. Dieser Schritt liefert die Typen im Protokoll und die Anzeige im Sender;
Speicherung, Befehl und Pflege-Webseite am Fernseher sind Schritt 06.

## Kontext (nur diese Dateien lesen)
- docs/protocol.md (Abschnitt Befehle, Lesezeichen)
- docs/sender.md (Abschnitt Browser)
- protocol/src/main/kotlin/de/axelcypher/pons/protocol/Commands.kt, Validation.kt
- sender/src/main/kotlin/de/axelcypher/pons/sender/cast/CastController.kt
- sender/src/main/kotlin/de/axelcypher/pons/sender/ui/HomeScreen.kt, ui/SenderUi.kt, SenderApp.kt

## Umfang
- **Teil 1, eigener PR vorab (für Schritt 06):** `protocol/…/Bookmarks.kt` mit `SharedBookmark`,
  Befehl `GetBookmarks` (`"bookmarks"`) und Antwort `Bookmarks(revision, items)`; reine
  Änderungsfunktionen `add`, `rename`, `remove`, `move`, dazu `requireValid`, `cleanTitle`,
  `usableItems`, `EMPTY`. Grenzen: 60 Einträge, Adresse 2048 Zeichen, Titel 100 Zeichen, 40 KiB
  JSON. Im Empfänger antwortet `GetBookmarks` vorerst `UNSUPPORTED` (Schritt 06 ersetzt das).
- **Teil 2:** Der Sender holt die Liste leise (ohne Fehlermeldung in der Fernbedienung) beim
  Öffnen der Startseite, beim Zurückkehren in die App und nach Wechsel des Fernsehers, merkt sie
  sich je Fernseher und zeigt sie auf der Startseite als eigene Kachelgruppe „Vom Fernseher“ über
  den eigenen Lesezeichen. Ist der Fernseher nicht erreichbar, bleibt die gemerkte Liste; antwortet
  er `UNSUPPORTED`, gibt es nur die eigenen.
- Nicht dazu: Schreibbefehle im Protokoll (bewusst keine, Entscheidung 08.12.), Bearbeiten der
  gemeinsamen Liste am Tablet.

## Akzeptanzkriterien
- Tests für alle Änderungsfunktionen, Grenzen, Prüfung beschädigter Listen und das Format auf der
  Leitung; die größte erlaubte Liste passt verschlüsselt durch `SenderClient`.
- Sender: Tests für Abruf, Zwischenspeicher, `UNSUPPORTED` und Netzfehler gegen eine echte
  `ReceiverEngine`.
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün
- Code-Doku in `docs/protocol.md` und `docs/sender.md` aktualisiert
- Code-Review je PR; unabhängiger Review für den ganzen Schritt mit Teil 2 (ab 8.5)
