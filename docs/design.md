# Design

Pons Cast folgt dem gemeinsamen Designsystem der Latinum-Apps, „Latinum Glas“ (freigegeben vom
Auftraggeber am 12.12.2026): monochrom, Weiß als einziger Akzent, Flächen aus Glas über einem
Hintergrundbild, Linien-Symbole, kurze sachliche Texte auf Deutsch. Die Werte stehen je App als
Tokens in `Theme.kt`; eine gemeinsame Quelle über die Apps hinweg gibt es nicht. Eine einstellbare
Akzentfarbe ist für ein späteres Release vorgesehen.

## Farben (beide Apps)

| Rolle | Wert |
| --- | --- |
| Text | `#F2F2F2` |
| Text gedämpft / schwach / aus | `#A6A6A6` / `#8B8B8B` / `#6F6F6F` |
| Flächen | Weiß 4 / 8 / 12 / 16 % |
| Linien / Feldrand | Weiß 10 % / 14 % |
| Menüs, Dialoge, Blätter | `#0C0C0C` 95 % |
| Primärer Knopf | Weiß, Schrift `#161616` |
| Status OK / Info / Warnung / Fehler | `#7FBF8F` / `#8FA8C8` / `#D6B25E` / `#E07A7A`, Banner mit 12 % Fläche und 30 % Rand |

## Hintergrund

- **Sender:** Hintergrundbild des Systems (`windowShowWallpaper`) unter einem Schleier `#161616`
  88 %, ab Android 12 mit Unschärfe hinter dem Fenster, wo das Gerät sie anbietet (Mockup: 72 % mit
  Unschärfe; dünner erst, wenn die Unschärfe am Gerät bestätigt ist)
  ([sender.md](sender.md)). Der Browser bleibt undurchsichtig.
- **Empfänger:** mitgeliefertes Bild `tv_background` (Nebula, schon unscharf, grau und getönt), der
  Player ist schwarz.
- **Lesezeichen-Webseite:** `#161616` ohne Bild.

## Größen

| | Sender (Tablet, Handy) | Empfänger (TV, 10-Fuß) |
| --- | --- | --- |
| Schrift | Roboto 15, Nebentext 13, Knopf 14/500, Kartentitel 15/600, Seitentitel 20/600, Abschnittskopf 12/600 gedämpft | Text 20, Titel 28/600 |
| Knöpfe | 40 hoch (Touchfläche 48), Innenabstand 16, Symbol 18 | fokussierbar 48 hoch |
| Symbolknopf / Feld | 40 / 40 (mit Beschriftung innen 48) | – |
| Ecken | Steuerelement 12, Karte 16, Dialog 20 | 12 |
| Abstände | Raster 4, Seitenrand 16, zwischen Gruppen 12 | Bildrand 48 seitlich, 32 oben und unten (Overscan) |
| Fokus | – | weiße Fläche, dunkle Schrift, 3 px weißer Rahmen |

Die Lesezeichen-Webseite nutzt die Sender-Größen.

## App-Symbol

P1 („Tablet sendet an den Fernseher“): weiße Linien mit runden Enden auf Schwarz `#0C0C0C`, Strich
3.2 auf dem 108er-Raster. Adaptive Icon mit einfarbiger Ebene in `mipmap-anydpi-v26`, Altsymbol für
API 24/25 in `mipmap-anydpi`, Benachrichtigungssymbol aus demselben Zeichen mit dickerem Strich,
TV-Banner 320 × 180 mit Zeichen links und „Pons Cast“ als Pfad.

## Bedienung

- **Fernseher:** nur Steuerkreuz und OK, sichtbarer Fokus, Schrift ab 20 sp, Wiedergabe im
  Vollbild, Hinweise als Leiste über die volle Breite unten mit Abstand zum Rand.
- **Tablet und Handy:** wenige Schritte bis zum Casten, Fernbedienung (Pause, Spulen, Stopp) mit
  einer Hand erreichbar; Touchflächen mindestens 48 dp.
