# Pons Cast

Eigenes Casten ohne Werbung: Ein Android-Tablet oder -Handy (**Sender**) schickt Videos aus dem
Browser an einen Android-TV (**Empfänger**). Der Fernseher spielt das Video selbst ab, mit den
Headern der Seite (Referer, Cookies, User-Agent), damit auch Seiten funktionieren, bei denen das
Casten aus dem Browser scheitert. Kein Chromecast, kein DLNA, keine Cloud: beide Geräte sprechen
im Heimnetz direkt miteinander.

| Modul | Inhalt |
| --- | --- |
| `protocol` | Reines Kotlin (JVM): Nachrichten, Kopplung per PIN, Verschlüsselung, Prüfungen ([docs/protocol.md](docs/protocol.md)) |
| `update` | Android-Bibliothek: Auto-Update aus den GitHub-Releases ([docs/update.md](docs/update.md)) |
| `receiver` | App für den Android-TV (Grundgerüst, Ausbau in [Schritt 02](docs/steps/02-receiver.md)) |
| `sender` | App für Tablet und Handy (Grundgerüst, Ausbau in [Schritt 03](docs/steps/03-sender.md)) |
| `dist` | Sammelt APKs und AABs beider Apps für Testbuilds und Releases ([docs/releasing.md](docs/releasing.md)) |

Technischer Überblick: [docs/architecture.md](docs/architecture.md) · Installation per ADB und
Updates: [docs/install.md](docs/install.md) · Arbeitsregeln: [CLAUDE.md](CLAUDE.md).

## Bauen und prüfen

JDK 21 und ein Android-SDK (compileSdk 37) genügen:

```sh
./gradlew lint testDebugUnitTest :protocol:test   # Prüfungen wie in der CI
./gradlew :dist:assembleDebug                     # beide Apps als Debug-APK unter dist/build/outputs/apk/debug
```

Signierte Release-Builds entstehen nur in der CI (Secrets: [docs/secrets.md](docs/secrets.md)).

## Arbeitsweise

- Feature-PRs nach `dev`, `main` bekommt nur PRs aus `dev`. Das Release ist der Merge nach `main`
  mit neuer `VERSION`, Tag `vX.Y.Z` und GitHub-Release legt die CI an ([docs/releasing.md](docs/releasing.md)).
- CI: `.github/workflows/ci.yml` ruft den Android-Standard aus `axelcypher/ci-workflows` auf.
- Design: dunkle Flächen, Akzent `#7c5cff` ([docs/design.md](docs/design.md)).
