# 0061. UI tests on Robolectric: Roborazzi screenshots, navigation smoke test, accessibility checks

- Status: proposed
- Date: 2026-12-16
- Step: 2.0b

## Context

The 2.0b gate needs screenshot tests in light and dark, a navigation smoke test and an accessibility check (TalkBack
labels, 48 dp touch targets). Builds run in CI only: the owner's Mac has no JDK or Android SDK, and agent sandboxes
cannot reach `dl.google.com` or download Actions artifacts.

## Options considered

1. Paparazzi (layoutlib): no device, but 2.x is still alpha and its KMP support is limited.
2. Roborazzi on Robolectric: JVM tests, real Android rendering in native graphics mode, an accessibility checker
   built on Google's Accessibility Test Framework (ATF).
3. Instrumented tests on the CI emulator: real device behaviour, slower, flakier screenshots.

## Decision

- Option 2. Roborazzi 1.82.0 with Robolectric 4.18.1, in `:androidApp` `src/testDebug` (the Compose test activity
  comes from the debug-only `ui-test-manifest`). A plain Android application module is the setup both tools
  document; the shared composables are tested from there.
- Robolectric runs SDK 36 (the target SDK) on a 411 x 891 dp xhdpi phone. SDK 35 and later need Java 21, so the CI
  gate job moves from JDK 17 to JDK 21.
- References live in `androidApp/screenshots/`. `scripts/gate.sh` runs with `-Proborazzi.test.verify=true`, so a
  screen that differs from its reference, or has none, fails the gate.
- New references come from CI, never from a local machine (fonts and rendering must match CI): on a failed verify,
  CI uploads the images as the `screenshots` artifact and prints them, tarred and base64-encoded, to the job log.
  `scripts/accept-screenshots.sh` copies them into `androidApp/screenshots/` with only `gh`. Review the diff first.
- Accessibility: every screenshot test also runs ATF (LATEST preset, failing on warnings: labels, contrast and the
  other LATEST checks; its touch-target check reads Compose's widened 48 dp bounds, so it cannot fail for a Compose
  click target) and our own check that every clickable node has a label and that the layout node owning the click is
  at least 48 x 48 dp (Material's minimum interactive padding counts; Compose's automatic touch widening does not,
  because `touchBoundsInRoot` reports 48 dp for every click target). A minimum number of clickables keeps the
  check from passing on an empty tree, and `AccessibilityCheckTest` proves each check fails on a broken screen.
- The navigation smoke test drives the real UI: taps through every tab and pushed screen, the Back button, system
  Back, Back at the root finishing the activity, and the back stack surviving a saved-state restore.

## Consequences

- Each new screen or visual change needs its references re-recorded through CI and committed with the change.
- A screenshot test removed later leaves its reference behind: delete it in the same PR (gate check 4, staleness).
- Robolectric is not a device: TalkBack itself, real insets and OEM fonts still need a manual check on the phone.
- Supersedes nothing; ADR 0011's JDK 17 note in `libs.versions.toml` now reads as the AGP minimum, not the CI JDK.
