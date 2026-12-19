# 2026-12-08 · Step 1C · The phone run assumed a local JDK

- Expected: the owner builds the spike's device test APK and runs `scripts/spike-1c-device.sh` on the Pixel.
- Happened: the owner has no JDK or Android SDK; only `adb` and `gh`. The local build step could not run.
- Root cause: the script was written for CI, where the build happens on the same machine.
- Review: round 1 failed. With no local build, `find` on a missing folder under `set -euo pipefail` killed the
  script silently before the download; and `timeout` is GNU-only, so every test run failed on stock macOS.
- Rule from now on: scripts the owner runs must work on stock macOS bash 3.2 with only `adb` and `gh`: no GNU-only
  tools, and every command substitution that may fail ends in `|| true` or is guarded.
  Also, anything the owner runs on the phone downloads its APK from CI (as `install-ci-apk.sh` does);
  never assume a local Gradle build on the owner's machine.
- Estimate vs actual: planned 15 minutes; took about 40 with the review round.
