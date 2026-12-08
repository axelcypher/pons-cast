# Design

Pons Cast sieht aus wie die Latinum-Apps: dunkle Flächen, Akzent `#7c5cff`, ruhige Typografie,
kurze sachliche Texte auf Deutsch. Maßgeblich ist das Design von Tessera (`axelcypher/tessera-wm`).

| Rolle | Farbe |
| --- | --- |
| Hintergrund | `#0F0F14` |
| Fläche | `#17171F` |
| Akzent | `#7C5CFF` |
| Text | `#ECECF1` |
| Text gedämpft | `#A0A0B2` |

Die Farben stehen je App in `Theme.kt`. Zusätzlich gilt für beide Apps:

- **Fernseher:** Bedienung nur mit Steuerkreuz und OK, sichtbarer Fokus, Schrift ab 20 sp,
  Wiedergabe im Vollbild, Hinweise mit Abstand zum Bildschirmrand (Overscan).
- **Tablet und Handy:** große Bedienelemente (mindestens 48 dp), wenige Schritte bis zum Casten,
  Fernbedienung (Pause, Spulen, Stopp) mit einer Hand erreichbar.
