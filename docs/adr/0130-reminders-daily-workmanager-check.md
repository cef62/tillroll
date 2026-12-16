# 0130. Return and warranty reminders: one daily WorkManager check in its own module

- Status: accepted
- Date: 2026-12-16
- Step: 2F

## Context

An expense already carries `returnBy` and `warrantyUntil` (ADR 0050), and the frozen `ExpenseRepository` has
`withReminderFrom(date)` for this step. The user must be reminded before a return window closes or a warranty ends,
also when the phone was rebooted, off for days, or the date was edited after the reminder was planned. The gate asks
for tests with a fake clock and a reminder that fires after a reboot. Each Phase 2 lane owns its own Gradle module.

## Options considered

1. **One WorkManager job per reminder**, with the reminder's text in the job's input. Exact timing, but every edit
   or delete of an expense must cancel and re-plan jobs from the edit screen (lane 2B's code), and merchant names
   would sit in WorkManager's database outside the encrypted store.
2. **AlarmManager exact alarms.** Need `SCHEDULE_EXACT_ALARM` and our own boot receiver; minute precision is not
   needed for a date.
3. **One daily check (chosen):** a WorkManager job at 09:00 local reads the store, posts what is due and queues the
   next day's run.

## Decision

- New module `:reminders`. `commonMain` holds the logic (`checkReminders`, `nextCheck`), tested on the JVM with a
  fake `Clock`; `androidMain` holds `Reminders` (scheduling, notifications) and `ReminderWorker`.
- A reminder is one date of one expense. It is due from a lead before the date until the date itself: **3 days for
  a return**, **30 days for a warranty**. Each is shown once, on the first daily check inside that window, so a
  phone that was off catches up while the date is still ahead. Dates that passed never remind.
- "Shown" is kept as a set of keys `expenseId:KIND:date` in the app's private SharedPreferences (ids only, no
  personal data). A changed date has a new key and reminds again; keys of passed, changed or deleted dates drop out
  at each check, so the set stays small. A reminder that could not be posted (notifications or the `reminders` channel off, or 40 notifications of the
  app already showing, below Android's silent limit of 50) is not marked, so
  it shows once the user allows notifications.
- The check runs at 09:00 in the phone's current zone ("today" is the phone's date, not UTC). Each run first queues
  the next one with `APPEND_OR_REPLACE` (REPLACE would cancel the running worker, KEEP would drop the next run), then
  checks, and never returns `failure` (a failed run would fail the queued successor and end the chain). A run queues no successor when one is
  already pending, so a re-run after an interruption (process death, a JobScheduler stop) never lengthens the chain;
  it refreshes that successor's delay instead (`updateWork`). A run that could not queue its successor returns
  `retry`, never `failure`. `MainActivity` calls `Reminders.start`
  (`KEEP`) on every start, which revives the chain if it ever ended.
- Reboot: WorkManager stores the job in its own database and reschedules it after a reboot (its JobScheduler jobs
  are persisted with `RECEIVE_BOOT_COMPLETED`). No own boot receiver. After a reboot the job runs once the user
  unlocks the phone, since app data is credential-encrypted (PROJECT_CONTEXT, Device quirks).
- The worker opens the store with `TillrollData.open` and only reads. When the store is not readable (`KeyLost`,
  `Unavailable`) it skips the day.
- Notifications use channel `reminders`. `MainActivity` asks for `POST_NOTIFICATIONS` (Android 13+) on first start.
  Tapping a reminder opens the app. On a secure lock screen the reminder shows only "Return or warranty reminder"
  (`VISIBILITY_PRIVATE` with a public version), unless the user chose to show all notification content there:
  that system setting is the user's call, and hiding reminders entirely (`VISIBILITY_SECRET`) would make them easy
  to miss.

## Consequences

- No hook in the expense form: edits and deletes are picked up by the next daily check. A date set today for
  tomorrow still reminds at tomorrow's 09:00 check at the latest; a return date set for today reminds at the next
  check, which can be tomorrow, when it is already past. Accepted: a same-day check from the save path can be added in
  2Z if wanted.
- The worker opens a second store handle beside the app's (`TillrollData` is meant as one per process). Read-only,
  so harmless; 2Z can pass the app's handle in.
- If lane 2D binds the data key to the user's password, the worker cannot read the store while locked and reminders
  stop; 2D must keep a background-readable key or change this ADR.
- Lane 2C's budget alerts can reuse the same permission request; they need their own channel.
- The reboot gate runs on an emulator in `.github/workflows/reminders-device.yml` via
  `scripts/reminder-reboot-check.sh`, armed through `RebootArmReceiver` in the debug app (`androidApp/src/debug`,
  guarded by the `DUMP` permission so only the adb shell can send it). Release builds do not contain it.
