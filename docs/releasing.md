# Releases und Testbuilds

Beide Apps haben eine gemeinsame Version und erscheinen im selben Release. Die CI ist der
Android-Standard der Gruppe (`axelcypher/ci-workflows/.github/workflows/android.yml@v1`), aufgerufen
aus `.github/workflows/ci.yml` mit `module: dist`.

## Was wann läuft

| Ereignis | Ergebnis |
| --- | --- |
| PR nach `dev` oder `main` | Prüfungen (`lint testDebugUnitTest :protocol:test`) und Debug-Build |
| Push auf `dev` | Testbuild als Artefakt des Laufs (14 Tage), kein Release |
| Push auf `main` | Prüfungen; ist `VERSION` neu (noch kein Tag `vX.Y.Z`, nicht `0.0.0`), dazu signierte APKs und AABs beider Apps als GitHub-Release mit Tag `vX.Y.Z` auf diesem Commit (`release-on-main`) |
| Tag `vX.Y.Z` (nicht vorgesehen, nur falls doch jemand einen setzt) | Prüfungen und Release auf dem Tag wie früher |

Das Repo ist öffentlich, alles läuft auf GitHub-Runnern (`ubuntu-latest`).

## Versionen

- `VERSION` enthält `X.Y.Z`, die zuletzt veröffentlichte Version (vor dem ersten Release `0.0.0`).
  `versionName` beider Apps kommt von dort.
- `versionCode` ist die Laufnummer von `ci.yml` (`CI_VERSION_CODE`, gesetzt vom Gruppen-Workflow),
  lokal 1. Sie steigt mit jedem Lauf, also hat ein Release immer einen höheren Code als alle
  Testbuilds davor. Der Updater vergleicht nur diesen Code ([update.md](update.md)).
- Die Apps zeigen „X.Y.Z (build N)“ mit N = `versionCode`. Testbuilds behalten die Version, ein
  Release hebt sie.
- Den Tag legt der Gruppen-Workflow mit dem Release an (`release-on-main: true` in `ci.yml`). Tags
  von Hand gibt es nicht: Cloud-Sitzungen können keine pushen, und ein Tag, den ein Workflow mit dem
  `GITHUB_TOKEN` anlegt, startet keinen weiteren Lauf. Läufe auf `main` werden nie abgebrochen
  (eigene Concurrency-Gruppe je Commit, `cancel-in-progress` nur außerhalb von `main`), sonst
  landete das Release auf dem nächsten Commit.
- Ein Build auf einem Tag bricht ab, wenn der Tag nicht `v` + `VERSION` ist (`build.gradle.kts`);
  das greift nur noch, falls doch jemand einen Tag setzt.

## Dateinamen (Modul `dist`)

`dist` hängt an `:receiver` und `:sender` und kopiert deren Ausgaben nach
`dist/build/outputs/{apk,bundle}/<buildType>/`:

```
pons-cast-receiver-<X.Y.Z>-<versionCode>.apk   (.aab)
pons-cast-sender-<X.Y.Z>-<versionCode>.apk     (.aab)
```

Debug-Builds bekommen `-debug`, unsignierte Release-Builds `-unsigned` angehängt. Der Updater
nimmt nur Namen ohne Anhang.

## Signatur

Der Gruppen-Workflow dekodiert `ANDROID_KEYSTORE_BASE64` nach `ANDROID_KEYSTORE_FILE` und reicht
Passwort und Alias als Umgebungsvariablen durch; `build.gradle.kts` baut daraus die
Release-Signatur. Ohne `ANDROID_KEYSTORE_FILE` bleibt der Release-Build unsigniert, mit
unvollständigen Variablen bricht er ab. Herkunft der Secrets: [secrets.md](secrets.md).

## Ablauf eines Releases

1. Auf `dev` ist alles gemergt, was ins Release soll, und die CI ist grün.
2. PR `release/vX.Y.Z` nach `dev`: `VERSION` auf `X.Y.Z`, in `CHANGELOG.md` den Abschnitt
   `## [Unreleased]` zu `## [X.Y.Z] - JJJJ-MM-TT` machen (der Workflow sucht `## [X.Y.Z]`) und einen neuen leeren
   `## [Unreleased]` darüber anlegen. `CHANGELOG.md` ist auf Englisch nach
   [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), unter einer Version nur `### Added`, `### Changed`,
   `### Deprecated`, `### Removed`, `### Fixed`, `### Security` (in dieser Reihenfolge, leere weglassen). Review mit
   Note, Automerge.
3. PR `dev` → `main` (Merge-Commit, kein Squash, damit `dev` und `main` dieselbe Historie
   behalten). Automerge nach grüner CI.
4. Der Lauf auf `main` baut, signiert und legt Tag `vX.Y.Z` und Release auf dem Merge-Commit an
   (Text aus dem Abschnitt `## [X.Y.Z]` in `CHANGELOG.md`, über den gemeinsamen Baustein `github-release` aus
   axelcypher/ci-workflows; fehlt der Abschnitt oder ist er leer, bricht der Lauf vor dem Veröffentlichen ab).
   Gibt es den Tag schon, entsteht kein neues Release (Hinweis im Log des Laufs).
   Prüfen: beide APKs ohne Anhang im Release, Release ist keine Vorabversion.

Ab dann bieten die installierten Apps das Update an ([update.md](update.md)).
