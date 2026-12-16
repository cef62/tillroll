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
- Review: round 1 failed on one Major. The emulator check granted "install unknown apps" with
  `appops set`, which did not take effect on API 35: the installer showed "isn't allowed to install unknown apps"
  and the run stopped. The check now drives the real first-update flow (Settings, "Allow from this source", Back,
  Update). Three Minors fixed: the process-wide updater held the first activity through an asset lambda; the
  receiver started the confirm dialog itself, which Android blocks when the user left the app during the download;
  and a signed rules file the parser cannot read could replace a working bundled copy (the parser's check now runs
  before a download is kept). Rule: a device check takes the user's real path through system screens instead of
  a shortcut that grants the permission; a singleton never captures an activity.
- Also: each push cancelled the running emulator job (`cancel-in-progress`), so three runs never finished. Batch
  fixes into one push while an emulator job runs.
- Estimate vs actual: planned about 1 day; about 3 hours of agent time to review round 1.
