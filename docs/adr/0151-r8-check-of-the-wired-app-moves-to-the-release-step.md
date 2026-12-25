# 0151. The R8 check of the wired app moves to the release step

- Status: accepted
- Date: 2026-12-19
- Accepted: 2026-12-25, by the owner
- Step: 2Z (lane Z1 of the trip-ready release)
- Supersedes: 0070 (in part: the consequence "2Z must run its test against the R8 build"; the rest of 0070 stands)

## Context

ADR 0070 asked step 2Z to run its end-to-end test against the shrunk (R8) build, because until then the release
workflow only launches the shrunk app for a few seconds. The 2Z gate test (`AppGateDeviceTest`, ADR 0150) is an
instrumented Compose test. Running it against a minified app means a test APK obfuscated with the app's mapping, keep
rules for everything the test and the Compose test framework reach that the app itself does not use, and a
debuggable minified build type so the debug-only capture test channel still works. None of that can be built in the
agent sandbox (no `dl.google.com`), so each attempt is a 15-minute CI round, with the trip-ready PR due in three days.

## Options considered

1. A `minified` build type (debug plus R8) as `testBuildType` for the device tests, with test keep rules.
2. Move the R8 check to the release step of the trip-ready plan, where the signed R8 APK is installed on the owner's
   phone and every screen is used before the trip.

## Decision

Option 2. The release step (lane R, v0.2.0) checks the shrunk build: the release workflow's upgrade check keeps
launching it on an emulator on every PR that touches the app, and the owner's smoke list on the signed v0.2.0 APK
covers every tab, confirming a Google Pay draft, a budget alert, export and erase-and-restore. The 2Z gate test keeps
running on the debug build in `capture-device.yml`.

## Consequences

- An R8 problem in a screen beyond the start screen shows on the owner's phone at the release step, not on the PR.
  The dry run (Dec 28-30) leaves time to fix it before the trip.
- Option 1 stays the upgrade path: add it when a shrinking bug slips past the smoke list, or before Play (step 3C).
