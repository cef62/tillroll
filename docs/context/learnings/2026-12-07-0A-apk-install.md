# 2026-12-07 · Step 0A · Installing the debug APK

- Expected: download the CI artifact on the phone and install it.
- Happened: it installed only after the owner turned off Android Advanced Protection, which blocks sideloaded APKs.
  The app ran as expected, which closed the last 0A gate item.
- Root cause: the plan assumed a stock phone; the owner's daily phone runs Advanced Protection.
- Rule from now on: install development builds over `adb` (see PROJECT_CONTEXT, "Commands"). Check the owner's
  device security settings before planning any step that needs a permission the platform restricts for sideloaded
  apps; spike 1A must test notification access under Advanced Protection first.
- Estimate vs actual: no estimate; found during the 0A install check.
