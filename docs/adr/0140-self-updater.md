# 0140. Self-updater: update.json on each release, user-triggered check, PackageInstaller

- Status: accepted
- Date: 2026-12-16
- Step: 3B

## Context

ADR 0010 ships the app as a signed APK from GitHub Releases with an in-app updater: version file, download,
SHA-256 check, system installer. Step 3B's gate: an update from version N to N+1 is tested on a device. Tillroll is
private and local-first and, until this step, asked for no network permission at all. ADR 0070 publishes each
release (APK, `.sha256`, certificate SHA-256) on a `vX.Y.Z` tag. The owner's Pixel runs Advanced Protection, which
blocks installs from unknown sources.

## Options considered

1. Version source: the GitHub REST API (`/releases/latest`, 60 unauthenticated calls an hour, JSON we do not
   control), or a small `update.json` asset on each release, read from the stable
   `releases/latest/download/update.json` redirect.
2. When to check: automatically (on start, daily) or only when the user taps "App updates" in Settings.
3. Installer: `ACTION_VIEW` on a `FileProvider` URI (deprecated path, needs androidx.core) or a `PackageInstaller`
   session.
4. Trust: the hash from `update.json` alone, or also checking the downloaded APK's package, versionCode and signers
   against the installed app before the installer sees it.

## Decision

- `release.yml` publishes `update.json` with every release: `version`, `versionCode` (read from the APK with
  `aapt2`), `url`, `sha256`, `size`. The app reads `releases/latest/download/update.json`; pre-releases (such as the
  rules release, ADR 0141) never become "latest".
- The check runs only when the user taps the Settings row "App updates". The app opens no connection otherwise.
  The manifest gains `INTERNET` and `REQUEST_INSTALL_PACKAGES`.
- The update file is refused unless `sha256` is 64 hex digits, `size` is 1 byte to 200 MB, and the normalised APK
  URL lies under the repository's `releases/download/`. It is an update only when `versionCode` is higher.
- The APK downloads to the cache, capped at the declared size, hashed while streaming; a mismatch deletes it. Then
  its package name, versionCode (equal to the file's and higher than installed) and signing certificates (equal to
  the installed app's) are checked. Only then a `PackageInstaller` session hands it to the system, which asks the
  user to confirm. The APK is deleted after the hand-off and at every start. The session's confirmation intent is
  started by `MainActivity` once it is resumed, never by the broadcast receiver: Android blocks activity starts
  from the background (API 29+), so a user who leaves during the download still sees the dialog on return. The
  first update also walks the user through the system's "Install unknown apps" switch for Tillroll.
- The releases URL is a build property (`-Ptillroll.updateBaseUrl`). Only a build pointed at an `http://` URL (the
  emulator check's local server) allows cleartext traffic.
- `.github/workflows/self-update.yml` builds N and N+1 with a throwaway key against a local server and, on an API 35
  emulator, drives the real UI: a bad hash is refused, then the update installs through the "Install unknown apps"
  switch and the system dialog, keeps
  app data and `firstInstallTime`, and starts (`scripts/self-update-check.sh`).

## Consequences

- The app now holds the network permission. Only the updater uses it, only on a tap; a future feature that wants
  the network needs its own ADR.
- Every release must carry `update.json`, or installed apps see no update (v0.1.0 has no updater, so nothing is
  lost there).
- On a phone with Advanced Protection, Android blocks the install step for apps from outside Play: the updater
  finds and verifies the update, but the owner installs it over `adb` (`scripts/install-ci-apk.sh` or
  `adb install -r`). G3 ("updates once through the self-updater") must be run on a phone without Advanced
  Protection or waived by the owner.
- The signer check reads `getPackageArchiveInfo` signing certificates (API 28+) and signatures (API 26-27).
- Learning: docs/context/learnings/2026-12-16-3B-self-updater.md.
