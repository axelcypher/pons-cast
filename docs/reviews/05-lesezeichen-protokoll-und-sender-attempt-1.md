# Review 05-lesezeichen-protokoll-und-sender, Versuch 1

## 1. Gegenstand und Vorgehen

- **Schritt:** `05-lesezeichen-protokoll-und-sender`. Geprüft wurde der ganze Schritt als `git diff 7967997 c59ca8d`: Teil 1, das Protokoll (`53908fa`, auf dev als `3efdeae`, PR #6), und Teil 2, der Sender (`51a0621` und Merge `c59ca8d`, PR #8).
- **Reviewer:** Claude, high, in einem eigenen Git-Worktree auf `c59ca8d`.
- **Gelesen:** `CLAUDE.md`, `docs/reviews/README.md`, die Schritt-Datei, der ganze Diff, `docs/protocol.md` (Abschnitte Befehle, Lesezeichen und Prüfungen) und `docs/sender.md` (Abschnitt Browser). Weil der Diff allein nicht reichte, kamen ganz oder in Teilen dazu: `CastController.kt`, `SenderClient.kt`, `ReplayGuard.kt` und `ReceiverEngine.kt` (Fehlerpfade), `Validation.requireUrl`, `ReceiverDiscovery.locate/start`, `MainActivity` (Lebenszyklus), `HttpTransport` (Zeitlimits) und die Testumgebung `Tv` in `ControllerTest`.
- **Gebaut und getestet:** `./gradlew --max-workers=4 -q lint testDebugUnitTest :protocol:test :dist:assembleDebug` ist grün (Exit 0), beide Debug-APKs wurden gebaut. `BookmarksTest` hat 14 von 14 Tests bestanden, `SharedBookmarksTest` 5 von 5, `ControllerTest` 14 von 14 (davon 2 neue Lesezeichen-Tests).
- **Review-Tests:** 4 eigene Tests unter `review-tests/05-lesezeichen-protokoll-und-sender/`. Sie wurden vorübergehend nach `sender/src/test` kopiert, liefen dort 4 von 4 grün und sind danach wieder entfernt worden. Ein Test belegt Befund R1-N1 im heutigen Verhalten.

## 2. Kriterien und Note

| Kriterium | Gewicht | Note | Begründung |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 9.0 | Die Listenfunktionen sind rein, ihre Grenzen greifen und die Größengrenze ist am JSON gemessen. Die Abfrage läuft ohne die Sperre der Befehle; ein Review-Test belegt, dass sie nicht auf einen hängenden Befehl wartet. Ein älterer Empfänger antwortet über die `SerializationException` in der Engine mit `UNSUPPORTED`. Der Zustand liegt im Main-Dispatcher, es gibt also keine Wettläufe zwischen Threads. Zwei kleine Lebenszyklus-Lücken: R1-N1 und R1-N2. |
| Feature-Vollständigkeit | 20 % | 9.5 | Alle Punkte des Umfangs sind geliefert: Typen, Befehl, Antwort, `add`, `rename`, `remove`, `move`, `requireValid`, `cleanTitle`, `usableItems`, `EMPTY`, die Grenzen 60 / 2048 / 100 / 40 KiB und `UNSUPPORTED` im Empfänger. Der Sender holt die Liste leise beim Öffnen, beim Zurückkehren und beim Wechsel, merkt sie sich je Fernseher und zeigt die Gruppe „Vom Fernseher“ über den eigenen Lesezeichen. `UNSUPPORTED` leert die gemerkte Liste, ein Netzfehler lässt sie stehen. |
| Sicherheit | 15 % | 9.5 | Die Liste kommt nur über den authentifizierten, verschlüsselten Kanal. Jeder Eintrag wird geprüft (`requireUrl`, keine Zugangsdaten mit `user@`, keine Steuer- oder Formatzeichen wie U+202E im Titel, gültige Kennung). Fehler im Klartext gelten als „nicht erreichbar“. Der Zwischenspeicher verträgt Unsinn. Es gibt keine Schreibbefehle, wie entschieden. |
| Testqualität & Abdeckung | 15 % | 8.5 | Die Protokolltests sind gründlich: Format auf der Leitung, alle Änderungsfunktionen, Ränder, Ersatzpaare, beschädigte Listen und die größte Liste verschlüsselt durch `SenderClient`. Die Sender-Tests laufen gegen eine echte `ReceiverEngine`. Lücken: R1-N3. |
| Codequalität & Architektur | 10 % | 9.0 | Die Logik liegt in testbaren Klassen (`SharedBookmarksController`, `SharedBookmarksState`, `homeHint`), Compose ist nur Klebstoff. Es gibt einen eigenen Ergebnistyp `BookmarkFetch` statt eines Missbrauchs von `RemoteState`. Kleinigkeiten: R1-N4 und R1-N5. |
| Dokumentation | 10 % | 9.5 | `docs/protocol.md` beschreibt Befehl, Format, Grenzen, Änderungsfunktionen, `usableItems` und `UNSUPPORTED` für unbekannte Befehle. `docs/sender.md` beschreibt Abruf, Abstände zwischen Abfragen, Zwischenspeicher, Löschen und Doppelte. Beides stimmt mit dem Code überein. |

**Gewichtete Rechnung:**
0.30 · 9.0 + 0.20 · 9.5 + 0.15 · 9.5 + 0.15 · 8.5 + 0.10 · 9.0 + 0.10 · 9.5
= 2.70 + 1.90 + 1.425 + 1.275 + 0.90 + 0.95
= **9.15**

**Ergebnis: bestanden (Schwelle 8.5).**

## 3. Status früherer Befunde

Keine (Versuch 1).

## 4. Neue Befunde

**R1-N1 (Niedrig): Entfernen eines Fernsehers bricht eine laufende Abfrage nicht ab**
- Ort: `sender/src/main/kotlin/de/axelcypher/pons/sender/cast/SharedBookmarks.kt:97` (`forget`), zusammen mit `:85–93` (`refresh`) und `SenderUi.kt:249`.
- `forget(receiverId)` löscht die gemerkte Liste, bricht aber einen laufenden `job` für denselben Fernseher nicht ab.
- Kommt dessen `Loaded` danach an, schreibt `store()` die Liste des entfernten Fernsehers wieder in die SharedPreferences.
- War es der einzige Fernseher, ruft die Oberfläche danach `refresh(null)` auf. Das kehrt sofort zurück, ohne `job?.cancel()`.
- Das widerspricht `docs/sender.md` („beim Entfernen eines Fernsehers wird seine Liste gelöscht“). Folgen: ein verwaister Eintrag im Speicher, und nach erneutem Koppeln desselben Fernsehers kurz eine alte Liste.
- Beleg: Review-Test „Befund – nach dem Entfernen schreibt eine laufende Abfrage die Liste zurück“.
- Abhilfe: In `forget` den Job abbrechen, wenn `jobReceiverId == receiverId`, oder in `apply` verwerfen, was zu einem inzwischen vergessenen Fernseher gehört.

**R1-N2 (Niedrig): Abfrage läuft nach dem Verlassen der App weiter und kann die Fernsehersuche wieder starten**
- Ort: `sender/src/main/kotlin/de/axelcypher/pons/sender/ui/SenderUi.kt:202–205` (`onPauseOrDispose { }`), dazu `CastController.kt:201`.
- Die sekündliche Statusabfrage bricht beim Pausieren ab (`SenderUi.kt:281`, `job.cancel()`). Die neue Lesezeichen-Abfrage läuft dagegen weiter, und `SharedBookmarksController` bietet auch keinen Abbruch an.
- Ablauf: Ist der Fernseher aus und die Sitzung kennt noch seine Adresse, scheitert die Verbindung erst nach bis zu 5 s (`CONNECT_TIMEOUT_MS`). Dann folgt `locate(fresh = true)`, und das ruft `ReceiverDiscovery.start()` auf.
- Hat die Nutzerin die App in diesem Fenster verlassen, war `onStop` mit `discovery.stop()` schon dran. Die NSD-Suche läuft dann im Hintergrund weiter, bis die App das nächste Mal startet und wieder stoppt. Das kostet Akku und erzeugt Multicast.
- Dasselbe Muster gibt es schon bei Befehlen. Dort löst aber die Nutzerin aus; hier passiert es automatisch bei jedem Zurückkehren.
- Abhilfe: In `onPauseOrDispose` den zurückgegebenen Job abbrechen. Oder `locate` startet die Suche nicht neu, solange die App gestoppt ist.

**R1-N3 (Niedrig): Testlücken im Sender**
- Ort: `sender/src/test/kotlin/de/axelcypher/pons/sender/SharedBookmarksTest.kt` und `ControllerTest.kt:391–423`.
- Bisher nicht abgedeckt:
  - dass `fetchBookmarks` nicht auf die Sperre eines laufenden Befehls wartet. Das ist die zentrale Designzusage in `docs/sender.md`.
  - die Antwort eines Fernsehers, der das Tablet vergessen hat (`ProtocolException` / `UNAUTHORIZED` → `Unavailable`, ohne zweite Suche und ohne Problem in der Fernbedienung).
  - das Abbrechen einer laufenden Abfrage beim Wechsel des Fernsehers.
  - das Ausblenden eigener Lesezeichen mit derselben Adresse. Die Filterlogik steht inline in Compose (`HomeScreen.kt:53–54`) und ist ohne Test.
- Die ersten drei Fälle decken die Review-Tests ab; sie sollten in die reguläre Suite übernommen werden. Für den vierten die Filterung als reine Funktion herausziehen und testen.

**R1-N4 (Niedrig): Merge-Commit ohne `Co-Authored-By`-Zeile**
- Ort: Commit `c59ca8d`.
- Die Merge-Nachricht endet nicht mit der vorgeschriebenen Zeile. Das ist eine Wiederholung von 03 R1-N4 („künftige Commits ebenso“).
- Abhilfe: beim Squash oder beim nächsten Merge darauf achten. Kein Funktionsrisiko.

**R1-N5 (Niedrig): Unsortierte Importe**
- Ort: `sender/src/test/kotlin/de/axelcypher/pons/sender/ControllerTest.kt:4–8`.
- Die neuen Importe stehen ungeordnet zwischen den bestehenden (`sender.cast.RemoteState` vor `protocol.*`). Rein kosmetisch.

### Was geprüft wurde und in Ordnung ist

- Die Größengrenze von 40 KiB wird am tatsächlichen UTF-8-JSON gemessen, Escapes eingeschlossen. Die größte erlaubte Liste bleibt verschlüsselt und in Base64 unter `MAX_BODY_BYTES`, ein Test belegt das. „Kürzer machen geht immer“ ist getestet.
- `cleanTitle` kürzt, ohne ein Ersatzpaar zu teilen, und entfernt Formatzeichen. `requireItem` lehnt solche Zeichen in geladenen Listen ab.
- Neue Kennungen werden neu gezogen, nach acht Fehlversuchen kommt `INTERNAL` statt `BAD_REQUEST`.
- Eine parallele Abfrage mit eigenem `SenderClient` verträgt sich mit `ReplayGuard`, weil dieser über Zeit und IV prüft und keine Zähler führt.
- Im Empfänger wartet `GetBookmarks` nicht auf den Main-Thread, ein Test belegt das.
- Die Oberfläche passt zur Nutzerin: eine eigene Gruppe mit Überschrift, langes Drücken erklärt statt zu bearbeiten, der Hinweistext richtet sich nach dem Inhalt.
- Keine internen Adressen, Namen oder Modellnamen in Code und Doku. Die Beispiele nutzen `example.org` und `192.0.2.x`.

## 5. Was für 8.5 fehlt

Keine Punkte offen. Empfohlen, aber nicht nötig für die Abnahme: R1-N1 und R1-N2 beheben (je ein bis zwei Zeilen) und die Review-Tests aus R1-N3 in `sender/src/test` übernehmen. Den Test zu R1-N1 dabei umdrehen, sodass die Liste leer bleibt.
