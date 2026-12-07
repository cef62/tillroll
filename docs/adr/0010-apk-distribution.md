# 0010. Distribution: signed APK with a self-updater; Play Store deferred

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

The owner wants to start without a Play Store listing.

## Options considered

1. Play Store from v1.
2. Signed APK from GitHub Releases, with an in-app updater.

## Decision

Option 2. Release builds are signed in CI; the app checks a version file, downloads the APK, verifies its SHA-256 and opens the system installer (step 3B).

## Consequences

No store review. Android 13+ blocks Notification access for sideloaded apps until the user enables "Allow restricted settings" on the app's info page, so onboarding must guide this step (lane 2A). The signing key must never be lost.
