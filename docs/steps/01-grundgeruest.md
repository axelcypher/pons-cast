# 01 – Grundgerüst, Protokoll, Update, CI

Status: bestanden (Review Versuch 3, 8.95)
Abhängig von: keine
Komplexität: komplex

## Ziel
Repo nach der Repostruktur der Gruppe „Android-Apps“, gemeinsames Protokoll mit Kopplung und
Verschlüsselung, Auto-Update aus den GitHub-Releases und Release-Ablauf, damit Empfänger und Sender
parallel gebaut werden können.

## Kontext
- docs/architecture.md, docs/protocol.md, docs/update.md, docs/releasing.md, docs/secrets.md

## Umfang
- Gradle-Projekt mit `protocol`, `update`, `receiver`, `sender` (Hüllen), `dist`
- `protocol`: Nachrichten, Kopplung per PIN, AES-GCM-Befehle, Wiederholungsschutz, Prüfungen,
  `ReceiverEngine` und `SenderClient` ohne HTTP-Bibliothek
- `update`: Auswahl, Download mit Prüfungen, APK-Prüfung, Installation per `PackageInstaller`
- CI über `android.yml@v1` mit `module: dist`, Signatur aus Repo-Secrets, Tag-Prüfung
- Nicht dabei: Oberflächen, Server, Player, Browser (Schritte 02 und 03)

## Akzeptanzkriterien
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün
- Signierter Release-Build liefert `pons-cast-<app>-<X.Y.Z>-<N>.apk` und `.aab` beider Apps
- Keine internen Adressen, Namen oder Secrets im Repo
- Doku in `docs/` vollständig für 02 und 03
