# Project context

The current truth about Tillroll, kept under 2 pages. Update the parts your change affects.

## What it is

A private, local-first Android app for receipts and spending. Key features: automatic capture of Google Pay payments
from Google Wallet notifications (ADR 0005), on-device receipt scanning (ADR 0004), categories and monthly limits,
export in an open layout (ADR 0006). Distributed as a signed APK (ADR 0010). iOS and a desktop/web dashboard are later.

## Status

Phase 2 contracts: step 2.0b (app shell) and 3A (release pipeline, ADR 0070) are merged; 3B adds the self-updater
and signed parsing rules (ADR 0140, 0141); 2.0a (domain and data
contract) adds the domain model, export schema and encrypted store. Spikes 1B and 1C are done; 1A (Google Pay) is still
logging payments. The 0C receipt set is pinned (ADR 0012). The delivery plan (phases, steps and their gate criteria) is
kept by the owner outside the repository; each PR restates its step's gate criteria in the "Gate evidence" table,
so the repository stays self-contained.

## Modules

| Module | What lives there |
|---|---|
| `:shared` | Domain logic and Compose Multiplatform UI. KMP with `com.android.kotlin.multiplatform.library`. Tests in `commonTest` run as Android host tests; JVM-only tests (file access) go in `androidHostTest`. `receipt/` holds the OCR JSON format and parser v0 (ADR 0020). `ui/` holds the app shell (ADR 0060): `theme/`, `navigation/` (`Route`, `Navigator`), `components/`, `screens/` and `TillrollApp` |
| `:shared` `domain/` | The domain contract (ADR 0050): `Money`, `Occurrence`, `Expense`, `Category`, `Account`, `Attachment`, `Budget`, the frozen repository interfaces, and the export layout types (ADR 0051) |
| `:data` | Room 3 on SQLCipher behind the repository interfaces (ADR 0052): entities, DAOs, `TillrollData.open`, `DataKey`, encrypted attachment files. Schema exported to `data/schemas/`. Device tests only (`data-device` workflow, API 35 emulator) |
| `:updater` | Self-updater (ADR 0140): `update.json` parsing, verified download, APK checks, `PackageInstaller`; signed parsing rules (`Rules`, `RulesStore`, ADR 0141). Host tests in `androidHostTest`. The UI talks to it through `AppUpdates` in `:shared` `update/` |
| `:androidApp` | Android shell: `MainActivity`, manifest, later the notification listener service and platform integrations. `src/debug` holds the spike 1B scan screen (debug builds only). `src/testDebug` holds the UI tests (Robolectric + Roborazzi, ADR 0061); `screenshots/` their reference images |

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
| Publish new parsing rules (owner; bump `version` in `rules/rules.json` and merge first) | tag `main` with `rules-vN` (N = that version) and push the tag (ADR 0141) |
| Sign a rules file by hand (`$KEYPASS` = keystore password) | `scripts/sign-rules.sh <release.p12> <rules.json>` |
| Docs and retro shape | `scripts/check-docs.sh` |
| UI tests only (screenshots verified) | `./gradlew :androidApp:testDebugUnitTest -Proborazzi.test.verify=true` |
| Accept new or changed screenshots from the failed CI run of HEAD (needs only `gh`) | `scripts/accept-screenshots.sh`, then review `git diff` and commit |
| Copy OCR files from the phone (spike 1B screen) | `scripts/pull-ocr.sh <0C folder>` |
| Receipt accuracy per country on the 0C set | `scripts/receipt-report.sh <0C folder>` (needs the Android SDK) |
| Data device tests (emulator or phone over adb) | `./gradlew :data:connectedAndroidDeviceTest` |

CI (`.github/workflows/ci.yml`) runs the gate on JDK 21 on every PR and uploads the debug APK as an artifact, signed
with the fixed debug key from the `DEBUG_KEYSTORE_BASE64` secret (ADR 0071). On failure it uploads the reports and new
screenshots, and prints the screenshots and full test failures to the log.
`.github/workflows/release.yml` on a `vX.Y.Z` tag builds the signed R8 APK, checks on an emulator that it updates the
previous release with data kept (`scripts/upgrade-check.sh`) and publishes a GitHub Release; on PRs it runs the same
checks with a throwaway key.
A release also publishes `update.json`, the self-updater's version file (ADR 0140).
`.github/workflows/self-update.yml` builds two release versions against a local server and checks on an emulator
that the app updates itself through the system installer and refuses a bad APK and tampered rules
(`scripts/self-update-check.sh`). `.github/workflows/rules.yml` on a `rules-vN` tag signs `rules/rules.json` with the
release key and publishes it on the pre-release `rules` (ADR 0141).
`.github/workflows/data-device.yml` runs the `:data` device tests on an emulator when `data/` or the domain changes.
The gate fails when the build changes `data/schemas/`: a schema change needs a new version and a migration test.
`.github/workflows/pr-retro.yml` fails a PR whose body has no `## Retro` section.

## Conventions

- Versions only in `gradle/libs.versions.toml`. GitHub Actions pinned by commit SHA with the version in a comment.
- Package root `app.tillroll`. Application id `app.tillroll`; debug builds `app.tillroll.debug` (ADR 0071). minSdk 26,
  compileSdk 37.1, targetSdk 36. Version from the release tag (`-Ptillroll.version`), default `0.0.1`.
- Network only for the self-updater, only when the user taps "App updates" (ADR 0140). Parsing rules live in
  `rules/rules.json` (bundled as the asset `rules.json`); read them through `RulesStore.current()`, never the asset
  directly once `:updater` is wired in (ADR 0141).
- Signing keys only in GitHub secrets and the owner's backup, never in the repository (ADR 0070).
- Money as integer minor units plus an ISO 4217 currency (`EUR`, `USD`), never floating point, bounded to ±2^53−1
  (`Money`, ADR 0050). Totals and budgets stay per currency, never converted; totals use the charged amount.
- An expense's month and export folder come from the local date at the place of purchase (`Occurrence.date`), not
  from the phone's current zone. Instants are millisecond precision.
- Repository interfaces in `shared/domain/Repositories.kt` and the export schema `docs/export/export-v1.schema.json`
  are frozen: changing either needs an ADR.
- Storage (ADR 0040): Room 3 on SQLCipher's `androidx.sqlite` driver; a Keystore key wraps the data key; images are
  AES-GCM files. Never open the database file with the framework SQLite: it deletes files it reads as corrupt.
  `TillrollData.open` returns `KeyLost` (and changes nothing) when a database exists without a working key.
  Don't use Room's `@Upsert` or `REPLACE` on tables with a second unique index or cascading children (ADR 0052).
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
- Advanced Protection also blocks the self-updater's install step (ADR 0140): on the owner's Pixel, install
  updates over `adb`.
- The spike 1A logger is installed as `app.tillroll` with a one-off key: pull its log before installing a release.
- App data is credential-encrypted: after a reboot the app can read its database only once the phone is unlocked.
- Open question for spike 1A: whether Advanced Protection lets an `adb`-installed app get notification access.
- Receipt scanning (spike 1B, ADR 0020): debug builds add a second launcher icon, "Tillroll scan spike". It writes
  `<image>.ocr.json` to the app's private `files/ocr`; `scripts/pull-ocr.sh` reads it with
  `adb run-as app.tillroll.debug`, which works only on debug builds. Real OCR files are personal data and stay outside git.
