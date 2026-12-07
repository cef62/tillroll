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
- Versions live in `gradle/libs.versions.toml`.
- Versioning with Changesets and release workflows are left to step 3A, when there is something to release.

## Consequences

- The Android build is verified in CI only: the cloud agent sandbox cannot reach `dl.google.com`, where AGP and the
  Android SDK live (see learning 2026-12-07-0A-scaffold).
- Adding iOS later means adding targets to `:shared` and an `iosApp`, not restructuring.
