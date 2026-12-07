# 0002. Kotlin with Compose Multiplatform, Android first

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

The key feature, capturing Google Pay payments from notifications, needs a native Android service. iOS may come later. The owner knows TypeScript and React and accepted learning Kotlin.

## Options considered

1. React Native + Expo (TypeScript), with the listener as a Kotlin module.
2. Kotlin + Jetpack Compose, Android only.
3. Kotlin + Compose Multiplatform (KMP), Android first.

## Decision

Option 3. Kotlin everywhere on Android, UI and logic in a KMP module so iOS can be added without a rewrite.

## Consequences

Stable builds and first-party Android APIs (CameraX, ML Kit, WorkManager, Keystore). No over-the-air JS updates: parsing rules ship as a refreshable data file instead (step 3B). A future web dashboard will not share code with the app.
