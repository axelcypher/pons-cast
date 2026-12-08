# Review Schritt 01: Grundgerüst, Protokoll, Update, CI (Versuch 2)

- **Gegenstand:** Schritt `01-grundgeruest`, Commit `5742686` (Branch `claude/project-thread-rlu1eg`). Geprüft wird die Nachbesserung gegenüber `a8bce7b` (Versuch 1).
- **Reviewer:** Claude, high
- **Vorgehen:**
  - **Gelesen:**
    - die Schritt-Datei, `docs/reviews/README.md` und den Bericht zu Versuch 1
    - den Diff `a8bce7b..5742686` (15 Dateien)
    - `Validation.kt` im Bereich der URL-Prüfung
    - die Stellen in `docs/steps/02-receiver.md` und `03-sender.md`, an denen es um Befehle geht
  - **Gebaut und getestet** (eigener Worktree):
    - `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` ist grün (Exit 0). In `gradle.properties` ist der Configuration Cache an. Der Eintrag wird ohne Probleme gespeichert.
    - Unsigniert ergibt `:dist:assembleRelease :dist:bundleRelease` die Dateien `pons-cast-{receiver,sender}-0.0.0-1-unsigned.{apk,aab}`.
    - Mit einem Wegwerf-Keystore außerhalb des Repos entstehen `pons-cast-{receiver,sender}-0.0.0-1.{apk,aab}` ohne Anhang. `Sync` entfernt dabei die alten `-unsigned`-Dateien.
    - Im zusammengeführten Manifest beider Apps steht `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `targetSdk` ist 37.
  - **Eigene Probe:** `review-tests/src/ReviewProbe2.java` prüft Host-Grenzfälle gegen `Validation.requireUrl` und vergleicht mit `java.net.IDN.toASCII`. Dazu kommen 17 YouTube-Adressen gegen `YouTubeLinks.videoId`. Nach dem Entfernen des Worktrees liegt eine Kopie unter `/tmp/review-01b-tests/`.
  - **OkHttp-Verhalten:** Am Bytecode von OkHttp 4.12 (`RouteSelector`) geprüft, wie die Bibliothek Hosts auflöst.

## Kriterien

| Kriterium | Gewicht | Note | gewichtet |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 8.5 | 2.550 |
| Feature-Vollständigkeit | 20 % | 9.0 | 1.800 |
| Sicherheit | 15 % | 7.5 | 1.125 |
| Testqualität & Abdeckung | 15 % | 8.5 | 1.275 |
| Codequalität & Architektur | 10 % | 9.0 | 0.900 |
| Dokumentation | 10 % | 7.5 | 0.750 |
| **Gesamt** | 100 % | | **8.4** |

Rechnung: 0.30·8.5 + 0.20·9.0 + 0.15·7.5 + 0.15·8.5 + 0.10·9.0 + 0.10·7.5 = 2.550 + 1.800 + 1.125 + 1.275 + 0.900 + 0.750 = **8.40**

**Ergebnis: nicht bestanden** (Schwelle 8.5)

Die Nachbesserung ist sauber und fast vollständig. Zum Bestehen fehlt der Kern von R1-M2. Die Host-Prüfung lässt sich weiterhin umgehen, jetzt mit Unicode statt mit Prozentkodierung. Außerdem greift der neu vorgegebene Schutz für Schritt 02 genau beim naheliegenden Weg nicht: bei einer Weiterleitung auf eine IP-Adresse. Beides ist mit wenig Aufwand zu beheben, siehe unten.

## Status der Befunde aus Versuch 1

| Befund | Status | Begründung |
|---|---|---|
| R1-M1 Stille Updates ab Android 12 | **behoben** | Die Berechtigung ist in `update/src/main/AndroidManifest.xml:8-9` deklariert und kommt im zusammengeführten Manifest beider Apps an. `docs/update.md:52-60` nennt jetzt alle Bedingungen und dass ein Hintergrunddienst den Dialog nicht öffnen kann. `docs/install.md` verweist darauf. |
| R1-M2 URL-Prüfung umgehbar, Grenzen undokumentiert | **teilweise** | Die beiden Beispiele aus Versuch 1 werden abgelehnt und sind getestet. Die Grenzen sind in `docs/protocol.md:99-101` ehrlich beschrieben. Die Zeichenprüfung nutzt aber `isLetterOrDigit()`, und das lässt alle Unicode-Buchstaben und -Ziffern zu. Damit gibt es eine Umgehung derselben Art (R2-N1). Die als Ausgleich vorgegebene `Dns`-Prüfung für Schritt 02 sieht IP-Adressen nicht (R2-M1). |
| R1-N1 AAB ohne `-unsigned` | **behoben** | Der Anhang hängt jetzt an `ponsSigning` (`dist/build.gradle.kts:8`, `14-19`). Unsigniert und signiert nachgeprüft, der Configuration Cache ist unproblematisch. |
| R1-N2 Fehlermodell des Senders | **behoben** | Die KDoc in `SenderClient.kt:30-33` und `docs/protocol.md:64-68` nennen jetzt Klartextfehler als fälschbare Hinweise und dass Netzfehler unverändert durchlaufen. |
| R1-N3 Testlücken | **teilweise** (bewusst) | `SenderClientTest` deckt einen falschen Beweis des Empfängers, einen ausgetauschten Schlüssel und gleichzeitige Bestätigungen mit einer PIN ab. Der parallele Replay-Fall aus der Probe von Versuch 1 ist nicht übernommen (gering). Die Android-Seite von `update` hat weiter keine Tests. Das ist bekannt und allein kein Hindernis für 8.5: Die Logik für Auswahl und Download ist per JVM getestet, und die Android-Klassen sind dünn. Es sollte aber spätestens mit Schritt 02 nachgezogen werden. |
| R1-N4 Neustart nach dem Update | **behoben** | `docs/update.md:58-60` und `docs/steps/02-receiver.md`, Punkt 9 (Receiver für `ACTION_MY_PACKAGE_REPLACED`). |
| R1-N5 Steuerzeichen in Headern | **behoben** | Die Prüfung lautet jetzt `isISOControl() && != '\t'` (`Validation.kt:141`). Tests für `\u0001`, `\u007f` und Tab sind da. |

## Prüfung des neuen Befehls `OpenYouTube`

- **Protokoll:** `@SerialName("youtube")` mit `videoId` und `startMs`. Die Serialisierung ist getestet.
- **Prüfung beim Empfänger:** `Validation.requireValid` verlangt eine Kennung nach `^[A-Za-z0-9_-]{11}$` und `startMs` im erlaubten Bereich (`Validation.kt:44-47`). Die Kennung kann also gefahrlos in eine Intent-URI eingesetzt werden. Das ist korrekt.
- **`YouTubeLinks.videoId`, korrekt erkannt:**
  - `watch?v=` auch mit anderen Parametern davor oder danach
  - `youtu.be/…`, auch mit `/` am Ende und `?si=`
  - `/shorts/`, `/embed/`, `/live/` und `/v/`
  - `m.`-, `music.`- und `nocookie`-Hosts, Port 443, Großschreibung und Punkt am Ende
- **Richtig abgelehnt:**
  - fremde Hosts wie `notyoutube.com` und `youtube.com.example.org`
  - andere Schemata
  - zu kurze oder prozentkodierte Kennungen
- **Ohne Kennung bleiben:** Adressen mit unkodierten Zeichen wie `|` oder Leerzeichen (`URISyntaxException`) und Sonderformen wie `attribution_link`. Das ist unkritisch; dann bleibt eben der normale Weg.
- **Zu strenge Prüfung:** Echte Video-Adressen werden nicht fälschlich abgelehnt.
- **Tests:** `YouTubeLinksTest` deckt die gängigen Formen und Gegenbeispiele ab und reicht aus.
- **Lücken:** siehe R2-N2 (Doku für 02 und 03) und R2-N3 (Startzeit).

## Neue Befunde

### R2-M1 – Mittel – Die `Dns`-Vorgabe für Schritt 02 greift bei IP-Adressen nicht, auch nicht nach Weiterleitungen

**Fundstellen:** `docs/steps/02-receiver.md:41-42`, `docs/protocol.md:99-101`

**Vorgabe in der Doku:** „Ein eigener OkHttp-`Dns` lehnt aufgelöste Loopback- und Any-Adressen ab (gilt auch nach Weiterleitungen …)“.

**Tatsächliches Verhalten von OkHttp:** OkHttp fragt den `Dns` nur für Namen. Für Hosts, die sich als IP-Adresse lesen lassen, ruft `RouteSelector` direkt `InetAddress.getByName` auf. Das zeigt der Bytecode von 4.12: zuerst `Util.canParseAsIpAddress`, dann `InetAddress.getByName`, erst danach `Dns.lookup`.

**Folge:** Eine fremde Seite liefert eine gültige `https`-Adresse, deren Server mit `302 Location: http://127.0.0.1:<port>/` antwortet. Diese Weiterleitung geht am `Dns` vorbei. Der Player fragt dann einen Dienst des Fernsehers auf Loopback an, samt der gesetzten Header wie `Cookie`. Genau diesen Weg sollte die Vorgabe schließen. Dasselbe gilt für R2-N1: OkHttp macht aus dem Host ein IP-Literal, und der `Dns` sieht es nicht.

**Behebung:** Die Vorgabe in Schritt 02 so fassen, dass die tatsächliche Zieladresse jeder Verbindung geprüft wird. Möglich sind:
- eine eigene `SocketFactory`, die in `connect()` die Adresse prüft,
- ein Network-Interceptor, der `chain.connection()?.route()?.socketAddress?.address` vor dem Senden prüft,
- oder `followRedirects(false)` mit eigener Weiterleitung, die jede Stufe erneut mit `Validation.requireUrl` prüft, zusätzlich zum `Dns`.

Die Formulierung in `docs/protocol.md:100-101` entsprechend anpassen.

### R2-N1 – Niedrig – Host-Prüfung lässt sich mit Unicode-Zeichen umgehen

**Fundstelle:** `protocol/src/main/kotlin/de/axelcypher/pons/protocol/Validation.kt:83-87` (zusammen mit `NUMERIC_LABEL` in Zeile 24)

`isLetterOrDigit()` lässt Unicode zu. Die IDNA-Abbildung (`java.net.IDN.toASCII`, OkHttp, WHATWG) bildet Vollbreiten-Zeichen auf ASCII ab. In der Probe nachgewiesen:

| Adresse | Validation | IDNA-Ergebnis |
|---|---|---|
| `http://127.0.0.１/` (Vollbreiten-Ziffer im letzten Teil) | ok | `127.0.0.1` |
| `http://ｌｏｃａｌｈｏｓｔ/` | ok | `localhost` |
| `http://１２７.0.0.1/` | abgelehnt (nur zufällig, über die Prüfung der IP-Schreibweise) | – |

`docs/protocol.md:97-98` („nur Buchstaben, Ziffern …“) liest sich, als wäre das geschlossen. Die Empfehlung aus Versuch 1 lautete ASCII (`[A-Za-z0-9.-]`).

Niedrig nur deshalb, weil in Schritt 01 kein Player existiert und die Prüfung als Schutz in der Tiefe beschrieben ist. Zusammen mit R2-M1 bleibt der Weg aber offen.

**Behebung:** Den Host vor allen Prüfungen mit `IDN.toASCII(host, 0)` normalisieren (gibt es ab API 9; bei `IllegalArgumentException` ablehnen). Danach nur `[a-z0-9._-]` zulassen. Damit bleiben Umlaut-Domains erlaubt. Tests für die beiden Adressen oben ergänzen.

### R2-N2 – Niedrig – `youtube` fehlt in den Schritt-Dateien 02 und 03

**Fundstellen:**
- `docs/steps/02-receiver.md:46-47` (Punkt 6 zählt `Play` … `GetStatus` auf, ohne `OpenYouTube`)
- `docs/steps/03-sender.md:41` (nur `Command.Play`)

Zum Akzeptanzkriterium „Doku vollständig für 02 und 03“ gehört der neue Befehl. Beschrieben ist er nur in `docs/protocol.md:81-85`.

**In Schritt 02 fehlen:**
- das Ziel: YouTube-App des Fernsehers, z. B. `com.google.android.youtube.tv` mit `ACTION_VIEW` auf die Watch-Adresse
- der Umgang mit fehlender App: `ActivityNotFoundException` → `UNSUPPORTED`, oder `<queries>` wegen der Paketsichtbarkeit ab API 30
- dass der eigene Player vorher stoppt
- dass der Start aus dem Dienst `SYSTEM_ALERT_WINDOW` braucht
- ein Test in der Befehls-Abbildung

**In Schritt 03 fehlt:** dass der Sender Links mit `YouTubeLinks.videoId` erkennt und dann `OpenYouTube` statt `Play` schickt, samt Test.

Ein frischer Agent könnte den Wunsch des Nutzers sonst übersehen. Beim Sender erzwingt der Compiler nichts.

### R2-N3 – Niedrig – Startzeit aus dem Link wird nicht übernommen

**Fundstelle:** `protocol/src/main/kotlin/de/axelcypher/pons/protocol/YouTubeLinks.kt:21-40`

`OpenYouTube` hat `startMs`, aber `videoId()` liefert nur die Kennung. `t=42`, `t=1m2s` und `start=` aus geteilten Links gehen verloren, und der Sender müsste die Startzeit selbst parsen.

**Behebung:** Entweder eine Funktion `startMs(url)` bzw. einen Rückgabewert mit Kennung und Start anbieten, oder in `docs/protocol.md` bzw. Schritt 03 festhalten, dass die Startzeit bewusst entfällt.

## Was für 8.5 fehlt

1. **R2-M1:** Die Vorgabe in `docs/steps/02-receiver.md` (und der Satz in `docs/protocol.md`) muss die tatsächliche Zieladresse jeder Verbindung prüfen, auch bei IP-Adressen und nach Weiterleitungen, nicht nur per `Dns`.
2. **R2-N1:** Den Host vor der Prüfung per IDNA nach ASCII normalisieren und dann nur ASCII zulassen. Tests für `http://127.0.0.１/` und `http://ｌｏｃａｌｈｏｓｔ/`.
3. **Empfohlen, im selben Zug:**
   - R2-N2: `youtube` in den Schritten 02 und 03 als Aufgabe mit Test aufnehmen.
   - R2-N3: Startzeit übernehmen oder den Verzicht dokumentieren.

R1-N3 Teil 2 (Android-Seite von `update` ohne Robolectric-Tests) bleibt als Niedrig offen. Für sich allein steht das 8.5 nicht im Weg.
