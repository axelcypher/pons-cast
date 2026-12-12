# Review Schritt 01: Grundgerüst, Protokoll, Update, CI (Versuch 3)

- **Gegenstand:** Schritt `01-grundgeruest`, Commit `7075c07` (Branch `claude/project-thread-rlu1eg`). Geprüft wird die Nachbesserung gegenüber `5742686` (Versuch 2).
- **Reviewer:** Claude, high
- **Vorgehen:**
  - **Gelesen:**
    - `docs/reviews/README.md` und der Bericht zu Versuch 2
    - der Diff `5742686..7075c07`: `Validation.kt`, `YouTubeLinks.kt`, die beiden Testdateien, `docs/protocol.md` und die Schritt-Dateien 02 und 03
    - `Validation.requireUrl`, `normalizedHost` und `hostOf` ganz
  - **Gebaut und getestet** (eigener Worktree): `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` ist grün (Exit 0). `:protocol` hat 38 Tests, davon 0 fehlgeschlagen.
  - **Eigene Proben:** `review-tests/src/ReviewProbe3.java` und `ReviewProbe3b.java`. Eine Kopie liegt nach dem Entfernen des Worktrees unter `/tmp/review-01c-tests/`.
    - Die Proben prüfen 43 Hosts gegen `Validation.requireUrl`: echte Adressen und Umgehungsversuche.
    - Zum Vergleich stehen daneben `java.net.IDN.toASCII(host, 0)`, ICU4J 74.2 und die von OkHttp 4.12.0 und 5.1.0 geparsten Hosts. ICU4J nutzt `IDNA.convertIDNToASCII`, denselben Code, an den Android `java.net.IDN` weitergibt.
    - Dazu kommen 27 Eingaben für `YouTubeLinks.startMs`.

## Kriterien

| Kriterium | Gewicht | Note | gewichtet |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 9.0 | 2.700 |
| Feature-Vollständigkeit | 20 % | 9.5 | 1.900 |
| Sicherheit | 15 % | 8.5 | 1.275 |
| Testqualität & Abdeckung | 15 % | 8.5 | 1.275 |
| Codequalität & Architektur | 10 % | 9.0 | 0.900 |
| Dokumentation | 10 % | 9.0 | 0.900 |
| **Gesamt** | 100 % | | **8.95** |

Rechnung: 0.30·9.0 + 0.20·9.5 + 0.15·8.5 + 0.15·8.5 + 0.10·9.0 + 0.10·9.0 = 2.700 + 1.900 + 1.275 + 1.275 + 0.900 + 0.900 = **8.95**

**Ergebnis: bestanden** (Schwelle 8.5)

Alle Punkte aus „Was für 8.5 fehlt“ in Versuch 2 sind umgesetzt, auch die beiden empfohlenen.

Die IDNA-Normalisierung lehnt keine echte Adresse fälschlich ab. JDK und ICU, also die Android-Seite, liefern in allen Proben identische Ergebnisse.

Übrig bleibt eine Lücke derselben Art wie R2-N1, aber nur, falls Schritt 02 OkHttp 5 einsetzt (R3-N1). Sie wird durch die neue Prüfung der tatsächlichen Zieladresse in Schritt 02 ohnehin abgefangen und ist daher Niedrig.

## Status der Befunde aus Versuch 2

| Befund | Status | Begründung |
|---|---|---|
| R2-M1 `Dns`-Vorgabe greift nicht bei IP-Adressen und Weiterleitungen | **behoben** | `docs/steps/02-receiver.md:41-47` verlangt jetzt die Prüfung der tatsächlichen Zieladresse jeder Verbindung, bevor Header gesendet werden. Dafür nennt die Datei zwei Wege: einen Network-Interceptor über `chain.connection()?.route()?.socketAddress?.address` oder eine eigene `SocketFactory`. Abgelehnt werden Loopback-, Any- und Link-Local-Adressen und die eigenen Schnittstellen-Adressen des TV. Das ist jetzt auch für die eigene LAN-Adresse geschlossen. Vorgeschrieben ist ein Test mit einer Weiterleitung auf `127.0.0.1`. `docs/protocol.md:101-105` erklärt, warum ein `Dns` allein nicht reicht. Ein Network-Interceptor läuft für jede Stufe einer Weiterleitung und nach dem Verbindungsaufbau, aber vor dem Senden der Header. Der Ansatz trägt also. |
| R2-N1 Umgehung der Host-Prüfung mit Unicode | **behoben** | `Validation.kt:101-115` normalisiert mit `IDN.toASCII(raw, 0)`. Danach ist nur `[a-z0-9._-]` erlaubt. **Abgelehnt** werden in der Probe: Vollbreiten-Ziffern und -Buchstaben, `。`/`．`/`﹒`/`․` als Trenner, `①`, `¹`, `𝟏`, `ⓛⓞⓒⓐⓛⓗⓞⓢⓣ`, weiche Trennung und Breite null in `localhost`, `x.ｌｏｃａｌｈｏｓｔ`, `0.0.0.０` und `%EF%BC%91`. Zeichen nach Unicode 3.2 (z. B. `🯱`) lehnt IDNA2003 als nicht zugewiesen ab, und damit auch die Prüfung. Das ist die sichere Richtung. **Weiter erlaubt** sind echte Adressen: Umlaute, `例え.jp`, `пример.рф`, `straße.de`, `☃.net`, `_` im Namen, Userinfo mit Port, IPv6-Literale und Labels mit 63 Zeichen. **Nebenwirkungen:** Emoji-Domains und Labels über 63 Zeichen werden abgelehnt. Das tun JDK, ICU und OkHttp 4.12 ebenfalls. Tests in `ValidationTest.kt:51-54`. Restfall siehe R3-N1. |
| R2-N2 `youtube` fehlt in 02 und 03 | **behoben** | **02** (`docs/steps/02-receiver.md:52-57`): Player stoppen, `ACTION_VIEW` mit bevorzugtem Paket, `<queries>`, `ActivityNotFoundException` → `UNSUPPORTED`, `SYSTEM_ALERT_WINDOW`, Test mit einem Fake-Starter. **03** (`docs/steps/03-sender.md:44-47`): `videoId`/`startMs`, Teilen-Ziel, Test. Kleine Unschärfe siehe R3-N2. |
| R2-N3 Startzeit aus dem Link | **behoben** | `YouTubeLinks.startMs` (`YouTubeLinks.kt:46-62`) liest `t=`, `start=` und `#t=`. **Richtig:** `42`, `42s`, `1m`, `1h`, `1m2s`, `2h3s`, `1h2m3s`, `si=…&t=30`, `#t=1m`. **Mit 0 abgelehnt:** `s`, `m`, `h`, `1hm`, `42.5`, `-5`, `+5`, `1:02`, leer, ohne `=`, prozentkodiert. Übergroße Werte werden auf `MAX_POSITION_MS` begrenzt, ein Überlauf ist durch die begrenzte Stellenzahl ausgeschlossen. Großschreibung wie `1M2S` ergibt 0. Das ist unkritisch, YouTube erzeugt das nicht. Dokumentiert in `docs/protocol.md:83-84`, Tests in `YouTubeLinksTest`. |
| R1-N3 Teil 2 Android-Seite von `update` ohne Tests | **offen** (bewusst) | Unverändert, Niedrig. Für sich kein Hindernis für 8.5, sollte aber spätestens mit Schritt 02 nachgezogen werden. Auch der parallele Replay-Fall aus Versuch 1 fehlt weiterhin (gering). |

## Neue Befunde

### R3-N1 – Niedrig – Punycode-Labels, die zu reinem ASCII dekodieren, umgehen die Prüfung, wenn der Player OkHttp 5 nutzt

**Fundstelle:** `protocol/src/main/kotlin/de/axelcypher/pons/protocol/Validation.kt:106-111`, zusammen mit `docs/protocol.md:98-100`

`IDN.toASCII` lässt reine ASCII-Labels unverändert, auch ungültige `xn--`-Labels. OkHttp 5.x bildet Hosts nach UTS 46 ab und dekodiert solche Labels zu ASCII. OkHttp 4.12 lässt sie stehen. Nachgewiesen in `ReviewProbe3b`:

| Adresse | Validation | OkHttp 4.12 | OkHttp 5.1 |
|---|---|---|---|
| `http://xn--localhost-/` | ok | `xn--localhost-` | `localhost` |
| `http://127.0.0.xn--1-/` | ok | `127.0.0.xn--1-` | `127.0.0.1` |
| `http://xn--0-.xn--0-.xn--0-.xn--0-/` | ok | unverändert | `0.0.0.0` |
| `http://x.xn--localhost-/` | ok | unverändert | `x.localhost` |

Schritt 02 legt die OkHttp-Version nicht fest („aktuelle stabile Version nachschlagen“). Die neue Prüfung der Zieladresse (R2-M1) fängt den Fall beim Verbindungsaufbau ab. Deshalb ist der Befund nur Niedrig. Der Satz in der Doku, der Host werde „in der Form, die Netzwerkbibliotheken tatsächlich ansprechen“ geprüft (KDoc `Validation.kt:95`), stimmt für diesen Fall aber nicht.

**Behebung:**
- Labels, die mit `xn--` beginnen, nur zulassen, wenn `IDN.toUnicode(label, 0)` sie tatsächlich in Nicht-ASCII umwandelt. Sonst ablehnen.
- Tests für die vier Adressen oben ergänzen.

### R3-N2 – Niedrig – Ersatzweg „sonst ohne Paket“ widerspricht `UNSUPPORTED`

**Fundstelle:** `docs/steps/02-receiver.md:53-55`

Ohne die YouTube-App löst ein `ACTION_VIEW` auf die `https`-Adresse ohne Paket meist einen Browser oder eine Auswahl aus. `ActivityNotFoundException` und damit `Failed(UNSUPPORTED)` gibt es dann nur, wenn gar nichts die Adresse öffnen kann. Die Doku verspricht in `docs/protocol.md:86-87` aber `UNSUPPORTED`, wenn die App fehlt.

**Behebung:** Einen der beiden Wege festlegen:
- nur die bekannten YouTube-Pakete (`com.google.android.youtube.tv`, `com.google.android.youtube`) versuchen und sonst `UNSUPPORTED` melden,
- oder den Browser als gewollten Ersatz in `protocol.md` nennen.

Nebenbei: Bei `startMs = 0` den Parameter `&t=` weglassen.

## Was für 8.5 fehlt

Keine Punkte offen.

Empfohlen, spätestens mit Schritt 02:
- R3-N1: ungültige bzw. reine ASCII-`xn--`-Labels ablehnen, mit Tests.
- R3-N2: das Verhalten bei fehlender YouTube-App eindeutig festlegen.
- R1-N3 Teil 2: Robolectric-Tests für die Android-Seite von `update`.
