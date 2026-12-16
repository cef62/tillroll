#!/usr/bin/env bash
# Gate 2F (ADR 0130): a queued reminder fires after a reboot. Installs the :reminders device test APK, arms a check
# 90 s out (RebootArm), reboots the device and waits for the notification. It REBOOTS the device: use an emulator.
# Usage: scripts/reminder-reboot-check.sh <reminders device test apk>
set -euo pipefail
apk="${1:?usage: scripts/reminder-reboot-check.sh <reminders device test apk>}"
merchant="Reboot check shop" # REBOOT_MERCHANT in ReminderDeviceTest.kt

adb install -r -t "$apk"
list=$(adb shell pm list instrumentation)
runner=$(grep -oE 'app\.tillroll\.reminders[A-Za-z0-9._]*/[A-Za-z0-9._]+' <<<"$list" | head -n1)
[ -n "$runner" ] || { echo "no reminders instrumentation in: $list"; exit 1; }
pkg=${runner%%/*}

# --no-restart: without it the system force-stops the package when instrumentation ends, which drops its jobs.
out=$(adb shell am instrument -w --no-restart -e reboot arm -e class app.tillroll.reminders.RebootArm "$runner")
echo "$out"
grep -q "OK (1 test)" <<<"$out" || { echo "arming failed"; exit 1; }
jobs=$(adb shell dumpsys jobscheduler)
grep -qF "$pkg/androidx.work" <<<"$jobs" || { echo "no job for $pkg before the reboot"; exit 1; }

# A never-opened test package can land in a restricted standby bucket, where jobs wait for hours.
adb shell am set-standby-bucket "$pkg" active

# boot_id changes on every boot: wait for a new one, then for boot_completed (it still reads 1 from the old boot
# right after `adb reboot` returns).
before=$(adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')
echo "rebooting"
adb reboot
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
for _ in $(seq 1 60); do
  shown=$(adb shell dumpsys notification --noredact || true)
  if grep -qF "$merchant: return by" <<<"$shown"; then
    grep -F -B2 -A2 "$merchant: return by" <<<"$shown"
    echo "REMINDER AFTER REBOOT OK"
    exit 0
  fi
  sleep 5
done
echo "no reminder within 5 minutes of boot"
jobs=$(adb shell dumpsys jobscheduler)
grep -F -A20 "$pkg" <<<"$jobs" || true
exit 1
