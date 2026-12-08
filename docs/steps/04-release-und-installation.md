# 04 – Erstes Release 0.1.0 und Installation

Status: offen
Abhängig von: 02, 03
Komplexität: einfach

## Ziel
Version 0.1.0 veröffentlichen und beide Apps per ADB auf den Geräten der Nutzerin installieren,
damit sie sich ab dann selbst aktualisieren.

## Kontext (nur diese Dateien lesen)
- docs/releasing.md, docs/install.md, docs/update.md, CHANGELOG.md

## Umfang
- Release nach [releasing.md](../releasing.md): PR `release/v0.1.0`, PR `dev` → `main`, Tag `v0.1.0`
  (auf dem PC des Nutzers gesetzt), Release prüfen (zwei APKs ohne Anhang, Signatur mit
  `apksigner verify --print-certs`).
- Installation nach [install.md](../install.md) auf TV, Tablet und Handy; Adressen und Ports
  nennt der Nutzer, sie gehören nicht ins Repo.
- Prüfen: App startet, Koppeln klappt, ein Video spielt, Update-Prüfung meldet „aktuell“.

## Akzeptanzkriterien
- GitHub-Release `v0.1.0` mit beiden signierten APKs und AABs
- Apps auf allen Zielgeräten installiert, Freigaben gesetzt
- `docs/plan.md` aktualisiert
