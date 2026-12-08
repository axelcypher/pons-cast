# Secrets und Variablen

Werte stehen nie im Repo, nur Name und Vault-Ort. Gesetzt sind sie als Repo-Secrets, gesichert im
Vault (Mount `apps`), Eintrag `server/pons-cast/android`.

| Name | Art | Vault (Mount apps) | Zweck |
| --- | --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Secret | `server/pons-cast/android#ANDROID_KEYSTORE_BASE64` | Release-Keystore (PKCS12), Base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Secret | `server/pons-cast/android#ANDROID_KEYSTORE_PASSWORD` | Passwort des Keystores |
| `ANDROID_KEY_ALIAS` | Secret | `server/pons-cast/android#ANDROID_KEY_ALIAS` | Alias des Schlüssels |
| `ANDROID_KEY_PASSWORD` | Secret | `server/pons-cast/android#ANDROID_KEY_PASSWORD` | Passwort des Schlüssels |
| – | nur Vault | `server/pons-cast/android#ANDROID_KEYSTORE_SHA256` | SHA-256 der Keystore-Datei zur Prüfung beim Wiederherstellen |

Variablen gibt es keine (öffentliches Repo, GitHub-Runner).

## Signierschlüssel

- RSA 4096, PKCS12, einer für beide Apps. Er liegt außerhalb jedes Repos auf dem PC des Nutzers
  und im Vault.
- Zertifikat-SHA-256 beginnt mit `3B:94:FA:5C` und endet mit `12:A3:42`. Mit
  `apksigner verify --print-certs <apk>` lässt sich prüfen, ob eine APK mit diesem Schlüssel
  signiert ist.
- **Nie tauschen:** Mit einem anderen Schlüssel nehmen installierte Apps keine Updates mehr an,
  dann muss jedes Gerät neu per ADB installiert werden.
