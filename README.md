# template-android

Vorlage für Android-Apps: Lint, Unit-Tests, signierte APK und AAB im Release.

## Neues Repo aus diesem Template

1. Auf GitHub „Use this template“, Name nach den Namensregeln der Gruppe.
2. `bootstrap.sh axelcypher/<repo> --group android --thema thema-<bereich>` aus axelcypher/ci-workflows (Topics, Branch `dev`, Branch-Schutz, Runner-Profil, Secrets aus dem Vault).
3. In `.github/repo.yml` das Thema eintragen, diese Anleitung durch die Beschreibung der App ersetzen.
4. App anlegen (Android Studio, Modul `app`) und im Release-`signingConfig` die Umgebungsvariablen lesen: `ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` (Beispiel unten).
5. Weitere Dateien aus Secrets (z. B. `google-services.json`) über `files-base64` in `ci.yml`, Secret-Name `<NAME>_BASE64`.

## Arbeitsweise

- Feature-PRs nach `dev`, `main` bekommt nur PRs aus `dev`, Release nur per Tag (`CHANGELOG.md` vorher ergänzen).
- CI: `.github/workflows/ci.yml` ruft den Gruppen-Workflow aus axelcypher/ci-workflows auf; nichts davon hier nachbauen.
- Secrets: [docs/secrets.md](docs/secrets.md).
- Designschema: Companion-Apps folgen dem Design ihrer Desktop-App (Latinum: tessera).

Regeln: Obsidian-Vault, `homelab-docs/docs/apps/GitHub-Repos nach Gruppen.md`.
