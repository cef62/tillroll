#!/usr/bin/env bash
# Spike 1C device proof (ADR 0040): runs the storage device tests, then writes 500 encrypted receipts, reads them
# back after a force-stop (new process) and again after a reboot. Works on the CI emulator and on a phone over adb.
#
#   ./gradlew :spikes:storage:assembleAndroidDeviceTest && scripts/spike-1c-device.sh
#   scripts/spike-1c-device.sh          # no local build: downloads the APK from the last green CI run (needs gh)
#
# On a phone with a screen lock, unlock it after the reboot: app storage stays locked until the first unlock.
# The script uninstalls the spike test app at the end, which deletes its data and its Keystore key.
set -euo pipefail
cd "$(dirname "$0")/.."

apk=${1:-$(find spikes/storage/build/outputs/apk -name '*.apk' 2>/dev/null | head -1 || true)}
if [ ! -f "$apk" ]; then
  command -v gh >/dev/null || { echo "no local APK: build it, or install gh to download it from CI"; exit 1; }
  branch=$(git rev-parse --abbrev-ref HEAD)
  runid=$(gh run list -R cef62/tillroll -w "Spike 1C device" -b "$branch" -s success -L 1 --json databaseId -q '.[0].databaseId')
  [ -n "$runid" ] || { echo "no green Spike 1C device run on $branch to download from"; exit 1; }
  echo "using the APK from CI run $runid on $branch ($(git rev-parse --short HEAD) checked out)"
  dl=$(mktemp -d)
  trap 'rm -rf "$dl"' EXIT
  gh run download -R cef62/tillroll "$runid" -n spike-1c-device-apk -D "$dl"
  apk=$(find "$dl" -name '*.apk' | head -1)
fi
# A previous aborted run may have left a copy signed with another CI debug key.
adb uninstall app.tillroll.spike.storage.test >/dev/null 2>&1 || true
adb install -r -t "$apk"
runner=$(adb shell pm list instrumentation | tr -d '\r' | grep -o 'app\.tillroll\.spike\.storage[^ ]*/[^ ]*' | head -1 || true)
[ -n "$runner" ] || { echo "spike test runner not found after install"; exit 1; }
pkg=${runner%%/*}
echo "runner: $runner"

# macOS has no `timeout`; run without a limit there (Homebrew coreutils provides gtimeout).
limit() {
  local secs=$1; shift
  if command -v timeout >/dev/null; then timeout "$secs" "$@"
  elif command -v gtimeout >/dev/null; then gtimeout "$secs" "$@"
  else "$@"; fi
}

# am instrument exits 0 even when tests fail, so check its summary line.
run() {
  local out
  out=$(limit 900 adb shell am instrument -w "$@" "$runner" | tr -d '\r')
  echo "$out"
  grep -q '^OK (' <<<"$out"
}

# Polls until "$@" succeeds, at most 10 minutes.
wait_for() {
  for _ in $(seq 120); do "$@" && return 0; sleep 5; done
  echo "timed out: $*"; return 1
}
# Polled instead of `adb wait-for-device`, which has no deadline without `timeout` (stock macOS).
adb_online() { [ "$(adb get-state 2>/dev/null)" = device ]; }
prop_is() { [ "$(adb shell getprop "$1" 2>/dev/null | tr -d '\r')" = "$2" ]; }

wait_boot() {
  wait_for adb_online
  wait_for prop_is sys.boot_completed 1
  # Credential-encrypted storage (where the app's data lives) opens at the first unlock.
  echo "unlock the phone if it asks"
  wait_for prop_is sys.user.0.ce_available true
}

adb logcat -c
run -e class app.tillroll.spike.storage.StorageDeviceTest
run -e class app.tillroll.spike.storage.RestartPhases#write -e phase write
adb shell am force-stop "$pkg"
run -e class app.tillroll.spike.storage.RestartPhases#verify -e phase verify
adb logcat -d -s Spike1C:I | grep Spike1C # the reboot clears the log
adb reboot
sleep 15 # so the next checks do not read the old boot
wait_boot
run -e class app.tillroll.spike.storage.RestartPhases#verify -e phase verify -e expectReboot true
adb logcat -d -s Spike1C:I | grep Spike1C
adb uninstall "$pkg" >/dev/null
echo "SPIKE 1C DEVICE OK"
