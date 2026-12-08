# Plan

Ziel: Pons Cast 0.1.0 mit Empfänger (TV) und Sender (Tablet, Handy), erstinstalliert per ADB, danach
mit Auto-Update. Schritte nach [docs/steps/README.md](steps/README.md).

| Nr. | Schritt | Abhängig von | Status |
| --- | --- | --- | --- |
| 01 | [Grundgerüst, Protokoll, Update, CI](steps/01-grundgeruest.md) | – | bestanden (8.95, Versuch 3) |
| 02 | [Empfänger-App (TV)](steps/02-receiver.md) | 01 | offen |
| 03 | [Sender-App (Tablet, Handy)](steps/03-sender.md) | 01 | fertig (Review 8.0) |
| 04 | [Erstes Release 0.1.0 und Installation](steps/04-release-und-installation.md) | 02, 03 | offen |

02 und 03 laufen parallel. Jeder ändert nur sein eigenes Modul (plus eigene Einträge in
`gradle/libs.versions.toml` und eigene Doku-Datei). Braucht einer eine Änderung an `protocol`
oder `update`, kommt sie zuerst als eigener kleiner PR nach `dev`.

## Offene Punkte

- Android-Seite von `update` ohne Tests (Review 01, R1-N3), mit Schritt 02 nachziehen.
- Proxy-Modus für DASH (MPD umschreiben) fehlt; HLS und Dateien gehen seit 03 (Auftrag 08.12.).
