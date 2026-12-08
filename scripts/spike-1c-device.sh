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

apk=${1:-$(find spikes/storage/build/outputs/apk -name '*.apk' 2>/dev/null | head -1)}
if [ ! -f "$apk" ]; then
  command -v gh >/dev/null || { echo "no local APK: build it, or install gh to download it from CI"; exit 1; }
  run=$(gh run list -R cef62/tillroll -w "Spike 1C device" -s success -L 1 --json databaseId -q '.[0].databaseId')
  [ -n "$run" ] || { echo "no green Spike 1C device run to download from"; exit 1; }
  dl=$(mktemp -d)
  trap 'rm -rf "$dl"' EXIT
  gh run download -R cef62/tillroll "$run" -n spike-1c-device-apk -D "$dl"
  apk=$(find "$dl" -name '*.apk' | head -1)
fi
adb install -r -t "$apk"
runner=$(adb shell pm list instrumentation | tr -d '\r' | grep -o 'app\.tillroll\.spike\.storage[^ ]*/[^ ]*' | head -1)
pkg=${runner%%/*}
echo "runner: $runner"

# am instrument exits 0 even when tests fail, so check its summary line.
run() {
  local out
  out=$(timeout 900 adb shell am instrument -w "$@" "$runner" | tr -d '\r')
  echo "$out"
  grep -q '^OK (' <<<"$out"
}

# Polls until "$@" succeeds, at most 10 minutes.
wait_for() {
  for _ in $(seq 120); do "$@" && return 0; sleep 5; done
  echo "timed out: $*"; return 1
}
prop_is() { [ "$(adb shell getprop "$1" 2>/dev/null | tr -d '\r')" = "$2" ]; }

wait_boot() {
  timeout 600 adb wait-for-device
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
wait_boot
run -e class app.tillroll.spike.storage.RestartPhases#verify -e phase verify -e expectReboot true
adb logcat -d -s Spike1C:I | grep Spike1C
adb uninstall "$pkg" >/dev/null
echo "SPIKE 1C DEVICE OK"
