# 2026-12-16 · Step 3A · Signing and release pipeline

- Expected: make the release keystore with `keytool`, store it in GitHub secrets, build on a tag.
- Happened: the owner has no JDK, so no `keytool`. `openssl` makes a PKCS12 keystore that AGP reads, so the key is
  made and uploaded on the owner's Mac by one script and never passes through the agent sandbox. The agent sandbox
  cannot build Android (learning 2026-12-07-0A-scaffold), so the signing config, R8 and the update check run in CI
  only.
- Root cause: the plan named a JDK tool for a machine that only has `openssl`, `adb` and `gh`
  (learning 2026-12-08-1C-phone-run-needs-no-jdk).
- Rule from now on:
  - Make key material on the owner's machine with tools it already has; the agent writes the script, never the key.
  - Default encryption of PKCS12 differs between macOS LibreSSL (RC2) and OpenSSL 3 (AES): set `PBE-SHA1-3DES`
    explicitly so Java reads the file from either.
  - A guard that must stop a destructive step never reads a pipe into `grep -q`: with `pipefail` an early grep exit
    fails the pipe and the guard passes. Use a here-string.
  - An update check needs data the old build wrote and the new build must still see; on an emulator, `adb root` can
    plant it in a non-debuggable release build.
- Review: round 1 passed with 6 Minor findings, all fixed: `firstInstallTime` was read only up to its first space
  (date without time) and an empty read compared equal; a failed secret upload left no recovery hint; the release
  workflow's path filter missed `gradle.properties`, `gradlew` and `spikes/**`; the keystore password sat in
  `GITHUB_ENV` for every later step; tags with leading zeros could share a versionCode. Rule: a check that compares
  values parsed from tool output fails when the value is empty, and is tested on the real output line.
- Copilot review then found 4 more, all fixed: PR runs resolved the release secrets before the tag check, so PR code
  could read them; `--throwaway` could overwrite an existing key file; the data check ran only before the first
  start of the new build; an APK with another application id would "pass" the update check. Rule: secrets go in a
  step that only tag runs reach, and an update check asserts that the update actually happened (versionCode grew).
- Estimate vs actual: planned at about 1 day of agent work; about 2 hours to the PR, CI and review still to run.
