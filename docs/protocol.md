# Protokoll (Version 1)

Code: `protocol/` (Paket `de.axelcypher.pons.protocol`). Der Empfänger ist HTTP-Server, der Sender
Client. Alle Körper sind JSON (`application/json; charset=utf-8`), höchstens 64 KiB.

## Finden

Der Empfänger meldet sich per NSD/mDNS als `_ponscast._tcp.` an (Vorgabe-Port 47610, maßgeblich ist
der angemeldete Port). Der Sender merkt sich die `receiverId` aus `/v1/info`, nicht die Adresse.

## Endpunkte

| Methode, Pfad | Körper | Antwort | Anmeldung |
| --- | --- | --- | --- |
| `GET /v1/info` | – | `Info` | keine |
| `POST /v1/pair/start` | `PairStart` | `PairStarted` | keine, nur bei offener Kopplung |
| `POST /v1/pair/confirm` | `PairConfirm` | `PairConfirmed` | Beweis der PIN |
| `POST /v1/command` | `Envelope` (Befehl) | `Envelope` (Antwort) | Kopplungsschlüssel |

Fehler ohne Verschlüsselung kommen als `{"error":"<ErrorCode>","message":"…"}` mit dem HTTP-Status
des Codes (`ErrorCode.httpStatus`): `BAD_REQUEST` 400, `UNAUTHORIZED` 401, `PAIRING_CLOSED` und
`PAIRING_FAILED` 403, `NOT_FOUND` 404, `METHOD_NOT_ALLOWED` 405, `REPLAYED` und `CLOCK_SKEW` 409,
`PAYLOAD_TOO_LARGE` 413, `UNSUPPORTED` 422, `TOO_MANY_ATTEMPTS` 429, `INTERNAL` 500.

## Kopplung

1. Am Fernseher „Koppeln“: `ReceiverEngine.openPairing()` erzeugt eine sechsstellige PIN, gültig
   5 Minuten. Der Fernseher zeigt sie an.
2. `pair/start`: Der Sender schickt `senderId`, `senderName` und einen frischen öffentlichen
   P-256-Schlüssel (X.509, Base64url). Der Empfänger antwortet mit `pairingId`, `receiverId`,
   `receiverName` und seinem frischen öffentlichen Schlüssel. Fremde Schlüssel werden geprüft
   (Kurve, Punkt auf der Kurve).
3. Beide berechnen das ECDH-Geheimnis und das Transkript
   `T = SHA-256("pons-cast/v1/pair" ‖ pairingId ‖ senderId ‖ senderName ‖ senderKey ‖ receiverId ‖ receiverName ‖ receiverKey)`
   (Teile mit `\n` getrennt). Daraus
   `HKDF-SHA256(ikm = ECDH, salt = SHA-256("pons-cast/v1/pin\n" + PIN), info = "pons-cast/v1/keys\n" ‖ T)`
   mit 64 Bytes: die ersten 32 sind der **Kanalschlüssel**, die zweiten 32 der **Bestätigungsschlüssel**.
4. `pair/confirm`: Der Sender schickt `proof = HMAC(Bestätigungsschlüssel, "pons-cast/v1/proof/sender\n" ‖ T)`.
   Passt er, speichert der Empfänger den Sender (`PairedSenderStore`), schließt die Kopplung und
   antwortet mit seinem eigenen Beweis (`…/proof/receiver`), den der Sender prüft.
5. Falsche PIN: Die begonnene Kopplung verfällt (neu mit `pair/start`). Nach 5 Fehlversuchen
   schließt der Empfänger die Kopplung; dann braucht es eine neue PIN. Zwischen `start` und
   `confirm` dürfen höchstens 2 Minuten liegen. Höchstens 4 Kopplungen gleichzeitig; ein neues
   `start` desselben Senders ersetzt seine offene, ist die Liste voll, kommt `PAIRING_FAILED`.
   `pair/start` prüft zuerst, ob die Kopplung offen ist, und rechnet erst dann.

Eine PIN koppelt genau einen Sender. Ein Sender kann mehrere Empfänger koppeln und umgekehrt.

## Befehle

`POST /v1/command` trägt einen `Envelope`:

```json
{"sender":"<senderId>","time":1800000000000,"nonce":"<12 Bytes IV, Base64url>","data":"<AES-256-GCM, Base64url>"}
```

- Verschlüsselt mit dem Kanalschlüssel, IV zufällig je Nachricht, Tag 128 Bit.
- AAD: `"pons-cast/v1" \n Richtung \n Pfad \n senderId \n time \n nonce \n requestNonce` mit Richtung
  `request` bzw. `reply`; `requestNonce` ist bei Anfragen leer, bei Antworten der IV der Anfrage.
  So passt eine Antwort nur zu ihrer Anfrage, und eine Anfrage kann nicht als Antwort durchgehen.
- Der Empfänger entschlüsselt zuerst und prüft dann die Zeit (höchstens 2 Minuten Abweichung,
  sonst `CLOCK_SKEW`) und den IV gegen die Replay-Sperre (sonst `REPLAYED`). Hält die Sperre schon
  4096 noch gültige IVs, lehnt er weitere Befehle mit `TOO_MANY_ATTEMPTS` ab, statt alte zu verdrängen.
- Hat der Empfänger den Befehl entschlüsselt und angenommen, ist die Antwort ein verschlüsselter
  `Envelope` mit einem `Reply`, auch bei ungültigen Befehlen (`failed`). Fehler davor
  (`UNAUTHORIZED`, `BAD_REQUEST`, `CLOCK_SKEW`, `REPLAYED`, `TOO_MANY_ATTEMPTS`) kommen als
  Klartext-`ErrorBody`; sie sind nur Hinweise, ein aktiver Angreifer kann sie vortäuschen.
  `SenderClient` wirft sie als `ProtocolException`, Netzfehler des `Transport` unverändert.

Klartext der Befehle (Feld `type`):

| Befehl | Felder |
| --- | --- |
| `play` | `url`, `headers` (Map), `mimeType`?, `title`?, `startMs` |
| `youtube` | `videoId` (11 Zeichen), `startMs` |
| `pause`, `resume`, `stop`, `status` | – |
| `seek` | `positionMs` |
| `seek_by` | `deltaMs` (negativ = zurück) |
| `forget` | – (der Empfänger vergisst den Sender) |
| `bookmarks` | – (Antwort: die gemeinsame Lesezeichen-Liste, siehe unten) |

`youtube` öffnet das Video in der YouTube-App des Fernsehers statt im eigenen Player: YouTube
liefert keine abspielbare Adresse, und die App kennt Anmeldung und Abo der Nutzerin. Der Sender
erkennt YouTube-Links mit `YouTubeLinks.videoId(url)` (watch, youtu.be, shorts, embed, live) und
übernimmt die Startzeit aus `t=`/`start=` mit `YouTubeLinks.startMs(url)`. Pause,
Spulen und Status gelten nur für den eigenen Player. Der Empfänger stoppt den eigenen Player,
öffnet die YouTube-App (kein Browser als Ersatz) und antwortet `done`; fehlt sie, `failed` mit
`UNSUPPORTED`.

Antworten: `{"type":"status","state":"PLAYING","positionMs":…,"durationMs":…,"title":…,"message":…}`,
`{"type":"done"}` oder `{"type":"failed","code":"…","message":"…"}`. Zustände: `IDLE`, `LOADING`,
`PLAYING`, `PAUSED`, `ENDED`, `ERROR`. Unbekannte Felder werden ignoriert (neuere Gegenstellen).
Ein Empfänger, der einen Befehl nicht kennt, antwortet `failed` mit `UNSUPPORTED`.

### Lesezeichen

Der Fernseher hält eine gemeinsame Lesezeichen-Liste; alle gekoppelten Sender zeigen sie auf ihrer
Startseite. Gepflegt wird sie nur am Fernseher (Webseite mit eigenem Zugangscode, Schritt 06), es
gibt keine Schreibbefehle im Protokoll. Antwort auf `bookmarks`:

```json
{"type":"bookmarks","revision":3,"items":[{"id":"<Kennung>","title":"Mediathek","url":"https://example.org/"}]}
```

- `id`: vergibt der Fernseher (Base64url, 16 bis 64 Zeichen), bleibt beim Umbenennen und
  Verschieben gleich. `revision` zählt jede Änderung hoch, beginnt bei einer Neuinstallation aber
  wieder bei 0; Sender vergleichen deshalb die Einträge.
- Grenzen: höchstens 60 Einträge, Adresse höchstens 2048 Zeichen (Prüfung wie `url` bei `play`,
  dazu keine Zugangsdaten `user@`), Titel 1 bis 100 Zeichen ohne Steuerzeichen, keine doppelten
  Kennungen oder Adressen, die ganze Antwort als JSON höchstens 40 KiB. Verschlüsselt und in
  Base64 bleibt sie so unter der Körpergrenze von 64 KiB.
- `Bookmarks` hat die Änderungen als reine Funktionen für den Fernseher: `add(title, url, newId)`
  (leerer Titel → Host der Adresse, Titel werden bereinigt und gekürzt), `rename(id, title)`,
  `remove(id)`, `move(id, delta)` (bleibt am Rand stehen, ohne Wirkung kommt dieselbe Liste
  zurück). Jede liefert eine neue Liste mit `revision + 1` oder wirft `BAD_REQUEST` (ungültig,
  doppelt, „Lesezeichen-Liste ist voll“) bzw. `NOT_FOUND` (unbekannte Kennung).
  `Bookmarks.requireValid(list)` prüft eine geladene Liste ganz.
- Sender zeigen nur `usableItems()`: Ungültige oder doppelte Einträge (etwa von einem neueren
  Fernseher mit anderen Grenzen) fallen einzeln weg. Antwortet ein älterer Fernseher `UNSUPPORTED`,
  zeigt der Sender nur seine eigenen Lesezeichen.

## Prüfungen (`Validation`)

- `url`: nur `http`/`https` mit Host, höchstens 8192 Zeichen, keine Leer- oder Steuerzeichen,
  nicht der Fernseher selbst (`localhost`, `127.0.0.0/8`, `0.0.0.0/8`, `::1`, `::`, auch als
  IPv4-gemappte IPv6-Adresse oder mit Punkt am Ende). Endet der Host auf eine Zahl, muss er eine
  IPv4-Adresse in normaler Schreibweise sein (`127.1`, `2130706433`, `0x7f.0.0.1` werden
  abgelehnt). Der Host wird zuerst per IDNA nach ASCII gebracht (Umlaute → Punycode, Vollbreiten-
  Zeichen → ASCII); danach sind nur `a-z`, `0-9`, `-`, `_` und `.` erlaubt, also auch keine
  Prozentkodierung, und `xn--`-Labels nur, wenn sie zu echtem Unicode dekodieren. Adressen im Heimnetz sind erlaubt (Proxy-Modus).
  Das ist Schutz in der Tiefe: DNS-Namen, die auf Loopback zeigen, Weiterleitungen und die eigene
  LAN-Adresse des Fernsehers sieht diese Prüfung nicht. Der Player prüft deshalb die tatsächliche
  Zieladresse jeder Verbindung, bevor er Header sendet, auch nach Weiterleitungen und bei
  IP-Adressen ([Schritt 02](steps/02-receiver.md)). Ein OkHttp-`Dns` allein reicht nicht, weil
  OkHttp ihn für IP-Adressen nicht fragt.
- `headers`: nur `Referer`, `Origin`, `Cookie`, `User-Agent`, `Accept`, `Accept-Language`, ohne
  Zeilenumbrüche, je Wert höchstens 8192 Zeichen, zusammen höchstens 16384, keine Doppelten.
- `mimeType` als Medientyp, `title` höchstens 300 Zeichen ohne Steuerzeichen, Positionen 0 bis 30
  Tage, `seek_by` höchstens 24 Stunden.
- Kennungen: Base64url, 16 bis 64 Zeichen; Namen: 1 bis 64 Zeichen ohne Steuerzeichen.

## Einbindung

- **Empfänger:** `ReceiverEngine(identity, store, handler)`; der HTTP-Server reicht jede Anfrage an
  `handle()` und schickt Status und Körper zurück. `handler` führt geprüfte Befehle aus und wird
  parallel aufgerufen. `store` speichert gekoppelte Sender samt Schlüssel (in der App geschützt,
  z. B. mit einem Schlüssel aus dem Android-Keystore verschlüsselt).
- **Sender:** `SenderClient(identity, transport)`; `transport` schickt eine `HttpRequest` an die
  Adresse des Empfängers. `startPairing()` + `confirmPairing(pin)` liefern einen `PairedReceiver`,
  den die App geschützt speichert; `send()` schickt Befehle. Beide Klassen blockieren.

## Sicherheit und Grenzen

- Ein passiver Mithörer im WLAN erfährt weder Schlüssel noch Befehle (ECDH, AES-GCM).
- Ein **aktiver** Angreifer im selben Netz, der sich während der Kopplung als Empfänger ausgibt
  (eigener NSD-Eintrag), bekommt den PIN-Beweis des Senders und kann die sechsstellige PIN offline
  in Sekunden erraten. Danach kann er sich selbst mit dem echten Fernseher koppeln und alle Befehle
  unbemerkt durchreichen, also auch Cookies mitlesen. Ein PAKE (z. B. CPace) würde das verhindern,
  braucht aber eine weitere Kryptobibliothek. Hingenommen für das Heimnetz der Nutzerin: Der
  Angreifer müsste schon im WLAN sein und genau während der seltenen Kopplung aktiv werden; die
  Kopplung ist nur auf Knopfdruck und höchstens fünf Minuten offen, und der Fernseher listet alle
  gekoppelten Geräte.
- Wer im Heimnetz ist, kann Kopplungen stören (viele `pair/start`, höchstens vier offene je PIN)
  und den Fernseher mit Anfragen belasten. Hingenommen: Es ist ein Ärgernis, kein Zugriff.
- Der Schutz gegen Wiederholung lebt nur im Speicher. Startet der Empfänger neu, ließe sich ein
  mitgeschnittener Befehl aus den letzten zwei Minuten noch einmal ausführen (etwa „Pause“).
  Hingenommen, weil der Angreifer dafür im Netz mitschneiden und den Neustart abpassen müsste und
  nur denselben Befehl erneut auslösen kann.
- `/v1/info` ist ohne Anmeldung lesbar (Name, Version, ob Kopplung offen).
- Das Video selbst lädt der Fernseher wie jeder Browser; im Proxy-Modus läuft es unverschlüsselt
  im Heimnetz.
