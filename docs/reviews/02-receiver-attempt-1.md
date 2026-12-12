# Review 02-receiver, Versuch 1

## 1. Gegenstand

- **Schritt:** `02-receiver` (Empfänger-App für den Fernseher), Commit `fc9f3d2` auf dem Branch `claude/project-thread-cpy5c3`. Grundlage für den Vergleich: `e4546f7`.
- **Reviewer:** Claude, high
- **Vorgehen:**
  - Eigener Worktree `/tmp/review-02`.
  - Gelesen: Schritt-Datei, `git diff e4546f7 fc9f3d2`, `docs/receiver.md`, die Änderungen an `architecture.md`, `install.md` und `plan.md`, Abschnitt „Einbindung“ in `protocol.md`, `update.md`, `docs/reviews/README.md`.
  - Gezielt nachgelesen: `ReceiverEngine.kt`, `ReplayGuard.kt`, `Commands.kt`, `Validation.kt` (erlaubte Header), `Updater.kt` und `ApkInstaller.install`.
  - Gebaut und getestet mit `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug`: grün. Lint meldet für `receiver` „No issues found“. Im Empfänger laufen 54 Tests, keiner übersprungen; auch der Weiterleitungstest lief und wurde nicht per `Assume` übersprungen.
  - Zwei eigene Review-Tests über echte Sockets bzw. die Engine (siehe unten). Beide bestätigen den Befund, für den sie geschrieben sind.
  - Den Android-Teil (Dienst, Activities, NSD, ExoPlayer, Keystore) habe ich nur gelesen; ein Gerät oder Emulator stand nicht zur Verfügung.

## 2. Bewertung

| Kriterium | Gewicht | Note | gewichtet |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 8.5 | 2.550 |
| Feature-Vollständigkeit | 20 % | 9.0 | 1.800 |
| Sicherheit | 15 % | 8.5 | 1.275 |
| Testqualität & Abdeckung | 15 % | 8.0 | 1.200 |
| Codequalität & Architektur | 10 % | 9.0 | 0.900 |
| Dokumentation | 10 % | 8.5 | 0.850 |
| **Gesamt** | | | **8.575 ≈ 8.6** |

**Ergebnis: bestanden.** Die Schwelle für diesen Versuch ist laut Auftraggeber 7; auch die reguläre Schwelle von 8.5 ist erreicht.

**Begründung in Kürze:**

- **HTTP-Server:** sauber gebaut.
  - Grenzen für Kopf und Körper werden vor dem Lesen geprüft.
  - Lese-Timeout und Frist für die ganze Anfrage über `DeadlineInput`.
  - Feste Zahl von Plätzen über Semaphore und festen Thread-Pool, Absage mit 429 auf dem Accept-Thread.
  - Gefaltete Kopfzeilen, `Transfer-Encoding` und widersprüchliche `Content-Length` werden abgelehnt.
  - Ausnahmen im Handler werden 500 ohne Details.
- **Threading:** schlüssig.
  - ExoPlayer wird nur im Main-Thread bedient.
  - Server-Threads warten über `FutureTask` mit 5 s Timeout. Ein abgelaufener Auftrag wird verworfen, wenn er noch nicht lief.
  - Der Speicher ist synchronisiert, die Engine `@Volatile`.
- **Sitzungen:** Die Sitzungsnummer verhindert, dass eine alte Activity eine neue Wiedergabe beendet.
- **Adresssperre:** greift in zwei Stufen.
  - `SafeDns` filtert aufgelöste Adressen.
  - Ein Network-Interceptor prüft die tatsächliche Zieladresse, auch nach Weiterleitungen und bei IP-Literalen; das belegt ein Test.
  - Das Cookie geht nur an den Host der Video-Adresse und seine Subdomains.
- **Dienst und Start:** Dienst-Typ `connectedDevice` mit Begründung, dazu die nötige Netz-Berechtigung. Start bei `BOOT_COMPLETED` und `MY_PACKAGE_REPLACED`.
- **Update:** nur, wenn nichts läuft und der Player zu ist.
- **Abzüge:**
  - Nach der Antwort kann ein Client einen Platz beliebig lange belegen (R1-M1).
  - Kleinere Lücken bei Replay-Schutz, Oberfläche und Update-Fenster.
  - Keine Tests für den Android-Teil.

## 3. Status früherer Befunde

Erster Versuch. Aus Schritt 01 ist der offene Punkt R1-N3 Teil 2 noch offen: keine Tests für die Android-Seite von `update`, laut `docs/reviews/README.md` „mit Schritt 02 nachziehen“. Siehe R1-N5.

## 4. Befunde

### R1-M1 (Mittel): `drain()` umgeht die Frist für die Anfrage, ein Client hält einen Platz stundenlang

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/server/HttpServer.kt:164`, `:187-202`, `:216-217`
- **Problem:** Nach jeder Antwort, auch nach 400 oder 413, liest `drain()` bis zu 128 KiB. Dabei gelten 500 ms je Lesevorgang, aber keine Gesamtfrist.
  - Ein Client, der nach der Antwort etwa alle 400 ms ein Byte schickt, hält den Platz bis zu 128 Ki × 0,5 s, also rund 18 Stunden.
  - Damit gilt die zugesicherte Grenze „20 s für die ganze Anfrage“ (`docs/receiver.md:44`) nicht.
  - Acht solche Verbindungen machen den Fernseher dauerhaft unerreichbar. Normale Befehle bekommen dann sofort 429.
- **Beleg:** Review-Test `Platz bleibt nach der Antwort ueber die Frist hinaus belegt`. Eingestellt sind `maxConnections = 1` und eine Frist von 1 s. Nach 3 s Tröpfeln bekommt eine zweite Verbindung noch immer 429.
- **Vorschlag:**
  - `drain()` eine feste Gesamtfrist geben (z. B. 1 s ab der Antwort, wie in `DeadlineInput`), oder nur leeren, wenn wirklich ein Körper ungelesen blieb (413).
  - Den Review-Test in `HttpServerTest` übernehmen, mit umgekehrter Erwartung (200 nach Ablauf der Frist).

### R1-N1 (Niedrig): Umbenennen setzt den Schutz vor Wiederholung zurück

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/ReceiverRuntime.kt:111-119` (Z. 114 `engine = newEngine()`)
- **Problem:** `rename()` legt eine neue `ReceiverEngine` an und damit einen leeren `ReplayGuard`. Ein mitgeschnittener Befehl wird innerhalb des Zeitfensters (`CLOCK_SKEW_MS` = 120 s) von der neuen Engine erneut ausgeführt.
  - Das Protokoll nimmt zwar hin, dass der Replay-Schutz nur im Speicher lebt (Prozessneustart).
  - Hier löst aber eine gewöhnliche Bedienhandlung den Rücksetzer aus, und das ist nirgends dokumentiert.
- **Beleg:** Review-Test `neue Engine nach Umbenennen nimmt mitgeschnittenen Befehl erneut an`. Die alte Engine lehnt die Wiederholung ab, die neue antwortet mit 200.
- **Vorschlag:** Die Engine behalten und den Namen veränderlich machen, etwa `ReceiverIdentity` mit Namensquelle. Das ist eine Protokolländerung und braucht nach den Regeln der Schritt-Datei einen eigenen PR. Bis dahin die Grenze in `docs/receiver.md` unter „Annahmen und Grenzen“ nennen.

### R1-N2 (Niedrig): Hinweis „Gekoppelt mit …“ ist praktisch nie zu sehen

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/ui/HomeScreen.kt:193`, `:211`; `ReceiverRuntime.kt:134-136`
- **Problem:** Die Engine schließt das Kopplungsfenster sofort nach Erfolg. `refreshPairing()` setzt `pairingFlow` dann spätestens nach 1 s auf `null`, und `PairingPanel` mit dem Erfolgstext verschwindet. Die Doku verspricht „Hinweis nach Erfolg“ (`docs/receiver.md:102`).
- **Vorschlag:** Den Erfolg getrennt merken, z. B. `lastPaired` mit Zeitstempel, und einige Sekunden auf dem Startbildschirm zeigen. Dasselbe gilt für „zu viele falsche PINs“: Dort verschwindet das Fenster bisher kommentarlos.

### R1-N3 (Niedrig): Bei Pause bleibt der Bildschirm unbegrenzt an

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/PlayerActivity.kt:66`, `:181`
- **Problem:** `FLAG_KEEP_SCREEN_ON` gilt auch im Zustand PAUSED, und die Leiste steht dann dauerhaft. Für Ende (10 s) und Fehler (30 s) gibt es eine Begrenzung, für Pause nicht. Auf OLED-Fernsehern drohen Einbrennen und unnötiger Strombedarf.
- **Vorschlag:** Bei PAUSED nach einigen Minuten `FLAG_KEEP_SCREEN_ON` zurücknehmen oder den Player schließen, und das in `docs/receiver.md` beschreiben.

### R1-N4 (Niedrig): Fenster zwischen Leerlaufprüfung und Installation

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/ReceiverRuntime.kt:170-173`
- **Problem:** `waitUntilIdle()` prüft im Main-Thread. Danach kopiert `updater.install(apk)` die APK auf `Dispatchers.IO` in die Installer-Sitzung, was bei mehreren MB einige Sekunden dauert, und committet erst dann. Ein `play` in diesem Fenster wird vom Update-Neustart abgebrochen.
- **Vorschlag:** Klein und hinnehmbar. Entweder unmittelbar vor dem Commit noch einmal prüfen (bräuchte einen Haken im Modul `update`, also eigener PR), oder das Restfenster in `docs/receiver.md` nennen.

### R1-N5 (Niedrig): Android-Teil ohne Tests, offener Punkt aus Schritt 01 nicht nachgezogen

- **Ort:**
  - `ExoPlaybackController.kt:60-153` (Sitzungen, `outcome`, `onPlayerHidden`)
  - `Platform.kt:222-237` (`LooperMainThread`)
  - `ReceiverRuntime.runUpdate`
  - Modul `update` (R1-N3 Teil 2 aus Schritt 01)
- **Problem:** Die reine Logik ist gut abgedeckt: Server über echte Sockets, Ende-zu-Ende-Kopplung, Weiterleitung auf `127.0.0.1`, Befehls-Abbildung mit Attrappe, Speicher. Ungetestet bleibt dagegen genau der Teil mit den meisten Zustandsübergängen:
  - Sitzungslogik zwischen Controller und Activity
  - Verwerfen eines abgelaufenen Main-Thread-Auftrags
  - Update-Ablauf mit Wartephasen
  - Android-Seite von `update`, die laut Review-README mit Schritt 02 nachgezogen werden sollte
- **Vorschlag:**
  - `runUpdate` über eine kleine Schnittstelle für Updater und Zustand testbar machen.
  - `LooperMainThread` über einen `Executor` abstrahieren.
  - Für Controller und `update` Robolectric oder eine dünne Abstraktion einsetzen, oder den Punkt ausdrücklich in `plan.md` und unter „Offene Punkte“ verschieben.

### R1-N6 (Niedrig): Player-Start ab Android 15 und stille Blockade

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/playback/ExoPlaybackController.kt:176-185`; `PlaybackRules.kt:132`
- **Problem:** Ab Android 15 (targetSdk 35+) reicht die Overlay-Freigabe allein für einen Activity-Start aus dem Hintergrund nicht mehr; nach meinem Kenntnisstand verlangt das System zusätzlich ein sichtbares Overlay-Fenster der App. Blockiert das System den Start, wirft `startActivity` nichts.
  - `play` meldet dann `LOADING`, der Ton läuft ohne Bild und ohne Möglichkeit, am Fernseher zu stoppen.
  - Für das Zielgerät (Android 12) ist das ohne Folgen, für neuere Fernseher nicht.
- **Vorschlag:** Die Grenze in `docs/receiver.md` nennen. Wenn die `PlayerActivity` binnen weniger Sekunden nicht sichtbar wird (`playerVisible`), die Sitzung beenden und in `status` eine Meldung setzen.

### R1-N7 (Niedrig): Speicher bei Keystore-Fehlern und Entfernen im Main-Thread

- **Ort:** `receiver/src/main/kotlin/de/axelcypher/pons/receiver/store/FileSenderStore.kt:102-109`; `Platform.kt:261-273`; `MainActivity.kt:48`
- **Problem:**
  - Scheitert `unwrap` beim Laden auch nur vorübergehend (Keystore beim Start nicht bereit), fallen alle Einträge im Speicher weg. Das nächste `save` schreibt die Datei ohne sie, die Kopplungen sind dann endgültig verloren.
  - Liefert `getKey` vorübergehend `null`, erzeugt `loadOrCreate` unter demselben Alias einen neuen Schlüssel.
  - `removeSender` ruft `store.remove()` im Main-Thread ohne `try`. Scheitert das Speichern, wirft `persist()` eine `IOException` und die App stürzt ab.
- **Vorschlag:**
  - Einträge, die sich nicht öffnen lassen, roh in der Datei behalten, statt sie beim nächsten Schreiben zu verwerfen.
  - Einen neuen Schlüssel nur erzeugen, wenn `containsAlias` falsch ist.
  - `remove` in der Oberfläche abfangen und einen Hinweis zeigen.

### R1-N8 (Niedrig): Kleinere Abweichungen zwischen Doku und Verhalten

- **Ort:** `docs/receiver.md:90`; `PlaybackCommandHandler.kt:86-91`; `ExoPlaybackController.kt:127`
- **Problem:** Laut Doku liefern Steuerbefehle ohne geladenes Video `IDLE`. Nachdem der Player sich nach Ende oder Fehler geschlossen hat, liefern `pause`, `resume` und `seek` aber den gemerkten Zustand ENDED bzw. ERROR (`outcome`), ohne etwas zu tun.
- **Vorschlag:** Die Doku angleichen, z. B. „ohne Player liefern sie den letzten Stand (IDLE, ENDED oder ERROR)“, oder `whenLoaded` auf `playerFlow != null` prüfen lassen.

## 5. Was für 8.5 fehlt

Keine Punkte offen, die Prüfung ist mit 8.6 bestanden.

Empfohlen vor dem Merge: R1-M1 beheben (Gesamtfrist für `drain()`) und den Review-Test übernehmen; der Befund betrifft die zugesicherte Robustheit des Servers. R1-N1 und R1-N5 entweder beheben oder als offene Punkte in `docs/plan.md` und `docs/reviews/README.md` eintragen. Der Rest sind Kleinigkeiten.

---

Review-Tests liegen im Worktree unter `/tmp/review-02/review-tests/02-receiver-attempt-1/ReviewHttpServerTest.kt` (Paket `de.axelcypher.pons.receiver.server`, braucht `FakePlayback` und `DirectMainThread` aus `receiver/src/test`). Ich habe sie zum Ausführen kurz nach `receiver/src/test/kotlin/de/axelcypher/pons/receiver/server/` kopiert, die Kopie danach wieder entfernt. Beide Tests liefen grün und bestätigen damit R1-M1 und R1-N1.
