# Project context

The current truth about Tillroll, kept under 2 pages. Update the parts your change affects.

## What it is

A private, local-first Android app for receipts and spending. Key features: automatic capture of Google Pay payments
from Google Wallet notifications (ADR 0005), on-device receipt scanning (ADR 0004), categories and monthly limits,
export in an open layout (ADR 0006). Distributed as a signed APK (ADR 0010). iOS and a desktop/web dashboard are later.

## Status

Phase 2 contract steps (2.0a domain, 2.0b app shell) and 3A release pipeline (ADR 0070) started 2026-12-16. Phase 1
(Spikes): 1A Google Pay listener, 1B scan pipeline, 1C storage and security run in parallel. 0A and 0B are done; the
0C receipt set is still open (ADR 0012). The delivery plan (phases, steps and their gate criteria) is
kept by the owner outside the repository; each PR restates its step's gate criteria in the "Gate evidence" table,
so the repository stays self-contained.

## Modules

| Module | What lives there |
|---|---|
| `:shared` | Domain logic and Compose Multiplatform UI. KMP with `com.android.kotlin.multiplatform.library`. Tests in `commonTest` run as Android host tests; JVM-only tests (file access) go in `androidHostTest`. `receipt/` holds the OCR JSON format and parser v0 (ADR 0020). `ui/` holds the app shell (ADR 0060): `theme/`, `navigation/` (`Route`, `Navigator`), `components/`, `screens/` and `TillrollApp` |
| `:androidApp` | Android shell: `MainActivity`, manifest, later the notification listener service and platform integrations. `src/debug` holds the spike 1B scan screen (debug builds only). `src/testDebug` holds the UI tests (Robolectric + Roborazzi, ADR 0061); `screenshots/` their reference images |
| `:spikes:storage` | Spike 1C, throwaway: Room 3 and SQLDelight on SQLCipher, Keystore-wrapped key, export. Delete in step 2.0a |

## Commands

| Task | Command |
|---|---|
| Quality gate (before every finishing commit) | `scripts/gate.sh` → must end with `GATE OK` |
| Unit tests only | `./gradlew :shared:testAndroidHostTest` |
| Format Kotlin | `./gradlew ktlintFormat` |
| Debug APK | `./gradlew :androidApp:assembleDebug` → `androidApp/build/outputs/apk/debug/` |
| Release | add a `## [X.Y.Z]` section to `CHANGELOG.md`, merge, then tag `main` with `vX.Y.Z` and push the tag (ADR 0070) |
| Make the signing keys (owner, once; needs `openssl` and `gh`) | `scripts/make-signing-keys.sh` → `~/tillroll-keys`, back it up |
| Install on a phone (USB debugging on) | `./gradlew :androidApp:installDebug` |
| Install the latest green CI APK (no local build; needs `gh` and `adb`) | `scripts/install-ci-apk.sh [branch]` (default `main`) |
| Check and pin the receipt set (0C) | `scripts/check-receipts.py <folder> [--write]`, see `test-fixtures/README.md` |
| Docs and retro shape | `scripts/check-docs.sh` |
| UI tests only (screenshots verified) | `./gradlew :androidApp:testDebugUnitTest -Proborazzi.test.verify=true` |
| Accept new or changed screenshots from the failed CI run of HEAD (needs only `gh`) | `scripts/accept-screenshots.sh`, then review `git diff` and commit |
| Copy OCR files from the phone (spike 1B screen) | `scripts/pull-ocr.sh <0C folder>` |
| Receipt accuracy per country on the 0C set | `scripts/receipt-report.sh <0C folder>` (needs the Android SDK) |
| Spike 1C device proof (emulator or phone; reboots it; downloads the APK from CI without a local build, needs `gh`) | `scripts/spike-1c-device.sh` |

CI (`.github/workflows/ci.yml`) runs the gate on JDK 21 on every PR and uploads the debug APK as an artifact, signed
with the fixed debug key from the `DEBUG_KEYSTORE_BASE64` secret (ADR 0071). On failure it uploads the reports and new
screenshots, and prints the screenshots and full test failures to the log.
`.github/workflows/release.yml` on a `vX.Y.Z` tag builds the signed R8 APK, checks on an emulator that it updates the
previous release with data kept (`scripts/upgrade-check.sh`) and publishes a GitHub Release; on PRs it runs the same
checks with a throwaway key.
`.github/workflows/spike-1c.yml` runs the spike 1C device proof on an emulator when `spikes/storage` changes.
`.github/workflows/pr-retro.yml` fails a PR whose body has no `## Retro` section.

## Conventions

- Versions only in `gradle/libs.versions.toml`. GitHub Actions pinned by commit SHA with the version in a comment.
- Package root `app.tillroll`. Application id `app.tillroll`; debug builds `app.tillroll.debug` (ADR 0071). minSdk 26,
  compileSdk 37.1, targetSdk 36. Version from the release tag (`-Ptillroll.version`), default `0.0.1`.
- Signing keys only in GitHub secrets and the owner's backup, never in the repository (ADR 0070).
- Money as integer minor units plus an ISO 4217 currency (`EUR`, `USD`), never floating point (ADR 0013, enforced
  in step 2.0a). Receipts and payments come from Italy and the US.
- Storage (ADR 0040): Room 3 on SQLCipher's `androidx.sqlite` driver; a Keystore key wraps the data key; images are
  AES-GCM files. Never open the database file with the framework SQLite: it deletes files it reads as corrupt.
- UI (ADR 0060): fixed Material 3 colours from one seed, light and dark, no dynamic colour. One back stack with
  Overview at the root; a new screen adds a `Route`, an `entry` in `TillrollApp` and a case in `ScreensTest`.
  Screens take callbacks, not the navigator. Strings live in `ui/Strings.kt`.
- Every screen has light and dark screenshots and passes the accessibility checks (ATF plus labels and 48 dp
  targets). Record references only from CI (ADR 0061).
- Agent rules: `AGENTS.md` (mirrored for other tools in `.github/`, `.cursor/`, `.clinerules/`, `.windsurf/`,
  `.opencode/`). Process: `CONTRIBUTING.md`.

## Environment quirks

- Cloud agent sandboxes may not reach `dl.google.com`: AGP, the Android SDK and every Compose artifact fail to
  resolve there, so Android and UI builds are verified in CI only. Maven Central and the Gradle plugin portal work.
  The sandbox also cannot download Actions artifacts; read job logs with `gh api` instead.

## Device quirks

- The owner's Pixel runs Android Advanced Protection, which blocks installing APK files on the phone. Install over
  `adb` instead (commands above). CI debug builds share one key (ADR 0071) and update in place. An install
  still fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` over a copy with another key (older builds, fork PRs): then
  uninstall first (app data is lost).
- The spike 1A logger is installed as `app.tillroll` with a one-off key: pull its log before installing a release.
- App data is credential-encrypted: after a reboot the app can read its database only once the phone is unlocked.
- Open question for spike 1A: whether Advanced Protection lets an `adb`-installed app get notification access.
- Receipt scanning (spike 1B, ADR 0020): debug builds add a second launcher icon, "Tillroll scan spike". It writes
  `<image>.ocr.json` to the app's private `files/ocr`; `scripts/pull-ocr.sh` reads it with
  `adb run-as app.tillroll.debug`, which works only on debug builds. Real OCR files are personal data and stay outside git.
