# Auto-Update

Beide Apps aktualisieren sich selbst aus den Releases dieses Repos. Code: Modul `update`
(`de.axelcypher.pons.update`), eingebunden von `receiver` und `sender`.

## Quelle

- `GET https://api.github.com/repos/axelcypher/pons-cast/releases/latest`, ohne Token (das Repo ist
  öffentlich). GitHub erlaubt ohne Token 60 Anfragen je Stunde und Adresse; die Apps prüfen
  deshalb höchstens beim Start und dann alle paar Stunden.
- `releases/latest` liefert nie Entwürfe oder Vorabversionen; der Selektor verwirft sie
  zusätzlich. Testbuilds aus `dev` sind keine Releases und werden nie angeboten.

## Dateinamen

Jedes Release enthält je App eine APK mit festem Namen, erzeugt vom Modul `dist`:

```
pons-cast-<receiver|sender>-<X.Y.Z>-<versionCode>.apk
```

`versionCode` ist die Laufnummer der CI (`CI_VERSION_CODE`), steigt also mit jedem Lauf. Der
Updater vergleicht nur `versionCode`, nicht den Versionsnamen.

## Auswahl (`UpdateSelector`)

Ein Asset kommt nur in Frage, wenn

- der Name zum Muster passt und die richtige App nennt,
- `versionCode` größer ist als der installierte,
- die Größe zwischen 1 Byte und 200 MB liegt,
- die Download-Adresse mit `https://github.com/axelcypher/pons-cast/releases/download/` beginnt.

Von mehreren passenden gewinnt der höchste `versionCode`. Den SHA-256 nimmt der Selektor aus dem
Feld `digest` der GitHub-API (`sha256:<hex>`), falls vorhanden.

## Prüfungen vor der Installation

1. **Download** (`UpdateClient.download`): nur HTTPS, Größe muss exakt stimmen, SHA-256 muss zum
   `digest` passen. Geschrieben wird erst eine `.part`-Datei; bei jedem Fehler bleibt keine Datei
   zurück. Ablage: `cacheDir/updates/` (wird vor jedem Download geleert).
2. **APK** (`ApkVerifier.verify`): Paketname gleich der installierten App, `versionCode` gleich dem
   angekündigten und größer als der installierte, mindestens ein Signaturzertifikat gleich dem der
   installierten App. Die letzte Prüfung macht Android beim Update ohnehin, sie fängt Fehler nur
   früher und mit klarer Meldung ab.

## Installation (`ApkInstaller`)

- Über `PackageInstaller`-Sitzung, Ergebnis über `InstallResultReceiver` (nicht exportiert) als
  `StateFlow<InstallState>`: `Idle`, `Installing`, `NeedsConfirmation(intent)`, `Installed`,
  `Failed(message)`. Bei `NeedsConfirmation` startet die App den Intent (Systemdialog).
- **Ab Android 12 (API 31)** fragt die App mit `setRequireUserAction(NOT_REQUIRED)` nach einer
  stillen Installation. Android erlaubt das nur, wenn alles zutrifft: Die App deklariert
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (im Manifest von `update`), sie aktualisiert sich selbst
  (oder ist Installer of Record), sie hat die Freigabe „Unbekannte Apps installieren“, und ihr
  `targetSdk` ist aktuell. Sonst erscheint der Systemdialog (`NeedsConfirmation`); die App muss ihn
  aus dem Vordergrund starten, ein Hintergrunddienst kann das nicht.
- **Neustart nach dem Update:** Ein Selbst-Update beendet den Prozess. `Installed` kommt dann meist
  nicht mehr an. Wer im Hintergrund laufen muss (der Empfänger-Dienst), startet sich über einen
  Receiver für `ACTION_MY_PACKAGE_REPLACED` neu.
- **Unter Android 12** bestätigt der Nutzer jedes Update einmal im Systemdialog (am TV mit der
  Fernbedienung).
- **Freigabe „Unbekannte Apps installieren“:** `ApkInstaller.canInstall` prüft sie,
  `permissionSettingsIntent` öffnet die passende Einstellung. Auf Android-TVs ist die Einstellung
  oft versteckt; dort setzt man sie bei der Erstinstallation per ADB
  ([install.md](install.md)).

## Einbindung in die Apps

```kotlin
val updater = Updater(context, App.RECEIVER)          // bzw. App.SENDER
val candidate = updater.check() ?: return              // null: nichts Neues
val apk = updater.download(candidate) { bytes -> … }   // prüft Größe, Hash, Paket, Signatur
updater.install(apk)                                   // Zustand über ApkInstaller.state
```

Wann geprüft wird und wie das Update angezeigt wird, entscheiden die Schritte 02 und 03. Vorgabe:
am TV nur außerhalb der Wiedergabe installieren.

## Annahmen und Grenzen

- Nur signierte Release-APKs lassen sich aktualisieren. Wer eine Debug- oder unsignierte APK
  installiert, muss sie vor dem ersten Update deinstallieren.
- Wird der Signierschlüssel getauscht, scheitert jedes Update; dann neu per ADB installieren.
