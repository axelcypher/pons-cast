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

## Offene Punkte

- 01 (R1-N3 Teil 2, Niedrig): Android-Seite von `update` (`ApkVerifier`, `ApkInstaller`,
  `InstallResultReceiver`, `Updater`) ohne Tests; mit Schritt 02 nachziehen (Robolectric oder
  dünne Abstraktion über `PackageManager`).
- R3-N1 und R3-N2 aus Versuch 3 sind nach dem Review behoben (`xn--`-Labels, nur YouTube-Pakete).
