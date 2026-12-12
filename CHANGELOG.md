# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). The section of a version is the text of its GitHub release.

## [Unreleased]

## [0.1.0] - 2026-12-12

### Added

- **Foundation:** modules `protocol`, `update`, `receiver`, `sender`, `dist`; CI through the group's Android standard,
  release signing from repo secrets.
- **Protocol:** pairing by PIN (ECDH P-256, HKDF, proofs via HMAC), commands encrypted with AES-256-GCM, replay
  protection, validation of addresses and headers.
- **Auto-update** from the GitHub releases, checking size, SHA-256, package and signature.
- **Sender (tablet, phone):** browser with ad blocker (hosts list) and pop-up blocker, bookmarks, video detection,
  casting with cookies/referer/user agent, YouTube to the TV's YouTube app, remote control, device discovery via NSD,
  pairing by PIN, proxy mode (also HLS), auto-update.
- **Shared bookmarks:** list on the TV, maintained through a web page on the TV with its own access code (home network
  and VPN, lockout after failed attempts); tablet and phone fetch them with the command `bookmarks` and show them on the
  start page.
- **Design “Latinum Glas”** like all Latinum apps: monochrome with white as the accent, glass surfaces over the
  wallpaper (sender) or a calm background (TV), line icons, uniform sizes; applies to all views, dialogs, the bookmarks
  web page and the player. New app icon (tablet casting to the TV) including the TV banner.
