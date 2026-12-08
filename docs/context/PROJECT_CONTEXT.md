# Project context

The current truth about Tillroll, kept under 2 pages. Update the parts your change affects.

## What it is

A private, local-first Android app for receipts and spending. Key features: automatic capture of Google Pay payments
from Google Wallet notifications (ADR 0005), on-device receipt scanning (ADR 0004), categories and monthly limits,
export in an open layout (ADR 0006). Distributed as a signed APK (ADR 0010). iOS and a desktop/web dashboard are later.

## Status

Phase 0 (Foundations). The delivery plan (phases, steps and their gate criteria) is kept by the owner outside the
repository; each PR restates its step's gate criteria in the "Gate evidence" table, so the repository stays
self-contained.

## Modules

| Module | What lives there |
|---|---|
| `:shared` | Domain logic and Compose Multiplatform UI. KMP with `com.android.kotlin.multiplatform.library`. Tests in `commonTest` run as Android host tests; JVM-only tests (file access) go in `androidHostTest`. `receipt/` holds the OCR JSON format and parser v0 (ADR 0020) |
| `:androidApp` | Android shell: `MainActivity`, manifest, later the notification listener service and platform integrations. `src/debug` holds the spike 1B scan screen (debug builds only) |

## Commands

| Task | Command |
|---|---|
| Quality gate (before every finishing commit) | `scripts/gate.sh` → must end with `GATE OK` |
| Unit tests only | `./gradlew :shared:testAndroidHostTest` |
| Format Kotlin | `./gradlew ktlintFormat` |
| Debug APK | `./gradlew :androidApp:assembleDebug` → `androidApp/build/outputs/apk/debug/` |
| Install on a phone (USB debugging on) | `./gradlew :androidApp:installDebug` |
| Install the latest green CI APK (no local build; needs `gh` and `adb`) | `scripts/install-ci-apk.sh [branch]` (default `main`) |
| Docs and retro shape | `scripts/check-docs.sh` |
| Copy OCR files from the phone (spike 1B screen) | `scripts/pull-ocr.sh <0C folder>` |
| Receipt accuracy per country on the 0C set | `scripts/receipt-report.sh <0C folder>` (needs the Android SDK) |

CI (`.github/workflows/ci.yml`) runs the gate on every PR and uploads the debug APK as an artifact.
`.github/workflows/pr-retro.yml` fails a PR whose body has no `## Retro` section.

## Conventions

- Versions only in `gradle/libs.versions.toml`. GitHub Actions pinned by commit SHA with the version in a comment.
- Package root `app.tillroll`. Application id `app.tillroll`. minSdk 26, compile and target SDK 36.
- Money as integer cents, never floating point (to be enforced in step 2.0a).
- Agent rules: `AGENTS.md` (mirrored for other tools in `.github/`, `.cursor/`, `.clinerules/`, `.windsurf/`,
  `.opencode/`). Process: `CONTRIBUTING.md`.

## Environment quirks

- Cloud agent sandboxes may not reach `dl.google.com`: AGP and the Android SDK do not download there, so Android builds
  are verified in CI only. Maven Central and the Gradle plugin portal work.

## Device quirks

- The owner's Pixel runs Android Advanced Protection, which blocks installing APK files on the phone. Install over
  `adb` instead (commands above). Each CI build has its own debug key: if the install fails with
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, run `adb uninstall app.tillroll` first (app data is lost). Fixed signing comes
  in step 3A.
- Open question for spike 1A: whether Advanced Protection lets an `adb`-installed app get notification access.
- Receipt scanning (spike 1B, ADR 0020): debug builds add a second launcher icon, "Tillroll scan spike". It writes
  `<image>.ocr.json` to the app's private `files/ocr`; `scripts/pull-ocr.sh` reads it with `adb run-as`, which works
  only on debug builds. Real OCR files are personal data and stay outside git.
