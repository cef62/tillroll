# 0011. Build setup: AGP 9 Kotlin Multiplatform layout, ktlint and Android lint, CI on GitHub Actions

- Status: accepted
- Date: 2026-12-07
- Step: 0A

## Context

ADR 0002 picks Kotlin + Compose in a Kotlin Multiplatform (KMP) project. AGP 9 changed how KMP and Android
modules fit together, and the plan named detekt as a linter.

## Options considered

1. One module with `kotlin.multiplatform` + `com.android.application` (the pre-AGP 9 template).
2. `:shared` with `com.android.kotlin.multiplatform.library` and a separate `:androidApp` with `com.android.application`.
3. For linting: ktlint + Android lint + detekt 1.23, or ktlint + Android lint only.

## Decision

- Option 2. AGP 9 does not allow the KMP plugin and the Android application or library plugin in the same module.
  `:androidApp` uses AGP's built-in Kotlin (no `org.jetbrains.kotlin.android`).
- UI lives in `:shared` with Compose Multiplatform, so an iOS target can be added later without moving screens.
- `:shared` runs `commonTest` as Android host tests (`withHostTest`), on the JVM, no device.
- Lint: ktlint (Gradle plugin) and Android lint, both through `./gradlew check`. detekt is left out: its stable 1.23
  line predates Kotlin 2.4 and detekt 2 is still alpha. Revisit when detekt 2 is stable.
- One quality gate, `scripts/gate.sh`, runs locally and in CI and ends with `GATE OK`.
- GitHub Actions pinned by commit SHA with the version in a comment; Dependabot keeps Gradle and Actions current.
- Versions live in `gradle/libs.versions.toml`. Gradle 9.7.0: the newest version both AGP 9.5 (needs 9.6 or later)
  and Kotlin 2.4.21 (tested up to 9.7.0) support. AGP 9.5.3 is above the AGP range JetBrains tested for Kotlin 2.4.21
  (up to 9.3.1); CI is the check, and a Kotlin bump should close the gap.
- compileSdk 37.1 (a minor SDK release, set with `compileSdk { version = release(37) { minorApiLevel = 1 } }`),
  because Compose 1.13 and androidx.core 1.19 refuse anything lower. targetSdk stays 36 until we test 37 behaviour.
- Versioning with Changesets and release workflows are left to step 3A, when there is something to release.

## Consequences

- Debug APKs from CI are signed with a fresh debug key per run, so installing a newer CI build over an older one
  fails and needs an uninstall (data is lost). Fixed release signing comes in step 3A.
- The wrapper has no `distributionSha256Sum` yet: the sandbox could not download the checksum. Add it from a machine
  that can (`./gradlew wrapper --gradle-version 9.7.0 --gradle-distribution-sha256-sum <sum>`).

- The Android build is verified in CI only: the cloud agent sandbox cannot reach `dl.google.com`, where AGP and the
  Android SDK live (see learning 2026-12-07-0A-scaffold).
- Adding iOS later means adding targets to `:shared` and an `iosApp`, not restructuring.
