# Architektur

## Zweck

Videos von Webseiten werbefrei auf einem Android-TV abspielen, ausgewählt auf einem Tablet oder
Handy. Das Casten aus dem Browser scheitert oft, weil der Fernseher nur die Video-Adresse bekommt
und sie ohne Sitzung (Cookies, Referer) nicht laden darf. Pons Cast schickt deshalb Adresse **und**
Header, und der Fernseher spielt mit einem eigenen Player ab.

## Teile

| Teil | Wo | Aufgabe |
| --- | --- | --- |
| `sender` | Tablet, Handy | Browser (WebView) mit Werbefilter und Pop-up-Sperre; erkennt Videos, schickt sie samt Headern an den Fernseher, YouTube an die YouTube-App des Fernsehers; Fernbedienung; Rückfall: Video selbst durchreichen (Proxy-Modus, auch HLS) ([sender.md](sender.md)) |
| `receiver` | Android-TV | HTTP-Steuerserver als Vordergrunddienst, Anmeldung per NSD, Start beim Einschalten und nach Updates; Wiedergabe mit Media3 ExoPlayer über OkHttp und den mitgeschickten Headern, YouTube-Links an die YouTube-App; zeigt die PIN zum Koppeln; hält die gemeinsamen Lesezeichen und bietet dafür eine geschützte Webseite im Heimnetz ([receiver.md](receiver.md)) |
| `protocol` | beide | Nachrichten, Kopplung, Verschlüsselung, Prüfungen; reines Kotlin, ohne Android testbar |
| `update` | beide | Auto-Update aus den GitHub-Releases ([update.md](update.md)) |
| `dist` | Build | sammelt beide APKs und AABs unter den Namen, die der Updater erwartet |

## Ablauf

1. Der Empfänger meldet sich im Netz als `_ponscast._tcp.` an (NSD/mDNS) und lauscht auf HTTP.
2. Der Sender findet ihn, der Nutzer öffnet am Fernseher „Koppeln“, gibt die angezeigte PIN am
   Tablet ein. Danach haben beide einen gemeinsamen Schlüssel ([protocol.md](protocol.md)).
3. Der Nutzer surft im Sender-Browser. Erkennt der Sender ein Video (Netzwerkanfragen und
   `<video>`-Elemente), bietet er „Auf dem Fernseher abspielen“ an.
4. Der Sender schickt `play` mit Adresse, Referer, Cookies und User-Agent verschlüsselt an den
   Empfänger. Der Fernseher lädt das Video direkt vom Server der Seite.
5. Lässt der Videoserver den Fernseher trotzdem nicht zu (z. B. an die Adresse des Tablets
   gebunden), reicht der Sender das Video im Proxy-Modus selbst durch: `play` zeigt dann auf eine
   Einmal-Adresse des Senders im Heimnetz; HLS-Playlists schreibt der Sender dafür um.
6. YouTube-Seiten gehen als `youtube`-Befehl an die YouTube-App des Fernsehers.

## Entscheidungen

- **Eigenes Protokoll statt Cast/DLNA:** braucht keine Google-Dienste und kein Konto, transportiert
  Header, und beide Seiten sind unter eigener Kontrolle. Kompatibilität zu anderen Cast-Apps ist
  kein Ziel.
- **Verschlüsselt im Heimnetz:** Cookies sind Zugangsdaten. Deshalb laufen Befehle nur
  verschlüsselt und authentisiert (AES-256-GCM mit Schlüssel aus der Kopplung).
- **Protokoll-Logik ohne HTTP-Bibliothek:** `ReceiverEngine` und `SenderClient` arbeiten auf
  `HttpRequest`/`HttpResponse`; welchen Server bzw. Client die Apps nutzen, entscheiden die
  Schritte 02 und 03.
- **Zwei Apps in einem Repo:** gemeinsame Version, gemeinsames Protokoll, ein Release mit beiden
  APKs. Der Gruppen-Workflow kennt nur ein Modul, deshalb sammelt `dist` beide.
- **minSdk 24:** deckt ältere Fernseher und Tablets ab; Kryptografie nur aus der Plattform
  (P-256, AES-GCM, HMAC), weil X25519 erst ab Android 13 da ist.

## Annahmen

- Sender und Empfänger sind im selben Heimnetz und erreichen sich direkt (kein Client-Isolation-WLAN).
- Die Uhren weichen höchstens zwei Minuten voneinander ab (beide holen die Zeit aus dem Netz).
- Die Erstinstallation läuft per ADB ([install.md](install.md)), danach aktualisieren sich die
  Apps selbst.
