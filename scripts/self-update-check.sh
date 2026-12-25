#!/usr/bin/env bash
# Step 3B gate (ADR 0140, 0141): on an emulator, the app updates itself from version N to N+1 through its own
# updater and the system installer, keeps its data, refuses an APK whose hash does not match, and refuses a tampered
# rules file while it accepts a signed one. Both APKs must be built with -Ptillroll.updateBaseUrl=http://10.0.2.2:8765/
# and signed with <release.p12>, which also signs the rules (password in $KEYPASS). Needs adb root (google_apis).
#   KEYPASS=… scripts/self-update-check.sh <old.apk> <new.apk> <new version> <release.p12>
set -euo pipefail
old="${1:?usage: scripts/self-update-check.sh <old.apk> <new.apk> <new version> <release.p12>}"
new="${2:?}"
version="${3:?}"
p12="${4:?}"
pkg=app.tillroll
port=8765
here="$(cd "$(dirname "$0")" && pwd)"
fail() {
  echo "SELF-UPDATE FAIL: $*" >&2
  adb logcat -d -s TillrollUpdater:* >&2 || true
  echo "crash log:" >&2
  adb logcat -d -b crash >&2 || true
  echo "release server log:" >&2
  cat "$log" >&2 2>/dev/null || true
  exit 1
}
dev() { adb shell "$@" | tr -d '\r'; }
# Captured first: with pipefail, grep -m1 closing a pipe early kills dumpsys with SIGPIPE (exit 141).
info() {
  local out
  out=$(dev dumpsys package "$pkg")
  # versionCode is followed by "minSdk=..." on the same line; firstInstallTime holds a date and a time.
  if [ "$1" = versionCode ]; then
    grep -m1 -E "^ *$1=" <<<"$out" | sed -E "s/^ *$1=//; s/ .*//" || true
  else
    grep -m1 -E "^ *$1=" <<<"$out" | sed -E "s/^ *$1=//" || true
  fi
}

# The fake release server: the same paths as https://github.com/cef62/tillroll/releases/.
srv=$(mktemp -d)
mkdir -p "$srv/latest/download" "$srv/download/v$version" "$srv/download/rules"
cp "$new" "$srv/download/v$version/tillroll-$version.apk"
log=$(mktemp)
python3 -m http.server "$port" --bind 0.0.0.0 --directory "$srv" >"$log" 2>&1 &
server=$!
trap 'kill $server 2>/dev/null || true; rm -rf "$srv"' EXIT
for _ in $(seq 1 20); do
  curl -sf -o /dev/null "http://127.0.0.1:$port/download/v$version/tillroll-$version.apk" && break
  sleep 1
done
curl -sf -o /dev/null "http://127.0.0.1:$port/download/v$version/tillroll-$version.apk" || { cat "$log"; fail "release server did not start"; }

# update_file <sha256>: what release.yml publishes as update.json.
update_file() {
  local code size
  code=$(aapt2_dump_code "$new")
  size=$(wc -c <"$new" | tr -d ' ')
  printf '{"version":"%s","versionCode":%s,"url":"http://10.0.2.2:%s/download/v%s/tillroll-%s.apk","sha256":"%s","size":%s}\n' \
    "$version" "$code" "$port" "$version" "$version" "$1" "$size" >"$srv/latest/download/update.json"
}
aapt2_dump_code() {
  local aapt2
  aapt2=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/aapt2
  "$aapt2" dump badging "$1" | sed -nE "s/.*versionCode='([0-9]+)'.*/\1/p"
}

# UI driving through uiautomator: Compose exposes its text to accessibility, so the dump shows it.
dump() {
  for _ in 1 2 3 4 5; do
    if adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; then
      adb shell cat /sdcard/ui.xml
      return
    fi
    sleep 1
  done
}
# find <text> [exact]: centre of the first node whose text or description contains (or equals) <text>.
find_node() {
  python3 -I -c '
import re, sys, xml.etree.ElementTree as ET
want, exact = sys.argv[1], sys.argv[2] == "exact"
for n in ET.fromstring(sys.stdin.read()).iter("node"):
    for v in (n.get("text", ""), n.get("content-desc", "")):
        # Case-insensitive: older installers draw buttons in capitals ("INSTALL").
        if (v.lower() == want.lower()) if exact else (want in v):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)' "$1" "${2:-contains}"
}
wait_for() {
  local xy screen
  for _ in $(seq 1 "${3:-30}"); do
    screen=$(dump)
    if xy=$(find_node "$1" "${2:-contains}" <<<"$screen"); then
      echo "$xy"
      return
    fi
    # Slow CI emulators show "<app> isn't responding" for the launcher or System UI: dismiss and carry on.
    # An ANR in Tillroll itself is a failure.
    [[ $screen == *"Tillroll isn"*"t responding"* ]] && fail "Tillroll is not responding"
    if [[ $screen == *"isn't responding"* ]] && xy=$(find_node Wait exact <<<"$screen"); then
      # shellcheck disable=SC2086 # "x y"
      adb shell input tap $xy
    fi
    sleep 1
  done
  dump >&2
  fail "no '$1' on screen"
}
tap() {
  local xy
  xy=$(wait_for "$@")
  # shellcheck disable=SC2086 # "x y"
  adb shell input tap $xy
}
# tap_on <screen> <text> [exact]: tap a node of a screen already dumped; no wait, so a screen that moved on is no error.
tap_on() {
  local xy
  xy=$(find_node "$2" "${3:-contains}" <<<"$1") || return 0
  # shellcheck disable=SC2086 # "x y"
  adb shell input tap $xy
}
# Taps App updates until the update shows and the rules refresh reached the server. Right after boot the emulator can
# fail to reach the host (10.0.2.2) for a while; a user would try again. The rules are fetched first and their failure
# is silent in the UI, so the app's log tells: on "rules refresh failed" the app is restarted (back to Idle; tapping
# the ready row would start the install) and checked again. Leaves this attempt's updater log in $rules_log.
check_until_ready() {
  local screen deadline=$((SECONDS + 180))
  while ((SECONDS < deadline)); do
    adb logcat -c
    tap "App updates"
    for _ in $(seq 1 30); do
      screen=$(dump)
      if find_node "Version $version is ready" <<<"$screen" >/dev/null; then
        for _ in $(seq 1 10); do
          rules_log=$(adb logcat -d -s TillrollUpdater:I | tr -d '\r')
          [[ $rules_log == *"rules refresh"* ]] && break
          sleep 1
        done
        [[ $rules_log == *"rules refresh failed"* ]] || return 0
        echo "  rules download failed, restarting the app to check again" >&2
        open_settings
        continue 2
      fi
      if find_node "Could not reach the update server" <<<"$screen" >/dev/null; then
        echo "  update server not reachable yet, retrying" >&2
        sleep 5
        continue 2
      fi
      sleep 1
    done
    break # neither answer: tapping again could start the install, so fail with the screen
  done
  dump >&2
  fail "no 'Version $version is ready' on screen"
}
open_settings() {
  local out
  # Bounded and retried: right after a package update, API 28 can leave `am start -W` waiting forever.
  for _ in 1 2 3; do
    adb shell am force-stop "$pkg"
    out=$(timeout 45 adb shell am start -W -n "$pkg/app.tillroll.android.MainActivity" | tr -d '\r' || true)
    [[ $out == *"Status: ok"* ]] && break
    echo "launch attempt: ${out:-no answer}" >&2
    sleep 5
  done
  [[ $out == *"Status: ok"* ]] || { adb shell dumpsys activity activities >&2 || true; fail "$pkg did not start"; }
  tap Settings exact
  wait_for "Capture" >/dev/null
  # The Updates rows come last and sit below the fold on small screens (320x640 on API 35) once other sections
  # are above them: scroll until the last row, the parsing rules, shows, then make sure App updates does too.
  local w h
  read -r w h < <(dev wm size | sed -nE 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/p' | tail -1)
  for _ in 1 2 3 4; do
    find_node "Payment parsing rules" <<<"$(dump)" >/dev/null && break
    adb shell input swipe $((w / 2)) $((h * 70 / 100)) $((w / 2)) $((h * 25 / 100)) 300
  done
  wait_for "Payment parsing rules" >/dev/null
  wait_for "App updates" >/dev/null
}

# Rules: the repository's file as version 2 (the app also runs the Wallet parser on it), signed; the tampered copy
# has a Wallet package changed after signing.
rules="$srv/download/rules/rules.json"
bundled=$(jq -e '.version' "$here/../rules/rules.json") || fail "rules/rules.json has no version"
served=$((bundled + 1))
signed_rules() {
  jq -c ".version = $served" "$here/../rules/rules.json" >"$rules"
  "$here/sign-rules.sh" "$p12" "$rules" >/dev/null
}
signed_rules
sed -i 's/walletnfcrel/walletevil/' "$rules"
update_file "$(printf '0%.0s' $(seq 1 64))" # an APK whose hash does not match

adb root >/dev/null
adb wait-for-device
adb uninstall "$pkg" >/dev/null 2>&1 || true
adb install "$old" >/dev/null || fail "old APK does not install"
# The reminders ask for this permission at start on API 33+ (ADR 0130); its dialog would cover the app.
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
data="/data/data/$pkg/files/self-update-check"
token="$(date +%s)-$RANDOM"
owner=$(dev stat -c %u "/data/data/$pkg")
dev "mkdir -p /data/data/$pkg/files && echo $token > $data && chown -R $owner:$owner /data/data/$pkg/files && restorecon -R /data/data/$pkg/files"
first=$(info firstInstallTime)
from=$(info versionCode)
[ -n "$first" ] && [ -n "$from" ] || fail "no package info for $pkg"

echo "1. Tampered rules and an APK with the wrong hash are refused"
open_settings
check_until_ready
wait_for "Version $bundled" exact >/dev/null 5 # a tampered file would show "Version $served"
# A rules download that failed on the network would also leave "Version $bundled": prove the app got the file and
# refused it.
[[ $rules_log == *"rules refresh: Rejected"* ]] || fail "the app did not refuse the tampered rules file (no 'rules refresh: Rejected')"
tap "App updates"
wait_for "failed its security check" >/dev/null 60
[ "$(info versionCode)" = "$from" ] || fail "an APK with the wrong hash was installed"

echo "2. Signed rules are taken; the update installs over the old version"
signed_rules
update_file "$(sha256sum "$new" | cut -d' ' -f1)"
check_until_ready
wait_for "Version $served" exact >/dev/null
tap "App updates"
# First update: Android asks the user to allow installs from Tillroll ("Install unknown apps"), then to confirm.
# The confirm button is "Update" on recent Android and "Install" on older releases.
confirm=""
for _ in $(seq 1 60); do
  screen=$(dump)
  for b in Update Install; do
    find_node "$b" exact <<<"$screen" >/dev/null && confirm=$b
  done
  [ -n "$confirm" ] && break
  # Each pass acts on what is on screen now, so a lost tap or Back is simply repeated on the next pass.
  if xy=$(find_node "Allow from this source" exact <<<"$screen"); then
    # The settings page: switch the permission on, then go back to the installer.
    echo "  settings page" >&2
    # shellcheck disable=SC2086 # "x y"
    [[ $screen == *'checkable="true" checked="true"'* ]] || adb shell input tap $xy
    sleep 1
    adb shell input keyevent KEYCODE_BACK
    sleep 1
  elif find_node "install unknown apps" <<<"$screen" >/dev/null; then
    echo "  unknown-sources dialog" >&2
    tap_on "$screen" Settings exact
  elif find_node "was not installed. Tap to retry" <<<"$screen" >/dev/null; then
    echo "  install aborted, retrying" >&2
    # API 35 can abort the session when the permission lands late ("User rejected permissions"): retry it,
    # as a user would. The retry abandons the old session.
    tap_on "$screen" "App updates"
  elif find_node "Version $version is ready" <<<"$screen" >/dev/null; then
    tap_on "$screen" "App updates" # the retry above only checked again; this tap starts the new install
  fi
  sleep 1
done
[ -n "$confirm" ] || { dump >&2; fail "no install confirmation dialog"; }
tap "$confirm" exact 30
for _ in $(seq 1 60); do
  [ "$(info versionCode)" != "$from" ] && break
  sleep 1
done
to=$(info versionCode)
[ "$to" -gt "$from" ] || fail "versionCode did not grow ($from -> $to)"
[ "$(info firstInstallTime)" = "$first" ] || fail "app was reinstalled, not updated"
[ "$(dev cat "$data")" = "$token" ] || fail "app data lost across the update"

echo "3. The new version starts and keeps the signed rules"
sleep 5 # let the package manager finish the update (dexopt, broadcasts) before launching
open_settings
wait_for "Version $version. Tap to check" >/dev/null
wait_for "Version $served" exact >/dev/null
echo "SELF-UPDATE OK: versionCode $from -> $to through the app, data kept, bad APK and tampered rules refused"
