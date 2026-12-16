#!/usr/bin/env bash
# Release gate (ADR 0070): the new release APK installs over the old one, keeps the app's data, and starts.
# Runs on an emulator image with root (google_apis), as release.yml does. Usage: scripts/upgrade-check.sh <old.apk> <new.apk>
set -euo pipefail
old="${1:?usage: scripts/upgrade-check.sh <old.apk> <new.apk>}"
new="${2:?usage: scripts/upgrade-check.sh <old.apk> <new.apk>}"
pkg=app.tillroll
fail() { echo "UPGRADE FAIL: $*"; exit 1; }
dev() { adb shell "$@" | tr -d '\r'; }
info() { dev dumpsys package "$pkg" | grep -m1 -oE "$1=[^ ]+" || true; }

# Starts the app and fails if it is not running a few seconds later: catches R8 stripping something it needs.
launch() {
  adb logcat -c
  # Captured, not piped into grep -q: with pipefail an early grep exit can fail the pipe.
  out=$(dev am start -W -n "$pkg/app.tillroll.android.MainActivity")
  [[ $out == *"Status: ok"* ]] || { echo "$out"; fail "$pkg did not start"; }
  sleep 5
  crashes=$(adb logcat -d -b crash)
  [[ $crashes != *"$pkg"* ]] || { echo "$crashes"; fail "$pkg crashed"; }
  dev pidof "$pkg" >/dev/null || fail "$pkg is not running after launch"
}

adb root >/dev/null
adb wait-for-device
adb uninstall "$pkg" >/dev/null 2>&1 || true
adb install "$old" >/dev/null || fail "old APK does not install"
launch

# Stand-in for user data until the database lands (2.0a): a file in the app's private storage.
data="/data/data/$pkg/files/upgrade-check"
token="$(date +%s)-$RANDOM"
owner=$(dev stat -c %u "/data/data/$pkg")
dev "mkdir -p /data/data/$pkg/files && echo $token > $data && chown -R $owner:$owner /data/data/$pkg/files && restorecon -R /data/data/$pkg/files"
first=$(info firstInstallTime)
from=$(info versionCode)

# -r keeps data; Android refuses it (INSTALL_FAILED_UPDATE_INCOMPATIBLE) if the signing keys differ.
adb install -r "$new" || fail "new APK does not install over the old one"
[ "$(dev cat "$data")" = "$token" ] || fail "app data lost across the update"
[ "$(info firstInstallTime)" = "$first" ] || fail "app was reinstalled, not updated"
launch
echo "UPGRADE OK: $from -> $(info versionCode), data kept, app starts"
