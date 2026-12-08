# 2026-12-08 · Step 1C · The phone run assumed a local JDK

- Expected: the owner builds the spike's device test APK and runs `scripts/spike-1c-device.sh` on the Pixel.
- Happened: the owner has no JDK or Android SDK; only `adb` and `gh`. The local build step could not run.
- Root cause: the script was written for CI, where the build happens on the same machine.
- Rule from now on: anything the owner runs on the phone downloads its APK from CI (as `install-ci-apk.sh` does);
  never assume a local Gradle build on the owner's machine.
- Estimate vs actual: 15 minutes, a workflow artifact and a download step.
