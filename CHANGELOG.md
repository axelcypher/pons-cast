# Changelog

Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/), Versionen nach [SemVer](https://semver.org/lang/de/).
Das Release zum Tag `vX.Y.Z` übernimmt den Abschnitt `## [X.Y.Z]` ([docs/releasing.md](docs/releasing.md)).

## [Unreleased]

- Grundgerüst: Module `protocol`, `update`, `receiver`, `sender`, `dist`; CI über den
  Android-Standard der Gruppe, Release-Signatur aus Repo-Secrets.
- Protokoll: Kopplung per PIN (ECDH P-256, HKDF, Beweise per HMAC), Befehle verschlüsselt mit
  AES-256-GCM, Schutz gegen Wiederholung, Prüfung von Adressen und Headern.
- Auto-Update aus den GitHub-Releases mit Prüfung von Größe, SHA-256, Paket und Signatur.
