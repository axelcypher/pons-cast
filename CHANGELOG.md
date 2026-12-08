# Changelog

Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/), Versionen nach [SemVer](https://semver.org/lang/de/).
Das Release zum Tag `vX.Y.Z` übernimmt den Abschnitt `## [X.Y.Z]` ([docs/releasing.md](docs/releasing.md)).

## [Unreleased]

- Grundgerüst: Module `protocol`, `update`, `receiver`, `sender`, `dist`; CI über den
  Android-Standard der Gruppe, Release-Signatur aus Repo-Secrets.
- Protokoll: Kopplung per PIN (ECDH P-256, HKDF, Beweise per HMAC), Befehle verschlüsselt mit
  AES-256-GCM, Schutz gegen Wiederholung, Prüfung von Adressen und Headern.
- Auto-Update aus den GitHub-Releases mit Prüfung von Größe, SHA-256, Paket und Signatur.
- Sender (Tablet, Handy): Browser mit Werbefilter (Hosts-Liste) und Pop-up-Sperre, Lesezeichen,
  Videoerkennung, Senden mit Cookies/Referer/User-Agent, YouTube an die YouTube-App des
  Fernsehers, Fernbedienung, Gerätesuche per NSD, Kopplung per PIN, Proxy-Modus (auch HLS),
  Auto-Update.
- Gemeinsame Lesezeichen: Liste auf dem Fernseher, gepflegt über eine Webseite am Fernseher mit
  eigenem Zugangscode (Heimnetz und VPN, Sperre nach Fehlversuchen); Tablet und Handy holen sie mit
  dem Befehl `bookmarks` und zeigen sie auf der Startseite.
