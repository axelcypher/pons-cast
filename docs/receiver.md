# Empfänger (Android-TV)

Code: `receiver/` (Paket `de.axelcypher.pons.receiver`). Schritt: [02](steps/02-receiver.md).
Zielgerät: Android-TV ab Android 7, geprüft für Android 12, 32-Bit-ARM, 1080p (Layout 960×540 dp).
Keine nativen Bibliotheken: Media3 und OkHttp sind reines Java/Kotlin, die APK läuft also auch auf
`armeabi-v7a`.

## Aufbau

| Teil | Datei | Android nötig | Aufgabe |
| --- | --- | --- | --- |
| `HttpServer` | `server/HttpServer.kt` | nein | HTTP/1.1 auf `ServerSocket`; `RawHandler` mit Kopfzeilen und Client-Adresse, für das Protokoll `ProtocolSite` → `ReceiverEngine.handle` |
| `BookmarkSite` | `web/BookmarkSite.kt`, `web/Pages.kt`, `web/Access.kt`, `web/Forms.kt` | nein | Lesezeichen-Seite: Anmeldung, Sitzungen, Sperre, CSRF, HTML |
| `FileBookmarkBook` | `store/FileBookmarkBook.kt` | nein | Lesezeichen als JSON-Datei mit `revision` |
| `PlaybackCommandHandler` | `playback/PlaybackCommandHandler.kt` | nein | `CommandHandler` des Protokolls → `PlaybackControl`, wartet mit Timeout auf den Main-Thread |
| Regeln | `playback/PlaybackRules.kt`, `Naming.kt` | nein | Header-Aufteilung, Cookie-Bereich, MIME-Hinweis, Zustände, Fehlermeldungen, Adresssperre, Update-Regel, Namen |
| `FileSenderStore` | `store/FileSenderStore.kt` | nein | `PairedSenderStore` als JSON-Datei, Schlüssel über `KeyWrapper` verpackt |
| `PlayerHttp` | `playback/PlayerHttp.kt` | nein | OkHttp mit `SafeDns` und `GuardInterceptor` |
| `ExoPlaybackController` | `playback/ExoPlaybackController.kt` | ja | ExoPlayer, Sitzungen, YouTube-App |
| `ReceiverRuntime` | `ReceiverRuntime.kt` | ja | Objektgraph je Prozess: Einstellungen, Speicher, Engine, Server, NSD, Update |
| `ReceiverService`, `BootReceiver` | `ReceiverService.kt` | ja | Vordergrunddienst, Start beim Einschalten und nach Updates |
| `MainActivity`, `ui/HomeScreen.kt`, `ui/Components.kt`, `ui/Icons.kt`, `Theme.kt` | | ja | Startbildschirm (Compose), Bausteine und Design-Werte |
| `PlayerActivity` | | ja | Vollbild-Player mit Fernbedienung |

## Dienst

- `ReceiverService` ist ein Vordergrunddienst mit dauerhafter Benachrichtigung (Kanal
  „Bereitschaft“, am TV meist unsichtbar), `START_STICKY`.
- **Dienst-Typ `connectedDevice`:** Der Dienst ist die Gegenstelle für Tablet und Handy im
  Heimnetz. `mediaPlayback` darf ab targetSdk 35 nicht aus `BOOT_COMPLETED` starten und passt nicht,
  weil die Wiedergabe in einer sichtbaren Activity läuft. Android 14+ verlangt für den Typ eine
  Netz-Berechtigung; der Dienst nutzt `CHANGE_WIFI_MULTICAST_STATE` und hält damit ein
  Multicast-Lock, damit mDNS-Antworten im WLAN-Stromsparmodus ankommen.
- Start: beim Öffnen der App, über `BootReceiver` bei `BOOT_COMPLETED` und
  `MY_PACKAGE_REPLACED` (ein Selbst-Update beendet den Prozess; beide Anlässe dürfen laut Android
  einen Vordergrunddienst starten). Fernseher mit Schnellstart booten beim Einschalten nicht neu;
  dort läuft der Dienst einfach weiter.

## Steuerserver (`HttpServer`)

- Port `Protocol.DEFAULT_PORT` (47610), ist er belegt, ein freier. Maßgeblich ist der Port der
  NSD-Anmeldung.
- Eine Anfrage je Verbindung, Antwort immer mit `Content-Length` und `Connection: close`.
  Körper nur mit `Content-Length`; `Transfer-Encoding` → 400, `Expect: 100-continue` → Zwischen-OK.
- Grenzen: Kopf ≤ 8 KiB und Körper ≤ 64 KiB (sonst 413 `PAYLOAD_TOO_LARGE`), 10 s je Lesevorgang,
  20 s für die ganze Anfrage (danach wird ohne Antwort geschlossen), nach der Antwort höchstens 1 s
  Nachlauf zum Leeren ungelesener Reste, höchstens 8 Verbindungen gleichzeitig (weitere bekommen
  sofort 429 `TOO_MANY_ATTEMPTS`). Fehler kommen im
  `ErrorBody`-Format des Protokolls; Ausnahmen im Handler werden 500 ohne Details.
- Der Pfad wird ohne Query an die Engine gereicht.
- Derselbe Server bedient die Lesezeichen-Seite (eigene Instanz, eigener Port, höchstens 6
  Verbindungen); dort sind Fehlerantworten Klartext statt `ErrorBody`.

## Lesezeichen-Seite (`BookmarkSite`)

Gemeinsame Lesezeichen für Tablet und Handy, gepflegt im Browser am PC oder Handy, im Heimnetz und
über das VPN (Entscheidung des Auftraggebers vom 08.12.2026). Port 47611 (`ReceiverRuntime.WEB_PORT`,
sonst ein freier); der Startbildschirm zeigt Adresse(n) und Zugangscode.

- **Seiten:** `GET /` (Anmeldung oder Liste), `GET /style.css`, `POST /login`, `/logout`, `/add`,
  `/rename`, `/remove`, `/move`. Reines HTML mit Formularen, nach jedem POST Weiterleitung (303)
  auf `/` mit einmaligem Hinweis.
- **Wer:** nur Clients aus privaten IPv4-Bereichen, 100.64.0.0/10 (manche VPNs), IPv6 ULA,
  Link-Local und Loopback (`adb forward`), alle anderen bekommen 403 (`ClientPolicy`). Dazu muss
  `Host` eine IP-Adresse oder `localhost` sein (`HostPolicy`, gegen DNS-Rebinding: eine fremde
  Seite, deren Name auf den Fernseher umgebogen wird, bekommt 403). Aufruf also über die Adresse,
  die der Fernseher anzeigt, nicht über einen Namen aus dem Router.
- **Anmeldung:** eigener Zugangscode (`AccessCodes`, 10 Zeichen aus 31 ohne Verwechsler, knapp 50 Bit,
  nicht die Kopplungs-PIN), in `ReceiverSettings` gespeichert (kein Backup), am TV angezeigt;
  „Neuer Code“ erzeugt einen neuen und meldet alle ab. Eingabe ohne Rücksicht auf Groß-/Kleinschreibung
  und Bindestriche, Vergleich in konstanter Zeit. Das Formular trägt ein Token, das als Cookie
  `pc_login` gegengeprüft wird (ein vorhandenes gültiges Cookie wird weiterverwendet, damit ein
  zweiter Tab das offene Formular nicht ungültig macht). Sperrprüfung, Codevergleich, Zählen und
  Anlegen der Sitzung laufen unter einer Sperre; „Neuer Code“ (`BookmarkSite.changeCode`) nimmt
  dieselbe, damit nach dem Wechsel keine Sitzung mit dem alten Code übrig bleibt.
- **Bremse (`LoginThrottle`):** 5 Fehlversuche je Adresse in 15 Minuten sperren diese Adresse ab dem
  fünften volle 15 Minuten, 20 Fehlversuche aller Adressen sperren alle für 15 Minuten (gegen Versuche von vielen
  Adressen; in Kauf genommen, dass dann auch berechtigte Anmeldungen warten müssen).
- **Sitzung (`Sessions`):** Cookie `pc_session` (128 Bit, `HttpOnly`, `SameSite=Strict`, ohne
  `Secure`, weil HTTP), nur im Speicher, abgelaufen nach 30 Minuten ohne Anfrage oder nach 8 Stunden,
  höchstens 16 gleichzeitig. Ein Neustart der App meldet alle ab.
- **Änderungen:** jedes Formular trägt das CSRF-Token der Sitzung; POST nur mit
  `application/x-www-form-urlencoded`, ohne fremde `Origin` (muss `http://<Host>` sein) und ohne
  `Sec-Fetch-Site: cross-site/same-site`. Ohne gültige Sitzung oder Token ändert sich nichts.
- **Ausgabe:** alles durch `Pages.esc`, CSP `default-src 'none'; style-src 'self'; form-action 'self';
  frame-ancestors 'none'; base-uri 'none'`, dazu `X-Frame-Options: DENY`, `nosniff`,
  `Referrer-Policy: same-origin`, `Cache-Control: no-store`. Nicht `no-referrer`: dann schicken
  Browser bei Formularen `Origin: null`. `Origin: null` gilt nur zusammen mit
  `Sec-Fetch-Site: same-origin`. Antworten mit ungültigen Kopfzeilen ersetzt der Server durch 500.
- **Liste (`FileBookmarkBook`):** `noBackupFilesDir/bookmarks.json` (`version`, `revision`,
  `items`), atomar geschrieben. Regeln und Änderungen kommen aus `Bookmarks` in `protocol`
  (höchstens 60 Einträge, URL ≤ 2048 Zeichen ohne Zugangsdaten und nach `Validation.requireUrl`,
  Titel bereinigt und auf 100 Zeichen gekürzt, leerer Titel → Host der Adresse, doppelte URL wird
  abgelehnt, JSON ≤ 40 KiB, damit die Antwort an die Sender unter `MAX_BODY_BYTES` bleibt). Beim
  Laden prüft `Bookmarks.requireValid`; kaputte oder regelwidrige Datei → `bookmarks.json.bad`.
  Eine nicht lesbare Datei oder eine aus einer neueren Version bleibt unangetastet, Änderungen
  scheitern dann mit Meldung. Verschieben am Rand schreibt nicht.
- **Befehl `bookmarks`:** `PlaybackCommandHandler` beantwortet `GetBookmarks` mit
  `FileBookmarkBook.snapshot()` direkt im Server-Thread, ohne auf den Main-Thread zu warten.

## Auffinden (NSD)

`NsdManager.registerService` mit Typ `_ponscast._tcp` (ohne Schlusspunkt, ältere Android-Versionen
lehnen ihn sonst ab), Name = Name des Fernsehers (auf 63 Bytes UTF-8 gekürzt; NSD kann bei
Namensgleichheit „(2)“ anhängen), TXT `id` = Empfänger-ID, `v` = Protokollversion, tatsächlicher
Port. Scheitert die Anmeldung, neuer Versuch nach 30 s. Neuer Name → neue Anmeldung.

## Speicher

- `ReceiverSettings` (SharedPreferences, nicht geheim): Empfänger-ID (einmal `Ids.generate()`),
  Name (Standard „Fernseher“, 1 bis 30 Zeichen).
- `FileSenderStore`: `noBackupFilesDir/senders.json`, je Sender ID, Name, Kopplungszeit und der
  Kanalschlüssel, verpackt mit AES-256-GCM (`KeystoreKeyWrapper`, Schlüssel im Android Keystore,
  verlässt ihn nie). Schreiben atomar (temporäre Datei, `fsync`, umbenennen); scheitert es, bleibt
  der alte Stand auch im Speicher. Ist die Datei kaputt, wird sie als `senders.json.bad`
  beiseitegelegt; lässt sie sich gerade nicht lesen, wird bei jedem Zugriff erneut gelesen und nie
  über sie geschrieben. Lässt sich ein Schlüssel beim Laden nicht öffnen (Keystore
  gerade nicht bereit oder gelöscht), gilt der Sender als nicht gekoppelt, der Eintrag bleibt aber
  unverändert in der Datei und in der Liste (zum Entfernen); beim nächsten Start wird erneut
  versucht, neues Koppeln mit derselben ID ersetzt ihn. Den Keystore-Schlüssel legt die App nur an,
  wenn es den Alias noch nicht gibt. Kein Backup, keine Geräteübertragung.

## Player

- `ExoPlaybackController` hält den ExoPlayer im Prozess (nicht in der Activity), damit Befehle und
  `status` unabhängig vom Bildschirm gehen. Jede `play`-Wiedergabe ist eine Sitzung; die
  `PlayerActivity` zeigt die aktuelle Sitzung, schließt sie sich (Zurück, Home), endet die
  Wiedergabe. Ende und Fehler bleiben für `status` sichtbar, bis der nächste Befehl kommt.
  Ist die `PlayerActivity` 8 s nach `play` nicht sichtbar (System hat den Start aus dem
  Hintergrund still blockiert), endet die Sitzung mit `ERROR` und Hinweis, statt ohne Bild zu
  spielen.
- **HTTP über OkHttp** (Media3-OkHttp-Datenquelle). Weiterleitungen auch zwischen http und https.
  - `SafeDns` verwirft aufgelöste Adressen des Fernsehers selbst (Loopback, Any, Link-Local,
    Adressen der eigenen Schnittstellen); bleibt nichts übrig, gilt der Host als unbekannt.
  - `GuardInterceptor` (Netzwerk-Interceptor, sieht jede Anfrage einzeln, auch nach Weiterleitungen
    und für HLS-Segmente) prüft die tatsächliche Zieladresse der Verbindung, bevor Header gesendet
    werden, und bricht ab, wenn sie beim Fernseher gelandet ist (IP-Adressen fragt OkHttp nicht
    beim `Dns` an). Er setzt das Cookie nur für den Host der Video-Adresse und seine
    Subdomains, und war die Video-Adresse https, nie über http. Referer, Origin, Accept, Accept-Language gehen an jede Anfrage, der User-Agent aus
    `play` (sonst `PonsCast/<Version>`).
- `mimeType` ist ein Hinweis: HLS- und DASH-Typen werden an Media3 durchgereicht, sonst entscheidet
  Media3 nach der Endung (`.m3u8`, `.mpd`), alles andere ist progressiv (MP4, WebM …).
- Fehler: `status` liefert `ERROR` mit kurzer Meldung; bei HTTP-Fehlern steht der Code vorn
  („HTTP 403: …“), damit der Sender den Proxy-Modus anbieten kann.
- `youtube` (`YouTubeOpener`): `https://www.youtube.com/watch?v=<id>&t=<s>s` öffnen (eigenen
  Player erst stoppen, wenn eine YouTube-App da ist), nur mit `com.google.android.youtube.tv`, dann `com.google.android.youtube`, nie im Browser;
  gibt es keine der Apps, `failed` mit `UNSUPPORTED`. `<queries>` im Manifest für die
  Paketsichtbarkeit ab Android 11. Braucht wie der Player die Overlay-Freigabe.
- Antworten: `play` liefert den Zustand (meist `LOADING`); `pause`, `resume`, `seek`, `seek_by`,
  `stop` liefern den neuen Zustand; ohne Player ändern sie nichts und liefern den letzten Stand
  (`IDLE`, oder `ENDED`/`ERROR` der zuletzt geschlossenen Wiedergabe).
  Sprungziele bleiben zwischen 0 und der Dauer. Hängt der Main-Thread länger als 5 s: `failed`
  mit `INTERNAL`.

## Fernbedienung und Oberfläche

- Player (`PlayerKeys`): OK, Enter, Play/Pause schaltet um (auch beim Laden: dann Pause); links/rechts, Spulen ±10 s; hoch/runter,
  Info zeigen die Leiste; Zurück, Stopp beenden und schließen (Zurück erst beim Loslassen, sonst
  bekommt die App darunter das Loslassen). Lautstärke, Home und Kanaltasten bleiben beim System.
  Die Leiste (Titel, Zustand, Fortschritt) steht, solange nicht abgespielt wird, und 4 s nach einer
  Taste. Am Ende schließt der Player nach 10 s, nach Fehlern nach 30 s (Bildschirm bleibt sonst an);
  nach 10 Minuten Pause gibt er den Bildschirm frei (Bildschirmschoner bzw. Standby des Fernsehers
  dürfen wieder greifen), bei Weiterspielen hält er ihn wieder an.
- `PlayerActivity` hat einen eigenen Task (`taskAffinity`), „Zurück“ führt also zur App davor.
- Startbildschirm: Name, Status, „Koppeln“ (PIN groß mit Restzeit; schließt die Engine das
  Fenster, zeigt der Startbildschirm 10 s lang das Ergebnis: gekoppelt mit …, nicht geklappt
  (meist falsche PINs; erst nach 1,5 s ohne neuen Sender, weil die Engine vor dem Speichern
  schließt) oder abgelaufen; `PairingResult`), „Name ändern“, Version „X.Y.Z (build N)“ unter den
  Knöpfen; rechts Adresse und Code der Lesezeichen-Seite mit „Neuer Code“, darunter gekoppelte
  Geräte mit „Entfernen“. Kopplungs-Ergebnis, fehlende Freigaben und Update-Zustände stehen als
  Leisten über die volle Breite unten. Scheitert „Entfernen“, erscheint 3,5 s eine Meldung unten
  in der Mitte (`TvToast`, statt des System-Toasts, damit sie zum Design passt).

### Design „Latinum Glas“ (TV-Stufe)

Werte in `Theme.kt` (`PonsColors`, `Tone`, `PonsType`, `PonsShapes`, `PonsSizes`, `PonsFocus`),
Bausteine in `ui/Components.kt`, Symbole in `ui/Icons.kt`; Mockups und Gesamtwerte:
[design.md](design.md).

- Hintergrund: `res/drawable-nodpi/tv_background.webp` (Nebula, schon unscharf, grau und
  abgedunkelt) als Vollbild (`ContentScale.Crop`) unter Startbildschirm, Koppeln und Name ändern
  (`Backdrop`); der Player bleibt schwarz.
- Schrift: Text 20/28, Titel 28/600, PIN 96/700; Text `#F2F2F2`, gedämpft `#A6A6A6`, aus `#6F6F6F`.
  Kein Violett, Weiß ist der einzige Akzent.
- Fokussierbare Elemente 48 hoch, Ecken 12. `TvButton`: Weiß 8 % mit Rand 14 %, primär
  („Koppeln“, „Speichern“) 16 % mit Rand 45 %; im Fokus weiße Fläche, Schrift `#161616` und 3 px
  weißer Rahmen mit 3 px Abstand (`focusRing`). Das Namensfeld (56 hoch) hat im Fokus 3 px weißen Rand.
- Karten: Weiß 5 % mit Rand 9 %. Leisten (`TvBanner`): 12 % Fläche und 30 % Rand der Statusfarbe
  (OK `#7FBF8F`, Info `#8FA8C8`, Warnung `#D6B25E`, Fehler `#E07A7A`), Symbol links, Knopf rechts.
- Bildrand 48 seitlich, 32 oben/unten. Symbole als Linien (Lucide-Stil, Strich 1.8), keine gefüllten.
- Player-Einblendung: Verlauf nach `#0C0C0C` 92 %, Titel 28/600, Zustand mit Symbol (Fehler rot),
  Fortschritt 6 hoch, Zeit und Tasten-Hinweise als Tastenkappen (aus `player_keys` geteilt);
  der Ladekreis des Players ist weiß.
- Lesezeichen-Seite (`Pages.CSS`): Sender-Größen, Hintergrund `#161616`, Schrift 15, h1 20/600,
  Beschriftungen 12/600 gedämpft, Felder und Knöpfe 40 hoch mit Ecken 12, primärer Knopf weiß,
  „Löschen“ rot umrandet, Karten Ecken 16, Meldungen als Banner OK/Fehler. Symbole als Inline-SVG
  (CSP unverändert, keine externen Schriften, keine Skripte).

## Berechtigungen

| Berechtigung | Wozu |
| --- | --- |
| `INTERNET` | Steuerserver, Videos laden |
| `ACCESS_LOCAL_NETWORK` | ab Android 17 Heimnetz (eingehend, NSD); fragt die App beim Start |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Dienst |
| `CHANGE_WIFI_MULTICAST_STATE` | Voraussetzung für `connectedDevice`, Multicast-Lock für mDNS |
| `RECEIVE_BOOT_COMPLETED` | Start beim Einschalten |
| `SYSTEM_ALERT_WINDOW` | ab Android 10 Player aus dem Hintergrund öffnen; am TV per ADB ([install.md](install.md)) |
| `POST_NOTIFICATIONS` | Dauerbenachrichtigung ab Android 13 (wird am TV nicht angefragt) |
| `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` | aus `update` ([update.md](update.md)) |

Ohne `SYSTEM_ALERT_WINDOW` öffnet sich der Player nur, wenn Pons Cast am TV gerade vorn ist; sonst
antwortet `play` mit `failed` (`UNSUPPORTED`, Text mit Anleitung). Klartext-HTTP ist per
Network-Security-Config erlaubt (Videoserver und Proxy-Modus nutzen `http://`).

## Auto-Update

`ReceiverService` prüft 2 Minuten nach dem Start und dann alle 6 Stunden
(`ReceiverRuntime.runUpdate`): `Updater.check()`, fehlt „Unbekannte Apps installieren“, nur ein
Hinweis; sonst laden und installieren, aber erst, wenn nichts läuft und der Player zu ist (Prüfung
alle 5 Minuten). Debug-Builds prüfen nicht (andere Signatur). Braucht Android eine Bestätigung,
startet `MainActivity` den Systemdialog, sobald sie vorn ist.

## Annahmen und Grenzen

- Cookies können bei einer Weiterleitung auf einen anderen Host nicht mitgehen; braucht ein CDN
  auf einem Nachbar-Host die Cookies der Seite, scheitert die Wiedergabe und der Sender nutzt den
  Proxy-Modus.
- Der Schutz vor Wiederholung lebt nur im Speicher (siehe [protocol.md](protocol.md)). Auch
  „Name ändern“ legt eine neue Engine an und leert ihn: Ein mitgeschnittener Befehl der letzten
  2 Minuten würde danach noch einmal angenommen. Abhilfe braucht einen veränderlichen Namen in
  `ReceiverEngine` (Protokolländerung, eigener PR).
- Zwischen der letzten Leerlaufprüfung und dem Abschluss einer Update-Installation liegen einige
  Sekunden (APK wird in die Installer-Sitzung kopiert); ein `play` in diesem Fenster bricht der
  Neustart nach dem Update ab.
- Ab Android 15 reicht die Overlay-Freigabe allein womöglich nicht, um den Player aus dem
  Hintergrund zu öffnen; dann greift die 8-s-Prüfung oben (Zielgerät hat Android 12).
- Geschützte Videos (DRM) spielt der Empfänger nicht ab.
