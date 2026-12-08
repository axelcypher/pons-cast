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
   `confirm` dürfen höchstens 2 Minuten liegen, höchstens 4 Kopplungen gleichzeitig.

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
  sonst `CLOCK_SKEW`) und den IV gegen die Replay-Sperre (sonst `REPLAYED`).
- Antwort ist immer ein verschlüsselter `Envelope` mit einem `Reply`, auch bei ungültigen Befehlen
  (`failed`).

Klartext der Befehle (Feld `type`):

| Befehl | Felder |
| --- | --- |
| `play` | `url`, `headers` (Map), `mimeType`?, `title`?, `startMs` |
| `pause`, `resume`, `stop`, `status` | – |
| `seek` | `positionMs` |
| `seek_by` | `deltaMs` (negativ = zurück) |
| `forget` | – (der Empfänger vergisst den Sender) |

Antworten: `{"type":"status","state":"PLAYING","positionMs":…,"durationMs":…,"title":…,"message":…}`,
`{"type":"done"}` oder `{"type":"failed","code":"…","message":"…"}`. Zustände: `IDLE`, `LOADING`,
`PLAYING`, `PAUSED`, `ENDED`, `ERROR`. Unbekannte Felder werden ignoriert (neuere Gegenstellen).

## Prüfungen (`Validation`)

- `url`: nur `http`/`https` mit Host, höchstens 8192 Zeichen, keine Leer- oder Steuerzeichen,
  nicht der Fernseher selbst (`localhost`, `127.0.0.0/8`, `::1`, `0.0.0.0`).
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
- Ein **aktiver** Angreifer im selben Netz, der sich während der Kopplung dazwischenschaltet, könnte
  die sechsstellige PIN offline erraten. Hingenommen für ein Heimnetz: Die Kopplung ist nur auf
  Knopfdruck und kurz offen, und ein falscher Empfänger fällt beim Abspielen sofort auf.
- `/v1/info` ist ohne Anmeldung lesbar (Name, Version, ob Kopplung offen).
- Das Video selbst lädt der Fernseher wie jeder Browser; im Proxy-Modus läuft es unverschlüsselt
  im Heimnetz.
