# Sender-App (Tablet, Handy)

Code: `sender/` (Paket `de.axelcypher.pons.sender`). Ein einfacher Browser mit Werbefilter; erkennt
er ein Video, schickt er es mit einem Tipp an den gekoppelten Fernseher und wird zur
Fernbedienung. Zielgruppe: ältere Nutzerin ohne Technikbezug, großes Tablet im Hochformat, dazu
ein Handy. Texte ohne Fachbegriffe; Knöpfe 40 dp hoch mit 48 dp Trefferfläche (Designsystem, siehe
„Oberfläche“).

## Aufbau

| Teil | Datei(en) | Android? |
| --- | --- | --- |
| Werbefilter | `filter/HostBlocklist.kt` | nein |
| Adressleiste, Pop-up-Sperre | `browser/AddressInput.kt`, `browser/NavigationPolicy.kt` | nein |
| Browser (WebView, Clients, Brücke) | `browser/BrowserController.kt`, `assets/video-detect.js` | ja |
| Videoerkennung | `detect/VideoUrls.kt`, `detect/VideoDetector.kt` | nein |
| `play` bauen | `cast/PlayBuilder.kt` | nein |
| Senden, Fernbedienung, Proxy-Rückfall | `cast/CastController.kt`, `cast/Problems.kt` | nein |
| Koppeln | `cast/PairingController.kt` | nein |
| Transport | `net/HttpTransport.kt` | nein |
| Gerätesuche | `discovery/ReceiverDiscovery.kt` (NSD), `discovery/DiscoveryRecords.kt` (Prüfung) | teils |
| Proxy-Modus | `proxy/ProxyServer.kt`, `proxy/HlsRewriter.kt`, `proxy/LocalAddress.kt`, `proxy/ProxyService.kt` | Dienst ja |
| Speicher | `store/ReceiverStore.kt`, `store/KeystoreSealer.kt`, `store/Bookmarks.kt` | Keystore ja |
| Update | `update/UpdateController.kt` | ja |
| Oberfläche | `Theme.kt`, `ui/*.kt`, `MainActivity.kt`, `SenderApp.kt` (Verdrahtung) | ja |

Alles ohne Android hat JVM-Tests in `sender/src/test` (Proxy und Transport über echte Sockets,
Steuerung gegen eine echte `ReceiverEngine`).

## Oberfläche (Latinum Glas)

Design nach docs/design.md und den freigegebenen Mockups (Schritt 07). Alle Werte stehen in
`Theme.kt`: `PonsColors` (Text `#F2F2F2`, Flächen Weiß 4/8/12/16 %, Ränder, Dialogfläche
`#0C0C0C` 95 %, gedämpfte Statusfarben), `PonsDimens` (Knopf 40, Symbolknopf 40, Feld 40/48,
Ecken 12/16/20, Kachel 72, PIN-Feld 40 × 48, Abstände 12/16) und `PonsType` (Roboto 15, Nebentext
13, Knopf 14/500, Kartentitel 15/600, Seitentitel 20/600, Abschnittskopf 12/600). Bausteine in
`ui/Components.kt` (`PonsButton` weiß/Fläche/Text, `PonsIconButton`, `Panel`, `Banner`,
`PonsDialog`, `ProgressBar`, `PageColumn`), Liniensymbole als eigene Vektoren in `ui/Icons.kt`
(Pfade der Mockups, Strich 1.6, runde Enden; nur der Stern einer gemerkten Seite ist gefüllt).
Eigene Knöpfe reservieren mit `minimumInteractiveComponentSize()` eine Trefferfläche von 48 dp.

- **Hintergrund:** Theme `Theme.Pons` (`res/values/themes.xml`) mit `windowShowWallpaper` zeigt
  das Hintergrundbild des Systems. Den Schleier `#161616` legt `MainActivity` als Fensterhintergrund
  darüber: ab Android 12 mit Unschärfe hinter dem Fenster (`setBackgroundBlurRadius`), solange
  `WindowManager` sie meldet (`addCrossWindowBlurEnabledListener`, z. B. aus im Energiesparmodus),
  Schleier 88 %. Ob die Unschärfe ohne `windowIsTranslucent` sichtbar wird, ist am Gerät noch nicht
  bestätigt; bis dahin bleibt der Schleier dicht (das Mockup zeigt 72 % mit Unschärfe).
  **Kein `windowIsTranslucent`:** Das Hintergrundbild ist eine eigene Ebene unter dem Fenster und
  braucht nur eine nicht deckende Fensterfläche; mit `windowIsTranslucent` schiene stattdessen die
  vorige App (etwa der Launcher mit Symbolen) durch, und sie bliebe im Hintergrund aktiv.
- Die WebView bleibt undurchsichtig (Seiteninhalt); auf der Startseite ist sie nur unsichtbar
  (`View.INVISIBLE`), damit der Hintergrund durchscheint und die geladene Seite erhalten bleibt. Als verborgene Seite darf sie das System drosseln (Timer, stummes Video); gesendet wird ohnehin über den Fernseher.
- **Leiste:** schmal (< 600 dp) zwei Zeilen: Start/Zurück/Vor und rechts der Knopf „Fernseher“
  mit Symbol, darunter das Adressfeld mit Neu laden und Stern im Feld (blenden sich aus, solange
  das Feld aktiv ist). Breit (Tablet) eine Zeile. Fernseher-Seite und Fernbedienung sind auf dem
  Tablet höchstens 560 dp breit und mittig.
- Fehler stehen als rote Banner (12 % Fläche, 30 % Rand), der Zustand der Wiedergabe mit farbigem
  Punkt (läuft grün, lädt/sendet blau, Fehler rot, sonst grau).
- Status- und Navigationsleiste sind durchsichtig mit hellen Symbolen (`SystemBarStyle.dark`).

## Browser

- Adressleiste: Adresse oder Suchwort; Suche über DuckDuckGo (`kl=de-de`, ohne Konto). Startseite
  mit Kacheln (72 dp hoch) für Lesezeichen (Stern = merken, langes Drücken = umbenennen/löschen),
  gespeichert als JSON in den SharedPreferences.
- **Gemeinsame Lesezeichen vom Fernseher** (Schritt 05): Oben auf der Startseite steht die Gruppe
  „Vom Fernseher“ mit der Liste des gewählten Fernsehers (Befehl `bookmarks`, docs/protocol.md).
  `SharedBookmarksController` holt sie leise über `CastController.fetchBookmarks()` beim Öffnen der
  Startseite, beim Zurückkehren in die App und nach Wechsel des Fernsehers. Die Abfrage läuft
  neben den Befehlen, nicht unter deren Sperre, damit ein ausgeschalteter Fernseher die
  Fernbedienung nicht aufhält. Sie hat einen eigenen Ergebnistyp `BookmarkFetch`, zeigt keine
  Fehlermeldung in der Fernbedienung und sucht nach einem Netzfehler einmal neu. Für denselben
  Fernseher fragt sie nach Erfolg frühestens nach 30 Sekunden wieder, nach einem Fehler nach 10.
  Die letzte Liste je Fernseher liegt in den SharedPreferences (`shared_bookmarks`, Kennung →
  Einträge) und erscheint auch, wenn er aus ist; beim Entfernen eines Fernsehers wird seine Liste
  gelöscht und eine laufende Abfrage für ihn abgebrochen, ebenso jede laufende Abfrage, wenn die
  App in den Hintergrund geht (`onStop`). Antwortet er `UNSUPPORTED` (ältere Version), gibt es nur die eigenen; andere Fehler
  lassen die gemerkte Liste stehen. Geändert wird die Liste nur am Fernseher; langes Drücken
  erklärt das. Eigene Lesezeichen mit derselben Adresse erscheinen nur einmal (oben); der
  Erklär-Dialog bietet dann „Eigenes löschen“ an. Solange kein Fernseher gekoppelt ist, steht oben
  auf der Startseite eine Karte mit dem Knopf „Fernseher verbinden“ (der Knopf „Fernseher“ in der Leiste
  allein war im ersten Test schwer zu finden).
- WebView: JavaScript und DOM-Speicher an, Datei- und Content-Zugriff aus, Mixed Content aus,
  Drittanbieter-Cookies an (viele Player brauchen sie), Schrift folgt der Systemgröße. Kamera,
  Mikrofon, Standort und Datei-Uploads werden abgelehnt, Downloads ignoriert. Vollbild-Videos der
  Seite laufen über `onShowCustomView`. Stürzt der Renderer ab, wird die WebView ersetzt.
- Drehen und Tastatur starten die Activity nicht neu (`configChanges`), sonst ginge die Seite
  verloren.
- **Teilen-Ziel:** „Teilen“ aus einer anderen App (`ACTION_SEND`, `text/plain`) öffnet die erste
  http(s)-Adresse im Text (`SharedText.firstUrl`, z. B. „Titel https://…“; Satzzeichen am Ende
  fallen weg, Klammern nur ohne Gegenstück) im Browser. Bei einem YouTube-Link erscheint dort der
  YouTube-Knopf. Ein Neustart aus „Zuletzt verwendet“ öffnet den alten Link nicht noch einmal.

## Werbefilter

- Hosts-Liste [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (Variante „Unified
  hosts = adware + malware“) als Asset `assets/blocklist/hosts.txt`, Lizenz
  `assets/blocklist/LICENSE.txt` (MIT). Die Liste ist eine Zusammenstellung; einzelne Quellen
  haben eigene Lizenzen (u. a. CC BY, CC BY-NC-SA), siehe README des Projekts. Pons Cast ist
  kostenlos und nicht kommerziell.
- Laden im Hintergrund beim Start (rund 80 000 Einträge, einige MB Speicher); bis dahin ist nichts
  gesperrt. Abgleich in `shouldInterceptRequest`: Host und alle übergeordneten Domains, je Label
  ein Blick in ein HashSet, also O(Länge der Domain). Treffer bekommen eine leere Antwort, eine
  gesperrte Seite im Hauptrahmen einen kurzen Hinweis.
- Aktualisieren: Datei von
  `https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts` ersetzen und mit einem Release
  ausliefern.

## Pop-up-Sperre (`NavigationPolicy`, `onCreateWindow`)

- Keine neuen Fenster. Tippt die Nutzerin auf einen echten Link mit `target=_blank`
  (Treffertest `SRC_ANCHOR_TYPE`), öffnet er im selben Fenster; `window.open` aus Skripten wird
  verworfen.
- Nur `http`/`https`; `intent:`, `market:`, `tel:` usw. werden blockiert.
- Ohne Tippen (`hasGesture`) kein Wechsel des Hauptrahmens auf eine andere Website (letzte zwei
  Labels, bei Endungen wie `co.uk` drei). Weiterleitungen des Servers (`isRedirect`) und Wechsel
  innerhalb der Website sind erlaubt.

## Videoerkennung

Zwei Quellen, beide unvertrauenswürdig ([`VideoDetector`](../sender/src/main/kotlin/de/axelcypher/pons/sender/detect/VideoDetector.kt)):

1. **Netzwerkanfragen** (`shouldInterceptRequest`): Endungen `.m3u8` (HLS), `.mpd` (DASH),
  `.mp4`/`.m4v`/`.webm`/`.mov` (Datei), Format im Query (`?file=a.m3u8`, `format=m3u8`).
  Segmente (`.ts`, `.m4s`, `.aac`, Untertitel, Schlüssel) zählen nie. Eine Anfrage mit
  `Range`-Header ohne bekannte Endung gilt als Vermutung (nicht bei Bildern, Skripten, Schriften,
  YouTube-Teilen). Der `Referer` der Anfrage wird gemerkt.
2. **Skript** `assets/video-detect.js`: `MutationObserver` findet `<video>`/`<source>` und meldet
  `currentSrc`, `src`, Quellen mit `type`, `currentTime` und die Adresse des Rahmens über die
  Brücke `PonsCastBridge.report(json)`. Ab WebView 85 (`DOCUMENT_START_SCRIPT`) läuft es in jedem
  Rahmen, also auch in eingebetteten Playern; sonst nur im Hauptrahmen nach dem Laden.
  `pauseAll()` pausiert die Videos und reicht das per `postMessage` an alle Rahmen weiter.

Prüfungen: Meldungen höchstens 32 KiB, höchstens 8 Quellen, `blob:`/`data:` verworfen, jede
Adresse muss `Validation.requireUrl` bestehen, Referer nur als http(s)-Adresse ohne Steuerzeichen,
höchstens 30 Kandidaten je Seite (die schlechtesten fallen weg). Neue Seite = neue Liste.
Wechselt eine Seite ohne Neuladen den Pfad (`pushState`, `doUpdateVisitedHistory`), fallen die
Kandidaten weg, die älter als 2 s sind, samt Position (`VideoDetector.navigated`); was kurz vor
dem Wechsel kam, gehört oft schon zur neuen Ansicht. Ändern sich nur Query oder `#` (etwa
`replaceState` mit `?t=`), bleibt alles stehen.

Rangfolge: Manifest (HLS/DASH) vor Datei vor Vermutung; dann vom `<video>` bestätigt; dann das
zuerst gesehene (die Master-Playlist kommt vor den Varianten). Bei mehreren Kandidaten zeigt die
App eine kurze Auswahl (höchstens 5, bester zuerst als „empfohlen“).

Die Position für `startMs` kommt vom Kandidaten oder, bei Streams über Media Source (`blob:`),
von der zuletzt gemeldeten Position eines `<video>` auf der Seite.

## Senden (`PlayBuilder`, `CastController`)

- `play` mit `Referer` (Rahmen bzw. Seite ohne Fragment), `Origin`, `Cookie`
  (`CookieManager.getCookie(videoUrl)`), `User-Agent` der WebView, `mimeType` nach Art, Titel der
  Seite (ohne Steuerzeichen, höchstens 300 Zeichen) und Startposition. Ein zu langes Cookie fällt
  weg (der Proxy schickt es trotzdem). Danach pausiert die Seite und die Fernbedienung erscheint.
- **YouTube:** Ist die Seite ein YouTube-Video (`YouTubeLinks.videoId`), heißt der Knopf „In
  YouTube auf dem Fernseher abspielen“ und schickt `youtube` (`OpenYouTube`) mit der Position des
  Players, sonst der Zeitangabe im Link (`?t=90`, `PlayBuilder.youTubeStartMs`). Die
  Fernbedienung zeigt dann nur den Hinweis, mit der TV-Fernbedienung zu steuern, und fragt keinen
  Zustand ab.
- Befehle laufen nacheinander. Bei einem Netzfehler sucht der Controller die Adresse des
  Fernsehers einmal neu (NSD, bekannte Adresse verworfen) und wiederholt den Befehl. `seek_by`
  wiederholt er nur, wenn die Verbindung gar nicht zustande kam; nach einem Lese-Timeout kann der
  Fernseher schon gesprungen sein. Die übrigen Befehle sind wiederholbar.
- Fehler erscheinen in klaren Worten (`Problems`): Fernseher nicht erreichbar, Gerät nicht mehr
  bekannt (neu verbinden), Uhrzeit weicht ab, Meldungen des Fernsehers (`failed`) wörtlich.
  Fehler aus Befehlen und dem Proxy bleiben stehen, bis die Nutzerin sie schließt oder einen neuen
  Befehl gibt; die sekündliche Abfrage ersetzt nur Meldungen, die selbst aus dem Status kommen.
  Ist der Proxy für ein Video gescheitert, wird er dafür nicht noch einmal angeboten.

## Fernbedienung

Pause/Weiter (groß), −30/−10/+10/+30 s, Positionsleiste mit Sprung (nur mit bekannter Dauer),
Stopp, Titel und Zustand. Solange sie sichtbar ist und die App vorn ist, fragt sie jede Sekunde
`status` ab. Unten im Browser bleibt eine Leiste „Am Fernseher: …“ mit Knopf zur Fernbedienung.

## Gerätesuche und Kopplung

- NSD `_ponscast._tcp` (ohne Schlusspunkt, ältere NsdManager mögen ihn nicht). Ab Android 14
  `registerServiceInfoCallback` (Adresse bleibt aktuell), darunter `resolveService` nacheinander.
  TXT `id` muss eine gültige Kennung sein, `v` (falls da) gleich `Protocol.VERSION`; IPv4 bevorzugt.
  Die Suche läuft, solange die App sichtbar ist (onStart/onStop); beim Anhalten verwirft sie die
  gefundenen Adressen, weil sie im Hintergrund veralten können. Gespeichert wird die
  Empfänger-ID, die Adresse wird jedes Mal neu gesucht (höchstens 6 s).
- Koppeln: Am Fernseher „Koppeln“ drücken, im Sender den Namen antippen (`startPairing`), PIN in
  sechs Ziffernfelder 40 × 48 dp (`confirmPairing`). Falsche PIN: Die begonnene Kopplung verfällt am
  Fernseher, der Sender beginnt selbst neu, die Nutzerin gibt nur die Zahl noch einmal ein.
- Gekoppelte Fernseher (`PairedReceiver` samt Kanalschlüssel) liegen in
  `noBackupFilesDir/receivers.bin`, verschlüsselt mit AES-256-GCM, Schlüssel im Android Keystore
  (`KeystoreSealer`). Fehlt der Schlüssel oder ist die Datei kaputt, beginnt die Liste leer. Ein
  Laufzeitfehler des Keystores beim Laden kann vorübergehend sein: Dann bleibt die Datei für diese
  Sitzung unangetastet (Änderungen nur im Speicher, mit Hinweis), der nächste Start liest neu.
  „Entfernen“ schickt `forget` (so gut es geht) und löscht lokal. Speichern läuft im Hintergrund
  und wirft nie: Scheitert es (Speicher voll, Keystore-Schlüssel ungültig), gilt die Änderung bis
  zum Schließen der App und ein Hinweis erscheint (auch nach dem Koppeln).
- Die Sender-ID wird einmal erzeugt (SharedPreferences), der Name ist das Gerätemodell.

## Transport

`HttpTransport`: `HttpURLConnection` zu `http://<ip>:<port>`, nie über einen System-Proxy,
Verbindungs-Timeout 5 s, Lese-Timeout 10 s, Antwort höchstens `MAX_BODY_BYTES` + 1 Byte (damit
`SenderClient` Übergröße erkennt). Kein Streaming-Modus: sonst liefert `getResponseCode` bei 401
eine `HttpRetryException` statt des Fehlerkörpers. Netzfehler kommen als `IOException`.
Klartext-HTTP erlaubt die Network-Security-Config (Inhalt ist auf Protokollebene verschlüsselt;
der Browser öffnet auch Seiten ohne HTTPS).

## Proxy-Modus (Rückfall)

Meldet der Fernseher `ERROR` (z. B. „HTTP 403: …“), bietet die Fernbedienung „Über das Tablet
abspielen“ an. Dann:

- `ProxyServer` lauscht nur auf der eigenen WLAN-Adresse (`LocalAddress.towards(tv)`), zufälliger
  Port, und nimmt nur Verbindungen von der IP des Fernsehers an.
- Pfade `/p/<token>/<id>/<name>`: `token` (128 Bit) ist geheim je Sitzung, `id` steht für eine
  Adresse, die der Proxy selbst vergeben hat (Einstieg, umgeschriebene Playlists; höchstens 8192,
  älteste fallen weg). Fremde Adressen lassen sich nicht abrufen. `name` ist der letzte Pfadteil
  der Quelle, damit Player die Endung sehen.
- Nur GET und HEAD, höchstens 8 Verbindungen, Kopf höchstens 16 KiB. `Range` (geprüft) geht
  durch; zurück kommen Status, `Content-Type`, `Content-Length`, `Content-Range`, `Accept-Ranges`,
  `Last-Modified`, `ETag`. Weiterleitungen folgt der Proxy selbst (höchstens 5, nur http/https).
- Je Anfrage an die Quelle: Referer, Origin und User-Agent der Seite, `Accept-Encoding: identity`
  und Cookies aus dem `CookieManager`, aber nur an Adressen derselben Website wie die Quelle (eine
  Playlist kann sonst Cookies fremder Seiten mitschicken lassen). Header-Werte mit Zeichen
  außerhalb von ASCII fallen weg (`HttpURLConnection` lehnt sie ab).
- Liegt die Quelle im Internet, lehnt der Proxy Ziele im Heimnetz mit 403 ab (privat, Loopback,
  Link-Local, IPv6-ULA, CGNAT; geprüft nach Namensauflösung, auch bei Weiterleitungen). Ein
  DNS-Rebinding zwischen Prüfung und Verbindung ist nicht abgefangen. Liegt die Quelle selbst im
  Heimnetz, gilt die Sperre nicht.
- Fehler in einer Verbindung (auch Laufzeitfehler der Plattform) beenden nur diese Verbindung,
  nie die App.
- **HLS:** Playlists (Endung `.m3u8` oder Typ `mpegurl`, höchstens 4 MiB) werden umgeschrieben
  (`HlsRewriter`): Varianten, Segmente und alle `URI="…"` (Schlüssel, Init-Segmente, Tonspuren)
  zeigen auf den Proxy, relativ aufgelöst gegen die endgültige Adresse. `skd:`- und andere
  Nicht-http-Adressen bleiben stehen. Playlists bekommen nie einen `Range`-Header; antwortet eine
  Playlist ohne `.m3u8` in der Adresse auf `Range` mit 206, holt der Proxy sie ganz und schreibt
  sie um. DASH wird nicht umgeschrieben (geht nur direkt).
- `ProxyService`: Vordergrunddienst Typ `mediaPlayback` (das Tablet liefert Wiedergabe aus, auch
  bei gesperrtem Bildschirm), hält WLAN- und CPU-Sperre und endet bei Stopp, beim nächsten Video
  oder nach 2 Stunden ohne Anfrage des Fernsehers (ein pausierter Player fragt nichts an und soll
  danach weiterlaufen). Der Dienst beendet sich selbst, sobald kein Server mehr läuft; scheitert
  sein Start, wird der Server sofort geschlossen. Das Video läuft im Heimnetz unverschlüsselt.

## Berechtigungen

| Berechtigung | Wofür |
| --- | --- |
| `INTERNET` | Browser, Befehle, Proxy, Update |
| `ACCESS_LOCAL_NETWORK` | ab Android 17 Laufzeitberechtigung für Geräte im Heimnetz; die App fragt mit kurzer Erklärung im Bildschirm „Fernseher“, die Suche startet erst danach |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Proxy-Dienst |
| `WAKE_LOCK` | WLAN- und CPU-Sperre im Proxy-Modus |
| `POST_NOTIFICATIONS` | Benachrichtigung des Proxy-Dienstes; gefragt beim ersten „Über das Tablet abspielen“ |
| `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` | aus dem Modul `update` |

## Update

Beim Start und danach höchstens alle 6 Stunden `Updater.check()` (nicht in Debug-Builds, die sich
nicht aus Releases aktualisieren lassen). Ein verfügbares Update steht im Bildschirm „Fernseher“
mit Knopf; fehlt die Freigabe „Unbekannte Apps installieren“, öffnet der Knopf die Einstellung.
Verlangt Android eine Bestätigung, zeigt die App den Systemdialog, sobald sie vorn ist.

## Annahmen und Grenzen

- Seiten mit DRM (Widevine) oder reinen Media-Source-Streams ohne Manifest-Adresse lassen sich
  nicht senden; dann bleibt „Bildschirm übertragen“.
- Bindet der Videoserver die Freigabe an die IP des Tablets, hilft nur der Proxy-Modus; bei DASH
  geht das nicht.
- Texte stehen direkt im Compose-Code (nur Deutsch).
