# Schritte

Neue Arbeit wird in Schritte zerlegt, die jeweils ein frischer Agent ohne Vorwissen umsetzt.
Übersicht: [docs/plan.md](../plan.md). Regeln für Reviews: [CLAUDE.md](../../CLAUDE.md) und
[docs/reviews/README.md](../reviews/README.md).

## Zuschnitt

Ein Schritt ist richtig geschnitten, wenn

- er einzeln umsetzbar und prüfbar ist,
- ein frischer Agent ihn mit der Schritt-Datei und den dort gelisteten Dateien ausführen kann,
- Abhängigkeiten zu anderen Schritten genannt sind,
- er prüfbare Akzeptanzkriterien hat.

Zu große Schritte werden weiter aufgeteilt. Laufen Schritte parallel, ändert jeder nur sein Modul;
Änderungen an `protocol` oder `update` kommen vorher als eigener kleiner PR.

## Ablage

- `docs/steps/NN-name.md`, fortlaufend nummeriert.
- Reviews dazu: `docs/reviews/NN-name-attempt-<n>.md`, eingetragen in `docs/reviews/README.md`.
- Nach jedem Schritt und jeder Review-Runde wird `docs/plan.md` aktualisiert.

## Vorlage

```markdown
# NN – Titel

Status: offen | in Arbeit | Review | bestanden | abgenommen mit Mängeln
Abhängig von: NN (oder: keine)
Komplexität: einfach | komplex

## Ziel
Ein bis drei Sätze.

## Kontext (nur diese Dateien lesen)
- docs/architecture.md
- pfad/zur/Datei.kt

## Umfang
- Was zu tun ist
- Was ausdrücklich nicht dazugehört

## Akzeptanzkriterien
- prüfbares Kriterium
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün
- Code-Doku in `docs/` aktualisiert
```
