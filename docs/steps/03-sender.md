# 03 – Sender-App (Tablet, Handy)

Status: fertig (Review 8.0, [Bericht](../reviews/03-sender-attempt-1.md))
Abhängig von: 01
Komplexität: komplex

## Ziel
Die App `sender` ist ein einfacher Browser mit Werbefilter. Erkennt sie auf einer Seite ein Video,
schickt sie es mit einem Tipp samt Headern an den gekoppelten Fernseher und wird dann zur
Fernbedienung. Zielgruppe: ältere Nutzerin ohne Technikbezug, großes Tablet.

## Kontext (nur diese Dateien lesen)
- CLAUDE.md, docs/architecture.md, docs/protocol.md (vor allem „Einbindung“ und „Prüfungen“),
  docs/update.md, docs/design.md, docs/install.md (Abschnitt Tablet und Handy)
- protocol/src/main/kotlin/de/axelcypher/pons/protocol/SenderClient.kt, Commands.kt, Http.kt,
  Validation.kt, Protocol.kt
- sender/ (Hülle: build.gradle.kts, AndroidManifest.xml, MainActivity.kt, Theme.kt)

Zielgerät der Nutzerin (Stand 08.12.): Lenovo-Tablet mit Android 16 (API 36), 64-Bit-ARM, etwa
800×1333 dp im Hochformat; dazu ein Handy. Oberfläche für Hoch- und Querformat.

## Umfang
1. **Browser (WebView):** Adress- und Suchleiste (Suche über eine werbearme Suchmaschine, z. B.
   DuckDuckGo), Zurück/Vor/Neu laden, Startseite mit großen Kacheln für Lesezeichen (anlegen,
   umbenennen, löschen). JavaScript an, Datei-Zugriff aus, Drittanbieter-Cookies an (viele
   Video-Player brauchen sie).
2. **Werbefilter:** Hosts-Liste als Asset (Lizenz muss Weitergabe erlauben, z. B. StevenBlack
   hosts, MIT; Quelle und Lizenz in `docs/sender.md`). Abgleich von Host und übergeordneten
   Domains in `shouldInterceptRequest`, Treffer bekommen eine leere Antwort. Liste im Hintergrund
   laden, Abgleich in O(Länge der Domain).
3. **Pop-up-Sperre:** keine neuen Fenster (`onCreateWindow` lehnt ab), keine Navigation zu
   anderen Schemata als http/https (`intent:`, `market:` usw.), keine automatischen Weiterleitungen
   auf fremde Domains ohne Nutzergeste (`request.hasGesture()`).
4. **Video-Erkennung:** (a) in `shouldInterceptRequest` Adressen von Videos und Manifesten
   (`.m3u8`, `.mpd`, `.mp4`, `.webm`, `.m4v`, `.mov`; Segmente wie `.ts`/`.m4s` ignorieren);
   (b) eingeschleustes JS mit `MutationObserver` meldet `<video>`/`<source>` (`currentSrc`, `src`,
   `currentTime`, `title`) über eine `@JavascriptInterface`-Brücke. Alles aus der Seite ist
   unvertrauenswürdig: Länge begrenzen, `blob:` und `data:` verwerfen, mit `Validation` prüfen.
   Manifeste vor Einzeldateien; bei mehreren Kandidaten eine kurze Auswahl, bester zuerst.
5. **Senden:** großer Knopf „Auf dem Fernseher abspielen“, sobald ein Kandidat da ist.
   `Command.Play` mit `referer` (Seitenadresse), `origin`, `cookie`
   (`CookieManager.getCookie(videoUrl)`), `user-agent` (der der WebView), Titel der Seite und
   Startposition. Danach das Video in der WebView pausieren und zur Fernbedienung wechseln.
   **YouTube (Wunsch des Nutzers):** Liefert `YouTubeLinks.videoId(seitenadresse)` eine Kennung,
   schickt der Knopf `OpenYouTube(videoId, startMs)` statt `Play` (Startzeit aus der WebView,
   sonst `YouTubeLinks.startMs`); der TV öffnet dann seine YouTube-App. Gilt auch für geteilte
   Links (Teilen-Ziel der App). Mit Test.
6. **Fernbedienung:** Pause/Weiter, ±10 s, ±30 s, Stopp, Positionsleiste mit Sprung, Titel,
   Fehlermeldung des Fernsehers in klaren Worten. Solange sichtbar, jede Sekunde `GetStatus`.
7. **Auffinden und Koppeln:** `NsdManager.discoverServices(Protocol.SERVICE_TYPE)`, auflösen (ab
   API 34 `registerServiceInfoCallback`, darunter `resolveService` nacheinander). Koppeln:
   „Am Fernseher auf Koppeln drücken“ → `SenderClient.startPairing` → PIN-Eingabe (6 große
   Ziffernfelder) → `confirmPairing`. `PairedReceiver` verschlüsselt mit einem
   AES-GCM-Schlüssel aus dem Android Keystore speichern. Die Adresse bei jedem Start per NSD über
   die Empfänger-ID (`id` im TXT-Eintrag) neu suchen, weil sich IPs ändern.
8. **Transport:** `Transport` mit `HttpURLConnection` (`http://<ip>:<port>`, Verbindungs-Timeout
   5 s, Lese-Timeout 10 s, Antwort ≤ `Protocol.MAX_BODY_BYTES`). Klartext-HTTP per
   Network-Security-Config erlauben (der Inhalt ist auf Protokollebene verschlüsselt).
9. **Proxy-Modus (Rückfall):** meldet der Fernseher einen Ladefehler (z. B. HTTP 403), bietet die
   App „Über das Tablet abspielen“ an: ein kleiner HTTP-Server im Sender, gebunden an die
   WLAN-Adresse, zufälliger Port, Einmal-Pfad `/p/<token>`, nimmt nur Anfragen von der IP des
   Fernsehers an und reicht GET samt `Range` mit den Headern der Seite an die Quelle durch
   (Status, `Content-Type`, `Content-Length`, `Content-Range`, `Accept-Ranges`). Progressive
   Dateien und HLS (Playlists umschreiben, Auftrag 08.12.); DASH bleibt offen. Läuft, bis Stopp oder ein neues Video kommt; dafür ein
   Vordergrunddienst mit passendem Typ.
10. **Berechtigungen:** `ACCESS_LOCAL_NETWORK` deklarieren und ab API 37 vor dem Suchen anfragen,
    mit kurzer Erklärung.
11. **Update:** beim Start `Updater(context, App.SENDER).check()`, Hinweis „Update verfügbar“,
    Installation per Tipp; Freigabe „Unbekannte Apps installieren“ bei Bedarf über
    `ApkInstaller.permissionSettingsIntent`.
12. **Doku:** neue `docs/sender.md` (Browser, Filter, Erkennung, Senden, Proxy, Berechtigungen),
    `docs/architecture.md` nachziehen.

Nicht dabei: Empfänger-App, Proxy für DASH, Konten oder Cloud, Änderungen an `protocol` oder
`update` (falls nötig, vorher eigener PR).

## Akzeptanzkriterien
- Tests (JVM) für Hosts-Abgleich, Video-Kandidaten (Erkennung, Rangfolge, Verwerfen), Aufbau von
  `Command.Play` aus Seite/Cookies, Transport gegen einen lokalen Testserver und Proxy (Range,
  Token, fremde IP abgelehnt)
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün, keine Warnungen
- Bedienung mit großen Zielen (≥ 56 dp), Texte ohne Fachbegriffe
- Code-Doku aktualisiert; Code-Review mit Note im PR; unabhängiger Review ≥ 7 (Erstfassung, siehe [Reviews](../reviews/README.md))
