# Review-Protokoll

Jeder Schritt wird von einem unabhängigen Review-Agenten (Reasoning high) auf einer Skala von 1–10
geprüft. Bestanden ist eine Prüfung ab **8.5**, für die Erstfassung der Apps (Schritte 02–04) ab
**7** (Entscheidung des Auftraggebers vom 08.12.2026); darunter werden die Befunde behoben und erneut
geprüft, höchstens in drei Nachbesserungsrunden. Reicht es danach nicht, gilt der Schritt als
*abgenommen mit Mängeln*, die offenen Punkte stehen unten. Unabhängig davon bekommt jeder PR ein
Code-Review mit Schulnote 1–6 als PR-Kommentar ([CLAUDE.md](../../CLAUDE.md)).

Orientierung: **10** nichts zu verbessern; **8.5–9.5** kleine Mängel ohne Funktionsrisiko;
**7–8.4** Mängel, die vor Abschluss behoben werden müssen; **unter 7** Akzeptanzkriterien verfehlt.

## Kriterien

| Kriterium | Gewicht |
|---|---|
| Korrektheit & Robustheit | 30 % |
| Feature-Vollständigkeit (gemessen an der Schritt-Datei) | 20 % |
| Sicherheit (Secrets, Kryptografie, Eingaben, Netzwerk, Berechtigungen) | 15 % |
| Testqualität & Abdeckung | 15 % |
| Codequalität & Architektur | 10 % |
| Dokumentation | 10 % |

Schweregrade: **Hoch** (falsches Verhalten, Datenverlust, Sicherheitslücke), **Mittel** (spürbare
Mängel, fehlende zugesagte Funktion), **Niedrig** (Kleinigkeiten).

## Inhalt eines Berichts

1. Gegenstand (Schritt `NN-name`, Commit), Reviewer mit Stufe (z. B. „Claude, high“, kein
   Modellname), Vorgehen (gelesen, gebaut, getestet).
2. Kriterientabelle mit Einzelnoten und gewichteter Rechnung.
3. Status der Befunde früherer Versuche.
4. Neue Befunde mit Kennung, Schweregrad, Datei:Zeile und Begründung.
5. **Was für 8.5 fehlt**, auch bei bestandener Prüfung (dann „keine Punkte offen“).

## Berichte

| Thema | Versuch | Note | Ergebnis | Bericht |
|-------|---------|------|----------|---------|
| 01-grundgeruest (`a8bce7b`) | 1 | 8.2 | nicht bestanden | [01-grundgeruest-attempt-1.md](01-grundgeruest-attempt-1.md) |
| 01-grundgeruest (`5742686`) | 2 | 8.4 | nicht bestanden | [01-grundgeruest-attempt-2.md](01-grundgeruest-attempt-2.md) |
| 01-grundgeruest (`7075c07`) | 3 | 8.95 | bestanden | [01-grundgeruest-attempt-3.md](01-grundgeruest-attempt-3.md) |
| 02-receiver (`fc9f3d2`) | 1 | 8.6 | bestanden | [02-receiver-attempt-1.md](02-receiver-attempt-1.md) |
| 03-sender (`b63769d`) | 1 | 8.0 | bestanden (Erstfassung, ab 7) | [03-sender-attempt-1.md](03-sender-attempt-1.md) |
| 05-lesezeichen-protokoll-und-sender (`c59ca8d`) | 1 | 9.15 | bestanden | [05-lesezeichen-protokoll-und-sender-attempt-1.md](05-lesezeichen-protokoll-und-sender-attempt-1.md) |
| 06-lesezeichen-tv (`15e6fd1`) | 1 | 9.0 | bestanden | [06-lesezeichen-tv-attempt-1.md](06-lesezeichen-tv-attempt-1.md) |
| 07-design-latinum-glas (`944c4fa`) | 1 | 8.6 | bestanden | [07-design-latinum-glas-attempt-1.md](07-design-latinum-glas-attempt-1.md) |

## Offene Punkte

- 01 (R1-N3 Teil 2, Niedrig): Android-Seite von `update` (`ApkVerifier`, `ApkInstaller`,
  `InstallResultReceiver`, `Updater`) ohne Tests; zusammen mit 02 R1-N5 nach Schritt 04
  nachziehen (Robolectric oder dünne Abstraktion über `PackageManager`).
- 02 nach Versuch 1: R1-M1 (Frist für das Leeren nach der Antwort, Review-Test als regulärer Test
  übernommen), R1-N2, R1-N3, R1-N6, R1-N7 und R1-N8 behoben. Offen:
  - R1-N1 (Niedrig): „Name ändern“ leert den Schutz vor Wiederholung; in `docs/receiver.md`
    genannt, Abhilfe braucht eigenen `protocol`-PR. Review-Test 2 belegt die Grenze und bleibt
    unter `review-tests/02-receiver-attempt-1/`.
  - R1-N4 (Niedrig): Restfenster zwischen Leerlaufprüfung und Update-Installation, in
    `docs/receiver.md` genannt.
  - R1-N5 (Niedrig): Android-Teil des Empfängers ohne Tests (Controller-Sitzungen,
    `LooperMainThread`, `runUpdate`), siehe oben.
- R3-N1 und R3-N2 aus Versuch 3 sind nach dem Review behoben (`xn--`-Labels, nur YouTube-Pakete).
- 03: Nach dem Review behoben (im selben PR, mit Tests in `sender/src/test`, Tests aus
  `review-tests/03-sender` umgedreht übernommen): R1-M1 (SPA-Seitenwechsel), R1-M2 (Keystore-Fehler
  beim Laden), R1-M3 mit R1-N5 (Teilen-Ziel, YouTube-Startzeit aus dem Link), R1-N1
  (Trefferflächen 64 dp), R1-N2 (Speichern nach dem Koppeln im Hintergrund, mit Hinweis), R1-N3
  (späte NSD-Auflösung nach `stop()`), R1-N6 (Adressen, die `URI` ablehnt), R1-N7 (Ruhefrist des
  Proxys ohne Wettlauf). R1-N4: Merge-Nachricht endet mit der `Co-Authored-By`-Zeile, künftige
  Commits ebenso. Offen: Oberfläche, NSD und Dienste nur über Logik-Tests geprüft, Test auf echten
  Geräten folgt mit Schritt 04; DASH im Proxy-Modus (plan.md).
- 05: Nach dem Review behoben (PR #8, Tests aus `review-tests/05-lesezeichen-protokoll-und-sender`
  als `BookmarkFetchTest` übernommen, der Test zu R1-N1 umgedreht): R1-N1 (`forget` bricht die
  laufende Abfrage ab), R1-N2 (Abbruch in `onStop`), R1-N3 (Filter für Doppelte als reine Funktion
  `ownWithoutShared` mit Test), R1-N4 (Squash-Nachricht mit `Co-Authored-By`), R1-N5 (Importe).
  Keine Punkte offen.
- 06: Nach dem Review behoben (PR #7, Tests aus `review-tests/06-lesezeichen-tv-attempt-1` als
  `AccessTest` übernommen, der Test zu R1-N1 umgedreht): R1-N1 (Sperre dauert immer volle
  15 Minuten), R1-N2 (Tests für Höchstalter und Höchstzahl der Sitzungen), R1-N3
  (CHANGELOG-Eintrag), R1-N4 (Adressen des Fernsehers im Hintergrund abfragen). Keine Punkte offen.
- 07: Nach dem Review behoben (im selben PR, Test aus `review-tests/07-design-latinum-glas-attempt-1`
  als `PagesDesignTest` übernommen): R1-N2 (Hinweisleisten am TV höchstens 190 dp, Rest rollt),
  R1-N3 (Dialoge rollen, Knöpfe bleiben sichtbar), R1-N6 (Fensterfarbe `#161616`), R1-N7
  (`tv_background` 960 × 540), R1-N8 (CHANGELOG). Dazu aus dem Code-Review: Trefferfläche 48 dp
  für eigene Knöpfe, Schleier des Senders bleibt 88 %, bis die Unschärfe am Gerät bestätigt ist.
  Offen (Niedrig): R1-N1 (WebView auf der Startseite `INVISIBLE`, gewollt: verborgene Seite
  darf gedrosselt werden; in docs/sender.md genannt), R1-N4 Rest (keine Tests für die reinen
  Hilfsfunktionen der Oberfläche), R1-N5 (Maße teils direkt in den Ansichten).
