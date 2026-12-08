# Secrets und Variablen

Secrets lassen sich nicht im Template ablegen; `bootstrap.sh` aus axelcypher/ci-workflows setzt sie aus dem Vault (Mount `apps`).
Werte stehen nie im Repo, nur Name und Vault-Ort.

| Name | Art | Vault (Mount apps) | Zweck |
| --- | --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Secret | `server/<app>/android#ANDROID_KEYSTORE_BASE64 (Vorschlag)` | Release-Keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Secret | `server/<app>/android#ANDROID_KEYSTORE_PASSWORD (Vorschlag)` |  |
| `ANDROID_KEY_ALIAS` | Secret | `server/<app>/android#ANDROID_KEY_ALIAS (Vorschlag)` |  |
| `ANDROID_KEY_PASSWORD` | Secret | `server/<app>/android#ANDROID_KEY_PASSWORD (Vorschlag)` |  |

Dazu die Variable `RUNNER_PROFIL` bei privaten Repos (`homelab` oder `switch`), ebenfalls vom Bootstrap.
