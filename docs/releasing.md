# Releases und Testbuilds

Beide Apps haben eine gemeinsame Version und erscheinen im selben Release. Die CI ist der
Android-Standard der Gruppe (`axelcypher/ci-workflows/.github/workflows/android.yml@v1`), aufgerufen
aus `.github/workflows/ci.yml` mit `module: dist`.

## Was wann läuft

| Ereignis | Ergebnis |
| --- | --- |
| PR nach `dev` oder `main` | Prüfungen (`lint testDebugUnitTest :protocol:test`) und Debug-Build |
| Push auf `dev` | Testbuild als Artefakt des Laufs (14 Tage), kein Release |
| Push auf `main` | Prüfungen |
| Tag `vX.Y.Z` auf `main` | signierte APKs und AABs beider Apps als GitHub-Release |

Das Repo ist öffentlich, alles läuft auf GitHub-Runnern (`ubuntu-latest`).

## Versionen

- `VERSION` enthält `X.Y.Z`, die zuletzt veröffentlichte Version (vor dem ersten Release `0.0.0`).
  `versionName` beider Apps kommt von dort.
- `versionCode` ist die Laufnummer von `ci.yml` (`CI_VERSION_CODE`, gesetzt vom Gruppen-Workflow),
  lokal 1. Sie steigt mit jedem Lauf, also hat ein Release immer einen höheren Code als alle
  Testbuilds davor. Der Updater vergleicht nur diesen Code ([update.md](update.md)).
- Die Apps zeigen „X.Y.Z (build N)“ mit N = `versionCode`. Testbuilds behalten die Version, ein
  Release hebt sie.
- Ein Build auf einem Tag bricht ab, wenn der Tag nicht `v` + `VERSION` ist (`build.gradle.kts`).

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
   `## [Unreleased]` zu `## [X.Y.Z]` machen (genau so, der Workflow sucht diese Überschrift) und einen neuen leeren
   `## [Unreleased]` darüber anlegen. Review mit Note, Automerge.
3. PR `dev` → `main` (Merge-Commit, kein Squash, damit `dev` und `main` dieselbe Historie
   behalten). Automerge nach grüner CI.
4. Tag `vX.Y.Z` auf den Merge-Commit von `main` setzen und pushen. Cloud-Sitzungen dürfen keine
   Tags pushen; den Tag setzt eine Sitzung auf dem PC des Nutzers (`git tag -a vX.Y.Z -m "vX.Y.Z"`,
   `git push origin vX.Y.Z`).
5. Der Workflow baut, signiert und legt das Release mit dem passenden CHANGELOG-Abschnitt an.
   Prüfen: beide APKs ohne Anhang im Release, Release ist keine Vorabversion.

Ab dann bieten die installierten Apps das Update an ([update.md](update.md)).
