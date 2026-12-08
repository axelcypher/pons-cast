# 02 – Empfänger-App (TV)

Status: bestanden (8.6, Versuch 1)
Abhängig von: 01
Komplexität: komplex

## Ziel
Die App `receiver` macht einen Android-TV zum Abspielgerät: Sie läuft als Dienst im Hintergrund,
ist im Heimnetz auffindbar, koppelt Sender per PIN, nimmt verschlüsselte Befehle an und spielt
Videos mit den mitgeschickten Headern im Vollbild ab. Bedienbar nur mit der Fernbedienung.

## Kontext (nur diese Dateien lesen)
- CLAUDE.md, docs/architecture.md, docs/protocol.md (vor allem „Einbindung“), docs/update.md,
  docs/design.md, docs/install.md (Abschnitt Fernseher)
- protocol/src/main/kotlin/de/axelcypher/pons/protocol/ReceiverEngine.kt, Commands.kt, Http.kt,
  Protocol.kt
- receiver/ (Hülle: build.gradle.kts, AndroidManifest.xml, MainActivity.kt, Theme.kt)

Zielgerät der Nutzerin (Stand 08.12.): Philips Android TV mit Android 12 (API 31), nur
Leanback, nur 32-Bit-ARM (`armeabi-v7a`), Oberfläche 1920×1080. Daraus: keine nativen
Bibliotheken ohne `armeabi-v7a`-Variante; Layout für 960×540 dp mit Überscan-Rand.

## Umfang
1. **HTTP-Server:** schlanker HTTP/1.1-Server auf `ServerSocket` (nur `Content-Length`, kein
   Chunked, `Connection: close`), Port `Protocol.DEFAULT_PORT`, sonst ein freier Port. Grenzen:
   Body ≤ `Protocol.MAX_BODY_BYTES`, Kopf ≤ 8 KiB, Lese-Timeout 10 s, höchstens 8 gleichzeitige
   Verbindungen. Übersetzt nach `HttpRequest` → `ReceiverEngine.handle` → `HttpResponse`. Als
   reine Kotlin-Klasse ohne Android, mit JVM-Tests über echte Sockets.
2. **Dienst:** Vordergrunddienst mit dauerhafter Benachrichtigung, startet mit der App und nach
   `BOOT_COMPLETED`. Dienst-Typ so wählen, dass der Start beim Booten erlaubt ist
   (`mediaPlayback` ist ab targetSdk 35 aus `BOOT_COMPLETED` verboten; z. B. `specialUse` oder
   `connectedDevice`) und im Code begründen.
3. **Auffinden:** `NsdManager.registerService` mit `Protocol.SERVICE_TYPE`, Name = Name des
   Empfängers, TXT-Attribute `id` (Empfänger-ID) und `v` (`Protocol.VERSION`), tatsächlicher Port.
4. **Speicher:** Empfänger-ID (einmal `Ids.generate()`), Name (Standard „Fernseher“, änderbar) und
   `PairedSenderStore`. Die Sitzungsschlüssel der Sender liegen verschlüsselt mit einem
   AES-GCM-Schlüssel aus dem Android Keystore in `noBackupFilesDir`.
5. **Player:** Media3 ExoPlayer (aktuelle stabile Version nachschlagen, dazu HLS und DASH).
   HTTP über Media3-OkHttp-Datenquelle mit User-Agent aus `user-agent` und den übrigen erlaubten
   Headern, Redirects zwischen http und https erlaubt, `mimeType` aus dem Befehl als Hinweis.
   Die tatsächliche Zieladresse jeder Verbindung wird geprüft, bevor Header gesendet werden: ein
   OkHttp-Network-Interceptor (`chain.connection()?.route()?.socketAddress?.address`) oder eine
   eigene `SocketFactory` lehnt Loopback-, Any- und Link-Local-Adressen sowie die eigenen
   Schnittstellen-Adressen des TV ab. Das greift auch nach Weiterleitungen, bei IP-Adressen und
   bei DNS-Namen, die `Validation` nicht sieht; ein `Dns` allein reicht nicht, weil OkHttp ihn für
   IP-Adressen überspringt ([protocol.md](../protocol.md)). Mit Test (lokaler Server, der auf
   `127.0.0.1` weiterleitet). Vollbild-Activity, Bildschirm bleibt an.
   Fernbedienung: OK bzw. Play/Pause schaltet um, links/rechts ±10 s, Zurück stoppt und schließt.
   Activity-Start aus dem Dienst braucht ab Android 10 `SYSTEM_ALERT_WINDOW` (per ADB gesetzt,
   [install.md](../install.md)); ohne die Freigabe einen klaren Hinweis auf dem Startbildschirm.
6. **Befehle:** `CommandHandler` bildet `Play`, `Pause`, `Resume`, `Stop`, `Seek`, `SeekBy`,
   `GetStatus` auf den Player ab. `OpenYouTube` (Wunsch des Nutzers): eigenen Player stoppen,
   YouTube-App öffnen (`ACTION_VIEW` auf `https://www.youtube.com/watch?v=<id>`, bei `startMs > 0`
   mit `&t=<s>s`; nur die Pakete `com.google.android.youtube.tv`, dann `com.google.android.youtube`,
   kein Browser als Ersatz; `<queries>` für die Paketsichtbarkeit ab API 30), `Done` antworten;
   ist keins installiert, `Failed(UNSUPPORTED)`.
   Der Start aus dem Dienst braucht wie der Player `SYSTEM_ALERT_WINDOW`. Mit Test in der
   Befehls-Abbildung (Fake-Starter). Der Server-Thread wartet mit Timeout auf den Main-Thread;
   `GetStatus` liefert Zustand, Position, Dauer, Titel und bei Fehlern eine kurze Meldung.
7. **Oberfläche (Compose, Fokus für D-Pad):** Startbildschirm mit Name, Status („Bereit“), Knopf
   „Koppeln“ → PIN groß mit Restzeit (`ReceiverEngine.openPairing`), Liste gekoppelter Geräte mit
   „Entfernen“, Version „X.Y.Z (build N)“. Texte für Menschen ohne Technikbezug, große Schrift.
8. **Netz:** Klartext-HTTP erlauben (Network-Security-Config), weil Videos und der Proxy-Modus
   des Senders `http://` nutzen. `ACCESS_LOCAL_NETWORK` deklarieren und ab API 37 beim Start
   anfragen (eingehende Verbindungen im Heimnetz).
9. **Update:** beim Start und alle 6 Stunden `Updater(context, App.RECEIVER).check()`, nur
   installieren, wenn nichts abgespielt wird; Hinweis auf dem Startbildschirm, wenn die Freigabe
   „Unbekannte Apps installieren“ fehlt. Das Update beendet den Prozess: ein Receiver für
   `ACTION_MY_PACKAGE_REPLACED` startet den Dienst (und damit Server und NSD) wieder.
10. **Doku:** neue `docs/receiver.md` (Dienst, Port, NSD, Speicher, Player, Berechtigungen),
    `docs/architecture.md` und `docs/install.md` nachziehen.

Nicht dabei: Sender-App, Proxy-Modus auf Senderseite, DLNA/Chromecast, Änderungen an `protocol`
oder `update` (falls nötig, vorher eigener PR).

## Akzeptanzkriterien
- Tests für Server (Parsen, Grenzen, Timeouts, Fehlerantworten), Befehls-Abbildung (mit Fake-Player)
  und Speicher-Logik (Schlüssel-Verpackung hinter einer Schnittstelle)
- Ein JVM-Test koppelt `SenderClient` über echten Socket mit dem Server und sendet `play`/`status`
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün, keine Warnungen
- Manifest: Leanback-Launcher, Banner, Dienst-Typ, Berechtigungen begründet
- Code-Doku aktualisiert; Code-Review mit Note im PR; unabhängiger Review ≥ 7 (Erstfassung, siehe [Reviews](../reviews/README.md))
