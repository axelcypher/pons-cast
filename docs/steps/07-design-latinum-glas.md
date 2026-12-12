# 07 – Design „Latinum Glas“ für Sender, Empfänger und Webseite

Status: bestanden (8.6, Versuch 1)
Abhängig von: 03, 06
Komplexität: komplex

## Ziel

Alle Ansichten, Dialoge und Zustände beider Apps und der Lesezeichen-Webseite folgen dem
gemeinsamen Designsystem der Latinum-Apps („Latinum Glas“), so wie es der Auftraggeber am
12.12.2026 in den Mockups freigegeben hat. Das Violett entfällt, Weiß ist der einzige Akzent.
Dazu kommt das neue App-Symbol (P1: Tablet sendet an den Fernseher).

## Kontext (nur diese Dateien lesen)

- docs/design.md (wird in diesem Schritt neu geschrieben, Werte unten)
- docs/sender.md, docs/receiver.md (Aufbau der Oberflächen)
- sender/src/main/kotlin/de/axelcypher/pons/sender/{Theme.kt,MainActivity.kt,ui/*}
- receiver/src/main/kotlin/de/axelcypher/pons/receiver/{Theme.kt,MainActivity.kt,PlayerActivity.kt,ui/*,web/Pages.kt}

## Designwerte

Farben (beide Apps): Text `#F2F2F2`, gedämpft `#A6A6A6`, schwach `#8B8B8B`, aus `#6F6F6F`.
Flächen als Weiß mit 4/8/12/16 % Deckkraft, Linien Weiß 10 %, Feldrand 14 %. Menüs, Dialoge und
Blätter `#0C0C0C` 95 %. Primärer Knopf weiß mit Schrift `#161616`, sonst Fläche 8 % mit Rand 14 %.
Status gedämpft: OK `#7FBF8F`, Info `#8FA8C8`, Warnung `#D6B25E`, Fehler `#E07A7A`; Banner mit
12 % Fläche und 30 % Rand der Statusfarbe. Linien-Symbole (Lucide-Stil), keine gefüllten Symbole.

Hintergrund: Sender zeigt das Hintergrundbild des Systems (`windowShowWallpaper`) unter einem
Schleier `#161616` 72 %; ab Android 12 mit Unschärfe hinter dem Fenster, wo das Gerät sie
anbietet, sonst dichterer Schleier. Empfänger: mitgeliefertes Bild `tv_background` (Nebula,
schon unscharf, grau und getönt).

Größen Sender (dp/sp): Roboto 15, Nebentext 13, Knopf 14/500, Kartentitel 15/600, Seitentitel
20/600, Abschnittskopf 12/600 `#A6A6A6`; Knopf 40 hoch (Touchfläche 48), Innenabstand 16, Ecken 12,
Symbol 18; Symbolknopf 40, Symbol 22; Eingabefeld 40 (mit Beschriftung innen 48), Ecken 12;
Karten 16, Dialoge/Blätter 20; Abstände 12/16, Seitenrand 16.

Größen Empfänger (TV): Text 20, Titel 28/600, fokussierbare Elemente 48 hoch, Fokus = weiße
Fläche mit dunkler Schrift und 3 px weißem Rahmen, Ecken 12, Bildrand 48 seitlich, 32 oben/unten.

## Umfang

- Sender: Theme, Startseite mit Lesezeichen-Kacheln, Browser-Leiste (schmal: Neu laden und Stern
  im Adressfeld, „Fernseher“ als Knopf mit Symbol), Dialoge, Fernseher-Seite (Koppeln, PIN mit
  sechs Feldern, die aufs Handy passen, Fehler, Update-Zustände), Fernbedienung, Hinweise.
- Empfänger: Theme, Startbildschirm (Hinweise als Leiste über die volle Breite unten, Version
  unter den Knöpfen), Koppeln, Name ändern, Meldungen, Player-Einblendung.
- Lesezeichen-Webseite: CSS nach den Sender-Größen, Hintergrund `#161616`.
- App-Symbol P1 beider Apps als Adaptive Icon mit einfarbiger Ebene, Altsymbol für API 24/25,
  TV-Banner neu, Benachrichtigungssymbol passend.
- Nicht dabei: neue Funktionen, einstellbare Akzentfarbe (kommt mit einem späteren Release).

## Akzeptanzkriterien

- Kein Violett und keine alten Farben mehr im Code; alle Werte aus dem Theme der jeweiligen App.
- Jede Ansicht, jeder Dialog und jeder Zustand nutzt die Werte oben.
- Texte und Verhalten unverändert, außer wo die Mockups es ausdrücklich ändern (Leiste, PIN-Felder,
  TV-Hinweise).
- `./gradlew lint testDebugUnitTest :protocol:test :dist:assembleDebug` grün, keine Warnungen
- docs/design.md neu, docs/sender.md und docs/receiver.md wo nötig aktualisiert
- Code-Review mit Note im PR; unabhängiger Review ≥ 8.5
