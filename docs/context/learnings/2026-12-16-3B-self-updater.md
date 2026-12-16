# 2026-12-16 · Step 3B · Self-updater and signed rules

- Expected: a version file, a download with a hash check and the system installer, plus a signed rules file, in about
  a day of agent work, with the device check in CI as for 3A.
- Happened: the pure parts (update file, download, signatures, rules store) were written test-first and run in the
  sandbox with a throwaway JVM Gradle project (learning 2026-12-16-2.0a): 17 tests passed before the first CI run.
  Two design points surfaced on the way:
  - The release key can sign the rules: the app reads its own signing certificate at runtime, so no key is
    embedded and no new secret is needed; each build type trusts its own key.
  - The owner's phone runs Advanced Protection, which blocks installs from apps outside Play. The updater works
    there up to the installer, then the owner installs over adb. The plan's G3 assumed an in-app install.
  - The sandbox's ktlint runs (CLI 1.5.0 and 1.8.0) both disagree with the Gradle plugin on existing files, so only
    CI's ktlint is authoritative.
- Root cause: the plan was written before Advanced Protection was known on the owner's phone (learning
  2026-12-07-0A-apk-install).
- Rule from now on:
  - A plan step that relies on an install on the owner's phone checks the device quirks in PROJECT_CONTEXT first.
  - Signed data the app trusts is verified on every load, not only on download, and refuses older versions.
  - A device check drives the real UI and the real system dialog (uiautomator), not a test hook.
- Estimate vs actual: planned about 1 day; to be filled after CI and review.
