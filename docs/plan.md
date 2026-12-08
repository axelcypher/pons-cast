# Plan

Ziel: Pons Cast 0.1.0 mit Empfänger (TV) und Sender (Tablet, Handy), erstinstalliert per ADB, danach
mit Auto-Update. Schritte nach [docs/steps/README.md](steps/README.md).

| Nr. | Schritt | Abhängig von | Status |
| --- | --- | --- | --- |
| 01 | [Grundgerüst, Protokoll, Update, CI](steps/01-grundgeruest.md) | – | Review |
| 02 | [Empfänger-App (TV)](steps/02-receiver.md) | 01 | Review |
| 03 | [Sender-App (Tablet, Handy)](steps/03-sender.md) | 01 | offen |
| 04 | [Erstes Release 0.1.0 und Installation](steps/04-release-und-installation.md) | 02, 03 | offen |

02 und 03 laufen parallel. Jeder ändert nur sein eigenes Modul (plus eigene Einträge in
`gradle/libs.versions.toml` und eigene Doku-Datei). Braucht einer eine Änderung an `protocol`
oder `update`, kommt sie zuerst als eigener kleiner PR nach `dev`.

## Offene Punkte

- Proxy-Modus für HLS/DASH (Playlists umschreiben) ist nicht Teil von 03, nur progressive Dateien.
