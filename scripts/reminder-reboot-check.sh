#!/usr/bin/env bash
# Gate 2F (ADR 0130): a queued reminder fires after a reboot. Installs the debug app, arms a check 90 s out with its
# debug-only RebootArmReceiver, reboots the device and waits for the notification.
# It REBOOTS the device and adds a test expense to the debug app: use an emulator.
# Usage: scripts/reminder-reboot-check.sh <debug apk>
set -euo pipefail
apk="${1:?usage: scripts/reminder-reboot-check.sh <debug apk>}"
pkg=app.tillroll.debug
merchant="Reboot check shop" # RebootArmReceiver.MERCHANT

adb install -r "$apk"
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
# Launching once takes the app out of the stopped state (a stopped app gets no broadcasts, not even at boot).
adb shell am start -W -n "$pkg/app.tillroll.android.MainActivity"

out=$(adb shell am broadcast -n "$pkg/app.tillroll.android.debug.RebootArmReceiver")
echo "$out"
grep -q "result=1" <<<"$out" || { echo "arming failed"; exit 1; }
jobs=$(adb shell dumpsys jobscheduler)
grep -qF "$pkg/androidx.work" <<<"$jobs" || { echo "no job for $pkg before the reboot"; exit 1; }

# WorkManager reschedules after a reboot through its RescheduleReceiver, enabled while work is unfinished.
info=$(adb shell dumpsys package "$pkg")
grep -E "stopped=|enabledComponents" -A1 <<<"$info" || true

# A rarely used app can land in a restricted standby bucket, where jobs wait for hours.
adb shell am set-standby-bucket "$pkg" active

# A fresh install starts in the stopped state, and a stopped app gets no BOOT_COMPLETED, so WorkManager never
# reschedules. The launch above clears it, but the package manager writes that (and the enabled RescheduleReceiver)
# to disk only 10 s later (WRITE_SETTINGS_DELAY). `adb reboot` skips the framework shutdown that would flush it, so
# the app booted stopped again in some runs. Wait past the write, and reboot the way the power menu does.
sleep 15

# boot_id changes on every boot: wait for a new one, then for boot_completed (it still reads 1 from the old boot
# right after the reboot command returns).
before=$(adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')
echo "rebooting"
adb shell svc power reboot || true
booted=
for _ in $(seq 1 120); do
  sleep 2
  now=$(adb shell cat /proc/sys/kernel/random/boot_id 2>/dev/null | tr -d '\r' || true)
  done_=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  if [ -n "$now" ] && [ "$now" != "$before" ] && [ "$done_" = 1 ]; then booted=1; break; fi
done
[ -n "$booted" ] || { echo "device did not reboot and finish booting within 4 minutes"; exit 1; }
echo "booted"

# Notifications do not survive a reboot, so one seen now was posted after it. Here-strings, not pipes into grep -q
# (learning 2026-12-16-3A-release-pipeline).
for _ in $(seq 1 120); do
  shown=$(adb shell dumpsys notification --noredact || true)
  if grep -qF "$merchant: return by" <<<"$shown"; then
    grep -F -B2 -A2 "$merchant: return by" <<<"$shown"
    echo "REMINDER AFTER REBOOT OK"
    exit 0
  fi
  sleep 5
done
echo "no reminder within 10 minutes of boot"
# State after the boot: stopped=true or a missing RescheduleReceiver means the pre-reboot write was lost.
after=$(adb shell dumpsys package "$pkg" || true)
grep -E "stopped=|enabledComponents" -A1 <<<"$after" || true
jobs=$(adb shell dumpsys jobscheduler || true)
grep -F -A20 "$pkg" <<<"$jobs" || true
log=$(adb logcat -d || true)
grep -E "WM-|Tillroll|RescheduleReceiver|$pkg" <<<"$log" | tail -n 80 || true
bc=$(adb shell dumpsys activity broadcasts || true)
grep -B2 -A6 "BOOT_COMPLETED" <<<"$bc" | grep -E "BOOT_COMPLETED|$pkg|pending|Historical" | head -n 40 || true
exit 1
