# Pons Cast

Your own casting without ads: an Android tablet or phone (**sender**) sends videos from the
browser to an Android TV (**receiver**). The TV plays the video itself, with the page's headers
(Referer, cookies, User-Agent), so that sites also work where casting from the browser fails. No
Chromecast, no DLNA, no cloud: both devices talk to each other directly on the home network.

| Module | Contents |
| --- | --- |
| `protocol` | Pure Kotlin (JVM): messages, pairing by PIN, encryption, checks ([docs/protocol.md](docs/protocol.md)) |
| `update` | Android library: auto-update from the GitHub releases ([docs/update.md](docs/update.md)) |
| `receiver` | App for the Android TV (skeleton, built out in [step 02](docs/steps/02-receiver.md)) |
| `sender` | App for tablet and phone (skeleton, built out in [step 03](docs/steps/03-sender.md)) |
| `dist` | Collects the APKs and AABs of both apps for test builds and releases ([docs/releasing.md](docs/releasing.md)) |

Technical overview: [docs/architecture.md](docs/architecture.md) · Installation via ADB and
updates: [docs/install.md](docs/install.md) · Working rules: [CLAUDE.md](CLAUDE.md).

## Build and check

JDK 21 and an Android SDK (compileSdk 37) are all you need:

```sh
./gradlew lint testDebugUnitTest :protocol:test   # checks as in CI
./gradlew :dist:assembleDebug                     # both apps as debug APKs under dist/build/outputs/apk/debug
```

Signed release builds are produced only in CI (secrets: [docs/secrets.md](docs/secrets.md)).

## Workflow

- Feature PRs go to `dev`; `main` only receives PRs from `dev`. The release is the merge into
  `main` with a new `VERSION`; CI creates the tag `vX.Y.Z` and the GitHub release
  ([docs/releasing.md](docs/releasing.md)).
- CI: `.github/workflows/ci.yml` calls the Android standard workflow from `axelcypher/ci-workflows`.
- Design: dark surfaces, accent `#7c5cff` ([docs/design.md](docs/design.md)).
