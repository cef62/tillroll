#!/usr/bin/env bash
# Release gate (ADR 0070): the new release APK installs over the old one, keeps the app's data, and starts.
# Runs on an emulator image with root (google_apis), as release.yml does. Usage: scripts/upgrade-check.sh <old.apk> <new.apk>
set -euo pipefail
old="${1:?usage: scripts/upgrade-check.sh <old.apk> <new.apk>}"
new="${2:?usage: scripts/upgrade-check.sh <old.apk> <new.apk>}"
pkg=app.tillroll
fail() { echo "UPGRADE FAIL: $*" >&2; exit 1; }
dev() { adb shell "$@" | tr -d '\r'; }
# info <field>: value of a dumpsys field ("firstInstallTime=2026-12-16 11:13:00" has a space); fails if missing.
info() {
  v=$(dev dumpsys package "$pkg" | grep -m1 -E "^ *$1=" | sed -E "s/^ *$1=//" || true)
  [ -n "$v" ] || fail "no $1 in dumpsys package $pkg"
  echo "$v"
}

# Starts the app and fails if it is not running a few seconds later: catches R8 stripping something it needs.
launch() {
  adb logcat -c
  # Captured, not piped into grep -q: with pipefail an early grep exit can fail the pipe.
  out=$(dev am start -W -n "$pkg/app.tillroll.android.MainActivity")
  [[ $out == *"Status: ok"* ]] || { echo "$out"; fail "$pkg did not start"; }
  sleep 5
  crashes=$(adb logcat -d -b crash)
  [[ $crashes != *"$pkg"* ]] || { echo "$crashes"; fail "$pkg crashed"; }
  if ! dev pidof "$pkg" >/dev/null; then
    # No crash: print why the system ended the process (kill reasons, ANR, startup errors).
    log=$(adb logcat -d)
    grep -E "ActivityManager|AndroidRuntime|$pkg" <<<"$log" | tail -n 60 || true
    fail "$pkg is not running after launch"
  fi
}

adb root >/dev/null
adb wait-for-device
adb uninstall "$pkg" >/dev/null 2>&1 || true
adb install "$old" >/dev/null || fail "old APK does not install"
# The app asks for notifications on first start (ADR 0130). The system dialog would stay on top of the task, and
# the relaunch after the update would go to it instead of starting the app. Older releases do not declare it.
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
launch

# Stand-in for user data until the database lands (2.0a): a file in the app's private storage.
data="/data/data/$pkg/files/upgrade-check"
token="$(date +%s)-$RANDOM"
owner=$(dev stat -c %u "/data/data/$pkg")
dev "mkdir -p /data/data/$pkg/files && echo $token > $data && chown -R $owner:$owner /data/data/$pkg/files && restorecon -R /data/data/$pkg/files"
first=$(info firstInstallTime)
from=$(info versionCode)
from=${from%% *} # "2 minSdk=26 targetSdk=36"

# -r keeps data; Android refuses it (INSTALL_FAILED_UPDATE_INCOMPATIBLE) if the signing keys differ.
adb install -r "$new" || fail "new APK does not install over the old one"
[ "$(info firstInstallTime)" = "$first" ] || fail "app was reinstalled, not updated"
to=$(info versionCode)
to=${to%% *}
# An APK with another application id would install beside the old app and leave it untouched.
[ "$to" -gt "$from" ] || fail "versionCode did not grow ($from -> $to): not an update of $pkg"
launch
# After the first start too: the new build must not drop data while it opens.
[ "$(dev cat "$data")" = "$token" ] || fail "app data lost across the update"
echo "UPGRADE OK: versionCode $from -> $to, data kept, app starts"
