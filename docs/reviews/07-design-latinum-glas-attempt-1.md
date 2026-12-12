# Review 07-design-latinum-glas, Versuch 1

- **Gegenstand:** Schritt `07-design-latinum-glas`, Branch `claude/project-thread-3qfcz5`, Commit
  `944c4fa` (Diff `origin/dev..HEAD`, Basis `8537d7c`).
- **Reviewer:** Claude, high.
- **Vorgehen:** CLAUDE.md, docs/reviews/README.md, Schritt-Datei, docs/design.md, docs/sender.md,
  docs/receiver.md und den ganzen Diff gelesen (Sender: Theme, MainActivity, ui/*; Empfänger:
  Theme, MainActivity, PlayerActivity, ui/*, web/Pages.kt; Ressourcen: Themes, Farben, Adaptive
  Icon, Altsymbole, Banner, Benachrichtigungssymbol, `tv_background.webp`). Mit den Mockups
  `Pons-02`, `-03`, `-07`, `-20`, `-21`, `-25`, `-26` und den Werten in `gen/pons.py` verglichen.
  `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün, ohne Warnungen.
  Eigener Test `review-tests/07-design-latinum-glas-attempt-1/ReviewPagesDesignTest.kt`
  (Lesezeichen-Seite: keine Skripte, kein Inline-Stil, kein Ausbruch aus dem Escaping trotz
  Inline-SVG, CSS ohne alte Farben und externe Quellen) zeitweise in `receiver/src/test` kopiert:
  2 Tests grün, danach wieder entfernt. Auf Geräten nicht geprüft (Unschärfe, Fokus am TV).

## Kriterien

| Kriterium | Gewicht | Note | Begründung |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 8.5 | Logik und Texte unverändert, Back- und Fokuswege erhalten, Unschärfe sauber mit Versionsabfrage und Abmeldung des Listeners; kleine Folgen des neuen Layouts (R1-N1 bis R1-N3) |
| Feature-Vollständigkeit | 20 % | 9.0 | Alle Ansichten, Dialoge und Zustände beider Apps und der Webseite umgestellt, Werte nah an `pons.py`, kein Violett mehr; Maße teils als Zahlen im Code (R1-N5) |
| Sicherheit | 15 % | 9.5 | CSP unverändert, Inline-SVG ohne Stil-Attribute, Escaping unverändert (Review-Test); keine neuen Berechtigungen |
| Testqualität & Abdeckung | 15 % | 7.0 | Keine neuen Tests, auch nicht für die neue reine Logik (R1-N4) |
| Codequalität & Architektur | 10 % | 8.5 | Klare Bausteine (`PonsButton`, `Panel`, `Banner`, `TvButton`, `TvBanner`), Tokens je App; verstreute Maße, App-Zeichen doppelt gepflegt |
| Dokumentation | 10 % | 9.0 | design.md neu, sender.md und receiver.md gründlich mit Entscheidungen (kein `windowIsTranslucent`, WebView unsichtbar); CHANGELOG fehlt, kleine Abweichung (R1-N6, R1-N8) |

Gewichtete Rechnung: 0.30 × 8.5 + 0.20 × 9.0 + 0.15 × 9.5 + 0.15 × 7.0 + 0.10 × 8.5 + 0.10 × 9.0
= 2.55 + 1.80 + 1.425 + 1.05 + 0.85 + 0.90 = **8.575 ≈ 8.6**

**Ergebnis: bestanden** (ab 8.5).

## Status früherer Befunde

Erster Versuch dieses Schritts, keine früheren Befunde.

## Geprüft ohne Befund

- **Unschärfe und Hintergrundbild (Sender):** `Theme.Pons` mit `windowShowWallpaper`, dichter
  Schleier `#E0161616` bis zum ersten Bild. Unter API 31 nur `applyBackdrop(false)` (88 %), ab
  API 31 `addCrossWindowBlurEnabledListener` beim Anhängen, `remove…` beim Abhängen der DecorView;
  `setBackgroundBlurRadius` nur hinter `SDK_INT >= S`, `@RequiresApi` an der inneren Klasse. Die
  durchscheinende `ColorDrawable` macht das Fensterformat durchsichtig, also wirkt die Unschärfe
  ohne `windowIsTranslucent`. Kein Leck: Der Listener lebt so lang wie die DecorView.
- **Verhalten:** Texte gleich (außer „Am Fernseher“ zweizeilig und „wird benutzt“ als Etikett,
  beides wie im Mockup), BackHandler, Kopplung, Fernbedienung, Update-Zustände unverändert.
  `removeSender` liefert jetzt `Boolean`, die Meldung `remove_failed` erscheint als `TvToast` statt
  System-Toast (Mockup 25).
- **TV-Fokus:** `TvButton` bleibt über `clickable` fokussierbar (deaktiviert nicht), Fokusrahmen
  außerhalb der Fläche passt in die Innenabstände der Zeilen und Leisten; Anfangsfokus auf
  „Koppeln“, „Abbrechen“ und Namensfeld wie vorher.
- **Symbole:** Adaptive Icon mit `monochrome` in `mipmap-anydpi-v26`, Inhalt in der sicheren Zone
  (größter Abstand vom Mittelpunkt ≈ 31.4 < 33), Altsymbol eckig und rund in `mipmap-anydpi` für
  API 24/25, Benachrichtigungssymbol innerhalb 24 × 24, Banner 320 × 180 mit Zeichen und Schriftzug.
- **Webseite:** CSS nach `pons.py` (`.wp`-Regeln), Fokus über `:focus-visible`, Icons nur mit
  Klassen; die CSP `style-src 'self'` bleibt erfüllt.

## Befunde

| Kennung | Schweregrad | Datei:Zeile | Befund |
|---|---|---|---|
| R1-N1 | Niedrig | sender/src/main/kotlin/de/axelcypher/pons/sender/ui/SenderUi.kt:209, :385 | Die WebView ist auf der Startseite jetzt `INVISIBLE` statt nur verdeckt. Damit gilt die Seite für Chromium als verborgen (`visibilitychange`, gedrosselte Timer, `requestAnimationFrame` steht, Video ohne Ton kann pausieren). Das ist eine Verhaltensänderung, die die Mockups nicht verlangen; in sender.md als Entscheidung genannt, die Folgen für laufende Seiten aber nicht. Mindestens die Folge dokumentieren oder auf dem Gerät prüfen. |
| R1-N2 | Niedrig | receiver/src/main/kotlin/de/axelcypher/pons/receiver/ui/HomeScreen.kt:125, :153 | Die Leisten unten haben feste Höhe, die obere Zeile bekommt nur den Rest (`weight(1f)`), ohne Scrollen. Bei drei und mehr Leisten (Android 17 ohne Overlay-, Installations- und Heimnetz-Freigabe, oder Kopplungsergebnis plus Update-Zustand) braucht die linke Spalte (≈ 226–254 dp) mehr als die ≈ 212 dp, die bleiben; Version und Knöpfe ragen in die Leisten. Die Mockups zeigen höchstens zwei Leisten gleichzeitig. |
| R1-N3 | Niedrig | sender/src/main/kotlin/de/axelcypher/pons/sender/ui/Components.kt:249, :266 | `PonsDialog` rollt nicht. „Welches Video?“ mit bis zu fünf zweizeiligen Knöpfen ist ≈ 450 dp hoch; auf dem Handy quer schiebt das „Abbrechen“ aus dem Bild (Schließen per Zurück und Tippen daneben geht weiter). Der Inhaltsbereich sollte rollen, die Knöpfe stehen bleiben. |
| R1-N4 | Niedrig | receiver/src/main/kotlin/de/axelcypher/pons/receiver/PlayerActivity.kt:272; sender/src/main/kotlin/de/axelcypher/pons/sender/ui/RemoteScreen.kt:148; sender/src/main/kotlin/de/axelcypher/pons/sender/Theme.kt (`veil`) | Keine neuen Tests. Reine Logik ist testbar und ungetestet: Zerlegen von `player_keys` in Tastenkappen (inklusive Rückfall), `stateLine` (Farbe je Zustand), `PonsColors.veil`, Fett-Markierung des Codes in `WebPanel`. Dazu den Review-Test zur Webseite in `BookmarkSiteTest` übernehmen. Zerlegung und `stateLine` dafür als `internal` Funktionen herauslösen. |
| R1-N5 | Niedrig | z. B. sender/src/main/kotlin/de/axelcypher/pons/sender/ui/SenderUi.kt:418; receiver/src/main/kotlin/de/axelcypher/pons/receiver/ui/HomeScreen.kt:327 | Das Kriterium „alle Werte aus dem Theme“ ist für Farben voll erfüllt, für Maße nur teilweise: rund 60 Zahlen (`14.dp`, `10.dp`, `18.dp`, `160.dp`, `30.dp`, `56.dp` usw.) stehen direkt in den Ansichten, darunter wiederkehrende wie der Innenabstand 14 von Feld, Kachel und Banner. |
| R1-N6 | Niedrig | receiver/src/main/res/values/colors.xml:3 | `pons_window` ist `#1A1A1A`, `PonsColors.Base` und der Kommentar in themes.xml sagen `#161616` („Grundton des Schleiers“). Einen Wert wählen oder die Abweichung begründen. |
| R1-N7 | Niedrig | receiver/src/main/kotlin/de/axelcypher/pons/receiver/ui/Components.kt:50 | `tv_background.webp` ist 1920 × 1080 und liegt in `drawable-nodpi`; entpackt sind das ≈ 8 MB ARGB je Aufbau der Activity, auf schwachen TV-Sticks spürbar. Weil das Bild schon unscharf ist, reicht 960 × 540 ohne sichtbaren Verlust. |
| R1-N8 | Niedrig | CHANGELOG.md:6; Commit `546e994` | Kein Eintrag unter *Unreleased* für das neue Design und das App-Symbol (bei Schritt 06 als Befund behoben, also Praxis im Repo). Der Merge-Commit `546e994` endet nicht mit der `Co-Authored-By`-Zeile (CLAUDE.md); beim Squash-Merge die Nachricht entsprechend setzen. |

## Was für 8.5 fehlt

Keine Punkte offen (8.6). Empfohlen, vor allem damit Testqualität und Robustheit nicht weiter
sinken: R1-N4 (Tests für die reine Logik, Review-Test übernehmen), R1-N2 und R1-N3 (Rollen bzw.
Platz für viele Leisten und lange Dialoge), R1-N8 (CHANGELOG, Commit-Nachricht), danach die
übrigen Kleinigkeiten.
