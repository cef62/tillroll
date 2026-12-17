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
- Review: round 2 passed with one Minor: `rules.yml` could publish a lower version over a higher one, which new
  installs would then take. It now refuses unless the tag is above the published file. It also flagged an unproven
  risk: on API 28, `getPackageArchiveInfo` might return no `signingInfo`. The signer check now asks for both flags
  and falls back, and the emulator check runs on API 28 and 35. Both pass. Round 3 (scoped) passed with two Minors,
  both fixed: a download error in `rules.yml` skipped the rollback check, and the emulator check dismissed an ANR
  dialog even for Tillroll itself.
- CI surprises, each one cost a run:
  - Each push cancelled the running emulator job (`cancel-in-progress`), so three runs never finished.
  - Then `pull_request` events stopped firing: lanes merged meanwhile and the PR had a merge conflict, and GitHub runs
    no `pull_request` workflows on a PR that cannot merge. Hand dispatch worked; merging `main` brought them back.
    Rule: when PR workflows stop, check `mergeable_state` first.
  - Adding a defaulted lambda parameter last (`acceptRules`) silently rebound the caller's trailing lambda.
  - In the check script, `dumpsys | grep -m1` under `pipefail` died with SIGPIPE (exit 141) on some runs.
  - The fake server was not always up before the first request.
  - API 28 sometimes left `am start -W` waiting forever after an update.
  - Pixel Launcher showed "isn't responding" on a slow emulator.
- Rule from now on (CI):
  - Batch fixes into one push while an emulator job runs.
  - Pass lambdas by name once a function has two lambda parameters.
  - Never pipe a command into `grep -m1` or `head` under `pipefail`; capture the output first (learning 3A says the same for guards).
  - Wait for any local server before the first request.
  - Bound every `adb` call that can block.
- Copilot review (after R4) found PackageInstaller lifecycle gaps the adversarial rounds missed: a fast installer
  result could be overwritten by `Installing`, a failed staging left the session open, and process death orphaned it.
  Rule: set a state only by compare-and-set when a callback can race it; abandon a session on any failure and abandon
  own stale sessions before staging a new one. Test scripts also must not hardcode data versions (read them from the file).
  Copilot's second pass: two files renamed one by one are not one atomic update (now one folder per version), and
  installer results must be matched to the session id once old sessions get abandoned.
  On API 35 a lost Back on the "Install unknown apps" page left the device check stuck there for 3 minutes. Rule: drive
  system UI with a loop that acts on the current screen each pass (toggle, Back, retry), never a fixed sequence.
- Estimate vs actual: planned about 1 day; about 4.5 hours of agent time to a reviewed PR, half of it on emulator CI
  rounds of 8 to 20 minutes.
