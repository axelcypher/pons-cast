# Review Schritt 01 – Grundgerüst, Protokoll, Update, CI (Versuch 1)

- **Gegenstand:** Schritt `01-grundgeruest`, Commit `a8bce7b9ae51fcc3889e153290888a8f76933a64` (Branch `claude/project-thread-rlu1eg`, Basis `origin/dev`)
- **Reviewer:** Claude, high
- **Vorgehen:**
  - **Gelesen:** Schritt-Datei, `docs/reviews/README.md`, `CLAUDE.md` und der Diff (`origin/dev...HEAD`, 79 Dateien). Dazu die Doku-Dateien `architecture`, `protocol`, `update`, `releasing`, `secrets` und `install`, die Schritte 02 und 03 sowie diese Dateien ganz: `protocol/*` (main), `update/*` (main), die Build-Skripte und `ci.yml`.
  - **Gebaut und getestet:**
    - `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` ist grün (Exit 0).
    - Unsignierter Release-Build `:dist:assembleRelease :dist:bundleRelease`.
    - Signierter Release-Build mit Wegwerf-Keystore außerhalb des Repos, `CI_VERSION_CODE=42` und Tag `v0.0.0`. Er liefert `pons-cast-{receiver,sender}-0.0.0-42.{apk,aab}`. `apksigner` bestätigt die V2-Signatur, `aapt2` zeigt `versionCode=42`, `minSdk=24`.
    - Die Abbrüche greifen wie beschrieben: falscher Tag, unvollständige Signatur-Variablen, `CI_VERSION_CODE=abc` und `0`.
  - **Eigene Tests unter `review-tests/`:**
    - `check_api24.py` prüft per `javap` alle 126 JDK-Referenzen der kompilierten `protocol`-Klassen gegen `api-versions.xml`. Ergebnis: **alles ab API 24 vorhanden**. Gegenprobe: `BigInteger.TWO` wird als API 33 erkannt.
    - `src/ReviewProbe.java` prüft Nebenläufigkeit und URL-Grenzfälle, Ergebnisse unten.
    - Kopie beider Dateien nach Entfernen des Worktrees: `/tmp/review-01-tests/`.
  - **Nicht prüfbar:** Der Gruppen-Workflow `axelcypher/ci-workflows/.../android.yml@v1` war in dieser Sitzung nicht lesbar. Offen bleibt deshalb, ob er `check-tasks` annimmt, `CI_VERSION_CODE` und `ANDROID_KEYSTORE_FILE` setzt und `dist/build/outputs/{apk,bundle}/release` hochlädt. Das ist keine Abwertung, aber beim ersten Tag-Lauf zu prüfen.

## Kriterien

| Kriterium | Gewicht | Note | gewichtet |
|---|---|---|---|
| Korrektheit & Robustheit | 30 % | 8.0 | 2.40 |
| Feature-Vollständigkeit | 20 % | 8.5 | 1.70 |
| Sicherheit | 15 % | 8.0 | 1.20 |
| Testqualität & Abdeckung | 15 % | 8.0 | 1.20 |
| Codequalität & Architektur | 10 % | 9.0 | 0.90 |
| Dokumentation | 10 % | 8.0 | 0.80 |
| **Gesamt** | 100 % | | **8.2** |

Rechnung: 0.30·8.0 + 0.20·8.5 + 0.15·8.0 + 0.15·8.0 + 0.10·9.0 + 0.10·8.0 = 2.40 + 1.70 + 1.20 + 1.20 + 0.90 + 0.80 = **8.2**

**Ergebnis: nicht bestanden** (Schwelle 8.5)

### Was gut ist

**Kryptografie korrekt:**
- ECDH auf P-256 mit Kurven- und Punktprüfung.
- HKDF nach RFC 5869, mit Testvektor geprüft.
- PIN im Salt, Transkript mit `\n` eindeutig getrennt. Das trägt, weil IDs Base64url sind und Namen keine Steuerzeichen enthalten dürfen.
- Getrennte Kanal- und Bestätigungsschlüssel.
- Der Empfänger beweist erst nach dem Sender. Ein aktiver „Sender“ bekommt so kein PIN-Orakel.
- AES-GCM mit zufälligem IV. Die AAD bindet Richtung, Pfad, Sender, Zeit, IV-String und den IV der Anfrage.
- Replay-Prüfung erst nach der Authentisierung, Ablauf `time + window` richtig gerechnet.

**Nebenläufigkeit:**
- Die Review-Probe bestätigt: Vier offene Kopplungen, die gleichzeitig mit richtiger PIN bestätigen, ergeben genau einen gekoppelten Sender.
- Derselbe Umschlag 32-mal parallel ergibt 32-mal 409.

**Sonstiges:**
- `handle()` wirft nicht.
- Die bekannten Grenzen (Offline-PIN-Angriff durch aktiven Angreifer, Replay nach Neustart, Störungen im Heimnetz) sind ehrlich und nachvollziehbar beschrieben.
- Versionierung, Tag-Prüfung, Signatur aus Umgebungsvariablen und `dist` arbeiten wie dokumentiert.
- Im Diff stehen keine internen Adressen, Hostnamen, Nutzernamen oder Secrets.

## Status früherer Befunde

Erster Versuch.

## Neue Befunde

### R1-M1 – Mittel – Stille Selbst-Updates ab Android 12 funktionieren nicht

**Fundstellen:**
- `update/src/main/AndroidManifest.xml:4-7`
- `update/src/main/kotlin/de/axelcypher/pons/update/ApkInstaller.kt:150-152`
- `docs/update.md:52-55`
- `docs/install.md:74`

**Ursache:** `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` wirkt nur, wenn die installierende App die (normale) Berechtigung `android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION` deklariert. Sie gibt es seit API 31, und sie fehlt im Manifest; das zusammengeführte Manifest enthält nur `INTERNET` und `REQUEST_INSTALL_PACKAGES`.

**Folge:**
- Auf beiden Zielgeräten (TV mit Android 12, Tablet mit Android 16) endet jedes Update in `NeedsConfirmation`.
- Am TV läuft der Updater im Hintergrunddienst. Den Bestätigungsdialog kann die App von dort nicht öffnen, also bleibt das Update hängen, bis jemand die App öffnet.
- Die Doku verspricht dagegen „ab Android 12 ohne Rückfrage“.

**Behebung:** Berechtigung im Manifest von `update` deklarieren. Die Bedingungen in `docs/update.md` vollständig nennen: Berechtigung, Selbst-Update bzw. Installer of Record, aktuelles `targetSdk`.

### R1-M2 – Mittel – URL-Prüfung „nicht der Fernseher selbst“ ist umgehbar, die Grenzen sind nicht dokumentiert

**Fundstellen:**
- `protocol/src/main/kotlin/de/axelcypher/pons/protocol/Validation.kt:181-192` und `195-200`
- `docs/protocol.md:84-88`

**Umgehung mit Prozentkodierung im Host:** `java.net.URI` liefert dafür keinen `host`, der Fallback nimmt die rohe Autorität. Folgende Adressen gehen durch (in der Review-Probe nachgewiesen):
- `http://127.0.0.%31/`, weil das letzte Label nicht numerisch ist.
- `http://%6c%6f%63%61%6c%68%6f%73%74:47610/`, weil der Host nicht wörtlich `localhost` ist.

OkHttp und damit auch Androids `HttpURLConnection`, ebenso der WHATWG-Parser, dekodieren den Host zu `127.0.0.1` bzw. `localhost`.

**Die URLs kommen aus fremden Webseiten** (Video-Erkennung in Schritt 03). Eine Seite kann so Anfragen samt Cookie-Headern an Dienste des Fernsehers auf Loopback lenken.

**Weitere nicht dokumentierte Grenzen:**
- DNS-Namen, die auf Loopback zeigen.
- HTTP-Weiterleitungen; Schritt 02 erlaubt ausdrücklich Redirects zwischen http und https.
- Die eigene LAN-Adresse des Fernsehers.

**Behebung:**
- `%` (und am besten alles außer `[A-Za-z0-9.-]` sowie IPv6-Literalen) im Host ablehnen, oder vor der Prüfung dekodieren.
- In `docs/protocol.md` die Prüfung als Schutz in der Tiefe beschreiben und die verbleibenden Wege ehrlich nennen.
- Optional für Schritt 02 vorgeben, die aufgelöste Adresse beim Verbindungsaufbau zu prüfen.

### R1-N1 – Niedrig – Unsignierte AABs bekommen keinen Anhang `-unsigned`

**Fundstellen:** `dist/build.gradle.kts:63-68`, `docs/releasing.md:39`

AGP nennt auch ein unsigniertes Bundle `*-release.aab`. Der lokale Lauf ohne Keystore ergibt `pons-cast-receiver-0.0.0-1.aab` neben `pons-cast-receiver-0.0.0-1-unsigned.apk`. Die Doku sagt, unsignierte Release-Builds bekommen `-unsigned`.

Für den Updater ist das folgenlos, weil er nur APKs liest. Ein unsigniertes AAB sieht aber wie ein Release-Artefakt aus.

**Behebung:** Anhang am Vorhandensein der Signatur festmachen (`rootProject.extra["ponsSigning"] == null`), nicht am Dateinamen.

### R1-N2 – Niedrig – Fehlermodell des Senders ungenau beschrieben

**Fundstellen:** `protocol/src/main/kotlin/de/axelcypher/pons/protocol/SenderClient.kt:30-31` und `87`, `docs/protocol.md:64-65`

- Laut KDoc kommen Fehler als `ProtocolException`. Ausnahmen des `Transport` (z. B. `IOException`) laufen aber ungefiltert durch.
- `docs/protocol.md` sagt: „Antwort ist immer ein verschlüsselter `Envelope` … auch bei ungültigen Befehlen“. `UNAUTHORIZED`, `CLOCK_SKEW`, `REPLAYED` und `TOO_MANY_ATTEMPTS` kommen jedoch als unverschlüsselte und damit fälschbare `ErrorBody`.

**Behebung:**
- Für Schritt 03 klarstellen, welche Ausnahmen der Aufrufer fangen muss.
- Festhalten, dass Klartext-Fehler nur Hinweise sind (ein aktiver Angreifer kann sie vortäuschen).

### R1-N3 – Niedrig – Lücken in den Tests

**Fundstellen:** `protocol/src/test/...` und `update/src/test/...`

Es gibt keinen Test dafür,
- dass der Sender einen falschen Empfänger-Beweis oder einen manipulierten `PairStarted`-Schlüssel ablehnt (die Seite gegen MITM bzw. falsche PIN am Sender),
- wie sich `ReceiverEngine` bei parallelen Aufrufen verhält.

Außerdem ist die Android-Seite von `update` (`ApkVerifier`, `ApkInstaller`, `InstallResultReceiver`, `Updater`) ganz ohne Test, etwa mit Robolectric oder einer dünnen Abstraktion über `PackageManager`.

**Behebung:** Die Fälle aus `review-tests/src/ReviewProbe.java` in die regulären Tests übernehmen.

### R1-N4 – Niedrig – Neustart nach dem Selbst-Update fehlt in der Doku für Schritt 02

**Fundstellen:** `docs/update.md:60-70`, `docs/steps/02-receiver.md` (Punkte 2 und 9)

Ein Selbst-Update beendet den Prozess und damit den Vordergrunddienst samt NSD-Anmeldung des Empfängers. Ohne Empfänger für `ACTION_MY_PACKAGE_REPLACED` ist der Fernseher bis zum nächsten echten Neustart oder App-Start nicht erreichbar. Android-TVs starten im Standby meist nicht neu.

Die Doku sollte das als Vorgabe für Schritt 02 nennen. Ebenso sollte sie sagen, dass der Zustand `Installed` beim Selbst-Update in der Regel nicht mehr ankommt.

### R1-N5 – Niedrig – Header-Werte lassen Steuerzeichen außer CR, LF und NUL zu

**Fundstelle:** `protocol/src/main/kotlin/de/axelcypher/pons/protocol/Validation.kt:236`

Werte mit z. B. `\u0001` oder `\u007f` passieren die Prüfung. OkHttp bzw. `HttpURLConnection` lehnt sie beim Setzen ab, die Wiedergabe in Schritt 02 scheitert dann mit einer unklaren Meldung.

**Behebung:** Alle Steuerzeichen außer `\t` ablehnen, wie bei `title`.

## Was für 8.5 fehlt

1. **R1-M1 beheben:** `UPDATE_PACKAGES_WITHOUT_USER_ACTION` deklarieren und `docs/update.md` sowie `docs/install.md` an die tatsächlichen Bedingungen anpassen.
2. **R1-M2 beheben:** Prozentkodierte bzw. unzulässige Zeichen im Host ablehnen, mit Tests für `http://127.0.0.%31/` und `http://%6c%6f%63%61%6c%68%6f%73%74/`. Dazu in `docs/protocol.md` die verbleibenden Grenzen ehrlich beschreiben: DNS auf Loopback, Weiterleitungen, eigene LAN-Adresse.
3. **Empfohlen, für sich allein nicht zwingend:** R1-N3 (Tests des Sender-Beweises, Fälle aus der Review-Probe übernehmen) und R1-N4 (Neustart nach Update als Vorgabe für Schritt 02). Beides hebt Testqualität und Doku über die Schwelle.

Die Niedrig-Befunde R1-N1, R1-N2 und R1-N5 sind schnell erledigt und sollten im selben Zug mit behoben werden.
