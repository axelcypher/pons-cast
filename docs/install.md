# Erstinstallation und Updates

Die erste Installation läuft per ADB, danach aktualisieren sich die Apps selbst aus den
GitHub-Releases ([update.md](update.md)). Adressen in diesem Dokument sind Platzhalter.

**Immer die signierte Release-APK aus dem GitHub-Release nehmen** (Name ohne `-debug` oder
`-unsigned`). Android nimmt Updates nur an, wenn sie mit demselben Schlüssel signiert sind; ein
Gerät mit Debug-Build müsste die App erst deinstallieren.

| App | Paket | APK |
| --- | --- | --- |
| Empfänger (TV) | `de.axelcypher.pons.receiver` | `pons-cast-receiver-<X.Y.Z>-<N>.apk` |
| Sender (Tablet, Handy) | `de.axelcypher.pons.sender` | `pons-cast-sender-<X.Y.Z>-<N>.apk` |

## Fernseher (Android TV)

1. Entwickleroptionen freischalten: Einstellungen → Geräteeinstellungen (bzw. System) → Info →
   „Build“ siebenmal mit OK anklicken.
2. In den Entwickleroptionen „USB-Debugging“ bzw. „Netzwerk-Debugging“ einschalten. Der TV lauscht
   dann auf Port 5555. (Google TV ab Android 11 kann stattdessen „Kabelloses Debugging“ mit
   Kopplungscode, siehe Tablet.)
3. Am PC:

   ```sh
   adb connect <tv-ip>:5555
   adb devices -l            # beim ersten Mal am TV „Immer von diesem Computer zulassen“
   adb -s <tv-ip>:5555 install pons-cast-receiver-<X.Y.Z>-<N>.apk
   ```

4. Freigaben, die am TV schwer zu finden sind, per ADB setzen:

   ```sh
   # Selbst-Updates erlauben („Unbekannte Apps installieren“)
   adb -s <tv-ip>:5555 shell appops set de.axelcypher.pons.receiver REQUEST_INSTALL_PACKAGES allow
   # Player aus dem Hintergrund öffnen dürfen (Android 10+ verbietet sonst Activity-Starts aus dem Dienst)
   adb -s <tv-ip>:5555 shell appops set de.axelcypher.pons.receiver SYSTEM_ALERT_WINDOW allow
   # nur Android 17+: Zugriff aufs Heimnetz (Laufzeitberechtigung ACCESS_LOCAL_NETWORK)
   adb -s <tv-ip>:5555 shell pm grant de.axelcypher.pons.receiver android.permission.ACCESS_LOCAL_NETWORK
   ```

5. App einmal starten, damit der Dienst läuft und beim nächsten Einschalten automatisch startet:

   ```sh
   adb -s <tv-ip>:5555 shell am start -n de.axelcypher.pons.receiver/.MainActivity
   ```

   Der Startbildschirm zeigt „Bereit“ und weist auf fehlende Freigaben hin ([receiver.md](receiver.md)).

6. Lesezeichen-Seite: Adresse und Zugangscode stehen auf dem Startbildschirm. Aus der Ferne per
   Bildschirmfoto ablesen und die Seite im Browser öffnen (Heimnetz oder VPN):

   ```sh
   adb -s <tv-ip>:5555 exec-out screencap -p > tv.png
   # ohne VPN-Route auch über ADB weiterleiten, dann http://localhost:47611/ öffnen
   adb -s <tv-ip>:5555 forward tcp:47611 tcp:47611
   ```

## Tablet und Handy

1. Entwickleroptionen freischalten: Einstellungen → Über das Tablet/Telefon (Samsung: →
   Softwareinformationen) → „Build-Nummer“ siebenmal antippen.
2. Entwickleroptionen → „Kabelloses Debugging“ einschalten (ab Android 11). Port und
   Kopplungsport sind zufällig und stehen in diesem Menü.
3. Einmal koppeln: „Gerät über Kopplungscode koppeln“ zeigt Code und Kopplungsport. Am PC:

   ```sh
   adb pair <ip>:<kopplungsport>      # Code eingeben
   adb connect <ip>:<port>            # Port von der Hauptseite „Kabelloses Debugging“
   adb -s <ip>:<port> install pons-cast-sender-<X.Y.Z>-<N>.apk
   adb -s <ip>:<port> shell appops set de.axelcypher.pons.sender REQUEST_INSTALL_PACKAGES allow
   ```

   Per USB geht es genauso mit „USB-Debugging“ und ohne `pair`/`connect`.
4. Die Berechtigung für das Heimnetz (Android 17+) fragt die App beim ersten Start selbst ab.

**Ohne ADB:** APK im Browser des Geräts aus dem GitHub-Release laden und öffnen. Android fragt, ob
der Browser Apps installieren darf (Einstellungen → Zulassen). Warnt Play Protect, „Trotzdem
installieren“. Danach braucht die App selbst einmal „Unbekannte Apps installieren“, die Abfrage
kommt beim ersten Update.

Stolpersteine:

- Samsung (One UI 6+): „Auto Blocker“ blockiert Sideloading und ADB-Installationen
  (Einstellungen → Sicherheit und Datenschutz → Auto Blocker).
- Xiaomi: zusätzlich „Über USB installieren“ in den Entwickleroptionen.

## Danach

- Ab Android 12 aktualisieren sich die Apps ohne Rückfrage (Bedingungen in [update.md](update.md)), darunter bestätigt man jedes Update
  einmal im Systemdialog.
- Das Debugging kann nach der Installation wieder aus; für Updates wird es nicht gebraucht.
