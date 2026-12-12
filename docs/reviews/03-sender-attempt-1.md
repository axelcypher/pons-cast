# Review 03-sender, Versuch 1

- **Gegenstand:** Schritt `03-sender` ([Schritt-Datei](../steps/03-sender.md)), Commit `b63769d`
  (Branch `claude/project-thread-uz2394`, PR #3), geprüft gegen `origin/dev` (`aa39f83`). Zwei
  Commits: `0c8f214` (Umsetzung) und `b63769d` (Befunde aus dem Code-Review behoben).
- **Reviewer:** Claude, high (unabhängiger Review-Agent).
- **Datum:** 08.12.2026
- **Maßstab:** Erstfassung (Schritte 02–04), bestanden ab **7** (Entscheidung des Auftraggebers vom
  08.12.2026).

## Vorgehen

- Gelesen: CLAUDE.md, `docs/reviews/README.md`, Schritt-Datei, `docs/sender.md`,
  `docs/architecture.md`, `docs/plan.md`, `docs/design.md`, der ganze Diff ohne die Sperrliste
  (`git diff origin/dev...b63769d -- . ':!sender/src/main/assets/blocklist/hosts.txt'`), dazu
  `protocol/…/Validation.kt` (ob private Adressen für den Proxy-Modus zulässig sind),
  `YouTubeLinks.kt` (Signaturen) und `update/…/Updater.kt` (läuft `check()` auf IO).
- Sperrliste: nur Kopf und Herkunft (StevenBlack/hosts, Stand 03.12.2026, 80 609 Einträge) und
  `LICENSE.txt` (MIT, Steven Black) geprüft; Stichprobe, dass große Video- und Such-Domains nicht
  als ganze Domain darin stehen.
- Gebaut und getestet:
  `./gradlew --max-workers=4 -q lint testDebugUnitTest :protocol:test :dist:assembleDebug` →
  Exit 0, Lint „No issues found“, 61 JVM-Tests im Modul `sender` (8 Klassen), alle grün.
- PR #3 hat den Kommentar „Code-Review: Note 2 – gut“ (Akzeptanzkriterium erfüllt).
- Regeln geprüft: keine internen Adressen, Hostnamen, Geräte- oder Nutzernamen im Diff (Beispiele
  nur `example.org/.net/.com`, `192.0.2.x`, Loopback); keine Modellnamen; Commit-Nachrichten siehe
  R1-N4; minSdk 24: neuere APIs sind abgefragt (`SDK_INT`-Prüfungen für NSD-Callback, FGS-Typ,
  Benachrichtigungskanal, WLAN-Sperre; Hex statt `java.util.Base64`).
- Eigene Tests: `review-tests/03-sender/Review03Test.kt` (3 Tests, JUnit 4). Außerhalb von Gradle
  mit dem Kotlin-Compiler aus dem Gradle-Cache gegen die gebauten Klassen
  (`sender/build/intermediates/built_in_kotlinc/debug/…`, `protocol.jar`) übersetzt und mit
  `JUnitCore` ausgeführt: **OK (3 tests)**. Die Tests halten den fehlerhaften Ist-Zustand fest
  (R1-M1, R1-M2, R1-N6); wer behebt, dreht die Erwartung um und übernimmt sie nach `sender/src/test`.

## Kriterien

| Kriterium | Gewicht | Note | Begründung |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 7.5 | Sorgfältig: Proxy-Fehler beenden nur die Verbindung, Dienst-Lebenszyklus gegen `startForegroundService`-Absturz abgesichert, Befehle seriell mit gezielter Wiederholung, Renderer-Absturz ersetzt die WebView. Mängel: veraltete Kandidaten bei SPA-Navigation (R1-M1), möglicher Absturz beim App-Start durch Keystore-Laufzeitfehler (R1-M2), Kleinigkeiten in NSD, Navigation und Proxy-Dienst (R1-N3, R1-N6, R1-N7). |
| Feature-Vollständigkeit | 20 % | 8.0 | Punkte 1–4, 6–12 umgesetzt, Proxy sogar mit HLS (Auftrag 08.12.). Es fehlt das Teilen-Ziel für YouTube-Links samt Test (R1-M3) und der Rückfall auf `YouTubeLinks.startMs` (R1-N5); Ziele unter 56 dp (R1-N1). |
| Sicherheit | 15 % | 8.5 | Proxy nur auf WLAN-Adresse, nur Fernseher-IP, 128-Bit-Token, nur selbst vergebene Kennungen, GET/HEAD, Größen begrenzt, Cookies nur an dieselbe Website, Heimnetz-Ziele bei Internet-Quelle gesperrt (Rebinding offen und dokumentiert). Kanalschlüssel AES-256-GCM mit Keystore-Schlüssel in `noBackupFilesDir`. WebView ohne Datei-/Content-Zugriff, Mixed Content aus, Rechte-Anfragen abgelehnt, Brücke mit geprüften Eingaben. Klartext global erlaubt, aber begründet. |
| Testqualität & Abdeckung | 15 % | 8.0 | 61 Tests, Proxy und Transport über echte Sockets, Steuerung gegen echte `ReceiverEngine`, Akzeptanzkriterien (Hosts, Kandidaten, `Play`, Transport, Proxy mit Range/Token/fremder IP) abgedeckt. Lücken: Entscheidung YouTube vs. `Play` liegt ungetestet in der UI, Laufzeitfehler des Sealers beim Laden, Navigation mit in `java.net.URI` ungültigen Zeichen, SPA-Fall. |
| Codequalität & Architektur | 10 % | 8.5 | Saubere Trennung: Logik ohne Android (`filter`, `detect`, `cast`, `proxy`, `net`, `store`), Android-Klebstoff dünn (`BrowserController`, `ReceiverDiscovery`, `ProxyService`, UI). Kleine Ungereimtheit: `ReceiverStore.add` läuft auf dem Hauptthread, `select`/`remove` auf IO (R1-N2). |
| Dokumentation | 10 % | 8.5 | `docs/sender.md` ausführlich und genau (Proxy-Regeln, Grenzen, Berechtigungen, Annahmen), Architektur, Plan, CHANGELOG nachgezogen, Herkunft/Lizenz der Liste genannt. Kleine Abweichungen: „mindestens 64 dp“ stimmt nicht überall (R1-N1), „Speichern im Hintergrund, Hinweis bei Fehler“ gilt nicht für das Koppeln (R1-N2), Teilen-Ziel nicht erwähnt. |

**Gewichtete Rechnung:**
7.5 × 0.30 + 8.0 × 0.20 + 8.5 × 0.15 + 8.0 × 0.15 + 8.5 × 0.10 + 8.5 × 0.10
= 2.25 + 1.60 + 1.275 + 1.20 + 0.85 + 0.85 = **8.025 → 8.0**

**Ergebnis: bestanden** (Erstfassung, Schwelle 7). Für die reguläre Schwelle 8.5 reicht es noch nicht.

## Status früherer Befunde

Für Schritt 03 gibt es keinen früheren Versuch.

## Neue Befunde

### R1-M1 (Mittel): Bei Navigation innerhalb einer Seite (SPA) bleibt das alte Video vorn
`sender/src/main/kotlin/de/axelcypher/pons/sender/browser/BrowserController.kt:186`,
`sender/src/main/kotlin/de/axelcypher/pons/sender/detect/VideoDetector.kt:147-150`

`VideoDetector.reset()` läuft nur in `onPageStarted`. Viele Video-Seiten (Mediatheken, auch
YouTube mobil) wechseln per `pushState`; dann kommt nur `doUpdateVisitedHistory`, die Kandidaten
der vorigen Ansicht bleiben, und weil bei gleichem Rang das *zuerst gesehene* gewinnt
(`thenBy { it.firstSeen }`), steht das alte Video als „(empfohlen)“ oben. Bei MSE-Playern ist
`currentSrc` ein `blob:` und wird verworfen, die Bestätigung durch das `<video>` hilft also
nicht. Ebenso bleibt `pagePosition` stehen und kann als `startMs` an YouTube gehen. Die Nutzerin
tippt auf den großen Knopf und der Fernseher spielt die vorige Folge. Derselbe Mechanismus lässt
ein zuerst geladenes Werbe-Manifest (Pre-Roll) vor dem Hauptvideo landen. Nachweis:
`Review03Test.Video der vorigen SPA-Ansicht bleibt an erster Stelle`.
Vorschlag: bei `doUpdateVisitedHistory` mit geänderter Adresse (ohne `isReload`) zurücksetzen oder
alte Kandidaten als veraltet markieren; bei gleichem Rang das zuletzt vom Element gemeldete bzw.
zuletzt gesehene Manifest bevorzugen (Master vor Varianten lässt sich auch über die Endung/den
Inhalt oder „nicht von einer Playlist referenziert“ halten).

### R1-M2 (Mittel): Laufzeitfehler des Keystores beim Laden bringen die App beim Start zum Absturz
`sender/src/main/kotlin/de/axelcypher/pons/sender/store/ReceiverStore.kt:73-85`,
`sender/src/main/kotlin/de/axelcypher/pons/sender/SenderApp.kt:52`

`load()` fängt `IOException`, `GeneralSecurityException`, `SerializationException` und
`IllegalArgumentException`, aber keine `RuntimeException`. `update()` fängt sie ausdrücklich, mit
dem Kommentar „Keystore meldet manche Fehler als ProviderException/IllegalStateException“. Beim
Laden ruft `KeystoreSealer.open` ebenfalls den Keystore (inkl. `generateKey()`, wenn der Alias
fehlt). Wirft er dort eine `ProviderException`, fliegt sie aus dem Konstruktor von `ReceiverStore`,
also aus `AppGraph` in `Application.onCreate`: Die App stürzt bei jedem Start ab, statt wie
dokumentiert mit leerer Liste zu beginnen. Nachweis: `Review03Test.Laufzeitfehler des Sealers beim
Laden wirft aus dem Konstruktor`. Vorschlag: auch in `load()` `RuntimeException` abfangen (wie in
`update()`), Test übernehmen.

### R1-M3 (Mittel): Teilen-Ziel für Links fehlt
`sender/src/main/AndroidManifest.xml:34-37`

Schritt-Datei Punkt 5: „Gilt auch für geteilte Links (Teilen-Ziel der App). Mit Test.“ Die
Activity hat nur `MAIN/LAUNCHER`; es gibt keinen `ACTION_SEND`-Filter (`text/plain`), keine
Auswertung von `EXTRA_TEXT` in `onCreate`/`onNewIntent` (bei `singleTask` nötig) und keinen Test.
Ein in der YouTube-App geteiltes Video lässt sich so nicht an den Fernseher geben; auch
`docs/sender.md` erwähnt das Teilen nicht. Vorschlag: Filter für `SEND` mit `text/plain`, die
erste http(s)-Adresse aus dem Text holen (reine Funktion mit JVM-Test), bei YouTube-ID direkt
`OpenYouTube` (Startzeit über `YouTubeLinks.startMs`), sonst die Seite im Browser öffnen.

### R1-N1 (Niedrig): Einige Bedienziele unter 56 dp, Doku sagt 64 dp
`sender/src/main/kotlin/de/axelcypher/pons/sender/ui/SenderUi.kt:387`, `:320`, `:328`;
`sender/src/main/kotlin/de/axelcypher/pons/sender/ui/HomeScreen.kt:106-107`;
`docs/sender.md:6`

Akzeptanzkriterium: Ziele ≥ 56 dp. Der Knopf „Fernseher“ in der oberen Leiste (der Weg zum
Koppeln und zur Auswahl) und die Dialogknöpfe „Abbrechen“, „OK“, „Speichern“, „Löschen“ sind
Material-`TextButton`s mit 40 dp Höhe (48 dp Mindest-Trefferfläche). `docs/sender.md` behauptet
„Alle Bedienelemente sind mindestens 64 dp hoch“. Vorschlag: `Modifier.heightIn(min = TouchTarget)`
bzw. `BigButton` verwenden.

### R1-N2 (Niedrig): Speichern nach dem Koppeln auf dem Hauptthread, Fehler ohne Hinweis
`sender/src/main/kotlin/de/axelcypher/pons/sender/cast/PairingController.kt:75`,
`sender/src/main/kotlin/de/axelcypher/pons/sender/SenderApp.kt:57`

`onPaired = receivers::add` läuft im Main-Scope (Keystore-Verschlüsselung und Dateischreiben auf
dem UI-Thread), und das Ergebnis `false` wird verworfen. `select`/`remove` laufen dagegen auf IO
und zeigen `Problems.SAVE_FAILED`. `docs/sender.md` („Speichern läuft im Hintergrund … ein Hinweis
erscheint“) stimmt für das Koppeln nicht. Vorschlag: `add` auf IO, Ergebnis im `PairingState`
melden.

### R1-N3 (Niedrig): Alte NSD-Auflösung kann nach `stop()` veraltete Adressen eintragen und hängen bleiben
`sender/src/main/kotlin/de/axelcypher/pons/sender/discovery/ReceiverDiscovery.kt:168`, `:172-174`, `:177`

Unter API 34: Ein laufendes `resolveService` meldet sich ggf. erst
nach `stop()`; `put()` prüft nicht, ob die Suche noch läuft, und trägt die Adresse wieder ein,
obwohl `stop()` sie gerade bewusst verworfen hat. Scheitert `resolveService` synchron
(`onFailure`), wird `resolving` zurückgesetzt, aber die übrige Warteschlange nicht weiter
abgearbeitet; weitere Fernseher werden erst beim nächsten `onServiceFound` aufgelöst. Vorschlag:
in `put()` unter `lock` auf `listener != null` prüfen; nach `onFailure` `drainLegacy` erneut
aufrufen.

### R1-N4 (Niedrig): Commit-Nachrichten enden nicht mit der `Co-Authored-By`-Zeile
Commits `0c8f214`, `b63769d`

CLAUDE.md: „Commits enden mit `Co-Authored-By: Claude <noreply@anthropic.com>`.“ Beide Commits
haben danach noch eine Zeile `Claude-Session: …`. Die Vorgabe des Repos geht vor; künftig die
Sitzungszeile weglassen oder vor die `Co-Authored-By`-Zeile setzen (am besten mit dem
Auftraggeber klären). Kein Umschreiben der Historie nötig.

### R1-N5 (Niedrig): YouTube-Startzeit ohne Rückfall auf `YouTubeLinks.startMs`
`sender/src/main/kotlin/de/axelcypher/pons/sender/ui/SenderUi.kt:137`

Schritt-Datei: „Startzeit aus der WebView, sonst `YouTubeLinks.startMs`“. Ohne gemeldete Position
geht `0` an den Fernseher, auch wenn die Adresse `?t=90` trägt. Die Entscheidung YouTube vs. `Play`
samt Startzeit liegt in der Compose-Funktion und ist nicht getestet. Vorschlag: kleine reine
Funktion (`CastDecision.forPage(url, candidates, pagePosition)`) mit JVM-Test.

### R1-N6 (Niedrig): Seitenwechsel mit Zeichen, die `java.net.URI` ablehnt, werden immer gesperrt
`sender/src/main/kotlin/de/axelcypher/pons/sender/browser/NavigationPolicy.kt:32`, `:50`

`decide()` sperrt, wenn `URI(target)` scheitert, noch vor der Prüfung von Geste und Weiterleitung.
Chromium lässt u. a. `|`, `^`, `{`, `}` und den Backtick in Query/Pfad unkodiert; ein getippter
Link wie `…/css?family=Roboto|Lato` tut dann nichts. Nachweis: `Review03Test.getippter Link mit
Pipe im Query wird gesperrt`. Vorschlag: Schema per `android.net.Uri`/String-Präfix prüfen und den
Host tolerant ermitteln (z. B. `URL` oder Rückfall auf ALLOW bei http(s) mit Geste).

### R1-N7 (Niedrig): Ende des Proxys nach Ruhefrist wird der Steuerung nicht gemeldet
`sender/src/main/kotlin/de/axelcypher/pons/sender/proxy/ProxyService.kt:84-85`

Nach 2 h ohne Anfrage schließt der Dienst den Server und setzt `ProxyHolder.server = null`; der
`CastController` steht weiter auf `PROXY`, ein „Weiter“ am Tablet führt dann zu einem Ladefehler
ohne passenden Hinweis. Außerdem kann diese Zuweisung in einem sehr engen Zeitfenster einen gerade
von `AndroidProxyHost.start` gesetzten neuen Server überschreiben (Vergleich auf den geprüften
Server fehlt). Vorschlag: nur nullen, wenn `ProxyHolder.server === server`; Ende über einen
Rückruf/Flow an den Controller melden.

## Eigene Tests (`review-tests/03-sender/`)

| Test | zeigt |
|---|---|
| `Video der vorigen SPA-Ansicht bleibt an erster Stelle` | R1-M1: ohne `reset()` bleibt das zuerst gesehene Manifest vorn |
| `Laufzeitfehler des Sealers beim Laden wirft aus dem Konstruktor` | R1-M2: `ProviderException` aus `Sealer.open` fliegt aus `ReceiverStore(...)` |
| `getippter Link mit Pipe im Query wird gesperrt` | R1-N6: `decide()` liefert `BLOCK` trotz Geste |

Alle drei bestehen am Stand `b63769d`, halten also den fehlerhaften Zustand fest. Bei der Behebung
die Erwartungen umdrehen und in `sender/src/test` übernehmen.

## Was für 8.5 fehlt

1. R1-M1 beheben (Zurücksetzen bzw. Altern der Kandidaten bei Navigation innerhalb der Seite,
   Rangfolge bei gleichem Rang überdenken) mit Test.
2. R1-M2 beheben (`RuntimeException` in `load()` abfangen) mit Test.
3. R1-M3 umsetzen: Teilen-Ziel mit YouTube-Weiche und Startzeit, als reine Funktion mit JVM-Test;
   dabei R1-N5 erledigen.
4. R1-N1 (Ziele ≥ 56 dp, Doku-Angabe korrigieren) und R1-N6 (tolerante Prüfung in
   `NavigationPolicy`) beheben.
5. Wünschenswert: R1-N2, R1-N3, R1-N7; R1-N4 für künftige Commits klären.
