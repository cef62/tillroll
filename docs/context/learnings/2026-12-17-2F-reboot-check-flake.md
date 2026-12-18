# 2026-12-17 · Step 2F · Reboot check flaked on main

- Expected: the reminder reboot check, green on PR 20, stays green on main.
- Happened: right after the merge it failed on main, on PR 26 and on a Dependabot PR with no related code change:
  "no reminder within 10 minutes of boot", and nothing from the app in the log after the boot. The app never got
  BOOT_COMPLETED, so WorkManager never rescheduled the armed check.
- Root cause: a fresh install is in the stopped state, and a stopped app gets no boot broadcast. The script's launch
  clears it, but the package manager writes that, and the RescheduleReceiver WorkManager just enabled, to disk only
  10 s later (`WRITE_SETTINGS_DELAY`). The script rebooted under 4 s after the launch with `adb reboot`, which sets
  `sys.powerctl` directly and skips the framework shutdown that flushes pending writes (`PackageManagerService.shutdown`).
  Whether the write landed first was luck.
- Real phones: a clean reboot (power menu) flushes the write. Only an unclean restart (forced restart, crash, battery
  pull) within those 10 s loses it, and the next app launch repairs it. No app change needed.
- Rule from now on:
  - A device check that reboots waits past the package manager's 10 s write delay after any install, launch or
    component change, and reboots through the framework (`svc power reboot`), as a user's power menu does.
  - Print the state the test depends on (`stopped=`, enabled components) before and after the event, so a failure shows it.
  - A check that passed once on a branch is not proven stable: an event-timing check needs a few runs.
- Estimate vs actual: about 45 minutes from report to fix PR.
