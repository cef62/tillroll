# 2026-12-16 · Step 2F · Warranty and return reminders

- Expected: date logic with fake-clock tests, a WorkManager worker and a reboot test, in about a day; the editing of
  the dates in the expense form inside this lane.
- Happened:
  - The domain already had both dates and `withReminderFrom`, so 2F needed no contract change. The form that edits
    the dates is lane 2B's; this lane ships the engine only.
  - A self-rescheduling one-time job is a trap: re-queuing it under its own unique name with `REPLACE` cancels the
    worker that is running, and `KEEP` drops the new run because the running one counts as pending. Only
    `APPEND_OR_REPLACE` works, and only if the run always succeeds (a failed prerequisite fails the queued run).
  - "Fires after reboot" cannot be proven by an instrumented test alone: the test process dies with the reboot. The
    check is split: an instrumented test arms it, a shell script reboots the emulator and polls
    `dumpsys notification`. Notifications do not survive a reboot, so any one seen afterwards is new.
  - The reminder logic ran green on the first try in the sandbox's throwaway JVM project (learning 2.0a).
- Root cause: WorkManager's unique-work policies are documented per policy, not for the case of a worker queuing its
  own successor; the plan's gate named a device event that only a script outside the app can cause.
- Rule from now on:
  - A worker that queues its own next run uses `APPEND_OR_REPLACE`, queues first, and always returns success.
  - Keep "what is due" as pure functions over a `Clock` in `commonMain`; the Android worker only wires them up.
  - A device event (reboot, process death) is tested by a script around an armed instrumented test, never inside it.
- Estimate vs actual: planned about a day; about 2 hours of agent time to the PR, CI and review still to run.
