# Review 06-lesezeichen-tv, Versuch 1

## 1. Gegenstand, Reviewer, Vorgehen

- **Gegenstand:** Schritt 06 „Lesezeichen auf dem TV: Speicher, Befehl, Webseite“
  ([docs/steps/06-lesezeichen-tv.md](../steps/06-lesezeichen-tv.md)), Commit `15e6fd1`
  (Diff `origin/dev...HEAD`, Modul `receiver` und Doku; Protokollteil aus Schritt 05 nur zum
  Beurteilen gelesen).
- **Reviewer:** Claude, high.
- **Vorgehen:**
  - Gelesen: Schritt-Datei, vollständiger Diff des Schritts, `web/*.kt` ganz, `Bookmarks.kt`
    (Regeln), `Validation.requireUrl`, die Doku-Abschnitte in `docs/receiver.md`,
    `docs/protocol.md` (Lesezeichen), `docs/install.md`, `docs/architecture.md`.
  - Gebaut und getestet: `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug -q`
    ist grün, ohne Warnungen.
  - Eigene Tests unter `review-tests/06-lesezeichen-tv-attempt-1/ReviewAccessTest.kt`,
    vorübergehend nach `receiver/src/test` kopiert, ausgeführt (alle grün, einer belegt R1-N1) und
    wieder entfernt.
  - Gezielt geprüft:
    - Herkunftsprüfung mit `Origin: null`, doppelten Kopfzeilen und `Sec-Fetch-Site`,
    - DNS-Rebinding über `Host`,
    - Header-Injection,
    - Escaping und URL-Schemata in `href`,
    - Wettlauf zwischen Anmeldung und „Neuer Code“,
    - Bremse und Sitzungsablauf,
    - Laden einer kaputten Datei, einer aus einer neueren Version und einer nicht lesbaren,
    - Backup-Ausschluss des Zugangscodes (`allowBackup="false"`).

## 2. Kriterien und Note

| Kriterium | Gewicht | Note | Begründung |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 9.0 | Speicher atomar, Zustand erst nach erfolgreichem Schreiben übernommen; Sperre bei unlesbarer oder neuerer Datei; ungültige Kopfzeilen werden zu 500 statt den Worker zu beenden; Anmeldung und Codewechsel unter einer Sperre. Abzug: Sperrdauer weicht ab (R1-N1). |
| Feature-Vollständigkeit | 20 % | 9.5 | Alles aus dem Umfang vorhanden: `RawRequest`/`RawResponse`, `FileBookmarkBook`, `bookmarks` ohne Main-Thread, Seite mit allen sieben Aktionen, Port 47611 mit Rückfall, Startbildschirm mit Adressen, Code und „Neuer Code“. |
| Sicherheit | 15 % | 9.0 | Client- und Host-Prüfung, knapp 50-Bit-Code mit konstantem Vergleich, Bremse je Adresse und gesamt, Cookies `HttpOnly`/`SameSite=Strict`, CSRF-Token, Login-Token als Double-Submit, Origin/Sec-Fetch-Site, CSP ohne Skripte, `frame-ancestors 'none'`, nur http/https in `href`. Durchprobieren praktisch ausgeschlossen. Kleiner Abzug für R1-N1. |
| Testqualität & Abdeckung | 15 % | 8.5 | Breite Tests für Anmeldung, Sperre, Gesamtbremse, Leerlauf, CSRF/Herkunft, Escaping, Host, Client-Bereiche, Speicher (Grenzen, Neustart, kaputt, neuere Version), echter Socket und `SenderClient`-Durchlauf. Es fehlen Höchstalter (8 h) und Höchstzahl der Sitzungen (R1-N2). Die Randlage der Sperre (R1-N1) ist nicht abgedeckt. |
| Codequalität & Architektur | 10 % | 9.0 | Saubere Trennung: Logik ohne Android (`web/`, `store/`), `RawHandler` statt Sonderfall im Server, Protokoll über `ProtocolSite` unverändert. Kleinigkeiten: `store` hängt am Interface aus `web`, Adressabfrage im Main-Thread (R1-N4). |
| Dokumentation | 10 % | 8.5 | `docs/receiver.md` beschreibt Seite, Absicherung und Speicher genau und knapp; `architecture.md`, `install.md` und `plan.md` sind nachgezogen. Abzug: Beschreibung der Sperre stimmt nicht mit dem Verhalten überein (R1-N1), kein Eintrag unter `[Unreleased]` (R1-N3). |

Gewichtete Rechnung: 0.30 × 9.0 + 0.20 × 9.5 + 0.15 × 9.0 + 0.15 × 8.5 + 0.10 × 9.0 + 0.10 × 8.5
= 2.70 + 1.90 + 1.35 + 1.275 + 0.90 + 0.85 = **8.975 ≈ 9.0**

**Ergebnis: bestanden (≥ 8.5).**

## 3. Status früherer Befunde

Keine, erster Versuch. Die neun Befunde aus dem Code-Review (behoben in `9dbe230`) wurden
stichprobenartig nachgeprüft:

- `Origin: null` gilt nur zusammen mit `Sec-Fetch-Site: same-origin`, und `Referrer-Policy` ist
  `same-origin`.
- `HostPolicy` wehrt DNS-Rebinding ab.
- `changeCode` und die Anmeldung laufen unter derselben Sperre.
- Ungültige Kopfzeilen werden zu 500.

Alle vier Punkte sind korrekt umgesetzt.

## 4. Neue Befunde

### R1-N1 (Niedrig): Sperre endet vorzeitig, wenn ältere Fehlversuche aus dem Fenster fallen

`receiver/src/main/kotlin/de/axelcypher/pons/receiver/web/Access.kt:90-97`, Doku
`docs/receiver.md:76`, Schritt-Datei `docs/steps/06-lesezeichen-tv.md:36`.

`lockedUntil` beschneidet zuerst das 15-Minuten-Fenster und sperrt nur, solange noch fünf
Fehlversuche darin liegen. Ein Beispiel:

1. Ein Client probiert viermal zur Minute 0 und ein fünftes Mal zur Minute 14.
2. Er wird gesperrt, und die Seite meldet „in 15 Minuten“.
3. Zur Minute 15 fallen die ersten vier Versuche aus dem Fenster. Der Client ist frei, nach einer
   statt nach 15 Minuten.

Die Rate bleibt damit bei höchstens fünf Versuchen je 15 Minuten und Adresse (gleitendes Fenster).
Ein Sicherheitsrisiko entsteht also nicht. Verhalten, Meldung auf der Seite
(`BookmarkSite.kt:129`) und Doku („sperren diese Adresse für 15 Minuten“) passen aber nicht
zusammen. Der Review-Test `Sperre endet vorzeitig, wenn alte Fehlversuche aus dem Fenster fallen`
belegt das heutige Verhalten.

Abhilfe, eine von zwei Möglichkeiten:

- Beim fünften Fehlversuch je Client ein `lockedUntil = now + lockMs` speichern, unabhängig vom
  Fenster.
- Oder Doku und Meldung auf „höchstens 5 Versuche in 15 Minuten“ umstellen.

### R1-N2 (Niedrig): Höchstalter und Höchstzahl der Sitzungen ohne Test

`receiver/src/test/kotlin/de/axelcypher/pons/receiver/web/BookmarkSiteTest.kt:231`.

Die Schritt-Datei verlangt „Sitzung … 30 Minuten Leerlauf, höchstens 8 Stunden“, und das
Akzeptanzkriterium nennt Tests für den Sitzungsablauf. Geprüft wird nur der Leerlauf. Das
Höchstalter von 8 h und die Begrenzung auf 16 Sitzungen funktionieren laut den Review-Tests
`Sitzung endet nach 8 Stunden auch bei laufender Nutzung` und `höchstens 16 Sitzungen`, haben aber
keinen regulären Test. Die beiden Review-Tests in die reguläre Suite übernehmen.

### R1-N3 (Niedrig): Kein Eintrag in `CHANGELOG.md` unter `[Unreleased]`

`CHANGELOG.md:6`.

Das Release übernimmt den Abschnitt `[Unreleased]` ([docs/releasing.md](../releasing.md)). Die
Lesezeichen-Seite am Fernseher ist eine für Nutzer sichtbare Neuerung (neuer Port, Zugangscode),
fehlt dort aber. Das ist kein Akzeptanzkriterium des Schritts, wird aber spätestens beim Release
gebraucht. Ein Stichpunkt genügt.

### R1-N4 (Niedrig): Netzwerkschnittstellen werden im Main-Thread abgefragt

`receiver/src/main/kotlin/de/axelcypher/pons/receiver/ui/HomeScreen.kt:176` und `:180`.

`LocalAddresses.homeIpv4()` zählt `NetworkInterface`s auf, einmal in `remember` und dann alle
30 s im `LaunchedEffect` auf dem Main-Dispatcher. Das geht meist schnell, ist auf schwachen
TV-Boxen aber ein unnötiger Systemaufruf im UI-Thread. Abhilfe: in `withContext(Dispatchers.IO)`
abfragen und mit leerer Liste starten.

## 5. Was für 8.5 fehlt

Keine Punkte offen. Die Befunde R1-N1 bis R1-N4 sind Kleinigkeiten ohne Funktionsrisiko.
R1-N1 (Doku oder Verhalten angleichen) und R1-N2 (Review-Tests übernehmen) sollten trotzdem im
selben PR erledigt werden.
