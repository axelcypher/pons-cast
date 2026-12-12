# Plan

Ziel: Pons Cast 0.1.0 mit Empfänger (TV) und Sender (Tablet, Handy), erstinstalliert per ADB, danach
mit Auto-Update. Schritte nach [docs/steps/README.md](steps/README.md).

| Nr. | Schritt | Abhängig von | Status |
| --- | --- | --- | --- |
| 01 | [Grundgerüst, Protokoll, Update, CI](steps/01-grundgeruest.md) | – | bestanden (8.95, Versuch 3) |
| 02 | [Empfänger-App (TV)](steps/02-receiver.md) | 01 | bestanden (8.6, Versuch 1) |
| 03 | [Sender-App (Tablet, Handy)](steps/03-sender.md) | 01 | fertig (Review 8.0) |
| 04 | [Erstes Release 0.1.0 und Installation](steps/04-release-und-installation.md) | 02, 03 | offen |
| 05 | [Gemeinsame Lesezeichen: Protokoll und Sender](steps/05-lesezeichen-protokoll-und-sender.md) | 03 | bestanden (9.15, Versuch 1) |
| 06 | [Lesezeichen auf dem TV: Speicher, Befehl, Webseite](steps/06-lesezeichen-tv.md) | 02, 05 | bestanden (9.0, Versuch 1) |
| 07 | [Design „Latinum Glas“ und App-Symbol](steps/07-design-latinum-glas.md) | 03, 06 | bestanden (8.6, Versuch 1) |

02 und 03 laufen parallel. Jeder ändert nur sein eigenes Modul (plus eigene Einträge in
`gradle/libs.versions.toml` und eigene Doku-Datei). Braucht einer eine Änderung an `protocol`
oder `update`, kommt sie zuerst als eigener kleiner PR nach `dev`.

## Offene Punkte

- Android-Teile ohne Tests: Android-Seite von `update` (Review 01, R1-N3) sowie im Empfänger
  Sitzungslogik von `ExoPlaybackController`, `LooperMainThread` und `ReceiverRuntime.runUpdate`
  (Review 02, R1-N5). Nach 04 nachziehen (dünne Abstraktion oder Robolectric).
- Empfänger: „Name ändern“ leert den Schutz vor Wiederholung (Review 02, R1-N1); braucht einen
  veränderlichen Namen in `ReceiverEngine`, eigener PR für `protocol`.
- Proxy-Modus für DASH (MPD umschreiben) fehlt; HLS und Dateien gehen seit 03 (Auftrag 08.12.).
