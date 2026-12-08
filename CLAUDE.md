# Arbeitsregeln für dieses Repository

Pons Cast besteht aus zwei Android-Apps (Sender für Tablet/Handy, Empfänger für Android-TV) und
dem gemeinsamen Protokoll. Überblick: [docs/architecture.md](docs/architecture.md).

## Arbeitsweise mit Agenten

- **Token sparen:** nur lesen, was der aktuelle Schritt braucht; kein Durchsuchen des ganzen Repos.
- **Schritte:** Übersicht in [docs/plan.md](docs/plan.md), je Schritt `docs/steps/NN-name.md`
  ([Vorlage](docs/steps/README.md)). Ein frischer Agent setzt einen Schritt nur mit der
  Schritt-Datei und den dort gelisteten Dateien um.
- **Code-Doku** in `docs/` wird im selben PR gepflegt wie der Code und ist Teil der Abnahme.
  Knapp: Zweck, Schnittstellen, Entscheidungen, Annahmen.

## Abnahme

- Jede Codeänderung bekommt vor dem Merge ein Code-Review; Befunde werden behoben, dann steht im
  PR ein Kommentar „Code-Review: Note X“ (Schulnote 1–6) mit kurzer Begründung.
- Schritte prüft zusätzlich ein **unabhängiger Review-Agent** (Reasoning high) nach
  [docs/reviews/README.md](docs/reviews/README.md): Note 1–10, bestanden ab 8.5 (Erstfassung, Schritte 02–04: ab 7), höchstens drei
  Nachbesserungsrunden. Bericht unverändert als `docs/reviews/NN-name-attempt-<n>.md`.
- Der Reviewer ändert keinen Produktcode; eigene Tests legt er unter `review-tests/` ab, wer die
  Befunde behebt, übernimmt sie in die regulären Tests.
- Gemergt wird per Automerge, sobald Review und CI grün sind.

## Branches, Versionen, Releases

- Feature-PRs nach `dev`; `main` bekommt nur Release-PRs aus `dev` (Merge-Commit).
- `VERSION` enthält die zuletzt veröffentlichte Version; ein Release hebt sie (PR
  `release/vX.Y.Z` nach `dev` mit `CHANGELOG.md`), Testbuilds behalten sie und zeigen
  „X.Y.Z (build N)“. Details: [docs/releasing.md](docs/releasing.md).

## Vorgaben

- Öffentliches Repo: **keine** internen Adressen, Hostnamen, Gerätenamen, Nutzernamen oder
  Secrets, auch nicht in Tests, Beispielen oder Commit-Nachrichten; Beispiele nutzen
  `example.org` bzw. `example.internal`.
- Secrets nur als Repo-Secrets aus dem Vault ([docs/secrets.md](docs/secrets.md)); nie loggen.
- Bedienung für Menschen ohne Technikbezug: große Schrift, wenige Schritte, Fernbedienung am TV.
- Design nach [docs/design.md](docs/design.md).
- **Keine Modellnamen** in Code, Doku oder Commit-Nachrichten. Commits enden mit
  `Co-Authored-By: Claude <noreply@anthropic.com>`.

## Technische Regeln

- Kotlin 2.4 (in AGP eingebaut), AGP 9.4, Gradle 9.8, compileSdk/targetSdk 37, **minSdk 24**,
  Jetpack Compose (BOM). Keine APIs über minSdk ohne Versionsabfrage; im Modul `protocol` nur
  APIs, die es auch auf Android 7 gibt (kein `java.util.Base64`, kein X25519).
- Warnungen sind Fehler (Kotlin und Lint).
- Logik gehört in testbare Klassen ohne Android (`protocol`, reine Teile von `update`); Activities,
  Services und Compose sind Klebstoff.
- **Prüfungen vor jedem Commit:** `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug`
